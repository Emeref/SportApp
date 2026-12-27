package com.example.sportapp.presentation.livetracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.sportapp.MainActivity
import com.example.sportapp.R
import com.example.sportapp.data.db.LiveLocationDao
import com.example.sportapp.data.db.LiveLocationPoint
import com.google.android.gms.location.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import javax.inject.Inject

@AndroidEntryPoint
class LiveTrackingService : Service() {

    @Inject
    lateinit var liveLocationDao: LiveLocationDao

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null
    
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val binder = LocalBinder()
    private var isTracking = false

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "live_tracking_channel"
        const val ACTION_START = "ACTION_START"
        const val ACTION_PAUSE = "ACTION_PAUSE"
        const val ACTION_RESUME = "ACTION_RESUME"
        const val ACTION_STOP = "ACTION_STOP"
        const val EXTRA_SESSION_START_TIME = "EXTRA_SESSION_START_TIME"

        @Volatile
        private var serviceRunning: Boolean = false

        fun isServiceRunning(): Boolean = serviceRunning
    }

    inner class LocalBinder : Binder() {
        fun getService(): LiveTrackingService = this@LiveTrackingService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            Log.w("LiveTrackingService", "Restarted with null intent — stopping safely")
            pauseTracking()
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }

        if (!hasLocationPermission()) {
            Log.w("LiveTrackingService", "Missing location permission — cannot start foreground location service")
            pauseTracking()
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = createNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.e("LiveTrackingService", "SecurityException starting foreground location service", e)
            pauseTracking()
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        } catch (e: IllegalStateException) {
            // Covers ForegroundServiceStartNotAllowedException on API 31+
            Log.e("LiveTrackingService", "IllegalStateException starting foreground location service", e)
            pauseTracking()
            serviceRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_PAUSE -> {
                serviceRunning = true
                pauseTracking()
            }
            ACTION_RESUME -> {
                serviceRunning = true
                startTrackingInternal()
            }
            else -> {
                serviceRunning = true
                val sessionStartTime = intent.getLongExtra(EXTRA_SESSION_START_TIME, 0L)
                val cleanupCutoff = when {
                    sessionStartTime > 0L -> sessionStartTime
                    !isTracking && intent.action == ACTION_START -> System.currentTimeMillis()
                    else -> 0L
                }
                if (cleanupCutoff > 0L) {
                    serviceScope.launch {
                        liveLocationDao.deletePointsBefore(cleanupCutoff)
                    }
                }
                startTrackingInternal()
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startTrackingInternal() {
        if (isTracking) return
        isTracking = true

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000)
            .setMinUpdateIntervalMillis(1000)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { location ->
                    saveLocation(location)
                }
            }
        }

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback!!,
                Looper.getMainLooper()
            )
        } catch (e: Exception) {
            Log.e("LiveTrackingService", "Error requesting location updates", e)
            locationCallback = null
            isTracking = false
        }
    }

    private fun saveLocation(location: Location) {
        serviceScope.launch {
            liveLocationDao.insert(
                LiveLocationPoint(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    timestamp = location.time,
                    bearing = if (location.hasBearing()) location.bearing else null,
                    altitude = if (location.hasAltitude()) location.altitude else null,
                    accuracy = if (location.hasAccuracy()) location.accuracy else null
                )
            )
        }
    }

    private fun pauseTracking() {
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
        }
        locationCallback = null
        isTracking = false
    }

    private fun stopTracking() {
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
        }
        locationCallback = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        isTracking = false
        serviceRunning = false
        stopSelf()
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SportApp")
            .setContentText("Trwa śledzenie aktywności...")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live Tracking",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
        }
        locationCallback = null
        isTracking = false
        serviceRunning = false
        serviceScope.cancel()
        super.onDestroy()
    }
}
