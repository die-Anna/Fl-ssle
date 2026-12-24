package at.hochwasser.core

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DataAgeTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z") // 13:00 in Wien

    @Test
    fun staleAfterTwoHours() {
        assertFalse(DataAge.isStale(now.minus(Duration.ofMinutes(20)), now))
        assertFalse(DataAge.isStale(now.minus(Duration.ofHours(2)), now))
        assertTrue(DataAge.isStale(now.minus(Duration.ofMinutes(121)), now))
        assertFalse(DataAge.isStale(null, now))
    }

    @Test
    fun dateOnlyWhenNotToday() {
        assertEquals("12:45 Uhr", DataAge.timeLabel(Instant.parse("2026-12-24T11:45:00Z"), now))
        // 23:30 UTC am 23.12. ist in Wien schon der 24.12.
        assertEquals("00:30 Uhr", DataAge.timeLabel(Instant.parse("2026-12-23T23:30:00Z"), now))
        assertEquals("23.12. 22:30 Uhr", DataAge.timeLabel(Instant.parse("2026-12-23T21:30:00Z"), now))
    }
}
