package app.geosweep.widget

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import java.io.File

/**
 * D-01 & ADR-006 (S-06):
 * - Uses BitmapFactory.decodeFile -> ImageProvider(bitmap) and explicit Spacer (Glance 1.1.1 safe).
 * - Isolates snapshot PNGs by appWidgetId and purges them in onDelete().
 */
class GeoMapAppWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val snapshotFile = snapshotFileFor(context, appWidgetId)
        val bitmap = if (snapshotFile.exists()) BitmapFactory.decodeFile(snapshotFile.absolutePath) else null

        provideContent {
            WidgetBody(bitmap = bitmap)
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        super.onDelete(context, glanceId)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        snapshotFileFor(context, appWidgetId).delete()
    }

    @Composable
    private fun WidgetBody(bitmap: android.graphics.Bitmap?) {
        Column(modifier = GlanceModifier.fillMaxSize().padding(8.dp)) {
            if (bitmap != null) {
                Image(
                    provider = ImageProvider(bitmap),
                    contentDescription = "GeoSweep live radar snapshot",
                    modifier = GlanceModifier.defaultWeight(),
                )
            } else {
                Text(text = "GeoSweep • Tap to load radar")
            }
            Row(modifier = GlanceModifier.padding(top = 4.dp)) {
                Text(text = "1 / 2.5 / 5 mi")
                Spacer(modifier = GlanceModifier.width(8.dp))
                Text(text = "© OSM • NOAA/IEM")
            }
        }
    }

    companion object {
        fun snapshotFileFor(context: Context, appWidgetId: Int): File =
            File(context.cacheDir, "widget_map_frame_${appWidgetId}.png")
    }
}
