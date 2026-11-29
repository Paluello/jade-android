package me.paluello.jade.core.http

import java.net.URLEncoder

/** Builds `base/path?query` with the query values encoded. `base` never ends with a slash. */
fun buildUrl(base: String, path: String, query: List<Pair<String, String>> = emptyList()): String {
    val root = base.trimEnd('/')
    val cleanPath = path.trimStart('/')
    val url = if (cleanPath.isEmpty()) root else "$root/$cleanPath"
    if (query.isEmpty()) return url
    return url + "?" + query.joinToString("&") { (k, v) -> encode(k) + "=" + encode(v) }
}

fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
