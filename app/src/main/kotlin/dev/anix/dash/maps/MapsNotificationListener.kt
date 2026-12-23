package dev.anix.dash.maps

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import android.content.Intent
import dev.anix.dash.MainActivity
import dev.anix.dash.protocol.Geo
import dev.anix.dash.protocol.LineMatch
import dev.anix.dash.protocol.MapsNavParser
import dev.anix.dash.state.DashRepository

/**
 * Reads Google Maps' ongoing navigation notification on the dash phone and turns it
 * into the green turn banner. Needs "Notification access" for Ride Dash.
 */
class MapsNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        activeNotifications?.filter(::isMapsNav)?.forEach(::read)
    }

    override fun onListenerDisconnected() { instance = null }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isMapsNav(sbn)) read(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (!isMapsNav(sbn)) return
        DashRepository.update {
            val s = if (it.googleStopped) it.copy(googleStopped = false, routeError = null) else it
            if (s.route != null) s else s.copy(nav = null, navIcon = null)
        }
        // Google ended navigation. Close to the destination it counts as arrived.
        val s = DashRepository.state.value
        val trip = s.googleTrip ?: return
        val here = s.position
        if (here != null && Geo.distance(here, trip.destination.location) < 300) {
            DashRepository.notifyLocal("You have arrived", trip.destination.name)
        }
        DashRepository.update { it.copy(googleTrip = null) }
    }

    private fun isMapsNav(sbn: StatusBarNotification) =
        sbn.packageName == MAPS_PACKAGE && sbn.isOngoing &&
            sbn.notification.category.let { it == null || it == Notification.CATEGORY_NAVIGATION }

    private fun read(sbn: StatusBarNotification) {
        val x = sbn.notification.extras
        val nav = MapsNavParser.parse(
            title = x.getCharSequence(Notification.EXTRA_TITLE),
            text = x.getCharSequence(Notification.EXTRA_TEXT),
            subText = x.getCharSequence(Notification.EXTRA_SUB_TEXT),
        )
        val icon = runCatching {
            sbn.notification.getLargeIcon()?.loadDrawable(this)?.toBitmap(96, 96)
        }.getOrNull()
        // The in-app route wins over Google Maps while it runs, and a trip stopped on the dash stays gone.
        DashRepository.update { if (it.route != null || it.googleStopped) it else it.copy(nav = nav, navIcon = icon) }
        val trip = DashRepository.state.value.googleTrip ?: return
        // Check our line against Google's trip length once, at the start.
        if (trip.lineOk == null && trip.line != null) {
            val googleM = LineMatch.parseDistance(nav?.remainingDistance)
            if (googleM != null) {
                val ok = LineMatch.agrees(trip.lineM, googleM)
                DashRepository.log("Route line ${if (ok) "matches" else "differs from"} Google (${trip.lineM.toInt()} m vs ${googleM.toInt()} m)")
                DashRepository.update { it.copy(googleTrip = it.googleTrip?.copy(lineOk = ok)) }
            }
        }
        // Google has started navigating: bring the dash back to the front; Maps keeps guiding behind it.
        if (!trip.returned) {
            DashRepository.update { it.copy(googleTrip = it.googleTrip?.copy(returned = true)) }
            if (!DashRepository.state.value.appVisible) runCatching {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
    }

    private fun navNotifications(): List<StatusBarNotification> =
        runCatching { activeNotifications?.filter(::isMapsNav) }.getOrNull().orEmpty()

    companion object {
        private const val MAPS_PACKAGE = "com.google.android.apps.maps"
        @Volatile private var instance: MapsNotificationListener? = null

        /** Whether Google Maps is navigating; null when the dash has no notification access. */
        fun isNavigating(): Boolean? = instance?.navNotifications()?.isNotEmpty()

        /** Presses "Exit navigation" on Google Maps' notification. False if there's no such button. */
        fun exitNavigation(): Boolean {
            val exit = instance?.navNotifications().orEmpty()
                .flatMap { it.notification.actions?.toList().orEmpty() }
                .firstOrNull { MapsNavParser.isExitAction(it.title) } ?: return false
            return runCatching { exit.actionIntent.send() }.isSuccess
        }
    }
}
