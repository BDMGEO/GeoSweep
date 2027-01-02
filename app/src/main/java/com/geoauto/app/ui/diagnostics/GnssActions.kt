@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.geoauto.app.ui.diagnostics

import android.content.Context
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.geoauto.app.data.LocationState
import com.geoauto.app.diagnostics.DiagnosticsLogger
import com.geoauto.app.location.GnssDiagnosticsMath
import com.geoauto.app.location.GnssDiagnosticsState
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.ui.theme.LocalCalmerMotion
import com.geoauto.app.ui.theme.LocalSetCalmerMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A positive allowlist keeps NMEA, device identifiers, and raw location objects out of exports. */
private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0

internal fun gnssSnapshot(
    active: GnssMonitorState.Active,
    score: Int,
    accuracy: Float?,
    hdop: Double?,
    coordinates: LocationState.Live? = null,
): String {
    val summary = GnssDiagnosticsMath.summarizeSignals(active.signals)
    val json = JSONObject().apply {
        put("lockScore", score)
        put("channelsUsed", active.usedInFixTotal)
        put("channelsVisible", active.visibleTotal)
        put("satellitesUsed", summary.uniqueUsedSvs)
        put("satellitesVisible", summary.uniqueVisibleSvs)
        put("meanCn0DbHz", active.meanUsedCn0DbHz?.takeIf { it.isFinite() })
        put("ttffMillis", active.ttffMillis)
        put("accuracy68Meters", accuracy?.takeIf { it.isFinite() && it >= 0 })
        put("accuracy95Meters", GnssDiagnosticsMath.accuracy95Meters(accuracy))
        put("hdop", hdop?.takeIf { it.isFinite() })
        put("constellations", JSONArray().apply {
            active.constellations.forEach { row ->
                put(JSONObject().put("system", row.constellation.name)
                    .put("used", row.usedInFixCount).put("visible", row.visibleCount))
            }
        })
        coordinates?.let { fix ->
            if (fix.latitude in -MAX_LATITUDE..MAX_LATITUDE && fix.longitude in -MAX_LONGITUDE..MAX_LONGITUDE) {
                put("latitude", fix.latitude)
                put("longitude", fix.longitude)
            }
        }
    }
    return DiagnosticsLogger.sanitizeSensitiveText(json.toString(JSON_INDENT_SPACES))
}

@Composable
@Suppress(
    "FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod",
    "MaxLineLength", "MagicNumber",
)
internal fun GnssActions(
    active: GnssMonitorState.Active,
    live: LocationState.Live?,
    diagnostics: GnssDiagnosticsState,
    score: Int,
    accuracy: Float?,
    hdop: Double?,
    fullTracking: Boolean,
    onTrackingChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var coordinates by remember(live != null) { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showNmea by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val calmer = LocalCalmerMotion.current
    val setCalmer = LocalSetCalmerMotion.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = pending
        pending = null
        if (uri != null && payload != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(payload.toByteArray())
                    true
                } }.getOrNull() == true
            }
            feedback = if (saved) "Snapshot saved." else "Could not save the snapshot."
        }
    }
    fun snapshot(): String {
        val text = gnssSnapshot(active, score, accuracy, hdop, live.takeIf { coordinates })
        coordinates = false
        return text
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val leadingWidth = (maxWidth - 54.dp).coerceAtLeast(48.dp)
        SplitButtonLayout(
            leadingButton = {
                SplitButtonDefaults.LeadingButton(
                    modifier = Modifier.width(leadingWidth).heightIn(min = 48.dp),
                    onClick = {
                        feedback = if (copyDiagnosticMessageToClipboard(context, snapshot())) "Snapshot copied."
                        else "Could not copy the snapshot."
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text(if (coordinates) "Copy With Coordinates" else "Copy Redacted Snapshot") }
            },
            trailingButton = {
                SplitButtonDefaults.TrailingButton(
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "GNSS snapshot options" },
                    checked = expanded, onCheckedChange = { expanded = it },
                ) { Text(if (expanded) "▴" else "▾") }
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Include Coordinates Once") }, enabled = live != null,
                trailingIcon = { Checkbox(coordinates, onCheckedChange = null) },
                onClick = { coordinates = !coordinates },
            )
            DropdownMenuItem(
                text = {
                    Text(if (coordinates) "Export JSON With Coordinates" else "Export Redacted JSON")
                },
                onClick = {
                    expanded = false
                    pending = snapshot()
                    runCatching { save.launch("GeoSweep-GNSS.json") }.onFailure {
                        pending = null
                        feedback = "No document picker available."
                    }
                })
            DropdownMenuItem(
                text = { Text("View NMEA") },
                onClick = { expanded = false; showNmea = true },
            )
            if (Build.VERSION.SDK_INT >= ANDROID_S_RAW_GNSS_API && diagnostics.capabilities.rawMeasurements) {
                DropdownMenuItem(text = { Text("Continuous Phase · Higher Power") },
                    trailingIcon = { Checkbox(fullTracking, onCheckedChange = null) },
                    onClick = { expanded = false; onTrackingChange(!fullTracking) })
            }
            DropdownMenuItem(
                text = { Text("Calmer Motion") },
                trailingIcon = { Checkbox(calmer, onCheckedChange = null) },
                onClick = { setCalmer(!calmer) },
            )
            DropdownMenuItem(
                text = { Text("Clear Aiding Data…") },
                onClick = { expanded = false; confirmReset = true },
            )
        }
    }
    feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (showNmea) AlertDialog(
        onDismissRequest = { showNmea = false }, title = { Text("Live NMEA · Coordinates Withheld") },
        text = { Text(diagnostics.latestNmea ?: "Waiting for a receiver sentence.") },
        confirmButton = { TextButton(onClick = { showNmea = false }) { Text("Close") } },
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, title = { Text("Clear GNSS Aiding Data?") },
        text = { Text("This asks the device to discard satellite assistance for all apps. The next fix may take longer.") },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = {
                confirmReset = false
                val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val requested = runCatching {
                    manager.sendExtraCommand(LocationManager.GPS_PROVIDER, "delete_aiding_data", null)
                }.getOrDefault(false)
                feedback = if (requested) "Reset requested. Receiver support varies." else "Receiver reset unavailable."
            }) { Text("Request Reset") }
        },
    )
}

private const val JSON_INDENT_SPACES = 2
private const val ANDROID_S_RAW_GNSS_API = 31
