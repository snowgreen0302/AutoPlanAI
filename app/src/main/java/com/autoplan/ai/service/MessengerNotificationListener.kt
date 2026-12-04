package com.autoplan.ai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.autoplan.ai.BuildConfig
import com.autoplan.ai.MainActivity
import com.autoplan.ai.R
import com.autoplan.ai.ai.AppointmentClassifier
import com.autoplan.ai.ai.EtaReplyGenerator
import com.autoplan.ai.ai.MessageIntent
import com.autoplan.ai.alarm.SmartAlarmScheduler
import com.autoplan.ai.calendar.CalendarSyncHelper
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.data.PlanRepository
import com.autoplan.ai.transit.TmapTransitService
import com.autoplan.ai.util.CurrentLocationHelper
import com.autoplan.ai.widget.AutoPlanWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class MessengerNotificationListener : NotificationListenerService() {

    private val targetPackages = setOf(
        "com.kakao.talk",
        "com.discord",
        "com.samsung.android.messaging",
        "com.google.android.apps.messaging"
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: PlanRepository

    // 최근 15초 내 동일 메시지 중복 처리 방지 캐시
    private val recentMessageCache = ConcurrentHashMap<String, Long>()
    private val dedupeWindowMillis = 15_000L

    override fun onCreate() {
        super.onCreate()
        repository = PlanRepository(applicationContext)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName !in targetPackages) return

            val notification = sbn.notification ?: return

            // 1) 그룹 요약 알림 및 상시 표시(진행 중) 알림 무시
            if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

            val extras = notification.extras ?: return
            val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            val message = (if (!bigText.isNullOrBlank()) bigText else normalText) ?: return

            if (sender.isBlank() || message.isBlank()) return

            // 2) 최근 15초 내 동일 알림 중복 차단
            val dedupeKey = "${sbn.packageName}|$sender|$message"
            val now = System.currentTimeMillis()
            val lastSeen = recentMessageCache[dedupeKey]
            if (lastSeen != null && (now - lastSeen) < dedupeWindowMillis) {
                return
            }
            recentMessageCache[dedupeKey] = now
            pruneOldCache(now)

            val sourceLabel = when (sbn.packageName) {
                "com.kakao.talk" -> "카카오톡"
                "com.discord" -> "디스코드"
                else -> "문자"
            }

            serviceScope.launch {
                try {
                    val classifier = AppointmentClassifier.getInstance(applicationContext)
                    val result = classifier.analyze(sender, message)

                    when (result.intent) {
                        MessageIntent.APPOINTMENT -> {
                            val transit = TmapTransitService.estimatePublicTransit(
                                context = applicationContext,
                                apiKey = BuildConfig.TMAP_API_KEY,
                                originAddress = repository.getHomeAddress(),
                                originLat = repository.getHomeLat(),
                                originLon = repository.getHomeLon(),
                                destinationName = result.extractedLocation
                            )
                            val plan = PlanItem(
                                title = result.extractedTitle,
                                relation = "AUTO",
                                originAddress = repository.getHomeAddress().ifBlank { "기본 출발지" },
                                location = result.extractedLocation,
                                appointmentTimeMillis = result.extractedTimeMillis,
                                prepMinutes = repository.getPrepMinutes(),
                                transitMinutes = transit.durationMinutes,
                                bufferMinutes = 10,
                                transitRouteShort = transit.routeShort,
                                transitRouteDetail = transit.routeDetail,
                                transferCount = transit.transferCount,
                                fareWon = transit.fareWon,
                                sourceApp = sourceLabel,
                                originalMessage = message,
                                confidence = result.confidence
                            )
                            val calId = CalendarSyncHelper.syncEvent(applicationContext, plan)
                            val savedPlan = plan.copy(calendarEventId = calId)
                            repository.savePlan(savedPlan)
                            SmartAlarmScheduler.schedule(applicationContext, savedPlan)
                            AutoPlanWidgetProvider.refreshAllWidgets(applicationContext)

                            // 앱이 꺼져 있어도 자동 등록 결과를 알림으로 안내
                            showAutoRegisteredNotification(savedPlan)
                        }
                        MessageIntent.ETA_QUERY -> {
                            val nextPlan = repository.getNextUpcomingPlan() ?: return@launch
                            val origin = CurrentLocationHelper.getCurrentOrFallback(
                                context = applicationContext,
                                fallbackLabel = repository.getHomeAddress(),
                                fallbackLat = repository.getHomeLat(),
                                fallbackLon = repository.getHomeLon()
                            )
                            val transit = TmapTransitService.estimatePublicTransit(
                                context = applicationContext,
                                apiKey = BuildConfig.TMAP_API_KEY,
                                originAddress = origin.label,
                                originLat = origin.lat,
                                originLon = origin.lon,
                                destinationName = nextPlan.location
                            )
                            val (_, replyText) = EtaReplyGenerator.generate(
                                planTitle = nextPlan.title,
                                destination = nextPlan.location,
                                transit = transit,
                                relation = nextPlan.safeRelation,
                                sender = sender,
                                incomingMessage = message,
                                aiStyle = result.replyStyle
                            )
                            sendReplyViaRemoteInput(notification, replyText)
                        }
                        MessageIntent.CHITCHAT -> Unit
                    }
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun pruneOldCache(now: Long) {
        if (recentMessageCache.size > 50) {
            val iterator = recentMessageCache.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (now - entry.value > dedupeWindowMillis * 2) {
                    iterator.remove()
                }
            }
        }
    }

    private fun showAutoRegisteredNotification(plan: PlanItem) {
        try {
            val channelId = "auto_plan_bg_registered"
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "AUTO PLAN 일정 자동 등록 알림",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                manager.createNotificationChannel(channel)
            }

            val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                plan.id.toInt(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val body = "${plan.formattedAppointmentTime()} · ${plan.location} | 기상 ${plan.formattedAlarmTime()} · 출발 ${plan.formattedDepartureTime()}"
            val noti = NotificationCompat.Builder(applicationContext, channelId)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("[${plan.safeSourceApp}] 일정 자동 등록: ${plan.title}")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            manager.notify((plan.id % Int.MAX_VALUE).toInt(), noti)
        } catch (_: Exception) {
        }
    }

    private fun sendReplyViaRemoteInput(notification: Notification, replyText: String) {
        val actions = notification.actions ?: return
        for (action in actions) {
            val remoteInputs = action.remoteInputs ?: continue
            if (remoteInputs.isEmpty()) continue
            try {
                val replyIntent = Intent()
                val bundle = Bundle()
                for (ri in remoteInputs) {
                    bundle.putCharSequence(ri.resultKey, replyText)
                }
                RemoteInput.addResultsToIntent(remoteInputs, replyIntent, bundle)
                action.actionIntent.send(applicationContext, 0, replyIntent)
                return
            } catch (_: Exception) {
            }
        }
    }
}
