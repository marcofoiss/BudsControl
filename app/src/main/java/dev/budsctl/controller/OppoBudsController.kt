package dev.budsctl.controller

import android.content.Context
import dev.budsctl.bluetooth.RfcommLink
import dev.budsctl.protocol.AncMode
import dev.budsctl.protocol.Bitmap
import dev.budsctl.protocol.Cmd
import dev.budsctl.protocol.Event
import dev.budsctl.protocol.Feature
import dev.budsctl.protocol.Frame
import dev.budsctl.protocol.FrameDecoder
import dev.budsctl.protocol.Message
import dev.budsctl.protocol.Parsers
import dev.budsctl.protocol.allows
import dev.budsctl.protocol.toHex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Talks to OPPO / OnePlus / realme buds over RFCOMM, following QuickBuds' OPPO-PROTOCOL.md.
 * The buds decide: the UI only shows what they report, and every write is read back.
 */
class OppoBudsController(
    private val context: Context,
    private val scope: CoroutineScope,
) : BudsController {

    private val _state = MutableStateFlow(BudsState())
    override val state: StateFlow<BudsState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    override val log: StateFlow<List<String>> = _log.asStateFlow()

    private var session: Job? = null

    @Volatile private var link: RfcommLink? = null
    @Volatile private var bitmap: Bitmap? = null
    @Volatile private var subscribed = false
    private val writeLock = Mutex()
    private val seqCounter = AtomicInteger(0)

    // ---- public API -------------------------------------------------------------------------

    override fun connect(address: String, name: String?) {
        session?.cancel()
        link?.close()
        session = scope.launch(Dispatchers.IO) { runSession(address, name) }
    }

    override fun disconnect() {
        session?.cancel()
        session = null
        link?.close()
        link = null
        _state.value = BudsState()
    }

    override fun setAnc(mode: AncMode) {
        val payload = AncMode.setPayload(mode) ?: return
        io { send(Cmd.ANC_SET, payload) }
    }

    override fun setEq(id: Int) = io { send(Cmd.EQ_SELECT, byteArrayOf(id.toByte())) }

    override fun setFeature(id: Int, on: Boolean) =
        io { send(Cmd.FEATURE_WRITE, byteArrayOf(id.toByte(), if (on) 1 else 0)) }

    override fun findEarbuds(on: Boolean) {
        _state.update { it.copy(finding = on) }
        io { send(Cmd.FIND_EARBUDS, byteArrayOf(if (on) 1 else 0)) }
    }

    override fun clearNotice() = _state.update { it.copy(notice = null) }
    override fun clearLog() { _log.value = emptyList() }

    // ---- session ----------------------------------------------------------------------------

    private suspend fun runSession(address: String, name: String?) {
        var failures = 0
        _state.value = BudsState(connection = ConnectionState.Connecting, deviceName = name)
        while (currentCoroutineContext().isActive && failures < MAX_RETRIES) {
            val l = try {
                RfcommLink.open(context, address, ::logLine)
            } catch (e: IOException) {
                failures++
                logLine("Connessione fallita ($failures/$MAX_RETRIES): ${e.message}")
                delay(2_000)
                continue
            }
            if (!currentCoroutineContext().isActive) { // cancelled while the connect was blocking
                l.close()
                return
            }
            link = l
            failures = 0
            bitmap = null
            subscribed = false
            _state.update { it.copy(connection = ConnectionState.Connected, notice = null) }
            try {
                runLink(l)
            } catch (e: IOException) {
                logLine("Link chiuso: ${e.message}")
            } finally {
                l.close()
                link = null
            }
            if (!currentCoroutineContext().isActive) return
            logLine("Link perso, riprovo")
            _state.update { it.copy(connection = ConnectionState.Connecting) }
            delay(1_500)
        }
        if (currentCoroutineContext().isActive) {
            _state.update {
                it.copy(connection = ConnectionState.Failed("Impossibile connettersi alle cuffie. Sono accese e fuori dal case?"))
            }
        }
    }

    private suspend fun runLink(l: RfcommLink) = coroutineScope {
        val decoder = FrameDecoder()
        val init = launch { initSequence() }
        val buf = ByteArray(1024)
        try {
            while (isActive) {
                val n = l.input.read(buf)
                if (n < 0) break
                for (m in decoder.feed(buf, n)) handle(m)
            }
        } finally {
            init.cancel()
        }
    }

    /** Init sequence (§6): wait 300 ms, then one message every 200 ms. */
    private suspend fun initSequence() {
        delay(300)
        val steps: List<suspend () -> Unit> = listOf(
            { send(Cmd.HANDSHAKE) },
            { send(Cmd.PRODUCT_ID) },
            { send(Cmd.BROADCAST_CODES) },
            { readFeatures() },
            { readAnc() },
            { send(Cmd.BATTERY, seq = 0xF0) },
            { send(Cmd.WEARING, seq = 0xF2) },
            { send(Cmd.FIRMWARE) },
            { send(Cmd.EQ_CURRENT) },
        )
        for (step in steps) {
            step()
            delay(200)
        }
        delay(800)
        if (!subscribed) subscribe(listOf(0x01, 0x02, 0x03)) // fallback when 0x8200 never came
    }

    private suspend fun readAnc() = send(Cmd.ANC_QUERY, byteArrayOf(0x01, 0x01))

    /** Conservative id list: a long list dropped the link on some models. 05 is always asked first. */
    private suspend fun readFeatures() {
        val ids = byteArrayOf(0x05, Feature.WEAR_DETECTION.toByte(), Feature.GAME_MODE.toByte(), Feature.DUAL_CONNECTION.toByte())
        send(Cmd.FEATURES_QUERY, byteArrayOf(ids.size.toByte()) + ids, seq = 0x00)
    }

    private suspend fun subscribe(offered: List<Int>) {
        subscribed = true
        val wanted = setOf(0x01, 0x02, 0x03, 0x04, 0x08, 0x0B)
        val codes = offered.filter { it in wanted }.ifEmpty { listOf(0x01, 0x02, 0x03) }
        if (bitmap.allows(Cmd.SUBSCRIBE)) {
            // Count first. Never send "01 01 02 02" (battery only): wearing would never be pushed.
            send(Cmd.SUBSCRIBE, byteArrayOf(codes.size.toByte()) + codes.map { it.toByte() }.toByteArray())
        } else {
            codes.forEach { send(Cmd.SUBSCRIBE_ONE, byteArrayOf(it.toByte())) }
        }
    }

    // ---- incoming ---------------------------------------------------------------------------

    private suspend fun handle(m: Message) {
        logLine("RX: ${m.toHexFrame()}  (${Cmd.describe(m.cmd)})")
        if (m.isReply) handleReply(m) else handleRequestOrPush(m)
    }

    private fun Message.toHexFrame() = "cmd=%04X seq=%02X [%s]".format(cmd, seq, payload.toHex())

    private suspend fun handleReply(m: Message) {
        val p = m.payload
        val ok = p.isNotEmpty() && p[0].toInt() == 0
        when (m.baseCmd) {
            Cmd.HANDSHAKE -> {
                bitmap = Bitmap.fromHandshakeReply(p)
                _state.update {
                    it.copy(
                        supportsAnc = bitmap.allows(Cmd.ANC_SET),
                        supportsEq = bitmap.allows(Cmd.EQ_SELECT),
                        supportsFind = bitmap.allows(Cmd.FIND_EARBUDS),
                    )
                }
            }
            Cmd.PRODUCT_ID -> Parsers.productId(p)?.let { id -> _state.update { it.copy(productId = id) } }
            Cmd.FIRMWARE -> Parsers.firmware(p)?.let { fw -> _state.update { it.copy(firmware = fw) } }
            Cmd.BATTERY -> applyBattery(Parsers.battery(p))
            Cmd.WEARING -> applyWear(Parsers.wearingReply(p))
            Cmd.ANC_QUERY -> Parsers.ancRaw(p)?.let(::applyAnc)
            Cmd.FEATURES_QUERY -> applyFeatures(Parsers.featurePairs(p, 1))
            Cmd.EQ_CURRENT -> if (ok && p.size >= 2) _state.update { it.copy(eqId = p[1].toInt() and 0xFF) }
            Cmd.BROADCAST_CODES -> subscribe(Parsers.offeredCodes(p))
            Cmd.FEATURE_WRITE -> {
                // Status 00 = accepted, not applied: read it back. 01 = no such id, 02 = refused now.
                if (!ok) notice("Impostazione rifiutata dalle cuffie (stato %02X)".format((p.firstOrNull()?.toInt() ?: 0) and 0xFF))
                scope.launch(Dispatchers.IO) { delay(1_200); readFeatures() }
            }
            Cmd.ANC_SET -> {
                if (p.firstOrNull()?.toInt() == 0x0E) notice("Metti almeno un auricolare nell'orecchio per cambiare modalità")
                scope.launch(Dispatchers.IO) { delay(400); readAnc() }
            }
            Cmd.EQ_SELECT -> scope.launch(Dispatchers.IO) { delay(300); send(Cmd.EQ_CURRENT) }
            Cmd.FIND_EARBUDS -> if (!ok) _state.update { it.copy(finding = false) }
        }
    }

    private suspend fun handleRequestOrPush(m: Message) {
        val p = m.payload
        when {
            m.cmd == Cmd.PUSH && m.isPush && p.isNotEmpty() -> handlePush(m)
            m.cmd == Cmd.FEATURE_PUSH -> applyFeatures(Parsers.featurePairs(p, 0))
            m.cmd == Cmd.EQ_PUSH && p.isNotEmpty() -> _state.update { it.copy(eqId = p[0].toInt() and 0xFF) }

            // Requests from the buds. Some firmwares reset the link if these go unanswered.
            m.cmd == Cmd.TIME_REQUEST ->
                answer(m, Parsers.timeAnswer(System.currentTimeMillis() / 1000))
            m.cmd == Cmd.FOREGROUND_APP_REQUEST -> answer(m, byteArrayOf(0x00, 0x01, 0x00))
            m.cmd == Cmd.APP_CAPS_REQUEST -> answer(m, byteArrayOf(0x00, 0x00, 0x00))
            m.cmd == Cmd.SPATIAL_MODE_REQUEST -> answer(m, byteArrayOf(0x01))
        }
    }

    private suspend fun handlePush(m: Message) {
        val p = m.payload
        when (p[0].toInt() and 0xFF) {
            Event.BATTERY -> applyBattery(Parsers.battery(p))
            Event.WEARING -> applyWear(Parsers.wearingPush(p))
            Event.ANC -> Parsers.ancRaw(p)?.let(::applyAnc) // hold-cycle pushes (03 02 ..) are ignored
            Event.GAME_MODE -> {
                // On four product ids the state is byte 3 (<x> <x> <state>), else byte 1.
                val s = _state.value
                val idx = if (s.productId in GAME_MODE_ALT_LAYOUT) 3 else 1
                p.getOrNull(idx)?.let { v -> applyFeatures(mapOf(Feature.GAME_MODE to (v.toInt() and 0xFF))) }
            }
            Event.CONNECTED_DEVICES -> sendRaw(Cmd.PUSH or 0x8000, byteArrayOf(0x00, 0xF2.toByte()), m.seq)
            Event.DIAGNOSTIC_JSON -> sendRaw(Cmd.PUSH or 0x8000, diagnosticAnswer(p), m.seq)
        }
    }

    /** `00 F4 {"cmd":<its cmd>}`; `01 F4` when not a JSON object; `00 F4` when empty. */
    private fun diagnosticAnswer(p: ByteArray): ByteArray {
        if (p.size <= 1) return byteArrayOf(0x00, 0xF4.toByte())
        val text = String(p, 1, p.size - 1, Charsets.UTF_8).trim()
        if (!text.startsWith("{")) return byteArrayOf(0x01, 0xF4.toByte())
        val cmd = Regex("\"cmd\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)
        val json = if (cmd != null) "{\"cmd\":$cmd}" else "{}"
        return byteArrayOf(0x00, 0xF4.toByte()) + json.toByteArray(Charsets.UTF_8)
    }

    // ---- state updates ----------------------------------------------------------------------

    private fun applyBattery(list: List<Parsers.BatteryPart>) {
        if (list.isEmpty()) return
        _state.update { s ->
            var l = s.left; var r = s.right; var c = s.caseBattery
            for (b in list) {
                if (b.level == 0) continue // 0 = not known: keep the last level
                val info = BatteryInfo(b.level, b.charging)
                when (b.part) { 1 -> l = info; 2 -> r = info; 3 -> c = info }
            }
            s.copy(left = l, right = r, caseBattery = c)
        }
    }

    private fun applyWear(list: List<Parsers.WearPart>) {
        if (list.isEmpty()) return
        _state.update { s ->
            val m = s.wear.toMutableMap()
            var seen = s.seenInEar
            for (w in list) {
                val st = when (w.state) {
                    3, 7 -> WearState.InEar
                    1, 5 -> WearState.Out
                    0, 4 -> WearState.InCase
                    else -> WearState.Unknown
                }
                if (st == WearState.InEar) seen = true
                m[w.part] = st
            }
            s.copy(wear = m, seenInEar = seen)
        }
    }

    private fun applyAnc(raw: Int) {
        val mode = AncMode.fromRaw(raw)
        _state.update { it.copy(ancRaw = raw, anc = if (mode == AncMode.Unknown) it.anc else mode) }
    }

    private fun applyFeatures(pairs: Map<Int, Int>) {
        if (pairs.isEmpty()) return
        _state.update { s -> s.copy(features = s.features + pairs.mapValues { it.value != 0 }) }
    }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    // ---- sending ----------------------------------------------------------------------------

    private fun nextSeq(): Int = seqCounter.updateAndGet { it % 0xBF + 1 } // 01..BF: generic counter

    private fun io(block: suspend () -> Unit) {
        scope.launch(Dispatchers.IO) { block() }
    }

    private suspend fun send(cmd: Int, payload: ByteArray = ByteArray(0), seq: Int = nextSeq()) {
        if (!bitmap.allows(cmd)) {
            logLine("SKIP 0x%04X: non abilitato dalla bitmap delle cuffie".format(cmd))
            return
        }
        sendRaw(cmd, payload, seq)
    }

    private suspend fun answer(request: Message, payload: ByteArray) =
        sendRaw(request.cmd or 0x8000, payload, request.seq)

    private suspend fun sendRaw(cmd: Int, payload: ByteArray, seq: Int) {
        val l = link ?: return
        val frame = Frame.encode(cmd, seq, payload)
        try {
            writeLock.withLock { l.write(frame) }
            logLine("TX: ${frame.toHex()}  (${Cmd.describe(cmd)})")
        } catch (e: IOException) {
            logLine("Errore di scrittura: ${e.message}")
        }
    }

    private fun logLine(text: String) {
        val line = "${TIME.format(Date())} $text"
        _log.update { (it + line).takeLast(MAX_LOG_LINES) }
    }

    companion object {
        private const val MAX_RETRIES = 8
        private const val MAX_LOG_LINES = 600
        private val TIME = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
        private val GAME_MODE_ALT_LAYOUT = setOf("062410", "062810", "063010", "063410")
    }
}
