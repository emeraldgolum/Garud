package com.ottm.app.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Binder
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.ottm.app.MainActivity
import com.ottm.app.OttmApplication
import com.ottm.app.R
import com.ottm.app.data.model.ChatMessage
import com.ottm.app.data.model.SosAlert
import com.ottm.app.data.repository.TeamRepository
import com.ottm.app.network.MeshRelayEngine
import com.ottm.app.network.NearbyConnectionsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that is the operational heart of OTTM: it keeps GPS + the mesh
 * network alive while the app is backgrounded (a patrol member glancing at the map only
 * occasionally still needs their position broadcast continuously), and is the single
 * owner of [MeshRelayEngine] so the UI never talks to the network layer directly — it
 * binds to this service and observes/commands through it.
 *
 * Declared as `foregroundServiceType="location|connectedDevice"` in the manifest, which
 * on Android 14+ requires both to be declared explicitly and truthfully.
 */
class TeamMeshService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): TeamMeshService = this@TeamMeshService
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var repository: TeamRepository
    private lateinit var mesh: MeshRelayEngine
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    val meshState: StateFlow<NearbyConnectionsManager.MeshState> get() = mesh.meshState
    val connectedCount: StateFlow<Int> get() = mesh.connectedCount

    private var locationCallback: LocationCallback? = null
    private var isRunning = false

    override fun onCreate() {
        super.onCreate()
        val app = application as OttmApplication
        repository = app.repository
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val serviceId = "ottm-mesh-${app.identityStore.groupPassphrase}"
        mesh = MeshRelayEngine(
            context = this,
            serviceId = serviceId,
            selfDeviceId = app.identityStore.deviceId,
            selfCallSignProvider = { app.identityStore.callSign },
            repository = repository,
        )
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ServiceCompat.startForeground back-fills the correct platform call across API
        // levels: plain startForeground() below Q, the (id, notification, type) overload
        // from Q onward, which Android 14+ requires to match the manifest's
        // android:foregroundServiceType exactly.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildOngoingNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        if (!isRunning) {
            isRunning = true
            mesh.start()
            startLocationUpdates()
            startPeriodicSweep()
            startSosNotifier()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        stopLocationUpdates()
        mesh.stop()
        scope.cancel()
        isRunning = false
        super.onDestroy()
    }

    // ---- Public API for the bound UI ----

    fun sendChat(body: String): ChatMessage {
        val message = mesh.sendChat(body)
        scope.launch { repository.addChatMessage(message) }
        return message
    }

    fun sendSos(lat: Double, lon: Double): SosAlert {
        val alert = mesh.sendSos(lat, lon)
        scope.launch { repository.addOrUpdateSosAlert(alert) }
        return alert
    }

    fun resolveSos(alert: SosAlert) {
        mesh.sendSosResolved(alert.alertId)
        repository.resolveSos(alert)
    }

    fun updateCallSign(callSign: String) {
        (application as OttmApplication).identityStore.callSign = callSign
        repository.updateSelfCallSign(callSign)
    }

    // ---- Location ----

    private fun startLocationUpdates() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
            .setMinUpdateIntervalMillis(LOCATION_MIN_INTERVAL_MS)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                val battery = readBatteryPercent()
                repository.updateSelfLocation(location.latitude, location.longitude, location.accuracy, battery)
                mesh.sendLocation(location.latitude, location.longitude, location.accuracy, battery)
            }
        }
        locationCallback = callback

        try {
            fusedLocationClient.requestLocationUpdates(request, callback, mainLooper)
        } catch (e: SecurityException) {
            // Location permission was revoked after the service started; the UI layer
            // is responsible for prompting the user again. We simply stop trying here
            // rather than crashing the service.
        }
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
        locationCallback = null
    }

    /** Periodically mark peers we haven't heard from in a while as offline in the roster. */
    private fun startPeriodicSweep() {
        scope.launch {
            while (isActive) {
                delay(STALE_SWEEP_INTERVAL_MS)
                repository.sweepStalePeers()
            }
        }
    }

    /**
     * Watches the active-SOS list and posts a high-priority heads-up notification for any
     * alert this device has not already surfaced — this is what makes the "Emergency SOS
     * alert" feature actually usable in the field, where a teammate's phone may well be in
     * their pocket rather than on the Map/Team tab when someone else raises an alarm.
     */
    private fun startSosNotifier() {
        val alreadyNotified = mutableSetOf<String>()
        val selfDeviceId = (application as OttmApplication).identityStore.deviceId
        scope.launch {
            repository.activeSosAlerts.collect { alerts ->
                alerts.filter { it.senderId != selfDeviceId && alreadyNotified.add(it.alertId) }
                    .forEach { postSosNotification(it) }
            }
        }
    }

    private fun postSosNotification(alert: SosAlert) {
        val openIntent = PendingIntent.getActivity(
            this, alert.alertId.hashCode(),
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_SOS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("SOS — ${alert.senderCallSign}")
            .setContentText("Emergency alert received. Tap to view location.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(alert.alertId.hashCode(), notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS was denied/revoked (API 33+) — the in-app SOS banner
            // (see SosBanner in OttmApp.kt) still surfaces the alert once the app is open.
        }
    }

    private fun readBatteryPercent(): Int? {
        val bm = getSystemService(BATTERY_SERVICE) as? BatteryManager ?: return null
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (pct in 0..100) pct else null
    }

    // ---- Notification ----

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MESH, getString(R.string.mesh_notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SOS, getString(R.string.sos_notification_channel), NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun buildOngoingNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_MESH)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.mesh_notification_title))
            .setContentText(getString(R.string.mesh_notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_MESH = "mesh_service"
        const val CHANNEL_SOS = "sos_alerts"
        private const val LOCATION_INTERVAL_MS = 8000L
        private const val LOCATION_MIN_INTERVAL_MS = 4000L
        private const val STALE_SWEEP_INTERVAL_MS = 20_000L
    }
}
