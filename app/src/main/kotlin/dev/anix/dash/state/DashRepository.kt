package dev.anix.dash.state

import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.Place
import dev.anix.dash.protocol.RemoteCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the screen can ask the service to do. Set by [dev.anix.dash.service.DashService] while it runs. */
interface DashActions {
    fun acceptCall(uid: Long)
    fun declineCall(uid: Long)
    fun clearNotification(uid: Long)
    fun media(command: RemoteCommand)
    /** Restart advertising and try the saved phone again. */
    fun reconnect()
    /** Connect to a phone from the recent list now, and make it the one the dash reconnects to. */
    fun useDevice(address: String)
    /** Stop using the saved phone. Unpairing itself happens in Android's Bluetooth settings. */
    fun forget()
    /** Drop a phone from the recent list. */
    fun forgetRecent(address: String)
}

/** What to do with a shared place: show it, start after a Cancel countdown, or start now. */
enum class ShareMode { PREVIEW, COUNTDOWN, NOW }

/** Map and routing requests from the screen. Set by the service's NavEngine. */
interface NavActions {
    fun search(query: String)
    fun clearSearch()
    /** Route to [place], through [stops] in order. */
    fun navigateTo(place: Place, stops: List<Place> = emptyList())
    fun stopNavigation()
    fun setHome(place: Place)
    fun goHome()
    /** Handle shared text or a link (geo:, map URL, coordinates). */
    fun openShared(text: String, mode: ShareMode = ShareMode.PREVIEW)
    /** Start routes from locations in iPhone messages without a tap (after a short Cancel window). */
    fun setAutoRoute(on: Boolean)
    fun cancelPending()
    /** Show a place (dropped pin, recent) with Go / Set Home, without starting a route. */
    fun preview(place: Place)
    fun setVoice(on: Boolean)
    /** Plan routes for a car, a motorcycle or on foot. Re-plans a running route. */
    fun setTravelMode(mode: TravelMode)
    /** Navigate with Ride Dash's own routing or hand trips to Google Maps. */
    fun setNavApp(app: NavApp)
    /** Bring Google Maps (and its running navigation) to the front. */
    fun openGoogleNav()
    /** Download map, routing data and search index for [radiusKm] around the current position. */
    /** Download [radiusKm] around [center], or around the current position when null. */
    fun downloadOffline(radiusKm: Int, center: LatLon? = null)
    fun cancelOfflineDownload()
    fun deleteOffline()
}

/**
 * The single source of truth. The service writes, the UI only reads [state]
 * and sends taps through [actions], so the screen can be recreated at any
 * time without touching the iPhone link.
 */
object DashRepository {
    private val _state = MutableStateFlow(DashState())
    val state: StateFlow<DashState> = _state.asStateFlow()

    @Volatile var actions: DashActions? = null
    @Volatile var nav: NavActions? = null

    fun update(block: (DashState) -> DashState) = _state.update(block)

    // --- calls -----------------------------------------------------------
    fun showCall(call: CallInfo) = update { it.copy(call = call, activeCall = null) }
    fun hideCall() = update { s -> s.copy(call = s.call?.copy(hidden = true)) }
    fun answered(call: CallInfo) = update { it.copy(activeCall = ActiveCall(call.caller, System.currentTimeMillis())) }
    fun clearActiveCall() = update { it.copy(activeCall = null) }
    fun endCall(uid: Long) = update { s -> if (s.call?.uid == uid) s.copy(call = null) else s }

    // --- toasts ----------------------------------------------------------
    private val inboxIds = java.util.concurrent.atomic.AtomicLong()

    fun pushToast(t: ToastInfo) = update { s ->
        val item = InboxItem(inboxIds.incrementAndGet(), t, System.currentTimeMillis())
        s.copy(
            toasts = (s.toasts.filterNot { it.uid == t.uid } + t).takeLast(MAX_TOASTS),
            inbox = (listOf(item) + s.inbox.filterNot { !it.stale && it.toast.uid == t.uid }).take(MAX_INBOX),
            unread = s.unread + 1,
        )
    }

    /**
     * A notification that was already on the iPhone when it connected: into the list only,
     * no bubble and no unread count, replacing the stale copy from the last link if any.
     */
    fun addQuiet(t: ToastInfo) = update { s ->
        val same = { i: InboxItem -> i.toast.uid == t.uid || (i.stale && i.toast.appName == t.appName && i.toast.title == t.title && i.toast.message == t.message) }
        val item = InboxItem(inboxIds.incrementAndGet(), t, System.currentTimeMillis())
        s.copy(inbox = (s.inbox.filterNot(same) + item).take(MAX_INBOX))
    }

    /** The iPhone removed it (read or cleared there): drop the bubble and the list entry. */
    fun removedOnIphone(uid: Long) = update { s ->
        s.copy(toasts = s.toasts.filterNot { it.uid == uid }, inbox = s.inbox.filterNot { !it.stale && it.toast.uid == uid })
    }

    /** A note from the dash itself (arrived, stop reached): a bubble and a list entry. */
    fun notifyLocal(title: String, message: String) = pushToast(
        ToastInfo(uid = -System.nanoTime(), appName = "Ride Dash", title = title, message = message, canClear = false, clearLabel = ""),
    )

    fun removeFromInbox(id: Long) = update { s -> s.copy(inbox = s.inbox.filterNot { it.id == id }) }
    fun clearInbox() = update { it.copy(inbox = emptyList(), unread = 0) }
    fun markInboxRead() = update { it.copy(unread = 0) }

    /** After a reconnect iOS hands out new ids, so old entries can't be cleared on the iPhone any more. */
    fun inboxLinkLost() = update { s -> s.copy(inbox = s.inbox.map { it.copy(stale = true) }) }
    fun dismissToast(uid: Long) = update { s -> s.copy(toasts = s.toasts.filterNot { it.uid == uid }) }

    // --- debug log -------------------------------------------------------
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)
    fun log(line: String) {
        android.util.Log.d("Dash", line)
        update { s -> s.copy(log = (s.log + "${clock.format(Date())}  $line").takeLast(MAX_LOG)) }
    }

    private const val MAX_TOASTS = 5
    private const val MAX_INBOX = 50
    private const val MAX_LOG = 50
}
