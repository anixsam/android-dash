package dev.anix.dash.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AmsTest {
    @Test fun parsesTrackTitle() {
        val b = byteArrayOf(2, 2, 0) + "Naatu Naatu".toByteArray()
        assertEquals(EntityUpdate(Ams.ENTITY_TRACK, Ams.TRACK_TITLE, false, "Naatu Naatu"), EntityUpdate.parse(b))
    }

    @Test fun flagsTruncatedValues() {
        val u = EntityUpdate.parse(byteArrayOf(2, 0, 1) + "A very long art".toByteArray())!!
        assertEquals(true, u.truncated)
    }

    @Test fun emptyValueIsValid() {
        assertEquals("", EntityUpdate.parse(byteArrayOf(2, 1, 0))!!.value)
        assertNull(EntityUpdate.parse(byteArrayOf(2, 1)))
    }

    @Test fun parsesPlaybackInfo() {
        val p = PlaybackInfo.parse("1,1.0,42.5")
        assertNotNull(p)
        assertEquals(PlaybackState.PLAYING, p.state)
        assertEquals(42.5f, p.elapsedSec)
        assertEquals(PlaybackState.PAUSED, PlaybackInfo.parse("0,0.0,10")!!.state)
        assertNull(PlaybackInfo.parse("garbage"))
    }

    @Test fun parsesSupportedCommands() {
        val set = RemoteCommand.parseSupported(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 99))
        assertEquals(7, set.size)
        assertEquals(true, RemoteCommand.VOLUME_DOWN in set)
    }

    @Test fun subscriptionBytes() {
        assertEquals(listOf<Byte>(0, 0, 1, 2), Ams.SUBSCRIBE_PLAYER.toList())
        assertEquals(listOf<Byte>(2, 0, 1, 2, 3), Ams.SUBSCRIBE_TRACK.toList())
    }
}
