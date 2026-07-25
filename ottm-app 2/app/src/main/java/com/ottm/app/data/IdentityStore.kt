package com.ottm.app.data

import android.content.Context
import java.util.UUID

/**
 * Persists this device's stable identity (random UUID, generated once) and the
 * operator-chosen call sign, per the brief's "call sign-based identification"
 * requirement (no phone numbers are ever exchanged over the mesh).
 */
class IdentityStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    var callSign: String
        get() = prefs.getString(KEY_CALL_SIGN, null) ?: DEFAULT_CALL_SIGN
        set(value) = prefs.edit().putString(KEY_CALL_SIGN, value.trim().uppercase()).apply()

    var groupPassphrase: String
        get() = prefs.getString(KEY_GROUP_PASSPHRASE, null) ?: DEFAULT_GROUP
        set(value) = prefs.edit().putString(KEY_GROUP_PASSPHRASE, value.trim()).apply()

    val hasCompletedSetup: Boolean
        get() = prefs.getBoolean(KEY_SETUP_DONE, false)

    fun markSetupComplete() {
        prefs.edit().putBoolean(KEY_SETUP_DONE, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "ottm_identity"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_CALL_SIGN = "call_sign"
        private const val KEY_GROUP_PASSPHRASE = "group_passphrase"
        private const val KEY_SETUP_DONE = "setup_done"
        const val DEFAULT_CALL_SIGN = "UNKNOWN"
        // Used as the Nearby Connections "serviceId" scope so unrelated OTTM
        // installs running nearby don't automatically mesh with this team.
        const val DEFAULT_GROUP = "OTTM-DEFAULT"
    }
}
