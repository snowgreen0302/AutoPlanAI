package com.autoplan.ai.ai

import android.content.Context
import org.pytorch.IValue
import org.pytorch.LiteModuleLoader
import org.pytorch.Module
import org.pytorch.Tensor
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import kotlin.math.exp

enum class MessageIntent(val labelKr: String) {
    CHITCHAT("일상 대화 (함정 방어)"),
    APPOINTMENT("약속 잡기 감지"),
    ETA_QUERY("위치/도착시간 질문")
}

data class InferenceResult(
    val intent: MessageIntent,
    val confidence: Float,
    val replyStyle: ReplyStyle,
    val engineName: String,
    val extractedDateText: String,
    val extractedTimeText: String,
    val extractedLocation: String,
    val extractedTimeMillis: Long,
    val extractedTitle: String
)

/**
 * 3-Head 멀티태스크 On-device PyTorch Mobile 추론기 (Singleton)
 * - 앱 전체에서 모델(56MB)을 단 1회만 메모리에 로드하여 탭 전환 시 OOM 강제 종료를 원천 차단합니다.
 * - Head 1 (Intent): 0 = APPOINTMENT, 1 = ETA_QUERY, 2 = CHITCHAT (명세서 및 학습 모델 순서 일치)
 * - Head 2 (Slot NER): O, B-DATE, I-DATE, B-TIME, I-TIME, B-LOC, I-LOC + 조사 자동 정제
 * - Head 3 (Reply Style): FRIEND_NORMAL, FRIEND_URGENT, POLITE_FORMAL, CLOSE_ARRIVAL, NONE
 */
class AppointmentClassifier private constructor(private val appContext: Context) {

