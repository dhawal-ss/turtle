package app.turtleplayer.bridge

import app.turtleplayer.core.HOUR_MS
import app.turtleplayer.core.MINUTE_MS
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.ExperimentalTime

/** Home refreshes just after each day part starts, so Right now changes on time. */
@OptIn(ExperimentalTime::class)
class DayPartTimingTest {
    private fun at(zone: TimeZone, hour: Int, minute: Int = 0, second: Int = 0) =
        LocalDateTime(2026, 12, 1, hour, minute, second).toInstant(zone).toEpochMilliseconds()

    @Test
    fun countsToTheNextQuarterOfTheDay() {
        val utc = TimeZone.UTC
        assertEquals(30_000L, msUntilNextDayPart(at(utc, 5, 59, 30), utc))
        // Exactly at a boundary the next one is a whole day part away.
        assertEquals(6 * HOUR_MS, msUntilNextDayPart(at(utc, 6), utc))
        assertEquals(4 * HOUR_MS, msUntilNextDayPart(at(utc, 14), utc))
    }

    @Test
    fun theLastDayPartRollsToMidnight() {
        val utc = TimeZone.UTC
        assertEquals(HOUR_MS, msUntilNextDayPart(at(utc, 23), utc))
        assertEquals(6 * HOUR_MS, msUntilNextDayPart(at(utc, 18), utc))
    }

    @Test
    fun followsTheLocalClockNotUtc() {
        val kolkata = TimeZone.of("Asia/Kolkata")
        assertEquals(30 * MINUTE_MS, msUntilNextDayPart(at(kolkata, 17, 30), kolkata))
        assertEquals(30 * MINUTE_MS, msUntilNextDayPart(at(kolkata, 23, 30), kolkata))
    }
}
