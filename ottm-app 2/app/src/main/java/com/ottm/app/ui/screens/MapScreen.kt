package com.ottm.app.ui.screens

import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ottm.app.data.model.Peer
import com.ottm.app.data.model.PeerStatus
import com.ottm.app.data.model.TrailPoint
import com.ottm.app.viewmodel.MainViewModel
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

// Fallback center used until we have a GPS fix: Kohima, Nagaland — the offline map area
// named in the OTTM brief. Replace/parameterize for other areas of operation.
private val DEFAULT_CENTER = GeoPoint(25.6751, 94.1086)
private const val DEFAULT_ZOOM = 15.0

@Composable
fun MapScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val peers by viewModel.peers.collectAsState()
    val trailPoints by viewModel.trailPoints.collectAsState()
    var followSelf by remember { mutableStateOf(true) }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                MapView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setMultiTouchControls(true)
                    // Offline-only: never attempt a network tile fetch. Tiles are served
                    // solely from archive files (.mbtiles/.sqlite/.zip) placed in the
                    // configured osmdroid tile cache directory — see README for how to
                    // stage an offline Kohima tile pack there before a field exercise.
                    setUseDataConnection(false)
                    controller.setZoom(DEFAULT_ZOOM)
                    controller.setCenter(DEFAULT_CENTER)
                }
            },
            update = { mapView ->
                mapView.overlays.clear()

                // Breadcrumb trails, one polyline per team member.
                val byOwner: Map<String, List<TrailPoint>> = trailPoints.groupBy { it.ownerId }
                byOwner.forEach { (_, points) ->
                    if (points.size < 2) return@forEach
                    val polyline = Polyline().apply {
                        outlinePaint.color = AndroidColor.parseColor("#D98E2C")
                        outlinePaint.strokeWidth = 6f
                        setPoints(points.sortedBy { it.timestampEpochMs }.map { GeoPoint(it.latitude, it.longitude) })
                    }
                    mapView.overlays.add(polyline)
                }

                // Team member markers.
                peers.forEach { peer -> addPeerMarker(mapView, peer) }

                if (followSelf) {
                    peers.find { it.isSelf }?.let { self ->
                        if (self.latitude != null && self.longitude != null) {
                            mapView.controller.animateTo(GeoPoint(self.latitude, self.longitude))
                        }
                    }
                }

                mapView.invalidate()
            },
        )

        FloatingActionButton(
            onClick = { followSelf = true },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
        ) {
            Icon(Icons.Filled.MyLocation, contentDescription = "Center on my location")
        }
    }
}

private fun addPeerMarker(mapView: MapView, peer: Peer) {
    val lat = peer.latitude ?: return
    val lon = peer.longitude ?: return
    val marker = Marker(mapView).apply {
        position = GeoPoint(lat, lon)
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        title = if (peer.isSelf) "${peer.callSign} (you)" else peer.callSign
        snippet = when (peer.status) {
            PeerStatus.SOS -> "SOS — EMERGENCY"
            PeerStatus.OFFLINE -> "Last known position (offline)"
            else -> if (peer.hopCount > 0) "Relayed · ${peer.hopCount} hop(s)" else "Direct connection"
        }
    }
    mapView.overlays.add(marker)
}