    companion object {
        @Volatile
        private var INSTANCE: AppointmentClassifier? = null

        fun getInstance(context: Context): AppointmentClassifier {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppointmentClassifier(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val inferenceLock = Any()
    private var module: Module? = null
    private var vocab: Map<String, Int> = emptyMap()
    private var idToToken: Map<Int, String> = emptyMap()

    var loadedModelName: String? = null
        private set
    var loadErrorMessage: String? = null
        private set

    val isPyTorchModelLoaded: Boolean
        get() = module != null && vocab.isNotEmpty()

    private val nerTags = arrayOf("O", "B-DATE", "I-DATE", "B-TIME", "I-TIME", "B-LOC", "I-LOC")

    init {
        tryLoadPyTorchModel()
    }

    private fun tryLoadPyTorchModel() {
        try {
            val assetsList = appContext.assets.list("")?.toList() ?: emptyList()
            val modelFile = when {
                "auto_plan_v2_mobile.ptl" in assetsList -> "auto_plan_v2_mobile.ptl"
                "auto_plan_model.ptl" in assetsList -> "auto_plan_model.ptl"
                else -> assetsList.firstOrNull { it.endsWith(".ptl") }
            }
            val vocabFile = when {
                "vocab.txt" in assetsList -> "vocab.txt"
                "voca.txt" in assetsList -> "voca.txt"
                else -> null
            }

            if (modelFile == null || vocabFile == null) {
                loadErrorMessage = "모델(.ptl) 또는 vocab.txt 미배치"
                return
            }

            val modelPath = assetFilePath(modelFile)
            module = LiteModuleLoader.load(modelPath)
            vocab = loadVocab(vocabFile)
            idToToken = vocab.entries.associate { (k, v) -> v to k }
            loadedModelName = modelFile
            loadErrorMessage = null
        } catch (t: Throwable) {
            // UnsatisfiedLinkError, OutOfMemoryError 등 Error 계열까지 안전하게 방어
            module = null
            loadErrorMessage = t.message ?: t.javaClass.simpleName
        }
    }

    private fun assetFilePath(assetName: String): String {
        val file = File(appContext.filesDir, assetName)
        if (file.exists() && file.length() > 0) return file.absolutePath
        appContext.assets.open(assetName).use { input ->
            FileOutputStream(file).use { output ->
                input.copyTo(output)
            }
        }
        return file.absolutePath
    }

    private fun loadVocab(assetName: String): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        appContext.assets.open(assetName).bufferedReader().useLines { lines ->
            lines.forEachIndexed { idx, token ->
                map[token.trim()] = idx
            }
        }
        return map
    }

    fun analyze(sender: String, message: String): InferenceResult {
        if (isPyTorchModelLoaded) {
            try {
                return synchronized(inferenceLock) {
                    runPyTorchTripleHeadInference(sender, message)
                }
            } catch (t: Throwable) {
                return runFallbackInference(sender, message, "PyTorch 추론 예외(${t.javaClass.simpleName}) -> Fallback")
            }
        }
        return runFallbackInference(sender, message, "Demo Fallback")
    }

    fun predictReplyStyleFromText(text: String): ReplyStyle {
        if (!isPyTorchModelLoaded || text.isBlank()) return ReplyStyle.NONE
        return try {
            synchronized(inferenceLock) {
                runPyTorchTripleHeadInference("", text).replyStyle
            }
        } catch (_: Throwable) {
            ReplyStyle.NONE
        }
    }

    private fun wordPieceTokenize(text: String, maxTokens: Int): List<Int> {
        val unkId = vocab["[UNK]"] ?: 1
        val result = mutableListOf<Int>()
        val words = text.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }

        for (word in words) {
            if (result.size >= maxTokens) break
            val direct = vocab[word]
            if (direct != null) {
                result.add(direct)
                continue
            }
            var start = 0
            var isBad = false
            val subTokens = mutableListOf<Int>()
            while (start < word.length) {
                var end = word.length
                var curId: Int? = null
                while (start < end) {
                    var substr = word.substring(start, end)
                    if (start > 0) substr = "##$substr"
                    val id = vocab[substr]
                    if (id != null) {
                        curId = id
                        break
                    }
                    end--
                }
                if (curId == null) {
                    isBad = true
                    break
                }
                subTokens.add(curId)
                start = end
            }
            if (isBad) {
                result.add(unkId)
            } else {
                for (id in subTokens) {
                    if (result.size >= maxTokens) break
                    result.add(id)
                }
            }
        }
        return result
    }

    private fun runPyTorchTripleHeadInference(sender: String, text: String): InferenceResult {
        val maxLen = 64
        val clsId = vocab["[CLS]"] ?: 2
        val sepId = vocab["[SEP]"] ?: 3
        val padId = vocab["[PAD]"] ?: 0

        val ids = LongArray(maxLen) { padId.toLong() }
        val mask = LongArray(maxLen) { 0L }

        val tokenIds = wordPieceTokenize(text, maxLen - 2)
        ids[0] = clsId.toLong()
        mask[0] = 1L

        var pos = 1
        for (tid in tokenIds) {
            if (pos >= maxLen - 1) break
            ids[pos] = tid.toLong()
            mask[pos] = 1L
            pos++
        }
        if (pos < maxLen) {
            ids[pos] = sepId.toLong()
            mask[pos] = 1L
        }
        val validTokenCount = pos

        val inputIdsTensor = Tensor.fromBlob(ids, longArrayOf(1, maxLen.toLong()))
        val maskTensor = Tensor.fromBlob(mask, longArrayOf(1, maxLen.toLong()))

        val rawOutput = module!!.forward(IValue.from(inputIdsTensor), IValue.from(maskTensor))

        // Head 1: Intent (0: APPOINTMENT, 1: ETA_QUERY, 2: CHITCHAT)
        val intentTensor = if (rawOutput.isTuple) rawOutput.toTuple()[0].toTensor() else rawOutput.toTensor()
        val intentProbs = softmax(intentTensor.dataAsFloatArray)
        val intentIdx = intentProbs.indices.maxByOrNull { intentProbs[it] } ?: 2
        val intent = when (intentIdx) {
            0 -> MessageIntent.APPOINTMENT
            1 -> MessageIntent.ETA_QUERY
            else -> MessageIntent.CHITCHAT
        }
        val confidence = intentProbs[intentIdx]

        // Head 2: Slot NER (7 BIO tags)
        var nerDate = ""
        var nerTime = ""
        var nerLoc = ""
        if (rawOutput.isTuple && rawOutput.toTuple().size >= 2) {
            val nerTensor = rawOutput.toTuple()[1].toTensor()
            val nerData = nerTensor.dataAsFloatArray
            val numTags = nerTags.size
            if (nerData.size >= maxLen * numTags) {
                val dateTokens = mutableListOf<String>()
                val timeTokens = mutableListOf<String>()
                val locTokens = mutableListOf<String>()

                for (i in 1 until validTokenCount) {
                    val base = i * numTags
                    var bestTag = 0
                    var bestVal = nerData[base]
                    for (t in 1 until numTags) {
                        if (nerData[base + t] > bestVal) {
                            bestVal = nerData[base + t]
                            bestTag = t
                        }
                    }
                    val tok = idToToken[ids[i].toInt()] ?: continue
                    when (nerTags[bestTag]) {
                        "B-DATE", "I-DATE" -> dateTokens.add(tok)
                        "B-TIME", "I-TIME" -> timeTokens.add(tok)
                        "B-LOC", "I-LOC" -> locTokens.add(tok)
                    }
                }
                nerDate = cleanKoreanParticle(reconstructWordPiece(dateTokens))
                nerTime = cleanKoreanParticle(reconstructWordPiece(timeTokens))
                nerLoc = cleanKoreanParticle(reconstructWordPiece(locTokens))
            }
        }

        // Head 3: Reply Style (5 classes)
        var replyStyle = ReplyStyle.NONE
        if (rawOutput.isTuple && rawOutput.toTuple().size >= 3) {
            val styleTensor = rawOutput.toTuple()[2].toTensor()
            val styleProbs = softmax(styleTensor.dataAsFloatArray)
            val styleIdx = styleProbs.indices.maxByOrNull { styleProbs[it] } ?: 4
            replyStyle = when (styleIdx) {
                0 -> ReplyStyle.FRIEND_NORMAL
                1 -> ReplyStyle.FRIEND_URGENT
                2 -> ReplyStyle.POLITE_FORMAL
                3 -> ReplyStyle.CLOSE_ARRIVAL
                else -> ReplyStyle.NONE
            }
        }

        val finalLoc = if (nerLoc.isNotBlank()) nerLoc else extractLocationRegex(text)
        val combinedTimeHint = listOf(nerDate, nerTime).filter { it.isNotBlank() }.joinToString(" ").ifBlank { text }
        val timeMillis = extractTimeMillis(combinedTimeHint, text)
        val title = if (finalLoc != "미정") {
            if (sender.isNotBlank()) "$finalLoc 약속 ($sender)" else "$finalLoc 약속"
        } else {
            if (sender.isNotBlank()) "$sender 약속" else "새 약속"
        }

        return InferenceResult(
            intent = intent,
            confidence = confidence,
            replyStyle = replyStyle,
            engineName = "On-device 3-Head PyTorch (${loadedModelName ?: "KoELECTRA"})",
            extractedDateText = nerDate,
            extractedTimeText = nerTime,
            extractedLocation = finalLoc,
            extractedTimeMillis = timeMillis,
            extractedTitle = title
        )
    }

    private fun reconstructWordPiece(tokens: List<String>): String {
        val sb = StringBuilder()
        for (tok in tokens) {
            if (tok == "[UNK]" || tok == "[PAD]" || tok == "[CLS]" || tok == "[SEP]") continue
            if (tok.startsWith("##")) {
                sb.append(tok.removePrefix("##"))
            } else {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(tok)
            }
        }
        return sb.toString().trim()
    }

    private fun cleanKoreanParticle(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length <= 2) return trimmed
        return trimmed.replace(Regex("""(앞에서|근처에서|쪽에서|에서|으로|까지|부터|로|에|을|를|이|가|쯤)$"""), "").trim()
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val maxVal = logits.maxOrNull() ?: 0f
        val exps = logits.map { exp((it - maxVal).toDouble()).toFloat() }
        val sum = exps.sum().takeIf { it > 0f } ?: 1f
        return exps.map { it / sum }.toFloatArray()
    }

