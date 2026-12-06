package dev.anix.dash.state

import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.NavInfo
import dev.anix.dash.protocol.Place
import dev.anix.dash.protocol.PlaybackState
import dev.anix.dash.protocol.RemoteCommand

enum class LinkStatus { BLUETOOTH_OFF, WAITING_FOR_IPHONE, CONNECTING, PAIRING, CONNECTED }

data class CallInfo(
    val uid: Long,
    val caller: String,
    val detail: String,      // "Mobile", or the subtitle iOS sends
    val startedAtMs: Long,
    val hidden: Boolean = false,
    val canAccept: Boolean = true,
    val canDecline: Boolean = true,
)

data class ToastInfo(
    val uid: Long,
    val appName: String,
    val title: String,
    val message: String,
    val canClear: Boolean,
    val clearLabel: String,
)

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

/** A device already paired with the Redmi, as listed in Android's Bluetooth settings. */
data class BondedDevice(val name: String, val address: String, val isLinked: Boolean, val isSaved: Boolean)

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
)

data class DashState(
    val link: LinkStatus = LinkStatus.WAITING_FOR_IPHONE,
    val iphoneName: String? = null,
    val advertising: Boolean = false,
    val bonded: List<BondedDevice> = emptyList(),
    val speedKmh: Int? = null,
    val headingDeg: Float? = null,
    val position: LatLon? = null,
    val route: RouteState? = null,
    val routing: Boolean = false,       // asking the router for a route
    val routeError: String? = null,
    val home: Place? = null,
    val search: SearchState = SearchState(),
    val nav: NavInfo? = null,
    val navIcon: android.graphics.Bitmap? = null, // Maps' manoeuvre arrow
    val call: CallInfo? = null,
    val toasts: List<ToastInfo> = emptyList(),
    val media: MediaInfo = MediaInfo(),
    val usbPower: Boolean = false,
    val batteryPct: Int = 0,
    val batteryTempC: Float = 0f,
    val log: List<String> = emptyList(),
)
