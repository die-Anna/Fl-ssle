package at.hochwasser.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.jsoup.Jsoup
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Eigene Messstation(en) als zweite Datenquelle: ein JSON unter einer frei wählbaren URL.
 * Format siehe docs/eigene-messstation.md. Es reicht ein einzelnes Stationsobjekt
 * oder ein Objekt mit "stations": [...].
 */
object PrivateFeed {
    /** Vorsilbe für die Kennung, damit sie nie mit einer vowis-HZB-Nummer kollidiert. */
    const val ID_PREFIX = "privat:"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): List<Station> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val list = root["stations"] as? JsonArray
        val objects = list?.mapNotNull { it as? JsonObject } ?: listOf(root)
        return objects.mapNotNull { parseStation(it) }
    }

    private fun parseStation(o: JsonObject): Station? {
        val id = o.str("id") ?: return null
        val t = o["thresholds"] as? JsonObject
        val interval = o.num("interval_min")
        val level = LevelConfig(
            warnCm = t.numOr("warn_cm", LevelConfig.DEFAULT_WARN_CM),
            alarmCm = t.numOr("alarm_cm", LevelConfig.DEFAULT_ALARM_CM),
            criticalCm = t?.num("critical_cm"),
            dryCm = t?.num("dry_cm") ?: LevelConfig.DEFAULT_DRY_CM,
            // Drei verpasste Meldungen, aber nie früher als nach 30 Minuten
            staleAfter = interval?.let { Duration.ofSeconds((it * 3 * 60).toLong()) }
                ?.coerceAtLeast(LevelConfig.DEFAULT_STALE_AFTER) ?: LevelConfig.DEFAULT_STALE_AFTER,
        )
        val levelCm = o.num("level_cm")
        val history = (o["history"] as? JsonArray).orEmpty().mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val time = p.str("time")?.let(::parseTime) ?: return@mapNotNull null
            val v = p.num("level_cm") ?: return@mapNotNull null
            TimeValue(time, v)
        }.sortedBy { it.time }
        val measuredAt = o.str("time")?.let(::parseTime)
        val dry = level.isDry(levelCm)

        val details = StationDetails(
            hzbNr = ID_PREFIX + id,
            lat = o.num("lat"),
            lon = o.num("lon"),
            meanDischargeM3s = null,
            hq = emptyMap(),
            level = level,
        )
        val reading = StationReading(
            hzbNr = ID_PREFIX + id,
            name = o.str("name") ?: id,
            river = o.str("water") ?: "Eigene Station",
            basin = null,
            measuredAt = measuredAt,
            dischargeM3s = null,
            waterLevelCm = levelCm?.let { Math.round(it).toInt() },
            // Im trockenen Bach misst der Fühler die Luft: dann keine Wassertemperatur zeigen
            waterTempC = if (dry) null else o.num("water_temp_c"),
            flowClass = level.classify(levelCm),
            trendW = trendOf(history, levelCm, measuredAt),
            batteryPct = o.num("battery_pct")?.let { Math.round(it).toInt() },
        )
        return Station(reading, details, history)
    }

    /**
     * Tendenz aus dem Verlauf: Änderung gegenüber dem Wert vor etwa einer Stunde.
     * Unter 1 cm gilt als gleichbleibend (Radar-Rauschen); das Ergebnis passt zur Schwelle ±0,2 in [StationReading.trend].
     */
    fun trendOf(history: List<TimeValue>, nowCm: Double?, at: Instant?, window: Duration = Duration.ofHours(1)): Double? {
        val current = nowCm ?: history.lastOrNull()?.value ?: return null
        val end = at ?: history.lastOrNull()?.time ?: return null
        val past = history.lastOrNull { !it.time.isAfter(end.minus(window)) }
            ?: history.firstOrNull()?.takeIf { it.time.isBefore(end) } ?: return null
        val delta = current - past.value
        return when {
            delta >= 1.0 -> 1.0
            delta <= -1.0 -> -1.0
            else -> 0.0
        }
    }

    private fun parseTime(s: String): Instant? =
        runCatching { Instant.parse(s) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.num(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()
    }

    /** Fehlt der Schlüssel, gilt der Standard; ein ausdrückliches null schaltet die Stufe ab. */
    private fun JsonObject?.numOr(key: String, default: Double): Double? {
        if (this == null || key !in this) return default
        val e: JsonElement = this.getValue(key)
        if (e is JsonPrimitive && e.contentOrNull == null) return null
        return num(key) ?: default
    }
}

/** Lädt das JSON der eigenen Messstation. Blockierend, also im Hintergrund aufrufen. */
class PrivateClient(private val userAgent: String = "Fluessle (privat)") {
    fun fetch(url: String): List<Station> = PrivateFeed.parse(
        Jsoup.connect(url)
            .userAgent(userAgent)
            .timeout(20_000)
            .maxBodySize(0)
            .ignoreContentType(true)
            .execute()
            .body(),
    )
}
