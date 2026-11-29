package me.paluello.jade.core.jellyfin

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import me.paluello.jade.core.http.HttpTransport

/** A Jellyfin server found on the local network. */
data class DiscoveredServer(val id: String, val name: String, val address: String)

/** Looks for Jellyfin on the home network by asking every address of the phone's subnet on port 8096. */
object ServerDiscovery {
    /** The other addresses of the phone's /24. Bigger networks are cut to the phone's own /24. */
    fun subnetHosts(ip: String, netmask: String): List<String> {
        fun octets(s: String): List<Int>? {
            val parts = s.split(".").mapNotNull { it.toIntOrNull() }
            return if (parts.size == 4 && parts.all { it in 0..255 }) parts else null
        }
        val address = octets(ip) ?: return emptyList()
        val mask = octets(netmask) ?: return emptyList()
        val network = address.zip(mask).map { (a, m) -> a and m }
        val base = if (mask[2] == 255) network else listOf(address[0], address[1], address[2], 0)
        if (!(mask[3] == 0 || mask[2] != 255)) {
            // Smaller than /24: scan only what the mask allows.
            val size = 256 - mask[3]
            return (1 until maxOf(size - 1, 1)).map { "${base[0]}.${base[1]}.${base[2]}.${base[3] + it}" }.filter { it != ip }
        }
        return (1..254).map { "${base[0]}.${base[1]}.${base[2]}.$it" }.filter { it != ip }
    }

    /** Netmask string ("255.255.255.0") for a prefix length (24). */
    fun netmask(prefixLength: Int): String {
        val bits = if (prefixLength <= 0) 0L else (0xFFFFFFFFL shl (32 - prefixLength.coerceAtMost(32))) and 0xFFFFFFFFL
        return listOf(24, 16, 8, 0).joinToString(".") { ((bits shr it) and 0xFF).toString() }
    }

    /** Asks each host for `/System/Info/Public` on port 8096, a few dozen at a time, with a short timeout. */
    suspend fun discover(hosts: List<String>, identity: ClientIdentity, transport: HttpTransport,
                         timeoutSeconds: Long = 2, concurrency: Int = 32): List<DiscoveredServer> {
        val found = mutableListOf<DiscoveredServer>()
        val seen = mutableSetOf<String>()
        for (batch in hosts.chunked(concurrency)) {
            val results = coroutineScope {
                batch.map { host ->
                    async {
                        val address = "http://$host:8096"
                        val client = JellyfinClient(address, identity, transport)
                        runCatching { client.publicInfo(timeoutSeconds) }.getOrNull()
                            ?.let { DiscoveredServer(it.id, it.serverName, address) }
                    }
                }.awaitAll()
            }
            for (server in results.filterNotNull()) if (seen.add(server.id)) found += server
        }
        return found
    }
}
