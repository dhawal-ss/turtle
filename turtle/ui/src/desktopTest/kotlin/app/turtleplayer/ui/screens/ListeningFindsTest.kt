package app.turtleplayer.ui.screens

import app.turtleplayer.bridge.FindSong
import app.turtleplayer.bridge.ListeningFinds
import app.turtleplayer.core.TrackKey
import app.turtleplayer.core.TrackMeta
import app.turtleplayer.taste.Find
import app.turtleplayer.taste.FindSource
import app.turtleplayer.taste.FindTally
import app.turtleplayer.taste.FindsReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListeningFindsTest {
    private fun find(
        id: String,
        source: FindSource,
    ) = Find(
        identity = TrackKey.fromMeta("Artist", id),
        track = TrackMeta(TrackKey.youtube(id), id, listOf("Artist"), youtubeId = id),
        source = source,
        firstHeardAtMs = 0L,
        saved = true,
        replayed = false,
        heardPlays = 1,
    )

    private fun finds(vararg kept: Find): ListeningFinds {
        val bySource = kept.groupBy { it.source }.mapValues { (_, f) -> FindTally(tried = f.size + 1, kept = f.size) }
        // A source Turtle tried that gave nothing kept.
        val withEmpty = bySource + (FindSource.RADIO to FindTally(tried = 2, kept = 0))
        val report = FindsReport(0L, kept.toList(), tried = withEmpty.values.sumOf { it.tried }, bySource = withEmpty)
        return ListeningFinds(report, kept.map { FindSong(it, null) })
    }

    @Test
    fun theSectionNeedsThreeKeptSongs() {
        assertFalse(findsVisible(null))
        assertFalse(findsVisible(finds(find("a", FindSource.INFINITY), find("b", FindSource.INFINITY))))
        assertTrue(findsVisible(finds(find("a", FindSource.INFINITY), find("b", FindSource.INFINITY), find("c", FindSource.DAILY_MIX))))
    }

    @Test
    fun sourcesListOnlyThoseWithKeptSongsMostFirst() {
        val f =
            finds(
                find("w", FindSource.WEEKLY_DISCOVERY),
                find("a", FindSource.INFINITY),
                find("b", FindSource.INFINITY),
                find("u", FindSource.UP_NEXT),
            )
        // Ties keep Turtle's own order: Up next before Weekly discovery.
        assertEquals(
            listOf(FindSource.INFINITY to 2, FindSource.UP_NEXT to 1, FindSource.WEEKLY_DISCOVERY to 1),
            findSources(f),
        )
    }

    @Test
    fun aFilterShowsOnlyThatSourcesFinds() {
        val f = finds(find("a", FindSource.INFINITY), find("w", FindSource.WEEKLY_DISCOVERY), find("b", FindSource.INFINITY))
        assertEquals(listOf("a", "b"), findsShown(f, FindSource.INFINITY).map { it.find.track.title })
        assertEquals(listOf("a", "w", "b"), findsShown(f, null).map { it.find.track.title })
        assertTrue(findsShown(f, FindSource.RADIO).isEmpty())
    }
}
