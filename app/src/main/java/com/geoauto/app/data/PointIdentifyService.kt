package com.geoauto.app.data

import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.data.network.OgcCredentialProvider
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.URI
import com.geoauto.app.catalog.CatalogEdrEndpoint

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
        catalogEndpoint: CatalogEdrEndpoint? = null,
    ): ResolvedPlan {
        val normalizedBase = edrBaseUrl.trim().trimEnd('/')
        val configuredCollectionUrl = when {
            normalizedBase.isNotEmpty() && EdrEndpointResolverAndFallback.isLegacyBrokenDefault(normalizedBase) -> normalizedBase
            normalizedBase.equals(
                EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL,
                ignoreCase = true,
            ) -> EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL
            else -> "$normalizedBase/collections/${edrCollectionId.trim()}"
        }
        val collectionUrl = catalogEndpoint?.baseCollectionUrl?.trim()?.trimEnd('/') ?: configuredCollectionUrl
        val plan = EdrEndpointResolverAndFallback.resolvePlan(
            configuredCollectionUrl = collectionUrl,
            lon = point.longitude,
            lat = point.latitude,
            spatialExtent = catalogEndpoint?.spatialExtent,
        )
        val initialAttribution = when (plan.strategy) {
            EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR ->
                catalogEndpoint?.attribution?.takeIf { it.isNotBlank() }
                    ?: runCatching { URI(edrBaseUrl).host }.getOrNull() ?: edrBaseUrl
            EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_ONLY -> null
            EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION -> null
        }
        val (effectiveBaseUrl, effectiveCollectionId) = if (catalogEndpoint != null &&
            plan.strategy == EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR) {
            splitCollectionUrl(collectionUrl, edrCollectionId)
        } else edrBaseUrl to edrCollectionId
        return ResolvedPlan(point, effectiveBaseUrl, effectiveCollectionId, plan, initialAttribution)
    }

    private fun splitCollectionUrl(collectionUrl: String, fallbackId: String): Pair<String, String> {
        val parsed = collectionUrl.toHttpUrlOrNull()
        val segments = parsed?.pathSegments.orEmpty()
        val collectionsIndex = segments.indexOfLast { it.equals("collections", ignoreCase = true) }
        return if (parsed != null && collectionsIndex >= 0 && collectionsIndex == segments.lastIndex - 1) {
            val collectionId = segments.last()
            val base = parsed.newBuilder().encodedPath(
                "/" + segments.take(collectionsIndex).joinToString("/"),
            ).query(null).fragment(null).build().toString().trimEnd('/')
            base to collectionId
        } else {
            collectionUrl to fallbackId
        }
    }

    suspend fun identify(resolved: ResolvedPlan, requestId: Long = 0L): IdentifyState {
        val lat = resolved.point.latitude
        val lon = resolved.point.longitude
        val (result, attribution) = try {
            when (resolved.plan.strategy) {
                EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_ONLY -> {
                    val response = NwsPointTelemetryClient(httpClient = httpClient)
                        .queryPoint(lon = lon, lat = lat)
                    response.result to response.attribution
                }
                EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION ->
                    EdrResult.UpstreamError(
                        httpCode = java.net.HttpURLConnection.HTTP_NOT_FOUND,
                        message = "No supported Identify source covers this point. " +
                            "Add a custom OGC API - EDR server in Map Layers.",
                        retryable = false,
                    ) to null
                EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR -> {
                    val parsedBase = resolved.edrBaseUrl.toHttpUrlOrNull()
                    if (parsedBase == null || !parsedBase.isHttps ||
                        parsedBase.username.isNotEmpty() || parsedBase.password.isNotEmpty() ||
                        parsedBase.query != null || parsedBase.fragment != null) {
                        EdrResult.UpstreamError(
                            httpCode = 0,
                            message = "Custom OGC API - EDR endpoints must use HTTPS.",
                            retryable = false,
                        ) to resolved.initialAttribution
                    } else {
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
