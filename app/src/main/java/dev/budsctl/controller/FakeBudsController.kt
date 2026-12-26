package dev.budsctl.controller

import dev.budsctl.protocol.AncMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Demo controller with made-up data, to work on the UI without buds. */
class FakeBudsController(private val scope: CoroutineScope) : BudsController {

    private val _state = MutableStateFlow(BudsState())
    override val state: StateFlow<BudsState> = _state.asStateFlow()
    private val _log = MutableStateFlow(listOf("Modalità demo: nessun traffico reale"))
    override val log: StateFlow<List<String>> = _log.asStateFlow()

    override fun connect(address: String, name: String?) {
        _state.value = BudsState(connection = ConnectionState.Connecting, deviceName = name)
        scope.launch {
            delay(900)
            _state.value = BudsState(
                connection = ConnectionState.Connected,
                deviceName = name ?: "OnePlus Nord Buds 3",
                productId = "000000",
                firmware = "1.0.0",
                left = BatteryInfo(82, false),
                right = BatteryInfo(76, true),
                caseBattery = BatteryInfo(54, false),
                wear = mapOf(1 to WearState.InEar, 2 to WearState.InEar, 3 to WearState.InCase),
                seenInEar = true,
                anc = AncMode.Anc,
                eqId = 0,
                features = mapOf(0x04 to true, 0x06 to false, 0x11 to true),
            )
        }
    }

    override fun disconnect() { _state.value = BudsState() }
    override fun setAnc(mode: AncMode) = _state.update { it.copy(anc = mode) }
    override fun setEq(id: Int) = _state.update { it.copy(eqId = id) }
    override fun setFeature(id: Int, on: Boolean) =
        _state.update { it.copy(features = it.features + (id to on)) }
    override fun findEarbuds(on: Boolean) = _state.update { it.copy(finding = on) }
    override fun clearNotice() = _state.update { it.copy(notice = null) }
    override fun clearLog() { _log.value = emptyList() }
}
