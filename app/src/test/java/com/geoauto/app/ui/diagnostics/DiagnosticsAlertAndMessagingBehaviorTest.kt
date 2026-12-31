package com.geoauto.app.ui.diagnostics

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class DiagnosticsAlertAndMessagingBehaviorTest {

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

    private val fixedNowMs = 1_766_854_000_000L

    private fun hasClickLabel(label: String): SemanticsMatcher =
        SemanticsMatcher("OnClick label == '$label'") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    // --- DiagnosticsAlertDismissStore ---

    @Test
    fun dismissStoreHolder_persistsAcrossSaverRoundTripAndHandlesPruneRestoreClear() {
        val failure = DiagnosticsAlertSanitizer.createFailureAlert("HTTP 503", fixedNowMs, "api.weather.gov", 503)
        val cooldownA = RateLimitCooldownAlert("mesonet.agron.iastate.edu", 21, fixedNowMs + 21_000L)
        val cooldownB = RateLimitCooldownAlert("tiles.openfreemap.org", 14, fixedNowMs + 14_000L)
        val expiredCooldown = RateLimitCooldownAlert("old.host.test", 0, fixedNowMs - 1_000L)

        // Null / inactive edge checks on DiagnosticsAlertDismissState
        val emptyState = DiagnosticsAlertDismissState()
        assertFalse(emptyState.isFailureVisible(null))
        assertFalse(emptyState.isCooldownVisible(null))
        assertFalse(emptyState.isCooldownVisible(expiredCooldown))
        assertTrue(emptyState.isCooldownVisible(cooldownA))

        val holder = ComposeDiagnosticsAlertDismissHolder()
        holder.dismissFailure(failure)
        holder.dismissCooldown(cooldownA)
        holder.dismissCooldown(cooldownB)
        holder.dismissCooldown(expiredCooldown)

        // Prune drops expired key; second prune with same active list is a no-op
        holder.pruneExpiredCooldowns(listOf(cooldownA, cooldownB, expiredCooldown))
        assertEquals(setOf(cooldownA.dismissKey, cooldownB.dismissKey), holder.state.dismissedCooldownKeys)
        holder.pruneExpiredCooldowns(listOf(cooldownA, cooldownB))
        assertEquals(setOf(cooldownA.dismissKey, cooldownB.dismissKey), holder.state.dismissedCooldownKeys)

        // Saver round-trip simulates configuration change / Activity recreation
        val saved = with(ComposeDiagnosticsAlertDismissHolder.Saver) {
            SaverScope { true }.save(holder)
        }
        assertNotNull(saved)
        val restored = ComposeDiagnosticsAlertDismissHolder.Saver.restore(saved!!)
        assertNotNull(restored)
        assertEquals(failure.dismissKey, restored!!.state.dismissedFailureKey)
        assertEquals(setOf(cooldownA.dismissKey, cooldownB.dismissKey), restored.state.dismissedCooldownKeys)
        assertFalse(restored.state.isFailureVisible(failure))
        assertEquals(listOf(cooldownA, cooldownB), restored.state.hiddenActiveCooldowns(listOf(cooldownA, cooldownB)))
        assertTrue(restored.state.visibleCooldowns(listOf(cooldownA, cooldownB)).isEmpty())

        // Restore cooldowns preserves dismissed failure, then clear resets everything
        restored.restoreAllCooldowns()
        assertTrue(restored.state.dismissedCooldownKeys.isEmpty())
        assertFalse(restored.state.isFailureVisible(failure))

        restored.clearAllDismissals()
        assertNull(restored.state.dismissedFailureKey)
        assertTrue(restored.state.isFailureVisible(failure))

        // Empty holder Saver round-trip preserves null dismissedFailureKey
        val emptySaved = with(ComposeDiagnosticsAlertDismissHolder.Saver) {
            SaverScope { true }.save(restored)
        }
        val emptyRestored = ComposeDiagnosticsAlertDismissHolder.Saver.restore(emptySaved!!)!!
        assertNull(emptyRestored.state.dismissedFailureKey)
        assertTrue(emptyRestored.state.dismissedCooldownKeys.isEmpty())
    }

    @Test
    fun rememberDiagnosticsAlertDismissStateHolder_integratesWithAlertBannersInCompose() {
        val failure = DiagnosticsAlertSanitizer.createFailureAlert("Upstream timeout", fixedNowMs, "edr.geosweep.app")
        val cooldown = RateLimitCooldownAlert("mesonet.agron.iastate.edu", 19, fixedNowMs + 19_000L)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                val holder = rememberDiagnosticsAlertDismissStateHolder()
                Column {
                    DiagnosticsRecentFailureBanner(
                        alert = failure,
                        visible = holder.state.isFailureVisible(failure),
                        nowEpochMs = fixedNowMs + 10_000L,
                        onDismiss = { holder.dismissFailure(it) },
                        isDarkTheme = true,
                    )
                    DiagnosticsRateLimitCooldownSection(
                        activeCooldowns = listOf(cooldown),
                        dismissState = holder.state,
                        onDismissCooldown = { holder.dismissCooldown(it) },
                        onRestoreHiddenCooldowns = { holder.restoreAllCooldowns() },
                        isDarkTheme = true,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Upstream timeout").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dismiss recent failure alert").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Upstream timeout").assertDoesNotExist()

        composeRule.onNodeWithText("Rate-Limit Cooldown: 19s").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dismiss rate-limit cooldown notice for mesonet.agron.iastate.edu")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Active (19s)").assertIsDisplayed()

        composeRule.onNodeWithText("Show").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 19s").assertIsDisplayed()
    }

    // --- DiagnosticsAlertBanners ---

    @Test
    fun recentFailureBanner_actionableAndCompactAndFontScaleWrappingAndHiddenStates() {
        val alertWithHost = RecentFailureAlert(
            message = "HTTP 502 bad gateway",
            occurredAtEpochMs = fixedNowMs - 30_000L,
            host = "edr.geosweep.app",
            canRetry = true,
        )
        var variant by mutableStateOf(DiagnosticsAlertVariant.ACTIONABLE_CARD)
        var visible by mutableStateOf(true)
        var alert by mutableStateOf<RecentFailureAlert?>(alertWithHost)
        var fontScale by mutableStateOf(1.0f)
        var darkTheme by mutableStateOf(true)
        var isRetrying by mutableStateOf(false)
        var retryClicks = 0
        var dismissClicks = 0

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)) {
                GeoSweepTheme(if (darkTheme) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                    DiagnosticsRecentFailureBanner(
                        alert = alert,
                        visible = visible,
                        nowEpochMs = fixedNowMs,
                        onDismiss = { dismissClicks++ },
                        onRetry = { retryClicks++ },
                        isRetrying = isRetrying,
                        variant = variant,
                        isDarkTheme = darkTheme,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Actionable card (Night)
        composeRule.onNodeWithText("FAILURE").assertIsDisplayed()
        composeRule.onNodeWithText("HTTP 502 bad gateway").assertIsDisplayed()
        composeRule.onNodeWithText("Recent failure · 30s ago · edr.geosweep.app").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Retry failed network request").assertIsEnabled().performClick()
        assertEquals(1, retryClicks)

        // Retrying disables Retry button
        isRetrying = true
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Retry failed network request").assertIsNotEnabled()

        // Large font scale >= 1.4f stacks actions below in Daylight
        isRetrying = false
        darkTheme = false
        fontScale = 1.5f
        alert = alertWithHost.copy(host = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Recent failure · 30s ago").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Retry failed network request").assertIsEnabled().performClick()
        assertEquals(2, retryClicks)

        // Compact banner variant
        fontScale = 1.0f
        variant = DiagnosticsAlertVariant.COMPACT_BANNER
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Recent Failure: HTTP 502 bad gateway").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dismiss recent failure alert").performClick()
        assertEquals(1, dismissClicks)

        // Hidden when visible = false or alert = null
        visible = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Recent Failure: HTTP 502 bad gateway").assertDoesNotExist()
        visible = true
        alert = null
        composeRule.waitForIdle()
        composeRule.onNodeWithText("FAILURE").assertDoesNotExist()
    }

    @Test
    fun rateLimitCooldownSection_coversClearCompactMultipleHiddenAndMixedStates() {
        val cooldownA = RateLimitCooldownAlert("mesonet.agron.iastate.edu", 21, fixedNowMs + 21_000L)
        val cooldownB = RateLimitCooldownAlert("tiles.openfreemap.org", 35, fixedNowMs + 35_000L)
        val expired = RateLimitCooldownAlert("expired.example.test", 0, fixedNowMs - 1_000L)

        var activeList by mutableStateOf<List<RateLimitCooldownAlert>>(emptyList())
        var dismissState by mutableStateOf(DiagnosticsAlertDismissState())
        var variant by mutableStateOf(DiagnosticsAlertVariant.ACTIONABLE_CARD)
        var darkTheme by mutableStateOf(false)
        var restoredClicks = 0
        val dismissedHosts = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(if (darkTheme) ThemeMode.NIGHT_HUD else ThemeMode.DAYLIGHT) {
                DiagnosticsRateLimitCooldownSection(
                    activeCooldowns = activeList,
                    dismissState = dismissState,
                    onDismissCooldown = { dismissedHosts.add(it.host) },
                    onRestoreHiddenCooldowns = { restoredClicks++ },
                    variant = variant,
                    isDarkTheme = darkTheme,
                )
            }
        }
        composeRule.waitForIdle()

        // Clear state
        composeRule.onNodeWithText("Rate-Limit Cooldown").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").assertIsDisplayed()

        // Compact banner variant with active cooldown + expired ignored
        activeList = listOf(cooldownA, expired)
        variant = DiagnosticsAlertVariant.COMPACT_BANNER
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 21s (mesonet.agron.iastate.edu)").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dismiss rate-limit cooldown notice for mesonet.agron.iastate.edu")
            .performClick()
        assertEquals(listOf("mesonet.agron.iastate.edu"), dismissedHosts)

        // Multiple hidden active cooldowns -> "2 active (35s)" + Show
        darkTheme = true
        variant = DiagnosticsAlertVariant.ACTIONABLE_CARD
        activeList = listOf(cooldownA, cooldownB)
        dismissState = DiagnosticsAlertDismissState(
            dismissedCooldownKeys = setOf(cooldownA.dismissKey, cooldownB.dismissKey),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 active (35s)").assertIsDisplayed()
        composeRule.onNodeWithText("Show").performClick()
        assertEquals(1, restoredClicks)

        // Mixed: one visible banner + one hidden summary
        dismissState = DiagnosticsAlertDismissState(dismissedCooldownKeys = setOf(cooldownA.dismissKey))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rate-Limit Cooldown: 35s").assertIsDisplayed()
        composeRule.onNodeWithText("Host: tiles.openfreemap.org").assertIsDisplayed()
        composeRule.onNodeWithText("Active (21s)").assertIsDisplayed()
    }

    @Test
    fun standaloneCooldownBanner_hidesWhenInactiveOrNull() {
        val expired = RateLimitCooldownAlert("mesonet.agron.iastate.edu", 0, fixedNowMs)
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Column {
                    DiagnosticsRateLimitCooldownBanner(
                        alert = expired,
                        visible = true,
                        onDismiss = {},
                        isDarkTheme = true,
                    )
                    DiagnosticsRateLimitCooldownBanner(
                        alert = null,
                        visible = true,
                        onDismiss = {},
                        isDarkTheme = true,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Host: mesonet.agron.iastate.edu").assertDoesNotExist()
    }

    // --- DiagnosticsMessagingCenter & Clipboard Sensitivity ---

    @Test
    fun mapDiagnosticsMessage_coversRemainingSeverityAndTitleBranches() {
        assertEquals("00:00Z", formatDiagnosticsShortUtc(0L))

        val eai = mapDiagnosticsMessage("getaddrinfo failed: EAI_NODATA", "12:00Z")
        assertEquals(DiagMessageSeverity.ERROR, eai.severity)
        assertEquals("DNS lookup failed", eai.title)

        val cert = mapDiagnosticsMessage("CertPathValidatorException: anchor not found", "12:01Z")
        assertEquals(DiagMessageSeverity.ERROR, cert.severity)
        assertEquals("TLS handshake failed", cert.title)

        val http503 = mapDiagnosticsMessage("HTTP 503 service unavailable", "12:02Z")
        assertEquals(DiagMessageSeverity.ERROR, http503.severity)
        assertEquals("Endpoint check failed", http503.title)

        val copied = mapDiagnosticsMessage("Copied redacted diagnostics log to clipboard.", "12:03Z")
        assertEquals(DiagMessageSeverity.SUCCESS, copied.severity)
        assertEquals("Log copied", copied.title)

        val reset = mapDiagnosticsMessage("Network session stats reset.", "12:04Z")
        assertEquals(DiagMessageSeverity.SUCCESS, reset.severity)
        assertEquals("Stats reset", reset.title)

        val share = mapDiagnosticsMessage("Opened share sheet for redacted diagnostics log.", "12:05Z")
        assertEquals(DiagMessageSeverity.SUCCESS, share.severity)
        assertEquals("Share sheet opened", share.title)

        val info = mapDiagnosticsMessage("Visible gaps retry now.", "12:06Z")
        assertEquals(DiagMessageSeverity.INFO, info.severity)
        assertEquals("Diagnostics status", info.title)
    }

    @Test
    fun messageCenter_expandCollapseAndCopyToClipboardMarksSensitiveAndRedacts() {
        val context = RuntimeEnvironment.getApplication()
        val rawDnsFailure =
            "Unable to resolve host \"edr.geosweep.app\": No address associated with hostname " +
                "Authorization: Bearer top_secret_jwt_123 https://user:pass@edr.geosweep.app/private?token=abc"
        var currentMessage by mutableStateOf(mapDiagnosticsMessage(rawDnsFailure, "18:33Z"))

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsMessageCenter(
                    message = currentMessage,
                    onCopyDetail = { detail -> copyDiagnosticMessageToClipboard(context, detail) },
                )
            }
        }
        composeRule.waitForIdle()

        // Initially collapsed -> click expands -> click collapses
        val card = composeRule.onNodeWithTag("diagnostics_message_center")
        card.assertIsDisplayed()
        card.assert(hasClickLabel("Expand diagnostic details"))
        card.performClick()
        composeRule.waitForIdle()
        card.assert(hasClickLabel("Collapse diagnostic details"))
        card.performClick()
        composeRule.waitForIdle()
        card.assert(hasClickLabel("Expand diagnostic details"))

        // Copy button writes sanitized text with android.content.extra.IS_SENSITIVE = true
        composeRule.onNodeWithContentDescription("Copy diagnostic message").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        assertNotNull(clip)
        assertEquals("GeoSweep Diagnostic Message", clip!!.description.label.toString())
        assertTrue(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true)
        assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true)

        val copiedText = clip.getItemAt(0).text.toString()
        assertTrue(copiedText.contains("DNS lookup failed"))
        assertFalse(copiedText.contains("top_secret_jwt_123"))
        assertFalse(copiedText.contains("user:pass"))
        assertFalse(copiedText.contains("token=abc"))

        // Exercise remaining severity icon branches (WARNING, INFO, SUCCESS)
        for (sev in listOf(DiagMessageSeverity.WARNING, DiagMessageSeverity.INFO, DiagMessageSeverity.SUCCESS)) {
            currentMessage = DiagnosticsMessage(sev, "Title ${sev.name}", "Detail ${sev.name}", "18:40Z")
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription(sev.name).assertIsDisplayed()
        }
    }

    @Test
    fun diagnosticsFooterActions_handlesExportingCheckingUnconfiguredAndNarrowWidth() {
        var isChecking by mutableStateOf(false)
        var isExporting by mutableStateOf(true)
        var serviceConfigured by mutableStateOf(true)
        var shareClicks = 0
        var checkClicks = 0

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(320.dp)) {
                    DiagnosticsFooterActions(
                        isChecking = isChecking,
                        isExporting = isExporting,
                        onShareRedactedLog = { shareClicks++ },
                        onRunEndpointCheck = { checkClicks++ },
                        serviceConfigured = serviceConfigured,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Exporting disables Share button and shows "Exporting…"
        composeRule.onNodeWithTag("diagnostics_footer_share_btn")
            .assertIsNotEnabled()
            .assertTextContains("Exporting…")
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .assertIsEnabled()
            .assertTextContains("Run Check")
            .performClick()
        assertEquals(1, checkClicks)

        // Idle + unconfigured shows "Share Log" + "Set Up Service"
        isExporting = false
        serviceConfigured = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostics_footer_share_btn")
            .assertIsEnabled()
            .assertTextContains("Share Log")
            .performClick()
        assertEquals(1, shareClicks)
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .assertIsEnabled()
            .assertTextContains("Set Up Service")

        // Checking disables Check button and shows "Checking…"
        isChecking = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .assertIsNotEnabled()
            .assertTextContains("Checking…")
    }

    @Test
    fun formatDiagnosticsShortUtc_and_mapDiagnosticsMessage_coverAllRemainingKeywordBranches() {
        assertEquals("07:12Z", formatDiagnosticsShortUtc(Long.MAX_VALUE))

        val cases = listOf(
            "getaddrinfo EAI_NONAME" to (DiagMessageSeverity.ERROR to "DNS lookup failed"),
            "  Request timeout from upstream  " to (DiagMessageSeverity.ERROR to "Request timed out"),
            "TLS 1.3 handshake alert" to (DiagMessageSeverity.ERROR to "TLS handshake failed"),
            "Connection failed cleanly" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
            "Unable to open socket" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
            "Unexpected error in tile stream" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
            "IOException while reading body" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
            "Connection refused by peer" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
            "Network unreachable" to (DiagMessageSeverity.ERROR to "Endpoint check failed"),
        )

        for ((raw, expected) in cases) {
            val mapped = mapDiagnosticsMessage(raw, "21:15Z")
            assertEquals("Severity mismatch for '$raw'", expected.first, mapped.severity)
            assertEquals("Title mismatch for '$raw'", expected.second, mapped.title)
            assertEquals(raw.trim(), mapped.detail)
        }
    }

    @Test
    fun messageCenter_truncatesLongDetailWhenCollapsed_expandsFullText_andResetsExpansionOnNewMessage() {
        val longDetail =
            buildString {
                repeat(8) { i ->
                    append("Line $i: upstream OGC API endpoint returned unexpected diagnostics payload with extensive multi-line diagnostic trace data.\n")
                }
            }.trimEnd()
        var currentMessage by mutableStateOf(
            DiagnosticsMessage(
                severity = DiagMessageSeverity.WARNING,
                title = "Long diagnostic notice",
                detail = longDetail,
                timestampUtc = "21:20Z",
            ),
        )
        val copiedPayloads = mutableListOf<String>()

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.DAYLIGHT) {
                Box(modifier = Modifier.width(320.dp)) {
                    DiagnosticsMessageCenter(
                        message = currentMessage,
                        onCopyDetail = { copiedPayloads.add(it) },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val card = composeRule.onNodeWithTag("diagnostics_message_center")
        card.assert(hasClickLabel("Expand diagnostic details"))
        val collapsedHeight = composeRule
            .onNodeWithText(longDetail, useUnmergedTree = true)
            .fetchSemanticsNode()
            .size
            .height

        card.performClick()
        composeRule.waitForIdle()

        card.assert(hasClickLabel("Collapse diagnostic details"))
        val expandedHeight = composeRule
            .onNodeWithText(longDetail, useUnmergedTree = true)
            .fetchSemanticsNode()
            .size
            .height
        assertTrue(
            "Expected expanded detail height ($expandedHeight) > collapsed height ($collapsedHeight)",
            expandedHeight > collapsedHeight,
        )

        composeRule.onNodeWithContentDescription("Copy diagnostic message").performClick()
        assertEquals(listOf("Long diagnostic notice: $longDetail"), copiedPayloads)

        // Updating message resets expanded state back to collapsed via remember(message)
        currentMessage = DiagnosticsMessage(
            severity = DiagMessageSeverity.INFO,
            title = "Updated notice",
            detail = "Short status detail",
            timestampUtc = "21:21Z",
        )
        composeRule.waitForIdle()
        card.assert(hasClickLabel("Expand diagnostic details"))
        composeRule.onNodeWithText("Short status detail").assertIsDisplayed()
    }

    @Test
    fun diagnosticsFooterActions_wideWidthUsesStandardTypographyAndCheckingNightTheme() {
        var isChecking by mutableStateOf(false)
        var isExporting by mutableStateOf(false)

        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(420.dp)) {
                    DiagnosticsFooterActions(
                        isChecking = isChecking,
                        isExporting = isExporting,
                        onShareRedactedLog = {},
                        onRunEndpointCheck = {},
                        serviceConfigured = true,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diagnostics_footer_share_btn")
            .assertIsEnabled()
            .assertTextContains("Share Log")
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .assertIsEnabled()
            .assertTextContains("Run Check")

        isChecking = true
        isExporting = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diagnostics_footer_share_btn")
            .assertIsNotEnabled()
            .assertTextContains("Exporting…")
        composeRule.onNodeWithTag("diagnostics_footer_check_btn")
            .assertIsNotEnabled()
            .assertTextContains("Checking…")
    }
}
