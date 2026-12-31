package com.geoauto.app.location

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import com.geoauto.app.data.LiveGeoRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LocationForegroundServiceBehaviorTest {

    @Before
    fun setUp() {
        LiveGeoRepository.resetForTests()
    }

    @After
    fun tearDown() {
        LiveGeoRepository.resetForTests()
    }

    @Test
    fun hasForegroundLocationPermissionChecksFineAndCoarsePermissions() {
        val app = RuntimeEnvironment.getApplication()
        val shadowApp = Shadows.shadowOf(app)

        assertFalse(LocationForegroundService.hasForegroundLocationPermission(app))

        shadowApp.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(LocationForegroundService.hasForegroundLocationPermission(app))

        shadowApp.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(LocationForegroundService.hasForegroundLocationPermission(app))
    }

    @Test
    fun staticStartAndStopRespectPermissionsAndDispatchExpectedIntents() {
        val app = RuntimeEnvironment.getApplication()
        val shadowApp = Shadows.shadowOf(app)

        // Missing permission -> refuses to start service
        assertFalse(LocationForegroundService.start(app))
        assertNull(shadowApp.nextStartedService)

        // Granted permission -> dispatches ACTION_START intent
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(LocationForegroundService.start(app))
        val startedIntent = shadowApp.nextStartedService
        assertNotNull(startedIntent)
        assertEquals(LocationForegroundService.ACTION_START, startedIntent.action)
        assertEquals(LocationForegroundService::class.java.name, startedIntent.component?.className)

        // stop() requests stopService for LocationForegroundService
        LocationForegroundService.stop(app)
        val stoppedIntent = shadowApp.nextStoppedService
        assertNotNull(stoppedIntent)
        assertEquals(LocationForegroundService::class.java.name, stoppedIntent.component?.className)
    }

    @Test
    fun onBindReturnsNullAndUnknownOrNullIntentsStopSelf() {
        val controller = Robolectric.buildService(LocationForegroundService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)

        assertNull(service.onBind(null))
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 7))
        assertTrue(shadowService.isStoppedBySelf)
        assertEquals(7, shadowService.stopSelfId)

        val unknownIntent = Intent("com.geoauto.app.location.action.UNKNOWN")
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(unknownIntent, 0, 9))
        assertEquals(9, shadowService.stopSelfId)
        controller.destroy()
    }

    @Test
    fun actionStartWithoutLocationPermissionStopsSelfWithoutForegroundPromotion() {
        val controller = Robolectric.buildService(LocationForegroundService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)

        val result = service.onStartCommand(
            Intent(LocationForegroundService.ACTION_START),
            0,
            11,
        )
        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(shadowService.isStoppedBySelf)
        assertEquals(11, shadowService.stopSelfId)
        assertFalse(shadowService.isLastForegroundNotificationAttached)
        controller.destroy()
    }

    @Test
    fun actionStartCreatesChannelPromotesForegroundNotificationAndStopAndDestroyCleanUp() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val controller = Robolectric.buildService(LocationForegroundService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)

        val startResult = service.onStartCommand(
            Intent(LocationForegroundService.ACTION_START),
            0,
            1,
        )
        assertEquals(Service.START_NOT_STICKY, startResult)
        assertFalse(shadowService.isStoppedBySelf)
        assertTrue(shadowService.isLastForegroundNotificationAttached)
        assertEquals(1001, shadowService.lastForegroundNotificationId)

        // Verify notification channel created with IMPORTANCE_LOW
        val nm = app.getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel("live_location")
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)

        // Verify notification metadata & Stop action
        val notification = shadowService.lastForegroundNotification
        assertNotNull(notification)
        assertEquals(Notification.CATEGORY_SERVICE, notification.category)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertFalse(notification.extras.getString(Notification.EXTRA_TITLE).isNullOrBlank())
        assertFalse(notification.extras.getString(Notification.EXTRA_TEXT).isNullOrBlank())
        assertEquals(1, notification.actions?.size)
        assertEquals("Stop", notification.actions[0].title.toString())

        // ACTION_STOP releases lease, removes foreground notification, and calls stopSelf
        val stopResult = service.onStartCommand(
            Intent(LocationForegroundService.ACTION_STOP),
            0,
            2,
        )
        assertEquals(Service.START_NOT_STICKY, stopResult)
        assertTrue(shadowService.isForegroundStopped)
        assertTrue(shadowService.notificationShouldRemoved)
        assertTrue(shadowService.isStoppedBySelf)
        assertEquals(2, shadowService.stopSelfId)

        // Destroy after start also cleanly releases lease without throwing
        controller.destroy()
    }

    @Test
    fun onDestroyReleasesActiveLeaseWhenDestroyedDirectly() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

        val controller = Robolectric.buildService(LocationForegroundService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)

        service.onStartCommand(Intent(LocationForegroundService.ACTION_START), 0, 1)
        assertTrue(shadowService.isLastForegroundNotificationAttached)

        controller.destroy()
        assertTrue(shadowService.isForegroundStopped)
        assertTrue(shadowService.notificationShouldRemoved)
    }

    @Test
    @Config(sdk = [28])
    fun actionStartPromotesForegroundUsingPreQStartForegroundOverloadOnApi28() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val controller = Robolectric.buildService(LocationForegroundService::class.java).create()
        val service = controller.get()
        val shadowService = Shadows.shadowOf(service)

        val result = service.onStartCommand(Intent(LocationForegroundService.ACTION_START), 0, 5)
        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(shadowService.isLastForegroundNotificationAttached)
        assertEquals(1001, shadowService.lastForegroundNotificationId)
        controller.destroy()
    }

    @Test
    fun startForegroundExceptionGuardsStopSelfOnSecurityAndForegroundNotAllowedExceptions() {
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        // SecurityException (API 34+ location FGS permission revoked mid-start)
        val secController = Robolectric.buildService(LocationForegroundService::class.java).create()
        val secService = secController.get()
        val shadowSec = Shadows.shadowOf(secService)
        shadowSec.setThrowInStartForeground(SecurityException("Missing FGS location permission"))

        assertEquals(
            Service.START_NOT_STICKY,
            secService.onStartCommand(Intent(LocationForegroundService.ACTION_START), 0, 21),
        )
        assertTrue(shadowSec.isStoppedBySelf)
        assertEquals(21, shadowSec.stopSelfId)
        secController.destroy()

        // ForegroundServiceStartNotAllowedException (API 31+ background restriction)
        val bgController = Robolectric.buildService(LocationForegroundService::class.java).create()
        val bgService = bgController.get()
        val shadowBg = Shadows.shadowOf(bgService)
        shadowBg.setThrowInStartForeground(
            ForegroundServiceStartNotAllowedException("Background start denied")
        )

        assertEquals(
            Service.START_NOT_STICKY,
            bgService.onStartCommand(Intent(LocationForegroundService.ACTION_START), 0, 22),
        )
        assertTrue(shadowBg.isStoppedBySelf)
        assertEquals(22, shadowBg.stopSelfId)
        bgController.destroy()
    }

    @Test
    fun companionGuardsHandleForegroundServiceStartNotAllowedExceptionAndDefaultErrorLogger() {
        val errors = mutableListOf<String>()
        assertFalse(
            LocationForegroundService.startIfPermitted(
                hasPermission = { true },
                startForegroundServiceAction = {
                    throw ForegroundServiceStartNotAllowedException("Background blocked")
                },
                sdkInt = 34,
                onError = { msg, _ -> errors += msg },
            )
        )
        assertTrue(errors.single().contains("not allowed"))

        // Default onError lambda exercises Log.w path cleanly
        assertFalse(
            LocationForegroundService.startIfPermitted(
                hasPermission = { true },
                startForegroundServiceAction = { throw SecurityException("denied") },
            )
        )
        var failed = false
        assertFalse(
            LocationForegroundService.promoteToForeground(
                startForegroundAction = {
                    throw ForegroundServiceStartNotAllowedException("promotion denied")
                },
                onFailure = { failed = true },
                sdkInt = 34,
            )
        )
        assertTrue(failed)
    }
}
