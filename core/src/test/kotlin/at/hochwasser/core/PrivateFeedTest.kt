package at.hochwasser.core

import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrivateFeedTest {
    private val full = """
        {
          "version": 1,
          "stations": [{
            "id": "bach",
            "name": "Brücke Onkel",
            "water": "Mühlbach",
            "lat": 47.41, "lon": 9.74,
            "time": "2026-12-27T18:00:00Z",
            "interval_min": 10,
            "level_cm": 82.4,
            "water_temp_c": 4.5,
            "battery_pct": 87,
            "thresholds": { "warn_cm": 75, "alarm_cm": 100, "critical_cm": 140 },
            "history": [
              { "time": "2026-12-27T17:50:00Z", "level_cm": 80.0 },
              { "time": "2026-12-27T16:50:00Z", "level_cm": 60.0 },
              { "time": "2026-12-27T17:00:00+01:00", "level_cm": 55.0 }
            ]
          }]
        }
    """.trimIndent()

    @Test
    fun parsesFullStation() {
        val s = PrivateFeed.parse(full).single()
        val r = s.reading
        assertEquals("privat:bach", r.hzbNr)
        assertTrue(r.isPrivate)
        assertEquals("Brücke Onkel", r.name)
        assertEquals("Mühlbach", r.river)
        assertEquals(82, r.waterLevelCm)
        assertEquals(4.5, r.waterTempC)
        assertEquals(87, r.batteryPct)
        assertNull(r.dischargeM3s)
        assertEquals(Instant.parse("2026-12-27T18:00:00Z"), r.measuredAt)
        assertEquals(FlowClass.HQ1, r.flowClass)
        assertEquals("Vorwarnung", StationLabels.classLabel(s, r.flowClass))
        assertEquals(47.41, s.details?.lat)
        assertEquals(140.0, s.details?.level?.criticalCm)
        // Mit Zeitzone angegebene Zeiten werden richtig einsortiert
        assertEquals(listOf(55.0, 60.0, 80.0), s.levelHistory.map { it.value })
        // 82 cm gegenüber 60 cm vor einer Stunde: steigend
        assertEquals(1, r.trend)
        assertEquals(Duration.ofMinutes(30), s.details?.level?.staleAfter)
    }

    @Test
    fun singleObjectWithDefaults() {
        val s = PrivateFeed.parse("""{"id":"x","level_cm":"12,5","time":"2026-12-27T18:00:00Z"}""").single()
        assertEquals("x", s.reading.name)
        assertEquals("Eigene Station", s.reading.river)
        assertEquals(13, s.reading.waterLevelCm)
        assertEquals(FlowClass.NORMAL, s.reading.flowClass)
        assertEquals(75.0, s.details?.level?.warnCm)
        assertEquals(100.0, s.details?.level?.alarmCm)
        assertNull(s.details?.level?.criticalCm)
        assertNull(s.reading.trend)
    }

    @Test
    fun dryBrookHidesTemperature() {
        val s = PrivateFeed.parse("""{"id":"x","level_cm":0,"water_temp_c":-3.0}""").single()
        assertEquals(FlowClass.LOW, s.reading.flowClass)
        assertEquals("trocken", StationLabels.classLabel(s, s.reading.flowClass))
        assertNull(s.reading.waterTempC)
    }

    @Test
    fun classesFromLevel() {
        val c = LevelConfig(warnCm = 75.0, alarmCm = 100.0, criticalCm = 140.0)
        assertEquals(FlowClass.UNKNOWN, c.classify(null))
        assertEquals(FlowClass.LOW, c.classify(0.0))
        assertEquals(FlowClass.NORMAL, c.classify(74.9))
        assertEquals(FlowClass.HQ1, c.classify(75.0))
        assertEquals(FlowClass.HQ10, c.classify(100.0))
        assertEquals(FlowClass.HQ100, c.classify(150.0))
        assertEquals(listOf(FlowClass.HQ1, FlowClass.HQ10, FlowClass.HQ100), c.steps().map { it.first })
    }

    @Test
    fun explicitNullSwitchesStepOff() {
        val s = PrivateFeed.parse("""{"id":"x","level_cm":90,"thresholds":{"warn_cm":null,"alarm_cm":85}}""").single()
        assertNull(s.details?.level?.warnCm)
        assertEquals(FlowClass.HQ10, s.reading.flowClass)
    }

    @Test
    fun staleAfterThreeMissedReadings() {
        val s = PrivateFeed.parse("""{"id":"x","interval_min":20,"time":"2026-12-27T18:00:00Z"}""").single()
        val level = s.details!!.level!!
        assertEquals(Duration.ofMinutes(60), level.staleAfter)
        val t = s.reading.measuredAt
        assertFalse(level.isStale(t, Instant.parse("2026-12-27T18:59:00Z")))
        assertTrue(level.isStale(t, Instant.parse("2026-12-27T19:01:00Z")))
        assertTrue(level.isStale(null))
    }

    @Test
    fun stationWithoutIdIsSkipped() {
        assertTrue(PrivateFeed.parse("""{"stations":[{"name":"ohne id"}]}""").isEmpty())
    }

    @Test
    fun alarmByLevelStepForPrivateStation() {
        val s = PrivateFeed.parse(full).single()
        val rule = AlarmRule(AlarmRule.Scope.STATION, "privat:bach", minClass = FlowClass.HQ1)
        val (hits, _) = AlarmEvaluator.evaluate(listOf(rule), listOf(s.reading), emptyMap())
        assertEquals(1, hits.size)
        assertEquals("ab Vorwarnung", rule.describe(levelBased = true))
    }

    @Test
    fun exampleFileInDocsParses() {
        val file = listOf(File("../docs/beispiel-messstation.json"), File("docs/beispiel-messstation.json")).first { it.exists() }
        val s = PrivateFeed.parse(file.readText()).single()
        assertTrue(s.levelHistory.size > 10)
        assertEquals(FlowClass.NORMAL, s.reading.flowClass)
    }
}
