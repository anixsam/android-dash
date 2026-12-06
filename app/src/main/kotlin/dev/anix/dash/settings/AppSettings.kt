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
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        val p = prefs()
        val light = p.getBoolean(KEY_LIGHT, false)
        val h24 = p.getBoolean(KEY_24H, android.text.format.DateFormat.is24HourFormat(context))
        DashColors.light = light
        DashRepository.update { it.copy(lightTheme = light, clock24 = h24, holderReminderOn = p.getBoolean(KEY_HOLDER, true)) }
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

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
