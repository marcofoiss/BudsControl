package dev.budsctl

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.budsctl.controller.BudsController
import dev.budsctl.controller.BudsState
import dev.budsctl.controller.FakeBudsController
import dev.budsctl.controller.OppoBudsController
import dev.budsctl.protocol.AncMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class PairedDevice(val name: String, val address: String)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("budsctl", Context.MODE_PRIVATE)
    private val real: BudsController = OppoBudsController(app, viewModelScope)
    private val fake: BudsController = FakeBudsController(viewModelScope)

    private val _demo = MutableStateFlow(false)
    val isDemo: StateFlow<Boolean> = _demo.asStateFlow()

    private val active: StateFlow<BudsController> =
        _demo.map { if (it) fake else real }.stateIn(viewModelScope, SharingStarted.Eagerly, real)

    val state: StateFlow<BudsState> = active.flatMapLatest { it.state }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudsState())
    val log: StateFlow<List<String>> = active.flatMapLatest { it.log }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var autoTried = false

    /** Paired devices, buds-looking names first. Needs BLUETOOTH_CONNECT on Android 12+. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<PairedDevice> {
        val adapter = getApplication<Application>().getSystemService(BluetoothManager::class.java)?.adapter
            ?: return emptyList()
        return try {
            adapter.bondedDevices.orEmpty()
                .map { PairedDevice(it.name ?: it.address, it.address) }
                .sortedWith(compareByDescending<PairedDevice> { looksLikeBuds(it.name) }.thenBy { it.name.lowercase() })
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    private fun looksLikeBuds(name: String) =
        listOf("buds", "oneplus", "oppo", "realme", "enco").any { name.contains(it, ignoreCase = true) }

    fun connect(device: PairedDevice) {
        prefs.edit().putString(KEY_ADDRESS, device.address).putString(KEY_NAME, device.name).apply()
        active.value.connect(device.address, device.name)
    }

    /** Reconnect to the last device once, when the permission is there. */
    fun autoConnect() {
        if (autoTried || _demo.value) return
        autoTried = true
        val address = prefs.getString(KEY_ADDRESS, null) ?: return
        real.connect(address, prefs.getString(KEY_NAME, null))
    }

    fun startDemo() {
        _demo.value = true
        fake.connect("demo", "OnePlus Nord Buds 3")
    }

    fun disconnect() {
        active.value.disconnect()
        _demo.value = false
    }

    fun setAnc(mode: AncMode) = active.value.setAnc(mode)
    fun setEq(id: Int) = active.value.setEq(id)
    fun setFeature(id: Int, on: Boolean) = active.value.setFeature(id, on)
    fun findEarbuds(on: Boolean) = active.value.findEarbuds(on)
    fun clearNotice() = active.value.clearNotice()
    fun clearLog() = active.value.clearLog()

    private companion object {
        const val KEY_ADDRESS = "last_address"
        const val KEY_NAME = "last_name"
    }
}
