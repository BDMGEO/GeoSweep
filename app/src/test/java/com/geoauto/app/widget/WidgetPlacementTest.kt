package com.geoauto.app.widget

import android.app.Application
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.assertHasClickAction
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasTextEqualTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetPlacementTest {
    @Test
    fun pausedWidgetExposesOpenAndRefreshActionsAtEveryHostSize() {
        val context = RuntimeEnvironment.getApplication()
        for (size in WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES) {
            // Cold Robolectric resource initialization can exceed Glance's two-second default.
            runGlanceAppWidgetUnitTest(timeout = 20.seconds) {
                setContext(context)
                setAppWidgetSize(size)
                provideComposable {
                    WidgetMapContent(
                        context = context,
                        appWidgetId = 1,
                        viewport = WidgetViewport(feedMode = WidgetFeedMode.PAUSED),
                        snapshotBitmap = null,
                    )
                }
                onNode(hasTextEqualTo("Tap pill to load radar")).assertExists()
                onNode(hasTextEqualTo("PAUSED")).assertExists()
                onNode(hasContentDescriptionEqualTo(
                    "GeoSweep map widget, PAUSED. Double tap to open GeoSweep."
                )).assertHasClickAction()
                onNode(hasContentDescriptionEqualTo(
                    "PAUSED. Double tap to fetch latest radar image."
                )).assertHasClickAction()
            }
        }
    }
}
