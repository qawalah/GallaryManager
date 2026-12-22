package com.photomanager.client.data

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

/**
 * "Is there a Photo Manager on this network?"
 *
 * One UDP datagram out, one small JSON datagram back per server, and the
 * address is taken from where the answer came - which is the one thing nobody
 * should have to type. Ported from the server's own `core/discovery.py` so
 * there is one definition of the exchange rather than two that drift.
 *
 * Two things that are easy to get wrong and are handled here:
 *
 * **255.255.255.255 is not enough.** On plenty of Android builds the global
 * broadcast is dropped, and the one that actually goes out is the
 * subnet-directed one (192.168.0.255). So both are sent, and every interface's
 * own broadcast address as well.
 *
 * **The multicast lock.** Wifi hardware filters broadcast frames when the
 * screen is saving power, so the shout goes out and the answer is dropped below
 * the app. Taking the lock for the second and a half this takes is the
 * difference between "nothing found" and a list.
 */
object Discovery {

    const val PORT = 8845
    private val ASK = "photo-manager?".toByteArray()
    private const val MAX = 1464          // the server caps its reply at 1400

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun find(context: Context, forMillis: Long = 1500L): List<Found> =
        withContext(Dispatchers.IO) {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = try {
                wifi?.createMulticastLock("photo-manager-find")?.apply {
                    setReferenceCounted(true); acquire()
                }
            } catch (e: Exception) { null }

            val found = LinkedHashMap<String, Found>()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 250
                }
                for (to in targets()) {
                    try {
                        socket.send(DatagramPacket(ASK, ASK.size,
                                                   InetSocketAddress(to, PORT)))
                    } catch (e: Exception) {
                        // One interface refusing is not a reason to stop asking
                        // on the others.
                    }
                }
                val until = System.currentTimeMillis() + forMillis
                val buffer = ByteArray(MAX)
                while (System.currentTimeMillis() < until) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: Exception) {
                        continue          // the 250ms timeout, mostly
                    }
                    val said = read(String(packet.data, 0, packet.length))
                        ?: continue
                    val port = said.port.takeIf { it in 1..65535 } ?: 80
                    val where = packet.address?.hostAddress ?: continue
                    found.putIfAbsent(said.id, Found(
                        id = said.id,
                        name = said.name.ifBlank { where },
                        url = "http://$where:$port",
                        platform = said.platform,
                        locked = said.locked,
                    ))
                }
            } catch (e: Exception) {
                // No network, no permission, a stack that will not broadcast.
                // An empty list and a "type the address instead" box is a
                // working app; a crash is not.
            } finally {
                try { socket?.close() } catch (e: Exception) { }
                try { lock?.release() } catch (e: Exception) { }
            }
            found.values.toList()
        }

    private data class Said(
        val id: String, val name: String, val platform: String,
        val port: Int, val locked: Boolean,
    )

    private fun read(text: String): Said? = try {
        val o = json.parseToJsonElement(text) as? JsonObject
        val app = o?.get("app")?.jsonPrimitive?.contentOrNull
        val id = o?.get("id")?.jsonPrimitive?.contentOrNull
        if (app != "photo-manager" || id.isNullOrBlank()) null
        else Said(
            id = id,
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            platform = o["platform"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            port = o["port"]?.jsonPrimitive?.intOrNull ?: 0,
            locked = o["locked"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    } catch (e: Exception) {
        null          // anything that is not our answer is not our problem
    }

    /**
     * Everywhere worth shouting: the global broadcast, and each interface's own.
     * The second is what actually works on most Android builds.
     */
    private fun targets(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (e: Exception) { }
        try {
            for (face in NetworkInterface.getNetworkInterfaces()) {
                if (!face.isUp || face.isLoopback) continue
                for (address in face.interfaceAddresses) {
                    address.broadcast?.let { out.add(it) }
                }
            }
        } catch (e: Exception) { }
        return out.distinctBy { it.hostAddress }
    }
}
