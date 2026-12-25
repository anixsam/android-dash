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
import android.os.SystemClock
import android.os.ParcelUuid
import androidx.core.content.IntentCompat
import dev.anix.dash.protocol.Ams
import dev.anix.dash.protocol.Ancs
import dev.anix.dash.protocol.LocationLinks
import dev.anix.dash.protocol.RideData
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
import dev.anix.dash.protocol.PlaybackState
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
class PhoneLink(private val context: Context, private val handler: Handler) : DashActions {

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
    private var shownCount = 0
    private var discoveryRetries = 0
    private var skippedOnConnect = 0
    /** Notification uids already fetched on this link, so a later MODIFIED isn't shown twice. */
    private val seenUids = LinkedHashSet<Long>()
    /** The text last shown per notification uid, to show a modified one only when it changed. */
    private val lastShown = LinkedHashMap<Long, String>()
    /** One fresh reconnect per link when discovery keeps missing ANCS; reset once it's found. */
    private var freshConnectTried = false
    private var ancsSubscribedAt = 0L
    private var ancsSubscribedWall = 0L
    /** Hashes of recently shown notifications, kept across restarts: on reconnect the iPhone re-sends its latest one as new. */
    private val shownBefore: ArrayDeque<String> by lazy {
        ArrayDeque(prefs.getString(KEY_SHOWN, null).orEmpty().split(',').filter { it.isNotBlank() })
    }
    private var notifCount = 0
    private val waitingForName = HashMap<String, MutableList<AncsReply.Notification>>()
    private val ancsTimeout = Runnable {
        log("ANCS reply timed out for ${describe(inFlight)}")
        assembler.reset(); ancsFailed()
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
        savedPhone()?.let { connectClient(it, autoConnect = true) }
        if (client == null) setLink(LinkStatus.WAITING_FOR_PHONE)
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
                    log("Phone connected to us: ${device.name ?: device.address}")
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
            // Same phone and already linking or linked: leave it. A background autoConnect
            // attempt can sit idle even after the iPhone connects to us, so a direct connect
            // replaces it (seen after an app restart: no "Connected to" for over a minute).
            val idle = DashRepository.state.value.link == LinkStatus.WAITING_FOR_PHONE
            if (current.device.address == device.address && (autoConnect || !idle)) return
            closeClient()
        }
        setLink(if (autoConnect) LinkStatus.WAITING_FOR_PHONE else LinkStatus.CONNECTING, device.name)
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

