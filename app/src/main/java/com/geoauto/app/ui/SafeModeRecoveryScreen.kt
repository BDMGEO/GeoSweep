package com.geoauto.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.components.GeoSweepEmblem
import com.geoauto.app.ui.components.HudStatusPill
import com.geoauto.app.ui.theme.GeoSweepTheme

/**
 * Recovery UI shown after repeated startup crashes (see CrashLoopSafeModeGuard).
 * Unwired: callers supply the actions. Offline maps are never touched by "clear live cache".
 */
@Composable
fun SafeModeRecoveryScreen(
    onClearVolatileCache: () -> Unit,
    onResetToDefaultCatalog: () -> Unit,
    onCopySanitizedDiagnostics: () -> Unit,
    onRestartNormally: () -> Unit,
) {
    var status by remember { mutableStateOf("GeoSweep detected repeated startup failures.") }
    val extendedColors = GeoSweepTheme.extendedColors
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GeoSweepEmblem(size = 48.dp)
                    HudStatusPill(
                        text = "SAFE MODE",
                        color = extendedColors.staleAmber
                    )
                }
                Text("GeoSweep Safe Mode", style = MaterialTheme.typography.headlineMedium)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, extendedColors.hudBorder)
                ) {
                    Text(
                        text = status,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Button(
                    onClick = { onClearVolatileCache(); status = "Cleared live cache. Offline maps were kept." },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Clear Live Cache (Keep Offline Maps)") }
                OutlinedButton(
                    onClick = { onResetToDefaultCatalog(); status = "Reset to default layer presets." },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Reset to Default Layers") }
                OutlinedButton(
                    onClick = { onCopySanitizedDiagnostics(); status = "Copied sanitized diagnostics." },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Copy Sanitized Diagnostics") }
                Button(onClick = onRestartNormally, modifier = Modifier.fillMaxWidth()) {
                    Text("Restart Normally")
                }
            }
        }
    }
}
