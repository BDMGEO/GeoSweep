@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

// Compose uses PascalCase and inline dimensions for the gauge and responsive grid.
@file:Suppress("FunctionNaming", "MagicNumber")

package com.geoauto.app.ui.diagnostics

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.graphics.shapes.Morph
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.data.LocationState
import com.geoauto.app.data.LocationSessionState
import com.geoauto.app.location.GnssConstellation
import com.geoauto.app.location.GnssDiagnosticsMath
import com.geoauto.app.location.GnssDiagnosticsState
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.LocalCalmerMotion
import java.util.Locale

@Composable
private fun providerLabel(activeProvider: String?) = when (activeProvider?.lowercase(Locale.ROOT)) {
        "fused" -> "FUSED (Platform)"
        "gps" -> "GPS (GNSS)"
        "network" -> "Network (Platform)"
        null -> stringResource(R.string.gnss_provider_none)
        else -> activeProvider.uppercase(Locale.ROOT)
    }

@Composable
@Suppress("LongParameterList")
fun GnssDiagnosticsCard(
    state: GnssMonitorState,
    activeProvider: String?,
    accuracyMeters: Float?,
    modifier: Modifier = Modifier,
    diagnostics: GnssDiagnosticsState = GnssDiagnosticsState(),
    session: LocationSessionState = LocationSessionState(),
    fullTracking: Boolean = false,
    onTrackingChange: (Boolean) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val provider = providerLabel(activeProvider)
    Surface(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        color = scheme.surface, border = BorderStroke(1.dp, scheme.outline),
    ) {
        Column(
            Modifier.background(Brush.verticalGradient(
                listOf(scheme.primary.copy(alpha = .09f), scheme.surface), endY = 650f))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column {
                    Text("GEOSWEEP DIAGNOSTICS", color = scheme.primary, style = MaterialTheme.typography.labelSmall)
                    Text(stringResource(R.string.gnss_title), style = MaterialTheme.typography.titleMedium)
                }
                Surface(shape = RoundedCornerShape(50), color = scheme.surfaceContainerHigh) {
                    Text(provider, Modifier.padding(10.dp, 6.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state is GnssMonitorState.Active) {
                ActiveDashboard(state, accuracyMeters, diagnostics, session, fullTracking, onTrackingChange)
            } else {
                val message = when (state) {
                    GnssMonitorState.FinePermissionRequired -> R.string.gnss_fine_required
                    GnssMonitorState.HardwareUnavailable -> R.string.gnss_hardware_missing
                    GnssMonitorState.LocationDisabled -> R.string.gnss_location_disabled
                    GnssMonitorState.CallbackFailed -> R.string.gnss_callback_failed
                    else -> R.string.gnss_standby
                }
                Text(stringResource(message), style = MaterialTheme.typography.bodySmall)
                if (state == GnssMonitorState.FinePermissionRequired || state == GnssMonitorState.LocationDisabled) {
                    val precise = state == GnssMonitorState.FinePermissionRequired
                    TextButton(onClick = {
                        val intent = if (precise) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null))
                        else Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        runCatching { context.startActivity(intent) }
                    }) { Text(if (precise) "Enable Precise Location" else "Location Settings") }
                }
            }
        }
    }
}

