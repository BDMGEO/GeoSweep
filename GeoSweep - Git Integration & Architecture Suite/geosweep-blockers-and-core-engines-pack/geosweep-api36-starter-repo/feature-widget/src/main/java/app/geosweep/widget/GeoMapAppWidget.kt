package app.geosweep.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Blocker 5 + D-01 + D-08 + S-06:
 * - Glance 1.1.1-safe ImageProvider(bitmap) and explicit Spacer elements.
 * - Per-appWidgetId viewport & snapshot isolation with cleanup in onDelete().
 */
class GeoMapAppWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val snapshotFile = snapshotFileFor(context, appWidgetId)
        val bitmap = if (snapshotFile.exists()) BitmapFactory.decodeFile(snapshotFile.absolutePath) else null

        provideContent {
            val size = LocalSize.current
            val isCompact = size.height < 210.dp || size.width < 230.dp
            WidgetBody(bitmap = bitmap, isCompact = isCompact)
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        super.onDelete(context, glanceId)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        snapshotFileFor(context, appWidgetId).delete()
        WidgetViewportStore.deleteForWidget(context, appWidgetId)
    }

    @Composable
    private fun WidgetBody(bitmap: android.graphics.Bitmap?, isCompact: Boolean) {
        Column(modifier = GlanceModifier.fillMaxSize().padding(8.dp)) {
            if (bitmap != null) {
                Image(
                    provider = ImageProvider(bitmap),
                    contentDescription = "GeoSweep live radar snapshot",
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            } else {
                Text(text = "GeoSweep • Tap Refresh to load radar")
            }

            Row(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
                Button(text = "Refresh", onClick = actionRunCallback<RefreshWidgetAction>())
                Spacer(modifier = GlanceModifier.width(4.dp))
                Button(text = "+", onClick = actionRunCallback<ZoomInWidgetAction>())
                Spacer(modifier = GlanceModifier.width(4.dp))
                Button(text = "-", onClick = actionRunCallback<ZoomOutWidgetAction>())
                if (!isCompact) {
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Button(text = "N", onClick = actionRunCallback<PanNorthWidgetAction>())
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Button(text = "S", onClick = actionRunCallback<PanSouthWidgetAction>())
                }
            }

            Row(modifier = GlanceModifier.padding(top = 4.dp)) {
                Text(text = "© OSM • NOAA/IEM")
            }
        }
    }

    companion object {
        fun snapshotFileFor(context: Context, appWidgetId: Int): File =
            File(context.cacheDir, "widget_map_frame_${appWidgetId}.png")
    }
}

class GeoMapAppWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GeoMapAppWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSnapshotWorker.schedulePeriodic(context)
    }

    // D-08: Persist resized widget dimensions and trigger a crisp re-render
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val density = context.resources.displayMetrics.density
        val widthDp = newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300)
        val heightDp = newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
        CoroutineScope(Dispatchers.IO).launch {
            WidgetViewportStore.updateDimensions(
                context = context,
                appWidgetId = appWidgetId,
                widthPx = (widthDp * density).toInt(),
                heightPx = (heightDp * density).toInt(),
            )
            WidgetSnapshotWorker.enqueueForWidget(context, appWidgetId)
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetSnapshotWorker.enqueueForWidget(context, id)
    }
}

class ZoomInWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, id, delta = 1)
        WidgetSnapshotWorker.enqueueForWidget(context, id)
    }
}

class ZoomOutWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.adjustZoom(context, id, delta = -1)
        WidgetSnapshotWorker.enqueueForWidget(context, id)
    }
}

class PanNorthWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, id, dLatFactor = 0.35, dLonFactor = 0.0)
        WidgetSnapshotWorker.enqueueForWidget(context, id)
    }
}

class PanSouthWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetViewportStore.panByFraction(context, id, dLatFactor = -0.35, dLonFactor = 0.0)
        WidgetSnapshotWorker.enqueueForWidget(context, id)
    }
}
