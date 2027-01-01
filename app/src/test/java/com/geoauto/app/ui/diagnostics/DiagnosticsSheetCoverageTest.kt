package com.geoauto.app.ui.diagnostics

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import com.geoauto.app.networking.CacheStatsTracker
import com.geoauto.app.networking.NetworkMonitor
import com.geoauto.app.offline.OfflineCacheManager
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DiagnosticsSheetCoverageTest {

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

    @Test
    fun testDiagnosticsSheetAndPreviews() {
        val app = RuntimeEnvironment.getApplication()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.0f, 1f)) {
                GeoSweepTheme(themeMode = ThemeMode.DAYLIGHT) {
                    DiagnosticsSheet(
                        networkMonitor = NetworkMonitor(app),
                        cacheStats = CacheStatsTracker(app),
                        offlineCacheManager = OfflineCacheManager(app),
                        diagnosticsLogger = DiagnosticsLogger(),
                        catalogSource = null,
                        catalogVersion = "bundled",
                        activeBasemapLabel = "OpenFreeMap Dark",
                        serviceConfigured = true,
                        onRunEndpointCheck = {},
                        onDismiss = {},
                    )
                }


            }
        }
        composeRule.waitForIdle()
    }
}
