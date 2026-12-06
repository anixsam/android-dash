package dev.anix.dash.protocol

/** Little-endian helpers. Apple's ANCS and AMS use little-endian for every multi-byte field. */
internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF

internal fun ByteArray.u16le(i: Int): Int = u8(i) or (u8(i + 1) shl 8)

internal fun ByteArray.u32le(i: Int): Long =
    (u8(i).toLong()) or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)

internal fun MutableList<Byte>.putU8(v: Int) { add((v and 0xFF).toByte()) }

internal fun MutableList<Byte>.putU16le(v: Int) { putU8(v); putU8(v shr 8) }

internal fun MutableList<Byte>.putU32le(v: Long) {
    putU8(v.toInt()); putU8((v shr 8).toInt()); putU8((v shr 16).toInt()); putU8((v shr 24).toInt())
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }
