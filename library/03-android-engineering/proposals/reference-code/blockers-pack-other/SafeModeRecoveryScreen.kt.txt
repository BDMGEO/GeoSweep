package app.geosweep.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * ADR-006 (S-12):
 * Shown automatically after 3 consecutive startup crashes within 10 seconds, bypassing MapLibre
 * initialization and custom presets so the user can recover without uninstalling offline maps.
 */
@Composable
fun SafeModeRecoveryScreen(
    onClearVolatileCache: () -> Unit,
    onResetToDefaultCatalog: () -> Unit,
    onCopySanitizedDiagnostics: () -> Unit,
    onRestartNormally: () -> Unit,
) {
    var statusMessage by remember { mutableStateOf("GeoSweep detected 3 consecutive startup failures and paused custom presets.") }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "GeoSweep Safe Mode",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    onClearVolatileCache()
                    statusMessage = "Cleared volatile radar cache. Offline basemaps were preserved."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Clear Live Cache (Keep Offline Maps)")
            }

            OutlinedButton(
                onClick = {
                    onResetToDefaultCatalog()
                    statusMessage = "Reset to bundled default OGC catalog."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reset to Default Catalog")
            }

            OutlinedButton(
                onClick = {
                    onCopySanitizedDiagnostics()
                    statusMessage = "Copied sanitized diagnostic summary to clipboard."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Copy Sanitized Diagnostics")
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onRestartNormally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Restart GeoSweep Normally")
            }
        }
    }
}
