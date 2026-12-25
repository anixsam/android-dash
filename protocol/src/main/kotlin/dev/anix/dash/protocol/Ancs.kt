package dev.anix.dash.protocol

import java.util.UUID

/**
 * Apple Notification Center Service (ANCS).
 * Spec: https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleNotificationCenterServiceSpecification/
 */
object Ancs {
    val SERVICE: UUID = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    val NOTIFICATION_SOURCE: UUID = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    val CONTROL_POINT: UUID = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    val DATA_SOURCE: UUID = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")

    const val CMD_GET_NOTIFICATION_ATTRIBUTES = 0
    const val CMD_GET_APP_ATTRIBUTES = 1
    const val CMD_PERFORM_NOTIFICATION_ACTION = 2

    const val ACTION_POSITIVE = 0
    const val ACTION_NEGATIVE = 1
}

enum class AncsEvent(val id: Int) {
    ADDED(0), MODIFIED(1), REMOVED(2);

    companion object {
        fun of(id: Int): AncsEvent? = entries.firstOrNull { it.id == id }
    }
}

enum class AncsCategory(val id: Int) {
    OTHER(0), INCOMING_CALL(1), MISSED_CALL(2), VOICEMAIL(3), SOCIAL(4), SCHEDULE(5), EMAIL(6),
    NEWS(7), HEALTH_AND_FITNESS(8), BUSINESS_AND_FINANCE(9), LOCATION(10), ENTERTAINMENT(11);

