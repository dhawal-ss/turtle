package app.turtleplayer.bridge

import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.LensedPlayEventStore
import app.turtleplayer.taste.ExplorationState
import app.turtleplayer.taste.TasteEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What Turtle's settings show for repairing older skips and resetting taste. */
data class TasteRepairState(
    /** Skips recorded by older builds are read as neutral. */
    val repairOlderSkips: Boolean = false,
    /** How many skips recorded by older builds the repair reads as neutral; null until counted. */
    val olderSkips: Int? = null,
    /** Taste was reset: plays stored before the reset are left out until it is undone. */
    val reset: Boolean = false,
)

/** The saved [HistoryLens] in our pref table; [LensedPlayEventStore] reads it on every history read. */
internal const val PREF_HISTORY_LENS = "history_lens"

/** Discovery's exploration state from just before the last taste reset, given back by its undo. */
internal const val PREF_EXPLORATION_BEFORE_RESET = "exploration_before_reset"

/**
 * Repairing older skips, resetting taste and "Don't learn from this": each changes only how taste
 * reads stored history ([HistoryLens]), never the history itself, so each is undone by turning it off.
 *
 * A reset leaves out every play stored so far (by row id, so imports made later still count) and
 * starts discovery's exploration fresh, saving the old state for the undo; exploration learned between
 * a reset and its undo is lost. Explicit votes (likes and saved songs, playlist adds, Not interested,
 * hidden artists and mixes) are not plays and are kept by both. The Infinity Mix's tuning and the
 * co-listening graph are not reverted by either.
 *
 * "Don't learn from this" leaves out every play of a song, or every play started from a playlist,
 * as long as it is chosen ([NotLearnedEntry]); the plays stay in history and on the listening page.
 * Likes and hides are untouched, and the choices outlive a reset and its undo.
 *
 * Callers rebuild what reads history (the profile, Home, search) when a change returns true (or a count).
 */
