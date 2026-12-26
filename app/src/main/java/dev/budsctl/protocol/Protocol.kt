package dev.budsctl.protocol

import java.util.UUID

object Uuids {
    /** Vendor RFCOMM service used by OPPO / OnePlus / realme buds (HeyMelody uses this one). */
    val OPPO_079A: UUID = UUID.fromString("0000079A-D102-11E1-9B23-00025B00A5A5")
    val OPPO_1107: UUID = UUID.fromString("00001107-D102-11E1-9B23-00025B00A5A5")
}

object Cmd {
    const val HANDSHAKE = 0x0100
    const val PRODUCT_ID = 0x0103
    const val FIRMWARE = 0x0105
    const val BATTERY = 0x0106
    const val WEARING = 0x0109
    const val ANC_QUERY = 0x010C
    const val FEATURES_QUERY = 0x010D
    const val EQ_CURRENT = 0x010F
    const val BROADCAST_CODES = 0x0200
    const val SUBSCRIBE_ONE = 0x0201
    const val PUSH = 0x0204
    const val SUBSCRIBE = 0x0205
    const val FIND_EARBUDS = 0x0400
    const val FEATURE_WRITE = 0x0403
    const val ANC_SET = 0x0404
    const val EQ_SELECT = 0x0406

    // Requests that the buds send to the phone
    const val TIME_REQUEST = 0x0500
    const val FEATURE_PUSH = 0x0503
    const val EQ_PUSH = 0x0504
    const val FOREGROUND_APP_REQUEST = 0x050C
    const val APP_CAPS_REQUEST = 0x051C
    const val SPATIAL_MODE_REQUEST = 0x051D

    val names = mapOf(
        HANDSHAKE to "handshake", PRODUCT_ID to "product id", FIRMWARE to "firmware",
        BATTERY to "battery", WEARING to "wearing", ANC_QUERY to "ANC query",
        FEATURES_QUERY to "features query", EQ_CURRENT to "EQ current",
        BROADCAST_CODES to "broadcast codes", SUBSCRIBE_ONE to "subscribe one",
        PUSH to "push", SUBSCRIBE to "subscribe", FIND_EARBUDS to "find earbuds",
        FEATURE_WRITE to "feature write", ANC_SET to "ANC set", EQ_SELECT to "EQ select",
        TIME_REQUEST to "time request", FEATURE_PUSH to "feature push", EQ_PUSH to "EQ push",
        FOREGROUND_APP_REQUEST to "foreground app?", APP_CAPS_REQUEST to "app caps?",
        SPATIAL_MODE_REQUEST to "spatial mode?",
    )

    fun describe(cmd: Int): String {
        val base = cmd and 0x7FFF
        val n = names[base] ?: return "unknown"
        return if ((cmd and 0x8000) != 0) "$n reply" else n
    }
}

/** Push event codes (payload[0] of a 0x0204 push). */
object Event {
    const val BATTERY = 0x01
    const val WEARING = 0x02
    const val ANC = 0x03
    const val FIT_TEST = 0x04
    const val GAME_MODE = 0x05
    const val CONNECTED_DEVICES = 0xF2
    const val DIAGNOSTIC_JSON = 0xF4
}

/** Feature-switch ids for 0x0403 / 0x010D. */
object Feature {
    const val WEAR_DETECTION = 0x04
    const val GAME_MODE = 0x06
    const val DUAL_CONNECTION = 0x11
}

/**
 * Command bitmap from the handshake reply (00 then bytes, bit n = LSB-first).
 * The vendor app never sends a command whose bit is not set.
 */
class Bitmap(private val bytes: ByteArray) {
    fun has(bit: Int): Boolean {
        val i = bit / 8
        if (i >= bytes.size) return false
        return ((bytes[i].toInt() shr (bit % 8)) and 1) == 1
    }

    companion object {
        internal val ALWAYS = setOf(0x0100, 0x0101, 0x0102, 0x0103, 0x0104, 0x0106, 0x010B, 0x010D, 0x0F00)
        internal val BIT = mapOf(
            0x0105 to 0, 0x0106 to 1, 0x0109 to 4, 0x0400 to 5, 0x0403 to 7,
            0x010C to 8, 0x0404 to 8, 0x0406 to 10, 0x010F to 10, 0x0205 to 22,
        )

        fun fromHandshakeReply(payload: ByteArray): Bitmap? =
            if (payload.size >= 2 && payload[0].toInt() == 0) Bitmap(payload.copyOfRange(1, payload.size)) else null

        internal fun bitFor(cmd: Int): Int? = if (cmd in ALWAYS) null else BIT[cmd]
    }
}

/** Whether the buds enable [cmd]. Unknown bitmap or a command we don't know the bit of: allowed. */
fun Bitmap?.allows(cmd: Int): Boolean {
    if (this == null) return true
    val bit = Bitmap.bitFor(cmd) ?: return true
    return has(bit)
}

enum class AncMode {
    Off, Anc, Transparency, Unknown;

