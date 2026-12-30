package com.geoauto.app.data

import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.net.URI

/**
 * Stateless point-identify executor returning an [IdentifyState] directly to its caller.
 * Each surface (phone UI, car head unit) owns its own request lifecycle so concurrent
 * identifies never cancel or overwrite one another.
 */
class PointIdentifyService(
    private val httpClient: OkHttpClient,
    private val credentialProvider: OgcCredentialProvider,
) {
    data class ResolvedPlan(
        val point: GeoPoint,
        val edrBaseUrl: String,
        val edrCollectionId: String,
        val plan: EdrEndpointResolverAndFallback.ResolvedIdentifyPlan,
        val initialAttribution: String?,
    )

    fun resolvePlan(
        edrBaseUrl: String,
        edrCollectionId: String,
        point: GeoPoint,
    ): ResolvedPlan {
        val configuredCollectionUrl = if (
            edrBaseUrl.trimEnd('/').equals(
                EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                ignoreCase = true,
            )
        ) {
            EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL
        } else {
            "${edrBaseUrl.trimEnd('/')}/collections/${edrCollectionId.trim()}"
        }
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = configuredCollectionUrl,
            lon = point.longitude,
            lat = point.latitude,
        )
        val initialAttribution = when (plan.strategy) {
            EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR ->
                runCatching { URI(edrBaseUrl).host }.getOrNull() ?: edrBaseUrl
            EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE -> null
            EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT ->
                NwsPointTelemetryClient.GEO_EDR_BRIDGE_ATTRIBUTION
        }
        return ResolvedPlan(point, edrBaseUrl, edrCollectionId, plan, initialAttribution)
    }

    suspend fun identify(resolved: ResolvedPlan, requestId: Long = 0L): IdentifyState {
        val lat = resolved.point.latitude
        val lon = resolved.point.longitude
        val (result, attribution) = try {
            when (resolved.plan.strategy) {
                EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_EDR_BRIDGE -> {
                    val response = NwsPointTelemetryClient(httpClient = httpClient)
                        .queryPoint(lon = lon, lat = lat)
                    response.result to response.attribution
                }
                EdrEndpointResolverAndFallback.IdentifyStrategy.GLOBAL_EDR_BRIDGE_DIRECT -> {
                    val client = OgcEdrClient(
                        httpClient = httpClient,
                        baseUrl = DEFAULT_EDR_BASE_URL,
                        credentialProvider = NoOgcCredentialProvider,
                    )
                    val edrResult = client.queryPositionResult(
                        collectionId = DEFAULT_EDR_COLLECTION_ID,
                        lon = lon,
                        lat = lat,
                    )
                    edrResult to NwsPointTelemetryClient.GEO_EDR_BRIDGE_ATTRIBUTION
                }
                EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR -> {
                    val client = OgcEdrClient(
                        httpClient = httpClient,
                        baseUrl = resolved.edrBaseUrl,
                        credentialProvider = credentialProvider,
                    )
                    val edrResult = client.queryPositionResult(
                        collectionId = resolved.edrCollectionId,
                        lon = lon,
                        lat = lat,
                    )
                    edrResult to resolved.initialAttribution
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            EdrResult.UpstreamError(
                httpCode = 0,
                message = error.message ?: "Identify request failed",
                retryable = true,
            ) to resolved.initialAttribution
        }

        return mapResultToIdentifyState(
            requestId = requestId,
            attribution = attribution,
            result = result,
        )
    }

    companion object {
        fun mapResultToIdentifyState(
            requestId: Long,
            attribution: String?,
            result: EdrResult,
        ): IdentifyState = when (result) {
            is EdrResult.Success -> IdentifyState.Succeeded(
                requestId = requestId,
                attribution = attribution,
                summary = result.summary,
                coverage = result.coverage,
                result = result,
            )
            is EdrResult.RateLimited -> IdentifyState.RateLimited(
                requestId = requestId,
                attribution = attribution,
                summary = "Rate limited (${result.retryAfterSeconds}s): ${result.message}",
                result = result,
            )
            is EdrResult.UpstreamError -> {
                val mapped = EdrEndpointResolverAndFallback.mapHttpFailure(result.httpCode)
                val calmMessage = when (mapped) {
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.OutOfCoverage ->
                        "${mapped.message} ${mapped.suggestedAction}"
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError ->
                        mapped.userMessage
                    is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.Success ->
                        result.message
                }
                IdentifyState.Failed(
                    requestId = requestId,
                    attribution = attribution,
                    summary = if (result.httpCode > 0) calmMessage else "EDR Error: ${result.message}",
                    result = result,
                )
            }
            is EdrResult.Offline -> IdentifyState.Offline(
                requestId = requestId,
                attribution = attribution,
                summary = "Offline: ${result.message}",
                result = result,
            )
        }
    }
}
