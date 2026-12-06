package dev.anix.dash.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import androidx.core.content.IntentCompat
import dev.anix.dash.protocol.Ams
import dev.anix.dash.protocol.Ancs
import dev.anix.dash.protocol.LocationLinks
import dev.anix.dash.state.ShareMode
import dev.anix.dash.protocol.AncsCategory
import dev.anix.dash.protocol.AncsCommands
import dev.anix.dash.protocol.AncsEvent
import dev.anix.dash.protocol.AncsReply
import dev.anix.dash.protocol.DataSourceAssembler
import dev.anix.dash.protocol.EntityUpdate
import dev.anix.dash.protocol.NotificationAttr
import dev.anix.dash.protocol.NotificationSourceEvent
import dev.anix.dash.protocol.PlaybackInfo
import dev.anix.dash.protocol.RemoteCommand
import dev.anix.dash.state.BondedDevice
import dev.anix.dash.state.CallInfo
import dev.anix.dash.state.DashActions
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.LinkStatus
import dev.anix.dash.state.ToastInfo
import java.util.UUID

/**
 * The dash phone's side of the iPhone link.
 *
 * 1. Advertise as a peripheral that solicits ANCS, so the iPhone lists it in Settings › Bluetooth.
 * 2. When the iPhone connects to our GATT server, connect back as a GATT client on the same link.
 * 3. Bond, then subscribe to ANCS (notifications, calls) and AMS (media).
 *
 * Every callback is moved onto [handler]'s thread, so all state below is single-threaded.
 */
@SuppressLint("MissingPermission") // DashService only starts once Bluetooth permissions are granted.
class IphoneLink(private val context: Context, private val handler: Handler) : DashActions {

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val prefs = context.getSharedPreferences("link", Context.MODE_PRIVATE)
    private val log: (String) -> Unit = DashRepository::log
    private val queue = GattQueue(handler, log)

    private var server: BluetoothGattServer? = null
    private var client: BluetoothGatt? = null
    private var advertising = false

    private var controlPoint: BluetoothGattCharacteristic? = null
    private var remoteCommand: BluetoothGattCharacteristic? = null

    // --- ANCS request pipeline: one Control Point request in flight at a time ---
    private sealed interface AncsRequest {
        data class Details(val event: NotificationSourceEvent) : AncsRequest
        data class AppName(val appId: String) : AncsRequest
    }
    private val assembler = DataSourceAssembler()
    private val ancsRequests = ArrayDeque<AncsRequest>()
    private var inFlight: AncsRequest? = null
    private val events = HashMap<Long, NotificationSourceEvent>()
    private val appNames = HashMap<String, String>()
    /** Full text of notifications that hold a location, for the toast's Navigate button. */
    val sharedText = java.util.concurrent.ConcurrentHashMap<Long, String>()
    private val waitingForName = HashMap<String, MutableList<AncsReply.Notification>>()
    private val ancsTimeout = Runnable {
        log("ANCS reply timed out for $inFlight")
        assembler.reset(); inFlight = null; pumpAncs()
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    fun start() {
        context.registerReceiver(systemReceiver, IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        })
        DashRepository.actions = this
        if (adapter?.isEnabled == true) bringUp() else setLink(LinkStatus.BLUETOOTH_OFF)
    }

    fun stop() {
        DashRepository.actions = null
        runCatching { context.unregisterReceiver(systemReceiver) }
        tearDown()
    }

    private fun bringUp() {
        renameOnce()
        openServer()
        startAdvertising()
        // On later rides the bond exists: also try to reach the iPhone directly.
        savedIphone()?.let { connectClient(it, autoConnect = true) }
        if (client == null) setLink(LinkStatus.WAITING_FOR_IPHONE)
    }

    /**
     * The iPhone lists the dash under this phone's Bluetooth name, which starts out as the
     * model ("Redmi 12"). Rename it to the generic "Ride Dash" once; a name the user sets
     * later in Settings is left alone.
     */
    @SuppressLint("MissingPermission")
    private fun renameOnce() {
        if (prefs.getBoolean(KEY_RENAMED, false)) return
        val a = adapter ?: return
        if (a.name != DEVICE_NAME && runCatching { a.setName(DEVICE_NAME) }.getOrDefault(false)) {
            log("Bluetooth name set to \"$DEVICE_NAME\"")
        }
        prefs.edit().putBoolean(KEY_RENAMED, true).apply()
    }

    private fun tearDown() {
        stopAdvertising()
        closeClient()
        server?.close(); server = null
    }