        // The iPhone changed its services (seen right after an app restart): discover again.
        override fun onServiceChanged(gatt: BluetoothGatt) {
            handler.post {
                if (gatt != client) return@post
                log("Phone's services changed: discovering again")
                discoveryRetries = 0
                queue.enqueue("discover services") { gatt.discoverServices() }
            }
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
                if (ch.uuid == Ancs.CONTROL_POINT) handler.post {
                    if (inFlight != null) { log("ANCS request failed: ${describe(inFlight)}"); ancsFailed() }
                }
            }
            queue.completed()
        }

        // Android 13+
        override fun onCharacteristicRead(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) { val copy = value.copyOf(); handler.post { onNotify(ch.uuid, copy) } }
            queue.completed()
        }

        // Android 12
        @Deprecated("Android 12 path")
        override fun onCharacteristicRead(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION") val copy = ch.value?.copyOf()
                if (copy != null) handler.post { onNotify(ch.uuid, copy) }
                queue.completed()
            }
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

    /** Asks Android to drop its cached service list for [gatt] (hidden API; best effort). */
    private fun refreshCache(gatt: BluetoothGatt) {
        runCatching { gatt.javaClass.getMethod("refresh").invoke(gatt) }
    }

    private fun setUp(gatt: BluetoothGatt) {
        discoveryRetries = 0
        queue.enqueue("request MTU") { gatt.requestMtu(247) }
        queue.enqueue("discover services") { gatt.discoverServices() }
    }

    private fun onServices(gatt: BluetoothGatt, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) return log("Service discovery failed: $status")
        val ancs = gatt.getService(Ancs.SERVICE)
        val ams = gatt.getService(Ams.SERVICE)
        // Right after an app restart iOS can report "services changed" and the first discovery
        // comes back empty or stale (no ANCS, AMS or battery). Look again a few times first.
        if (ancs == null && discoveryRetries < DISCOVERY_RETRIES) {
            discoveryRetries++
            log("No ANCS yet; looking again ($discoveryRetries/$DISCOVERY_RETRIES)")
            handler.postDelayed({
                if (client == gatt) queue.enqueue("discover services") { refreshCache(gatt); gatt.discoverServices() }
            }, DISCOVERY_RETRY_MS)
            return
        }
        // Still nothing: Android may keep handing back a stale cached list. A fresh connection
        // (what an app restart does) has fixed it every time, so try that once.
        if (ancs == null && !freshConnectTried) {
            freshConnectTried = true
            log("No ANCS after retries: reconnecting fresh")
            val device = gatt.device
            closeClient()
            connectClient(device, autoConnect = false)
            return
        }
        if (ancs == null) {
            log("No ANCS on the phone. Check Settings › Bluetooth › (i) › Share System Notifications.")
        } else {
            freshConnectTried = false
            controlPoint = ancs.getCharacteristic(Ancs.CONTROL_POINT)
            // Data Source first: iOS may start sending on Notification Source as soon as it's on.
            subscribe(gatt, ancs.getCharacteristic(Ancs.DATA_SOURCE))
            ancsSubscribedAt = SystemClock.elapsedRealtime(); ancsSubscribedWall = System.currentTimeMillis()
            subscribe(gatt, ancs.getCharacteristic(Ancs.NOTIFICATION_SOURCE))
            log("Notifications: subscribed. New phone notifications will show here.")
        }
        if (ams == null) {
            log("No AMS on the phone: music controls are off")
        } else {
            remoteCommand = ams.getCharacteristic(Ams.REMOTE_COMMAND)
            val entityUpdate = ams.getCharacteristic(Ams.ENTITY_UPDATE)
            subscribe(gatt, remoteCommand)
            subscribe(gatt, entityUpdate)
            write(gatt, entityUpdate, Ams.SUBSCRIBE_PLAYER, "subscribe player")
            write(gatt, entityUpdate, Ams.SUBSCRIBE_TRACK, "subscribe track")
        }
        // Battery Service: iOS shares its level with paired accessories.
        gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)?.let { level ->
            subscribe(gatt, level)
            queue.enqueue("read battery") {
                @Suppress("DEPRECATION") gatt.readCharacteristic(level)
            }
        } ?: log("No battery service on the phone")
        prefs.edit().putString(KEY_PHONE, gatt.device.address).apply()
        rememberRecent(gatt.device)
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
        DashRepository.update { it.copy(phoneBattery = null) }
        DashRepository.update { it.copy(call = null, toasts = emptyList()) } // UIDs don't survive a reconnect
        DashRepository.inboxLinkLost()
        setLink(LinkStatus.WAITING_FOR_PHONE)
        if (adapter?.isEnabled == true) {
            startAdvertising()
            savedPhone()?.let { connectClient(it, autoConnect = true) }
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

    private fun savedPhone(): BluetoothDevice? {
        val address = prefs.getString(KEY_PHONE, null) ?: return null
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return null
        return device.takeIf { it.bondState == BluetoothDevice.BOND_BONDED }
    }

    override fun forget() {
        handler.post {
            log("Forgot the saved phone")
            prefs.edit().remove(KEY_PHONE).apply()
            closeClient()
            setLink(LinkStatus.WAITING_FOR_PHONE)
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
            prefs.edit().putString(KEY_PHONE, address).apply()
            closeClient()
            connectClient(device, autoConnect = false)
            refreshBonded()
        }
    }

    /**
     * Phones the dash connected to before (newest first), plus any other phone paired with it.
     * A phone that has never paired can't be listed: iPhones don't advertise themselves, so the
     * first pairing always starts from the phone's Settings › Bluetooth.
     */
    private fun refreshBonded() {
        val saved = prefs.getString(KEY_PHONE, null)
        val linked = client?.device?.address?.takeIf { DashRepository.state.value.link == LinkStatus.CONNECTED }
        val bonded = runCatching { adapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }
            .associateBy { it.address }
        val recent = recentPhones()
        val list = (recent.map { it.address } + bonded.keys).distinct().map { address ->
            val r = recent.firstOrNull { it.address == address }
            val name = bonded[address]?.name ?: r?.name ?: address
            BondedDevice(
                name = name, address = address, isLinked = address == linked, isSaved = address == saved,
                lastConnectedMs = r?.atMs ?: 0L, paired = address in bonded,
            )
        }.sortedWith(
            compareByDescending<BondedDevice> { it.isLinked }.thenByDescending { it.lastConnectedMs }
                .thenByDescending { it.isSaved }.thenBy { it.name },
        )
        DashRepository.update { it.copy(bonded = list) }
    }

    private data class Recent(val address: String, val name: String, val atMs: Long)

    private fun recentPhones(): List<Recent> =
        prefs.getString(KEY_RECENT, null).orEmpty().lines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3) null else Recent(p[0], p[1], p[2].toLongOrNull() ?: 0L)
        }

    private fun rememberRecent(device: BluetoothDevice) {
        val name = (device.name ?: device.address).replace('\t', ' ').replace('\n', ' ')
        val list = listOf(Recent(device.address, name, System.currentTimeMillis())) +
            recentPhones().filter { it.address != device.address }
        prefs.edit().putString(
            KEY_RECENT, list.take(MAX_RECENT).joinToString("\n") { "${it.address}\t${it.name}\t${it.atMs}" },
        ).apply()
    }

    override fun forgetRecent(address: String) {
        handler.post {
            prefs.edit().putString(
                KEY_RECENT,
                recentPhones().filter { it.address != address }.joinToString("\n") { "${it.address}\t${it.name}\t${it.atMs}" },
            ).apply()
            if (prefs.getString(KEY_PHONE, null) == address) prefs.edit().remove(KEY_PHONE).apply()
            refreshBonded()
        }
    }

    private fun setLink(status: LinkStatus, name: String? = null) {
        DashRepository.update { it.copy(link = status, phoneName = name ?: it.phoneName) }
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
            BATTERY_LEVEL -> value.firstOrNull()?.let { b ->
                val pct = (b.toInt() and 0xFF).coerceIn(0, 100)
                DashRepository.update { it.copy(phoneBattery = pct) }
            }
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
                // Silent ones are kept: with a Focus mode on (Driving, Do Not Disturb) iOS marks
                // every notification silent, and those are exactly the rides we're built for.
                // Already on the iPhone when it connected: no bubble, but fetch it into the
                // notification list (still in the iPhone's Notification Centre, so still news).
                if (e.preExisting && e.category != AncsCategory.INCOMING_CALL) {
                    skippedOnConnect++
                    fetch(e)
                    return
                }
                if (skippedOnConnect > 0) { log("$skippedOnConnect already on the iPhone: listed, no bubbles"); skippedOnConnect = 0 }
                log("Notification ${e.uid}: ${e.category} added${if (e.silent) " (silent)" else ""}")
                fetch(e)
            }
            // Some apps update a notification in place instead of adding a new one. One we
            // haven't shown yet is treated as new; one already shown isn't repeated.
            // Some apps (WhatsApp may be one) update a notification in place for a new message.
            // Fetch it again; toast() shows it only if its text changed, so no repeats.
            AncsEvent.MODIFIED -> {
                log("Notification ${e.uid}: ${e.category} modified${if (e.preExisting) " (pre-existing)" else ""}${if (e.silent) " (silent)" else ""}")
                if (e.preExisting && e.uid !in seenUids) return
                fetch(e)
            }
            AncsEvent.REMOVED -> {
                if (e.uid in seenUids) log("Notification ${e.uid} removed on the iPhone")
                events.remove(e.uid)
                ancsRequests.removeAll { it is AncsRequest.Details && it.event.uid == e.uid }
                DashRepository.endCall(e.uid)
                DashRepository.removedOnIphone(e.uid)
            }
        }
    }

    private fun fetch(e: NotificationSourceEvent) {
        events[e.uid] = e
        seenUids += e.uid
        if (seenUids.size > 500) seenUids.remove(seenUids.first())
        // Live notifications jump ahead of the backlog fetched on connect (which can take ~10 s).
        val backlog = ancsRequests.indexOfFirst { it is AncsRequest.Details && it.event.preExisting }
        if (!e.preExisting && backlog >= 0) ancsRequests.add(backlog, AncsRequest.Details(e))
        else ancsRequests.addLast(AncsRequest.Details(e))
        pumpAncs()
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

    /**
     * The request in flight got no reply. A failed app-name lookup would otherwise strand the
     * notifications parked for it, and every later one from that app (the parked list stays
     * non-empty, so no new lookup is sent): show them under a fallback name instead and leave
     * the name uncached, so the next notification from that app asks again.
     */
    private fun ancsFailed() {
        val req = inFlight
        if (req is AncsRequest.AppName) {
            val fallback = req.appId.substringAfterLast('.').ifBlank { "Phone" }
            waitingForName.remove(req.appId)?.forEach { toast(it, fallback) }
        }
        ancsDone()
    }

    private fun describe(req: AncsRequest?) = when (req) {
        is AncsRequest.Details -> "details ${req.event.uid}"
        is AncsRequest.AppName -> "app name ${req.appId}"
        null -> "nothing"
    }

    private fun resetAncs() {
        handler.removeCallbacks(ancsTimeout)
        assembler.reset(); ancsRequests.clear(); inFlight = null
        events.clear(); waitingForName.clear(); seenUids.clear(); lastShown.clear()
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
                            toast(reply, name ?: "Phone")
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
        // A modified notification whose text is unchanged (a badge or timestamp update): skip.
        val key = "${n.title}\u0000${n.subtitle}\u0000${n.message}"
        if (lastShown[n.uid] == key) return
        lastShown[n.uid] = key
        if (lastShown.size > 500) lastShown.remove(lastShown.keys.first())
        // Already shown before the link (or the dash) restarted: list it quietly, no bubble.
        val sig = "${n.appId}\u0000$key".hashCode().toString(36)
        // A replay keeps its old date; the same place sent again gets a new one.
        val postedAt = runCatching {
            java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.US).parse(n.date)?.time
        }.getOrNull()
        val replayed = !e.preExisting && sig in shownBefore &&
            SystemClock.elapsedRealtime() - ancsSubscribedAt < REPLAY_WINDOW_MS &&
            postedAt != null && postedAt < ancsSubscribedWall - 5_000
        if (sig !in shownBefore) {
            shownBefore.addLast(sig)
            while (shownBefore.size > 100) shownBefore.removeFirst()
            prefs.edit().putString(KEY_SHOWN, shownBefore.joinToString(",")).apply()
        }
        val quiet = e.preExisting || replayed
        log("Notification ${n.uid} from ${n.appId}: ${e.category}${if (e.silent) " (silent)" else ""}${if (replayed) " (shown before, listed quietly)" else ""}") // never the text
        val title = when (e.category) {
            AncsCategory.MISSED_CALL -> "Missed call · ${n.title}"
            else -> n.title
        }
        val message = listOf(n.subtitle, n.message).filter { it.isNotBlank() }.joinToString(" · ")
        val text = "${n.title}\n${n.subtitle}\n${n.message}"
        // A route sent as data ({"rd":1,…}) by the Shortcut: act on it, never show it, and
        // clear it on the phone so it doesn't pile up there.
        // From any other app it's just a message: anyone could type that into a chat.
        val isData = RideData.isData(text)
        val fromShortcuts = RideData.isTrustedSender(n.appId)
        if (isData && !fromShortcuts) log("Route data from ${n.appId}, not Shortcuts: shown as a message")
        if (isData && fromShortcuts) {
            if (e.hasNegativeAction) write(client, controlPoint, AncsCommands.performAction(n.uid, Ancs.ACTION_NEGATIVE), "clear data ${n.uid}")
            if (quiet) return
            val msg = RideData.find(text)
            log("Ride Dash data (${n.message.length} chars): ${if (msg == null) "unreadable, trying it as a link" else "ok"}")
            // "go":true starts at once and "go":false opens the map, as the sender asked.
            // Otherwise a bubble offers Go and Google Maps, and nothing starts until a tap.
            when (msg?.go) {
                true -> { DashRepository.nav?.openShared(text, ShareMode.NOW); return }
                false -> { DashRepository.nav?.openShared(text, ShareMode.PREVIEW); return }
                null -> Unit
            }
            val stops = msg?.stops
            val dest = stops?.lastOrNull()
            val where = dest?.name ?: dest?.location?.let { "%.4f, %.4f".format(it.lat, it.lon) }
            DashRepository.pushToast(
                ToastInfo(
                    uid = -System.nanoTime(), // the iPhone's copy is cleared above
                    appName = "Shortcut",
                    title = where?.let { "Route to $it" } ?: "Place from your iPhone",
                    message = stops?.size?.let { if (it > 2) "${it - 2} stop${if (it > 3) "s" else ""} on the way" else "" }.orEmpty(),
                    canClear = false,
                    clearLabel = "",
                    shareText = text,
                    link = msg?.let(RideData::mapsUrl) ?: LocationLinks.firstLink(text),
                )
            )
            return
        }
        val hasLocation = LocationLinks.hasLocation(text)
        // Any location when auto-start is on: route there without a tap, after a short Cancel
        // window. A plain link from the Shortcut gets the bubble like any other message.
        val auto = DashRepository.state.value.autoRoute && !isData && !fromShortcuts
        if (hasLocation && auto && !quiet) {
            DashRepository.nav?.openShared(text, ShareMode.COUNTDOWN)
            return
        }
        val post: (ToastInfo) -> Unit = if (quiet) DashRepository::addQuiet else DashRepository::pushToast
        post(
            ToastInfo(
                uid = n.uid,
                appName = appName,
                title = title.ifBlank { appName },
                message = message,
                canClear = e.hasNegativeAction,
                clearLabel = n.attrs[NotificationAttr.NEGATIVE_ACTION_LABEL].orEmpty().ifBlank { "Clear" },
                shareText = text.takeIf { hasLocation },
                link = LocationLinks.firstLink(text),
            )
        )
    }

    private fun onEntityUpdate(u: EntityUpdate) {
        val now = System.currentTimeMillis()
        var callEnded = false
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
            // iOS doesn't say when a call ends, but music it paused for the call starts again
            // then: take that as the end of the call and close the call timer.
            val call = s.activeCall
            val resumed = m.state != PlaybackState.PLAYING && media.state == PlaybackState.PLAYING
            if (call != null && resumed && now - call.startedAtMs > CALL_MIN_MS) {
                callEnded = true
                s.copy(media = media, activeCall = null)
            } else s.copy(media = media)
        }
        if (callEnded) log("Music resumed: call ended")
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
            DashRepository.removedOnIphone(uid)
        }
    }

    override fun media(command: RemoteCommand) {
        handler.post { write(client, remoteCommand, command.bytes(), "media $command") }
    }

    companion object {
        private const val DISCOVERY_RETRIES = 3
        private const val CALL_MIN_MS = 5_000L
        private const val DISCOVERY_RETRY_MS = 1_500L
        private val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        private val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val DASH_SERVICE: UUID = UUID.fromString("6D61D7A0-6C1A-4B5E-9B7E-2D0F5A11DA5E")
        private val DASH_INFO: UUID = UUID.fromString("6D61D7A1-6C1A-4B5E-9B7E-2D0F5A11DA5E")
        private const val KEY_PHONE = "iphone_address"
        private const val KEY_RENAMED = "bt_renamed"
        private const val KEY_RECENT = "recent_phones"
        private const val KEY_SHOWN = "shown_notifications"
        private const val REPLAY_WINDOW_MS = 30_000L
        private const val MAX_RECENT = 6
        const val DEVICE_NAME = "Ride Dash"
        private const val ANCS_TIMEOUT_MS = 3_000L
    }
}
