package com.autoplan.ai.transit

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class TransitEstimate(
    val durationMinutes: Int,
    val distanceKm: Double,
    val transferCount: Int,
    val fareWon: Int,
    val routeShort: String,
    val routeDetail: String,
    val isLiveTmap: Boolean
)

object TmapTransitService {

    /**
     * 주소 또는 장소명을 위도/경도로 변환합니다.
     * 1순위: Tmap POI 통합검색 API (apiKey가 있을 때)
     * 2순위: 안드로이드 내장 Geocoder
     * 3순위: 국내 주요 지역 기본 좌표
     */
    suspend fun resolveCoordinates(
        context: Context,
        apiKey: String,
        query: String
    ): Pair<Double, Double> = withContext(Dispatchers.IO) {
        if (apiKey.isNotBlank() && query.isNotBlank()) {
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = URL("https://apis.openapi.sk.com/tmap/pois?version=1&searchKeyword=$encoded&count=1")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("appKey", apiKey)
                    setRequestProperty("Accept", "application/json")
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                if (conn.responseCode == 200) {
                    val res = conn.inputStream.bufferedReader().readText()
                    val pois = JSONObject(res)
                        .optJSONObject("searchPoiInfo")
                        ?.optJSONObject("pois")
                        ?.optJSONArray("poi")
                    if (pois != null && pois.length() > 0) {
                        val first = pois.getJSONObject(0)
                        val lat = first.optString("frontLat").toDoubleOrNull()
                            ?: first.optString("noorLat").toDoubleOrNull()
                        val lon = first.optString("frontLon").toDoubleOrNull()
                            ?: first.optString("noorLon").toDoubleOrNull()
                        if (lat != null && lon != null) {
                            return@withContext Pair(lat, lon)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        try {
            @Suppress("DEPRECATION")
            val list = Geocoder(context, Locale.KOREA).getFromLocationName(query, 1)
            if (!list.isNullOrEmpty()) {
                return@withContext Pair(list[0].latitude, list[0].longitude)
            }
        } catch (_: Exception) {
        }

        fallbackCoords(query)
    }

    private fun fallbackCoords(place: String): Pair<Double, Double> = when {
        place.contains("강남") -> Pair(37.4979, 127.0276)
        place.contains("홍대") -> Pair(37.5572, 126.9245)
        place.contains("신촌") -> Pair(37.5551, 126.9368)
        place.contains("여의도") -> Pair(37.5216, 126.9242)
        place.contains("잠실") -> Pair(37.5133, 127.1001)
        place.contains("판교") -> Pair(37.3947, 127.1112)
        place.contains("서울역") -> Pair(37.5547, 126.9707)
        place.contains("김포") || place.contains("사우") -> Pair(37.6152, 126.7156)
        else -> Pair(37.5665, 126.9780)
    }

    /**
     * 설정된 기본 출발지(집 주소) → 목적지 간의 Tmap 대중교통 경로 및 환승 정보를 가져옵니다.
     */
    suspend fun estimatePublicTransit(
        context: Context,
        apiKey: String,
        originAddress: String,
        originLat: Double,
        originLon: Double,
        destinationName: String
    ): TransitEstimate = withContext(Dispatchers.IO) {
        val (endLat, endLon) = resolveCoordinates(context, apiKey, destinationName)

        if (apiKey.isNotBlank()) {
            try {
                val url = URL("https://apis.openapi.sk.com/transit/routes")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("appKey", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val body = JSONObject().apply {
                    put("startX", originLon.toString())
                    put("startY", originLat.toString())
                    put("endX", endLon.toString())
                    put("endY", endLat.toString())
                    put("count", 1)
                    put("lang", 0)
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                if (conn.responseCode == 200) {
                    val response = conn.inputStream.bufferedReader().readText()
                    val json = JSONObject(response)
                    val itineraries = json.optJSONObject("metaData")
                        ?.optJSONObject("plan")
                        ?.optJSONArray("itineraries")

                    if (itineraries != null && itineraries.length() > 0) {
                        val best = itineraries.getJSONObject(0)
                        val totalSec = best.optInt("totalTime", 1800)
                        val totalDistM = best.optInt("totalDistance", 10000)
                        val transferCount = best.optInt("transferCount", 0)
                        val fare = best.optJSONObject("fare")
                            ?.optJSONObject("regular")
                            ?.optInt("totalFare", 1500) ?: 1500

                        val legs = best.optJSONArray("legs")
                        val shortParts = mutableListOf<String>()
                        val detailLines = mutableListOf<String>()

                        if (legs != null) {
                            for (i in 0 until legs.length()) {
                                val leg = legs.getJSONObject(i)
                                val mode = leg.optString("mode", "WALK")
                                val sec = leg.optInt("sectionTime", 60)
                                val mins = (sec / 60).coerceAtLeast(1)
                                val startName = leg.optJSONObject("start")?.optString("name", "") ?: ""
                                val endName = leg.optJSONObject("end")?.optString("name", "") ?: ""
                                val route = leg.optString("route", "")

                                val stepNum = i + 1
                                when (mode) {
                                    "WALK" -> {
                                        detailLines.add("${stepNum}. [도보] 약 ${mins}분 이동")
                                    }
                                    "BUS" -> {
                                        val label = if (route.isNotBlank()) "버스 $route" else "버스"
                                        shortParts.add(label)
                                        detailLines.add("${stepNum}. [$label] $startName → $endName (${mins}분)")
                                    }
                                    "SUBWAY" -> {
                                        val label = if (route.isNotBlank()) "지하철 $route" else "지하철"
                                        shortParts.add(label)
                                        detailLines.add("${stepNum}. [$label] $startName → $endName (${mins}분)")
                                    }
                                    else -> {
                                        val label = if (route.isNotBlank()) "$mode $route" else mode
                                        shortParts.add(label)
                                        detailLines.add("${stepNum}. [$label] $startName → $endName (${mins}분)")
                                    }
                                }
                            }
                        }

                        val totalMin = (totalSec / 60).coerceAtLeast(5)
                        val km = Math.round((totalDistM / 1000.0) * 10.0) / 10.0
                        val shortStr = if (shortParts.isNotEmpty()) {
                            "${shortParts.joinToString(" → ")} · 환승 ${transferCount}회"
                        } else {
                            "도보 이동 · ${totalMin}분"
                        }

                        return@withContext TransitEstimate(
                            durationMinutes = totalMin,
                            distanceKm = km,
                            transferCount = transferCount,
                            fareWon = fare,
                            routeShort = shortStr,
                            routeDetail = detailLines.joinToString("\n"),
                            isLiveTmap = true
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Tmap API 키 미입력 또는 오프라인 시연용 현실적 경로 예시
        val originLabel = originAddress.ifBlank { "기본 출발지" }
        val (mins, transfer, fare, shortDesc, detailDesc) = when {
            destinationName.contains("강남") -> DemoRoute(
                54, 1, 2100,
                "김포골드라인 → 지하철 9호선 · 환승 1회",
                "1. [도보] $originLabel → 인근 정류장/역 (5분)\n2. [지하철 김포골드라인] 출발역 → 김포공항역 (14분)\n3. [지하철 9호선 급행] 김포공항역 → 신논현/강남역 (31분)\n4. [도보] 강남역 → 목적지 (4분)"
            )
            destinationName.contains("홍대") -> DemoRoute(
                39, 1, 1750,
                "김포골드라인 → 공항철도 · 환승 1회",
                "1. [도보] $originLabel → 인근 역 (5분)\n2. [지하철 김포골드라인] 출발역 → 김포공항역 (14분)\n3. [지하철 공항철도] 김포공항역 → 홍대입구역 (15분)\n4. [도보] 홍대입구역 → 목적지 (5분)"
            )
            destinationName.contains("여의도") -> DemoRoute(
                36, 1, 1650,
                "김포골드라인 → 지하철 9호선 · 환승 1회",
                "1. [도보] $originLabel → 인근 역 (5분)\n2. [지하철 김포골드라인] 출발역 → 김포공항역 (14분)\n3. [지하철 9호선 급행] 김포공항역 → 여의도역 (13분)\n4. [도보] 여의도역 → 목적지 (4분)"
            )
            else -> DemoRoute(
                34, 1, 1550,
                "시내버스 → 지하철 환승 · 환승 1회",
                "1. [도보] $originLabel → 인근 버스정류장 (4분)\n2. [버스] 출발 정류장 → 환승역 (13분)\n3. [지하철] 환승역 → $destinationName (13분)\n4. [도보] 하차 후 목적지 이동 (4분)"
            )
        }
        val km = Math.round((mins * 0.45) * 10.0) / 10.0
        TransitEstimate(mins, km, transfer, fare, shortDesc, detailDesc, false)
    }

    private data class DemoRoute(
        val mins: Int,
        val transfer: Int,
        val fare: Int,
        val shortDesc: String,
        val detailDesc: String
    )
}