    // ---------------------------------------------------------------------
    // Peripheral role: GATT server + advertising
    // ---------------------------------------------------------------------

    private fun openServer() {
        if (server != null) return
        server = manager?.openGattServer(context, serverCallback)?.also { s ->
            // A small service of our own. Its encrypted characteristic lets iOS start pairing
            // from its side too, if it ever reads it.
            val svc = BluetoothGattService(DASH_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            svc.addCharacteristic(
                BluetoothGattCharacteristic(
                    DASH_INFO,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
                )
            )
            s.addService(svc)
        }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            handler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    log("iPhone connected to us: ${device.name ?: device.address}")
                    connectClient(device, autoConnect = false)
                }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) {
            val value = DEVICE_NAME.toByteArray()
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset,
                value.copyOfRange(offset.coerceAtMost(value.size), value.size))
        }
    }

    private fun startAdvertising() {
        val advertiser = adapter?.bluetoothLeAdvertiser ?: return log("This phone can't advertise over BLE")
        if (advertising) return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        // Flags + 128-bit solicitation fill the 31-byte advert; the name goes in the scan response.
        val data = AdvertiseData.Builder()
            .addServiceSolicitationUuid(ParcelUuid(Ancs.SERVICE))
            .setIncludeDeviceName(false)
            .build()
        val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(true).build()
        advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    private fun stopAdvertising() {
        if (!advertising) return
        adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
        advertising = false
        DashRepository.update { it.copy(advertising = false) }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            handler.post {
                advertising = true
                DashRepository.update { it.copy(advertising = true) }
                log("Advertising as \"${adapter?.name}\"")
            }
        }

        override fun onStartFailure(errorCode: Int) {
            handler.post {
                // Code 3 = already advertising, which is fine.
                if (errorCode != ADVERTISE_FAILED_ALREADY_STARTED) {
                    advertising = false
                    DashRepository.update { it.copy(advertising = false) }
                }
                log("Advertising failed, code $errorCode")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Client role: connect back to the iPhone
    // ---------------------------------------------------------------------

    private fun connectClient(device: BluetoothDevice, autoConnect: Boolean) {
        val current = client
        if (current != null) {
            if (current.device.address == device.address) return
            closeClient()
        }
        setLink(if (autoConnect) LinkStatus.WAITING_FOR_IPHONE else LinkStatus.CONNECTING, device.name)
        client = device.connectGatt(context, autoConnect, clientCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeClient() {
        queue.clear()
        client?.close(); client = null
        controlPoint = null; remoteCommand = null
        resetAncs()
    }

    private val clientCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            handler.post { onClientState(gatt, status, newState) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU $mtu"); queue.completed()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            handler.post { onServices(gatt, status) }
            queue.completed()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) log("Subscribe failed on ${descriptor.characteristic.uuid}: $status")
            queue.completed()
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Write to ${ch.uuid} failed: 0x%02X".format(status))
                // A failed Control Point request gets no Data Source reply: move on.
                if (ch.uuid == Ancs.CONTROL_POINT) handler.post { if (inFlight != null) ancsDone() }
            }
            queue.completed()
        }

        // Android 13+
        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            handler.post { onNotify(ch.uuid, copy) }
        }

        // Android 12
        @Deprecated("Android 12 path")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") val copy = ch.value?.copyOf() ?: return
            handler.post { onNotify(ch.uuid, copy) }
        }
    }

    private fun onClientState(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (gatt != client) return // a stale connection we already closed
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> {
                log("Connected to ${gatt.device.name ?: gatt.device.address}")
                if (gatt.device.bondState == BluetoothDevice.BOND_BONDED) {
                    setUp(gatt)
                } else {
                    setLink(LinkStatus.PAIRING, gatt.device.name)
                    log("Pairing: confirm the code on both phones")
                    gatt.device.createBond()
                }
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                log("Disconnected (status $status)")
                onLinkLost()
            }
        }
    }

    private fun setUp(gatt: BluetoothGatt) {
        queue.enqueue("request MTU") { gatt.requestMtu(247) }
        queue.enqueue("discover services") { gatt.discoverServices() }
    }

    private fun onServices(gatt: BluetoothGatt, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) return log("Service discovery failed: $status")
        val ancs = gatt.getService(Ancs.SERVICE)
        val ams = gatt.getService(Ams.SERVICE)
        if (ancs == null) {
            log("No ANCS on the iPhone. Check Settings › Bluetooth › (i) › Share System Notifications.")
        } else {
            controlPoint = ancs.getCharacteristic(Ancs.CONTROL_POINT)
            // Data Source first: iOS may start sending on Notification Source as soon as it's on.
            subscribe(gatt, ancs.getCharacteristic(Ancs.DATA_SOURCE))
            subscribe(gatt, ancs.getCharacteristic(Ancs.NOTIFICATION_SOURCE))
        }
        if (ams == null) {
            log("No AMS on the iPhone: music controls are off")
        } else {
            remoteCommand = ams.getCharacteristic(Ams.REMOTE_COMMAND)
            val entityUpdate = ams.getCharacteristic(Ams.ENTITY_UPDATE)
            subscribe(gatt, remoteCommand)
            subscribe(gatt, entityUpdate)
            write(gatt, entityUpdate, Ams.SUBSCRIBE_PLAYER, "subscribe player")
            write(gatt, entityUpdate, Ams.SUBSCRIBE_TRACK, "subscribe track")
        }
        prefs.edit().putString(KEY_IPHONE, gatt.device.address).apply()
        setLink(LinkStatus.CONNECTED, gatt.device.name)
    }

    private fun subscribe(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic?) {
        ch ?: return
        queue.enqueue("subscribe ${ch.uuid}") {
            val cccd = ch.getDescriptor(CCCD) ?: return@enqueue false
            gatt.setCharacteristicNotification(ch, true)
            val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(cccd, on) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = on
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(cccd)
            }
        }
    }

    private fun write(gatt: BluetoothGatt?, ch: BluetoothGattCharacteristic?, bytes: ByteArray, name: String) {
        gatt ?: return; ch ?: return
        queue.enqueue(name) {
            val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(ch, bytes, type) == BluetoothStatusCodes.SUCCESS
            } else {
                ch.writeType = type
                @Suppress("DEPRECATION")
                ch.value = bytes
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(ch)
            }
        }
    }

    private fun onLinkLost() {
        closeClient()
        DashRepository.update { it.copy(call = null, toasts = emptyList()) } // UIDs don't survive a reconnect
        setLink(LinkStatus.WAITING_FOR_IPHONE)
        if (adapter?.isEnabled == true) {
            startAdvertising()
            savedIphone()?.let { connectClient(it, autoConnect = true) }
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> handler.post {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                        BluetoothAdapter.STATE_ON -> bringUp()
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                            tearDown(); advertising = false
                            DashRepository.update { it.copy(advertising = false) }
                            setLink(LinkStatus.BLUETOOTH_OFF)
                        }
                    }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> handler.post {
                    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    val gatt = client
                    if (device == null || gatt == null || device.address != gatt.device.address) return@post
                    when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                        BluetoothDevice.BOND_BONDED -> { log("Paired"); refreshBonded(); setUp(gatt) }
                        BluetoothDevice.BOND_NONE -> log("Pairing was cancelled or failed")
                    }
                }
            }
        }
    }

    private fun savedIphone(): BluetoothDevice? {
        val address = prefs.getString(KEY_IPHONE, null) ?: return null
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return null
        return device.takeIf { it.bondState == BluetoothDevice.BOND_BONDED }
    }

    override fun forget() {
        handler.post {
            log("Forgot the saved iPhone")
            prefs.edit().remove(KEY_IPHONE).apply()
            closeClient()
            setLink(LinkStatus.WAITING_FOR_IPHONE)
            refreshBonded()
        }
    }

    override fun reconnect() {
        handler.post {
            if (adapter?.isEnabled != true) return@post log("Bluetooth is off")
            log("Reconnecting")
            closeClient()
            stopAdvertising()
            bringUp()
        }
    }

    override fun useDevice(address: String) {
        handler.post {
            val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return@post
            log("Using ${device.name ?: address}")
            prefs.edit().putString(KEY_IPHONE, address).apply()
            closeClient()
            connectClient(device, autoConnect = false)
            refreshBonded()
        }
    }

    /**
     * Lists phones already paired with the dash phone. An iPhone that has never paired
     * can't be listed: iPhones don't advertise themselves, so pairing always
     * starts from the iPhone's Settings › Bluetooth.
     */
    private fun refreshBonded() {
        val saved = prefs.getString(KEY_IPHONE, null)
        val linked = client?.device?.address?.takeIf { DashRepository.state.value.link == LinkStatus.CONNECTED }
        val list = runCatching { adapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }
            .map { BondedDevice(it.name ?: it.address, it.address, it.address == linked, it.address == saved) }
            .sortedWith(compareByDescending<BondedDevice> { it.isLinked }.thenByDescending { it.isSaved }.thenBy { it.name })
        DashRepository.update { it.copy(bonded = list) }
    }

    private fun setLink(status: LinkStatus, name: String? = null) {
        DashRepository.update { it.copy(link = status, iphoneName = name ?: it.iphoneName) }
        refreshBonded()
    }

    // ---------------------------------------------------------------------
    // Incoming data
    // ---------------------------------------------------------------------

    private fun onNotify(uuid: UUID, value: ByteArray) {
        when (uuid) {
            Ancs.NOTIFICATION_SOURCE -> NotificationSourceEvent.parse(value)?.let(::onAncsEvent)
            Ancs.DATA_SOURCE -> assembler.feed(value)?.let { reply -> onAncsReply(reply); ancsDone() }
            Ams.ENTITY_UPDATE -> EntityUpdate.parse(value)?.let(::onEntityUpdate)
            Ams.REMOTE_COMMAND -> {
                val supported = RemoteCommand.parseSupported(value)
                DashRepository.update { it.copy(media = it.media.copy(supported = supported)) }
            }
        }
    }

    private fun onAncsEvent(e: NotificationSourceEvent) {
        when (e.event) {
            AncsEvent.ADDED -> {
                // Don't replay the whole lock screen on every reconnect; a ringing call still counts.
                if (e.preExisting && e.category != AncsCategory.INCOMING_CALL) return
                if (e.silent && e.category != AncsCategory.INCOMING_CALL) return
                events[e.uid] = e
                ancsRequests.addLast(AncsRequest.Details(e))
                pumpAncs()
            }
            AncsEvent.MODIFIED -> Unit
            AncsEvent.REMOVED -> {
                events.remove(e.uid)
                sharedText.remove(e.uid)
                ancsRequests.removeAll { it is AncsRequest.Details && it.event.uid == e.uid }
                DashRepository.endCall(e.uid)
                DashRepository.dismissToast(e.uid)
            }
        }
    }

    private fun pumpAncs() {
        if (inFlight != null) return
        val gatt = client ?: return
        val cp = controlPoint ?: return
        val req = ancsRequests.removeFirstOrNull() ?: return
        inFlight = req
        when (req) {
            is AncsRequest.Details -> {
                assembler.expectNotification()
                write(gatt, cp, AncsCommands.getNotificationAttributes(req.event.uid), "get details ${req.event.uid}")
            }
            is AncsRequest.AppName -> {
                assembler.expectApp()
                write(gatt, cp, AncsCommands.getAppDisplayName(req.appId), "get app name ${req.appId}")
            }
        }
        handler.postDelayed(ancsTimeout, ANCS_TIMEOUT_MS)
    }

    private fun ancsDone() {
        handler.removeCallbacks(ancsTimeout)
        inFlight = null
        pumpAncs()
    }

    private fun resetAncs() {
        handler.removeCallbacks(ancsTimeout)
        assembler.reset(); ancsRequests.clear(); inFlight = null
        events.clear(); waitingForName.clear()
    }

    private fun onAncsReply(reply: AncsReply) {
        when (reply) {
            is AncsReply.Notification -> {
                val e = events[reply.uid] ?: return // removed while we were asking
                when (e.category) {
                    AncsCategory.INCOMING_CALL -> DashRepository.showCall(
                        CallInfo(
                            uid = reply.uid,
                            caller = reply.title.ifBlank { "Unknown caller" },
                            detail = reply.subtitle.ifBlank { "Mobile" },
                            startedAtMs = System.currentTimeMillis(),
                            canAccept = e.hasPositiveAction,
                            canDecline = e.hasNegativeAction,
                        )
                    )
                    else -> {
                        val name = appNames[reply.appId]
                        if (name != null || reply.appId.isEmpty()) {
                            toast(reply, name ?: "iPhone")
                        } else {
                            val waiting = waitingForName.getOrPut(reply.appId) { mutableListOf() }
                            if (waiting.isEmpty()) ancsRequests.addFirst(AncsRequest.AppName(reply.appId))
                            waiting += reply
                        }
                    }
                }
            }
            is AncsReply.App -> {
                val name = reply.displayName.ifBlank { reply.appId.substringAfterLast('.') }
                appNames[reply.appId] = name
                waitingForName.remove(reply.appId)?.forEach { toast(it, name) }
            }
        }
    }

    private fun toast(n: AncsReply.Notification, appName: String) {
        val e = events[n.uid] ?: return
        val title = when (e.category) {
            AncsCategory.MISSED_CALL -> "Missed call · ${n.title}"
            else -> n.title
        }
        val message = listOf(n.subtitle, n.message).filter { it.isNotBlank() }.joinToString(" · ")
        val text = "${n.title}\n${n.subtitle}\n${n.message}"
        val hasLocation = LocationLinks.hasLocation(text)
        // A place sent with the "Send to Ride Dash" shortcut, or any location when auto-start
        // is on: route there without a tap, after a short Cancel window.
        val auto = n.appId == SHORTCUTS || DashRepository.state.value.autoRoute
        if (hasLocation && auto && !e.preExisting) {
            DashRepository.nav?.openShared(text, ShareMode.COUNTDOWN)
            return
        }
        DashRepository.pushToast(
            ToastInfo(
                uid = n.uid,
                appName = appName,
                title = title.ifBlank { appName },
                message = message,
                canClear = e.hasNegativeAction,
                clearLabel = n.attrs[NotificationAttr.NEGATIVE_ACTION_LABEL].orEmpty().ifBlank { "Clear" },
                hasLocation = hasLocation,
            )
        )
        if (hasLocation) sharedText[n.uid] = text
    }

    private fun onEntityUpdate(u: EntityUpdate) {
        val now = System.currentTimeMillis()
        DashRepository.update { s ->
            val m = s.media
            val media = when (u.entity) {
                Ams.ENTITY_PLAYER -> when (u.attribute) {
                    Ams.PLAYER_NAME -> m.copy(player = u.value)
                    Ams.PLAYER_PLAYBACK_INFO -> PlaybackInfo.parse(u.value)?.let {
                        m.copy(state = it.state, rate = it.rate, elapsedSec = it.elapsedSec, elapsedAtMs = now)
                    } ?: m
                    Ams.PLAYER_VOLUME -> m.copy(volume = u.value.toFloatOrNull() ?: m.volume)
                    else -> m
                }
                Ams.ENTITY_TRACK -> when (u.attribute) {
                    Ams.TRACK_ARTIST -> m.copy(artist = u.value)
                    Ams.TRACK_ALBUM -> m.copy(album = u.value)
                    Ams.TRACK_TITLE -> m.copy(title = u.value)
                    Ams.TRACK_DURATION -> m.copy(durationSec = u.value.toFloatOrNull() ?: 0f)
                    else -> m
                }
                else -> m
            }
            s.copy(media = media)
        }
    }

    // ---------------------------------------------------------------------
    // Taps from the screen (DashActions)
    // ---------------------------------------------------------------------

    override fun acceptCall(uid: Long) {
        handler.post {
            log("Accept call $uid")
            write(client, controlPoint, AncsCommands.performAction(uid, Ancs.ACTION_POSITIVE), "accept $uid")
        }
    }

    override fun declineCall(uid: Long) {
        handler.post {
            log("Decline call $uid")
            write(client, controlPoint, AncsCommands.performAction(uid, Ancs.ACTION_NEGATIVE), "decline $uid")
            DashRepository.endCall(uid)
        }
    }

    override fun clearNotification(uid: Long) {
        handler.post {
            write(client, controlPoint, AncsCommands.performAction(uid, Ancs.ACTION_NEGATIVE), "clear $uid")
            DashRepository.dismissToast(uid)
        }
    }

    override fun navigateFromNotification(uid: Long) {
        val text = sharedText.remove(uid) ?: return
        DashRepository.dismissToast(uid)
        DashRepository.nav?.openShared(text, ShareMode.NOW)
    }

    override fun media(command: RemoteCommand) {
        handler.post { write(client, remoteCommand, command.bytes(), "media $command") }
    }

    companion object {
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val DASH_SERVICE: UUID = UUID.fromString("6D61D7A0-6C1A-4B5E-9B7E-2D0F5A11DA5E")
        private val DASH_INFO: UUID = UUID.fromString("6D61D7A1-6C1A-4B5E-9B7E-2D0F5A11DA5E")
        private const val KEY_IPHONE = "iphone_address"
        private const val SHORTCUTS = "com.apple.shortcuts"
        private const val KEY_RENAMED = "bt_renamed"
        const val DEVICE_NAME = "Ride Dash"
        private const val ANCS_TIMEOUT_MS = 3_000L
    }
}
