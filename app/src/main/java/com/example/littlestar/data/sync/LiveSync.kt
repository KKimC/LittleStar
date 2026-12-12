package com.example.littlestar.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 화면이 사라질 때 Firestore 구독도 해제한다. 오프라인 작업 재개는 WorkManager도 담당한다. */
class LiveSync(
    context: Context, private val scope: CoroutineScope, private val store: FirebaseSyncStore,
    private val preferences: SyncPreferences, private val request: () -> Unit,
) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val connected = MutableStateFlow(false)
    val online = connected.asStateFlow()
    private val observing = MutableStateFlow(false)
    val listening = observing.asStateFlow()
    private var foreground = false
    private var attached: String? = null
    private var close: (() -> Unit)? = null
    private var retry: Job? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val valid = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (valid && !connected.value) request()
            connected.value = valid
        }
        override fun onLost(network: Network) { connected.value = false }
    }

    fun start() {
        if (foreground) return
        foreground = true
        manager?.registerDefaultNetworkCallback(callback)
        refresh()
    }

    fun refresh() {
        val requested = if (foreground && preferences.autoSyncEnabled) store.currentUid() else null
        if (requested != null && requested == attached && observing.value) return
        attached = requested
        retry?.cancel()
        close?.invoke()
        close = null
        observing.value = false
        if (requested == null) return
        request()
        observing.value = true
        close = store.listen(preferences.deviceId, request) {
            observing.value = false
            retry = scope.launch(Dispatchers.Main) {
                delay(60_000)
                if (foreground) refresh()
            }
        }
    }

    fun stop() {
        if (!foreground) return
        foreground = false
        manager?.unregisterNetworkCallback(callback)
        refresh()
    }
}
