package com.ottm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ottm.app.data.model.Peer
import com.ottm.app.data.model.PeerStatus
import com.ottm.app.ui.theme.OttmAmber500
import com.ottm.app.ui.theme.OttmRed600
import com.ottm.app.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TeamScreen(viewModel: MainViewModel) {
    val peers by viewModel.peers.collectAsState()

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (peers.size <= 1) {
            EmptyTeamState()
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                items(peers, key = { it.deviceId }) { peer ->
                    PeerRow(peer)
                }
            }
        }
    }
}

@Composable
private fun EmptyTeamState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            "No teammates connected yet.\nMake sure everyone has OTTM open with the same group code, Bluetooth and Wi-Fi turned on, and is within short range.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(32.dp),
        )
    }
}

@Composable
private fun PeerRow(peer: Peer) {
    val timeFormat = remember(peer.lastUpdateEpochMs) { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusDot(peer.status)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    (if (peer.isSelf) "${peer.callSign} (you)" else peer.callSign),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val locationText = if (peer.latitude != null && peer.longitude != null) {
                    "%.5f, %.5f".format(peer.latitude, peer.longitude)
                } else "No fix yet"
                val hopText = if (!peer.isSelf && peer.hopCount > 0) " · ${peer.hopCount} hop relay" else ""
                Text(
                    "$locationText$hopText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                if (!peer.isSelf) {
                    Text(
                        "Last update: ${timeFormat.format(Date(peer.lastUpdateEpochMs))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    )
                }
            }
            peer.batteryPercent?.let { pct ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.BatteryFull, contentDescription = "Battery", tint = MaterialTheme.colorScheme.onSurface)
                    Text("$pct%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun StatusDot(status: PeerStatus) {
    val color = when (status) {
        PeerStatus.OK -> Color(0xFF4CAF50)
        PeerStatus.SOS -> OttmRed600
        PeerStatus.OFFLINE -> Color.Gray
        PeerStatus.CONNECTING, PeerStatus.UNKNOWN -> OttmAmber500
    }
    Box(modifier = Modifier.size(14.dp).background(color, CircleShape))
}
