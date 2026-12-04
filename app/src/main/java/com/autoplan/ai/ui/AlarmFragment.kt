package com.autoplan.ai.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.autoplan.ai.alarm.SmartAlarmScheduler
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.databinding.FragmentAlarmsBinding

class AlarmFragment : Fragment() {

    private var _binding: FragmentAlarmsBinding? = null
    private val binding get() = _binding!!
    private lateinit var repository: PlanRepository
    private lateinit var adapter: AlarmAdapter

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }

            if (pickedUri != null) {
                val ringtone = RingtoneManager.getRingtone(requireContext(), pickedUri)
                val title = ringtone?.getTitle(requireContext()) ?: "사용자 선택 알람음"
                repository.setAlarmSound(pickedUri.toString(), title)
                binding.tvCurrentAlarmSound.text = title
                Toast.makeText(requireContext(), "알람 소리가 '$title'(으)로 변경되었습니다.", Toast.LENGTH_SHORT).show()
            } else {
                repository.setAlarmSound("", "기본 알람음")
                binding.tvCurrentAlarmSound.text = "기본 알람음"
                Toast.makeText(requireContext(), "기본 알람음으로 설정되었습니다.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAlarmsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repository = PlanRepository(requireContext())

        adapter = AlarmAdapter(emptyList()) { plan, enabled ->
            val updated = plan.copy(alarmEnabled = enabled)
            repository.updatePlan(updated)
            val appCtx = requireContext().applicationContext
            if (enabled) {
                SmartAlarmScheduler.schedule(appCtx, updated)
                Toast.makeText(requireContext(), "알람이 켜졌습니다 (${updated.formattedAlarmDate()} ${updated.formattedAlarmTime()})", Toast.LENGTH_SHORT).show()
            } else {
                SmartAlarmScheduler.cancel(appCtx, updated.id)
                Toast.makeText(requireContext(), "알람이 꺼졌습니다.", Toast.LENGTH_SHORT).show()
            }
            refreshUi()
        }

        binding.rvAlarms.layoutManager = LinearLayoutManager(requireContext())
        binding.rvAlarms.adapter = adapter

        binding.btnPickAlarmSound.setOnClickListener {
            val currentUriStr = repository.getAlarmSoundUri()
            val existingUri: Uri? = if (currentUriStr.isNotBlank()) {
                Uri.parse(currentUriStr)
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            }

            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "AUTO PLAN AI 알람 소리 선택")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
            }
            ringtonePickerLauncher.launch(intent)
        }

        binding.btnQuickTestAlarm.setOnClickListener {
            val next = repository.getNextUpcomingPlan()
            SmartAlarmScheduler.scheduleTestAlarm(requireContext(), next, delaySeconds = 5)
            Toast.makeText(requireContext(), "5초 뒤 선택한 소리로 전체화면 알람이 울립니다!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        if (!isAdded || _binding == null) return
        binding.tvCurrentAlarmSound.text = repository.getAlarmSoundTitle()
        val plans = repository.getPlans()
        adapter.submitList(plans)
        binding.tvAlarmCount.text = "${plans.size}건"
        binding.tvEmptyAlarms.visibility = if (plans.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
