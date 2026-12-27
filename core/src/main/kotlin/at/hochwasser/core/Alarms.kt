package at.hochwasser.core

/**
 * Ein Alarm gilt entweder für einen einzelnen Pegel (hzbNr) oder für alle Pegel eines Flusses.
 * Ausgelöst wird ab einer Abflussklasse (z.B. HQ1) oder ab einem eigenen Wasserstand in cm.
 */
data class AlarmRule(
    val scope: Scope,
    /** hzbNr bei STATION, Flussname bei RIVER */
    val key: String,
    val minClass: FlowClass? = null,
    val minLevelCm: Int? = null,
) {
    enum class Scope { STATION, RIVER }

    fun appliesTo(r: StationReading): Boolean = when (scope) {
        Scope.STATION -> r.hzbNr == key
        Scope.RIVER -> r.river.equals(key, ignoreCase = true)
    }

    fun isTriggeredBy(r: StationReading, flowClass: FlowClass): Boolean {
        val byClass = minClass != null && flowClass != FlowClass.UNKNOWN && flowClass >= minClass
        val byLevel = minLevelCm != null && r.waterLevelCm != null && r.waterLevelCm >= minLevelCm
        return byClass || byLevel
    }

    /** @param levelBased Pegel mit Wasserstand-Stufen (eigene Messstation): Stufen mit Namen statt HQ */
    fun describe(levelBased: Boolean = false): String = buildList {
        minClass?.let { add(if (levelBased) "ab ${LevelConfig.label(it)}" else "ab ${it.label.substringBefore('–')}") }
        minLevelCm?.let { add("ab $it cm") }
    }.joinToString(" oder ")
}

/**
 * @param escalated true, wenn für den Pegel schon gemeldet wurde und er seither in eine höhere Klasse gestiegen ist
 */
data class AlarmHit(val reading: StationReading, val flowClass: FlowClass, val rule: AlarmRule, val escalated: Boolean = false)

object AlarmEvaluator {
    /**
     * Meldet jede Überschreitung einmal und dann erneut, sobald der Pegel in eine höhere Klasse steigt
     * (z.B. von HQ1 auf HQ5). Fällt er unter die Schwelle, beginnt alles von vorn.
     *
     * @param alreadyAlerted Pegel (hzbNr), für die schon benachrichtigt wurde, mit der Klasse bei der letzten Meldung
     * @return neue Treffer und die aktualisierte Zuordnung. Pegel, die in [readings] gerade fehlen,
     *   behalten ihren Eintrag, damit ein kurzer Datenausfall keine doppelte Meldung auslöst.
     */
    fun evaluate(
        rules: List<AlarmRule>,
        readings: List<StationReading>,
        alreadyAlerted: Map<String, FlowClass>,
        classOf: (StationReading) -> FlowClass = { it.flowClass },
    ): Pair<List<AlarmHit>, Map<String, FlowClass>> {
        val hits = mutableListOf<AlarmHit>()
        val present = readings.mapTo(mutableSetOf()) { it.hzbNr }
        val active = alreadyAlerted.filterKeys { it !in present }.toMutableMap()
        for (r in readings) {
            val cls = classOf(r)
            val rule = rules.firstOrNull { it.appliesTo(r) && it.isTriggeredBy(r, cls) } ?: continue
            val before = alreadyAlerted[r.hzbNr]
            when {
                before == null -> hits += AlarmHit(r, cls, rule)
                cls > before -> hits += AlarmHit(r, cls, rule, escalated = true)
            }
            active[r.hzbNr] = if (before != null && before > cls) before else cls
        }
        return hits to active
    }
}
