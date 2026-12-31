package com.geoauto.app.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AnimatedImageDrawable
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GeoSweepBrandComponentsCoverageTest {

    private val registerTestActivityRule = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            val component = ComponentName(app, ComponentActivity::class.java)
            val shadowPm = Shadows.shadowOf(app.packageManager)
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
            )
        }
    }

    val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(registerTestActivityRule).around(composeRule)

    private fun renderComposeFrame(hostView: View): Bitmap {
        composeRule.waitForIdle()
        var rendered: Bitmap? = null
        composeRule.runOnUiThread {
            val width = hostView.width.coerceAtLeast(1)
            val height = hostView.height.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            hostView.draw(Canvas(bitmap))
            rendered = bitmap
        }
        return checkNotNull(rendered)
    }

    private fun hasVisiblePixel(bitmap: Bitmap): Boolean {
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if ((bitmap.getPixel(x, y) ushr 24) != 0) {
                    return true
                }
            }
        }
        return false
    }

    private fun findImageView(root: View): ImageView? {
        if (root is ImageView) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findImageView(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    @Test
    fun geoSweepEmblem_executesDrawWithCacheAndOnDrawBehindAcrossSizesAndThemes() {
        var themeMode by mutableStateOf(ThemeMode.NIGHT_HUD)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            GeoSweepTheme(themeMode) {
                Column(modifier = Modifier.width(120.dp)) {
                    GeoSweepEmblem(size = 48.dp)
                    GeoSweepEmblem(size = 12.dp)
                    GeoSweepEmblem()
                }
            }
        }

        val nightBitmap = renderComposeFrame(checkNotNull(hostView))
        assertTrue("Expected GeoSweepEmblem to draw pixels in NIGHT_HUD", hasVisiblePixel(nightBitmap))

        themeMode = ThemeMode.DAYLIGHT
        val daylightBitmap = renderComposeFrame(checkNotNull(hostView))
        assertTrue("Expected GeoSweepEmblem to draw pixels in DAYLIGHT", hasVisiblePixel(daylightBitmap))
    }

    @Test
    fun geoSweepAnimatedLogo_startsUpdatesDrawableAndStopsAnimatedImageDrawable() {
        val baseContext = RuntimeEnvironment.getApplication()
        val resolver = baseContext.contentResolver
        val originalScale = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)

        try {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            var logoContext by mutableStateOf<Context>(ContextWrapper(baseContext))
            var description by mutableStateOf("Initial Animated Logo")
            var showLogo by mutableStateOf(true)
            var hostView: View? = null

            composeRule.setContent {
                hostView = LocalView.current
                CompositionLocalProvider(LocalContext provides logoContext) {
                    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                        if (showLogo) {
                            GeoSweepAnimatedLogo(
                                rawResId = R.raw.geosweep_logo_animated,
                                contentDescription = description,
                                size = 72.dp,
                            )
                        }
                    }
                }
            }
            renderComposeFrame(checkNotNull(hostView))

            val imageView = checkNotNull(findImageView(checkNotNull(hostView))) {
                "Expected ImageView for decoded AnimatedImageDrawable"
            }
            val firstDrawable = imageView.drawable as? AnimatedImageDrawable
            assertNotNull("Expected AnimatedImageDrawable in NATIVE graphics mode", firstDrawable)
            assertEquals(AnimatedImageDrawable.REPEAT_INFINITE, firstDrawable!!.repeatCount)
            assertTrue("Expected initial AnimatedImageDrawable to be running", firstDrawable.isRunning)
            assertEquals("Initial Animated Logo", imageView.contentDescription)

            // Rebinding LocalContext to a fresh ContextWrapper forces remember(...) to decode a
            // new AnimatedImageDrawable while keeping AndroidView mounted so update() swaps drawables.
            logoContext = ContextWrapper(baseContext)
            description = "Updated Animated Logo"
            renderComposeFrame(checkNotNull(hostView))

            val secondDrawable = imageView.drawable as? AnimatedImageDrawable
            assertNotNull("Expected updated AnimatedImageDrawable in NATIVE graphics mode", secondDrawable)
            assertNotSame(firstDrawable, secondDrawable)
            assertFalse("Expected disposed AnimatedImageDrawable to be stopped", firstDrawable.isRunning)
            assertTrue("Expected updated AnimatedImageDrawable to be running", secondDrawable!!.isRunning)
            assertEquals("Updated Animated Logo", imageView.contentDescription)

            showLogo = false
            composeRule.waitForIdle()

            assertFalse("Expected AnimatedImageDrawable to stop when removed from composition", secondDrawable.isRunning)
            assertNull(imageView.drawable)
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalScale)
        }
    }
}
