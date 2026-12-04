package com.autoplan.ai.ai

import com.autoplan.ai.transit.TransitEstimate

enum class ReplyStyle(val labelKr: String) {
    FRIEND_NORMAL("친구 · 편안한 반말"),
    FRIEND_URGENT("친구 · 다급한 사과"),
    POLITE_FORMAL("격식체 · 정중한 존댓말"),
    CLOSE_ARRIVAL("근접 도착 안내"),
    NONE("응답 불필요")
}

object EtaReplyGenerator {

    val relationOptions: List<Pair<String, String>> = listOf(
        "AUTO" to "자동 판별 (AI + 일정 제목)",
        "PROFESSOR" to "교수님 (격식 존댓말)",
        "BOSS" to "상사 / 업무 관계자 (격식 존댓말)",
        "SENIOR" to "선배 / 지인 (부드러운 존댓말)",
        "FRIEND" to "친구 / 동생 (편안한 반말)",
        "FAMILY" to "가족 (다정한 말투)"
    )

    private val formalHonorifics = listOf(
        "교수님", "교수", "팀장님", "팀장", "부장님", "부장", "과장님", "과장",
        "차장님", "차장", "대리님", "대리", "대표님", "대표", "사장님", "사장",
        "선배님", "선배", "선생님", "선생", "원장님", "원장", "실장님", "실장",
        "감독님", "감독", "매니저님", "매니저", "강사님", "강사", "멘토님", "멘토",
        "면접", "미팅", "회의", "회사", "거래처", "클라이언트", "업무", "상담",
        "어머니", "아버지", "부모님", "할머니", "할아버지", "고모", "이모", "삼촌",
        "님"
    )

    private val urgentKeywords = listOf(
        "빨리", "지각", "늦", "언제와", "왜 안", "기다리", "급해", "얼른", "어디야"
    )

    fun resolveStyle(
        planTitle: String,
        relation: String = "AUTO",
        sender: String = "",
        incomingMessage: String = "",
        aiStyle: ReplyStyle = ReplyStyle.NONE,
        durationMinutes: Int = 30
    ): ReplyStyle {
        when (relation) {
            "PROFESSOR", "BOSS", "SENIOR" -> return ReplyStyle.POLITE_FORMAL
            "FRIEND", "FAMILY" -> {
                if (durationMinutes <= 10 || aiStyle == ReplyStyle.CLOSE_ARRIVAL) {
                    return ReplyStyle.CLOSE_ARRIVAL
                }
                if (aiStyle == ReplyStyle.FRIEND_URGENT || urgentKeywords.any { incomingMessage.contains(it) }) {
                    return ReplyStyle.FRIEND_URGENT
                }
                return ReplyStyle.FRIEND_NORMAL
            }
        }

        // AUTO 모드: 기존 AI Head 3 + 일정 제목/대화 분석
        val contextText = "$planTitle $sender $incomingMessage"
        val isFormalTarget = formalHonorifics.any { contextText.contains(it) } || aiStyle == ReplyStyle.POLITE_FORMAL

        if (isFormalTarget) {
            return ReplyStyle.POLITE_FORMAL
        }

        if (durationMinutes <= 10 || aiStyle == ReplyStyle.CLOSE_ARRIVAL) {
            return ReplyStyle.CLOSE_ARRIVAL
        }

        if (aiStyle == ReplyStyle.FRIEND_URGENT || urgentKeywords.any { incomingMessage.contains(it) }) {
            return ReplyStyle.FRIEND_URGENT
        }

        return ReplyStyle.FRIEND_NORMAL
    }

    private fun extractHonorificPrefix(planTitle: String, sender: String, relation: String): String {
        if (relation == "PROFESSOR") return "교수님, "
        if (relation == "SENIOR") return "선배님, "

        val combined = "$planTitle $sender"
        val directTitles = listOf(
            "교수님", "교수", "팀장님", "팀장", "부장님", "부장", "과장님", "과장",
            "대표님", "대표", "사장님", "사장", "선생님", "선배님", "선배",
            "원장님", "실장님", "멘토님", "어머니", "아버지", "부모님"
        )
        val matched = directTitles.firstOrNull { combined.contains(it) }
        if (matched != null) {
            val normalized = when {
                matched.endsWith("님") || matched in listOf("어머니", "아버지") -> matched
                else -> "${matched}님"
            }
            return "$normalized, "
        }
        return "안녕하세요, "
    }