    companion object {
        fun of(id: Int): AncsCategory = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

/** Attribute IDs for Get Notification Attributes. */
enum class NotificationAttr(val id: Int, val maxLen: Int = 0) {
    APP_IDENTIFIER(0),
    TITLE(1, 64),
    SUBTITLE(2, 64),
    MESSAGE(3, 4000), // long enough for a full map link or a Ride Dash data message
    MESSAGE_SIZE(4),
    DATE(5),
    POSITIVE_ACTION_LABEL(6),
    NEGATIVE_ACTION_LABEL(7);

    val needsLength: Boolean get() = maxLen > 0

    companion object {
        fun of(id: Int): NotificationAttr? = entries.firstOrNull { it.id == id }
    }
}

/** One 8-byte packet from the Notification Source characteristic. */
data class NotificationSourceEvent(
    val event: AncsEvent,
    val flags: Int,
    val category: AncsCategory,
    val categoryCount: Int,
    val uid: Long,
) {
    val silent get() = flags and 0x01 != 0
    val important get() = flags and 0x02 != 0
    val preExisting get() = flags and 0x04 != 0
    val hasPositiveAction get() = flags and 0x08 != 0
    val hasNegativeAction get() = flags and 0x10 != 0

    companion object {
        fun parse(b: ByteArray): NotificationSourceEvent? {
            if (b.size < 8) return null
            val event = AncsEvent.of(b.u8(0)) ?: return null
            return NotificationSourceEvent(
                event = event,
                flags = b.u8(1),
                category = AncsCategory.of(b.u8(2)),
                categoryCount = b.u8(3),
                uid = b.u32le(4),
            )
        }
    }
}

object AncsCommands {
    val DEFAULT_ATTRS = listOf(
        NotificationAttr.APP_IDENTIFIER,
        NotificationAttr.TITLE,
        NotificationAttr.SUBTITLE,
        NotificationAttr.MESSAGE,
        NotificationAttr.DATE,
        NotificationAttr.POSITIVE_ACTION_LABEL,
        NotificationAttr.NEGATIVE_ACTION_LABEL,
    )

    fun getNotificationAttributes(uid: Long, attrs: List<NotificationAttr> = DEFAULT_ATTRS): ByteArray {
        val out = mutableListOf<Byte>()
        out.putU8(Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES)
        out.putU32le(uid)
        for (a in attrs) {
            out.putU8(a.id)
            if (a.needsLength) out.putU16le(a.maxLen)
        }
        return out.toByteArray()
    }

    /** Asks for the app's display name (app attribute 0). */
    fun getAppDisplayName(appId: String): ByteArray {
        val out = mutableListOf<Byte>()
        out.putU8(Ancs.CMD_GET_APP_ATTRIBUTES)
        appId.toByteArray(Charsets.UTF_8).forEach { out.add(it) }
        out.putU8(0) // NULL terminator
        out.putU8(0) // DisplayName
        return out.toByteArray()
    }

    fun performAction(uid: Long, actionId: Int): ByteArray {
        val out = mutableListOf<Byte>()
        out.putU8(Ancs.CMD_PERFORM_NOTIFICATION_ACTION)
        out.putU32le(uid)
        out.putU8(actionId)
        return out.toByteArray()
    }
}

/** A complete Data Source reply. */
sealed interface AncsReply {
    data class Notification(val uid: Long, val attrs: Map<NotificationAttr, String>) : AncsReply {
        val appId get() = attrs[NotificationAttr.APP_IDENTIFIER].orEmpty()
        val title get() = attrs[NotificationAttr.TITLE].orEmpty()
        val subtitle get() = attrs[NotificationAttr.SUBTITLE].orEmpty()
        val message get() = attrs[NotificationAttr.MESSAGE].orEmpty()
        /** When the iPhone posted it, as "yyyyMMdd'T'HHmmSS" in the phone's local time; blank if not sent. */
        val date get() = attrs[NotificationAttr.DATE].orEmpty()
    }

    data class App(val appId: String, val displayName: String) : AncsReply
}

/**
 * Rebuilds Data Source replies that iOS splits over several GATT notifications.
 *
 * ANCS replies carry no total length, so the assembler must know what was asked.
 * Call [expectNotification] or [expectApp] right before writing the matching
 * Control Point command, keep one command in flight at a time, then feed every
 * Data Source packet to [feed]. It returns the reply once all attributes arrived.
 */
class DataSourceAssembler {
    private sealed interface Pending {
        data class Notif(val attrs: List<NotificationAttr>) : Pending
        data class App(val attrCount: Int) : Pending
    }

    private var pending: Pending? = null
    private var buf = ByteArray(0)

    val busy: Boolean get() = pending != null

    fun expectNotification(attrs: List<NotificationAttr> = AncsCommands.DEFAULT_ATTRS) {
        pending = Pending.Notif(attrs); buf = ByteArray(0)
    }

    fun expectApp(attrCount: Int = 1) {
        pending = Pending.App(attrCount); buf = ByteArray(0)
    }

    fun reset() { pending = null; buf = ByteArray(0) }

    fun feed(packet: ByteArray): AncsReply? {
        val p = pending ?: return null
        buf += packet
        val reply = when (p) {
            is Pending.Notif -> tryNotification(p.attrs)
            is Pending.App -> tryApp(p.attrCount)
        }
        if (reply != null) reset()
        return reply
    }

    private fun tryNotification(expected: List<NotificationAttr>): AncsReply? {
        if (buf.size < 5 || buf.u8(0) != Ancs.CMD_GET_NOTIFICATION_ATTRIBUTES) return null
        val uid = buf.u32le(1)
        val attrs = readAttrs(5, expected.size) ?: return null
        val named = attrs.mapNotNull { (id, v) -> NotificationAttr.of(id)?.let { it to v } }.toMap()
        return AncsReply.Notification(uid, named)
    }

    private fun tryApp(count: Int): AncsReply? {
        if (buf.isEmpty() || buf.u8(0) != Ancs.CMD_GET_APP_ATTRIBUTES) return null
        val nul = (1 until buf.size).firstOrNull { buf[it] == 0.toByte() } ?: return null
        val appId = String(buf, 1, nul - 1, Charsets.UTF_8)
        val attrs = readAttrs(nul + 1, count) ?: return null
        return AncsReply.App(appId, attrs.firstOrNull { it.first == 0 }?.second.orEmpty())
    }

    /** Reads [count] (id, u16 length, bytes) tuples, or null if the buffer is still short. */
    private fun readAttrs(start: Int, count: Int): List<Pair<Int, String>>? {
        var i = start
        val out = ArrayList<Pair<Int, String>>(count)
        repeat(count) {
            if (i + 3 > buf.size) return null
            val id = buf.u8(i)
            val len = buf.u16le(i + 1)
            if (i + 3 + len > buf.size) return null
            out += id to String(buf, i + 3, len, Charsets.UTF_8)
            i += 3 + len
        }
        return out
    }
}
