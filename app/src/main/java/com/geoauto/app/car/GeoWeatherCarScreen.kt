package com.geoauto.app.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapController
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.core.graphics.drawable.IconCompat
import com.geoauto.app.R

/**
 * Primary Android Auto weather radar screen using `MapWithContentTemplate` (Car API Level 7+).
 *
 * Designed for Passive Coexistence: never claims NavigationManager ownership and never emits
 * fake RoutingInfo/Step cards, allowing Google Maps or Waze to run uninterrupted in Coolwalk.
 */
class GeoWeatherCarScreen(
    carContext: CarContext,
    private val onRecenter: () -> Unit,
    private val onToggleRangeRings: () -> Unit,
    private val onIdentify: () -> Unit,
    private val onOpenLayers: () -> Unit,
    private val onTogglePlayback: () -> Unit,
    private val onZoomIn: () -> Unit,
    private val onZoomOut: () -> Unit,
) : Screen(carContext) {

    var isMoving: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var locationUnavailable: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var isPlaying: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    override fun onGetTemplate(): Template {
        val playbackAction = Action.Builder()
            .setTitle(
                when {
                    isMoving -> carContext.getString(R.string.auto_action_static)
                    isPlaying -> carContext.getString(R.string.auto_action_pause)
                    else -> carContext.getString(R.string.auto_action_play)
                }
            )
            .setOnClickListener {
                if (isMoving) {
                    CarToast.makeText(
                        carContext,
                        carContext.getString(R.string.auto_playback_paused_driving),
                        CarToast.LENGTH_SHORT,
                    ).show()
                } else {
                    onTogglePlayback()
                }
            }
            .build()

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.auto_action_recenter))
                    .setOnClickListener { onRecenter() }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.auto_action_rings))
                    .setOnClickListener { onToggleRangeRings() }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.auto_action_identify))
                    .setOnClickListener { onIdentify() }
                    .build()
            )
            .addAction(playbackAction)
            .build()

        val mapActionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setIcon(
                        CarIcon.Builder(
                            IconCompat.createWithResource(carContext, R.drawable.ic_hud_zoom_in),
                        ).build(),
                    )
                    .setOnClickListener { onZoomIn() }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setIcon(
                        CarIcon.Builder(
                            IconCompat.createWithResource(carContext, R.drawable.ic_hud_zoom_out),
                        ).build(),
                    )
                    .setOnClickListener { onZoomOut() }
                    .build(),
            )
            .build()

        val mapController = MapController.Builder()
            .setMapActionStrip(mapActionStrip)
            .build()

        // MapWithContentTemplate requires a content template; build() throws without one.
        val contentTemplate = MessageTemplate.Builder(
            carContext.getString(
                if (locationUnavailable) {
                    R.string.auto_content_location_unavailable
                } else {
                    R.string.auto_content_message
                },
            ),
        ).build()

        return MapWithContentTemplate.Builder()
            .setContentTemplate(contentTemplate)
            .setActionStrip(actionStrip)
            .setMapController(mapController)
            .build()
    }
}
