package me.paluello.jade.core.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A song's lyrics. Synced lyrics carry the second each line starts. */
@Serializable
data class Lyrics(val lines: List<Line>, val isSynced: Boolean) {
    @Serializable
    data class Line(val text: String, val start: Double? = null)

    /** Index of the line being sung at [seconds], or null before the first line or for unsynced lyrics. */
    fun activeLine(seconds: Double): Int? {
        if (!isSynced) return null
        var result: Int? = null
        for ((index, line) in lines.withIndex()) {
            val start = line.start ?: continue
            if (start <= seconds) result = index else break
        }
        return result
    }
}

@Serializable
internal data class LyricDto(
    @SerialName("Metadata") val metadata: Metadata? = null,
    @SerialName("Lyrics") val lyrics: List<Line>? = null,
) {
    @Serializable
    data class Metadata(@SerialName("IsSynced") val isSynced: Boolean? = null)

    @Serializable
    data class Line(@SerialName("Text") val text: String? = null, @SerialName("Start") val start: Long? = null)

    fun toLyrics(): Lyrics? {
        val lines = (lyrics ?: emptyList()).map { Lyrics.Line(it.text ?: "", it.start?.let { s -> s.toDouble() / 10_000_000 }) }
        if (lines.isEmpty()) return null
        val synced = (metadata?.isSynced ?: false) || lines.any { (it.start ?: 0.0) > 0 }
        return Lyrics(lines, synced)
    }
}
