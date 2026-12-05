package app.turtleplayer.bridge

import app.turtleplayer.events.HistoryLens
import app.turtleplayer.events.listeningIdentity
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.flow.MutableStateFlow

/** What "Don't learn from this" was chosen on. */
enum class NotLearnedKind { PLAYLIST, SONG }

/**
 * One playlist or song Turtle's taste leaves out. [key]: a song's [listeningIdentity] ([notLearnedSongKey])
 * or a playlist's id as [notLearnedPlaylistKey] gives it. [subtitle]: a song's primary artist. [leftOut]:
 * how many stored plays it covers; null until counted.
 */
data class NotLearnedEntry(
    val kind: NotLearnedKind,
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val thumbnail: String? = null,
    val leftOut: Int? = null,
)

/** The saved exclusions with their display data, in our pref table. */
internal const val PREF_NOT_LEARNED = "not_learned"

/**
 * Exclusions saved under [PREF_NOT_LEARNED]. First line "turtle-not-learned 1", then one entry per
 * line: kind, key, title, subtitle, thumbnail, tab-separated ("" for null). Tabs and newlines inside
 * fields become spaces. Never throws: an unknown header gives empty; unknown kinds skip the line.
 */
internal object NotLearnedRecords {
    private const val HEADER = "turtle-not-learned 1"
    private const val FIELDS = 5

    fun encode(entries: List<NotLearnedEntry>): String =
        buildString {
            append(HEADER)
            for (e in entries) {
                append('\n')
                append(listOf(e.kind.name, e.key, e.title, e.subtitle.orEmpty(), e.thumbnail.orEmpty()).joinToString("\t") { clean(it) })
            }
        }

    fun decode(text: String?): List<NotLearnedEntry> {
        val lines = text?.split('\n') ?: return emptyList()
        if (lines.firstOrNull() != HEADER) return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val f = line.split('\t')
            if (f.size != FIELDS || f[1].isEmpty()) return@mapNotNull null
            val kind = NotLearnedKind.entries.firstOrNull { it.name == f[0] } ?: return@mapNotNull null
            NotLearnedEntry(kind, f[1], f[2], f[3].ifEmpty { null }, f[4].ifEmpty { null })
        }
    }

    private fun clean(field: String) = field.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}

/** A playlist's id as exclusions and play tags store it: a YouTube browse id ("VL…") and its playlist id match. */
internal fun notLearnedPlaylistKey(id: String): String = id.removePrefix("VL")

/** The key a song's exclusion is stored under: its listening identity, so other uploads and imports go with it. */
internal fun notLearnedSongKey(song: SongItem): String = listeningIdentity(song.toTrackMeta())

/** The saved [HistoryLens] with the saved exclusions in it, as taste reads history. */
internal suspend fun readHistoryLens(db: SqlitePlayEventStore): HistoryLens {
    val lens = HistoryLens.decode(db.pref(PREF_HISTORY_LENS))
    val records = NotLearnedRecords.decode(db.pref(PREF_NOT_LEARNED))
    if (records.isEmpty()) return lens
    return lens.copy(
        excludedSongs = records.filter { it.kind == NotLearnedKind.SONG }.mapTo(HashSet()) { it.key },
        excludedPlaylists = records.filter { it.kind == NotLearnedKind.PLAYLIST }.mapTo(HashSet()) { it.key },
    )
}

/** What Turtle isn't learning from, as Shell shows it; published by the runtime. */
internal val notLearnedState = MutableStateFlow<List<NotLearnedEntry>>(emptyList())
