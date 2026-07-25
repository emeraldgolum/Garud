package com.ottm.app.network

import org.json.JSONObject
import java.util.UUID

/**
 * Wire protocol for OTTM's mesh traffic.
 *
 * Every message is a flat JSON object encoded as UTF-8 bytes and sent as a Nearby
 * Connections BYTES payload. Keeping it JSON (rather than a binary format) trades a
 * little bit of size for something that is trivially debuggable in the field with
 * nothing more than `adb logcat` — worth it for a prototype that will be evaluated
 * and iterated on quickly.
 *
 * Mesh relay: every message carries [hopCount] / [maxHops] and a globally unique
 * [msgId]. When a device receives a message it (a) applies it locally, (b) if
 * hopCount < maxHops and the msgId has not been seen before, rebroadcasts it to all
 * *other* directly-connected endpoints with hopCount incremented. This gives basic
 * multi-hop range extension (A-B-C can relay to A-C) without needing a routing table,
 * which is appropriate for the small, dense team sizes (4-15 people) this app targets.
 */
data class MeshMessage(
    val msgId: String,
    val type: MeshMessageType,
    val originId: String,
    val originCallSign: String,
    val timestampEpochMs: Long,
    val hopCount: Int,
    val maxHops: Int,
    val payload: JSONObject,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("msgId", msgId)
        put("type", type.wireName)
        put("originId", originId)
        put("originCallSign", originCallSign)
        put("ts", timestampEpochMs)
        put("hop", hopCount)
        put("maxHop", maxHops)
        put("payload", payload)
    }

    fun toBytes(): ByteArray = toJson().toString().toByteArray(Charsets.UTF_8)

    fun relayed(): MeshMessage = copy(hopCount = hopCount + 1)

    companion object {
        const val DEFAULT_MAX_HOPS = 4

        fun parse(bytes: ByteArray): MeshMessage? = try {
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            MeshMessage(
                msgId = json.getString("msgId"),
                type = MeshMessageType.fromWireName(json.getString("type")) ?: return null,
                originId = json.getString("originId"),
                originCallSign = json.getString("originCallSign"),
                timestampEpochMs = json.getLong("ts"),
                hopCount = json.getInt("hop"),
                maxHops = json.optInt("maxHop", DEFAULT_MAX_HOPS),
                payload = json.optJSONObject("payload") ?: JSONObject(),
            )
        } catch (e: Exception) {
            null // malformed / foreign payload — ignore rather than crash the mesh service
        }

        private fun newEnvelope(
            type: MeshMessageType,
            originId: String,
            originCallSign: String,
            payload: JSONObject,
            maxHops: Int = DEFAULT_MAX_HOPS,
        ) = MeshMessage(
            msgId = UUID.randomUUID().toString(),
            type = type,
            originId = originId,
            originCallSign = originCallSign,
            timestampEpochMs = System.currentTimeMillis(),
            hopCount = 0,
            maxHops = maxHops,
            payload = payload,
        )

        fun hello(originId: String, originCallSign: String) = newEnvelope(
            MeshMessageType.HELLO, originId, originCallSign, JSONObject(), maxHops = 1,
        )

        fun location(
            originId: String,
            originCallSign: String,
            lat: Double,
            lon: Double,
            accuracyMeters: Float?,
            batteryPercent: Int?,
        ) = newEnvelope(
            MeshMessageType.LOCATION, originId, originCallSign,
            JSONObject().apply {
                put("lat", lat)
                put("lon", lon)
                accuracyMeters?.let { put("acc", it.toDouble()) }
                batteryPercent?.let { put("batt", it) }
            },
        )

        fun chat(originId: String, originCallSign: String, body: String, messageId: String) =
            newEnvelope(
                MeshMessageType.CHAT, originId, originCallSign,
                JSONObject().apply { put("body", body) },
            ).copy(msgId = messageId)

        fun sos(originId: String, originCallSign: String, lat: Double, lon: Double, alertId: String) =
            newEnvelope(
                MeshMessageType.SOS, originId, originCallSign,
                JSONObject().apply {
                    put("lat", lat)
                    put("lon", lon)
                },
                maxHops = 8, // SOS should travel further than routine chatter
            ).copy(msgId = alertId)

        fun sosResolved(originId: String, originCallSign: String, alertId: String) =
            newEnvelope(
                MeshMessageType.SOS_RESOLVED, originId, originCallSign,
                JSONObject().apply { put("alertId", alertId) },
                maxHops = 8,
            )

        fun status(originId: String, originCallSign: String, batteryPercent: Int?) = newEnvelope(
            MeshMessageType.STATUS, originId, originCallSign,
            JSONObject().apply { batteryPercent?.let { put("batt", it) } },
        )
    }
}

enum class MeshMessageType(val wireName: String) {
    HELLO("hello"),
    LOCATION("loc"),
    CHAT("chat"),
    SOS("sos"),
    SOS_RESOLVED("sos_ok"),
    STATUS("status"),
    ;

    companion object {
        fun fromWireName(name: String): MeshMessageType? = entries.find { it.wireName == name }
    }
}
