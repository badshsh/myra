package com.example.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun isOnlineNow(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    val isOnline: Flow<Boolean> = callbackFlow {
        trySend(isOnlineNow())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(isOnlineNow())
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, callback)
        awaitClose {
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }.distinctUntilChanged()
}

fun Throwable.toFriendlyMessage(fallback: String = "Something went wrong. Please try again."): String {
    val msg = this.localizedMessage.orEmpty()
    return when {
        msg.contains("UnknownHostException", ignoreCase = true) ||
            msg.contains("Unable to resolve host", ignoreCase = true) ||
            msg.contains("network", ignoreCase = true) ||
            msg.contains("unavailable", ignoreCase = true) ->
            "No internet connection. Please check your network and try again."
        msg.contains("App Check", ignoreCase = true) ||
            msg.contains("AppCheck", ignoreCase = true) ||
            msg.contains("403", ignoreCase = true) ->
            "Firebase App Check verification failed. Wait a moment and retry on Play Services, or add your personal API key in Settings -> API Keys & Routing."
        msg.contains("Channel was closed", ignoreCase = true) ||
            msg.contains("closed by the server", ignoreCase = true) ->
            "Voice channel was closed by the server. Tap Retry to reconnect, or check Voice Model & API Key in Settings."
        msg.contains("429", ignoreCase = true) ||
            msg.contains("rate limit", ignoreCase = true) ||
            msg.contains("too many requests", ignoreCase = true) ||
            msg.contains("quota", ignoreCase = true) ||
            msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ->
            "Rate limit or quota reached right now. Wait a few seconds and retry, or check Settings -> API Keys & Routing."
        msg.contains("401", ignoreCase = true) ||
            msg.contains("API_KEY_INVALID", ignoreCase = true) ||
            msg.contains("API key not valid", ignoreCase = true) ->
            "Invalid API key. Check your key in Settings -> API Keys & Routing."
        msg.contains("timeout", ignoreCase = true) ->
            "The request timed out. Please try again."
        msg.isNotBlank() -> msg
        else -> fallback
    }
}
