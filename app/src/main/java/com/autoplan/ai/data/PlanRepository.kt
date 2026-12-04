package com.autoplan.ai.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class PlanRepository(context: Context) {
    private val prefs = context.getSharedPreferences("auto_plan_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getPlans(): MutableList<PlanItem> {
        val json = prefs.getString("plans_json", null) ?: return mutableListOf()
        return try {
            val type = object : TypeToken<MutableList<PlanItem>>() {}.type
            val list: MutableList<PlanItem> = gson.fromJson(json, type) ?: mutableListOf()
            list.map { it.sanitized() }.sortedBy { it.appointmentTimeMillis }.toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun savePlan(plan: PlanItem) {
        val list = getPlans()
        list.add(plan.sanitized())
        val sorted = list.sortedBy { it.appointmentTimeMillis }
        prefs.edit().putString("plans_json", gson.toJson(sorted)).apply()
    }

    fun updatePlan(updatedPlan: PlanItem) {
        val clean = updatedPlan.sanitized()
        val list = getPlans().map { if (it.id == clean.id) clean else it }
        val sorted = list.sortedBy { it.appointmentTimeMillis }
        prefs.edit().putString("plans_json", gson.toJson(sorted)).apply()
    }

    fun deletePlan(planId: Long) {
        val list = getPlans().filter { it.id != planId }
        prefs.edit().putString("plans_json", gson.toJson(list)).apply()
    }

    fun getNextUpcomingPlan(): PlanItem? {
        val now = System.currentTimeMillis()
        val plans = getPlans()
        return plans.firstOrNull { it.appointmentTimeMillis > now } ?: plans.firstOrNull()
    }

    fun isOnboardingCompleted(): Boolean =
        prefs.getBoolean("onboarding_completed", false) && hasHomeAddress()

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean("onboarding_completed", completed).apply()
    }

    fun getUserName(): String = prefs.getString("user_name", "") ?: ""

    fun setUserName(name: String) {
        prefs.edit().putString("user_name", name.trim()).apply()
    }

    fun getPrepMinutes(): Int = prefs.getInt("prep_minutes", 40)

    fun setPrepMinutes(minutes: Int) {
        prefs.edit().putInt("prep_minutes", minutes).apply()
    }

    fun getHomeAddress(): String = prefs.getString("home_address", "") ?: ""

    fun hasHomeAddress(): Boolean = getHomeAddress().isNotBlank()

    fun getHomeLat(): Double = Double.fromBits(prefs.getLong("home_lat", java.lang.Double.doubleToRawLongBits(37.6152)))

    fun getHomeLon(): Double = Double.fromBits(prefs.getLong("home_lon", java.lang.Double.doubleToRawLongBits(126.7156)))

    fun setHomeLocation(address: String, lat: Double, lon: Double) {
        prefs.edit()
            .putString("home_address", address.trim())
            .putLong("home_lat", java.lang.Double.doubleToRawLongBits(lat))
            .putLong("home_lon", java.lang.Double.doubleToRawLongBits(lon))
            .apply()
    }

    // 사용자 지정 알람음 URI 및 이름
    fun getAlarmSoundUri(): String = prefs.getString("alarm_sound_uri", "") ?: ""

    fun getAlarmSoundTitle(): String = prefs.getString("alarm_sound_title", "기본 알람음") ?: "기본 알람음"

    fun setAlarmSound(uri: String, title: String) {
        prefs.edit()
            .putString("alarm_sound_uri", uri)
            .putString("alarm_sound_title", title.ifBlank { "기본 알람음" })
            .apply()
    }
}
