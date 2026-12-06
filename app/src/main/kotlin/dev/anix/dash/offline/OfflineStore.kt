package dev.anix.dash.offline

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import dev.anix.dash.protocol.BBox
import dev.anix.dash.protocol.IndexedPlace
import dev.anix.dash.protocol.LatLon
import dev.anix.dash.protocol.PlaceExtractor
import dev.anix.dash.protocol.Segments
import dev.anix.dash.protocol.Tiles
import dev.anix.dash.state.DashRepository
import dev.anix.dash.state.OfflineArea
import dev.anix.dash.state.OfflinePhase
import dev.anix.dash.state.OfflineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.storage.FileSource
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Downloads one offline area: the map (MapLibre offline region, zoom 0–14), BRouter's road
 * files, and a search index built from the map tiles. Everything stays in the app's
 * private storage; [delete] removes it.
 */
class OfflineStore(private val context: Context, private val segmentDir: File, private val index: PlaceIndex) {
    private val prefs = context.getSharedPreferences("offline", Context.MODE_PRIVATE)

    fun load() {
        val area = prefs.getString(KEY_AREA, null)?.let { parse(it) }
        DashRepository.update { it.copy(offline = OfflineState(area = area)) }
    }

    /** Runs all three steps. Cancel the calling coroutine to stop. */
    suspend fun download(center: LatLon, radiusKm: Int) {
        val box = BBox.around(center, radiusKm.toDouble())
        try {
            phase(OfflinePhase.MAP, 0f, "Downloading the map…")
            val mapBytes = downloadMap(box)

            val names = Segments.namesFor(box)
            phase(OfflinePhase.ROUTING, 0f, "Downloading road data for routing…")
            var segBytes = 0L
            names.forEachIndexed { i, name ->
                val f = File(segmentDir, name)
                if (!f.isFile) withContext(Dispatchers.IO) {
                    Http.download(MapConfig.SEGMENTS_URL + name, f) { done, total ->
                        val part = if (total > 0) done.toFloat() / total else 0f
                        progress((i + part) / names.size, "Road data ${i + 1} of ${names.size}: ${done / 1_000_000} MB")
                    }
                }
                segBytes += f.length()
            }

            phase(OfflinePhase.SEARCH, 0f, "Building the search index…")
            val count = withContext(Dispatchers.IO) { buildIndex(box) }

            val area = OfflineArea(center, radiusKm, System.currentTimeMillis(), mapBytes + segBytes + indexBytes(), count, names)
            prefs.edit().putString(KEY_AREA, json(area)).apply()
            DashRepository.update { it.copy(offline = OfflineState(area, OfflinePhase.DONE, 1f, "Offline maps are ready")) }
            DashRepository.log("Offline area: $radiusKm km, $count places, ${area.bytes / 1_000_000} MB")
        } catch (e: kotlinx.coroutines.CancellationException) {
            DashRepository.update { it.copy(offline = it.offline.copy(phase = OfflinePhase.IDLE, message = "Download stopped")) }
            throw e
        } catch (e: Exception) {
            DashRepository.log("Offline download failed: $e")
            DashRepository.update {
                it.copy(offline = it.offline.copy(phase = OfflinePhase.FAILED, message = "Download failed: ${e.message ?: e.javaClass.simpleName}. Check the connection and try again."))
            }
        }
    }

    suspend fun delete() {
        withContext(Dispatchers.Main) { deleteRegions() }
        withContext(Dispatchers.IO) {
            segmentDir.listFiles()?.forEach { it.delete() }
            index.delete()
        }
        prefs.edit().remove(KEY_AREA).apply()
        DashRepository.update { it.copy(offline = OfflineState(message = "Offline maps deleted")) }
    }

    // --- map -------------------------------------------------------------------

    /** Dark style first (all the tiles), then the light one, which shares the tiles and adds only its style. */
    private suspend fun downloadMap(box: BBox): Long {
        withContext(Dispatchers.Main) {
            OfflineManager.getInstance(context).setOfflineMapboxTileCountLimit(500_000)
            deleteRegions()
        }
        val dark = downloadRegion(box, MapConfig.STYLE_URL, "Map")
        val light = downloadRegion(box, MapConfig.STYLE_LIGHT_URL, "Light map")
        return maxOf(dark, light)
    }

