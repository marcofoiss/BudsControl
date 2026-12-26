package dev.budsctl.protocol

import org.junit.Assert.assertTrue
import org.junit.Test

/** Every expected value comes from OPPO-PROTOCOL.md (QuickBuds) examples and captures. */
class ProtocolTest {
    @Test
    fun protocolMatchesDocExamples() {
    // Frame examples from OPPO-PROTOCOL.md §2
    assertTrue("encode handshake", Frame.encode(0x0100, 0x01).toHex() == "AA 07 00 00 00 01 01 00 00")
    assertTrue("encode ANC off", Frame.encode(0x0404, 0x06, byteArrayOf(1, 1, 1)).toHex() == "AA 0A 00 00 04 04 06 03 00 01 01 01")
    assertTrue("leb128 131", Frame.leb128(131).toHex() == "83 01")
    assertTrue("leb128 257", Frame.leb128(257).toHex() == "81 02")
    assertTrue("encode 124B payload len", Frame.encode(0x0100, 1, ByteArray(124)).toHex().startsWith("AA 83 01"))

    val push = FrameDecoder().feed(hexToBytes("AA 0C 00 00 04 02 FF 05 00 03 01 01 08 00"))
    assertTrue("decode ANC push count", push.size == 1)
    val m = push[0]
    assertTrue("decode ANC push fields", m.cmd == 0x0204 && m.seq == 0xFF && m.isPush && m.payload.toHex() == "03 01 01 08 00")
    assertTrue("ANC push -> Off", AncMode.fromRaw(Parsers.ancRaw(m.payload)!!) == AncMode.Off)

    // split across reads + garbage before + two frames back to back
    val d = FrameDecoder()
    val bytes = hexToBytes("00 11 AA 07 00 00 00 01 01 00 00 AA 0A 00 00 04 04 06 03 00 01 01 01")
    val a = d.feed(bytes.copyOfRange(0, 6)); val b = d.feed(bytes.copyOfRange(6, 14)); val c = d.feed(bytes.copyOfRange(14, bytes.size))
    assertTrue("split decode", a.isEmpty() && b.size == 1 && c.size == 1 && b[0].cmd == 0x0100 && c[0].cmd == 0x0404)

    // large frame (2-byte LEB128 length) roundtrip
    val big = ByteArray(250) { it.toByte() }
    val rt = FrameDecoder().feed(Frame.encode(0x812F, 9, big))
    assertTrue("big roundtrip", rt.size == 1 && rt[0].payload.contentEquals(big) && rt[0].seq == 9)

    // sliced message: slice 1 (Fsn 0) + slice 3 (Fsn 1) carrying cmd 0x8106 seq 0xF0 payload 00 01 01 64
    val whole = hexToBytes("06 81 F0 04 00 00 01 01 64") // cmd LE, seq, paylen, payload
    val s1 = byteArrayOf(0xAA.toByte(), (3 + 4).toByte(), 0x01, 0x00, 0x00) + whole.copyOfRange(0, 4)
    val s3 = byteArrayOf(0xAA.toByte(), (3 + whole.size - 4).toByte(), 0x03, 0x00, 0x01) + whole.copyOfRange(4, whole.size)
    val sl = FrameDecoder().feed(s1 + s3)
    assertTrue("sliced decode", sl.size == 1 && sl[0].cmd == 0x8106 && sl[0].seq == 0xF0 && sl[0].payload.toHex() == "00 01 01 64")

    // Parsers
    val bat = Parsers.battery(hexToBytes("01 03 01 64 02 64 03 50"), 1)
    assertTrue("battery push", bat.size == 3 && bat[0].level == 100 && bat[2].level == 80 && bat[2].part == 3)
    val batC = Parsers.battery(hexToBytes("00 02 01 E4 02 5A"))
    assertTrue("battery charging bit", batC[0].charging && batC[0].level == 100 && !batC[1].charging)
    assertTrue("battery runs past end", Parsers.battery(hexToBytes("00 03 01 64")).isEmpty())
    assertTrue("wear reply (with status)", Parsers.wearingReply(hexToBytes("00 03 01 03 02 03 03 00")).size == 3)
    assertTrue("wear reply (no status)", Parsers.wearingReply(hexToBytes("03 01 01 02 01 03 04")).map { it.state } == listOf(1, 1, 4))
    assertTrue("wear push", Parsers.wearingPush(hexToBytes("02 01 01 07")).single().state == 7)
    assertTrue("product id", Parsers.productId(hexToBytes("00 14 54 06")) == "065414")
    assertTrue("firmware", Parsers.firmware("00 04".let { hexToBytes(it) } + "1,2,138,2,2,138,3,1,01,3,2,105".toByteArray()) == "138.138.105")
    assertTrue("features reply", Parsers.featurePairs(hexToBytes("00 08 05 00 04 00 0B 01 11 01 18 01 06 00 1B 00 1D 01"), 1)[0x11] == 1)
    assertTrue("features push 0503", Parsers.featurePairs(hexToBytes("01 06 01"), 0)[0x06] == 1)
    assertTrue("offered codes", Parsers.offeredCodes(hexToBytes("00 09 01 02 03 04 08 0B F1 F2 F3")).containsAll(listOf(1, 2, 3, 0xF1)))
    assertTrue("time answer", Parsers.timeAnswer(0x65A1B2C3L).toHex() == "00 C3 B2 A1 65")

    // ANC SET/report tables
    assertTrue("ANC set Off", AncMode.setPayload(AncMode.Off)!!.toHex() == "01 01 01")
    assertTrue("ANC set Transparency", AncMode.setPayload(AncMode.Transparency)!!.toHex() == "01 01 04")
    assertTrue("ANC report 0x0100", AncMode.fromRaw(0x0100) == AncMode.Transparency)
    assertTrue("ANC report 0x0040 (Light)", AncMode.fromRaw(0x0040) == AncMode.Anc)
    assertTrue("ANC reply raw", Parsers.ancRaw(hexToBytes("00 01 01 02 00")) == 2)
    assertTrue("ANC hold-cycle push is not a mode", Parsers.ancRaw(hexToBytes("03 02 01 07 00")) == null)

    // Bitmap from Buds 4 capture: 00 FF 77 5A EA 67 0E 20 07
    val bm = Bitmap.fromHandshakeReply(hexToBytes("00 FF 77 5A EA 67 0E 20 07"))
    assertTrue("bitmap EQ (bit 10) set", bm.allows(0x0406) && bm.allows(0x010F))
    assertTrue("bitmap null allows", (null as Bitmap?).allows(0x0406))
    val none = Bitmap.fromHandshakeReply(hexToBytes("00 00 00 00"))
    assertTrue("bitmap empty blocks EQ, not handshake", !none.allows(0x0406) && none.allows(0x0100) && none.allows(0x010D))

    }
}
