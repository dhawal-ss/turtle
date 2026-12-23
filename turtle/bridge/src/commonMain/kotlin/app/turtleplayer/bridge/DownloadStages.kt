package app.turtleplayer.bridge

import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Where a song that is not on the device yet stands in upstream's download queue. */
enum class DownloadStage { WAITING, RUNNING, PAUSED, FAILED }

/**
 * Upstream's saved download queue, read only: Android's and iOS's download managers both keep it in
 * one shared setting, song and state per entry. Neither shares its live queue with common code. Desktop
 * keeps its queue in a file of its own, so there this is always empty.
 *
 * Finished and cancelled entries are left out. Whether a song is on the device is never read from
 * here: only the stored audio says that.
 */
object DownloadStages {
    val flow: Flow<Map<String, DownloadStage>> =
        settledSnapshotFlow { Settings.shared.downloadQueueJson }.conflate().map(::parse).distinctUntilChanged().flowOn(Dispatchers.Default)

    internal fun parse(json: String): Map<String, DownloadStage> {
        if (json.isBlank()) return emptyMap()
        return try {
            (Json.parseToJsonElement(json) as? JsonArray).orEmpty().mapNotNull { entry ->
                val request = entry as? JsonObject ?: return@mapNotNull null
                val id = ((request["song"] as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                // Android leaves a field at its default out, and the default state is queued.
                val state = request["state"]
                val stage = if (state == null) DownloadStage.WAITING else stageOf((state as? JsonPrimitive)?.contentOrNull)
                stage?.let { id to it }
            }.toMap()
        } catch (e: Exception) {
            TurtleLog.error("downloads: the saved queue could not be read", e)
            emptyMap()
        }
    }

    private fun stageOf(state: String?): DownloadStage? =
        when (state) {
            "QUEUED" -> DownloadStage.WAITING
            "RUNNING" -> DownloadStage.RUNNING
            "PAUSED" -> DownloadStage.PAUSED
            "FAILED" -> DownloadStage.FAILED
            else -> null
        }
}
