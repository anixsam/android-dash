package dev.anix.dash

import android.app.Application
import dev.anix.dash.settings.AppSettings
import org.maplibre.android.MapLibre

class DashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this) // must run before any MapView is created
        AppSettings.init(this)
    }
}
