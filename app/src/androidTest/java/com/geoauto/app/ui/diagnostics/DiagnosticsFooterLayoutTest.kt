package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
        val shareTextBounds = composeRule.onNodeWithText("Share Log").fetchSemanticsNode().boundsInRoot
        val checkTextBounds = composeRule.onNodeWithText("Run Check").fetchSemanticsNode().boundsInRoot

        val shareBtnHeightDp = shareBtnBounds.height / densityPx
        val checkBtnHeightDp = checkBtnBounds.height / densityPx
        val shareTextHeightDp = shareTextBounds.height / densityPx
        val checkTextHeightDp = checkTextBounds.height / densityPx

        assertTrue(
            "Expected Share Log button height ($shareBtnHeightDp dp) <= 50dp at fontScale=$fontScale",
            shareBtnHeightDp <= 50f,
        )
        assertTrue(
            "Expected Run Check button height ($checkBtnHeightDp dp) <= 50dp at fontScale=$fontScale",
            checkBtnHeightDp <= 50f,
        )
        // Single-line text stays well under 40dp even at 2.0x scale of 12sp (=24dp font size)
        assertTrue(
            "Expected Share Log text single-line height ($shareTextHeightDp dp) <= 40dp at fontScale=$fontScale",
            shareTextHeightDp <= 40f,
        )
        assertTrue(
            "Expected Run Check text single-line height ($checkTextHeightDp dp) <= 40dp at fontScale=$fontScale",
            checkTextHeightDp <= 40f,
        )
    }
}

