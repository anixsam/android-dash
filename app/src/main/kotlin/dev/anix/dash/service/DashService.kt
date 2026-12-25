package dev.anix.dash.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import dev.anix.dash.MainActivity
import dev.anix.dash.R
import dev.anix.dash.ble.PhoneLink
import dev.anix.dash.location.SpeedTracker
import dev.anix.dash.nav.NavEngine
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.LinkStatus

/**
 * Owns the iPhone link, GPS and battery state for as long as the dash runs,
 * independent of the screen. The UI only reads [DashRepository].
 */
class DashService : LifecycleService() {

    private lateinit var thread: HandlerThread
    private lateinit var link: PhoneLink
    private lateinit var speed: SpeedTracker
    private lateinit var nav: NavEngine
    private lateinit var overlay: TurnOverlay
    private lateinit var callOverlay: CallWindow
    private lateinit var messageOverlay: MessageWindow
    private lateinit var reminderOverlay: ReminderWindow
    private lateinit var standingReminder: StandingReminderWindow
    private lateinit var rideMonitor: RideMonitor

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        thread = HandlerThread("dash-ble").apply { start() }
        val handler = Handler(thread.looper)
        link = PhoneLink(this, handler)
        speed = SpeedTracker(this, thread.looper)
        nav = NavEngine(this).also { it.start() }
        overlay = TurnOverlay(this)
        // Float the turn card over other apps while routing with the dash in the background.
        lifecycleScope.launch {
            DashRepository.state.map { ((it.route != null && it.nav != null) || it.onGoogleTrip) && !it.appVisible }
                .distinctUntilChanged().collect(overlay::update)
        }
        // A ringing call floats over Google Maps or whatever else is in front.
        callOverlay = CallWindow(this)
        lifecycleScope.launch {
            DashRepository.state.map { it.ringing && !it.appVisible }.distinctUntilChanged().collect(callOverlay::update)
        }
        // iPhone notifications float over other apps too, except while a call is ringing.
        messageOverlay = MessageWindow(this)
        lifecycleScope.launch {
            DashRepository.state.map { it.toasts.isNotEmpty() && !it.ringing && !it.appVisible }
                .distinctUntilChanged().collect(messageOverlay::update)
        }
        // "Take the dash phone" floats over Google Maps too, so it can't be missed.
        reminderOverlay = ReminderWindow(this)
        lifecycleScope.launch {
            DashRepository.state.map { it.holderReminder != null && !it.appVisible }
                .distinctUntilChanged().collect(reminderOverlay::update)
        }
        // A standing "don't forget to remove the phone" float over Google Maps during a trip.
        standingReminder = StandingReminderWindow(this)
        lifecycleScope.launch {
            DashRepository.state.map {
                it.holderReminderOn && !it.appVisible && it.holderReminder == null &&
                    (it.onGoogleTrip || it.route != null)
            }.distinctUntilChanged().collect(standingReminder::update)
        }
        handler.post { link.start(); speed.start() }
        // Riding mode and the overspeed alert.
        rideMonitor = RideMonitor()
        lifecycleScope.launch {
            while (true) {
                rideMonitor.tick()
                kotlinx.coroutines.delay(1_000)
            }
        }
        // End-of-ride reminder: speed every 2 s, bike power off, the pocket phone leaving.
        lifecycleScope.launch {
            while (true) {
                HolderReminder.tick(this@DashService, DashRepository.state.value.speedKmh)
                kotlinx.coroutines.delay(2_000)
            }
        }
        lifecycleScope.launch {
            var was = DashRepository.state.value.link
            DashRepository.state.map { it.link }.distinctUntilChanged().collect { now ->
                if (was == LinkStatus.CONNECTED && now != LinkStatus.CONNECTED && now != LinkStatus.BLUETOOTH_OFF) {
                    HolderReminder.watch.onPhoneLost(System.currentTimeMillis())
                }
                if (now == LinkStatus.CONNECTED) HolderReminder.watch.onPhoneBack()
                was = now
            }
        }
        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        DashRepository.log("Dash service started")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_FORGET_PHONE) Handler(thread.looper).post { link.forget() }
        // Started without location (restarted in the background)? The app is opening now: add it back.
        if (!withLocation && intent != null) startInForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(batteryReceiver)
        nav.stop()
        overlay.release()
        callOverlay.release()
        messageOverlay.release()
        reminderOverlay.release()
        standingReminder.release()
        rideMonitor.release()
        Handler(thread.looper).post { speed.stop(); link.stop(); thread.quitSafely() }
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.service_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_dash)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        // Android refuses the location type when it restarts the service in the background
        // (e.g. after "clear all"). Keep the phone link, calls and floats running without it;
        // GPS speed comes back once the app is opened.
        withLocation = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        }.isSuccess
        if (!withLocation) {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            DashRepository.log("Restarted in the background: GPS speed is paused until Ride Dash is opened")
        }
    }

    private var withLocation = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (DashRepository.state.value.usbPower && !plugged) {
                HolderReminder.watch.onPowerLost(System.currentTimeMillis())
            } else if (plugged) HolderReminder.watch.onPowerBack()
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            DashRepository.update { it.copy(usbPower = plugged, batteryPct = level * 100 / scale, batteryTempC = temp) }
        }
    }

    companion object {
        private const val CHANNEL = "dash"
        private const val NOTIFICATION_ID = 1
        const val ACTION_FORGET_PHONE = "dev.anix.dash.FORGET_PHONE"

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, DashService::class.java))

        fun forgetIphone(context: Context) = context.startService(
            Intent(context, DashService::class.java).setAction(ACTION_FORGET_PHONE)
        )
    }
}
