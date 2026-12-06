package com.geoauto.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("GeoSweep Safe Mode", style = MaterialTheme.typography.headlineMedium)
            Text(status, style = MaterialTheme.typography.bodyMedium)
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