    private fun runFallbackInference(sender: String, text: String, engine: String): InferenceResult {
        val etaKeywords = listOf("어디쯤", "어디야", "ㅇㄷ", "언제 와", "언제와", "몇 분", "얼마나 걸려", "도착")
        val planKeywords = listOf("만나", "약속", "회의", "팀플", "보자", "모이", "저녁", "점심", "카페", "밥 먹", "술")
        val trapKeywords = listOf("취소", "못 놀", "못 가", "치과", "병원")

        val intent: MessageIntent
        val confidence: Float
        val style: ReplyStyle

        when {
            etaKeywords.any { text.contains(it) } -> {
                intent = MessageIntent.ETA_QUERY
                confidence = 0.94f
                style = EtaReplyGenerator.resolveStyle(planTitle = "", sender = sender, incomingMessage = text)
            }
            trapKeywords.any { text.contains(it) } -> {
                intent = MessageIntent.CHITCHAT
                confidence = 0.92f
                style = ReplyStyle.NONE
            }
            planKeywords.any { text.contains(it) } -> {
                intent = MessageIntent.APPOINTMENT
                confidence = 0.95f
                style = ReplyStyle.NONE
            }
            else -> {
                intent = MessageIntent.CHITCHAT
                confidence = 0.91f
                style = ReplyStyle.NONE
            }
        }

        val loc = extractLocationRegex(text)
        val timeMillis = extractTimeMillis(text, text)
        val title = if (loc != "미정") "$loc 약속 ($sender)" else "$sender 약속"

        return InferenceResult(
            intent = intent,
            confidence = confidence,
            replyStyle = style,
            engineName = engine,
            extractedDateText = "",
            extractedTimeText = "",
            extractedLocation = loc,
            extractedTimeMillis = timeMillis,
            extractedTitle = title
        )
    }

