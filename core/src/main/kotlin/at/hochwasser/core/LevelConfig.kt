package at.hochwasser.core

import java.time.Duration
import java.time.Instant

/**
 * Klassen über den Wasserstand statt über HQ-Werte, für Stationen ohne Abfluss.
 * Die Stufen werden auf die bestehenden Klassen abgebildet, damit Farben, Sortierung und Alarme weiter funktionieren:
 * trocken = LOW, darunter = NORMAL, Vorwarnung = HQ1, Alarm = HQ10, kritisch = HQ100.
 */
data class LevelConfig(
    val warnCm: Double? = DEFAULT_WARN_CM,
    val alarmCm: Double? = DEFAULT_ALARM_CM,
    val criticalCm: Double? = null,
    /** Bis zu diesem Wasserstand gilt der Bach als trocken. */
    val dryCm: Double = DEFAULT_DRY_CM,
    /** Ab diesem Alter gelten die Werte als veraltet (Sensor oder Gateway offline). */
    val staleAfter: Duration = DEFAULT_STALE_AFTER,
) {
    fun classify(levelCm: Double?): FlowClass = when {
        levelCm == null -> FlowClass.UNKNOWN
        criticalCm != null && levelCm >= criticalCm -> FlowClass.HQ100
        alarmCm != null && levelCm >= alarmCm -> FlowClass.HQ10
        warnCm != null && levelCm >= warnCm -> FlowClass.HQ1
        levelCm <= dryCm -> FlowClass.LOW
        else -> FlowClass.NORMAL
    }

    fun isDry(levelCm: Number?): Boolean = levelCm != null && levelCm.toDouble() <= dryCm

    fun isStale(measuredAt: Instant?, now: Instant = Instant.now()): Boolean =
        measuredAt == null || Duration.between(measuredAt, now) > staleAfter

    /** Stufen für die Alarm-Auswahl: Klasse und Text, nur die eingestellten. */
    fun steps(): List<Pair<FlowClass, String>> = buildList {
        warnCm?.let { add(FlowClass.HQ1 to "Vorwarnung (ab ${cm(it)})") }
        alarmCm?.let { add(FlowClass.HQ10 to "Alarm (ab ${cm(it)})") }
        criticalCm?.let { add(FlowClass.HQ100 to "Kritisch (ab ${cm(it)})") }
    }

    companion object {
        const val DEFAULT_WARN_CM = 75.0
        const val DEFAULT_ALARM_CM = 100.0
        const val DEFAULT_DRY_CM = 0.5
        val DEFAULT_STALE_AFTER: Duration = Duration.ofMinutes(30)

        /** Wie die Klassen bei Stationen mit Wasserstand-Stufen heißen. */
        fun label(c: FlowClass): String = when (c) {
            FlowClass.UNKNOWN -> "unbekannt"
            FlowClass.LOW -> "trocken"
            FlowClass.BELOW_MEAN, FlowClass.NORMAL -> "normal"
            FlowClass.HQ1, FlowClass.HQ5 -> "Vorwarnung"
            FlowClass.HQ10, FlowClass.HQ30 -> "Alarm"
            FlowClass.HQ100, FlowClass.HQ300 -> "kritisch"
        }

        private fun cm(v: Double) = if (v % 1.0 == 0.0) "${v.toInt()} cm" else "$v cm"
    }
}

/** Texte für die Klasse einer Station, egal ob vowis oder eigene Messstation. */
object StationLabels {
    fun classLabel(c: FlowClass, levelBased: Boolean): String = when {
        levelBased -> LevelConfig.label(c)
        c == FlowClass.UNKNOWN -> "unbekannt"
        c == FlowClass.LOW -> "niedrig"
        c == FlowClass.BELOW_MEAN -> "unter Mittel"
        c == FlowClass.NORMAL -> "normal"
        else -> "Hochwasser ${c.name}"
    }

    fun classLabel(s: Station, c: FlowClass): String = classLabel(c, s.details?.level != null)
}

/** Eigene Messstation meldet sich nicht mehr (Sensor oder Gateway offline). vowis-Pegel sind nie „veraltet“. */
fun Station.isStale(now: Instant = Instant.now()): Boolean =
    details?.level?.isStale(reading.measuredAt, now) == true
