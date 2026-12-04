package com.autoplan.ai.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.autoplan.ai.R

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmType = intent.getStringExtra("alarm_type") ?: "PREP"
        val title = intent.getStringExtra("plan_title") ?: "약속 알림"
        val location = intent.getStringExtra("plan_location") ?: ""
        val prep = intent.getIntExtra("prep_min", 40)
        val transit = intent.getIntExtra("transit_min", 30)
        val routeShort = intent.getStringExtra("route_short") ?: ""

        // 실제 알람음 + 진동 시작
        AlarmSoundManager.start(context)

        val channelId = "auto_plan_smart_alarm_v2"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "AUTO PLAN 스마트 알람",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                setSound(null, null) // AlarmSoundManager가 USAGE_ALARM으로 직접 재생
            }
            manager.createNotificationChannel(channel)
        }

        val notiId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()

        val (notiTitle, notiBody) = when (alarmType) {
            "DEPART" -> "지금 집에서 출발하세요! ($title)" to "목적지: $location | 이동 ${transit}분 + 여유 10분 ($routeShort)"
            "TEST" -> "AUTO PLAN 알람 테스트 ($title)" to "소리·진동이 정상 울리고 있습니다. '알람 끄기'를 눌러 종료하세요."
            else -> "지금 외출 준비를 시작하세요! ($title)" to "목적지: $location | 준비 ${prep}분 + 이동 ${transit}분 + 여유 10분 역산"
        }

        // '알람 끄기' 버튼 및 알림 삭제(스와이프) Intent
        val stopIntent = Intent(context, AlarmStopReceiver::class.java).apply {
            putExtra("notification_id", notiId)
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            context,
            notiId,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 알림 탭 시 전체 알람 화면 열기
        val alertIntent = Intent(context, AlarmAlertActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("notification_id", notiId)
            putExtra("alarm_type", alarmType)
            putExtra("plan_title", title)
            putExtra("plan_location", location)
            putExtra("prep_min", prep)
            putExtra("transit_min", transit)
            putExtra("route_short", routeShort)
        }
        val alertPendingIntent = PendingIntent.getActivity(
            context,
            notiId + 1,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(notiTitle)
            .setContentText(notiBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notiBody))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(alertPendingIntent)
            .setFullScreenIntent(alertPendingIntent, true)
            .setDeleteIntent(stopPendingIntent)
            .addAction(R.drawable.ic_alarm, "알람 끄기", stopPendingIntent)
            .build()

        manager.notify(notiId, notification)
    }
}
