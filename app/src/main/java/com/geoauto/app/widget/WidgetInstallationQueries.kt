package com.geoauto.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/**
 * Leaf helper for querying installed GeoSweep widget IDs without pulling in
 * WorkManager or [WidgetSnapshotWorker].
 */
internal object WidgetInstallationQueries {
    fun installedWidgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, GeoMapAppWidgetReceiver::class.java))

    fun hasInstalledWidgets(context: Context): Boolean =
        installedWidgetIds(context).isNotEmpty()

    fun isInstalled(context: Context, appWidgetId: Int): Boolean =
        appWidgetId in installedWidgetIds(context)
}
