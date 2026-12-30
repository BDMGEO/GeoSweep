package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiagnosticsFooterLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unconfiguredFooterOffersSetupInsteadOfRunCheck() {
        var tapped = false
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                DiagnosticsFooterActions(
                    serviceConfigured = false,
                    isChecking = false,
                    isExporting = false,
                    onShareRedactedLog = {},
                    onRunEndpointCheck = { tapped = true },
                )
            }
        }
        composeRule.onNodeWithText("Run Check").assertDoesNotExist()
        composeRule.onNodeWithText("Set Up Service").performClick()
        composeRule.runOnIdle { assertTrue(tapped) }
    }

    @Test
    fun footerButtonsStaySingleLineAt360dp_defaultScale() {
        assertFooterButtonsSingleLineAt(fontScale = 1.0f)
    }

    @Test
    fun footerButtonsStaySingleLineAt360dp_fontScale1_5() {
        assertFooterButtonsSingleLineAt(fontScale = 1.5f)
    }

    @Test
    fun footerButtonsStaySingleLineAt360dp_fontScale2_0() {
        assertFooterButtonsSingleLineAt(fontScale = 2.0f)
    }

    @Test
    fun dnsErrorMessageCenter_rendersTitleAndDetail() {
        composeRule.setContent {
            GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                Box(modifier = Modifier.width(360.dp).padding(horizontal = 20.dp)) {
                    DiagnosticsMessageCenter(
                        message = mapDiagnosticsMessage(
                            rawMessage = "edr.geosweep.app: No address associated with hostname",
                            timestampUtc = "18:33Z",
                        ),
                        onCopyDetail = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("DNS lookup failed").assertExists()
        composeRule.onNodeWithText("edr.geosweep.app: No address associated with hostname").assertExists()
        composeRule.onNodeWithText("18:33Z").assertExists()
    }

    private fun assertFooterButtonsSingleLineAt(fontScale: Float) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = density.density, fontScale = fontScale),
            ) {
                GeoSweepTheme(ThemeMode.NIGHT_HUD) {
                    Box(modifier = Modifier.width(360.dp).padding(horizontal = 20.dp)) {
                        DiagnosticsFooterActions(
                            isChecking = false,
                            isExporting = false,
                            onShareRedactedLog = {},
                            onRunEndpointCheck = {},
                        )
                    }
                }
            }
        }

        val densityPx = composeRule.density.density
        val shareBtnBounds = composeRule.onNodeWithTag("diagnostics_footer_share_btn").fetchSemanticsNode().boundsInRoot
        val checkBtnBounds = composeRule.onNodeWithTag("diagnostics_footer_check_btn").fetchSemanticsNode().boundsInRoot

        val shareBtnHeightDp = shareBtnBounds.height / densityPx
        val checkBtnHeightDp = checkBtnBounds.height / densityPx

        assertTrue(
            "Expected Share Log button height ($shareBtnHeightDp dp) <= 50dp at fontScale=$fontScale",
            shareBtnHeightDp <= 50f,
        )
        assertTrue(
            "Expected Run Check button height ($checkBtnHeightDp dp) <= 50dp at fontScale=$fontScale",
            checkBtnHeightDp <= 50f,
        )
        // Buttons merge their label semantics. Measure each Text child directly.
        for (label in listOf("Share Log", "Run Check")) {
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val heightDp = node.fetchSemanticsNode().boundsInRoot.height / densityPx
            assertTrue("Expected one line for $label at fontScale=$fontScale", layouts.single().lineCount == 1)
            assertTrue("Expected $label height ($heightDp dp) <= 40dp at fontScale=$fontScale", heightDp <= 40f)
        }
    }
}

