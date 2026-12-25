package dev.anix.dash.state

import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.NavInfo
import dev.anix.dash.protocol.Place
import dev.anix.dash.protocol.PlaybackState
import dev.anix.dash.protocol.RemoteCommand

/** Car and Bike (motorcycle) use roads; Bike also avoids expressways. Walk uses paths and footways. */
enum class TravelMode(val label: String) { CAR("Car"), BIKE("Bike"), WALK("Walk") }

enum class NavApp(val label: String) { DASH("Ride Dash"), GOOGLE("Google Maps") }

/** [stops] still ahead, in order. */
data class GoogleTrip(
    val destination: Place,
    val stops: List<Place>,
    val startedAtMs: Long,
    /** The dash's own line for the trip, drawn only while it matches Google's ([lineOk]). */
    val line: List<LatLon>? = null,
    val lineM: Double = 0.0,
    /** null until checked against Google's distance; false once it disagrees or we leave it. */
    val lineOk: Boolean? = null,
    /** The dash came back to the front after Google started navigating. */
    val returned: Boolean = false,
) {
    val shownLine get() = line?.takeIf { lineOk == true }
}

enum class LinkStatus { BLUETOOTH_OFF, WAITING_FOR_PHONE, CONNECTING, PAIRING, CONNECTED }

data class CallInfo(
    val uid: Long,
    val caller: String,
    val detail: String,      // "Mobile", or the subtitle iOS sends
    val startedAtMs: Long,
    val hidden: Boolean = false,
    val canAccept: Boolean = true,
    val canDecline: Boolean = true,
)

data class ActiveCall(val caller: String, val startedAtMs: Long)

data class ToastInfo(
    val uid: Long,
    val appName: String,
    val title: String,
    val message: String,
    val canClear: Boolean,
    val clearLabel: String,
    /** The notification's full text when it holds a map link or coordinates (offers Go). */
    val shareText: String? = null,
    /** The first web or geo: link in the notification, for "Open" / "Google Maps". */
    val link: String? = null,
) {
    val hasLocation get() = shareText != null
    /** The dash's own note (arrived, stop reached), not a message from the phone. */
    val fromDash get() = uid < 0
}

data class MediaInfo(
    val player: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSec: Float = 0f,
    val elapsedSec: Float = 0f,
    val elapsedAtMs: Long = 0L,   // when elapsedSec was reported, to run the progress bar locally
    val rate: Float = 0f,
    val state: PlaybackState = PlaybackState.PAUSED,
    val volume: Float = 0f,
    val supported: Set<RemoteCommand> = emptySet(),
) {
    val hasTrack get() = title.isNotEmpty()
    val playing get() = state == PlaybackState.PLAYING
}

/**
 * A phone the dash has paired with or connected to before. [lastConnectedMs] is 0 for one that is
 * paired but never finished connecting; [paired] is false for one whose pairing was removed.
 */
data class BondedDevice(
    val name: String,
    val address: String,
    val isLinked: Boolean,
    val isSaved: Boolean,
    val lastConnectedMs: Long = 0L,
    val paired: Boolean = true,
)

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<Place> = emptyList(),
    val error: String? = null,
)

/** The in-app route, when one is running. Google Maps' banner is ignored while it is. */
data class RouteState(
    val destination: Place,
    val points: List<LatLon>,
    val rerouting: Boolean = false,
    /** Stops still ahead, in order, before [destination]. */
    val stops: List<Place> = emptyList(),
)

/**
 * A notification kept in the notifications list. [stale] means the iPhone link dropped
 * since it arrived, so its id no longer reaches the iPhone (Clear is hidden).
 */
data class InboxItem(val id: Long, val toast: ToastInfo, val atMs: Long, val stale: Boolean = false)

/** "17:40" or "5:40 PM", following the clock setting. */
fun clockPattern(h24: Boolean) = if (h24) "HH:mm" else "h:mm a"

/** The downloaded offline area, if any. */
data class OfflineArea(
    val center: LatLon,
    val radiusKm: Int,
    val downloadedAtMs: Long,
    val bytes: Long,
    val places: Int,
    val segments: List<String>,
)

enum class OfflinePhase { IDLE, MAP, ROUTING, SEARCH, DONE, FAILED }

