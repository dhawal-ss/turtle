package app.turtleplayer.events

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DAY = ListeningWindow.DAY_MS
private const val HOUR = 3_600_000L

class ListeningPeriodTest {
    private val utc = ListeningCalendar.fixedOffset()

    @Test
    fun theCalendarKnowsTheEpochAndRoundTripsLeapDaysAndYearEnds() {
        assertEquals(LocalDay(1970, 1, 1), utc.dateOf(0))
        assertEquals(0L, utc.startOf(LocalDay(1970, 1, 1)))
        // 2024-02-29T00:00Z, a leap day.
        val leap = 1_709_164_800_000L
        assertEquals(LocalDay(2024, 2, 29), utc.dateOf(leap))
        assertEquals(leap, utc.startOf(LocalDay(2024, 2, 29)))
        assertEquals(LocalDay(2024, 3, 1), utc.dateOf(leap + DAY))
        // The last millisecond of a year, and the first of the next.
        val newYear = utc.startOf(LocalDay(2027, 1, 1))
        assertEquals(LocalDay(2026, 12, 31), utc.dateOf(newYear - 1))
        assertEquals(LocalDay(2027, 1, 1), utc.dateOf(newYear))
        // Before 1970 too.
        assertEquals(LocalDay(1969, 12, 31), utc.dateOf(-1))
        // Every day across a few years round-trips.
        var day = LocalDay(2023, 12, 25)
        repeat(3 * 366) {
            assertEquals(day, utc.dateOf(utc.startOf(day)))
            assertEquals(day, utc.dateOf(utc.startOf(day) + DAY - 1))
            day = day.plusDays(1)
        }
    }

    @Test
    fun aNegativeOffsetMovesLocalMidnightLater() {
        // Five hours behind UTC: local midnight is 05:00 UTC.
        val behind = ListeningCalendar.fixedOffset(-5 * HOUR)
        val start = behind.startOf(LocalDay(2026, 1, 1))
        assertEquals(utc.startOf(LocalDay(2026, 1, 1)) + 5 * HOUR, start)
        assertEquals(LocalDay(2025, 12, 31), behind.dateOf(start - 1))
        assertEquals(LocalDay(2026, 1, 1), behind.dateOf(start))
    }

    @Test
    fun decemberEndsAtTheFirstOfJanuaryAndAYearSpansJanuaryToJanuary() {
        val december = ListeningPeriod.Month(2026, 12).range(utc, 0)
        assertEquals(utc.startOf(LocalDay(2026, 12, 1)), december.fromMs)
        assertEquals(utc.startOf(LocalDay(2027, 1, 1)), december.untilMs)

        val year = ListeningPeriod.Year(2025).range(utc, 0)
        assertEquals(utc.startOf(LocalDay(2025, 1, 1)), year.fromMs)
        assertEquals(utc.startOf(LocalDay(2026, 1, 1)), year.untilMs)
        assertEquals(365 * DAY, year.untilMs - year.fromMs)

        val day = ListeningPeriod.Day(LocalDay(2024, 2, 29)).range(utc, 0)
        assertEquals(DAY, day.untilMs - day.fromMs)
        assertTrue(day.fromMs in day)
        assertTrue(day.untilMs !in day)
    }

    @Test
    fun aRollingWindowRunsFromItsStartWithNoEnd() {
        val now = 1_700_000_000_000L
        val range = ListeningPeriod.Rolling(ListeningWindow.WEEK).range(utc, now)
        assertEquals(now - 7 * DAY, range.fromMs)
        assertEquals(Long.MAX_VALUE, range.untilMs)
    }

    @Test
    fun theMonthBeforeJanuaryIsLastDecember() {
        assertEquals(ListeningPeriod.Month(2025, 12), ListeningPeriod.Month(2026, 1).previous())
        assertEquals(ListeningPeriod.Month(2026, 9), ListeningPeriod.Month(2026, 10).previous())
        assertEquals(29, daysInMonth(2024, 2))
        assertEquals(28, daysInMonth(2100, 2))
        assertEquals(29, daysInMonth(2000, 2))
        assertEquals(30, daysInMonth(2026, 11))
    }

    @Test
    fun onThisDayListsEarlierYearsNewestFirstAndMovesTheLeapDay() {
        val dates = onThisDayDates(LocalDay(2028, 2, 29), firstYear = 2023)
        assertEquals(
            listOf(LocalDay(2027, 2, 28), LocalDay(2026, 2, 28), LocalDay(2025, 2, 28), LocalDay(2024, 2, 29), LocalDay(2023, 2, 28)),
            dates,
        )
        // Never this year, never before the first year with plays.
        assertTrue(onThisDayDates(LocalDay(2026, 12, 1), firstYear = 2026).isEmpty())
        // Twice as many candidates as years shown, so years without plays can be skipped.
        assertEquals(10, onThisDayDates(LocalDay(2026, 12, 1), firstYear = 2000, maxYears = 5).size)
        assertEquals(LocalDay(2025, 12, 1), onThisDayDates(LocalDay(2026, 12, 1), firstYear = 2000).first())
    }
}
