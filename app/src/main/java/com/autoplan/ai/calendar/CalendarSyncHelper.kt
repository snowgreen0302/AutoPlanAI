package com.autoplan.ai.calendar

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import com.autoplan.ai.data.PlanItem
import com.autoplan.ai.util.PermissionHelper
import java.util.TimeZone

object CalendarSyncHelper {

    /**
     * 스마트폰에 등록된 쓰기 가능한 기본 캘린더 ID를 찾습니다.
     */
    private fun findPrimaryCalendarId(context: Context): Long? {
        if (!PermissionHelper.hasCalendarPermission(context)) return null

        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

        var fallbackId: Long? = null
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val isPrimary = cursor.getInt(1) == 1
                    if (isPrimary) return id
                    if (fallbackId == null) fallbackId = id
                }
            }
        } catch (_: Exception) {
        }
        return fallbackId
    }

    /**
     * 기본 캘린더에 일정을 자동 등록하거나 기존 일정을 수정합니다.
     * 성공 시 캘린더 Event ID(> 0)를 반환하고, 실패(권한 없음/계정 없음 등) 시 -1L을 반환합니다.
     */
    fun syncEvent(context: Context, plan: PlanItem): Long {
        if (!PermissionHelper.hasCalendarPermission(context)) return -1L
        val calId = findPrimaryCalendarId(context) ?: return -1L

        val description = buildString {
            appendLine("[AUTO PLAN AI 자동 등록]")
            appendLine("• 출발지: ${plan.safeOriginAddress.ifBlank { "기본 출발지" }}")
            appendLine("• 추천 경로: ${plan.safeTransitRouteShort} (약 ${plan.transitMinutes}분)")
            appendLine("• 기상/준비 알람: ${plan.formattedAlarmTime()} | 집 출발 알람: ${plan.formattedDepartureTime()}")
            if (plan.safeOriginalMessage.isNotBlank()) {
                appendLine("• 원문: ${plan.safeOriginalMessage}")
            }
        }.trim()

        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, plan.appointmentTimeMillis)
            put(CalendarContract.Events.DTEND, plan.appointmentTimeMillis + 60 * 60_000L)
            put(CalendarContract.Events.TITLE, plan.title)
            put(CalendarContract.Events.EVENT_LOCATION, plan.location)
            put(CalendarContract.Events.DESCRIPTION, description)
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }

        return try {
            if (plan.calendarEventId > 0L) {
                val updateUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, plan.calendarEventId)
                val updatedRows = context.contentResolver.update(updateUri, values, null, null)
                if (updatedRows > 0) {
                    plan.calendarEventId
                } else {
                    val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                    uri?.lastPathSegment?.toLongOrNull() ?: -1L
                }
            } else {
                val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                uri?.lastPathSegment?.toLongOrNull() ?: -1L
            }
        } catch (_: Exception) {
            -1L
        }
    }

    /**
     * 앱에서 일정을 삭제할 때 기본 캘린더에 등록된 이벤트도 함께 삭제합니다.
     */
    fun deleteEvent(context: Context, eventId: Long) {
        if (eventId <= 0L || !PermissionHelper.hasCalendarPermission(context)) return
        try {
            val deleteUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            context.contentResolver.delete(deleteUri, null, null)
        } catch (_: Exception) {
        }
    }

    /**
     * 스마트폰 기본 캘린더 앱을 엽니다.
     */
    fun openDefaultCalendar(context: Context, timeMillis: Long = System.currentTimeMillis()): Boolean {
        return try {
            val builder = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            ContentUris.appendId(builder, timeMillis)
            val intent = Intent(Intent.ACTION_VIEW).setData(builder.build()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
