package pt.cinema.remote

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object Net {

    /** Envia o "pacote mágico" Wake-on-LAN para ligar a TV. */
    fun wake(mac: String) {
        val hex = mac.replace(Regex("[^0-9a-fA-F]"), "")
        if (hex.length != 12) return
        val macBytes = ByteArray(6) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val data = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) data[i] = 0xFF.toByte()
        for (i in 0 until 16) System.arraycopy(macBytes, 0, data, 6 + i * 6, 6)
        val targets = mutableListOf("255.255.255.255")
        localIPv4()?.let { targets.add(it.substringBeforeLast('.') + ".255") }
        DatagramSocket().use { s ->
            s.broadcast = true
            repeat(3) {
                for (t in targets) {
                    for (port in intArrayOf(9, 7)) {
                        try { s.send(DatagramPacket(data, data.size, InetAddress.getByName(t), port)) } catch (_: Exception) {}
                    }
                }
                Thread.sleep(120)
            }
        }
    }

    fun localIPv4(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress ?: "" }
                .firstOrNull { it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.") }
        } catch (e: Exception) { null }
    }

    /**
     * Procura TVs LG na rede: primeiro por SSDP (a TV anuncia-se), depois,
     * se nada responder, testa a porta 3001 em todos os endereços da rede local.
     */
    fun discover(context: Context): List<String> {
        val found = ssdp(context)
        if (found.isNotEmpty()) return found
        return portScan()
    }

    private fun ssdp(context: Context): List<String> {
        val result = linkedSetOf<String>()
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("cinema-ssdp")
        try {
            lock?.setReferenceCounted(false)
            lock?.acquire()
            val query = ("M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 2\r\n" +
                "ST: urn:lge-com:service:webos-second-screen:1\r\n\r\n").toByteArray()
            DatagramSocket().use { s ->
                s.soTimeout = 700
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { s.send(DatagramPacket(query, query.size, group, 1900)) }
                val buf = ByteArray(2048)
                val end = System.currentTimeMillis() + 3000
                while (System.currentTimeMillis() < end) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        s.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length)
                        if (text.contains("webos", ignoreCase = true) || text.contains("LG", ignoreCase = false)) {
                            pkt.address.hostAddress?.let { result.add(it) }
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { lock?.release() } catch (_: Exception) {}
        }
        return result.toList()
    }

    private fun portScan(): List<String> {
        val me = localIPv4() ?: return emptyList()
        val base = me.substringBeforeLast('.')
        val hits = Collections.synchronizedList(mutableListOf<String>())
        val pool = Executors.newFixedThreadPool(48)
        for (i in 1..254) {
            val host = "$base.$i"
            if (host == me) continue
            pool.execute {
                try {
                    Socket().use { it.connect(InetSocketAddress(host, 3001), 450) }
                    hits.add(host)
                } catch (_: Exception) {
                }
            }
        }
        pool.shutdown()
        pool.awaitTermination(15, TimeUnit.SECONDS)
        return hits.sorted()
    }
}
