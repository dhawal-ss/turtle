package app.turtleplayer.events

/** A date on the listener's calendar; [month] is 1..12. */
data class LocalDay(val year: Int, val month: Int, val day: Int) : Comparable<LocalDay> {
    /** Days since 1970-01-01. */
    fun epochDay(): Long = daysFromCivil(year, month, day)

    fun plusDays(n: Int): LocalDay = ofEpochDay(epochDay() + n)

    override fun compareTo(other: LocalDay): Int = compareValuesBy(this, other, { it.year }, { it.month }, { it.day })

    companion object {
        fun ofEpochDay(epochDay: Long): LocalDay = civilFromDays(epochDay)
    }
}

/**
 * The listener's calendar: which local date a play started on, and when a local date begins. The
 * bridge supplies the device time zone; [fixedOffset] is for tests and imports.
 */
interface ListeningCalendar {
    fun dateOf(epochMs: Long): LocalDay

    /** Local midnight at the start of [date], as epoch milliseconds. */
    fun startOf(date: LocalDay): Long

    companion object {
        /** UTC with a fixed offset, like [LocalTimeResolver.fixedOffset]. */
        fun fixedOffset(offsetMs: Long = 0): ListeningCalendar =
            object : ListeningCalendar {
                override fun dateOf(epochMs: Long): LocalDay = LocalDay.ofEpochDay((epochMs + offsetMs).floorDiv(ListeningWindow.DAY_MS))

                override fun startOf(date: LocalDay): Long = date.epochDay() * ListeningWindow.DAY_MS - offsetMs
            }
    }
}

/** What a listening summary covers: a rolling window ending now, or a calendar month, year or day. */
sealed interface ListeningPeriod {
    data class Rolling(val window: ListeningWindow) : ListeningPeriod

    data class Month(val year: Int, val month: Int) : ListeningPeriod {
        fun previous(): Month = if (month == 1) Month(year - 1, 12) else Month(year, month - 1)

        fun next(): Month = if (month == 12) Month(year + 1, 1) else Month(year, month + 1)

        companion object {
            fun of(date: LocalDay): Month = Month(date.year, date.month)
        }
    }

    data class Year(val year: Int) : ListeningPeriod

    data class Day(val date: LocalDay) : ListeningPeriod
}

/** Play starts from [fromMs] (inclusive) to [untilMs] (exclusive). */
data class ListeningRange(val fromMs: Long, val untilMs: Long) {
    operator fun contains(epochMs: Long): Boolean = epochMs >= fromMs && epochMs < untilMs
}

/** The plays this period covers, in the listener's [calendar]. A rolling window runs to the end of time. */
fun ListeningPeriod.range(
    calendar: ListeningCalendar,
    nowMs: Long,
): ListeningRange =
    when (this) {
        is ListeningPeriod.Rolling -> ListeningRange(window.startMs(nowMs), Long.MAX_VALUE)
        is ListeningPeriod.Month -> {
            val next = next()
            ListeningRange(calendar.startOf(LocalDay(year, month, 1)), calendar.startOf(LocalDay(next.year, next.month, 1)))
        }
        is ListeningPeriod.Year -> ListeningRange(calendar.startOf(LocalDay(year, 1, 1)), calendar.startOf(LocalDay(year + 1, 1, 1)))
        is ListeningPeriod.Day -> ListeningRange(calendar.startOf(date), calendar.startOf(date.plusDays(1)))
    }

fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

fun daysInMonth(
    year: Int,
    month: Int,
): Int =
    when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

/**
 * Today's month and day in earlier years, newest first, from last year down to [firstYear]: the
 * candidates for "On this day". 29 February becomes the 28th in a year without one. At most
 * [maxYears] * 2 dates, so the caller can keep the first [maxYears] that have plays.
 */
fun onThisDayDates(
    today: LocalDay,
    firstYear: Int,
    maxYears: Int = 5,
): List<LocalDay> {
    val out = ArrayList<LocalDay>()
    var year = today.year - 1
    while (year >= firstYear && out.size < maxYears * 2) {
        out += LocalDay(year, today.month, minOf(today.day, daysInMonth(year, today.month)))
        year--
    }
    return out
}

// Howard Hinnant's days-from-civil and civil-from-days, on the proleptic Gregorian calendar.
private fun daysFromCivil(
    year: Int,
    month: Int,
    day: Int,
): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = (month + 9) % 12
    val doy = (153 * mp + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

private fun civilFromDays(epochDay: Long): LocalDay {
    val z = epochDay + 719_468
    val era = (if (z >= 0) z else z - 146_096) / 146_097
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = (doy - (153 * mp + 2) / 5 + 1).toInt()
    val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
    val year = (yoe + era * 400 + if (month <= 2) 1 else 0).toInt()
    return LocalDay(year, month, day)
}
