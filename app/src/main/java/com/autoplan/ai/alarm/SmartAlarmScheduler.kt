package com.autoplan.ai.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.autoplan.ai.data.PlanItem

object SmartAlarmScheduler {
    fun schedule(context: Context, plan: PlanItem) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // 1) 기상/준비 알람 (집 출발 알람 - 외출 준비 시간)
        scheduleSingle(
            context = context,
            alarmManager = alarmManager,
            requestCode = plan.id.toInt(),
            triggerAtMillis = plan.alarmTimeMillis,
            alarmType = "PREP",
            plan = plan
        )

        // 2) 집 출발 알람 (약속 시간 - (TMAP 대중교통 소요 시간 + 여유 10분))
        scheduleSingle(
            context = context,
            alarmManager = alarmManager,
            requestCode = plan.id.toInt() + 10000,
            triggerAtMillis = plan.departureTimeMillis,
            alarmType = "DEPART",
            plan = plan
        )
    }

    fun cancel(context: Context, planId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (reqCode in listOf(planId.toInt(), planId.toInt() + 10000)) {
            val intent = Intent(context, AlarmReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarmManager.cancel(pending)
                pending.cancel()
            }
        }
    }

    /** 시연/테스트용: 5초 뒤 소리·진동 알람 즉시 테스트 */
    fun scheduleTestAlarm(context: Context, plan: PlanItem?, delaySeconds: Int = 5) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("alarm_type", "TEST")
            putExtra("plan_title", plan?.title ?: "강남역 약속 (테스트)")
            putExtra("plan_location", plan?.location ?: "강남역")
            putExtra("prep_min", plan?.prepMinutes ?: 40)
            putExtra("transit_min", plan?.transitMinutes ?: 35)
            putExtra("route_short", plan?.safeTransitRouteShort ?: "지하철 9호선 급행")
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            999999,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + delaySeconds * 1000L
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }

    private fun scheduleSingle(
        context: Context,
        alarmManager: AlarmManager,
        requestCode: Int,
        triggerAtMillis: Long,
        alarmType: String,
        plan: PlanItem
    ) {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("alarm_type", alarmType)
            putExtra("plan_title", plan.title)
            putExtra("plan_location", plan.location)
            putExtra("prep_min", plan.prepMinutes)
            putExtra("transit_min", plan.transitMinutes)
            putExtra("route_short", plan.safeTransitRouteShort)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 10_000L)
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
        }
    }

    fun scheduleSnooze(
        context: Context,
        title: String,
        location: String,
        prep: Int,
        transit: Int,
        routeShort: String,
        minutes: Int = 5
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("alarm_type", "PREP")
            putExtra("plan_title", "$title (다시 알림)")
            putExtra("plan_location", location)
            putExtra("prep_min", prep)
            putExtra("transit_min", transit)
            putExtra("route_short", routeShort)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            888888,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }
}
