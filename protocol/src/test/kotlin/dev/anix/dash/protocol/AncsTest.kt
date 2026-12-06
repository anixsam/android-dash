package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertIs

class AncsTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun parsesIncomingCallEvent() {
        // Added, flags = Important|PositiveAction|NegativeAction, category 1, count 1, uid 0x04030201
        val e = NotificationSourceEvent.parse(bytes(0x00, 0x1A, 0x01, 0x01, 0x01, 0x02, 0x03, 0x04))
        assertNotNull(e)
        assertEquals(AncsEvent.ADDED, e.event)
        assertEquals(AncsCategory.INCOMING_CALL, e.category)
        assertEquals(0x04030201L, e.uid)
        assertTrue(e.important && e.hasPositiveAction && e.hasNegativeAction)
        assertTrue(!e.preExisting && !e.silent)
    }

    @Test fun uidAboveSignedRangeStaysPositive() {
        val e = NotificationSourceEvent.parse(bytes(2, 0, 4, 1, 0xFF, 0xFF, 0xFF, 0xFF))!!
        assertEquals(0xFFFFFFFFL, e.uid)
        assertEquals(AncsEvent.REMOVED, e.event)
    }

    @Test fun rejectsShortOrUnknownEvents() {
        assertNull(NotificationSourceEvent.parse(bytes(0, 0, 1)))
        assertNull(NotificationSourceEvent.parse(bytes(9, 0, 1, 1, 0, 0, 0, 0)))
    }

    @Test fun unknownCategoryFallsBackToOther() {
        val e = NotificationSourceEvent.parse(bytes(0, 0, 99, 1, 1, 0, 0, 0))!!
        assertEquals(AncsCategory.OTHER, e.category)
    }

    @Test fun encodesGetNotificationAttributes() {
        val cmd = AncsCommands.getNotificationAttributes(
            0x01020304L,
            listOf(NotificationAttr.APP_IDENTIFIER, NotificationAttr.TITLE, NotificationAttr.MESSAGE),
        )
        assertContentEquals(bytes(0x00, 0x04, 0x03, 0x02, 0x01, 0x00, 0x01, 64, 0x00, 0x03, 0xA0, 0x0F), cmd) // 4000 little-endian
    }

    @Test fun encodesPerformAction() {
        assertContentEquals(bytes(0x02, 0x10, 0, 0, 0, 0x00), AncsCommands.performAction(16, Ancs.ACTION_POSITIVE))
        assertContentEquals(bytes(0x02, 0x10, 0, 0, 0, 0x01), AncsCommands.performAction(16, Ancs.ACTION_NEGATIVE))
    }

    @Test fun encodesGetAppDisplayName() {
        assertContentEquals(bytes(0x01, 'a'.code, 'b'.code, 0x00, 0x00), AncsCommands.getAppDisplayName("ab"))
    }

    private fun attr(id: Int, s: String): ByteArray {
        val v = s.toByteArray(Charsets.UTF_8)
        return bytes(id, v.size and 0xFF, v.size shr 8) + v
    }

    @Test fun reassemblesNotificationSplitOverPackets() {
        val attrs = listOf(NotificationAttr.APP_IDENTIFIER, NotificationAttr.TITLE, NotificationAttr.MESSAGE)
        val full = bytes(0x00, 0x07, 0, 0, 0) +
            attr(0, "com.apple.MobileSMS") + attr(1, "Asha") + attr(3, "Reaching in 10 minutes, wait near the gate ✓")
        val asm = DataSourceAssembler()
        asm.expectNotification(attrs)
        val chunks = full.toList().chunked(20).map { it.toByteArray() }
        chunks.dropLast(1).forEach { assertNull(asm.feed(it)) }
        val reply = asm.feed(chunks.last())
        assertIs<AncsReply.Notification>(reply)
        assertEquals(7L, reply.uid)
        assertEquals("com.apple.MobileSMS", reply.appId)
        assertEquals("Asha", reply.title)
        assertEquals("Reaching in 10 minutes, wait near the gate ✓", reply.message)
        assertTrue(!asm.busy)
    }

    @Test fun emptyAttributesAreAllowed() {
        val attrs = listOf(NotificationAttr.TITLE, NotificationAttr.MESSAGE)
        val asm = DataSourceAssembler()
        asm.expectNotification(attrs)
        val reply = asm.feed(bytes(0, 1, 0, 0, 0) + attr(1, "") + attr(3, "")) as AncsReply.Notification
        assertEquals("", reply.title)
        assertEquals("", reply.message)
    }

    @Test fun reassemblesAppAttributes() {
        val asm = DataSourceAssembler()
        asm.expectApp()
        val full = bytes(0x01) + "com.spotify.client".toByteArray() + bytes(0) + attr(0, "Spotify")
        assertNull(asm.feed(full.copyOfRange(0, 10)))
        val reply = asm.feed(full.copyOfRange(10, full.size))
        assertEquals(AncsReply.App("com.spotify.client", "Spotify"), reply)
    }

    @Test fun ignoresPacketsWhenNothingIsPending() {
        assertNull(DataSourceAssembler().feed(bytes(0, 1, 0, 0, 0)))
    }
}
