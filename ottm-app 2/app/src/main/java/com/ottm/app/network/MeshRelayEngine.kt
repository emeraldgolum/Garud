package com.ottm.app.network

import android.content.Context
import com.ottm.app.data.model.ChatMessage
import com.ottm.app.data.model.Peer
import com.ottm.app.data.model.PeerStatus
import com.ottm.app.data.model.SosAlert
import com.ottm.app.data.repository.TeamRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.UUID

/**
 * Bridges the transport layer ([NearbyConnectionsManager]) to app state ([TeamRepository]):
 * decodes/encodes [MeshMessage]s, applies inbound ones to the repository, and relays
 * messages onward through the mesh (multi-hop) while de-duplicating so the same message
 * doesn't loop around the group forever.
 *
 * De-duplication: a bounded, most-recently-seen set of message IDs. Bounded (rather than
 * unbounded) so a long field exercise doesn't grow this without limit; old entries are
 * evicted oldest-first once the cap is hit, which is safe because messages older than a
 * few hundred entries have long since finished propagating.
 */
class MeshRelayEngine(
    context: Context,
    serviceId: String,
    private val selfDeviceId: String,
    private val selfCallSignProvider: () -> String,
    private val repository: TeamRepository,
) : NearbyConnectionsManager.Listener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val seenMessageIds: MutableSet<String> =
        Collections.synchronizedSet(LinkedHashSet<String>())
    private val seenIdOrder = ArrayDeque<String>() // parallel eviction queue, guarded by seenMessageIds' lock

    private val endpointToDeviceId = mutableMapOf<String, String>()

    private val _meshState = MutableStateFlow(NearbyConnectionsManager.MeshState.IDLE)
    val meshState: StateFlow<NearbyConnectionsManager.MeshState> = _meshState.asStateFlow()

    private val _connectedCount = MutableStateFlow(0)
    val connectedCount: StateFlow<Int> = _connectedCount.asStateFlow()

    private val connections = NearbyConnectionsManager(
        context = context,
        serviceId = serviceId,
        localEndpointName = "$selfDeviceId|${selfCallSignProvider()}",
        listener = this,
    )

    fun start() = connections.start()
    fun stop() = connections.stop()

    // ---- Outbound ----

    fun sendLocation(lat: Double, lon: Double, accuracyMeters: Float?, batteryPercent: Int?) {
        val msg = MeshMessage.location(selfDeviceId, selfCallSignProvider(), lat, lon, accuracyMeters, batteryPercent)
        markSeen(msg.msgId)
        connections.broadcast(msg.toBytes())
    }

    fun sendChat(body: String): ChatMessage {
        val messageId = UUID.randomUUID().toString()
        val msg = MeshMessage.chat(selfDeviceId, selfCallSignProvider(), body, messageId)
        markSeen(msg.msgId)
        connections.broadcast(msg.toBytes())
        return ChatMessage(
            messageId = messageId,
            senderId = selfDeviceId,
            senderCallSign = selfCallSignProvider(),
            body = body,
            timestampEpochMs = msg.timestampEpochMs,
            isOutgoing = true,
        )
    }

    fun sendSos(lat: Double, lon: Double): SosAlert {
        val alertId = UUID.randomUUID().toString()
        val msg = MeshMessage.sos(selfDeviceId, selfCallSignProvider(), lat, lon, alertId)
        markSeen(msg.msgId)
        connections.broadcast(msg.toBytes())
        return SosAlert(
            alertId = alertId,
            senderId = selfDeviceId,
            senderCallSign = selfCallSignProvider(),
            latitude = lat,
            longitude = lon,
            timestampEpochMs = msg.timestampEpochMs,
        )
    }

    fun sendSosResolved(alertId: String) {
        val msg = MeshMessage.sosResolved(selfDeviceId, selfCallSignProvider(), alertId)
        markSeen(msg.msgId)
        connections.broadcast(msg.toBytes())
    }

    fun sendStatus(batteryPercent: Int?) {
        val msg = MeshMessage.status(selfDeviceId, selfCallSignProvider(), batteryPercent)
        markSeen(msg.msgId)
        connections.broadcast(msg.toBytes())
    }

    // ---- Inbound (NearbyConnectionsManager.Listener) ----

    override fun onEndpointConnected(endpointId: String) {
        _connectedCount.value = _connectedCount.value + 1
        // Announce ourselves so the new peer (and anything it relays to) learns our identity immediately.
        val hello = MeshMessage.hello(selfDeviceId, selfCallSignProvider())
        markSeen(hello.msgId)
        connections.broadcast(hello.toBytes())
    }

    override fun onEndpointDisconnected(endpointId: String) {
        _connectedCount.value = maxOf(0, _connectedCount.value - 1)
        endpointToDeviceId.remove(endpointId)?.let { deviceId ->
            repository.markPeerOffline(deviceId)
        }
    }

    override fun onBytesReceived(endpointId: String, bytes: ByteArray) {
        val msg = MeshMessage.parse(bytes) ?: return
        if (msg.originId == selfDeviceId) return // our own message came back via a relay loop
        val isNew = markSeen(msg.msgId)

        if (isNew) {
            endpointToDeviceId[endpointId] = msg.originId
            applyToRepository(endpointId, msg)
        }

        // Relay onward regardless of whether it was new to *us* is wrong (would loop);
        // only relay messages we're seeing for the first time, and never back out the
        // endpoint we received them from.
        if (isNew && msg.hopCount < msg.maxHops) {
            connections.broadcastExcept(msg.relayed().toBytes(), excludeEndpointId = endpointId)
        }
    }

    override fun onStateChanged(state: NearbyConnectionsManager.MeshState) {
        _meshState.value = state
    }

    // ---- Helpers ----

    private fun applyToRepository(endpointId: String, msg: MeshMessage) {
        when (msg.type) {
            MeshMessageType.HELLO -> {
                repository.upsertPeer(
                    existingOrNew(msg).copy(status = PeerStatus.OK, hopCount = msg.hopCount, lastUpdateEpochMs = msg.timestampEpochMs)
                )
            }
            MeshMessageType.LOCATION -> {
                val lat = msg.payload.optDouble("lat", Double.NaN)
                val lon = msg.payload.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) return
                val acc = if (msg.payload.has("acc")) msg.payload.optDouble("acc").toFloat() else null
                val batt = if (msg.payload.has("batt")) msg.payload.optInt("batt") else null
                val existing = existingOrNew(msg)
                repository.upsertPeer(
                    existing.copy(
                        latitude = lat,
                        longitude = lon,
                        locationAccuracyMeters = acc,
                        batteryPercent = batt ?: existing.batteryPercent,
                        status = PeerStatus.OK,
                        hopCount = msg.hopCount,
                        lastUpdateEpochMs = msg.timestampEpochMs,
                    )
                )
                repository.recordTrailPoint(msg.originId, msg.originCallSign, lat, lon)
            }
            MeshMessageType.CHAT -> {
                val body = msg.payload.optString("body")
                scope.launch {
                    repository.addChatMessage(
                        ChatMessage(
                            messageId = msg.msgId,
                            senderId = msg.originId,
                            senderCallSign = msg.originCallSign,
                            body = body,
                            timestampEpochMs = msg.timestampEpochMs,
                            isOutgoing = false,
                            deliveredDirect = msg.hopCount == 0,
                        )
                    )
                }
            }
            MeshMessageType.SOS -> {
                val lat = msg.payload.optDouble("lat", Double.NaN)
                val lon = msg.payload.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) return
                scope.launch {
                    repository.addOrUpdateSosAlert(
                        SosAlert(
                            alertId = msg.msgId,
                            senderId = msg.originId,
                            senderCallSign = msg.originCallSign,
                            latitude = lat,
                            longitude = lon,
                            timestampEpochMs = msg.timestampEpochMs,
                        )
                    )
                }
            }
            MeshMessageType.SOS_RESOLVED -> {
                val alertId = msg.payload.optString("alertId")
                if (alertId.isNotBlank()) repository.resolveSosById(alertId)
            }
            MeshMessageType.STATUS -> {
                val batt = if (msg.payload.has("batt")) msg.payload.optInt("batt") else null
                val existing = existingOrNew(msg)
                repository.upsertPeer(
                    existing.copy(
                        batteryPercent = batt ?: existing.batteryPercent,
                        hopCount = msg.hopCount,
                        lastUpdateEpochMs = msg.timestampEpochMs,
                    )
                )
            }
        }
    }

    private fun existingOrNew(msg: MeshMessage): Peer =
        repository.peers.value.find { it.deviceId == msg.originId } ?: Peer(
            deviceId = msg.originId,
            callSign = msg.originCallSign,
            lastUpdateEpochMs = msg.timestampEpochMs,
        )

    /** Returns true if this is the first time [msgId] has been seen (i.e. it is new). */
    private fun markSeen(msgId: String): Boolean {
        synchronized(seenMessageIds) {
            if (!seenMessageIds.add(msgId)) return false
            seenIdOrder.addLast(msgId)
            if (seenIdOrder.size > MAX_SEEN_IDS) {
                val evicted = seenIdOrder.removeFirst()
                seenMessageIds.remove(evicted)
            }
            return true
        }
    }

    companion object {
        private const val MAX_SEEN_IDS = 1000
    }
}
