package com.ottm.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ottm.app.OttmApplication
import com.ottm.app.data.model.ChatMessage
import com.ottm.app.data.model.Peer
import com.ottm.app.data.model.SosAlert
import com.ottm.app.data.model.TrailPoint
import com.ottm.app.location.TeamMeshService
import com.ottm.app.network.NearbyConnectionsManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * UI-facing state holder. Deliberately thin: [com.ottm.app.data.repository.TeamRepository]
 * (owned by [OttmApplication], shared with the always-running [TeamMeshService]) is the
 * real source of truth, so roster/chat/trail/SOS data keeps flowing here even before the
 * service binding completes. Only *commands* (send chat, raise SOS, change call sign)
 * need the live service reference, which [MainActivity] supplies via [attachService]
 * once bindService's callback fires.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app get() = getApplication<OttmApplication>()
    private val repository get() = app.repository

    val peers: StateFlow<List<Peer>> get() = repository.peers
    val chatMessages: StateFlow<List<ChatMessage>> get() = repository.chatMessages
    val trailPoints: StateFlow<List<TrailPoint>> get() = repository.trailPoints
    val activeSosAlerts: StateFlow<List<SosAlert>> get() = repository.activeSosAlerts

    private val _service = MutableStateFlow<TeamMeshService?>(null)

    val meshState: StateFlow<NearbyConnectionsManager.MeshState> =
        _service.flatMapLatest { it?.meshState ?: flowOf(NearbyConnectionsManager.MeshState.IDLE) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NearbyConnectionsManager.MeshState.IDLE)

    val connectedCount: StateFlow<Int> =
        _service.flatMapLatest { it?.connectedCount ?: flowOf(0) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _isServiceBound = MutableStateFlow(false)
    val isServiceBound: StateFlow<Boolean> = _isServiceBound.asStateFlow()

    val selfCallSign: String get() = app.identityStore.callSign
    val selfDeviceId: String get() = app.identityStore.deviceId
    val groupPassphrase: String get() = app.identityStore.groupPassphrase
    val hasCompletedSetup: Boolean get() = app.identityStore.hasCompletedSetup

    fun attachService(service: TeamMeshService) {
        _service.value = service
        _isServiceBound.value = true
    }

    fun detachService() {
        _service.value = null
        _isServiceBound.value = false
    }

    fun completeSetup(callSign: String, groupPassphrase: String) {
        app.identityStore.callSign = callSign
        app.identityStore.groupPassphrase = groupPassphrase
        app.identityStore.markSetupComplete()
    }

    fun sendChat(body: String) {
        if (body.isBlank()) return
        _service.value?.sendChat(body.trim())
    }

    fun sendSos() {
        val self = peers.value.find { it.isSelf } ?: return
        val lat = self.latitude
        val lon = self.longitude
        if (lat == null || lon == null) return // no GPS fix yet — UI should disable the button in this case
        _service.value?.sendSos(lat, lon)
    }

    fun resolveSos(alert: SosAlert) {
        _service.value?.resolveSos(alert)
    }

    fun acknowledgeSos(alert: SosAlert) {
        repository.acknowledgeSos(alert)
    }

    fun updateCallSign(callSign: String) {
        if (callSign.isBlank()) return
        _service.value?.updateCallSign(callSign.trim().uppercase())
    }
}
