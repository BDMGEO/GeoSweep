package app.geosweep.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/**
 * Blocker 5 + D-07 + S-06:
 * Offscreen Web Mercator (EPSG:3857) tile compositor using concurrent Semaphore(6)-bounded
 * downloads on Dispatchers.IO, writing per-appWidgetId PNGs well under the 1 MB RemoteViews limit.
 */
object WidgetSnapshotRenderer {

    private const val TILE_SIZE = 256
    private const val BASEMAP_XYZ = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    private const val RADAR_XYZ = "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"

    @Volatile
    var sharedHttpClient: OkHttpClient = OkHttpClient()

    private data class TileSpec(val tx: Int, val ty: Int, val leftPx: Float, val topPx: Float)

    suspend fun renderForWidget(context: Context, appWidgetId: Int): File = withContext(Dispatchers.IO) {
        val vp = WidgetViewportStore.get(context, appWidgetId)
        val width = vp.widthPx.coerceIn(240, 960)
        val height = vp.heightPx.coerceIn(180, 720)
        val zoom = vp.zoom.coerceIn(2, 16)
        val n = 1 shl zoom

        val centerTileX = lonToTileX(vp.longitude, zoom)
        val centerTileY = latToTileY(vp.latitude, zoom)
        val centerPxX = centerTileX * TILE_SIZE
        val centerPxY = centerTileY * TILE_SIZE

        val startX = floor((centerPxX - width / 2.0) / TILE_SIZE).toInt()
        val endX = floor((centerPxX + width / 2.0) / TILE_SIZE).toInt()
        val startY = floor((centerPxY - height / 2.0) / TILE_SIZE).toInt().coerceIn(0, n - 1)
        val endY = floor((centerPxY + height / 2.0) / TILE_SIZE).toInt().coerceIn(0, n - 1)

        val specs = mutableListOf<TileSpec>()
        for (ty in startY..endY) {
            for (tx in startX..endX) {
                val wrappedTx = ((tx % n) + n) % n
                val left = (tx * TILE_SIZE - (centerPxX - width / 2.0)).toFloat()
                val top = (ty * TILE_SIZE - (centerPxY - height / 2.0)).toFloat()
                specs.add(TileSpec(wrappedTx, ty, left, top))
            }
        }

        // D-07: Concurrent bounded tile fetches via Semaphore(6)
        val semaphore = Semaphore(6)
        val renderedTiles = coroutineScope {
            specs.map { spec ->
                async(Dispatchers.IO) {
                    val baseUrl = BASEMAP_XYZ
                        .replace("{z}", zoom.toString())
                        .replace("{x}", spec.tx.toString())
                        .replace("{y}", spec.ty.toString())
                    val radarUrl = RADAR_XYZ
                        .replace("{z}", zoom.toString())
                        .replace("{x}", spec.tx.toString())
                        .replace("{y}", spec.ty.toString())
                    val baseBmp = semaphore.withPermit { fetchBitmap(baseUrl) }
                    val radarBmp = semaphore.withPermit { fetchBitmap(radarUrl) }
                    Triple(spec, baseBmp, radarBmp)
                }
            }.awaitAll()
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#090F1A"))

        val radarPaint = Paint().apply { alpha = 185 }
        for ((spec, baseBmp, radarBmp) in renderedTiles) {
            baseBmp?.let {
                canvas.drawBitmap(it, spec.leftPx, spec.topPx, null)
                it.recycle()
            }
            radarBmp?.let {
                canvas.drawBitmap(it, spec.leftPx, spec.topPx, radarPaint)
                it.recycle()
            }
        }

        // Draw center GPS puck
        val cx = width / 2f
        val cy = height / 2f
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#38BDF8") }
        canvas.drawCircle(cx, cy, 10f, haloPaint)
        canvas.drawCircle(cx, cy, 7f, dotPaint)

        val outFile = GeoMapAppWidget.snapshotFileFor(context, appWidgetId)
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
        }
        bitmap.recycle()
        WidgetViewportStore.markRendered(context, appWidgetId)
        outFile
    }

    private fun fetchBitmap(url: String): Bitmap? = runCatching {
        val req = Request.Builder().url(url).build()
        sharedHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()

    private fun lonToTileX(lon: Double, zoom: Int): Double =
        (lon + 180.0) / 360.0 * (1 shl zoom)

    private fun latToTileY(lat: Double, zoom: Int): Double {
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1.0 - asinh(tan(latRad)) / PI) / 2.0 * (1 shl zoom)
    }
}
