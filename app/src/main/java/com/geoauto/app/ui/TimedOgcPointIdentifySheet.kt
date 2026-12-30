package com.geoauto.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.DefaultEndpoints
import com.geoauto.app.data.EdrResult
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.networking.SharedOkHttpFactory
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.ui.identify.OgcPointIdentifySheet
import com.geoauto.app.ui.identify.PointIdentifyUiState
import kotlinx.coroutines.delay
import java.net.URI
import java.time.Instant

@Composable
internal fun TimedOgcPointIdentifySheet(
    targetLat: Double,
    targetLon: Double,
    isIdentifying: Boolean,
    stateIdentifyRequestId: Long,
    identifyRequestId: Long,
    identifyAttribution: String?,
    edrBaseUrl: String,
    lastEdrResult: EdrResult?,
    lastIdentifyCoverage: CoverageJson?,
    lastIdentifySummary: String,
    unitSystem: MeasurementSystem,
    onSelectUnitSystem: (MeasurementSystem) -> Unit,
    onRetry: () -> Unit,
    onSwitchServer: () -> Unit,
    onDismiss: () -> Unit,
) {
    var identifyClock by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            identifyClock = Instant.now()
            delay(1_000L)
        }
    }
    val hostLabel = remember(identifyAttribution, edrBaseUrl) {
        identifyAttribution
            ?: runCatching { URI(edrBaseUrl).host }.getOrNull()
                ?.takeIf {
                    it.isNotBlank() &&
                        !it.equals("api.weather.gc.ca", ignoreCase = true) &&
                        !it.equals(DefaultEndpoints.NOAA_NWS_HOST, ignoreCase = true) &&
                        !it.equals(DefaultEndpoints.OPEN_METEO_HOST, ignoreCase = true)
                }
            ?: "NOAA / NWS & Open-Meteo"
    }
    val identifyUiState = remember(
        targetLat,
        targetLon,
        isIdentifying,
        stateIdentifyRequestId,
        identifyRequestId,
        identifyClock,
        lastEdrResult,
        lastIdentifyCoverage,
        lastIdentifySummary,
        hostLabel,
        unitSystem,
    ) {
        if (stateIdentifyRequestId != identifyRequestId) {
            PointIdentifyUiState.Error(
                crs84Point = OgcCoordinateFormatter.formatCrs84Point(targetLon, targetLat),
                message = "Identify changed on another surface. Tap Retry to query this point."
            )
        } else EdrTelemetryMapper.map(
            lat = targetLat,
            lon = targetLon,
            isLoading = isIdentifying,
            edrResult = lastEdrResult,
            coverage = lastIdentifyCoverage,
            fallbackSummary = lastIdentifySummary,
            attribution = hostLabel,
            unitSystem = unitSystem,
            now = identifyClock,
            serverClockOffsetMs = SharedOkHttpFactory.serverClockOffsetMs(),
        )
    }

    OgcPointIdentifySheet(
        state = identifyUiState,
        unitSystem = unitSystem,
        onSelectUnitSystem = onSelectUnitSystem,
        onRetry = onRetry,
        onSwitchServer = onSwitchServer,
        onDismiss = onDismiss,
    )
}
