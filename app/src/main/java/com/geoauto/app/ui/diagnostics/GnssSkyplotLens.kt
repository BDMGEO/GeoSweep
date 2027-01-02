package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.geoauto.app.location.GnssDiagnosticsMath
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private const val ZENITH_DEGREES = 90f
private const val HERTZ_PER_MHZ = 1_000_000.0

private fun GnssSignal.point(center: Offset, radius: Float, heading: Float): Offset {
    val angle = Math.toRadians((azimuthDeg - heading).toDouble())
    val r = radius * (ZENITH_DEGREES - elevationDeg) / ZENITH_DEGREES
    return center + Offset(sin(angle).toFloat() * r, -cos(angle).toFloat() * r)
}

@Composable
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod", "MaxLineLength", "MagicNumber")
internal fun GnssSkyplotLens(
    active: GnssMonitorState.Active,
    heading: Float?,
    reflections: Set<Pair<String, Int>>,
) {
    val tracks = remember(active.signals) {
        active.signals.filter { it.elevationDeg in 0f..90f && it.azimuthDeg in 0f..360f &&
            (it.elevationDeg > 0 || it.azimuthDeg > 0 && it.constellation != "SBAS") }
            .groupBy { it.constellation to it.svid }
    }
    val positioned = remember(tracks) {
        tracks.values.map { group -> group.maxWith(compareBy<GnssSignal> { it.used }.thenBy { it.cn0DbHz }) }
    }
    var selected by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var rotate by rememberSaveable { mutableStateOf(false) }
    var details by remember { mutableStateOf<String?>(null) }
    val rotation = if (rotate) heading ?: 0f else 0f
    val scheme = MaterialTheme.colorScheme
    val dark = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas
    val caution = GeoSweepThemeTokens.colors.statusWarn
    val dop = remember(active.signals) { GnssDiagnosticsMath.computeDop(active.signals) }
    val geometry = dop?.let { String.format(Locale.ROOT, "HDOP %.2f · VDOP %.2f · PDOP %.2f · GDOP %.2f",
        it.hdop, it.vdop, it.pdop, it.gdop) } ?: "Geometry needs four distinct satellites with usable positions."
    val summary = "${positioned.size} positioned satellites, ${positioned.count { it.used }} used."
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (heading != null) FilterChip(rotate, { rotate = !rotate }, label = { Text("Heading Up") })
        if (positioned.isEmpty()) {
            Text("Waiting for satellite positions.")
            return@Column
        }
        fun select(point: Offset, side: Float) {
            val center = Offset(side / 2, side / 2)
            selected = positioned.minByOrNull { (it.point(center, side * .42f, rotation) - point).getDistance() }
                ?.let { it.constellation to it.svid }
        }
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .semantics {
                contentDescription = "Polar skyplot. $summary"
                customActions = listOf(
                    CustomAccessibilityAction("Inspect strongest satellite") {
                        val best = positioned.maxBy { it.cn0DbHz }
                        selected = best.constellation to best.svid
                        true
                    },
                    CustomAccessibilityAction("Read constellation summary") {
                        details = positioned.groupingBy { it.constellation }.eachCount().entries.joinToString { "${it.key} ${it.value}" }
                        true
                    },
                    CustomAccessibilityAction("Read DOP geometry") { details = geometry; true },
                )
            }
            .pointerInput(positioned, rotation) { detectTapGestures { select(it, size.width.toFloat()) } }
            .pointerInput(positioned, rotation) { detectDragGestures { change, _ -> select(change.position, size.width.toFloat()) } }
            .drawWithCache {
                val radius = size.minDimension * .42f
                val center = Offset(size.width / 2, size.height / 2)
                val dash = PathEffect.dashPathEffect(floatArrayOf(7f, 6f))
                val marker = Path()
                val grid = scheme.onSurfaceVariant.copy(alpha = .52f)
                val points = positioned.associateWith { it.point(center, radius, rotation) }
                onDrawBehind {
                    for (ring in 1..3) drawCircle(grid, radius * ring / 3, center,
                        style = Stroke(1.dp.toPx(), pathEffect = if (ring == 3) null else dash))
                    drawLine(grid, center - Offset(radius, 0f), center + Offset(radius, 0f))
                    drawLine(grid, center - Offset(0f, radius), center + Offset(0f, radius))
                    points.forEach { (sv, point) ->
                        val key = sv.constellation to sv.svid
                        val color = constellationColor(sv.constellation, dark)
                        val r = 5.dp.toPx()
                        val sides = when (sv.constellation) {
                            "GPS" -> 0
                            "GALILEO", "GLONASS" -> 4
                            "SBAS" -> 6
                            "QZSS", "NAVIC" -> 10
                            else -> 3
                        }
                        val style = if (sv.used) Fill else Stroke(1.6.dp.toPx())
                        if (sides == 0) drawCircle(color, r, point, style = style)
                        else {
                            marker.rewind()
                            repeat(sides) { i ->
                                val angle = (i + if (sv.constellation == "GLONASS") .5 else 0.0) * Math.PI * 2 / sides
                                val length = if (sides == 10 && i % 2 == 1) r * .45f else r * 1.2f
                                val x = point.x + sin(angle).toFloat() * length
                                val y = point.y - cos(angle).toFloat() * length
                                if (i == 0) marker.moveTo(x, y) else marker.lineTo(x, y)
                            }
                            marker.close()
                            drawPath(marker, color, style = style)
                        }
                        if (tracks[key].orEmpty().filter { it.used }.mapNotNull { it.bandLabel() }.distinct().size > 1) {
                            drawCircle(color, r * 1.65f, point, style = Stroke(1.dp.toPx()))
                        }
                        if (key in reflections) drawLine(caution, point + Offset(r, -r), point + Offset(2*r, -2*r), 2.dp.toPx())
                        if (key == selected) drawCircle(scheme.onSurface, r * 2.2f, point, style = Stroke(2.dp.toPx()))
                    }
                }
            }) {
            val labels = if (rotation == 0f) listOf("N", "E", "S", "W") else
                List(4) { "${(rotation.toInt() + 90 * it + 360) % 360}°" }
            listOf(Alignment.TopCenter, Alignment.CenterEnd, Alignment.BottomCenter, Alignment.CenterStart).forEachIndexed { i, align ->
                Text(labels[i], Modifier.align(align), style = MaterialTheme.typography.labelSmall)
            }
        }
        Text("Horizon to centre · 0°, 30°, 60°, 90°", style = MaterialTheme.typography.labelSmall)
        Text("Filled · in use    Hollow · visible    Ring · multiple bands    Tick · multipath",
            style = MaterialTheme.typography.bodySmall)
        Text(geometry, style = MaterialTheme.typography.labelMedium)
        details?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        selected?.let { key -> tracks[key]?.forEach { SignalDetail(it) } }
    }
}

@Composable
@Suppress("FunctionNaming")
internal fun SignalDetail(signal: GnssSignal) {
    val fields = listOfNotNull(
        "${signal.constellation} ${signal.svid}", signal.bandLabel(), signal.codeType,
        "${signal.azimuthDeg.toInt()}° az · ${signal.elevationDeg.toInt()}° el",
        String.format(Locale.ROOT, "%.1f dB-Hz", signal.cn0DbHz),
        signal.carrierHz?.let { String.format(Locale.ROOT, "%.2f MHz", it / HERTZ_PER_MHZ) },
        signal.basebandDbHz?.let { String.format(Locale.ROOT, "Baseband %.1f dB-Hz", it) },
        if (signal.used) "Used" else "Visible",
        if (signal.hasEphemeris) "Ephemeris" else "No ephemeris",
        if (signal.hasAlmanac) "Almanac" else "No almanac",
    )
    Text(fields.joinToString(" · "), Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
}
