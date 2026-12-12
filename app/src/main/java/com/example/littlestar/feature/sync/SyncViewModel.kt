package com.example.littlestar.feature.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.data.sync.SyncAuth
import com.example.littlestar.data.sync.SyncEngine
import com.example.littlestar.data.sync.SyncPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncUiState(
    val configured: Boolean = false,
    val signedIn: Boolean = false,
    val email: String? = null,
    val autoSync: Boolean = true,
    val lastSyncAt: Long? = null,
    val running: Boolean = false,
    val message: String? = null,
)

/** Firebase 로그인/동기화 상태 관리. */
class SyncViewModel(
    private val syncEngine: SyncEngine,
    private val syncPreferences: SyncPreferences,
    private val syncAuth: SyncAuth,
) : ViewModel() {

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    private fun readState() = SyncUiState(
        configured = syncAuth.isConfigured(),
        signedIn = syncAuth.isSignedIn(),
        email = syncAuth.email(),
        autoSync = syncPreferences.autoSyncEnabled,
        lastSyncAt = syncPreferences.lastSyncAt(),
    )

    fun signInError() {
        _state.update { it.copy(message = "Google 로그인에 실패했습니다. 계정과 연결 상태를 확인하세요.") }
    }

    fun setAutoSync(enabled: Boolean) {
        syncPreferences.autoSyncEnabled = enabled
        _state.update { it.copy(autoSync = enabled) }
    }

    fun signInWithGoogleIdToken(idToken: String) {
        viewModelScope.launch {
            syncAuth.signInWithGoogleIdToken(idToken)
                .onSuccess {
                    _state.value = readState().copy(message = "로그인되었습니다.")
                    runSync()
                }
                .onFailure { e ->
                    _state.update { it.copy(message = "로그인 실패: ${e.message}") }
                }
        }
    }

    fun signOut() {
        syncAuth.signOut()
        _state.value = readState().copy(message = "로그아웃되었습니다.")
    }

    fun syncNow() {
        viewModelScope.launch { runSync() }
    }

    /** 누락된 파일을 복구하기 위해 전체를 다시 동기화한다. */
    fun resyncAll() {
        viewModelScope.launch {
            runSync(full = true)
        }
    }

    private suspend fun runSync(full: Boolean = false) {
        if (_state.value.running) return
        if (!_state.value.configured) {
            _state.update { it.copy(message = "Firebase 설정(google-services.json)이 필요합니다.") }
            return
        }
        if (!syncAuth.isSignedIn()) {
            _state.update { it.copy(message = "로그인이 필요합니다.") }
            return
        }
        _state.update { it.copy(running = true) }
        val result = syncEngine.sync(full)
        if (result.success) {
            syncPreferences.setLastSyncAt(System.currentTimeMillis())
            _state.value = readState().copy(
                running = false,
                message = "동기화 완료 (올림 ${result.pushed} · 내려받음 ${result.pulled})",
            )
        } else {
            _state.update { it.copy(running = false, message = "동기화 실패: ${result.error}") }
        }
    }
}
