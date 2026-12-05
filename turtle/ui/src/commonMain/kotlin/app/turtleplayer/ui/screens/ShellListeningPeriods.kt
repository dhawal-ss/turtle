package app.turtleplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.turtleplayer.bridge.ListeningCalendarState
import app.turtleplayer.bridge.ListeningSong
import app.turtleplayer.bridge.MonthTotal
import app.turtleplayer.bridge.OnThisDayYear
import app.turtleplayer.events.ListeningPeriod
import app.turtleplayer.events.ListeningWindow
import app.turtleplayer.events.LocalDay
import app.turtleplayer.ui.components.Glyph
import app.turtleplayer.ui.components.Glyphs
import app.turtleplayer.ui.components.ShellArt
import app.turtleplayer.ui.components.ShellChip
import app.turtleplayer.ui.components.shellPressable
import app.turtleplayer.ui.theme.Shell
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.turtle.DialogSlot
import com.metrolist.shared.ui.playback.LocalPlaybackController

/**
 * The listening page's period as saved text, so a calendar month survives rotation and process death
 * like a rolling window: `r:FOUR_WEEKS`, `m:2026-10`, `y:2025`, `d:2026-12-01`. Anything unreadable
 * is the default period.
 */
internal object ListeningPeriodKey {
    val DEFAULT: ListeningPeriod = ListeningPeriod.Rolling(ListeningWindow.FOUR_WEEKS)

    fun encode(period: ListeningPeriod): String =
        when (period) {
            is ListeningPeriod.Rolling -> "r:${period.window.name}"
            is ListeningPeriod.Month -> "m:${period.year}-${two(period.month)}"
            is ListeningPeriod.Year -> "y:${period.year}"
            is ListeningPeriod.Day -> "d:${period.date.year}-${two(period.date.month)}-${two(period.date.day)}"
        }

    fun decode(key: String?): ListeningPeriod = key?.let { read(it) } ?: DEFAULT

