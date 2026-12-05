package app.turtleplayer.ui

import app.turtleplayer.bridge.MonthTotal
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalDay
import app.turtleplayer.ui.screens.ListeningPeriodKey
import app.turtleplayer.ui.screens.calendarChips
import kotlin.test.Test
import kotlin.test.assertEquals

/** The listening page's saved period and its calendar chips, without drawing anything. */
class ShellListeningPeriodsTest {
    @Test
    fun everyKindOfPeriodSurvivesBeingSavedAsText() {
        val periods =
            ListeningWindow.entries.map { ListeningPeriod.Rolling(it) } +
                listOf(
                    ListeningPeriod.Month(2026, 10),
                    ListeningPeriod.Month(2009, 1),
                    ListeningPeriod.Year(2025),
                    ListeningPeriod.Day(LocalDay(2024, 2, 29)),
                )
        for (period in periods) assertEquals(period, ListeningPeriodKey.decode(ListeningPeriodKey.encode(period)))
        assertEquals("m:2026-10", ListeningPeriodKey.encode(ListeningPeriod.Month(2026, 10)))
        assertEquals("y:2025", ListeningPeriodKey.encode(ListeningPeriod.Year(2025)))
        assertEquals("r:FOUR_WEEKS", ListeningPeriodKey.encode(ListeningPeriod.Rolling(ListeningWindow.FOUR_WEEKS)))
    }

    @Test
    fun anythingUnreadableOpensOnTheLastFourWeeks() {
        val fallback = ListeningPeriod.Rolling(ListeningWindow.FOUR_WEEKS)
        for (key in listOf(null, "", "garbage", "r:FORTNIGHT", "m:2026-13", "m:2026", "m:x-1", "y:", "y:abc", "d:2026-02-40", "q:1")) {
            assertEquals(fallback, ListeningPeriodKey.decode(key), "for $key")
        }
    }

    @Test
    fun theChipsOfferPastYearsWithListensAndLastMonthOnlyWhenItHasAny() {
        val today = LocalDay(2026, 12, 1)
        val months =
            listOf(
                MonthTotal(2026, 11, 40, 1_000),
                MonthTotal(2026, 3, 5, 1_000),
                MonthTotal(2024, 7, 2, 1_000),
                MonthTotal(2024, 1, 9, 1_000),
                MonthTotal(2021, 5, 1, 1_000),
            )
        assertEquals(
            listOf(
                ListeningPeriod.Month(2026, 12),
                ListeningPeriod.Month(2026, 11),
                ListeningPeriod.Year(2026),
                ListeningPeriod.Year(2024),
                ListeningPeriod.Year(2021),
            ),
            calendarChips(today, months),
        )

        // No listens last month: no chip for it. In January, last month is last December.
        assertEquals(
            listOf(ListeningPeriod.Month(2026, 12), ListeningPeriod.Year(2026), ListeningPeriod.Year(2024)),
            calendarChips(today, months.drop(1).take(2)),
        )
        assertEquals(
            listOf(ListeningPeriod.Month(2027, 1), ListeningPeriod.Month(2026, 12), ListeningPeriod.Year(2027), ListeningPeriod.Year(2026)),
            calendarChips(LocalDay(2027, 1, 15), listOf(MonthTotal(2026, 12, 3, 1_000))),
        )
    }
}
