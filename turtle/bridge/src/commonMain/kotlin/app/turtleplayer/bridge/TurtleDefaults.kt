package app.turtleplayer.bridge

import androidx.compose.runtime.snapshots.Snapshot
import com.metrolist.shared.model.LyricsProvider
import com.metrolist.shared.settings.Settings

/**
 * Turtle's own defaults for upstream settings. Each is applied once (remembered in our database),
 * so a listener who later changes the setting back keeps their choice. No upstream file changes.
 * [applyEveryStart] is the exception: what Turtle never keeps is reset at every start.
 */
internal object TurtleDefaults {
    /** One default: a key remembering it was applied, and how to apply it. */
    class Default(val key: String, val apply: () -> Unit)

    /**
     * Swiping the app away from recents keeps the music playing, as in Spotify. Upstream stops it,
     * which in the car looked like music stopping at random when the app was cleared.
     */
    private val keepPlayingOnTaskClear = Default("default_keep_playing_on_task_clear_v1") {
        Settings.shared.stopMusicOnTaskClear = false
    }

    /**
     * A song that won't play is skipped instead of pausing everything, as in Spotify. Upstream pauses,
     * which on a TV left playing in the background looked like the music just stopped. Upstream still
     * stops after three failures in a row and never skips over a lost connection.
     */
    private val skipSongsThatFail = Default("default_skip_failed_songs_v1") {
        Settings.shared.autoSkipNextOnError = true
    }

    // Upstream's dark theme is not a once-only default: Shell has no theme control, so TurtleUi.install
    // re-applies it at every start (shellThemeMode).

    /**
     * Upstream's last-resort Paxsenix provider scrapes Apple Music's private web-player token and
     * calls its private amp-api, and anything sent off-device must be opt-in (turtle/AGENTS.md).
     * Applied once, so a listener who turns it back on in Lyrics sources keeps it. Only the enabled
     * list can switch it off: upstream re-appends any provider missing from lyricsProviderOrder.
     */
    private val paxsenixLyricsOff = Default("default_lyrics_paxsenix_off_v1") {
        val s = Settings.shared
        s.lyricsEnabledProviders =
            enabledLyricsProvidersWithout(LyricsProvider.PAXSENIX, s.lyricsProviderOrder, s.lyricsEnabledProviders)
    }

    private val all = listOf(keepPlayingOnTaskClear, skipSongsThatFail, paxsenixLyricsOff)

    suspend fun applyOnce(store: SqlitePlayEventStore) = applyOnce(all, store::pref, store::setPref)

    /** Applies each default not yet applied, then remembers it. A failing default is logged and skipped. */
    internal suspend fun applyOnce(
        defaults: List<Default>,
        pref: suspend (String) -> String?,
        setPref: suspend (String, String) -> Unit,
    ) {
        for (default in defaults) {
            try {
                if (pref(default.key) != null) continue
                default.apply()
                // Upstream settings are snapshot state: publish the change to observers outside the UI too.
                Snapshot.sendApplyNotifications()
                setPref(default.key, "applied")
                TurtleLog.info("applied Turtle default ${default.key}")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                TurtleLog.error("Turtle default ${default.key} failed", e)
            }
        }
    }

    /**
     * The enabled-providers CSV with [provider] switched off, in the listener's order and the format
     * upstream's own switch writes. "NONE" when nothing is left, because upstream reads "" as all on.
     */
    internal fun enabledLyricsProvidersWithout(
        provider: LyricsProvider,
        orderCsv: String,
        enabledCsv: String,
    ): String {
        val enabled = LyricsProvider.parseEnabledFromStoredCsv(enabledCsv) - provider
        if (enabled.isEmpty()) return "NONE"
        return LyricsProvider.parseUserOrderFromStoredCsv(orderCsv).filter { it in enabled }.joinToString(",") { it.name }
    }

    /** Resets what Turtle never keeps between runs. A failure is logged and never blocks the start. */
    fun applyEveryStart() {
        unlockQueue()
        try {
            if (forgetSpotifySession({ Settings.shared.spotifySession }, { Settings.shared.spotifySession = it })) {
                Snapshot.sendApplyNotifications()
                TurtleLog.info("forgot a stored Spotify session")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            TurtleLog.error("Turtle start reset failed", e)
        }
    }

    /**
     * Upstream's queue lock is on by default and its only switch is on upstream's own queue screen,
     * which Shell replaces. Left on, the player refuses to clear, remove or reorder on desktop with no
     * way to turn it off, so Turtle never keeps it.
     */
    internal fun unlockQueue(settings: Settings = Settings.shared) {
        try {
            if (!settings.isQueueLocked) return
            settings.isQueueLocked = false
            Snapshot.sendApplyNotifications()
        } catch (e: Exception) {
            TurtleLog.error("could not unlock the queue", e)
        }
    }

    /**
     * Turtle never keeps a Spotify account session (turtle/AGENTS.md). Upstream's importer stores the
     * sp_dc session and has no disconnect, so it is forgotten at every start: a connection lasts one
     * run at most. A restart revokes it on Android and Windows; on macOS and Linux the sp_dc cookie stays
     * in upstream's Spotify WebView profile (a known gap, see the status doc). True when a session was stored.
     */
    internal fun forgetSpotifySession(load: () -> String, save: (String) -> Unit): Boolean {
        if (load().isBlank()) return false
        save("")
        return true
    }
}
