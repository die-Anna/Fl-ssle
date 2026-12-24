package at.hochwasser.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlarmEvaluatorTest {
    private fun reading(id: String, river: String, cls: FlowClass, level: Int? = 100) =
        StationReading(id, "Station $id", river, null, null, 10.0, level, null, cls, null)

    @Test
    fun riverRuleNotifiesOncePerExceedance() {
        val rules = listOf(AlarmRule(AlarmRule.Scope.RIVER, "Ill", minClass = FlowClass.HQ1))
        val readings = listOf(
            reading("1", "Ill", FlowClass.HQ5),
            reading("2", "Ill", FlowClass.NORMAL),
            reading("3", "Lutz", FlowClass.HQ10),
        )
        val (hits, active) = AlarmEvaluator.evaluate(rules, readings, emptyMap())
        assertEquals(listOf("1"), hits.map { it.reading.hzbNr })
        assertEquals(mapOf("1" to FlowClass.HQ5), active)

        // Beim nächsten Lauf noch über der Schwelle: keine neue Meldung
        val (again, stillActive) = AlarmEvaluator.evaluate(rules, readings, active)
        assertTrue(again.isEmpty())
        assertEquals(mapOf("1" to FlowClass.HQ5), stillActive)

        // Wieder unter der Schwelle: zurückgesetzt, späterer Anstieg meldet erneut
        val calm = listOf(reading("1", "Ill", FlowClass.NORMAL))
        val (_, reset) = AlarmEvaluator.evaluate(rules, calm, stillActive)
        assertTrue(reset.isEmpty())
    }

    @Test
    fun stationRuleWithWaterLevel() {
        val rules = listOf(AlarmRule(AlarmRule.Scope.STATION, "200105", minLevelCm = 150))
        val (low, _) = AlarmEvaluator.evaluate(rules, listOf(reading("200105", "Lutz", FlowClass.NORMAL, 120)), emptyMap())
        assertTrue(low.isEmpty())
        val (high, _) = AlarmEvaluator.evaluate(rules, listOf(reading("200105", "Lutz", FlowClass.NORMAL, 151)), emptyMap())
        assertEquals(1, high.size)
        assertEquals("ab 150 cm", rules[0].describe())
    }

    @Test
    fun notifiesAgainWhenRising() {
        val rules = listOf(AlarmRule(AlarmRule.Scope.RIVER, "Ill", minClass = FlowClass.HQ1))
        val (first, a1) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ1)), emptyMap())
        assertEquals(1, first.size)
        assertFalse(first[0].escalated)

        // Steigt auf HQ10: neue Meldung, als Anstieg markiert
        val (second, a2) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ10)), a1)
        assertEquals(listOf(FlowClass.HQ10), second.map { it.flowClass })
        assertTrue(second[0].escalated)

        // Sinkt auf HQ5 und steigt wieder auf HQ10: kein Hin und Her an Meldungen
        val (down, a3) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ5)), a2)
        assertTrue(down.isEmpty())
        val (up, _) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ10)), a3)
        assertTrue(up.isEmpty())
    }

    @Test
    fun missingStationKeepsItsState() {
        val rules = listOf(AlarmRule(AlarmRule.Scope.STATION, "1", minClass = FlowClass.HQ1))
        val (_, a1) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ5)), emptyMap())
        // Pegel fehlt kurz in den Daten
        val (none, a2) = AlarmEvaluator.evaluate(rules, emptyList(), a1)
        assertTrue(none.isEmpty())
        assertEquals(a1, a2)
        // Taucht wieder auf: keine doppelte Meldung
        val (again, _) = AlarmEvaluator.evaluate(rules, listOf(reading("1", "Ill", FlowClass.HQ5)), a2)
        assertTrue(again.isEmpty())
    }
}
