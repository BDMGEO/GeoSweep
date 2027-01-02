package com.geoauto.app.ui.diagnostics

import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.dp
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssSignal
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.NightBgCanvas

@Composable
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod", "MaxLineLength", "MagicNumber")
internal fun GnssSpectrumLens(active: GnssMonitorState.Active, modifier: Modifier = Modifier) {
    val tracks = remember(active.signals) {
        active.signals.filter { it.cn0DbHz.isFinite() && it.cn0DbHz > 0 }.sortedByDescending { it.cn0DbHz }
    }
    var pinned by remember { mutableStateOf<Triple<String, Int, Float?>?>(null) }
    fun GnssSignal.key() = Triple(constellation, svid, carrierHz)
    val dark = GeoSweepThemeTokens.colors.bgCanvas == NightBgCanvas
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Signal Strength · dB-Hz", style = MaterialTheme.typography.titleSmall)
        if (tracks.isEmpty()) {
            Text("Waiting for signal measurements.", style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        val strongest = tracks.first()
        val summary = "${tracks.size} channels ranked by strength. Strongest is ${strongest.constellation} " +
            "${strongest.svid} at ${strongest.cn0DbHz.toInt()} dB-Hz."
        Canvas(
            Modifier.fillMaxWidth().height(196.dp)
                .semantics {
                    contentDescription = summary
                    customActions = listOf(
                        CustomAccessibilityAction("Inspect strongest signal") { pinned = strongest.key(); true },
                        CustomAccessibilityAction("Inspect next channel") {
                            val index = tracks.indexOfFirst { it.key() == pinned }
                            pinned = tracks[(index + 1) % tracks.size].key()
                            true
                        },
                    )
                }
                .pointerInput(tracks) {
                    detectTapGestures { tap ->
                        val index = (tap.x / size.width * tracks.size).toInt().coerceIn(tracks.indices)
                        pinned = tracks[index].key()
                    }
                },
        ) {
            val step = size.width / tracks.size
            val width = step * .78f
            fun y(db: Float) = size.height * (1f - db.coerceIn(0f, 55f) / 55f)
            val dashed = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx()))
            tracks.forEachIndexed { index, track ->
                val x = step * (index + .5f)
                val top = y(track.cn0DbHz)
                val secondary = (track.carrierHz ?: Float.MAX_VALUE) < 1.4e9f
                drawRect(
                    constellationColor(track.constellation, dark),
                    Offset(x - width / 2, top), Size(width, size.height - top),
                    alpha = if (track.used) 1f else .55f,
                    style = if (secondary) Stroke(minOf(width / 3, 1.5.dp.toPx())) else Fill,
                )
                track.basebandDbHz?.takeIf { it.isFinite() && it > 0 }?.let {
                    drawLine(scheme.onSurface, Offset(x - width / 2, y(it)), Offset(x + width / 2, y(it)), 2.dp.toPx())
                }
                if (track.key() == pinned) {
                    drawLine(scheme.onSurface, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                }
            }
            for (level in listOf(40f, 30f, 25f)) {
                drawLine(scheme.onSurface.copy(alpha = .65f), Offset(0f, y(level)), Offset(size.width, y(level)),
                    1.dp.toPx(), pathEffect = dashed)
            }
        }
        Text("Dashed lines from top to bottom · 40, 30, and 25 dB-Hz", style = MaterialTheme.typography.labelSmall)
        Text("Outline · secondary band    Tick · baseband    Dim · tracking only",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        SignalDetail(tracks.firstOrNull { it.key() == pinned } ?: strongest)
    }
}
