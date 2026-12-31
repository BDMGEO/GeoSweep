package com.geoauto.app.location

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.geoauto.app.R
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.data.LiveGeoRepository

class LocationForegroundService : Service() {
    private val locationConsumer = Any()
    private var hasLocationLease = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        when (intent?.action) {
            ACTION_START -> startTracking(startId)
            ACTION_STOP -> {
                stopTracking()
                stopSelf(startId)
                START_NOT_STICKY
            }
            else -> {
                stopSelf(startId)
                START_NOT_STICKY
            }
        }

    override fun onDestroy() {
        stopTracking()
        super.onDestroy()
    }

    private fun startTracking(startId: Int): Int {
        if (!hasForegroundLocationPermission(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        createNotificationChannel()
        val notification = createNotification()
        val promoted = promoteToForeground(
            startForegroundAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            },
            onFailure = {
                stopSelf(startId)
            },
        )
        if (!promoted) {
            return START_NOT_STICKY
        }

        val locationSession = if (AppServicesContainer.isInitialized) {
            AppServicesContainer.locationSessionManager
        } else {
            LiveGeoRepository.locationSession
        }
        if (!locationSession.acquireLocationUpdates(this, locationConsumer)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        } else {
            hasLocationLease = true
        }
        return START_NOT_STICKY
    }

    private fun stopTracking() {
        if (hasLocationLease) {
            val locationSession = if (AppServicesContainer.isInitialized) {
                AppServicesContainer.locationSessionManager
            } else {
                LiveGeoRepository.locationSession
            }
            locationSession.releaseLocationUpdates(locationConsumer)
            hasLocationLease = false
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notif_channel_location_name),
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_location_desc)
            }
            getSystemService(android.app.NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val stopIntent = Intent(this, LocationForegroundService::class.java)
            .setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_geosweep)
            .setContentTitle(getString(R.string.notif_location_title))
            .setContentText(getString(R.string.notif_location_body))
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Stop",
                    stopPendingIntent
                ).build()
            )
            .build()
    }

    companion object {
        const val ACTION_START = "com.geoauto.app.location.action.START"
        const val ACTION_STOP = "com.geoauto.app.location.action.STOP"

        private const val TAG = "LocationFgService"
        private const val NOTIFICATION_CHANNEL_ID = "live_location"
        private const val NOTIFICATION_ID = 1001
        private const val STOP_REQUEST_CODE = 1002

        internal fun hasForegroundLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED

        internal fun startIfPermitted(
            hasPermission: () -> Boolean,
            startForegroundServiceAction: () -> Unit,
            sdkInt: Int = Build.VERSION.SDK_INT,
            onError: (String, Throwable) -> Unit = { msg, err -> Log.w(TAG, msg, err) },
        ): Boolean {
            if (!hasPermission()) {
                return false
            }
            return try {
                startForegroundServiceAction()
                true
            } catch (e: SecurityException) {
                onError("Foreground location service start rejected by SecurityException", e)
                false
            } catch (e: IllegalStateException) {
                if (sdkInt >= Build.VERSION_CODES.S &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    isForegroundServiceStartNotAllowed(e)
                ) {
                    onError("Foreground location service start not allowed in current app state", e)
                } else {
                    onError("Foreground location service start failed", e)
                }
                false
            }
        }

        internal fun promoteToForeground(
            startForegroundAction: () -> Unit,
            onFailure: () -> Unit,
            sdkInt: Int = Build.VERSION.SDK_INT,
            onError: (String, Throwable) -> Unit = { msg, err -> Log.w(TAG, msg, err) },
        ): Boolean = try {
            startForegroundAction()
            true
        } catch (e: SecurityException) {
            onError("startForeground rejected after permission revocation", e)
            onFailure()
            false
        } catch (e: IllegalStateException) {
            if (sdkInt >= Build.VERSION_CODES.S &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                isForegroundServiceStartNotAllowed(e)
            ) {
                onError("startForeground not allowed in current app state", e)
            } else {
                onError("startForeground failed", e)
            }
            onFailure()
            false
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun isForegroundServiceStartNotAllowed(error: IllegalStateException): Boolean =
            error is android.app.ForegroundServiceStartNotAllowedException

        /**
         * Call from a visible activity after foreground location permission is granted.
         * Background starts additionally require ACCESS_BACKGROUND_LOCATION and remain
         * subject to Android's foreground-service start restrictions.
         */
        fun start(context: Context): Boolean {
            val intent = Intent(context, LocationForegroundService::class.java)
                .setAction(ACTION_START)
            return startIfPermitted(
                hasPermission = { hasForegroundLocationPermission(context) },
                startForegroundServiceAction = {
                    ContextCompat.startForegroundService(context, intent)
                },
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationForegroundService::class.java))
        }
    }
}
