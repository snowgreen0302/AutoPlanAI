package com.autoplan.ai.ui

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.autoplan.ai.BuildConfig
import com.autoplan.ai.MainActivity
import com.autoplan.ai.ai.AppointmentClassifier
import com.autoplan.ai.ai.EtaReplyGenerator
import com.autoplan.ai.alarm.SmartAlarmScheduler
import com.autoplan.ai.calendar.CalendarSyncHelper
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.DialogAddPlanBinding
import com.autoplan.ai.databinding.FragmentHomeBinding
import com.autoplan.ai.transit.TmapTransitService
import com.autoplan.ai.util.CurrentLocationHelper
import com.autoplan.ai.widget.AutoPlanWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: PlanRepository
    private lateinit var adapter: PlanAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = PlanRepository(requireContext())

        adapter = PlanAdapter(
            items = emptyList(),
            onEdit = { item ->
                if (!repository.hasHomeAddress()) {
                    (activity as? MainActivity)?.showMissingHomeAddressDialog()
                    return@PlanAdapter
                }
                showAddOrEditPlanDialog(existingPlan = item)
            },
            onDelete = { item ->
                val appCtx = requireContext().applicationContext
                SmartAlarmScheduler.cancel(appCtx, item.id)
                CalendarSyncHelper.deleteEvent(appCtx, item.calendarEventId)
                repository.deletePlan(item.id)
                AutoPlanWidgetProvider.refreshAllWidgets(appCtx)
                refreshUi()
                Toast.makeText(requireContext(), "일정 및 예약 알람이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
            }
        )
        binding.rvPlans.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPlans.adapter = adapter

        binding.btnAddPlan.setOnClickListener {
            if (!repository.hasHomeAddress()) {
                (activity as? MainActivity)?.showMissingHomeAddressDialog()
                return@setOnClickListener
            }
            showAddOrEditPlanDialog(existingPlan = null)
        }

        binding.btnQuickEta.setOnClickListener {
            if (!repository.hasHomeAddress()) {
                (activity as? MainActivity)?.showMissingHomeAddressDialog()
                return@setOnClickListener
            }

            val next = repository.getNextUpcomingPlan()
            val planTitle = next?.title ?: "약속"
            val relation = next?.safeRelation ?: "AUTO"
            val dest = next?.location ?: "강남역"
            val appCtx = requireContext().applicationContext

            binding.btnQuickEta.isEnabled = false
            binding.btnQuickEta.text = "답변 생성 중..."

            lifecycleScope.launch {
                // 실시간 현재 위치(GPS) 우선 조회 -> 불가 시 집 주소 Fallback
                val origin = CurrentLocationHelper.getCurrentOrFallback(
                    context = appCtx,
                    fallbackLabel = repository.getHomeAddress(),
                    fallbackLat = repository.getHomeLat(),
                    fallbackLon = repository.getHomeLon()
                )
                val est = TmapTransitService.estimatePublicTransit(
                    context = appCtx,
                    apiKey = BuildConfig.TMAP_API_KEY,
                    originAddress = origin.label,
                    originLat = origin.lat,
                    originLon = origin.lon,
                    destinationName = dest
                )

                val aiStyle = withContext(Dispatchers.Default) {
                    AppointmentClassifier.getInstance(appCtx).predictReplyStyleFromText(planTitle)
                }

                if (!isAdded || _binding == null) return@launch

                val (finalStyle, autoReply) = EtaReplyGenerator.generate(
                    planTitle = planTitle,
                    destination = dest,
                    transit = est,
                    relation = relation,
                    aiStyle = aiStyle
                )

                binding.btnQuickEta.isEnabled = true
                binding.btnQuickEta.text = "위치 기반 ETA 자동 응답 시뮬레이션"

                AlertDialog.Builder(requireContext())
                    .setTitle("자동 응답 답변 (${finalStyle.labelKr} · ${if (origin.isCurrentGps) "현재 위치" else "집 기준"})")
                    .setMessage(autoReply)
                    .setPositiveButton("복사하기") { _, _ ->
                        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ETA 자동 응답", autoReply))
                        Toast.makeText(requireContext(), "답변이 클립보드에 복사되었습니다.", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        }
    }

    private fun showAddOrEditPlanDialog(existingPlan: PlanItem?) {
        val isEdit = existingPlan != null
        val dialogBinding = DialogAddPlanBinding.inflate(layoutInflater)

        val relationLabels = EtaReplyGenerator.relationOptions.map { it.second }
        val relationCodes = EtaReplyGenerator.relationOptions.map { it.first }
        val spinnerAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            relationLabels
        )
        dialogBinding.spinnerRelation.adapter = spinnerAdapter

        val selectedCal = Calendar.getInstance()
        if (existingPlan != null) {
            dialogBinding.etDialogTitle.setText(existingPlan.title)
            dialogBinding.etDialogLocation.setText(existingPlan.location)
            selectedCal.timeInMillis = existingPlan.appointmentTimeMillis
            val relIdx = relationCodes.indexOf(existingPlan.safeRelation).coerceAtLeast(0)
            dialogBinding.spinnerRelation.setSelection(relIdx)
        } else {
            selectedCal.add(Calendar.HOUR_OF_DAY, 3)
            selectedCal.set(Calendar.MINUTE, 0)
            selectedCal.set(Calendar.SECOND, 0)
            dialogBinding.spinnerRelation.setSelection(0)
        }

        val dateFmt = SimpleDateFormat("yyyy.MM.dd(E)", Locale.KOREA)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)

        fun updatePickerLabels() {
            dialogBinding.btnPickDate.text = dateFmt.format(selectedCal.time)
            dialogBinding.btnPickTime.text = timeFmt.format(selectedCal.time)
        }
        updatePickerLabels()

        dialogBinding.btnPickDate.setOnClickListener {
            DatePickerDialog(
                requireContext(),
                { _, year, month, day ->
                    selectedCal.set(Calendar.YEAR, year)
                    selectedCal.set(Calendar.MONTH, month)
                    selectedCal.set(Calendar.DAY_OF_MONTH, day)
                    updatePickerLabels()
                },
                selectedCal.get(Calendar.YEAR),
                selectedCal.get(Calendar.MONTH),
                selectedCal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        dialogBinding.btnPickTime.setOnClickListener {
            TimePickerDialog(
                requireContext(),
                { _, hour, minute ->
                    selectedCal.set(Calendar.HOUR_OF_DAY, hour)
                    selectedCal.set(Calendar.MINUTE, minute)
                    selectedCal.set(Calendar.SECOND, 0)
                    updatePickerLabels()
                },
                selectedCal.get(Calendar.HOUR_OF_DAY),
                selectedCal.get(Calendar.MINUTE),
                true
            ).show()
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(if (isEdit) "일정 수정 & 경로 재계산" else "새 일정 등록 & 자동 계산")
            .setView(dialogBinding.root)
            .setNegativeButton("취소", null)
            .setPositiveButton(if (isEdit) "수정 저장" else "등록 및 경로 계산", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val dest = dialogBinding.etDialogLocation.text.toString().trim()
                if (dest.isBlank()) {
                    dialogBinding.etDialogLocation.error = "목적지 장소를 입력해주세요."
                    dialogBinding.etDialogLocation.requestFocus()
                    return@setOnClickListener
                }
                val inputTitle = dialogBinding.etDialogTitle.text.toString().trim()
                val finalTitle = if (inputTitle.isNotBlank()) inputTitle else "$dest 약속"
                val selectedRelation = relationCodes.getOrElse(dialogBinding.spinnerRelation.selectedItemPosition) { "AUTO" }
                val appCtx = requireContext().applicationContext

                positiveBtn.isEnabled = false
                positiveBtn.text = "Tmap 계산 중..."

                lifecycleScope.launch {
                    val transit = TmapTransitService.estimatePublicTransit(
                        context = appCtx,
                        apiKey = BuildConfig.TMAP_API_KEY,
                        originAddress = repository.getHomeAddress(),
                        originLat = repository.getHomeLat(),
                        originLon = repository.getHomeLon(),
                        destinationName = dest
                    )
                    val prep = repository.getPrepMinutes()
                    val draftPlan = PlanItem(
                        id = existingPlan?.id ?: System.currentTimeMillis(),
                        title = finalTitle,
                        relation = selectedRelation,
                        originAddress = repository.getHomeAddress(),
                        location = dest,
                        appointmentTimeMillis = selectedCal.timeInMillis,
                        prepMinutes = prep,
                        transitMinutes = transit.durationMinutes,
                        bufferMinutes = 10,
                        transitRouteShort = transit.routeShort,
                        transitRouteDetail = transit.routeDetail,
                        transferCount = transit.transferCount,
                        fareWon = transit.fareWon,
                        sourceApp = existingPlan?.safeSourceApp ?: "직접 등록",
                        originalMessage = existingPlan?.safeOriginalMessage?.takeIf { it.isNotBlank() }
                            ?: "${dateFmt.format(selectedCal.time)} ${timeFmt.format(selectedCal.time)} $dest",
                        confidence = existingPlan?.confidence ?: 1.0f,
                        calendarEventId = existingPlan?.calendarEventId ?: -1L
                    )

                    // 스마트폰 기본 캘린더 자동 등록/수정
                    val calEventId = withContext(Dispatchers.IO) {
                        CalendarSyncHelper.syncEvent(appCtx, draftPlan)
                    }
                    val plan = draftPlan.copy(calendarEventId = calEventId)

                    if (isEdit) {
                        repository.updatePlan(plan)
                    } else {
                        repository.savePlan(plan)
                    }
                    SmartAlarmScheduler.schedule(appCtx, plan)
                    AutoPlanWidgetProvider.refreshAllWidgets(appCtx)

                    if (!isAdded || _binding == null) {
                        if (dialog.isShowing) dialog.dismiss()
                        return@launch
                    }

                    refreshUi()
                    val calTag = if (calEventId > 0L) " · 기본 캘린더 연동됨" else ""
                    val actionText = if (isEdit) "수정 완료!" else "등록 완료!"
                    Toast.makeText(
                        requireContext(),
                        "$actionText 기상 ${plan.formattedAlarmTime()} / 출발 ${plan.formattedDepartureTime()}$calTag",
                        Toast.LENGTH_LONG
                    ).show()
                    if (dialog.isShowing) dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        if (!isAdded || _binding == null) return
        val plans = repository.getPlans()
        adapter.submitList(plans)
        binding.tvPlanCount.text = "${plans.size}건"

        val homeAddr = repository.getHomeAddress()
        val next = repository.getNextUpcomingPlan()
        if (next != null) {
            binding.tvHeroSource.text = if (next.safeSourceApp == "직접 등록") "직접 등록 일정" else "${next.safeSourceApp} 자동 감지"
            binding.tvHeroTitle.text = next.title
            binding.tvHeroLocationTime.text = "${next.formattedAppointmentTime()} · ${next.location} (출발 ${next.formattedDepartureTime()})"
            binding.tvHeroPrep.text = "${next.prepMinutes}분"
            binding.tvHeroTransit.text = "${next.transitMinutes}분"
            binding.tvHeroAlarm.text = next.formattedAlarmTime()

            val fareText = if (next.fareWon > 0) " · 약 ${next.fareWon}원" else ""
            binding.tvHeroRouteMeta.text = "여유 ${next.safeBufferMinutes}분 · 환승 ${next.transferCount}회$fareText"
            binding.tvHeroOriginDest.text = "${next.safeOriginAddress.ifBlank { homeAddr.ifBlank { "기본 출발지" } }} → ${next.location}"
            binding.tvHeroRouteSteps.text = next.safeTransitRouteDetail.ifBlank { next.safeTransitRouteShort }
        } else {
            binding.tvHeroSource.text = "감지 대기 중"
            binding.tvHeroTitle.text = "등록된 다음 일정이 없습니다"
            binding.tvHeroLocationTime.text = "+ 일정 추가 또는 AI 시뮬레이터로 테스트해보세요"
            binding.tvHeroPrep.text = "${repository.getPrepMinutes()}분"
            binding.tvHeroTransit.text = "--분"
            binding.tvHeroAlarm.text = "--:--"
            binding.tvHeroRouteMeta.text = "출발지 기준"
            binding.tvHeroOriginDest.text = if (homeAddr.isNotBlank()) {
                "기본 출발지: $homeAddr"
            } else {
                "기본 출발지가 설정되지 않았습니다 (에이전트 설정 필요)"
            }
            binding.tvHeroRouteSteps.text = "일정을 추가하거나 약속이 감지되면 Tmap 대중교통 경로(버스/지하철 노선 및 환승 방식)가 여기에 표시됩니다."
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
