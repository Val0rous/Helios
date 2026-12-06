package com.ephemeris.helios.data

import android.content.Context
import android.util.Base64
import com.ephemeris.helios.BuildConfig
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class MintedMapboxToken(
    val token: String,
    val expiresAtEpochMs: Long,
)

/**
 * Client for Helios's Cloudflare Worker (`helios-api`), which keeps WeatherAPI and
 * Mapbox token-minter secrets off-device and verifies client integrity.
 *
 * Authentication:
 * - Debug builds with `HELIOS_WORKER_DEV_SECRET` configured send `X-Helios-Dev-Secret`
 *   (strictly omitted from release APKs by Gradle).
 * - Release builds (or debug builds without dev secret) request a fresh Google Play
 *   Integrity token bound to a cryptographic nonce.
 */
class HeliosBackendClient(
    private val context: Context,
) {
    private val baseUrl: String = BuildConfig.HELIOS_WORKER_URL.trim().trimEnd('/')
    private val secureRandom = SecureRandom()

    val isConfigured: Boolean
        get() = baseUrl.startsWith("https://") || (BuildConfig.DEBUG && baseUrl.startsWith("http://"))

    suspend fun fetchWeatherForecast(
        latitude: Double,
        longitude: Double,
    ): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(isConfigured) { "Helios Worker URL is not configured" }
            val authHeaders = buildAuthHeaders()
            val latStr = String.format(Locale.US, "%.4f", latitude)
            val lonStr = String.format(Locale.US, "%.4f", longitude)
            val endpoint = "$baseUrl/v1/weather?lat=$latStr&lon=$lonStr"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                authHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }

            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.use { s ->
                    BufferedReader(InputStreamReader(s)).readText()
                }.orEmpty()

                if (code !in 200..299) {
                    throw IllegalStateException(extractErrorMessage(body) ?: "Weather service HTTP $code")
                }

                WeatherApiClient.parseForecastJson(body, latitude, longitude, System.currentTimeMillis())
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun mintMapboxToken(): Result<MintedMapboxToken> = withContext(Dispatchers.IO) {
        runCatching {
            require(isConfigured) { "Helios Worker URL is not configured" }
            val authHeaders = buildAuthHeaders()
            val endpoint = "$baseUrl/v1/mapbox-token"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                authHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }

            try {
                conn.outputStream.use { it.write("{}".toByteArray()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.use { s ->
                    BufferedReader(InputStreamReader(s)).readText()
                }.orEmpty()

                if (code !in 200..299) {
                    throw IllegalStateException(extractErrorMessage(body) ?: "Mapbox token service HTTP $code")
                }

                val root = Json.parseToJsonElement(body) as? JsonObject
                    ?: throw IllegalStateException("Malformed Mapbox token response")
                val token = (root["token"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val expiresAt = (root["expiresAtEpochMs"] as? JsonPrimitive)?.longOrNull
                    ?: (System.currentTimeMillis() + DEFAULT_TOKEN_TTL_MS)

                if (token.isEmpty()) {
                    throw IllegalStateException("Empty Mapbox token returned")
                }
                MintedMapboxToken(token = token, expiresAtEpochMs = expiresAt)
            } finally {
                conn.disconnect()
            }
        }
    }

    private suspend fun buildAuthHeaders(): Map<String, String> {
        val devSecret = if (BuildConfig.DEBUG) BuildConfig.HELIOS_WORKER_DEV_SECRET.trim() else ""
        if (devSecret.isNotEmpty()) {
            return mapOf(
                HEADER_PLATFORM to "android",
                HEADER_DEV_SECRET to devSecret,
            )
        }

        val nonce = generateNonce()
        val integrityToken = requestPlayIntegrityToken(nonce)
        return mapOf(
            HEADER_PLATFORM to "android",
            HEADER_INTEGRITY_TOKEN to integrityToken,
            HEADER_NONCE to nonce,
        )
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private suspend fun requestPlayIntegrityToken(nonce: String): String =
        suspendCancellableCoroutine { cont ->
            val manager = IntegrityManagerFactory.create(context.applicationContext)
            val requestBuilder = IntegrityTokenRequest.builder().setNonce(nonce)
            if (BuildConfig.PLAY_CLOUD_PROJECT_NUMBER > 0L) {
                requestBuilder.setCloudProjectNumber(BuildConfig.PLAY_CLOUD_PROJECT_NUMBER)
            }
            manager.requestIntegrityToken(requestBuilder.build())
                .addOnSuccessListener { response ->
                    if (cont.isActive) {
                        cont.resume(response.token())
                    }
                }
                .addOnFailureListener { error ->
                    if (cont.isActive) {
                        cont.resumeWithException(error)
                    }
                }
        }

    private fun extractErrorMessage(body: String): String? = runCatching {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return@runCatching null
        val errorEl = root["error"]
        when (errorEl) {
            is JsonPrimitive -> errorEl.contentOrNull?.takeIf { it.isNotBlank() }
            is JsonObject -> (errorEl["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            else -> null
        }
    }.getOrNull()

    companion object {
        private const val TIMEOUT_MS = 10_000
        private const val DEFAULT_TOKEN_TTL_MS = 60 * 60 * 1000L
        private const val HEADER_PLATFORM = "X-Helios-Platform"
        private const val HEADER_DEV_SECRET = "X-Helios-Dev-Secret"
        private const val HEADER_INTEGRITY_TOKEN = "X-Helios-Integrity-Token"
        private const val HEADER_NONCE = "X-Helios-Nonce"
    }
}
