package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.geoauto.app.location.GnssMonitorState
import com.geoauto.app.location.GnssDiagnosticsMath

@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("FunctionNaming", "LongMethod", "CyclomaticComplexMethod", "MaxLineLength", "MagicNumber")
fun GnssOverviewLens(active: GnssMonitorState.Active, modifier: Modifier = Modifier) {
    val rows = remember(active.signals) {
        active.signals.groupBy { it.constellation }.entries.sortedBy { row ->
            com.geoauto.app.location.GnssConstellation.entries.firstOrNull { it.name == row.key }?.ordinal ?: Int.MAX_VALUE
        }
    }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rows.isEmpty()) Text("Waiting for signal channels.", style = MaterialTheme.typography.bodySmall)
        rows.forEachIndexed { index, (constellation, tracks) ->
            val color = constellationColor(constellation)
            val satellites = tracks.groupBy { it.svid }.toSortedMap()
            val visible = satellites.size
            val used = satellites.values.count { sv -> sv.any { it.used } }
            val usedChannels = tracks.count { it.used }
            val isExpanded = constellation in expanded
            Surface(
                modifier = Modifier.fillMaxWidth().clickable {
                    expanded = if (isExpanded) expanded - constellation else expanded + constellation
                }.semantics {
                    contentDescription = "$constellation, $used of $visible unique satellites used, $usedChannels signal channels used. ${if (isExpanded) "Expanded" else "Collapsed"}. Activate to toggle satellite details."
                },
                shape = RoundedCornerShape(
                    topStart = if (index == 0) 20.dp else 6.dp,
                    topEnd = if (index == 0) 20.dp else 6.dp,
                    bottomStart = if (index == rows.lastIndex) 20.dp else 6.dp,
                    bottomEnd = if (index == rows.lastIndex) 20.dp else 6.dp,
                ),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(markerFor(constellation), color = color, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics {
                            contentDescription = "$constellation marker"
                        })
                        Text(com.geoauto.app.location.GnssConstellation.entries.firstOrNull { it.name == constellation }?.label ?: constellation, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        tracks.mapNotNull { it.bandLabel() }.distinct().sorted().takeIf { it.isNotEmpty() }
                            ?.let { BandBadge(it.joinToString("+")) }
                        Text("$used / $visible SV", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                        Text("· $usedChannels / ${tracks.size} signals", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (constellation == "SBAS") {
                            val systems = tracks.map { GnssDiagnosticsMath.classifySbasPrn(it.svid).label }.distinct().joinToString(" / ")
                            BandBadge("$systems · GEO")
                        } else if (constellation == "BEIDOU" && used == 0 && visible > 0) {
                            BandBadge("Possible filtering")
                        }
                    }
                    UsageFractionBar(usedChannels.toFloat() / tracks.size, color)
                    if (isExpanded) {
                        satellites.forEach { (svid, channels) ->
                            val usedThis = channels.any { it.used }
                            val cn0 = channels.maxOfOrNull { it.cn0DbHz } ?: 0f
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("SV $svid", style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace))
                                Text(if (usedThis) "USED" else "VISIBLE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${cn0.toInt()} dB-Hz", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                                channels.mapNotNull { it.bandLabel() }.distinct().forEach { BandBadge(it) }
                                if (channels.none { it.hasEphemeris }) BandBadge("No ephemeris")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("FunctionNaming")
private fun UsageFractionBar(fraction: Float, color: androidx.compose.ui.graphics.Color) {
    val bar = Modifier.height(6.dp).clip(RoundedCornerShape(3.dp))
    val used = fraction.coerceIn(0f, 1f)
    val percent = (used * PERCENT_SCALE).toInt()
    Box(bar.fillMaxWidth().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .24f))) {
        Box(
            bar.fillMaxWidth(used).background(color)
                .semantics { contentDescription = "$percent percent of signal channels used in fix" },
        )
    }
}

private const val PERCENT_SCALE = 100

@Composable
@Suppress("FunctionNaming")
private fun BandBadge(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = androidx.compose.foundation.shape.CircleShape) {
        Text(text, Modifier.padding(horizontal = 7.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
    }
}

private fun markerFor(constellation: String) = when (constellation.uppercase()) {
    "GPS" -> "●"
    "GALILEO" -> "◆"
    "GLONASS" -> "■"
    "BEIDOU" -> "▲"
    "SBAS" -> "⬡"
    "QZSS", "NAVIC", "IRNSS" -> "★"
    else -> "○"
}
