package dev.budsctl.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import dev.budsctl.protocol.Uuids
import java.io.IOException
import java.io.InputStream

/**
 * One long-lived Classic Bluetooth RFCOMM socket to the buds (the protocol is RFCOMM, not BLE).
 *
 * Connect order (OPPO-PROTOCOL.md §1): 079A secure, 1107 secure, 079A insecure, 1107 insecure,
 * then RFCOMM channel 15 by reflection. Each try is cut after 12 s.
 */
class RfcommLink private constructor(private val socket: BluetoothSocket) {
    val input: InputStream get() = socket.inputStream

    @Synchronized
    @Throws(IOException::class)
    fun write(bytes: ByteArray) {
        socket.outputStream.write(bytes)
        socket.outputStream.flush()
    }

    fun close() {
        try { socket.close() } catch (_: IOException) {}
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000L

        /** Blocking. Call from Dispatchers.IO. Needs BLUETOOTH_CONNECT on Android 12+. */
        @SuppressLint("MissingPermission")
        @Throws(IOException::class)
        fun open(context: Context, address: String, log: (String) -> Unit): RfcommLink {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: throw IOException("Bluetooth non disponibile")
            if (!adapter.isEnabled) throw IOException("Bluetooth spento")
            val device = try {
                adapter.getRemoteDevice(address)
            } catch (e: IllegalArgumentException) {
                throw IOException("Indirizzo non valido")
            }
            try { adapter.cancelDiscovery() } catch (_: SecurityException) {}

            val attempts: List<Pair<String, () -> BluetoothSocket>> = listOf(
                "079A secure" to { device.createRfcommSocketToServiceRecord(Uuids.OPPO_079A) },
                "1107 secure" to { device.createRfcommSocketToServiceRecord(Uuids.OPPO_1107) },
                "079A insecure" to { device.createInsecureRfcommSocketToServiceRecord(Uuids.OPPO_079A) },
                "1107 insecure" to { device.createInsecureRfcommSocketToServiceRecord(Uuids.OPPO_1107) },
                "channel 15" to { channelSocket(device, 15) },
            )
            var last: Exception? = null
            for ((name, make) in attempts) {
                var socket: BluetoothSocket? = null
                try {
                    log("Connessione: $name")
                    socket = make()
                    connectWithWatchdog(socket)
                    log("Connesso via $name")
                    return RfcommLink(socket)
                } catch (e: Exception) {
                    last = e
                    log("  $name fallito: ${e.message}")
                    try { socket?.close() } catch (_: IOException) {}
                }
            }
            throw IOException(last?.message ?: "connessione fallita")
        }

        private fun connectWithWatchdog(socket: BluetoothSocket) {
            val watchdog = Thread {
                try {
                    Thread.sleep(CONNECT_TIMEOUT_MS)
                    socket.close() // unblocks connect()
                } catch (_: InterruptedException) {
                }
            }
            watchdog.isDaemon = true
            watchdog.start()
            try {
                socket.connect()
            } finally {
                watchdog.interrupt()
            }
        }

        private fun channelSocket(device: BluetoothDevice, channel: Int): BluetoothSocket {
            val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            return m.invoke(device, channel) as BluetoothSocket
        }
    }
}
