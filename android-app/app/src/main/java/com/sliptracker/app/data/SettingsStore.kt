package com.sliptracker.app.data

import android.content.Context

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("slip_tracker_prefs", Context.MODE_PRIVATE)

    var gasUrl: String
        get() = prefs.getString("gas_url", DEFAULT_GAS_URL) ?: DEFAULT_GAS_URL
        set(value) = prefs.edit().putString("gas_url", value.trim().trimEnd('/')).apply()

    var dashboardKey: String
        get() = prefs.getString("dashboard_key", "") ?: ""
        set(value) = prefs.edit().putString("dashboard_key", value.trim()).apply()

    var authToken: String
        get() = prefs.getString("auth_token", "") ?: ""
        set(value) = prefs.edit().putString("auth_token", value.trim()).apply()

    var workspaceName: String
        get() = prefs.getString("workspace_name", "") ?: ""
        set(value) = prefs.edit().putString("workspace_name", value.trim()).apply()

    var inviteCode: String
        get() = prefs.getString("invite_code", "") ?: ""
        set(value) = prefs.edit().putString("invite_code", value.trim()).apply()

    var senderName: String
        get() = prefs.getString("sender_name", "ปาล์ม") ?: "ปาล์ม"
        set(value) = prefs.edit().putString("sender_name", value.trim()).apply()

    var monthlyBudget: Double
        get() = prefs.getFloat("monthly_budget", 0f).toDouble()
        set(value) = prefs.edit().putFloat("monthly_budget", value.toFloat().coerceAtLeast(0f)).apply()

    var weeklyFoodBudget: Double
        get() = prefs.getFloat("weekly_food_budget", 0f).toDouble()
        set(value) = prefs.edit().putFloat("weekly_food_budget", value.toFloat().coerceAtLeast(0f)).apply()

    var autoNotifyEnabled: Boolean
        get() = prefs.getBoolean("auto_notify_enabled", false)
        set(value) = prefs.edit().putBoolean("auto_notify_enabled", value).apply()

    fun clearSession() {
        prefs.edit()
            .remove("auth_token")
            .remove("workspace_name")
            .remove("invite_code")
            .apply()
    }

    companion object {
        const val DEFAULT_GAS_URL = "https://sliptracker.maxnospalm.workers.dev"
    }
}