@Composable
private fun MetricGrid(metrics: List<GnssMetric>) {
    BoxWithConstraints {
        val columns = when {
            maxWidth >= 680.dp * LocalDensity.current.fontScale -> 4
            maxWidth >= 250.dp * LocalDensity.current.fontScale.coerceAtMost(1.25f) -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            metrics.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { MetricPod(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun ScoreFormula(score: Int) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("LOCK SCORE FORMULA  ·  $score/100", style = MaterialTheme.typography.labelSmall)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("Precision" to 35, "C/N₀" to 30, "Geometry" to 20, "Diversity" to 15).forEach { (name, value) ->
                    Column(Modifier.padding(end = 6.dp)) {
                        Text(name, style = MaterialTheme.typography.bodySmall)
                        Text("$value%", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun ActiveDashboard(
    active: GnssMonitorState.Active,
    accuracy: Float?,
    diagnostics: GnssDiagnosticsState,
    session: LocationSessionState,
    fullTracking: Boolean,
    onTrackingChange: (Boolean) -> Unit,
) {
    val radius = accuracy?.takeIf { it.isFinite() && it >= 0f }
    val summary = remember(active.signals) { GnssDiagnosticsMath.summarizeSignals(active.signals) }
    val hdop = remember(active.signals) { GnssDiagnosticsMath.computeDop(active.signals)?.hdop }
    val live = session.location as? LocationState.Live
    val mock = live != null && session.locationTelemetry?.isMock == true
    val score = remember(active.signals, radius, hdop, mock) {
        GnssDiagnosticsMath.lockQualityScore(active.signals, hdop, radius, mock)
    }
    val signal = active.meanUsedCn0DbHz?.takeIf { it.isFinite() && it > 0 }
    val hasLock = summary.uniqueUsedSvs >= 4
    val environment = gnssEnvironment(mock, hasLock, live, hdop, signal)
    val title = lockTitle(hasLock, radius, mock, score)
    val guidance = positionGuidance(mock, hasLock, live, radius)
    LockHero(score, title, environment, guidance, mock || !hasLock)
    MetricGrid(gnssMetricValues(active, radius, signal, hdop, summary))
    Explainers(active, hasLock, radius)
    LensDeck(active, diagnostics, session)
    ScoreFormula(score)
    GnssActions(active, live, diagnostics, score, radius, hdop, fullTracking, onTrackingChange)
}


@Composable
private fun MetricPod(pod: GnssMetric, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(pod.label.uppercase(Locale.ROOT), style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant)
            Text(pod.value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            pod.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        }
    }
}

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
private fun LockHero(score: Int, title: String, condition: String, guidance: String, alert: Boolean) {
    val colors = GeoSweepThemeTokens.colors
    val scheme = MaterialTheme.colorScheme
    val calm = LocalCalmerMotion.current || !android.animation.ValueAnimator.areAnimatorsEnabled()
    val progress by animateFloatAsState(score / 100f,
        if (calm) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Lock score")
    val accent = when {
        alert -> scheme.error
        score >= 85 -> colors.statusLive
        else -> colors.statusWarn
    }
    val degraded = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Diamond) }
    val precision = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.SoftBurst) }
    val shapePhase by animateFloatAsState(
        when { alert || score < 50 -> -1f; score >= 85 -> 1f; else -> 0f },
        if (calm) snap() else MaterialTheme.motionScheme.defaultSpatialSpec(), label = "Lock shape",
    )
    Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainerHigh) {
        FlowRow(Modifier.fillMaxWidth().padding(14.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(88.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.65f))
                .align(Alignment.CenterVertically).clearAndSetSemantics {
                    contentDescription = "Lock score $score out of 100" },
                contentAlignment = Alignment.Center) {
                Spacer(Modifier.fillMaxSize(.87f).drawWithCache {
                    val path = Path()
                    onDrawBehind {
                        path.rewind()
                        val shape = if (shapePhase < 0f) degraded else precision
                        var first = true
                        shape.forEachCubic(kotlin.math.abs(shapePhase).coerceAtMost(1f)) { curve ->
                            if (first) path.moveTo(curve.anchor0X * size.width, curve.anchor0Y * size.height)
                            first = false
                            path.cubicTo(
                                curve.control0X * size.width, curve.control0Y * size.height,
                                curve.control1X * size.width, curve.control1Y * size.height,
                                curve.anchor1X * size.width, curve.anchor1Y * size.height,
                            )
                        }
                        path.close()
                        drawPath(path, accent.copy(alpha = .10f))
                    }
                })
                CircularWavyProgressIndicator(
                    progress = { progress }, modifier = Modifier.fillMaxSize(),
                    color = if (alert) accent else scheme.primary,
                    trackColor = scheme.onSurfaceVariant.copy(alpha = .28f),
                    amplitude = { if (calm || score >= 85) 0f else .55f }, waveSpeed = if (calm) 0.dp else 8.dp,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$score", style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text("/ 100", style = MaterialTheme.typography.labelSmall)
                }
            }
            Column(Modifier.widthIn(min = 144.dp).weight(1f).align(Alignment.CenterVertically),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(condition,
                    Modifier.background(accent.copy(alpha = .07f), RoundedCornerShape(10.dp)).padding(6.dp, 2.dp),
                    color = accent, style = MaterialTheme.typography.labelMedium)
                Text(guidance, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Explainers(active: GnssMonitorState.Active, locked: Boolean, accuracy: Float?) {
    val explanations = buildMap {
        active.constellations.firstOrNull {
            it.constellation == GnssConstellation.BEIDOU && it.usedInFixCount == 0 }?.let {
            put("Why 0/${it.visibleCount} BeiDou?",
                "The receiver sees BeiDou signals but left them out of this fix. " +
                    "Signal quality, firmware, or regional policies may affect selection. " +
                    "Android does not report the reason.")
        }
        if (active.ttffMillis == null && locked) put("TTFF & Lock",
            "The receiver already has a lock. Android reports time to first fix " +
                "once per acquisition, so a late listener can miss it.")
        if (active.constellations.any { it.constellation == GnssConstellation.SBAS }) put("SBAS / WAAS",
            "SBAS satellites broadcast corrections. The used flag describes ranging and cannot tell us " +
                "whether the receiver applied corrections.")
        if (accuracy != null) put("68% vs 95%",
            "Android estimates a 68% horizontal radius. The 95% estimate assumes " +
                "symmetric Gaussian errors. Reflections can increase the actual error.")
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    if (explanations.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        explanations.keys.forEach { label ->
            FilterChip(selected = label == selected, onClick = { selected = label.takeUnless { it == selected } },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) })
        }
    }
    explanations[selected]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
@Suppress("CyclomaticComplexMethod")
private fun LensDeck(
    active: GnssMonitorState.Active, diagnostics: GnssDiagnosticsState, session: LocationSessionState) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf("Overview", "Skyplot", "Spectrum", "Lab")
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() >= 600.dp }
    @Composable fun Lens(index: Int) {
        when (index) {
            0 -> GnssOverviewLens(active)
            1 -> GnssSkyplotLens(active, session.fusedHeadingDegrees.takeIf { session.location is LocationState.Live },
                diagnostics.measurement?.multipathSatellites.orEmpty())
            2 -> GnssSpectrumLens(active)
            3 -> {
                val live = session.location as? LocationState.Live
                if (live != null) {
                    Text("Heading · ${session.headingSource} · ${session.fusedHeadingDegrees.fixed()}°",
                        style = MaterialTheme.typography.labelMedium)
                }
                val lab = if (live != null && session.locationTelemetry?.isMock == true) {
                    diagnostics.copy(integrity = diagnostics.integrity.copy(alerts = emptyList(),
                        alertsSuppressedForMock = true))
                } else diagnostics
                GnssLabLens(active, lab, live, locationTelemetry = session.locationTelemetry)
            }
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(0..1, 2..3).forEach { indices ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    indices.forEach {
                        Text(labels[it], style = MaterialTheme.typography.titleMedium)
                        Lens(it)
                    }
                }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            labels.forEachIndexed { index, label ->
                ToggleButton(
                    checked = selected == index, onCheckedChange = { selected = index },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        3 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    contentPadding = PaddingValues(horizontal = 9.dp),
                ) { Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium) }
            }
        }
        Lens(selected)
    }
}
