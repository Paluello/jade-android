package me.paluello.jade.core.logic

import java.text.Normalizer
import java.util.Locale
import me.paluello.jade.core.i18n.AppLanguage
import me.paluello.jade.core.i18n.tr

/**
 * When a play counts as "listened" and when it is a skip. The same rule as ListenBrainz and Last.fm:
 * at least 30 seconds, and half the song or 4 minutes, whichever comes first.
 */
object PlayRules {
    const val MINIMUM_SECONDS = 30.0
    const val ENOUGH_SECONDS = 240.0

    fun isCounted(secondsPlayed: Double, durationSeconds: Double?): Boolean {
        if (secondsPlayed < MINIMUM_SECONDS) return false
        if (durationSeconds == null || durationSeconds <= 0) return secondsPlayed >= ENOUGH_SECONDS
        return secondsPlayed >= minOf(ENOUGH_SECONDS, durationSeconds / 2)
    }

    /** A skip is the person moving on within the first 30 seconds. A song that simply ends is never a skip. */
    fun isSkip(secondsPlayed: Double, endedByUser: Boolean): Boolean = endedByUser && secondsPlayed < MINIMUM_SECONDS
}

private val marks = Regex("\\p{Mn}+")

/** Folds text for search: no case, no accents, one kind of apostrophe. "Perché" and "perche" match. */
object SearchFold {
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKD).replace(marks, "").lowercase(Locale.ROOT)
            .replace('’', '\'').replace('‘', '\'')

    /** A LIKE pattern for [term], already folded. `%` and `_` are dropped, as in the name search. */
    fun likePattern(term: String): String = "%" + fold(term).replace("%", "").replace("_", "") + "%"

    /** A LIKE pattern on the raw text (names), `%` and `_` dropped. */
    fun rawPattern(term: String): String = "%" + term.replace("%", "").replace("_", "") + "%"
}

/** Compares artist names the way a person would: case, accents, extra spaces and dash variants don't count. */
object ArtistNameKey {
    fun make(name: String): String {
        val folded = Normalizer.normalize(name, Normalizer.Form.NFKD).replace(marks, "").lowercase(Locale.ROOT)
        val dashes = folded.map { if (it in "‐‑‒–—―") '-' else it }.joinToString("")
        return dashes.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }
}

object DownloadNaming {
    private val audioExtensions = setOf("flac", "mp3", "m4a", "aac", "alac", "opus", "ogg", "oga", "wav", "aif", "aiff", "m4b", "mka", "wma", "ape")

    /** `<trackId>.<ext>`: the extension comes from the server's file name when it has one. */
    fun fileName(trackId: String, suggested: String?, container: String?): String {
        val safeId = trackId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        var ext: String? = null
        if (suggested != null) {
            val dot = suggested.lastIndexOf('.')
            if (dot >= 0 && dot != suggested.length - 1) ext = suggested.substring(dot + 1).lowercase()
        }
        if (ext == null && container != null) {
            val parts = container.lowercase().split(",")
            ext = parts.firstOrNull { it in audioExtensions } ?: parts.firstOrNull()
        }
        return "$safeId.${ext ?: "mp3"}"
    }

    /** The file name from a `Content-Disposition` header, if any. */
    fun fromContentDisposition(header: String?): String? {
        if (header == null) return null
        Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let {
            return java.net.URLDecoder.decode(it.groupValues[1], "UTF-8")
        }
        return Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
    }
}

object Format {
    fun duration(seconds: Double?): String {
        if (seconds == null || !seconds.isFinite() || seconds < 0) return ""
        val total = Math.round(seconds).toInt()
        return "%d:%02d".format(total / 60, total % 60)
    }

    fun totalMinutes(durations: List<Double?>): String = tr("%s min", Math.round(durations.filterNotNull().sum() / 60))

    fun bytes(count: Long): String {
        if (count < 1000) return tr("%s byte", count)
        val units = listOf("kB", "MB", "GB", "TB")
        var value = count.toDouble()
        var unit = -1
        while (value >= 1000 && unit < units.size - 1) { value /= 1000; unit++ }
        return String.format(AppLanguage.locale, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
    }

    fun songs(count: Int): String = if (count == 1) tr("1 brano") else tr("%s brani", count)
}

/** Which files the Android player plays as they are. The rest Jellyfin converts to AAC and sends as HLS. */
object PlaybackFormats {
    private val direct = setOf("opus", "webm", "mp3", "aac", "m4a", "m4b", "mp4", "mov", "flac", "ogg", "oga", "wav")

    /**
     * True when the server will send the file as it is. Jellyfin gives the container as "flac" or "mov,mp4,m4a":
     * any match counts. Unknown containers count as direct, as before.
     */
    fun playsDirectly(container: String?): Boolean {
        val parts = container?.lowercase()?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        return parts.isEmpty() || parts.any { it in direct }
    }
}