    private fun extractLocationRegex(text: String): String {
        val regex = Regex("""([가-힣A-Za-z0-9]{2,10})(역|카페|캠퍼스|학교|도서관|공원|광장|백화점|극장|식당)""")
        val match = regex.find(text)
        if (match != null) return cleanKoreanParticle(match.value)

        val knownSpots = listOf("강남", "홍대", "신촌", "잠실", "판교", "명동", "건대", "성수", "여의도", "김포공항", "서울역")
        val found = knownSpots.firstOrNull { text.contains(it) }
        return found ?: "미정"
    }

    private fun extractTimeMillis(primaryText: String, fullText: String): Long {
        val src = "$primaryText $fullText"
        val cal = Calendar.getInstance()

        // 1) "12월 8일", "12/8", "8일" 같은 명시적 날짜 우선 파싱
        val monthDayRegex = Regex("""(\d{1,2})\s*(?:월|/)\s*(\d{1,2})\s*일?""")
        val dayOnlyRegex = Regex("""(\d{1,2})\s*일""")

        val mdMatch = monthDayRegex.find(src)
        val dMatch = dayOnlyRegex.find(src)

        when {
            mdMatch != null -> {
                val month = (mdMatch.groupValues[1].toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)).coerceIn(1, 12)
                val day = (mdMatch.groupValues[2].toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)).coerceIn(1, 31)
                cal.set(Calendar.MONTH, month - 1)
                cal.set(Calendar.DAY_OF_MONTH, day)
            }
            dMatch != null -> {
                val day = (dMatch.groupValues[1].toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)).coerceIn(1, 31)
                cal.set(Calendar.DAY_OF_MONTH, day)
            }
            src.contains("모레") -> cal.add(Calendar.DAY_OF_YEAR, 2)
            src.contains("내일") -> cal.add(Calendar.DAY_OF_YEAR, 1)
            src.contains("담주") || src.contains("다음주") || src.contains("다음 주") -> cal.add(Calendar.DAY_OF_YEAR, 7)
        }

        // 2) 시간 파싱
        val hourRegex = Regex("""(오전|오후|저녁|아침|밤)?\s*(\d{1,2})시\s*(\d{1,2}분|반)?""")
        val match = hourRegex.find(src)
        if (match != null) {
            val period = match.groupValues[1]
            var hour = match.groupValues[2].toIntOrNull() ?: 14
            val minStr = match.groupValues[3]
            val minute = when {
                minStr == "반" -> 30
                minStr.endsWith("분") -> minStr.replace("분", "").toIntOrNull() ?: 0
                else -> 0
            }
            if ((period == "오후" || period == "저녁" || period == "밤") && hour in 1..11) {
                hour += 12
            } else if (period.isEmpty() && hour in 1..7) {
                hour += 12
            }
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
        } else {
            cal.add(Calendar.HOUR_OF_DAY, 3)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
        }

        // 명시적 날짜가 없을 때만 과거 시간 보정
        if (mdMatch == null && dMatch == null && cal.timeInMillis < System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