class TasteHistoryLens(
    private val store: SqlitePlayEventStore,
    private val taste: TasteEngine,
    private val published: MutableStateFlow<TasteRepairState> = MutableStateFlow(TasteRepairState()),
    private val notLearnedPublished: MutableStateFlow<List<NotLearnedEntry>> = MutableStateFlow(emptyList()),
) {
    private val lock = Mutex()

    /** What the settings show; current after [load] and every change. */
    val state: StateFlow<TasteRepairState> = published.asStateFlow()

    /** What Turtle isn't learning from, newest first; counted after [load] and every new choice. */
    val notLearned: StateFlow<List<NotLearnedEntry>> = notLearnedPublished.asStateFlow()

    /** The saved lens with the saved exclusions; the default (history read as stored) when none was saved. */
    suspend fun lens(): HistoryLens = readHistoryLens(store)

    /** Reads the saved options and counts the older skips the repair would read as neutral, and what each exclusion leaves out. */
    suspend fun load(): TasteRepairState =
        lock.withLock {
            val count = store.legacySkipCount()
            countNotLearned(records())
            publish(lens(), count)
        }

    /** Publishes the saved exclusions without counting their plays (cheap: for startup). */
    suspend fun loadNotLearned() =
        lock.withLock {
            val known = notLearnedPublished.value.associateBy { it.kind to it.key }
            notLearnedPublished.value = records().map { it.copy(leftOut = known[it.kind to it.key]?.leftOut) }
        }

    /**
     * Taste stops learning from [entry]'s song or playlist. Returns how many stored plays that leaves
     * out, or null when it already was left out.
     */
    suspend fun stopLearning(entry: NotLearnedEntry): Int? =
        lock.withLock {
            val records = records()
            if (records.any { it.kind == entry.kind && it.key == entry.key }) return@withLock null
            val stored = entry.copy(leftOut = null)
            store.setPref(PREF_NOT_LEARNED, NotLearnedRecords.encode(listOf(stored) + records))
            countNotLearned(listOf(stored) + records)[entry.key] ?: 0
        }

    /** Taste learns from [kind] [key] again. False when it was not left out. */
    suspend fun learnAgain(
        kind: NotLearnedKind,
        key: String,
    ): Boolean =
        lock.withLock {
            val records = records()
            val kept = records.filterNot { it.kind == kind && it.key == key }
            if (kept.size == records.size) {
                false
            } else {
                store.setPref(PREF_NOT_LEARNED, NotLearnedRecords.encode(kept))
                notLearnedPublished.value = notLearnedPublished.value.filterNot { it.kind == kind && it.key == key }
                true
            }
        }

    /** Turns the repair of older skips on or off. False when it already was. */
    suspend fun setRepairOlderSkips(on: Boolean): Boolean =
        lock.withLock {
            val before = lens()
            if (before.repairLegacySkips == on) {
                false
            } else {
                save(before.copy(repairLegacySkips = on))
                true
            }
        }

    /** Taste starts over from the next play (see the class notes). False when it already was reset. */
    suspend fun reset(): Boolean =
        lock.withLock {
            val before = lens()
            if (before.ignoreThroughId != null) {
                false
            } else {
                store.setPref(PREF_EXPLORATION_BEFORE_RESET, encodeExploration(taste.explorationState))
                taste.setExploration(ExplorationState())
                save(before.copy(ignoreThroughId = store.lastPlayId() ?: 0L))
                true
            }
        }

    /** Takes the reset back: every stored play counts again, and exploration is as it was before it. False without a reset. */
    suspend fun undoReset(): Boolean =
        lock.withLock {
            val before = lens()
            if (before.ignoreThroughId == null) {
                false
            } else {
                decodeExploration(store.pref(PREF_EXPLORATION_BEFORE_RESET))?.let { taste.setExploration(it) }
                save(before.copy(ignoreThroughId = null))
                true
            }
        }

    /**
     * Every stored play was deleted: nothing is left for a reset to leave out or its undo to bring
     * back, so the reset ends and the exploration it saved goes. The other choices stay.
     */
    suspend fun onHistoryCleared() =
        lock.withLock {
            store.setPref(PREF_EXPLORATION_BEFORE_RESET, "")
            val before = lens()
            if (before.ignoreThroughId != null) save(before.copy(ignoreThroughId = null))
        }

    private suspend fun records(): List<NotLearnedEntry> = NotLearnedRecords.decode(store.pref(PREF_NOT_LEARNED))

    /** Counts the stored plays each of [records] leaves out, publishes them with their counts and returns the counts by key. */
    private suspend fun countNotLearned(records: List<NotLearnedEntry>): Map<String, Int> {
        if (records.isEmpty()) {
            notLearnedPublished.value = emptyList()
            return emptyMap()
        }
        val lens =
            HistoryLens(
                excludedSongs = records.filter { it.kind == NotLearnedKind.SONG }.mapTo(HashSet()) { it.key },
                excludedPlaylists = records.filter { it.kind == NotLearnedKind.PLAYLIST }.mapTo(HashSet()) { it.key },
            )
        val counts = lens.excludedCounts(store.since(0L))
        notLearnedPublished.value = records.map { it.copy(leftOut = counts[it.key] ?: 0) }
        return counts
    }

    // Stores only the repair and the reset: the exclusions are saved apart (PREF_NOT_LEARNED).
    private suspend fun save(lens: HistoryLens) {
        store.setPref(PREF_HISTORY_LENS, lens.encode())
        publish(lens, published.value.olderSkips)
    }

    private fun publish(
        lens: HistoryLens,
        olderSkips: Int?,
    ): TasteRepairState {
        val state = TasteRepairState(lens.repairLegacySkips, olderSkips, lens.ignoreThroughId != null)
        published.value = state
        return state
    }

    private companion object {
        fun encodeExploration(s: ExplorationState) = "${s.alpha},${s.beta}"

        fun decodeExploration(text: String?): ExplorationState? {
            val parts = text?.split(',')?.takeIf { it.size == 2 } ?: return null
            val alpha = parts[0].toDoubleOrNull() ?: return null
            val beta = parts[1].toDoubleOrNull() ?: return null
            return ExplorationState(alpha, beta)
        }
    }
}

/** Taste repair and reset as the settings show them, published by the runtime. */
internal val tasteRepairState = MutableStateFlow(TasteRepairState())
