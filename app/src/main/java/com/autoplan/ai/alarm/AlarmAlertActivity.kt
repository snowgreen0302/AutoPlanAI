package com.autoplan.ai.alarm

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.autoplan.ai.databinding.ActivityAlarmAlertBinding

class AlarmAlertActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAlarmAlertBinding
    private var notificationId: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAlarmAlertBinding.inflate(layoutInflater)
        setContentView(binding.root)

        notificationId = intent.getIntExtra("notification_id", -1)
        val alarmType = intent.getStringExtra("alarm_type") ?: "PREP"
        val planTitle = intent.getStringExtra("plan_title") ?: "약속 알림"
        val location = intent.getStringExtra("plan_location") ?: ""
        val prep = intent.getIntExtra("prep_min", 40)
        val transit = intent.getIntExtra("transit_min", 30)
        val routeShort = intent.getStringExtra("route_short") ?: ""

        binding.tvAlertBadge.text = when (alarmType) {
            "DEPART" -> "집 출발 알람"
            "TEST" -> "스마트 알람 테스트"
            else -> "기상 · 외출 준비 알람"
        }

        binding.tvAlertHeadline.text = when (alarmType) {
            "DEPART" -> "지금 집에서 출발하세요!"
            "TEST" -> "알람 소리·진동 테스트 중!"
            else -> "지금 외출 준비를 시작하세요!"
        }

        binding.tvAlertPlanTitle.text = planTitle
        binding.tvAlertDetail.text = buildString {
            if (location.isNotBlank()) appendLine("목적지: $location")
            appendLine("준비 ${prep}분 + 대중교통 ${transit}분 + 여유 10분 역산")
            if (routeShort.isNotBlank()) append("추천 경로: $routeShort")
        }.trim()

        binding.btnSnoozeAlarm.setOnClickListener {
            SmartAlarmScheduler.scheduleSnooze(this, planTitle, location, prep, transit, routeShort, minutes = 5)
            Toast.makeText(this, "5분 뒤에 다시 알려드릴게요!", Toast.LENGTH_SHORT).show()
            stopAndFinish()
        }

        binding.btnDismissAlarm.setOnClickListener {
            stopAndFinish()
        }
    }

    private fun stopAndFinish() {
        AlarmSoundManager.stop()
        if (notificationId != -1) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(notificationId)
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        AlarmSoundManager.stop()
    }
}