    private fun read(key: String): ListeningPeriod? {
        val body = key.substringAfter(':', "")
        val parts = body.split('-')
        return when (key.substringBefore(':')) {
            "r" -> ListeningWindow.entries.firstOrNull { it.name == body }?.let { ListeningPeriod.Rolling(it) }
            "m" -> {
                val year = parts.getOrNull(0)?.toIntOrNull()
                val month = parts.getOrNull(1)?.toIntOrNull()
                if (parts.size == 2 && year != null && month != null && month in 1..12) ListeningPeriod.Month(year, month) else null
            }
            "y" -> body.toIntOrNull()?.let { ListeningPeriod.Year(it) }
            "d" -> {
                val year = parts.getOrNull(0)?.toIntOrNull()
                val month = parts.getOrNull(1)?.toIntOrNull()
                val day = parts.getOrNull(2)?.toIntOrNull()
                if (parts.size == 3 && year != null && month != null && day != null && month in 1..12 && day in 1..31) {
                    ListeningPeriod.Day(LocalDay(year, month, day))
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun two(n: Int): String = n.toString().padStart(2, '0')
}

/**
 * The calendar periods offered beside the rolling windows: this month, last month when it has
 * listens, this year, then each earlier year with listens, newest first.
 */
internal fun calendarChips(
    today: LocalDay,
    months: List<MonthTotal>,
): List<ListeningPeriod> {
    val thisMonth = ListeningPeriod.Month.of(today)
    val lastMonth = thisMonth.previous()
    return buildList {
        add(thisMonth)
        if (months.any { it.year == lastMonth.year && it.month == lastMonth.month }) add(lastMonth)
        add(ListeningPeriod.Year(today.year))
        months
            .map { it.year }
            .filter { it < today.year }
            .distinct()
            .sortedDescending()
            .forEach { add(ListeningPeriod.Year(it)) }
    }
}

/** Below this many months with listens, the chips already offer every one and "Pick a month" adds nothing. */
private const val PICKER_MIN_MONTHS = 3

/**
 * The second chip row: calendar months and years. Shown once the calendar has been read; "Pick a
 * month" takes the month chosen in its dialog as its label while that month is shown.
 */
@Composable
internal fun CalendarChips(
    labels: ListenLabels,
    calendar: ListeningCalendarState,
    selected: ListeningPeriod,
    onSelect: (ListeningPeriod) -> Unit,
    onPickMonth: () -> Unit,
) {
    val today = calendar.today ?: return
    val thisMonth = ListeningPeriod.Month.of(today)
    val lastMonth = thisMonth.previous()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (period in calendarChips(today, calendar.months)) {
            val label =
                when {
                    period == thisMonth -> labels.thisMonth
                    period == lastMonth -> labels.lastMonth
                    period is ListeningPeriod.Year && period.year == today.year -> labels.thisYear
                    period is ListeningPeriod.Year -> period.year.toString()
                    period is ListeningPeriod.Month -> labels.monthLabel(period.year, period.month)
                    else -> ""
                }
            ShellChip(label, period == selected, { onSelect(period) })
        }
        if (calendar.months.size >= PICKER_MIN_MONTHS) {
            val picked = (selected as? ListeningPeriod.Month)?.takeIf { it != thisMonth && it != lastMonth }
            ShellChip(picked?.let { labels.monthLabel(it.year, it.month) } ?: labels.pickMonth, picked != null, onPickMonth)
        }
    }
}

/** Every month with listens, grouped by year and newest first, with the time played in each. */
@Composable
internal fun MonthPickerDialog(
    labels: ListenLabels,
    months: List<MonthTotal>,
    selected: ListeningPeriod,
    onPick: (ListeningPeriod.Month) -> Unit,
    onDismiss: () -> Unit,
) {
    ShellDialog(
        DialogSlot(
            onDismissRequest = onDismiss,
            confirmButton = { ShellDialogButton(labels.cancel) { onDismiss() } },
            dismissButton = null,
            icon = null,
            title = { Text(labels.pickMonthTitle) },
            text = {
                val c = Shell.colors
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    months.groupBy { it.year }.forEach { (year, inYear) ->
                        Text(
                            year.toString(),
                            style = Shell.type.sectionTitle,
                            color = c.ink,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                        )
                        inYear.forEach { total ->
                            val month = ListeningPeriod.Month(total.year, total.month)
                            val chosen = month == selected
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .shellPressable({ onPick(month) }, label = labels.monthLabel(total.year, total.month), selected = chosen),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    labels.monthName(total.month),
                                    style = if (chosen) Shell.type.body.copy(fontWeight = FontWeight.Bold) else Shell.type.body,
                                    color = if (chosen) c.accent else c.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(labels.duration(total.msPlayed), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
                            }
                        }
                    }
                }
            },
            properties = DialogProperties(),
        ),
    )
}

/** "October 2026" or "Your 2025" over a calendar period's figures; a rolling window has its chip alone. */
@Composable
internal fun PeriodHeading(
    period: ListeningPeriod,
    labels: ListenLabels,
) {
    val text =
        when (period) {
            is ListeningPeriod.Month -> labels.monthLabel(period.year, period.month)
            is ListeningPeriod.Year -> labels.yourYear(period.year)
            else -> null
        } ?: return
    Text(text, style = Shell.type.headline, color = Shell.colors.ink, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
}

/**
 * What was heard on today's date in earlier years, imported history included. A song something on
 * the device can play starts that day's songs from it; one only imported history knows is listed
 * without a play action, as in Top songs.
 */
@Composable
internal fun OnThisDayCard(
    years: List<OnThisDayYear>,
    labels: ListenLabels,
    modifier: Modifier,
) {
    val c = Shell.colors
    Column(
        modifier
            .padding(top = 24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface2)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(labels.onThisDay, style = Shell.type.sectionTitle, color = c.ink, modifier = Modifier.semantics { heading() })
        years.forEach { year ->
            Text(
                labels.onThisDayYear(year.date.year, year.yearsAgo),
                style = Shell.type.bodySmall,
                color = c.ink2,
                modifier = Modifier.padding(top = 8.dp),
            )
            val playable = year.songs.mapNotNull { it.song }
            year.songs.forEach { song -> OnThisDayRow(song, playable, labels) }
        }
    }
}

@Composable
private fun OnThisDayRow(
    song: ListeningSong,
    playable: List<SongItem>,
    labels: ListenLabels,
) {
    val c = Shell.colors
    val controller = LocalPlaybackController.current
    val item = song.song
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (item != null) {
                    Modifier.shellPressable(
                        {
                            ShellQueue.play(
                                controller,
                                playable,
                                labels.onThisDay,
                                startIndex = playable.indexOfFirst { it.id == item.id }.coerceAtLeast(0),
                            )
                        },
                        label = song.entry.track.title,
                    )
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item?.thumbnail != null) {
            ShellArt(item.thumbnail, Modifier.size(44.dp), sizePx = 128)
        } else {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)).background(c.surface3), contentAlignment = Alignment.Center) {
                Glyph(Glyphs.Album, c.ink2, 18.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                song.entry.track.title,
                style = Shell.type.body.copy(fontWeight = FontWeight.Bold),
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.entry.track.artists.joinToString(", "),
                style = Shell.type.bodySmall,
                color = c.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(labels.playCount(song.entry.listens), style = Shell.type.bodySmall, color = c.ink2, maxLines = 1)
    }
}