    private suspend fun downloadRegion(box: BBox, styleUrl: String, label: String): Long = withContext(Dispatchers.Main) {
        val manager = OfflineManager.getInstance(context)
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            LatLngBounds.from(box.north, box.east, box.south, box.west),
            0.0, MapConfig.MAX_ZOOM, context.resources.displayMetrics.density,
        )
        val region = suspendCancellableCoroutine<OfflineRegion> { cont ->
            manager.createOfflineRegion(definition, "ride-dash".toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) = cont.resume(offlineRegion)
                override fun onError(error: String) = cont.resumeWithException(IllegalStateException(error))
            })
        }
        suspendCancellableCoroutine<Long> { cont ->
            cont.invokeOnCancellation { region.setDownloadState(OfflineRegion.STATE_INACTIVE) }
            region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status: OfflineRegionStatus) {
                    val required = status.requiredResourceCount.coerceAtLeast(1)
                    progress(status.completedResourceCount.toFloat() / required,
                        "$label: ${status.completedResourceCount} of $required pieces, ${status.completedResourceSize / 1_000_000} MB")
                    if (status.isComplete && cont.isActive) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        cont.resume(status.completedResourceSize)
                    }
                }
                override fun onError(error: OfflineRegionError) {
                    // Single tiles can fail and are retried by MapLibre; only log them.
                    DashRepository.log("Map download: ${error.reason} ${error.message}")
                }
                override fun mapboxTileCountLimitExceeded(limit: Long) {
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("the area is too big; pick a smaller one"))
                }
            })
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }
    }

    private suspend fun deleteRegions() {
        val manager = OfflineManager.getInstance(context)
        val regions = suspendCancellableCoroutine<Array<OfflineRegion>> { cont ->
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) = cont.resume(offlineRegions ?: emptyArray())
                override fun onError(error: String) = cont.resume(emptyArray())
            })
        }
        for (r in regions) suspendCancellableCoroutine<Unit> { cont ->
            r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() = cont.resume(Unit)
                override fun onError(error: String) = cont.resume(Unit)
            })
        }
    }

    // --- search index ----------------------------------------------------------

    private suspend fun buildIndex(box: BBox): Int {
        val z = MapConfig.MAX_ZOOM.toInt()
        val x0 = Tiles.x(box.west, z); val x1 = Tiles.x(box.east, z)
        val y0 = Tiles.y(box.north, z); val y1 = Tiles.y(box.south, z)
        val total = (x1 - x0 + 1) * (y1 - y0 + 1)
        val ctx = kotlin.coroutines.coroutineContext
        // Read the tiles MapLibre just stored; fetch any it doesn't have.
        val cached = cachedTiles(z, x0..x1, y0..y1)
        val template by lazy { tileTemplate() }
        var done = 0
        val places = sequence {
            for (x in x0..x1) for (y in y0..y1) {
                ctx.ensureActive()
                val raw = cached?.get(x, y) ?: runCatching { Http.bytes(template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")) }.getOrNull()
                done++
                if (done % 50 == 0) progress(done.toFloat() / total, "Search index: $done of $total map tiles")
                if (raw != null) yieldAll(runCatching { PlaceExtractor.extract(unpack(raw), z, x, y) }.getOrDefault(emptyList()))
            }
        }
        val rows = PlaceExtractor.dedupe(places)
        cached?.close()
        return index.rebuild(rows.asSequence())
    }

    /** MapLibre's own tile cache, read-only. Null if it can't be opened. */
    private fun cachedTiles(z: Int, xs: IntRange, ys: IntRange): CachedTiles? = runCatching {
        val path = File(FileSource.getResourcesCachePath(context), "mbgl-offline.db")
        CachedTiles(SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY), z, xs, ys)
    }.onFailure { DashRepository.log("Tile cache not readable, fetching tiles: $it") }.getOrNull()

    private class CachedTiles(val db: SQLiteDatabase, val z: Int, xs: IntRange, ys: IntRange) {
        /** (x,y) → row id, so each tile's blob is read on its own (keeps cursor windows small). */
        private val ids = HashMap<Long, Pair<Long, Boolean>>().also { m ->
            db.rawQuery(
                "SELECT id, x, y, compressed FROM tiles WHERE z = ? AND x BETWEEN ? AND ? AND y BETWEEN ? AND ?",
                arrayOf("$z", "${xs.first}", "${xs.last}", "${ys.first}", "${ys.last}"),
            ).use { c -> while (c.moveToNext()) m[key(c.getInt(1), c.getInt(2))] = c.getLong(0) to (c.getInt(3) != 0) }
        }

        fun get(x: Int, y: Int): ByteArray? {
            val (id, compressed) = ids[key(x, y)] ?: return null
            val data = db.rawQuery("SELECT data FROM tiles WHERE id = ?", arrayOf("$id")).use { c ->
                if (c.moveToFirst()) c.getBlob(0) else null
            } ?: return null
            return if (compressed) InflaterInputStream(ByteArrayInputStream(data)).use { it.readBytes() } else data
        }

        fun close() = db.close()
        private fun key(x: Int, y: Int) = (x.toLong() shl 32) or y.toLong()
    }

    private fun tileTemplate(): String =
        JSONObject(Http.get(MapConfig.TILEJSON_URL)).getJSONArray("tiles").getString(0)

    /** Vector tiles are often gzipped on the wire or on disk. */
    private fun unpack(b: ByteArray): ByteArray =
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() } else b

    private fun indexBytes() = File(context.filesDir, "offline/places.db").length()

    // --- state -----------------------------------------------------------------

    private fun phase(p: OfflinePhase, progress: Float, message: String) =
        DashRepository.update { it.copy(offline = it.offline.copy(phase = p, progress = progress, message = message)) }

    private fun progress(f: Float, message: String) =
        DashRepository.update { it.copy(offline = it.offline.copy(progress = f.coerceIn(0f, 1f), message = message)) }

    private fun json(a: OfflineArea) = JSONObject()
        .put("lat", a.center.lat).put("lon", a.center.lon).put("radiusKm", a.radiusKm)
        .put("at", a.downloadedAtMs).put("bytes", a.bytes).put("places", a.places)
        .put("segments", JSONArray(a.segments)).toString()

    private fun parse(s: String): OfflineArea? = runCatching {
        val o = JSONObject(s)
        val seg = o.optJSONArray("segments") ?: JSONArray()
        OfflineArea(LatLon(o.getDouble("lat"), o.getDouble("lon")), o.getInt("radiusKm"), o.getLong("at"),
            o.getLong("bytes"), o.getInt("places"), (0 until seg.length()).map { seg.getString(it) })
    }.getOrNull()

    private companion object {
        const val KEY_AREA = "area"
    }
}
