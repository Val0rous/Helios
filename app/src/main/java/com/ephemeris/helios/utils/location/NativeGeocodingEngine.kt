package com.ephemeris.helios.utils.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class NativeGeocodingEngine(context: Context) {

    // 1. Single shared engine for the whole app
    private val geocoder = Geocoder(context, Locale.getDefault())

    // Cache purely for Reverse Geocoding (GPS tracking)
    private var lastFetchLocation: Location? = null
    private var cachedAddress: String? = null
    private val DISTANCE_THRESHOLD_METERS = 75f

    // ========================================================================
    // FEATURE 1: REVERSE GEOCODING (Coordinates -> Street Address)
    // ========================================================================
    suspend fun getStreetAddress(location: Location): String? = withContext(Dispatchers.IO) {

        // Check the 75-meter cache first
        if (lastFetchLocation != null && cachedAddress != null) {
            if (location.distanceTo(lastFetchLocation!!) < DISTANCE_THRESHOLD_METERS) {
                return@withContext cachedAddress // Return cached string instantly
            }
        }

        // Cache busted. Fetch new data using our helper function.
        val addressList = fetchFromLocationAPI(location.latitude, location.longitude)

        // Extract the street and city safely
        val result = addressList?.firstOrNull()?.let { address ->
            val street = address.thoroughfare
            val neighborhood = address.subLocality
            val city = address.locality
            val state = address.adminArea
            val country = address.countryName

            // Build a smart, privacy-friendly string
            when {
                // 1. Street-level ("Hamilton St, London")
                street != null && city != null -> "$street, $city"
                // 2. Neighborhood-level ("Trastevere, Rome")
                neighborhood != null && city != null && neighborhood != city -> "$neighborhood, $city"
                // 3. City & State ("Perth, Western Australia")
                city != null && state != null -> "$city, $state"
                // 4. City & Country (fallback only if State data is missing in that region)
                city != null && country != null -> "$city, $country"
                // 5. Ultimate Fallback (Wilderness or ocean edges)
                else -> city ?: state ?: country ?: ""
            }
        }

        // Only update the cache if we got a valid, non-blank result back
        if (!result.isNullOrBlank()) {
            lastFetchLocation = location
            cachedAddress = result
        }

        return@withContext result
    }

    // ========================================================================
    // FEATURE 2: FORWARD GEOCODING (Search Bar -> Coordinates / Place Results)
    // ========================================================================
    suspend fun getCoordinates(query: String): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        val addressList = fetchFromLocationNameAPI(query, maxResults = 1)
        return@withContext addressList?.firstOrNull()?.let {
            Pair(it.latitude, it.longitude)
        }
    }

    suspend fun searchPlaces(query: String, maxResults: Int = 5): List<PlaceSearchResult> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@withContext emptyList()
            if (!Geocoder.isPresent()) return@withContext emptyList()

            val addressList = fetchFromLocationNameAPI(trimmed, maxResults = maxResults)
                ?: return@withContext emptyList()

            addressList.mapNotNull { address ->
                if (!address.hasLatitude() || !address.hasLongitude()) return@mapNotNull null
                buildPlaceSearchResult(
                    featureName = address.featureName,
                    thoroughfare = address.thoroughfare,
                    subThoroughfare = address.subThoroughfare,
                    subLocality = address.subLocality,
                    locality = address.locality,
                    subAdminArea = address.subAdminArea,
                    adminArea = address.adminArea,
                    countryName = address.countryName,
                    postalCode = address.postalCode,
                    addressLine0 = if (address.maxAddressLineIndex >= 0) address.getAddressLine(0) else null,
                    latitude = address.latitude,
                    longitude = address.longitude,
                )
            }.distinctBy {
                "${it.displayName.lowercase(Locale.ROOT)}|${it.secondaryText.orEmpty().lowercase(Locale.ROOT)}|${(it.latitude * 1000).toInt()}|${(it.longitude * 1000).toInt()}"
            }.take(maxResults)
        }

    // ========================================================================
    // OS COMPATIBILITY WRAPPERS
    // ========================================================================

    @Suppress("DEPRECATION")
    private suspend fun fetchFromLocationAPI(lat: Double, lon: Double): List<Address>? =
        suspendCancellableCoroutine { continuation ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // Android 13+ Explicit Listener
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(addresses)
                        }

                        // Catch the offline error and resume safely
                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    })
                } else {
                    // Android 12 and below (Must use the deprecated synchronous method)
                    if (continuation.isActive) {
                        continuation.resume(geocoder.getFromLocation(lat, lon, 1))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                if (continuation.isActive) continuation.resume(null) // Prevent app crash if network fails
            }
        }

    @Suppress("DEPRECATION")
    private suspend fun fetchFromLocationNameAPI(query: String, maxResults: Int = 1): List<Address>? =
        suspendCancellableCoroutine { continuation ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    geocoder.getFromLocationName(query, maxResults, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(addresses)
                        }

                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    })
                } else {
                    if (continuation.isActive) {
                        continuation.resume(geocoder.getFromLocationName(query, maxResults))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                if (continuation.isActive) continuation.resume(null)
            }
        }
}