    companion object {
        /**
         * Report table (NOT the SET table). The value is a bitmask:
         * 0x0008 Off, 0x0002 ANC, 0x0010..0x0080 ANC levels, 0x0100/0x0200 Transparency.
         */
        fun fromRaw(raw: Int): AncMode = when {
            (raw and 0x0300) != 0 -> Transparency
            (raw and 0x00F2) != 0 -> Anc
            (raw and 0x0008) != 0 -> Off
            else -> Unknown
        }

        /** SET payload for 0x0404 (Buds 4 table; the byte is the mode's slot bit). */
        fun setPayload(mode: AncMode): ByteArray? = when (mode) {
            Off -> byteArrayOf(0x01, 0x01, 0x01)
            Anc -> byteArrayOf(0x01, 0x01, 0x02)
            Transparency -> byteArrayOf(0x01, 0x01, 0x04)
            Unknown -> null
        }
    }
}

object Parsers {
    data class BatteryPart(val part: Int, val level: Int, val charging: Boolean)
    data class WearPart(val part: Int, val state: Int)

    /**
     * Battery: reply `00 <count> <part raw>...`, push `01 <count> <part raw>...`.
     * In both the count is at index 1. Level = raw & 0x7F, charging = raw & 0x80.
     * A count of 0 or a list that runs past the end is no list.
     */
    fun battery(p: ByteArray, countIndex: Int = 1): List<BatteryPart> {
        if (p.size <= countIndex) return emptyList()
        val count = p[countIndex].toInt() and 0xFF
        if (count == 0 || p.size < countIndex + 1 + count * 2) return emptyList()
        return (0 until count).map { i ->
            val part = p[countIndex + 1 + i * 2].toInt() and 0xFF
            val raw = p[countIndex + 2 + i * 2].toInt() and 0xFF
            BatteryPart(part, raw and 0x7F, (raw and 0x80) != 0)
        }
    }

    private fun wearAt(p: ByteArray, countIndex: Int): List<WearPart>? {
        if (p.size <= countIndex) return null
        val count = p[countIndex].toInt() and 0xFF
        if (count == 0 || p.size < countIndex + 1 + count * 2) return null
        val parts = (0 until count).map { i ->
            WearPart(
                p[countIndex + 1 + i * 2].toInt() and 0xFF,
                p[countIndex + 2 + i * 2].toInt() and 0x07, // bit 3 = "safe remind" is cleared
            )
        }
        return if (parts.all { it.part in 1..3 }) parts else null
    }

    /** Wearing push: `02 <count> <part state>...` */
    fun wearingPush(p: ByteArray): List<WearPart> = wearAt(p, 1) ?: emptyList()

    /** Wearing reply: a status byte may precede the count; accept both offsets. */
    fun wearingReply(p: ByteArray): List<WearPart> = wearAt(p, 0) ?: wearAt(p, 1) ?: emptyList()

    /** ANC current-mode raw value from `01 01 <mode LE>` at [p][1..2], value from index 3. */
    fun ancRaw(p: ByteArray): Int? {
        if (p.size < 4 || p[1].toInt() != 0x01 || p[2].toInt() != 0x01) return null
        var v = 0
        for (i in 0 until minOf(4, p.size - 3)) v = v or ((p[3 + i].toInt() and 0xFF) shl (8 * i))
        return v
    }

    /** Pairs `<id> <value>` after a count at [countIndex] (0x810D reply: 1; 0x0503 push: 0). */
    fun featurePairs(p: ByteArray, countIndex: Int): Map<Int, Int> {
        if (p.size <= countIndex) return emptyMap()
        val count = p[countIndex].toInt() and 0xFF
        val out = linkedMapOf<Int, Int>()
        for (i in 0 until count) {
            val at = countIndex + 1 + i * 2
            if (at + 1 >= p.size) break
            out[p[at].toInt() and 0xFF] = p[at + 1].toInt() and 0xFF
        }
        return out
    }

    /** Product id reply `00 b0 b1 b2`: the id is the 3 bytes reversed, e.g. 14 54 06 -> 065414. */
    fun productId(p: ByteArray): String? {
        if (p.size < 4 || p[0].toInt() != 0) return null
        return "%02X%02X%02X".format(p[3], p[2], p[1])
    }

    /** Firmware reply `00 <count> <utf8 "devType,verType,version,...">`; shows versionType 2 joined by dots. */
    fun firmware(p: ByteArray): String? {
        if (p.size < 3 || p[0].toInt() != 0) return null
        val parts = String(p, 2, p.size - 2, Charsets.UTF_8).split(',')
        val versions = parts.chunked(3).filter { it.size == 3 && it[1] == "2" }.map { it[2] }
        return versions.joinToString(".").ifEmpty { null }
    }

    /** Offered push codes `00 <count> <codes...>` (reply 0x8200). */
    fun offeredCodes(p: ByteArray): List<Int> {
        if (p.size < 2 || p[0].toInt() != 0) return emptyList()
        val count = p[1].toInt() and 0xFF
        return (0 until count).mapNotNull { i -> p.getOrNull(2 + i)?.toInt()?.and(0xFF) }
    }

    /** Reply to `0x0500` time request: `00 <unix seconds u32 LE>`. */
    fun timeAnswer(unixSeconds: Long): ByteArray = byteArrayOf(
        0x00,
        (unixSeconds and 0xFF).toByte(),
        ((unixSeconds shr 8) and 0xFF).toByte(),
        ((unixSeconds shr 16) and 0xFF).toByte(),
        ((unixSeconds shr 24) and 0xFF).toByte(),
    )
}
