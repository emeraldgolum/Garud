package com.ottm.app.network

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy

/**
 * Thin, focused wrapper around Google Play Services' Nearby Connections API.
 *
 * Nearby Connections is the right building block for OTTM's "peer-to-peer wireless
 * connectivity (Wi-Fi Direct/Bluetooth/Nearby Connections)" requirement: it transparently
 * negotiates between Bluetooth Classic, BLE, and Wi-Fi Direct/Wi-Fi LAN depending on what
 * the two devices support, entirely on-device — no internet, no SIM, no cell tower, and
 * (importantly for this app) it works with `INTERNET` permission *not* declared, which is
 * a simple, verifiable way to demonstrate "offline-only" to an evaluator.
 *
 * Strategy: [Strategy.P2P_CLUSTER] is used because it allows each device to hold many
 * simultaneous connections (unlike P2P_STAR or P2P_POINT_TO_POINT), which is what a small
 * team mesh (everyone roughly in range of everyone else, or relaying for those who
 * aren't) needs.
 *
 * This class only knows about bytes in / bytes out plus connection lifecycle; message
 * *meaning* (location vs chat vs SOS) and relay/de-duplication policy live in
 * [MeshMessage] and [MeshRelayEngine] respectively, so this class stays testable and
 * swappable (e.g. for a future Wi-Fi Aware or LoRa transport) without touching protocol
 * logic.
 */
class NearbyConnectionsManager(
    context: Context,
    private val serviceId: String,
    private val localEndpointName: String,
    private val listener: Listener,
) {
    interface Listener {
        fun onEndpointConnected(endpointId: String)
        fun onEndpointDisconnected(endpointId: String)
        /** Raw bytes received from a directly-connected endpoint; caller decides how to parse/relay. */
        fun onBytesReceived(endpointId: String, bytes: ByteArray)
        fun onStateChanged(state: MeshState)
    }

    enum class MeshState { IDLE, STARTING, RUNNING, ERROR }

    private val client: ConnectionsClient = Nearby.getConnectionsClient(context)
    private val connectedEndpoints = mutableSetOf<String>()

    val currentConnectionCount: Int get() = connectedEndpoints.size

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Auto-accept: appropriate for a small trusted team where the group
            // passphrase already scopes discovery via serviceId. A future hardening
            // pass could show a confirmation UI comparing info.authenticationDigits.
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    connectedEndpoints += endpointId
                    listener.onEndpointConnected(endpointId)
                }
                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED,
                ConnectionsStatusCodes.STATUS_ERROR -> {
                    Log.w(TAG, "Connection to $endpointId failed: ${result.status}")
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpoints -= endpointId
            listener.onEndpointDisconnected(endpointId)
        }
    }

    private val endpointDiscoveryCallback = object : com.google.android.gms.nearby.connection.EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != serviceId) return
            client.requestConnection(localEndpointName, endpointId, connectionLifecycleCallback)
                .addOnFailureListener { e -> Log.w(TAG, "requestConnection failed for $endpointId", e) }
        }

        override fun onEndpointLost(endpointId: String) {
            // onDisconnected() handles roster cleanup; nothing extra needed here.
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                payload.asBytes()?.let { listener.onBytesReceived(endpointId, it) }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // BYTES payloads (our only payload type) complete atomically; no streaming
            // progress to track for the prototype.
        }
    }

    /** Begin simultaneously advertising (so others can find us) and discovering (so we find others). */
    fun start() {
        listener.onStateChanged(MeshState.STARTING)

        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startAdvertising(localEndpointName, serviceId, connectionLifecycleCallback, advertisingOptions)
            .addOnSuccessListener { listener.onStateChanged(MeshState.RUNNING) }
            .addOnFailureListener { e ->
                Log.e(TAG, "startAdvertising failed", e)
                listener.onStateChanged(MeshState.ERROR)
            }

        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build()
        client.startDiscovery(serviceId, endpointDiscoveryCallback, discoveryOptions)
            .addOnFailureListener { e -> Log.e(TAG, "startDiscovery failed", e) }
    }

    fun stop() {
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connectedEndpoints.clear()
        listener.onStateChanged(MeshState.IDLE)
    }

    /** Sends bytes to every directly-connected endpoint. */
    fun broadcast(bytes: ByteArray) {
        if (connectedEndpoints.isEmpty()) return
        client.sendPayload(connectedEndpoints.toList(), Payload.fromBytes(bytes))
    }

    /** Sends bytes to every directly-connected endpoint *except* [excludeEndpointId] — used when relaying. */
    fun broadcastExcept(bytes: ByteArray, excludeEndpointId: String) {
        val targets = connectedEndpoints.filter { it != excludeEndpointId }
        if (targets.isEmpty()) return
        client.sendPayload(targets, Payload.fromBytes(bytes))
    }

    companion object {
        private const val TAG = "NearbyConnMgr"
    }
}
