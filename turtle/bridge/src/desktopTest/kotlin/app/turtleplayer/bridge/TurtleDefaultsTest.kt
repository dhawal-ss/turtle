package app.turtleplayer.bridge

import com.metrolist.shared.model.LyricsProvider
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class TurtleDefaultsTest {
    private val prefs = HashMap<String, String>()

    private suspend fun run(defaults: List<TurtleDefaults.Default>) =
        TurtleDefaults.applyOnce(defaults, { prefs[it] }, { k, v -> prefs[k] = v })

    @Test
    fun eachDefaultIsAppliedOnlyOnceSoTheListenersLaterChoiceStands() = runBlocking {
        var applied = 0
        val keepPlaying = TurtleDefaults.Default("d1") { applied++ }
        run(listOf(keepPlaying))
        run(listOf(keepPlaying))
        assertEquals(1, applied, "a default applied before is not applied again")
    }

    @Test
    fun aFailingDefaultIsSkippedAndRetriedNextTimeWithoutStoppingTheOthers() = runBlocking {
        var fail = true
        var later = 0
        val broken = TurtleDefaults.Default("broken") { if (fail) error("settings not ready") }
        val fine = TurtleDefaults.Default("fine") { later++ }
        run(listOf(broken, fine))
        assertEquals(1, later)
        assertEquals(null, prefs["broken"], "not remembered as applied")
        fail = false
        run(listOf(broken, fine))
        assertEquals("applied", prefs["broken"])
        assertEquals(1, later)
    }

    /** Upstream locks the queue by default and Shell has no switch for it: Clear, remove and reorder would be refused for good. */
    @Test
    fun theQueueNeverStaysLocked() {
        val settings = com.metrolist.shared.settings.Settings.shared
        val before = settings.isQueueLocked
        try {
            settings.isQueueLocked = true
            TurtleDefaults.unlockQueue()
            assertFalse(settings.isQueueLocked)
        } finally {
            settings.isQueueLocked = before
        }
    }

    private val allButPaxsenix = LyricsProvider.userConfigurable.toSet() - LyricsProvider.PAXSENIX
    private val defaultOrder = LyricsProvider.userConfigurable.joinToString(",") { it.name }

    private fun withoutPaxsenix(orderCsv: String, enabledCsv: String) =
        TurtleDefaults.enabledLyricsProvidersWithout(LyricsProvider.PAXSENIX, orderCsv, enabledCsv)

    @Test
    fun paxsenixIsOffWhenTheListenerNeverChoseSources() {
        val csv = withoutPaxsenix(defaultOrder, "")
        assertEquals(allButPaxsenix, LyricsProvider.parseEnabledFromStoredCsv(csv))
        assertFalse("PAXSENIX" in csv)
    }

    @Test
    fun aLegacyDefaultCsvAlsoLosesOnlyPaxsenix() {
        // Upstream reads this old default as all on.
        val csv = withoutPaxsenix(defaultOrder, "BETTERLYRICS,UNISON,LRCLIB,KUGOU,PAXSENIX,LYRICSPLUS,ZEMER")
        assertEquals(allButPaxsenix, LyricsProvider.parseEnabledFromStoredCsv(csv))
    }

    @Test
    fun theListenersOwnChoiceIsKeptApartFromPaxsenix() {
        assertEquals("LRCLIB", withoutPaxsenix(defaultOrder, "LRCLIB,PAXSENIX"))
        assertTrue(withoutPaxsenix("KUGOU,LRCLIB", "").startsWith("KUGOU,LRCLIB"), "the listener's order is kept")
    }

    @Test
    fun onlyPaxsenixEnabledBecomesNone() {
        val csv = withoutPaxsenix(defaultOrder, "PAXSENIX")
        assertEquals("NONE", csv)
        assertTrue(LyricsProvider.parseEnabledFromStoredCsv(csv).isEmpty(), "none on, not all on")
    }

    @Test
    fun aStoredSpotifySessionIsForgotten() {
        var saved: String? = null
        val forgot = TurtleDefaults.forgetSpotifySession({ "{\"cookies\":{\"sp_dc\":\"x\"}}" }, { saved = it })
        assertTrue(forgot)
        assertEquals("", saved)
    }

    @Test
    fun noSpotifySessionMeansNoWrite() {
        assertFalse(TurtleDefaults.forgetSpotifySession({ "" }, { fail("wrote $it") }))
    }
}
