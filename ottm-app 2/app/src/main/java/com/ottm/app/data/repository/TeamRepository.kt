package com.ottm.app.data.repository

import com.ottm.app.data.db.AppDatabase
import com.ottm.app.data.model.ChatMessage
import com.ottm.app.data.model.Peer
import com.ottm.app.data.model.PeerStatus
import com.ottm.app.data.model.SosAlert
import com.ottm.app.data.model.TrailPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Single source of truth for team state on this device: who is known (live, in-memory
 * roster built from direct + relayed mesh traffic) and what has happened (chat history,
 * breadcrumb trail, SOS alerts — all persisted via Room so they survive process death
 * and can be reviewed after an exercise).
 *
 * This class has no knowledge of *how* data arrives (Nearby Connections, future
 * transports, etc.) — [com.ottm.app.network.NearbyConnectionsManager] and
 * [com.ottm.app.location.TeamMeshService] push updates in; the UI layer only reads from
 * the exposed [StateFlow]s.
 */
class TeamRepository(
    db: AppDatabase,
    private val selfDeviceId: String,
    selfCallSign: String,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val chatDao = db.chatMessageDao()
    private val trailDao = db.trailPointDao()
    private val sosDao = db.sosAlertDao()

    // ---- Live roster (in-memory; rebuilt each session from mesh traffic) ----
    private val _peers = MutableStateFlow(
        mapOf(
            selfDeviceId to Peer(
                deviceId = selfDeviceId,
                callSign = selfCallSign,
                status = PeerStatus.OK,
                isSelf = true,
                lastUpdateEpochMs = System.currentTimeMillis(),
            )
        )
    )
    // Exposed as a simple list, self first, then alphabetical by call sign.
    val peers: StateFlow<List<Peer>> = _peers
        .map { map -> map.values.sortedWith(compareByDescending<Peer> { it.isSelf }.thenBy { it.callSign }) }
        .stateIn(
            scope,
            SharingStarted.Eagerly,
            _peers.value.values.sortedWith(compareByDescending<Peer> { it.isSelf }.thenBy { it.callSign }),
        )

    // ---- Persisted history ----
    val chatMessages: StateFlow<List<ChatMessage>> =
        chatDao.observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())

    val trailPoints: StateFlow<List<TrailPoint>> =
        trailDao.observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())

    val activeSosAlerts: StateFlow<List<SosAlert>> =
        sosDao.observeActive().stateIn(scope, SharingStarted.Eagerly, emptyList())

    // ---- Mutators (called by network layer on inbound mesh traffic, and by the UI
    //      for local actions like updating self status) ----

    fun upsertPeer(peer: Peer) {
        _peers.value = _peers.value + (peer.deviceId to peer)
    }

    fun updateSelfLocation(lat: Double, lon: Double, accuracyMeters: Float?, batteryPercent: Int?) {
        val current = _peers.value[selfDeviceId] ?: return
        val updated = current.copy(
            latitude = lat,
            longitude = lon,
            locationAccuracyMeters = accuracyMeters,
            batteryPercent = batteryPercent ?: current.batteryPercent,
            lastUpdateEpochMs = System.currentTimeMillis(),
        )
        upsertPeer(updated)
        recordTrailPoint(selfDeviceId, updated.callSign, lat, lon)
    }

    fun updateSelfCallSign(callSign: String) {
        val current = _peers.value[selfDeviceId] ?: return
        upsertPeer(current.copy(callSign = callSign))
    }

    fun markPeerOffline(deviceId: String) {
        val current = _peers.value[deviceId] ?: return
        upsertPeer(current.copy(status = PeerStatus.OFFLINE))
    }

    fun recordTrailPoint(ownerId: String, callSign: String, lat: Double, lon: Double) {
        scope.launch {
            trailDao.insert(
                TrailPoint(
                    ownerId = ownerId,
                    callSign = callSign,
                    latitude = lat,
                    longitude = lon,
                    timestampEpochMs = System.currentTimeMillis(),
                )
            )
        }
    }

    /** Returns true if this was a new message (i.e. not a duplicate seen via another relay path). */
    suspend fun addChatMessage(message: ChatMessage): Boolean {
        if (chatDao.exists(message.messageId)) return false
        chatDao.insert(message)
        return true
    }

    /** Returns true if this was a new alert (first time seen), so callers can trigger UI/sound only once. */
    suspend fun addOrUpdateSosAlert(alert: SosAlert): Boolean {
        val isNew = !sosDao.exists(alert.alertId)
        if (isNew) {
            sosDao.insert(alert)
            _peers.value[alert.senderId]?.let { upsertPeer(it.copy(status = PeerStatus.SOS)) }
        }
        return isNew
    }

    fun acknowledgeSos(alert: SosAlert) {
        scope.launch { sosDao.update(alert.copy(acknowledgedByLocalUser = true)) }
    }

    fun resolveSos(alert: SosAlert) {
        scope.launch { sosDao.update(alert.copy(resolvedEpochMs = System.currentTimeMillis())) }
    }

    /** Applies a SOS_RESOLVED mesh message received from another device (the alert's own sender). */
    fun resolveSosById(alertId: String) {
        scope.launch { sosDao.resolveById(alertId, System.currentTimeMillis()) }
    }

    /** Sweeps the live roster and flags anyone not heard from recently as OFFLINE (not removed, kept for history). */
    fun sweepStalePeers(staleAfterMs: Long = 90_000L) {
        val now = System.currentTimeMillis()
        val updated = _peers.value.mapValues { (_, peer) ->
            if (peer.isStale(now, staleAfterMs) && peer.status != PeerStatus.OFFLINE) {
                peer.copy(status = PeerStatus.OFFLINE)
            } else peer
        }
        if (updated != _peers.value) _peers.value = updated
    }
}
