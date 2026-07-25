package com.ottm.app

import android.app.Application
import com.ottm.app.data.IdentityStore
import com.ottm.app.data.db.AppDatabase
import com.ottm.app.data.repository.TeamRepository
import org.osmdroid.config.Configuration
import java.io.File

/**
 * Holds the process-wide singletons (DB, identity, repository) so both the UI
 * (MainActivity/ViewModel) and the background TeamMeshService can share the exact
 * same in-memory roster state without duplicating it — the service updates
 * [TeamRepository] as mesh/GPS events arrive, and the UI just observes it.
 */
class OttmApplication : Application() {

    lateinit var identityStore: IdentityStore
        private set

    lateinit var repository: TeamRepository
        private set

    override fun onCreate() {
        super.onCreate()
        configureOfflineMap()
        identityStore = IdentityStore(this)
        repository = TeamRepository(
            db = AppDatabase.getInstance(this),
            selfDeviceId = identityStore.deviceId,
            selfCallSign = identityStore.callSign,
        )
    }

    /**
     * Points osmdroid at an app-private cache directory and disables its default
     * network-fetch fallback expectations in MapScreen (setUseDataConnection(false)).
     * To stage an offline map: copy a pre-downloaded tile archive (.mbtiles / .sqlite /
     * .zip covering the operational area, e.g. Kohima) into
     * `Android/data/com.ottm.app/files/osmdroid/tiles/` on the device — osmdroid scans
     * this directory for archives automatically. See README.md for how to build one.
     */
    private fun configureOfflineMap() {
        val osmConf = Configuration.getInstance()
        osmConf.load(this, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
        osmConf.userAgentValue = packageName
        val basePath = File(getExternalFilesDir(null), "osmdroid")
        osmConf.osmdroidBasePath = basePath
        osmConf.osmdroidTileCache = File(basePath, "tiles")
    }
}
