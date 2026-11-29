package me.paluello.jade.core.jellyfin

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Jellyfin sends dates like `2024-05-01T10:20:30.1234567Z` (7 fractional digits), sometimes without a zone. */
object JellyfinDate {
    private val zone = Regex("""([+-]\d{2}:?\d{2}|Z)$""")

    fun parse(string: String): Instant? {
        var s = string.trim()
        if (s.isEmpty()) return null
        // Jellyfin sometimes omits the time zone (`0001-01-01T00:00:00`): read it as UTC.
        if (!zone.containsMatchIn(s)) s += "Z"
        return try {
            OffsetDateTime.parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
        } catch (e: Exception) {
            try { Instant.parse(s) } catch (e: Exception) { null }
        }
    }

    fun format(instant: Instant): String = instant.truncatedTo(ChronoUnit.SECONDS).toString()
}
