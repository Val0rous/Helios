package com.ephemeris.helios.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.ephemeris.helios.BuildConfig
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.IntegrityTokenRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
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

enum class StreetImageryProvider(val displayName: String) {
    PANORAMAX("Panoramax"),
    MAPILLARY("Mapillary"),
}

enum class StreetImagerySourcePreference(val displayName: String) {
    AUTO("Auto"),
    PANORAMAX("Panoramax"),
    MAPILLARY("Mapillary"),
}

data class StreetImageryItem(
    val provider: StreetImageryProvider,
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    val headingDeg: Double?,
    val isPano: Boolean,
    val imageUrl: String,
    val thumbUrl: String?,
    val capturedAt: String?,
    val attribution: String,
)

data class StreetImageryResponse(
    val best: StreetImageryItem?,
    val candidates: List<StreetImageryItem>,
    val panoramaxStatus: String,
    val mapillaryStatus: String,
)

/**
 * Selects and ranks Panoramax / Mapillary street-level candidates with geographical
 * best-coverage defaults in [StreetImagerySourcePreference.AUTO] mode.
 */
object StreetImagerySelector {

    private const val AUTO_DISTANCE_TIE_TOLERANCE_M = 35.0

    /**
     * Returns the regionally strongest default provider for [StreetImagerySourcePreference.AUTO]:
     * - **Panoramax** across France, Benelux, Switzerland & French overseas territories (dense IGN + OSM 360° coverage).
     * - **Mapillary** across the rest of the globe (Americas, UK/Ireland, Nordics, Italy/Spain/Germany, Asia-Pacific, Africa).
     */
    fun preferredAutoProviderForLocation(
        latitude: Double,
        longitude: Double,
    ): StreetImageryProvider {
        val inFranceCore = latitude in 41.3..51.5 && longitude in -5.5..10.5
        val inFrenchAntilles = latitude in 14.3..16.6 && longitude in -61.9..-60.7
        val inReunion = latitude in -21.5..-20.8 && longitude in 55.1..55.9
        val inMayotte = latitude in -13.1..-12.6 && longitude in 44.9..45.4
        val inFrenchGuiana = latitude in 2.0..5.9 && longitude in -54.7..-51.5

        return if (inFranceCore || inFrenchAntilles || inReunion || inMayotte || inFrenchGuiana) {
            StreetImageryProvider.PANORAMAX
        } else {
            StreetImageryProvider.MAPILLARY
        }
    }