/**
 * Formats an Android [Address] (from forward geocoding) into a clean [PlaceSearchResult]
 * preserving street addresses, landmarks/POIs, neighborhoods, cities, and regions while building
 * a concise [PlaceSearchResult.savedName] matching [NativeGeocodingEngine.getStreetAddress].
 */
internal fun buildPlaceSearchResult(
    featureName: String?,
    thoroughfare: String?,
    subThoroughfare: String?,
    subLocality: String?,
    locality: String?,
    subAdminArea: String?,
    adminArea: String?,
    countryName: String?,
    postalCode: String?,
    addressLine0: String?,
    latitude: Double,
    longitude: Double,
): PlaceSearchResult? {
    val cleanFeature = featureName?.trim()?.takeIf { it.isNotEmpty() }
    val cleanStreet = thoroughfare?.trim()?.takeIf { it.isNotEmpty() }
    val cleanNumber = subThoroughfare?.trim()?.takeIf { it.isNotEmpty() }
    val cleanNeighborhood = subLocality?.trim()?.takeIf { it.isNotEmpty() }
    val cleanCity = locality?.trim()?.takeIf { it.isNotEmpty() }
    val cleanSubAdmin = subAdminArea?.trim()?.takeIf { it.isNotEmpty() }
    val cleanAdmin = adminArea?.trim()?.takeIf { it.isNotEmpty() }
    val cleanCountry = countryName?.trim()?.takeIf { it.isNotEmpty() }
    val cleanPostal = postalCode?.trim()?.takeIf { it.isNotEmpty() }

    val streetWithNumber = when {
        cleanStreet != null && cleanNumber != null -> "$cleanStreet $cleanNumber"
        cleanStreet != null -> cleanStreet
        else -> null
    }

    val isNamedLandmark = cleanFeature != null &&
        !cleanFeature.equals(cleanPostal, ignoreCase = true) &&
        !cleanFeature.equals(cleanNumber, ignoreCase = true) &&
        !cleanFeature.equals(cleanStreet, ignoreCase = true) &&
        !cleanFeature.equals(streetWithNumber, ignoreCase = true) &&
        !cleanFeature.equals(cleanNeighborhood, ignoreCase = true) &&
        !cleanFeature.equals(cleanCity, ignoreCase = true) &&
        !cleanFeature.equals(cleanSubAdmin, ignoreCase = true) &&
        !cleanFeature.equals(cleanAdmin, ignoreCase = true) &&
        !cleanFeature.equals(cleanCountry, ignoreCase = true) &&
        cleanFeature.any { it.isLetter() }

    val fallbackParts = addressLine0?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    val primary = when {
        isNamedLandmark -> cleanFeature
        streetWithNumber != null -> streetWithNumber
        cleanNeighborhood != null -> cleanNeighborhood
        cleanCity != null -> cleanCity
        cleanSubAdmin != null -> cleanSubAdmin
        cleanAdmin != null -> cleanAdmin
        cleanCountry != null -> cleanCountry
        fallbackParts.isNotEmpty() -> fallbackParts.first()
        else -> return null
    }

    val secondaryCandidates = buildList {
        if (isNamedLandmark && streetWithNumber != null) add(streetWithNumber)
        if (cleanNeighborhood != null) add(cleanNeighborhood)
        if (cleanCity != null) add(cleanCity)
        if (cleanSubAdmin != null && cleanCity == null) add(cleanSubAdmin)
        if (cleanAdmin != null) add(cleanAdmin)
        if (cleanCountry != null) add(cleanCountry)
    }

    val secondaryParts = mutableListOf<String>()
    for (part in secondaryCandidates) {
        if (part.equals(primary, ignoreCase = true)) continue
        if (secondaryParts.any { it.equals(part, ignoreCase = true) }) continue
        secondaryParts.add(part)
    }
    if (secondaryParts.isEmpty() && fallbackParts.size > 1) {
        for (part in fallbackParts.drop(1)) {
            if (!part.equals(primary, ignoreCase = true) && secondaryParts.none { it.equals(part, ignoreCase = true) }) {
                secondaryParts.add(part)
            }
        }
    }

    val savedName = when {
        isNamedLandmark && cleanCity != null -> "$cleanFeature, $cleanCity"
        streetWithNumber != null && cleanCity != null -> "$streetWithNumber, $cleanCity"
        cleanNeighborhood != null && cleanCity != null && !cleanNeighborhood.equals(cleanCity, ignoreCase = true) ->
            "$cleanNeighborhood, $cleanCity"
        cleanCity != null && cleanAdmin != null && !cleanCity.equals(cleanAdmin, ignoreCase = true) ->
            "$cleanCity, $cleanAdmin"
        cleanCity != null && cleanCountry != null -> "$cleanCity, $cleanCountry"
        secondaryParts.isNotEmpty() -> "$primary, ${secondaryParts.first()}"
        else -> primary
    }

    return PlaceSearchResult(
        displayName = primary,
        secondaryText = secondaryParts.joinToString(", ").takeIf { it.isNotBlank() },
        latitude = latitude,
        longitude = longitude,
        savedName = savedName,
    )
}