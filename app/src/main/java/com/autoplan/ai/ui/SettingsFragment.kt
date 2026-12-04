package com.autoplan.ai.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.autoplan.ai.BuildConfig
import com.autoplan.ai.MainActivity
import com.autoplan.ai.OnboardingActivity
import com.autoplan.ai.R
import com.autoplan.ai.alarm.SmartAlarmScheduler
import com.autoplan.ai.calendar.CalendarSyncHelper
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.FragmentSettingsBinding
import com.autoplan.ai.transit.TmapTransitService
import com.autoplan.ai.util.PermissionHelper
import com.autoplan.ai.widget.AutoPlanWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: PlanRepository

    companion object {
        private const val ARG_FOCUS_HOME = "focus_home"

        fun newInstance(focusHomeAddress: Boolean = false): SettingsFragment {
            return SettingsFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_FOCUS_HOME, focusHomeAddress)
                }
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = PlanRepository(requireContext())

        val currentPrep = repository.getPrepMinutes()
        binding.tvPrepMinutesValue.text = "${currentPrep}분"
        binding.seekPrepMinutes.progress = (currentPrep - 10).coerceIn(0, 110)
        binding.etUserName.setText(repository.getUserName())
        binding.etHomeAddress.setText(repository.getHomeAddress())
        updateHomeStatusText()
        updateTmapStatusText()

        binding.seekPrepMinutes.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvPrepMinutesValue.text = "${progress + 10}분"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        binding.btnSaveSettings.setOnClickListener {
            val userName = binding.etUserName.text.toString().trim()
            val mins = binding.seekPrepMinutes.progress + 10
            val address = binding.etHomeAddress.text.toString().trim()

            if (address.isBlank()) {
                Toast.makeText(requireContext(), "기본 출발지(집 주소)를 입력해주세요!", Toast.LENGTH_SHORT).show()
                binding.etHomeAddress.requestFocus()
                return@setOnClickListener
            }

            val prevAddress = repository.getHomeAddress().trim()
            val addressChanged = prevAddress != address
            val appCtx = requireContext().applicationContext

            repository.setUserName(userName)
            repository.setPrepMinutes(mins)

            binding.btnSaveSettings.isEnabled = false
            binding.btnSaveSettings.text = if (addressChanged) "출발지 및 기존 일정 재계산 중..." else "기존 일정·알람 반영 중..."

            lifecycleScope.launch {
                val (lat, lon) = TmapTransitService.resolveCoordinates(
                    appCtx,
                    BuildConfig.TMAP_API_KEY,
                    address
                )
                repository.setHomeLocation(address, lat, lon)
                repository.setOnboardingCompleted(true)

                // 기존 등록된 모든 일정에 새 준비 시간·출발지·경로·알람·캘린더 즉시 반영
                val existingPlans = repository.getPlans()
                for (plan in existingPlans) {
                    val updatedPlan = if (addressChanged) {
                        val transit = TmapTransitService.estimatePublicTransit(
                            context = appCtx,
                            apiKey = BuildConfig.TMAP_API_KEY,
                            originAddress = address,
                            originLat = lat,
                            originLon = lon,
                            destinationName = plan.location
                        )
                        plan.copy(
                            originAddress = address,
                            prepMinutes = mins,
                            transitMinutes = transit.durationMinutes,
                            transitRouteShort = transit.routeShort,
                            transitRouteDetail = transit.routeDetail,
                            transferCount = transit.transferCount,
                            fareWon = transit.fareWon
                        )
                    } else {
                        plan.copy(
                            originAddress = address,
                            prepMinutes = mins
                        )
                    }

                    val calId = withContext(Dispatchers.IO) {
                        CalendarSyncHelper.syncEvent(appCtx, updatedPlan)
                    }
                    val finalPlan = if (calId > 0L) updatedPlan.copy(calendarEventId = calId) else updatedPlan
                    repository.updatePlan(finalPlan)

                    if (finalPlan.alarmEnabled) {
                        SmartAlarmScheduler.schedule(appCtx, finalPlan)
                    }
                }

                AutoPlanWidgetProvider.refreshAllWidgets(appCtx)

                if (!isAdded || _binding == null) return@launch

                updateHomeStatusText()
                (activity as? MainActivity)?.updateHeaderStatus()
                binding.btnSaveSettings.isEnabled = true
                binding.btnSaveSettings.text = "집 주소 및 에이전트 설정 저장"

                val planMsg = if (existingPlans.isNotEmpty()) {
                    " (기존 일정 ${existingPlans.size}건 즉시 반영)"
                } else {
                    ""
                }
                Toast.makeText(
                    requireContext(),
                    "저장 완료! 출발지: $address · 준비시간 ${mins}분$planMsg",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        binding.btnBatteryOptimization.setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${requireContext().packageName}")
                }
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    Toast.makeText(requireContext(), "설정 > 앱 > AUTO PLAN AI > 배터리에서 '제한 없음'으로 변경해주세요.", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnGrantNotificationAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        binding.btnTestAlarm.setOnClickListener {
            val next = repository.getNextUpcomingPlan()
            SmartAlarmScheduler.scheduleTestAlarm(requireContext(), next, delaySeconds = 5)
            Toast.makeText(requireContext(), "5초 뒤 소리·진동 스마트 알람이 울립니다!", Toast.LENGTH_SHORT).show()
        }

        binding.btnOpenCalendar.setOnClickListener {
            val nextTime = repository.getNextUpcomingPlan()?.appointmentTimeMillis ?: System.currentTimeMillis()
            val opened = CalendarSyncHelper.openDefaultCalendar(requireContext(), nextTime)
            if (!opened) {
                Toast.makeText(requireContext(), "기본 캘린더 앱을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnReplayOnboarding.setOnClickListener {
            startActivity(Intent(requireContext(), OnboardingActivity::class.java))
        }

        if (arguments?.getBoolean(ARG_FOCUS_HOME, false) == true) {
            binding.etHomeAddress.post {
                binding.etHomeAddress.requestFocus()
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding.etHomeAddress, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun updateHomeStatusText() {
        if (repository.hasHomeAddress()) {
            val latStr = String.format("%.4f", repository.getHomeLat())
            val lonStr = String.format("%.4f", repository.getHomeLon())
            binding.tvHomeCoordStatus.text = "출발지 설정 완료: ${repository.getHomeAddress()} ($latStr, $lonStr)"
            binding.tvHomeCoordStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_green))
        } else {
            binding.tvHomeCoordStatus.text = "아직 기본 출발지가 설정되지 않았습니다."
            binding.tvHomeCoordStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_red))
        }
    }

    private fun updateTmapStatusText() {
        if (BuildConfig.TMAP_API_KEY.isNotBlank()) {
            binding.tvTmapStatus.text = "● Tmap 대중교통 API 키 연결됨 (local.properties 보안 주입)"
            binding.tvTmapStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_green))
        } else {
            binding.tvTmapStatus.text = "○ Tmap API 키 미설정 (local.properties에 TMAP_API_KEY 추가 시 실시간 연동)"
            binding.tvTmapStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            updateBatteryStatusText()
        }
    }

    private fun updateBatteryStatusText() {
        val ignored = PermissionHelper.isIgnoringBatteryOptimizations(requireContext())
        if (ignored) {
            binding.tvBatteryStatus.text = "● 백그라운드 배터리 제한 없음 설정 완료 (카톡·디스코드·문자 상시 감지)"
            binding.tvBatteryStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_green))
            binding.btnBatteryOptimization.text = "배터리 최적화 제외됨 ✓"
            binding.btnBatteryOptimization.isEnabled = false
        } else {
            binding.tvBatteryStatus.text = "○ 배터리 최적화 적용 중 (앱 종료 시 백그라운드 감지가 지연될 수 있음)"
            binding.tvBatteryStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_red))
            binding.btnBatteryOptimization.text = "배터리 최적화 제외 (백그라운드 유지)"
            binding.btnBatteryOptimization.isEnabled = true
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