    fun rankCandidates(
        candidates: List<StreetImageryItem>,
        latitude: Double,
        longitude: Double,
        preference: StreetImagerySourcePreference,
    ): List<StreetImageryItem> {
        val filtered = when (preference) {
            StreetImagerySourcePreference.AUTO -> candidates
            StreetImagerySourcePreference.PANORAMAX ->
                candidates.filter { it.provider == StreetImageryProvider.PANORAMAX }
            StreetImagerySourcePreference.MAPILLARY ->
                candidates.filter { it.provider == StreetImageryProvider.MAPILLARY }
        }
        if (filtered.size <= 1) return filtered

        val preferredAuto = preferredAutoProviderForLocation(latitude, longitude)
        return filtered.sortedWith { a, b ->
            if (a.isPano != b.isPano) {
                return@sortedWith if (a.isPano) -1 else 1
            }
            if (
                preference == StreetImagerySourcePreference.AUTO &&
                a.provider != b.provider &&
                kotlin.math.abs(a.distanceMeters - b.distanceMeters) <= AUTO_DISTANCE_TIE_TOLERANCE_M
            ) {
                return@sortedWith if (a.provider == preferredAuto) -1 else 1
            }
            val distCmp = a.distanceMeters.compareTo(b.distanceMeters)
            if (distCmp != 0) return@sortedWith distCmp
            if (a.provider != b.provider) {
                return@sortedWith if (a.provider == preferredAuto) -1 else 1
            }
            0
        }
    }
}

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

    /**
     * Queries the Helios Cloudflare Worker `/v1/street-imagery` endpoint which aggregates
     * Panoramax (public) and Mapillary (Worker-side secret) street-level 360° panoramas
     * and directional photos without embedding any API credentials in the APK.
     */
    suspend fun fetchStreetImagery(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = 150,
    ): Result<StreetImageryResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(isConfigured) { "Helios Worker URL is not configured" }
            val authHeaders = buildAuthHeaders()
            val latStr = String.format(Locale.US, "%.6f", latitude)
            val lonStr = String.format(Locale.US, "%.6f", longitude)
            val clampedRadius = radiusMeters.coerceIn(25, 500)
            val endpoint = "$baseUrl/v1/street-imagery?lat=$latStr&lon=$lonStr&radius=$clampedRadius"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = STREET_IMAGERY_TIMEOUT_MS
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
                    val isHtmlBlock = body.trimStart().startsWith("<", ignoreCase = true)
                    val msg = if (isHtmlBlock) {
                        "Street imagery blocked by edge firewall (HTTP $code)"
                    } else {
                        extractErrorMessage(body) ?: "Street imagery HTTP $code"
                    }
                    throw IllegalStateException(msg)
                }

                parseStreetImageryJson(body)
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Downloads and decodes a street-level panorama or directional photo from a signed
     * Panoramax or Mapillary CDN URL, safely downsampling to stay within GL texture limits.
     */
    suspend fun downloadStreetImageryBitmap(
        imageUrl: String,
        maxWidthPx: Int = MAX_PANO_WIDTH_PX,
        maxHeightPx: Int = MAX_PANO_HEIGHT_PX,
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageUrl.startsWith("https://")) { "Invalid street imagery URL" }
            val conn = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = TIMEOUT_MS
                readTimeout = IMAGE_DOWNLOAD_TIMEOUT_MS
                setRequestProperty("Accept", "image/jpeg,image/webp,image/*")
                setRequestProperty("User-Agent", "Helios/Android")
            }

            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Image download HTTP $code")
                }

                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) {
                            throw IllegalStateException("Panorama image exceeds size limit")
                        }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }

                if (bytes.isEmpty()) {
                    throw IllegalStateException("Empty image payload")
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalStateException("Unsupported panorama image format")
                }

                var sampleSize = 1
                while (
                    (bounds.outWidth / sampleSize) > maxWidthPx ||
                    (bounds.outHeight / sampleSize) > maxHeightPx
                ) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                    ?: throw IllegalStateException("Failed to decode panorama bitmap")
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
        private const val STREET_IMAGERY_TIMEOUT_MS = 14_000
        private const val IMAGE_DOWNLOAD_TIMEOUT_MS = 18_000
        private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024
        private const val MAX_PANO_WIDTH_PX = 4096
        private const val MAX_PANO_HEIGHT_PX = 2048
        private const val DEFAULT_TOKEN_TTL_MS = 60 * 60 * 1000L
        private const val HEADER_PLATFORM = "X-Helios-Platform"
        private const val HEADER_DEV_SECRET = "X-Helios-Dev-Secret"
        private const val HEADER_INTEGRITY_TOKEN = "X-Helios-Integrity-Token"
        private const val HEADER_NONCE = "X-Helios-Nonce"

        internal fun parseStreetImageryJson(body: String): StreetImageryResponse {
            val root = Json.parseToJsonElement(body) as? JsonObject
                ?: throw IllegalStateException("Malformed street imagery response")

            val candidates = (root["candidates"] as? JsonArray)
                ?.mapNotNull { el -> (el as? JsonObject)?.let(::parseStreetImageryItem) }
                .orEmpty()
            val best = (root["best"] as? JsonObject)?.let(::parseStreetImageryItem)
                ?: candidates.firstOrNull()
            val sources = root["sources"] as? JsonObject
            val panoramaxStatus = (sources?.get("panoramax") as? JsonPrimitive)?.contentOrNull ?: "unknown"
            val mapillaryStatus = (sources?.get("mapillary") as? JsonPrimitive)?.contentOrNull ?: "unknown"

            return StreetImageryResponse(
                best = best,
                candidates = candidates,
                panoramaxStatus = panoramaxStatus,
                mapillaryStatus = mapillaryStatus,
            )
        }

        private fun parseStreetImageryItem(obj: JsonObject): StreetImageryItem? {
            val providerRaw = (obj["provider"] as? JsonPrimitive)?.contentOrNull?.lowercase(Locale.US)
                ?: return null
            val provider = when (providerRaw) {
                "panoramax" -> StreetImageryProvider.PANORAMAX
                "mapillary" -> StreetImageryProvider.MAPILLARY
                else -> return null
            }
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val lat = (obj["lat"] as? JsonPrimitive)?.doubleOrNull ?: return null
            val lon = (obj["lon"] as? JsonPrimitive)?.doubleOrNull ?: return null
            val distanceMeters = (obj["distanceMeters"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val headingDeg = (obj["headingDeg"] as? JsonPrimitive)?.doubleOrNull
            val isPano = (obj["isPano"] as? JsonPrimitive)?.booleanOrNull ?: false
            val imageUrl = (obj["imageUrl"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("https://") }
                ?: return null
            val thumbUrl = (obj["thumbUrl"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("https://") }
            val capturedAt = (obj["capturedAt"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val attribution = (obj["attribution"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "© ${provider.displayName} contributors"

            return StreetImageryItem(
                provider = provider,
                id = id,
                latitude = lat,
                longitude = lon,
                distanceMeters = distanceMeters,
                headingDeg = headingDeg,
                isPano = isPano,
                imageUrl = imageUrl,
                thumbUrl = thumbUrl,
                capturedAt = capturedAt,
                attribution = attribution,
            )
        }
    }
}