    fun generate(
        planTitle: String,
        destination: String,
        transit: TransitEstimate,
        relation: String = "AUTO",
        sender: String = "",
        incomingMessage: String = "",
        aiStyle: ReplyStyle = ReplyStyle.NONE
    ): Pair<ReplyStyle, String> {
        val finalStyle = resolveStyle(
            planTitle = planTitle,
            relation = relation,
            sender = sender,
            incomingMessage = incomingMessage,
            aiStyle = aiStyle,
            durationMinutes = transit.durationMinutes
        )

        val routeClean = transit.routeShort.substringBefore(" ·").trim().ifBlank { "대중교통" }
        val mins = transit.durationMinutes
        val dist = transit.distanceKm

        // 가족 전용 다정한 톤
        if (relation == "FAMILY") {
            val reply = if (mins <= 10) {
                "거의 다 왔어! $destination 까지 약 ${mins}분 남았어. 곧 도착할게~"
            } else {
                "지금 출발해서 가고 있어! $routeClean 타고 $destination 까지 약 ${mins}분(${dist}km) 정도 걸릴 것 같아. 도착하면 연락할게!"
            }
            return Pair(finalStyle, reply)
        }

        // 선배/지인 전용 부드러운 존댓말(해요체)
        if (relation == "SENIOR") {
            val reply = if (mins <= 10) {
                "거의 다 도착했어요! $destination 까지 약 ${mins}분 남았어요. 곧 뵐게요!"
            } else {
                "지금 이동 중이에요! $routeClean 타고 $destination 까지 약 ${mins}분(${dist}km) 정도 걸릴 것 같아요. 도착하는 대로 연락드릴게요!"
            }
            return Pair(finalStyle, reply)
        }

        val isFormalContext = relation in listOf("PROFESSOR", "BOSS") ||
            formalHonorifics.any { "$planTitle $sender $incomingMessage".contains(it) } ||
            aiStyle == ReplyStyle.POLITE_FORMAL

        val reply = when (finalStyle) {
            ReplyStyle.POLITE_FORMAL -> {
                val prefix = extractHonorificPrefix(planTitle, sender, relation)
                if (mins <= 10) {
                    "${prefix}거의 다 도착했습니다. $destination 까지 약 ${mins}분 정도 남았습니다. 곧 뵙겠습니다."
                } else {
                    "${prefix}현재 이동 중입니다. $routeClean 이용하여 $destination 까지 약 ${mins}분(${dist}km) 정도 소요될 예정입니다. 도착하는 대로 다시 연락드리겠습니다."
                }
            }
            ReplyStyle.CLOSE_ARRIVAL -> {
                if (isFormalContext) {
                    val prefix = extractHonorificPrefix(planTitle, sender, relation)
                    "${prefix}거의 다 도착했습니다. $destination 까지 약 ${mins}분 남았습니다. 곧 뵙겠습니다."
                } else {
                    "거의 다 왔어! $destination 까지 약 ${mins}분(${dist}km) 남았어. 조금만 기다려줘!"
                }
            }
            ReplyStyle.FRIEND_URGENT -> {
                "미안해! 지금 최대한 빨리 가는 중이야 ㅠㅠ $routeClean 타고 $destination 까지 약 ${mins}분(${dist}km) 남았어! 최대한 서둘러서 갈게!"
            }
            ReplyStyle.FRIEND_NORMAL, ReplyStyle.NONE -> {
                "지금 이동 중이야! $routeClean 타고 $destination 까지 약 ${mins}분(${dist}km) 남았어. 곧 도착해!"
            }
        }

        return Pair(finalStyle, reply)
    }
}
