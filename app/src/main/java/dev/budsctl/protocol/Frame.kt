package dev.budsctl.protocol

import java.io.ByteArrayOutputStream

/** A decoded protocol message (see OPPO-PROTOCOL.md §2). */
class Message(val cmd: Int, val seq: Int, val payload: ByteArray) {
    /** Replies have bit 15 of the command set (0x0106 -> 0x8106). */
    val isReply: Boolean get() = (cmd and 0x8000) != 0
    val baseCmd: Int get() = cmd and 0x7FFF

    /** Pushes from the buds carry Seq 0xFF. */
    val isPush: Boolean get() = seq == 0xFF

    override fun toString(): String =
        "cmd=0x%04X seq=%02X payload=[%s]".format(cmd, seq, payload.toHex())
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

fun hexToBytes(s: String): ByteArray =
    s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .map { it.toInt(16).toByte() }.toByteArray()

/**
 * Frame layout of a whole (unsliced) message:
 *
 *   AA <TotalLen LEB128> 00 00 <Cmd LE> <Seq> <PayLen LE> <Payload>
 *
 * TotalLen = 7 + PayLen. There is no checksum.
 */
object Frame {
    private const val START = 0xAA

    fun encode(cmd: Int, seq: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val total = 7 + payload.size
        val out = ByteArrayOutputStream()
        out.write(START)
        out.write(leb128(total))
        out.write(0x00) // slice: whole message
        out.write(0x00)
        out.write(cmd and 0xFF)
        out.write((cmd shr 8) and 0xFF)
        out.write(seq and 0xFF)
        out.write(payload.size and 0xFF)
        out.write((payload.size shr 8) and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    fun leb128(value: Int): ByteArray {
        var v = value
        val out = ByteArrayOutputStream()
        while (v >= 0x80) {
            out.write((v and 0x7F) or 0x80)
            v = v shr 7
        }
        out.write(v)
        return out.toByteArray()
    }
}

/**
 * Stream framer. The link is a byte stream: discard bytes before 0xAA, read TotalLen,
 * wait for that many bytes, then parse. Handles sliced messages (slice 1/2/3 + Fsn).
 */
class FrameDecoder {
    private var buf = ByteArray(0)
    private var slices: ByteArrayOutputStream? = null

    fun feed(chunk: ByteArray, length: Int = chunk.size): List<Message> {
        buf += chunk.copyOf(length)
        val out = mutableListOf<Message>()
        while (true) {
            val start = buf.indexOf(0xAA.toByte())
            if (start < 0) {
                buf = ByteArray(0)
                break
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 2) break

            // LEB128 TotalLen: 1-3 bytes starting at index 1.
            var idx = 1
            var total = 0
            var shift = 0
            var complete = false
            while (idx < buf.size && idx <= 3) {
                val b = buf[idx].toInt() and 0xFF
                total = total or ((b and 0x7F) shl shift)
                idx++
                if ((b and 0x80) == 0) {
                    complete = true
                    break
                }
                shift += 7
            }
            if (!complete) {
                if (idx > 3) { // 3 continuation bytes in a row: noise
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                break // need more bytes
            }
            if (total < 4 || total > MAX_FRAME) { // noise: drop the 0xAA, resync
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            if (buf.size < idx + total) break // wait for the rest
            val slice = buf[idx].toInt() and 0x03
            if (slice == 0 && total < 7) {
                buf = buf.copyOfRange(1, buf.size)
                continue
            }
            val body = buf.copyOfRange(idx, idx + total)
            buf = buf.copyOfRange(idx + total, buf.size)
            handleBody(body, out)
        }
        return out
    }

    private fun handleBody(body: ByteArray, out: MutableList<Message>) {
        when (body[0].toInt() and 0x03) {
            0 -> parse(body, 2)?.let(out::add)
            1 -> slices = ByteArrayOutputStream().also { it.write(body, 3, body.size - 3) }
            2 -> slices?.write(body, 3, body.size - 3)
            3 -> {
                slices?.let {
                    it.write(body, 3, body.size - 3)
                    parse(it.toByteArray(), 0)?.let(out::add)
                }
                slices = null
            }
        }
    }

    private fun parse(d: ByteArray, off: Int): Message? {
        if (d.size - off < 5) return null
        val cmd = (d[off].toInt() and 0xFF) or ((d[off + 1].toInt() and 0xFF) shl 8)
        val seq = d[off + 2].toInt() and 0xFF
        val payLen = (d[off + 3].toInt() and 0xFF) or ((d[off + 4].toInt() and 0xFF) shl 8)
        val start = off + 5
        val end = minOf(d.size, start + payLen) // a PayLen larger than the data cuts the payload
        return Message(cmd, seq, d.copyOfRange(start, end))
    }

    companion object {
        private const val MAX_FRAME = 2048
    }
}
