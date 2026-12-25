package dev.anix.dash

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.anix.dash.protocol.Sun
import dev.anix.dash.service.DashService
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.CallOverlay
import dev.anix.dash.ui.DashNav
import dev.anix.dash.ui.DashScreen
import dev.anix.dash.ui.MapScreen
import dev.anix.dash.ui.NotificationBubbles
import dev.anix.dash.ui.NotificationsScreen
import dev.anix.dash.ui.PhonesPanel
import dev.anix.dash.ui.ReminderCard
import dev.anix.dash.ui.SetupScreen
import dev.anix.dash.ui.SetupStep
import dev.anix.dash.ui.TurnPopup
import dev.anix.dash.ui.components.WaveBackground
import dev.anix.dash.ui.theme.DashColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val runtimePermissions = arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    /** Bumped when the user comes back from a settings page, so the setup list re-checks. */
    private var resumeTick by mutableIntStateOf(0)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumeTick++
        if (hasPermissions()) DashService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (hasPermissions()) DashService.start(this)
        watchPowerAndHeat()
        handleShare(intent)
        // A shared place or a Navigate tap elsewhere asks for the map screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var seen = DashRepository.state.value.openMapRequest
                DashRepository.state.collect { s ->
                    if (s.openMapRequest != seen) { seen = s.openMapRequest; showMap = true; showSetup = false; showInbox = false }
                }
            }
        }

        val nav = DashNav(
            openMap = { showMap = true },
            openNotifications = { showInbox = true },
            openMaps = ::openMaps,
            goHome = ::goHome,
            openSetup = { showSetup = true },
            openApps = ::openOtherLauncher,
            openPhones = { showPhones = true },
            openHeadunit = ::openHeadunit,
        )

        setContent {
            val state by DashRepository.state.collectAsStateWithLifecycle()
            val hazeState = remember { HazeState() }
            val tick = resumeTick
            val steps = remember(tick, state.link, state.autoRoute, state.inbox.isEmpty()) { setupSteps() }
            val needsSetup = steps.any { !it.step.done && it.required }

            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().haze(hazeState)) {
                    WaveBackground()
                    if (needsSetup || showSetup) {
                        SetupScreen(
                            state = state,
                            steps = steps.map { it.step },
                            onBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            onClose = if (needsSetup) null else ({ showSetup = false }),
                        )
                    } else if (showInbox) {
                        BackHandler { showInbox = false }
                        NotificationsScreen(state, onBack = { showInbox = false })
                    } else if (showMap) {
                        BackHandler { showMap = false }
                        MapScreen(state, onBack = { showMap = false }, openGoogleMaps = ::openMaps)
                    } else {
                        DashScreen(state, nav)
                    }
                }
                if (showPhones && !showSetup && !showMap && !showInbox) {
                    BackHandler { showPhones = false }
                    PhonesPanel(state, onClose = { showPhones = false }, onSettings = { showPhones = false; showSetup = true })
                }

                // The setup screen has no map: float the turn card over it while routing.
                val turn = state.nav
                if (turn != null && state.route != null && (needsSetup || showSetup)) {
                    TurnPopup(turn, state.route?.destination?.name, state.speedKmh, state.overspeed,
                        Modifier.align(Alignment.BottomEnd).padding(16.dp))
                }

                state.holderReminder?.let { ReminderCard(it) }

                val call = state.call
                if (call != null && !call.hidden) {
                    CallOverlay(
                        state, call,
                        Modifier.fillMaxSize().hazeChild(hazeState, style = HazeStyle(
                            backgroundColor = DashColors.Ground0,
                            tints = listOf(HazeTint(DashColors.Scrim.copy(alpha = 0.78f))),
                            blurRadius = 22.dp,
                        )),
                    )
                } else if (state.toasts.isNotEmpty() && !showInbox) {
                    NotificationBubbles(state.toasts, state.rideLock, Modifier.align(Alignment.TopEnd).padding(12.dp))
                }
            }
        }
    }

    // Compose-observed flag for the setup screen; kept on the activity so the rail can open it.
    private var showSetup by mutableStateOf(false)
    private var showMap by mutableStateOf(false)
    private var showInbox by mutableStateOf(false)

    private var showPhones by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onStart() {
        super.onStart()
        DashRepository.update { it.copy(appVisible = true) }
    }

    override fun onStop() {
        DashRepository.update { it.copy(appVisible = false) }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** A place shared to the dash (Share → Ride Dash) or a map link opened with it. */
    private fun handleShare(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT),
            ).joinToString("\n")
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }?.takeIf { it.isNotBlank() } ?: return
        setIntent(Intent(Intent.ACTION_MAIN)) // don't handle it again on recreate
        showSetup = false; showMap = true
        lifecycleScope.launch {
            // The service may still be starting.
            repeat(50) {
                DashRepository.nav?.let { it.openShared(text); return@launch }
                delay(200)
            }
            DashRepository.log("Shared place dropped: the dash service isn't running")
        }
    }

    // -----------------------------------------------------------------------
    // Setup checks
    // -----------------------------------------------------------------------

    private class Check(val step: SetupStep, val required: Boolean) {
        val done get() = step.done
    }

    private fun setupSteps(): List<Check> {
        val state = DashRepository.state.value
        val power = getSystemService(PowerManager::class.java)!!
        val listening = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        return listOf(
            Check(SetupStep(
                "Bluetooth, location and notifications",
                "Needed to talk to the phone and read GPS speed.",
                hasPermissions(), if (hasPermissions()) null else "Allow",
            ) { permissionLauncher.launch(runtimePermissions) }, required = true),
            Check(SetupStep(
                "Phone notifications",
                if (state.inbox.isNotEmpty()) "Arriving. They also come through in Focus modes like Driving."
                else "None yet. On the phone: Settings › Bluetooth › Ride Dash (i) › turn on Share System Notifications. Then send yourself a test message; the log on the right shows each one.",
                state.inbox.isNotEmpty(), null,
            ) {}, required = false),
            Check(SetupStep(
                "Read Google Maps turns",
                "Notification access lets the dash show the next turn.",
                listening, if (listening) null else "Open",
            ) { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, required = false),
            Check(SetupStep(
                "Calls and turns over other apps",
                "Incoming calls and the next turn float over Google Maps or any app you open.",
                Settings.canDrawOverlays(this), if (Settings.canDrawOverlays(this)) null else "Allow",
            ) {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }, required = false),
            Check(SetupStep(
                "Start routes from messages",
                if (state.autoRoute) "On: a location in a WhatsApp or Messages notification starts the route after a 6-second Cancel window."
                else "Off: locations in messages show a Navigate button. Turn on to start the route by itself.",
                state.autoRoute, if (state.autoRoute) "Turn off" else "Turn on",
            ) { DashRepository.nav?.setAutoRoute(!state.autoRoute); resumeTick++ }, required = false),
            Check(SetupStep(
                "Send places from your phone",
                "In Shortcuts, make \"Send to Ride Dash\" (Show in Share Sheet): Get URLs from Input › Expand URL › Text {\"rd\":1,\"url\":\"Expanded URL\"} › Show Notification with that Text. The dash hides and clears it, then starts the route.",
                true, null,
            ) {}, required = false),
            Check(SetupStep(
                "No battery limits",
                "Stops the system from closing the dash in the background.",
                power.isIgnoringBatteryOptimizations(packageName), "Open",
            ) {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }, required = false),
            Check(SetupStep(
                "MIUI Autostart",
                "Turn on Autostart for Ride Dash. Also lock it in Recents.",
                false, "Open",
            ) { openMiuiAutostart() }, required = false),
            Check(SetupStep(
                "Use as home screen",
                "Press Home and pick Ride Dash, Always, so the phone boots into the dash.",
                isDefaultHome(), if (isDefaultHome()) null else "Open",
            ) { open(Intent(Settings.ACTION_HOME_SETTINGS)) }, required = false),
        )
    }

    private fun hasPermissions() = runtimePermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    private fun openMiuiAutostart() {
        val miui = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        if (!open(miui)) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent); true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    // -----------------------------------------------------------------------
    // Rail and tiles
    // -----------------------------------------------------------------------

    private fun openMaps() {
        packageManager.getLaunchIntentForPackage(MAPS)?.let(::open)
    }

    /**
     * Opens Open Headunit (github.com/andreknieriem/open-headunit, AGPL-3.0), which turns this
     * phone into an Android Auto screen, or a CarPlay screen through a USB CarPlay box. It's a separate app, so its code
     * isn't bundled here. Not installed yet: open its download page instead. Press Home to
     * come back, since the dash is the home screen.
     */
    private fun openHeadunit() {
        val app = packageManager.getLaunchIntentForPackage(HEADUNIT)
        if (app != null && open(app)) return
        Toast.makeText(this, "Install Open Headunit first", Toast.LENGTH_LONG).show()
        open(Intent(Intent.ACTION_VIEW, Uri.parse(HEADUNIT_RELEASES)))
    }

    /** Routes to the Home saved in the map screen; without one, opens the map to set it. */
    private fun goHome() {
        if (DashRepository.state.value.home != null) DashRepository.nav?.goHome() else showMap = true
    }

    /** The dash is the home screen, so offer the system's launcher picker for other apps. */
    private fun openOtherLauncher() {
        open(Intent.createChooser(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), "Open launcher"))
    }

    // -----------------------------------------------------------------------
    // Screen: on while on bike power, bright by day, dimmer after dark or when hot
    // -----------------------------------------------------------------------

    private fun watchPowerAndHeat() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DashRepository.state.collect { s ->
                    if (s.usbPower) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    // On bike power: full by day, dimmed after dark (the sun's height where we are).
                    val here = s.position
                    val level = if (s.dimAtNight && here != null) Sun.brightness(Sun.elevationDeg(here, System.currentTimeMillis())) else 1f
                    val brightness = when {
                        s.batteryTempC >= HOT_C -> minOf(0.6f, level)
                        s.usbPower -> level
                        else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    if (window.attributes.screenBrightness != brightness) {
                        window.attributes = window.attributes.apply { screenBrightness = brightness }
                    }
                }
            }
        }
    }

    private companion object {
        const val MAPS = "com.google.android.apps.maps"
        const val HEADUNIT = "com.andrerinas.headunitrevived"
        const val HEADUNIT_RELEASES = "https://github.com/andreknieriem/open-headunit/releases/latest"
        const val HOT_C = 45f
    }
}
