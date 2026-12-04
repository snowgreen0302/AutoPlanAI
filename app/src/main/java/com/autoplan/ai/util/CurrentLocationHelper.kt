package com.autoplan.ai.util

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class ResolvedOrigin(
    val label: String,
    val lat: Double,
    val lon: Double,
    val isCurrentGps: Boolean
)

/**
 * 실시간 현재 위치(FUSED / GPS / 네트워크) 조회 헬퍼.
 * - Android 12(API 31)+: Google 지도와 동일한 FUSED_PROVIDER 최우선 조회
 * - 실패 또는 구버전: GPS / NETWORK / PASSIVE 순으로 최신 좌표 조회
 * - 수신 불가 시 기본 출발지(집 주소)로 안전하게 Fallback
 */
object CurrentLocationHelper {

    @SuppressLint("MissingPermission")
    suspend fun getCurrentOrFallback(
        context: Context,
        fallbackLabel: String,
        fallbackLat: Double,
        fallbackLon: Double
    ): ResolvedOrigin = withContext(Dispatchers.IO) {
        if (!PermissionHelper.hasLocationPermission(context)) {
            return@withContext ResolvedOrigin(fallbackLabel, fallbackLat, fallbackLon, false)
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext ResolvedOrigin(fallbackLabel, fallbackLat, fallbackLon, false)

        // 1) Android 11(R)+ 실시간 현재 위치 요청 (Android 12+는 FUSED_PROVIDER 최우선)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val providers = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)
            ) {
                providers.add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                providers.add(LocationManager.GPS_PROVIDER)
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                providers.add(LocationManager.NETWORK_PROVIDER)
            }

            for (provider in providers) {
                val freshLoc = withTimeoutOrNull(2500L) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        try {
                            lm.getCurrentLocation(provider, signal, context.mainExecutor) { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                        } catch (_: Exception) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (freshLoc != null) {
                    return@withContext ResolvedOrigin(
                        label = "현재 위치 (GPS)",
                        lat = freshLoc.latitude,
                        lon = freshLoc.longitude,
                        isCurrentGps = true
                    )
                }
            }
        }

        // 2) 최근 캐시된 위치 중 가장 최신 값 선택 (FUSED_PROVIDER 포함)
        val bestLast = getBestLastKnownLocation(lm)
        if (bestLast != null) {
            return@withContext ResolvedOrigin(
                label = "현재 위치 (최근 GPS)",
                lat = bestLast.latitude,
                lon = bestLast.longitude,
                isCurrentGps = true
            )
        }

        // 3) 수신 불가 시 집 주소로 Fallback
        ResolvedOrigin(fallbackLabel, fallbackLat, fallbackLon, false)
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(lm: LocationManager): Location? {
        val providers = mutableListOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            providers.add(0, LocationManager.FUSED_PROVIDER)
        }
        var best: Location? = null
        for (p in providers) {
            val loc = try {
                lm.getLastKnownLocation(p)
            } catch (_: Exception) {
                null
            } ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }
}
