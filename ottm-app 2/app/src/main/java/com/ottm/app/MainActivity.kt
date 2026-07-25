package com.ottm.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.ottm.app.location.TeamMeshService
import com.ottm.app.ui.OttmApp
import com.ottm.app.ui.theme.OttmTheme
import com.ottm.app.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var boundService: TeamMeshService? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = (binder as TeamMeshService.LocalBinder).getService()
            boundService = service
            viewModel.attachService(service)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            viewModel.detachService()
        }
    }

    private val requiredPermissions: Array<String> by lazy {
        buildList {
            add(android.Manifest.permission.ACCESS_FINE_LOCATION)
            add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(android.Manifest.permission.BLUETOOTH_ADVERTISE)
                add(android.Manifest.permission.BLUETOOTH_CONNECT)
                add(android.Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(android.Manifest.permission.NEARBY_WIFI_DEVICES)
                add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val essentialGranted = results[android.Manifest.permission.ACCESS_FINE_LOCATION] == true
        permissionsGrantedState.value = essentialGranted && hasAllRequiredPermissions()
        if (essentialGranted) startAndBindMeshService()
    }

    // Exposed to Compose via remembered state set in onCreate/callbacks.
    private val permissionsGrantedState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        permissionsGrantedState.value = hasAllRequiredPermissions()

        setContent {
            val permissionsGranted = permissionsGrantedState.value
            OttmTheme {
                OttmApp(
                    viewModel = viewModel,
                    permissionsGranted = permissionsGranted,
                    onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                )
            }
            LaunchedEffect(permissionsGranted) {
                if (permissionsGranted) startAndBindMeshService()
            }
        }
    }

    override fun onDestroy() {
        if (boundService != null) {
            unbindService(serviceConnection)
            boundService = null
        }
        super.onDestroy()
    }

    private fun hasAllRequiredPermissions(): Boolean =
        requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    private fun startAndBindMeshService() {
        val intent = Intent(this, TeamMeshService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }
}
