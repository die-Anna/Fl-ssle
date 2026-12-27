package at.hochwasser.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Wie alt ist ein Messwert? Alte Werte sollen nicht wie aktuelle aussehen,
 * sonst wiegt man sich bei einem ausgefallenen Pegel in falscher Sicherheit.
 */
object DataAge {
    /** Ab diesem Alter gilt ein Messwert als veraltet (vowis misst alle 15 Minuten). */
    val STALE: Duration = Duration.ofHours(2)

    val VIENNA: ZoneId = ZoneId.of("Europe/Vienna")
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY_CLOCK = DateTimeFormatter.ofPattern("dd.MM. HH:mm")

    /** Ohne Zeitangabe lässt sich nichts sagen: dann nicht als veraltet markieren. */
    fun isStale(measuredAt: Instant?, now: Instant = Instant.now()): Boolean =
        measuredAt != null && Duration.between(measuredAt, now) > STALE

    /** „14:30 Uhr“ für heute, sonst mit Datum: „23.12. 14:30 Uhr“. */
    fun timeLabel(measuredAt: Instant, now: Instant = Instant.now(), zone: ZoneId = VIENNA): String {
        val t = measuredAt.atZone(zone)
        val today = now.atZone(zone).toLocalDate()
        val fmt = if (t.toLocalDate() == today) CLOCK else DAY_CLOCK
        return "${fmt.format(t)} Uhr"
    }
}
