package dev.anix.dash.settings

import android.content.Context
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.theme.DashColors

/** Display settings, kept in shared preferences and mirrored into the state and the colours. */
object AppSettings {
    private const val PREFS = "settings"
    private const val KEY_LIGHT = "light_theme"
    private const val KEY_24H = "clock_24h"
    private const val KEY_HOLDER = "holder_reminder"
    private const val KEY_DIM = "dim_at_night"
    private const val KEY_LINE = "show_route_line"
    private const val KEY_RIDING = "riding_mode"
    private const val KEY_OVERSPEED = "overspeed_alert"
    private const val KEY_LIMIT = "speed_limit_kmh"
    private const val MIN_LIMIT = 20
    private const val MAX_LIMIT = 160
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = prefs()
        val light = p.getBoolean(KEY_LIGHT, false)
        val h24 = p.getBoolean(KEY_24H, android.text.format.DateFormat.is24HourFormat(context))
        DashColors.light = light
        DashRepository.update { it.copy(lightTheme = light, clock24 = h24, holderReminderOn = p.getBoolean(KEY_HOLDER, true),
            dimAtNight = p.getBoolean(KEY_DIM, true), showRouteLine = p.getBoolean(KEY_LINE, false),
            ridingModeOn = p.getBoolean(KEY_RIDING, true), overspeedOn = p.getBoolean(KEY_OVERSPEED, false),
            speedLimitKmh = p.getInt(KEY_LIMIT, 60)) }
    }

    fun setLight(on: Boolean) {
        prefs().edit().putBoolean(KEY_LIGHT, on).apply()
        DashColors.light = on
        DashRepository.update { it.copy(lightTheme = on) }
    }

    fun setClock24(on: Boolean) {
        prefs().edit().putBoolean(KEY_24H, on).apply()
        DashRepository.update { it.copy(clock24 = on) }
    }

    fun setHolderReminder(on: Boolean) {
        prefs().edit().putBoolean(KEY_HOLDER, on).apply()
        DashRepository.update { it.copy(holderReminderOn = on) }
    }

    fun setDimAtNight(on: Boolean) {
        prefs().edit().putBoolean(KEY_DIM, on).apply()
        DashRepository.update { it.copy(dimAtNight = on) }
    }

    fun setShowRouteLine(on: Boolean) {
        prefs().edit().putBoolean(KEY_LINE, on).apply()
        DashRepository.update { it.copy(showRouteLine = on) }
    }

    fun setRidingMode(on: Boolean) {
        prefs().edit().putBoolean(KEY_RIDING, on).apply()
        DashRepository.update { it.copy(ridingModeOn = on) }
    }

    fun setOverspeed(on: Boolean) {
        prefs().edit().putBoolean(KEY_OVERSPEED, on).apply()
        DashRepository.update { it.copy(overspeedOn = on) }
    }

    fun setSpeedLimit(kmh: Int) {
        val limit = kmh.coerceIn(MIN_LIMIT, MAX_LIMIT)
        prefs().edit().putInt(KEY_LIMIT, limit).apply()
        DashRepository.update { it.copy(speedLimitKmh = limit) }
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
