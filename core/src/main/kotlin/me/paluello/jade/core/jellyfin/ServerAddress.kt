package me.paluello.jade.core.jellyfin

import java.net.URI

/** Turns what a person types in the "server address" field into base URLs to try. */
object ServerAddress {
    /**
     * Base URLs to try, in order. Without a scheme, `https` is tried before `http`.
     * The result never ends with a slash; path prefix (reverse proxy) and port are kept.
     */
    fun candidates(input: String): List<String> {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.contains(" ")) throw JellyfinError.InvalidAddress
        val lower = trimmed.lowercase()
        val hasScheme = lower.startsWith("http://") || lower.startsWith("https://")
        val raw = if (hasScheme) listOf(trimmed) else listOf("https://$trimmed", "http://$trimmed")
        return raw.map { clean(it) }
    }

    private fun clean(string: String): String {
        val uri = try { URI(string) } catch (e: Exception) { throw JellyfinError.InvalidAddress }
        val host = uri.host
        if (host.isNullOrEmpty()) throw JellyfinError.InvalidAddress
        // Addresses pasted from the browser carry `/web/...`, a query or a fragment.
        var parts = (uri.rawPath ?: "").split("/").filter { it.isNotEmpty() }
        val web = parts.indexOfFirst { it.lowercase() == "web" }
        if (web >= 0) parts = parts.take(web)
        val path = if (parts.isEmpty()) "" else "/" + parts.joinToString("/")
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        val hostPart = if (host.contains(":") && !host.startsWith("[")) "[$host]" else host
        return "${uri.scheme.lowercase()}://$hostPart$port$path"
    }

    /** The host part of a base URL, for display. */
    fun host(baseUrl: String): String = try { URI(baseUrl).host ?: baseUrl } catch (e: Exception) { baseUrl }
}
