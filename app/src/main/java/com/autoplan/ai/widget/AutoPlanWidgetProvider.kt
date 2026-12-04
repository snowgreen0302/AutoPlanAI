package com.autoplan.ai.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.autoplan.ai.PermissionGateActivity
import com.autoplan.ai.R
import com.autoplan.ai.data.PlanRepository

class AutoPlanWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            refreshAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.autoplan.ai.ACTION_REFRESH_WIDGET"

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, AutoPlanWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val repo = PlanRepository(context)
            val nextPlan = repo.getNextUpcomingPlan()
            val views = RemoteViews(context.packageName, R.layout.widget_auto_plan)

            if (nextPlan != null) {
                views.setTextViewText(R.id.widgetPlanTitle, nextPlan.title)
                views.setTextViewText(
                    R.id.widgetPlanMeta,
                    "${nextPlan.formattedAppointmentTime()} · ${nextPlan.location} (${nextPlan.transitMinutes}분)"
                )
                views.setTextViewText(
                    R.id.widgetAlarmTime,
                    "기상 ${nextPlan.formattedAlarmTime()} · 집 출발 ${nextPlan.formattedDepartureTime()}"
                )
            } else {
                views.setTextViewText(R.id.widgetPlanTitle, "예정된 스마트 일정이 없습니다")
                views.setTextViewText(R.id.widgetPlanMeta, "카카오톡·문자 약속 자동 감지 중")
                views.setTextViewText(R.id.widgetAlarmTime, "기상 --:-- · 집 출발 --:--")
            }

            val openAppIntent = Intent(context, PermissionGateActivity::class.java)
            val openPending = PendingIntent.getActivity(
                context, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, openPending)

            val refreshIntent = Intent(context, AutoPlanWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context, 1, refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRefreshBtn, refreshPending)

            manager.updateAppWidget(widgetId, views)
        }
    }
}
