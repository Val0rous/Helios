package com.ephemeris.helios.data

import com.ephemeris.helios.BuildConfig
import com.mapbox.common.MapboxOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface MapboxTokenState {
    data object Idle : MapboxTokenState
    data object Loading : MapboxTokenState
    data class Ready(val token: String, val expiresAtEpochMs: Long) : MapboxTokenState
    data class Error(val message: String) : MapboxTokenState
}

/**
 * Manages short-lived Mapbox temporary (`tk.*`) tokens minted by Helios's Cloudflare Worker.
 *
 * Tokens are cached in memory and automatically refreshed 5 minutes before expiry.
 * When `HELIOS_WORKER_URL` is not yet configured locally, falls back to `BuildConfig.MAPBOX_PUBLIC_TOKEN`.
 */
class MapboxTokenRepository(
    private val backendClient: HeliosBackendClient,
) {
    private val mutex = Mutex()

    private val _tokenState = MutableStateFlow<MapboxTokenState>(MapboxTokenState.Idle)
    val tokenState: StateFlow<MapboxTokenState> = _tokenState.asStateFlow()

    /**
     * Returns a valid Mapbox token (minting or refreshing from the Cloudflare Worker as needed)
     * and updates [MapboxOptions.accessToken] automatically.
     */
    suspend fun ensureValidToken(forceRefresh: Boolean = false): String? = mutex.withLock {
        val current = _tokenState.value
        val nowMs = System.currentTimeMillis()
        if (!forceRefresh && current is MapboxTokenState.Ready && current.expiresAtEpochMs - REFRESH_BUFFER_MS > nowMs) {
            return current.token
        }

        if (!backendClient.isConfigured) {
            val fallback = BuildConfig.MAPBOX_PUBLIC_TOKEN.trim()
            if (fallback.isNotEmpty()) {
                MapboxOptions.accessToken = fallback
                _tokenState.value = MapboxTokenState.Ready(
                    token = fallback,
                    expiresAtEpochMs = Long.MAX_VALUE,
                )
                return fallback
            }
            _tokenState.value = MapboxTokenState.Error("Mapbox token service not configured")
            return null
        }

        if (current !is MapboxTokenState.Ready) {
            _tokenState.value = MapboxTokenState.Loading
        }

        val result = backendClient.mintMapboxToken()
        return result.fold(
            onSuccess = { minted ->
                MapboxOptions.accessToken = minted.token
                _tokenState.value = MapboxTokenState.Ready(
                    token = minted.token,
                    expiresAtEpochMs = minted.expiresAtEpochMs,
                )
                minted.token
            },
            onFailure = { error ->
                if (current is MapboxTokenState.Ready && current.expiresAtEpochMs > nowMs) {
                    // Keep using existing unexpired token if transient network error during early refresh
                    current.token
                } else {
                    _tokenState.value = MapboxTokenState.Error(
                        error.message ?: "Unable to fetch Mapbox map token",
                    )
                    null
                }
            },
        )
    }

    companion object {
        private const val REFRESH_BUFFER_MS = 5 * 60 * 1000L // Refresh 5 min before 1h expiry
    }
}
