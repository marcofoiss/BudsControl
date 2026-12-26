package dev.budsctl.controller

import dev.budsctl.protocol.AncMode
import kotlinx.coroutines.flow.StateFlow

enum class WearState { InCase, Out, InEar, Unknown }

data class BatteryInfo(val level: Int, val charging: Boolean)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data object Connected : ConnectionState
    data class Failed(val reason: String) : ConnectionState
}

data class BudsState(
    val connection: ConnectionState = ConnectionState.Disconnected,
    val deviceName: String? = null,
    val productId: String? = null,
    val firmware: String? = null,
    val left: BatteryInfo? = null,
    val right: BatteryInfo? = null,
    val caseBattery: BatteryInfo? = null,
    /** part (1 left, 2 right, 3 case) -> state */
    val wear: Map<Int, WearState> = emptyMap(),
    /** Some models never report "in ear": only show wear labels once it has been seen. */
    val seenInEar: Boolean = false,
    val anc: AncMode? = null,
    val ancRaw: Int? = null,
    val eqId: Int? = null,
    /** feature id -> on/off, only ids the buds answered. */
    val features: Map<Int, Boolean> = emptyMap(),
    val supportsAnc: Boolean = true,
    val supportsEq: Boolean = true,
    val supportsFind: Boolean = true,
    val finding: Boolean = false,
    /** One-shot message for a snackbar. */
    val notice: String? = null,
)

/** The UI only talks to this interface; the real RFCOMM implementation or a fake sits behind it. */
interface BudsController {
    val state: StateFlow<BudsState>
    val log: StateFlow<List<String>>

    fun connect(address: String, name: String?)
    fun disconnect()

    fun setAnc(mode: AncMode)
    fun setEq(id: Int)
    fun setFeature(id: Int, on: Boolean)
    fun findEarbuds(on: Boolean)

    fun clearNotice()
    fun clearLog()
}
