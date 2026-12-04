package com.autoplan.ai.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.autoplan.ai.BuildConfig
import com.autoplan.ai.MainActivity
import com.autoplan.ai.ai.AppointmentClassifier
import com.autoplan.ai.ai.EtaReplyGenerator
import com.autoplan.ai.ai.MessageIntent
import com.autoplan.ai.alarm.SmartAlarmScheduler
import com.autoplan.ai.calendar.CalendarSyncHelper
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.FragmentAiLabBinding
import com.autoplan.ai.transit.TmapTransitService
import com.autoplan.ai.util.CurrentLocationHelper
import com.autoplan.ai.widget.AutoPlanWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AiLabFragment : Fragment() {

    private var _binding: FragmentAiLabBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: PlanRepository

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAiLabBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = PlanRepository(requireContext())

        binding.btnPreset1.setOnClickListener {
            binding.etSender.setText("박지훈")
            binding.etMessage.setText("내일 오후 3시에 강남역에서 만나서 프로젝트 회의하자!")
        }
        binding.btnPreset2.setOnClickListener {
            binding.etSender.setText("교수님")
            binding.etMessage.setText("지금 어디쯤 오고 있나요? 언제 도착할까요?")
        }
        binding.btnPreset3.setOnClickListener {
            binding.etSender.setText("이서연")
            binding.etMessage.setText("아 맞다 나 내일 오후 2시에 수원역 치과 예약 있어서 못 놀아 ㅠㅠ")
        }

        binding.btnAnalyze.setOnClickListener {
            if (!repository.hasHomeAddress()) {
                (activity as? MainActivity)?.showMissingHomeAddressDialog()
                return@setOnClickListener
            }

            val sender = binding.etSender.text.toString().ifBlank { "친구" }
            val msg = binding.etMessage.text.toString().trim()
            if (msg.isEmpty()) {
                Toast.makeText(requireContext(), "메시지 내용을 입력해주세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val appCtx = requireContext().applicationContext
            binding.btnAnalyze.isEnabled = false
            binding.btnAnalyze.text = "On-device AI 추론 중..."

            lifecycleScope.launch {
                val result = withContext(Dispatchers.Default) {
                    AppointmentClassifier.getInstance(appCtx).analyze(sender, msg)
                }

                if (!isAdded || _binding == null) return@launch

                binding.btnAnalyze.isEnabled = true
                binding.btnAnalyze.text = "On-device AI 추론 및 에이전트 실행"
                binding.cardAiResult.visibility = View.VISIBLE
                val pct = String.format("%.1f%%", result.confidence * 100f)
                binding.tvResultIntent.text = "${result.intent.labelKr} ($pct)"

                when (result.intent) {
                    MessageIntent.APPOINTMENT -> {
                        val transit = TmapTransitService.estimatePublicTransit(
                            context = appCtx,
                            apiKey = BuildConfig.TMAP_API_KEY,
                            originAddress = repository.getHomeAddress(),
                            originLat = repository.getHomeLat(),
                            originLon = repository.getHomeLon(),
                            destinationName = result.extractedLocation
                        )
                        val prep = repository.getPrepMinutes()
                        val plan = PlanItem(
                            title = result.extractedTitle,
                            relation = "AUTO",
                            originAddress = repository.getHomeAddress(),
                            location = result.extractedLocation,
                            appointmentTimeMillis = result.extractedTimeMillis,
                            prepMinutes = prep,
                            transitMinutes = transit.durationMinutes,
                            bufferMinutes = 10,
                            transitRouteShort = transit.routeShort,
                            transitRouteDetail = transit.routeDetail,
                            transferCount = transit.transferCount,
                            fareWon = transit.fareWon,
                            sourceApp = "AI 시뮬레이터",
                            originalMessage = msg,
                            confidence = result.confidence
                        )
                        val calId = withContext(Dispatchers.IO) { CalendarSyncHelper.syncEvent(appCtx, plan) }
                        val savedPlan = plan.copy(calendarEventId = calId)
                        repository.savePlan(savedPlan)
                        SmartAlarmScheduler.schedule(appCtx, savedPlan)
                        AutoPlanWidgetProvider.refreshAllWidgets(appCtx)

                        if (!isAdded || _binding == null) return@launch

                        val modeTag = if (transit.isLiveTmap) "Tmap 실시간 API" else "추정 경로"
                        val slotInfo = listOfNotNull(
                            result.extractedDateText.takeIf { it.isNotBlank() }?.let { "날짜=$it" },
                            result.extractedTimeText.takeIf { it.isNotBlank() }?.let { "시간=$it" },
                            "장소=${plan.location}"
                        ).joinToString(", ")

                        binding.tvResultDetail.text = """
                            • Head 2 (NER 슬롯): $slotInfo
                            • 출발지 → 목적지: ${plan.safeOriginAddress} → ${plan.location}
                            • 약속 시간: ${plan.formattedAppointmentTime()}
                            • 대중교통 ($modeTag): ${transit.durationMinutes}분 (${transit.distanceKm}km, 약 ${transit.fareWon}원)
                            • 이동 방식:
                            ${transit.routeDetail}
                            • 스마트 알람: 기상/준비 ${plan.formattedAlarmTime()} · 집 출발 ${plan.formattedDepartureTime()}
                            → 기본 캘린더 등록·알람 예약·홈 위젯이 자동 갱신되었습니다.
                        """.trimIndent()
                    }
                    MessageIntent.ETA_QUERY -> {
                        val nextPlan = repository.getNextUpcomingPlan()
                        val planTitle = nextPlan?.title ?: sender
                        val dest = nextPlan?.location ?: "강남역"
                        val origin = CurrentLocationHelper.getCurrentOrFallback(
                            context = appCtx,
                            fallbackLabel = repository.getHomeAddress(),
                            fallbackLat = repository.getHomeLat(),
                            fallbackLon = repository.getHomeLon()
                        )
                        val transit = TmapTransitService.estimatePublicTransit(
                            context = appCtx,
                            apiKey = BuildConfig.TMAP_API_KEY,
                            originAddress = origin.label,
                            originLat = origin.lat,
                            originLon = origin.lon,
                            destinationName = dest
                        )
                        if (!isAdded || _binding == null) return@launch

                        val (style, replyText) = EtaReplyGenerator.generate(
                            planTitle = planTitle,
                            destination = dest,
                            transit = transit,
                            relation = nextPlan?.safeRelation ?: "AUTO",
                            sender = sender,
                            incomingMessage = msg,
                            aiStyle = result.replyStyle
                        )
                        binding.tvResultDetail.text = """
                            • Head 3 (응답 스타일): ${style.labelKr}
                            • 출발 기준: ${origin.label}
                            • 기준 일정: $planTitle ($dest · 약 ${transit.distanceKm}km 남음)
                            • 자동 생성 응답:
                              "$replyText"
                        """.trimIndent()
                    }
                    MessageIntent.CHITCHAT -> {
                        binding.tvResultDetail.text = """
                            • Head 1 판단: 일상 대화 또는 함정 문장(Hard Negative)으로 분류되었습니다.
                            • 불필요한 일정 등록 및 알람 오작동을 차단했습니다.
                        """.trimIndent()
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
