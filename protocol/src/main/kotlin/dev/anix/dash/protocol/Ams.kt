package dev.anix.dash.protocol

import java.util.UUID

/**
 * Apple Media Service (AMS).
 * Spec: https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleMediaService_Reference/
 */
object Ams {
    val SERVICE: UUID = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC")
    val REMOTE_COMMAND: UUID = UUID.fromString("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2")
    val ENTITY_UPDATE: UUID = UUID.fromString("2F7CABCE-808D-411F-9A0C-BB92BA96C102")
    val ENTITY_ATTRIBUTE: UUID = UUID.fromString("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7")

    const val ENTITY_PLAYER = 0
    const val ENTITY_QUEUE = 1
    const val ENTITY_TRACK = 2

    const val PLAYER_NAME = 0
    const val PLAYER_PLAYBACK_INFO = 1
    const val PLAYER_VOLUME = 2

    const val TRACK_ARTIST = 0
    const val TRACK_ALBUM = 1
    const val TRACK_TITLE = 2
    const val TRACK_DURATION = 3

    /** Write to Entity Update to subscribe to the player attributes the dash shows. */
    val SUBSCRIBE_PLAYER = byteArrayOf(ENTITY_PLAYER.toByte(), PLAYER_NAME.toByte(), PLAYER_PLAYBACK_INFO.toByte(), PLAYER_VOLUME.toByte())

    /** Write to Entity Update to subscribe to the track attributes the dash shows. */
    val SUBSCRIBE_TRACK = byteArrayOf(ENTITY_TRACK.toByte(), TRACK_ARTIST.toByte(), TRACK_ALBUM.toByte(), TRACK_TITLE.toByte(), TRACK_DURATION.toByte())
}

enum class RemoteCommand(val id: Int) {
    PLAY(0), PAUSE(1), TOGGLE_PLAY_PAUSE(2), NEXT_TRACK(3), PREVIOUS_TRACK(4),
    VOLUME_UP(5), VOLUME_DOWN(6), ADVANCE_REPEAT(7), ADVANCE_SHUFFLE(8),
    SKIP_FORWARD(9), SKIP_BACKWARD(10), LIKE(11), DISLIKE(12), BOOKMARK(13);

    fun bytes(): ByteArray = byteArrayOf(id.toByte())

    companion object {
        fun of(id: Int): RemoteCommand? = entries.firstOrNull { it.id == id }

        /** Remote Command notifications list the commands the current player supports. */
        fun parseSupported(b: ByteArray): Set<RemoteCommand> = b.toList().mapNotNull { of(it.toInt() and 0xFF) }.toSet()
    }
}

data class EntityUpdate(val entity: Int, val attribute: Int, val truncated: Boolean, val value: String) {
    companion object {
        fun parse(b: ByteArray): EntityUpdate? {
            if (b.size < 3) return null
            return EntityUpdate(
                entity = b.u8(0),
                attribute = b.u8(1),
                truncated = b.u8(2) and 0x01 != 0,
                value = String(b, 3, b.size - 3, Charsets.UTF_8),
            )
        }
    }
}

enum class PlaybackState { PAUSED, PLAYING, REWINDING, FAST_FORWARDING }

/** Player PlaybackInfo: "state,rate,elapsed", for example "1,1.0,42.5". */
data class PlaybackInfo(val state: PlaybackState, val rate: Float, val elapsedSec: Float) {
    companion object {
        fun parse(s: String): PlaybackInfo? {
            val parts = s.split(',')
            if (parts.size < 3) return null
            val state = parts[0].trim().toIntOrNull()?.let { PlaybackState.entries.getOrNull(it) } ?: return null
            return PlaybackInfo(
                state = state,
                rate = parts[1].trim().toFloatOrNull() ?: 0f,
                elapsedSec = parts[2].trim().toFloatOrNull() ?: 0f,
            )
        }
    }
}
