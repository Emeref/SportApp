package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.app.Application
import android.app.Service
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTrackingServiceTest {

    private lateinit var app: Application
    private lateinit var controller: ServiceController<LiveTrackingService>
    private lateinit var service: LiveTrackingService

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        controller = Robolectric.buildService(LiveTrackingService::class.java).create()
        service = controller.get()
    }

    @After
    fun tearDown() {
        controller.destroy()
    }

    @Test
    fun `ACTION_START without location permission stops safely without foreground notification`() {
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        val result = service.onStartCommand(
            Intent(app, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_START
            },
            0,
            1
        )

        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNull(shadowOf(service).lastForegroundNotification)
        assertFalse(LiveTrackingService.isServiceRunning())
    }

    @Test
    fun `null intent stops safely even when location permission is granted`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val result = service.onStartCommand(null, 0, 1)

        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNull(shadowOf(service).lastForegroundNotification)
        assertFalse(LiveTrackingService.isServiceRunning())
    }

    @Test
    fun `ACTION_STOP without location permission stops safely without exception`() {
        shadowOf(app).denyPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

        val result = service.onStartCommand(
            Intent(app, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_STOP
            },
            0,
            1
        )

        assertEquals(Service.START_NOT_STICKY, result)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNull(shadowOf(service).lastForegroundNotification)
        assertFalse(LiveTrackingService.isServiceRunning())
    }

    @Test
    fun `ACTION_START with fine location permission starts foreground with START_NOT_STICKY and ACTION_STOP clears it`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)

        val startResult = service.onStartCommand(
            Intent(app, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_START
            },
            0,
            1
        )

        assertEquals(Service.START_NOT_STICKY, startResult)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertTrue(LiveTrackingService.isServiceRunning())
        assertFalse(shadowOf(service).isStoppedBySelf)

        val stopResult = service.onStartCommand(
            Intent(app, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_STOP
            },
            0,
            2
        )

        assertEquals(Service.START_NOT_STICKY, stopResult)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse(LiveTrackingService.isServiceRunning())
    }

    @Test
    fun `ACTION_START with coarse location permission starts foreground safely`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

        val startResult = service.onStartCommand(
            Intent(app, LiveTrackingService::class.java).apply {
                action = LiveTrackingService.ACTION_START
            },
            0,
            1
        )

        assertEquals(Service.START_NOT_STICKY, startResult)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertTrue(LiveTrackingService.isServiceRunning())
        assertFalse(shadowOf(service).isStoppedBySelf)
    }
}