data class OfflineState(
    val area: OfflineArea? = null,
    val phase: OfflinePhase = OfflinePhase.IDLE,
    /** 0..1 for the current phase. */
    val progress: Float = 0f,
    val message: String? = null,
) {
    val busy get() = phase in setOf(OfflinePhase.MAP, OfflinePhase.ROUTING, OfflinePhase.SEARCH)
}

/** A place that arrived from a share or a link, waiting to be confirmed or auto-started. */
data class PendingPlace(
    val place: Place,
    /** Stops on the way, in order (a shared route). */
    val stops: List<Place> = emptyList(),
    /** When set, the route starts by itself at this time unless cancelled. */
    val autoStartAtMs: Long? = null,
)

data class DashState(
    val link: LinkStatus = LinkStatus.WAITING_FOR_PHONE,
    val phoneName: String? = null,
    val advertising: Boolean = false,
    val bonded: List<BondedDevice> = emptyList(),
    /** The connected phone's battery, 0–100, or null when it hasn't said. */
    val phoneBattery: Int? = null,
    val speedKmh: Int? = null,
    val headingDeg: Float? = null,
    val position: LatLon? = null,
    val route: RouteState? = null,
    val routing: Boolean = false,       // asking the router for a route
    val routeError: String? = null,
    val home: Place? = null,
    val search: SearchState = SearchState(),
    val recents: List<Place> = emptyList(),
    val pending: PendingPlace? = null,
    val offline: OfflineState = OfflineState(),
    /** Which router made the current route: "offline" or "online". */
    val routeSource: String? = null,
    val voiceOn: Boolean = true,
    /** Locations in iPhone messages start a route by themselves (with a Cancel window). */
    val autoRoute: Boolean = false,
    /** Ask the activity to show the map screen (shared place, link from a notification). */
    val openMapRequest: Long = 0L,
    /** The dash's own screen is showing; when it isn't, the turn popup floats over other apps. */
    val appVisible: Boolean = false,
    val lightTheme: Boolean = false,
    val clock24: Boolean = true,
    /** How routes are planned: roads, speeds and time estimates. */
    val travelMode: TravelMode = TravelMode.BIKE,
    /** Which app does the navigating. With Google Maps the dash only shows Google's guidance. */
    val navigateWith: NavApp = NavApp.GOOGLE,
    /** A trip handed to Google Maps: the dash watches GPS for its stops and destination. */
    val googleTrip: GoogleTrip? = null,
    /** Stopped on the dash while Google Maps' navigation notification is still up: ignore its turns. */
    val googleStopped: Boolean = false,
    /** Draw the dash's own line for a Google Maps trip. Off by default: it can differ from Google's route. */
    val showRouteLine: Boolean = false,
    /** Dim the screen after sunset while on bike power. */
    val dimAtNight: Boolean = true,
    /** Hide message text and lock typing while riding. */
    val ridingModeOn: Boolean = true,
    /** The bike is moving at riding speed (RidingWatch). */
    val riding: Boolean = false,
    val overspeedOn: Boolean = false,
    /** The rider's own limit, km/h, for the overspeed alert. */
    val speedLimitKmh: Int = 60,
    val overspeed: Boolean = false,
    /** "Take the dash phone" card text while showing. */
    val holderReminder: String? = null,
    val holderReminderOn: Boolean = true,
    val nav: NavInfo? = null,
    val navIcon: android.graphics.Bitmap? = null, // Maps' manoeuvre arrow
    val call: CallInfo? = null,
    /** A call answered from the dash: its timer runs until tapped away (iOS doesn't say when a call ends). */
    val activeCall: ActiveCall? = null,
    val toasts: List<ToastInfo> = emptyList(),
    /** Recent notifications, newest first, and how many arrived since the list was last opened. */
    val inbox: List<InboxItem> = emptyList(),
    val unread: Int = 0,
    val media: MediaInfo = MediaInfo(),
    val usbPower: Boolean = false,
    val batteryPct: Int = 0,
    val batteryTempC: Float = 0f,
    val log: List<String> = emptyList(),
) {
    /** Riding mode is in force: no message text, no typing, bigger buttons. */
    val rideLock get() = riding && ridingModeOn

    /** A call is ringing and hasn't been hidden. */
    val ringing get() = call != null && !call.hidden

    /** Google Maps is guiding: a trip sent from the dash, or one already running in Maps (e.g. after a dash restart). */
    val onGoogleTrip get() = googleTrip != null || (route == null && nav != null)
    val googleLine get() = googleTrip?.shownLine?.takeIf { showRouteLine }
}
