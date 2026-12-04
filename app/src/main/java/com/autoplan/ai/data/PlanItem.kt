package com.autoplan.ai.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PlanItem(
    val id: Long = System.currentTimeMillis(),
    val title: String = "새 약속",
    val relation: String? = "AUTO",
    val originAddress: String? = "",
    val location: String = "미정",
    val appointmentTimeMillis: Long = System.currentTimeMillis(),
    val prepMinutes: Int = 40,
    val transitMinutes: Int = 30,
    val bufferMinutes: Int = 10,
    val transitRouteShort: String? = "대중교통 이동 경로",
    val transitRouteDetail: String? = "",
    val transferCount: Int = 0,
    val fareWon: Int = 0,
    val sourceApp: String? = "직접 등록",
    val originalMessage: String? = "",
    val confidence: Float = 1.0f,
    val calendarEventId: Long = -1L,
    val alarmEnabled: Boolean = true
) {
    val safeRelation: String
        get() = relation?.takeIf { it.isNotBlank() } ?: "AUTO"

    val safeOriginAddress: String
        get() = originAddress ?: ""

    val safeTransitRouteShort: String
        get() = transitRouteShort?.takeIf { it.isNotBlank() } ?: "대중교통 이동 경로"

    val safeTransitRouteDetail: String
        get() = transitRouteDetail ?: ""

    val safeSourceApp: String
        get() = sourceApp?.takeIf { it.isNotBlank() } ?: "직접 등록"

    val safeOriginalMessage: String
        get() = originalMessage ?: ""

    val safeBufferMinutes: Int
        get() = if (bufferMinutes <= 0) 10 else bufferMinutes

    /** 집 출발 알람: 약속 시간 - (TMAP 대중교통 소요 시간 + 지각 방지 여유 10분) */
    val departureTimeMillis: Long
        get() = appointmentTimeMillis - ((transitMinutes + safeBufferMinutes) * 60_000L)

    /** 기상/준비 알람: 집 출발 알람 - 사용자 외출 준비 시간 */
    val alarmTimeMillis: Long
        get() = departureTimeMillis - (prepMinutes * 60_000L)

    fun formattedAppointmentTime(): String {
        val sdf = SimpleDateFormat("M/d(E) HH:mm", Locale.KOREA)
        return sdf.format(Date(appointmentTimeMillis))
    }

    fun formattedAlarmDate(): String {
        val sdf = SimpleDateFormat("yyyy.MM.dd(E)", Locale.KOREA)
        return sdf.format(Date(alarmTimeMillis))
    }

    fun formattedDepartureTime(): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.KOREA)
        return sdf.format(Date(departureTimeMillis))
    }

    fun formattedAlarmTime(): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.KOREA)
        return sdf.format(Date(alarmTimeMillis))
    }

    fun relationDisplayName(): String = when (safeRelation) {
        "PROFESSOR" -> "교수님 (격식 존댓말)"
        "BOSS" -> "상사/업무 (격식 존댓말)"
        "SENIOR" -> "선배/지인 (부드러운 존댓말)"
        "FRIEND" -> "친구/동생 (편안한 반말)"
        "FAMILY" -> "가족 (다정한 말투)"
        else -> "AI 자동 판별"
    }

    fun sanitized(): PlanItem = copy(
        relation = safeRelation,
        originAddress = safeOriginAddress,
        transitRouteShort = safeTransitRouteShort,
        transitRouteDetail = safeTransitRouteDetail,
        sourceApp = safeSourceApp,
        originalMessage = safeOriginalMessage,
        bufferMinutes = safeBufferMinutes,
        calendarEventId = if (calendarEventId <= 0L) -1L else calendarEventId
    )
}
