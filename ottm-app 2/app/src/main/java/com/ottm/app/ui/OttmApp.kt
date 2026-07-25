package com.ottm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ottm.app.network.NearbyConnectionsManager
import com.ottm.app.ui.screens.ChatScreen
import com.ottm.app.ui.screens.MapScreen
import com.ottm.app.ui.screens.SetupScreen
import com.ottm.app.ui.screens.TeamScreen
import com.ottm.app.ui.theme.OttmAmber500
import com.ottm.app.ui.theme.OttmRed600
import com.ottm.app.viewmodel.MainViewModel

private sealed class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    data object Map : Tab("map", "Map", Icons.Filled.Map)
    data object Team : Tab("team", "Team", Icons.Filled.People)
    data object Chat : Tab("chat", "Chat", Icons.Filled.Chat)
    data object Setup : Tab("setup", "Setup", Icons.Filled.Settings)
}

private val tabs = listOf(Tab.Map, Tab.Team, Tab.Chat, Tab.Setup)

@Composable
fun OttmApp(
    viewModel: MainViewModel,
    permissionsGranted: Boolean,
    onRequestPermissions: () -> Unit,
) {
    if (!permissionsGranted) {
        PermissionGateScreen(onRequestPermissions)
        return
    }

    val navController = rememberNavController()
    val activeSos by viewModel.activeSosAlerts.collectAsState()
    var showSosConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { MeshStatusBar(viewModel) },
        bottomBar = {
            NavigationBar {
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showSosConfirm = true },
                containerColor = OttmRed600,
            ) {
                Icon(Icons.Filled.Warning, contentDescription = "Send SOS", tint = Color.White)
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (activeSos.isNotEmpty()) {
                SosBanner(count = activeSos.size)
            }
            NavHost(
                navController = navController,
                startDestination = Tab.Map.route,
                modifier = Modifier.weight(1f),
            ) {
                composable(Tab.Map.route) { MapScreen(viewModel) }
                composable(Tab.Team.route) { TeamScreen(viewModel) }
                composable(Tab.Chat.route) { ChatScreen(viewModel) }
                composable(Tab.Setup.route) { SetupScreen(viewModel) }
            }
        }
    }

    if (showSosConfirm) {
        AlertDialog(
            onDismissRequest = { showSosConfirm = false },
            title = { Text("Send emergency SOS?") },
            text = { Text("This broadcasts your current location and call sign to every connected team member immediately.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.sendSos()
                        showSosConfirm = false
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OttmRed600),
                ) { Text("Send SOS") }
            },
            dismissButton = {
                TextButton(onClick = { showSosConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MeshStatusBar(viewModel: MainViewModel) {
    val state by viewModel.meshState.collectAsState()
    val count by viewModel.connectedCount.collectAsState()
    val label = when (state) {
        NearbyConnectionsManager.MeshState.IDLE -> "Mesh idle"
        NearbyConnectionsManager.MeshState.STARTING -> "Starting mesh…"
        NearbyConnectionsManager.MeshState.RUNNING -> "Mesh active · $count connected"
        NearbyConnectionsManager.MeshState.ERROR -> "Mesh error — check Bluetooth/Wi-Fi"
    }
    val dotColor = when (state) {
        NearbyConnectionsManager.MeshState.RUNNING -> Color(0xFF4CAF50)
        NearbyConnectionsManager.MeshState.ERROR -> OttmRed600
        else -> OttmAmber500
    }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(dotColor, shape = androidx.compose.foundation.shape.CircleShape)
            )
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun SosBanner(count: Int) {
    Surface(color = OttmRed600, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Color.White)
            Text(
                if (count == 1) "1 active SOS alert — check Map/Team tab" else "$count active SOS alerts — check Map/Team tab",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PermissionGateScreen(onRequestPermissions: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Offline Team Tracker & Messenger",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                "OTTM needs location and nearby-device (Bluetooth/Wi-Fi) permissions to share your position and messages with your team over a fully offline peer-to-peer mesh. No internet or SIM connection is used.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            Button(onClick = onRequestPermissions) {
                Text("Grant permissions")
            }
        }
    }
}
