package com.ottm.app.data.model

/**
 * Live, in-memory representation of a team member currently known to this device,
 * either because they are directly connected over Nearby Connections or because
 * their state was learned via a relayed (multi-hop) mesh message.
 *
 * This is intentionally NOT a Room entity — it represents "now", not history.
 * Historical breadcrumb points are persisted separately via [TrailPoint].
 */
data class Peer(
    val deviceId: String,          // stable UUID generated once per install, survives reconnects
    val callSign: String,
    val endpointId: String? = null, // Nearby Connections endpoint id, null if only known via relay
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracyMeters: Float? = null,
    val batteryPercent: Int? = null,
    val status: PeerStatus = PeerStatus.UNKNOWN,
    val lastUpdateEpochMs: Long = 0L,
    val hopCount: Int = 0,          // 0 = directly connected, 1+ = relayed through other peers
    val isSelf: Boolean = false,
) {
    /** A peer is considered stale (possibly out of range / powered off) after this long. */
    fun isStale(nowEpochMs: Long, staleAfterMs: Long = 90_000L): Boolean =
        !isSelf && (nowEpochMs - lastUpdateEpochMs) > staleAfterMs
}

enum class PeerStatus {
    UNKNOWN,
    CONNECTING,
    OK,
    SOS,
    OFFLINE,
}
