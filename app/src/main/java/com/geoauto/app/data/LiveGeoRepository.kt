package com.geoauto.app.data

import com.geoauto.app.geo.GeoPoint
import com.geoauto.app.catalog.CatalogEdrEndpoint
import android.content.Context
import com.geoauto.app.data.network.NoOgcCredentialProvider
import com.geoauto.app.data.network.OgcCredentialProvider
import com.geoauto.app.offline.MapLayerConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-level facade combining [LocationSessionManager], [OgcConfigStore], and an optional
 * [PointIdentifyService] into a single [LiveGeoState] stream for callers that have not yet
 * moved to the narrow component interfaces directly.
 */
object LiveGeoRepository {
    private val exceptionHandler = CoroutineExceptionHandler { _, error ->
        runCatching {
            android.util.Log.w(
                "LiveGeoRepository",
                "Uncaught coroutine failure (${error::class.java.simpleName})",
                error,
            )
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
    private val lock = Any()
    private val identifyRequestId = AtomicLong()

    @Volatile
    private var locationSessionRef: LocationSessionManager = LocationSessionManager()

    @Volatile
    private var configStoreRef: OgcConfigStore = OgcConfigStore()

    @Volatile
    private var identifyServiceRef: PointIdentifyService? = null

    private var stateBindingJob: Job? = null
    private var identifyJob: Job? = null
    @Volatile
    private var activeCatalogEdrEndpoint: CatalogEdrEndpoint? = null
    private val identifyState = MutableStateFlow<IdentifyState>(IdentifyState.Idle())

    private val _state = MutableStateFlow(LiveGeoState())
    val state: StateFlow<LiveGeoState> = _state.asStateFlow()

    val locationSession: LocationSessionManager
        get() = locationSessionRef

    val configStore: OgcConfigStore
        get() = configStoreRef

    val identifyService: PointIdentifyService?
        get() = identifyServiceRef

    init {
        rebindStateFlow()
    }

    /**
     * Attaches the container-owned components so [LiveGeoRepository] projects their live state
     * without reaching back into `AppServicesContainer`.
     */
    fun attach(
        locationSession: LocationSessionManager,
        configStore: OgcConfigStore,
        identifyService: PointIdentifyService,
    ) {
        synchronized(lock) {
            locationSessionRef = locationSession
            configStoreRef = configStore
            identifyServiceRef = identifyService
            rebindStateFlow()
        }
    }

    private fun rebindStateFlow() {
        stateBindingJob?.cancel()
        val loc = locationSessionRef
        val cfg = configStoreRef
        _state.value = combineSnapshot(loc.state.value, cfg.state.value, identifyState.value)
        stateBindingJob = scope.launch {
            combine(loc.state, cfg.state, identifyState) { location, config, identify ->
                combineSnapshot(location, config, identify)
            }.collect { combined ->
                _state.value = combined
            }
        }
    }

    private fun combineSnapshot(
        location: LocationSessionState,
        config: OgcConfig,
        identify: IdentifyState,
    ): LiveGeoState = LiveGeoState(
        location = location.location,
        identify = identify,
        fusedHeadingDegrees = location.fusedHeadingDegrees,
        headingSource = location.headingSource,
        ogcTileTemplateUrl = config.ogcTileTemplateUrl,
        ogcBaseUrl = config.ogcBaseUrl,
        ogcLayers = config.ogcLayers,
        edrBaseUrl = config.edrBaseUrl,
        edrCollectionId = config.edrCollectionId,
    )

    private fun syncSnapshot() {
        _state.value = combineSnapshot(
            locationSessionRef.state.value,
            configStoreRef.state.value,
            identifyState.value,
        )
    }

    fun initializePersistence(context: Context) {
        locationSessionRef.initializePersistence(context)
        syncSnapshot()
    }

    internal fun initializePersistence(store: LastKnownLocationStore) {
        locationSessionRef.initializePersistence(store)
        syncSnapshot()
    }

    fun acquireLocationUpdates(context: Context, consumer: Any): Boolean =
        locationSessionRef.acquireLocationUpdates(context, consumer)

    fun releaseLocationUpdates(consumer: Any) {
        locationSessionRef.releaseLocationUpdates(consumer)
        syncSnapshot()
    }

    fun startLocationUpdates(context: Context) {
        locationSessionRef.startLocationUpdates(context)
    }

    fun stopLocationUpdates() {
        locationSessionRef.stopLocationUpdates()
        syncSnapshot()
    }

    internal fun hasLocationPermission(context: Context): Boolean =
        com.geoauto.app.data.hasLocationPermission(context)

    fun clearLastKnownLocation() {
        locationSessionRef.clearLastKnownLocation()
        syncSnapshot()
    }

    internal fun processFixForState(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Float? = null,
        speedMps: Float = 0f,
        elapsedRealtimeMs: Long = 0L,
    ) {
        locationSessionRef.processFixForState(
            latitude = latitude,
            longitude = longitude,
            bearingDegrees = bearingDegrees,
            speedMps = speedMps,
            elapsedRealtimeMs = elapsedRealtimeMs,
        )
        _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
    }

    internal fun seedLocationForTests(latitude: Double, longitude: Double): Boolean {
        val seeded = locationSessionRef.seedLocationForTests(latitude, longitude)
        _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
        return seeded
    }

    internal fun markLocationStale() {
        locationSessionRef.markLocationStale()
        _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
    }

    internal fun resetForTests() {
        synchronized(lock) {
            identifyJob?.cancel()
            identifyJob = null
            locationSessionRef.resetForTests()
            configStoreRef.reset()
            identifyState.value = IdentifyState.Idle()
            activeCatalogEdrEndpoint = null
            _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
        }
    }

    fun identifyExplicitlyAt(lon: Double, lat: Double) {
        identifyAt(lon, lat)
    }

    fun identifyAt(lon: Double, lat: Double): Long = identifyAt(GeoPoint(lat, lon))

    internal fun selectedEdrPreset(baseUrl: String, collectionId: String) = synchronized(lock) {
        activeCatalogEdrEndpoint?.takeIf { it.baseCollectionUrl == baseUrl && it.id == collectionId }
    }

    fun identifyAt(point: GeoPoint): Long = synchronized(lock) {
        val config = configStoreRef.state.value
        identifyAt(point, selectedEdrPreset(config.edrBaseUrl, config.edrCollectionId))
    }

    private fun identifyAt(point: GeoPoint, catalogEndpoint: CatalogEdrEndpoint?): Long = synchronized(lock) {
        val config = configStoreRef.state.value
        val requestId = identifyRequestId.incrementAndGet()
        val service = identifyServiceRef ?: PointIdentifyService(
            httpClient = OkHttpClient(),
            credentialProvider = NoOgcCredentialProvider,
        )
        val resolved = service.resolvePlan(
            edrBaseUrl = config.edrBaseUrl,
            edrCollectionId = config.edrCollectionId,
            point = point,
            catalogEndpoint = catalogEndpoint,
        )
        // Publish the in-flight state synchronously so the UI never treats the previous
        // result as the answer for this new point while the request is being launched.
        val loading = IdentifyState.Loading(
            requestId = requestId,
            attribution = resolved.initialAttribution,
            summary = String.format(Locale.US, "Querying OGC API - EDR @ %.4f, %.4f...", point.latitude, point.longitude),
        )
        identifyState.value = loading
        _state.update { it.copy(identify = loading) }

        val previousJob = identifyJob.also { identifyJob = null }
        previousJob?.cancel()
        val launched = scope.launch {
            val outcome = service.identify(resolved, requestId)
            if (identifyRequestId.get() == requestId) {
                identifyState.value = outcome
                _state.update { state ->
                    if (state.identifyRequestId == requestId) state.copy(identify = outcome) else state
                }
            }
        }
        launched.invokeOnCompletion { cause ->
            if (shouldClearIdentifyingOnFailure(cause, requestId, identifyRequestId.get())) {
                val failed = IdentifyState.Failed(
                    requestId = requestId,
                    attribution = resolved.initialAttribution,
                    summary = "EDR Error: ${cause?.message ?: "Identify request failed"}",
                    result = null,
                )
                identifyState.value = failed
                _state.update { state ->
                    val currentIdentify = state.identify
                    if (currentIdentify is IdentifyState.Loading && currentIdentify.requestId == requestId) {
                        state.copy(identify = failed)
                    } else {
                        state
                    }
                }
            }
        }
        if (identifyRequestId.get() == requestId) {
            identifyJob = launched
        } else {
            launched.cancel()
        }
        requestId
    }

    fun identifyCurrentPosition() {
        val current = locationSessionRef.state.value
        identifyAt(current.longitude, current.latitude)
    }

    fun configureEdrEndpoint(
        baseUrl: String,
        collectionId: String,
        catalogEndpoint: CatalogEdrEndpoint? = null,
    ) {
        synchronized(lock) { activeCatalogEdrEndpoint = catalogEndpoint }
        configStoreRef.configureEdrEndpoint(baseUrl, collectionId)
        _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
    }

    fun configureOgcLayers(endpoint: String, layers: List<MapLayerConfig>) {
        configStoreRef.configureOgcLayers(endpoint, layers)
        _state.value = combineSnapshot(locationSessionRef.state.value, configStoreRef.state.value, identifyState.value)
    }
}
