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
import dev.anix.dash.service.DashService
import dev.anix.dash.state.DashRepository
import dev.anix.dash.ui.CallOverlay
import dev.anix.dash.ui.DashNav
import dev.anix.dash.ui.DashScreen
import dev.anix.dash.ui.MapScreen
import dev.anix.dash.ui.NotificationToast
import dev.anix.dash.ui.SetupScreen
import dev.anix.dash.ui.SetupStep
import dev.anix.dash.ui.components.WaveBackground
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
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

        val nav = DashNav(
            openMap = { showMap = true },
            openMaps = ::openMaps,
            goHome = ::goHome,
            openSetup = { showSetup = true },
            openApps = ::openOtherLauncher,
        )

        setContent {
            val state by DashRepository.state.collectAsStateWithLifecycle()
            val hazeState = remember { HazeState() }
            val tick = resumeTick
            val steps = remember(tick, state.link) { setupSteps() }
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
                    } else if (showMap) {
                        BackHandler { showMap = false }
                        MapScreen(state, onBack = { showMap = false }, openGoogleMaps = ::openMaps)
                    } else {
                        DashScreen(state, nav)
                    }
                }

                val call = state.call
                val toast = state.toasts.lastOrNull()
                if (call != null && !call.hidden) {
                    CallOverlay(
                        state, call,
                        Modifier.fillMaxSize().hazeChild(hazeState, style = HazeStyle(
                            backgroundColor = Color(0xFF05070C),
                            tints = listOf(HazeTint(Color(0xC7040810))),
                            blurRadius = 22.dp,
                        )),
                    )
                } else if (toast != null) {
                    NotificationToast(
                        toast,
                        Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }

    // Compose-observed flag for the setup screen; kept on the activity so the rail can open it.
    private var showSetup by mutableStateOf(false)
    private var showMap by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    // -----------------------------------------------------------------------
    // Setup checks
    // -----------------------------------------------------------------------

    private class Check(val step: SetupStep, val required: Boolean) {
        val done get() = step.done
    }

    private fun setupSteps(): List<Check> {
        val power = getSystemService(PowerManager::class.java)
        val listening = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        return listOf(
            Check(SetupStep(
                "Bluetooth, location and notifications",
                "Needed to talk to the iPhone and read GPS speed.",
                hasPermissions(), if (hasPermissions()) null else "Allow",
            ) { permissionLauncher.launch(runtimePermissions) }, required = true),
            Check(SetupStep(
                "Read Google Maps turns",
                "Notification access lets the dash show the next turn.",
                listening, if (listening) null else "Open",
            ) { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, required = false),
            Check(SetupStep(
                "No battery limits",
                "Stops the system from closing the dash in the background.",
                power.isIgnoringBatteryOptimizations(packageName), "Open",
            ) {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }, required = false),
            Check(SetupStep(
                "MIUI Autostart",
                "Turn on Autostart for Redmi Dash. Also lock it in Recents.",
                false, "Open",
            ) { openMiuiAutostart() }, required = false),
            Check(SetupStep(
                "Use as home screen",
                "Press Home and pick Redmi Dash, Always, so the phone boots into the dash.",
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

    /** Routes to the Home saved in the map screen; without one, opens the map to set it. */
    private fun goHome() {
        if (DashRepository.state.value.home != null) DashRepository.nav?.goHome() else showMap = true
    }

    /** The dash is the home screen, so offer the system's launcher picker for other apps. */
    private fun openOtherLauncher() {
        open(Intent.createChooser(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), "Open launcher"))
    }

    // -----------------------------------------------------------------------
    // Screen: on and bright while on bike power, dimmer when hot
    // -----------------------------------------------------------------------

    private fun watchPowerAndHeat() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DashRepository.state.collect { s ->
                    if (s.usbPower) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val brightness = when {
                        s.batteryTempC >= HOT_C -> 0.6f
                        s.usbPower -> 1f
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
        const val HOT_C = 45f
    }
}
