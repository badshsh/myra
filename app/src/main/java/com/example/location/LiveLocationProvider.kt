/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class DeviceLocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val cityOrArea: String = "",
    val fullAddress: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
) {
    val shortLabel: String
        get() = cityOrArea.ifBlank {
            String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        }

    fun toPromptContext(): String = buildString {
        append("[User Live Device Location: ")
        if (cityOrArea.isNotBlank()) append("$cityOrArea · ")
        if (fullAddress.isNotBlank()) append("$fullAddress · ")
        append(String.format(Locale.US, "lat=%.6f, lng=%.6f", latitude, longitude))
        accuracyMeters?.let { append(" · ±${it.toInt()}m") }
        append("]")
    }

    fun distanceKmTo(targetLat: Double, targetLng: Double): Double =
        haversineKm(latitude, longitude, targetLat, targetLng)

    companion object {
        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val earthRadiusKm = 6371.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2.0).pow(2)
            val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
            return earthRadiusKm * c
        }

        fun formatDistance(km: Double): String = when {
            km < 0.05 -> "Nearby"
            km < 1.0 -> "${(km * 1000).toInt()} m"
            km < 10.0 -> String.format(Locale.US, "%.1f km", km)
            else -> "${km.toInt()} km"
        }
    }
}

@Singleton
class LiveLocationProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(timeoutMs: Long = 8000L): Result<DeviceLocationSnapshot> {
        if (!hasLocationPermission()) {
            return Result.failure(SecurityException("Location permission is required for live location."))
        }
        return withContext(Dispatchers.IO) {
            try {
                val fusedClient = runCatching {
                    LocationServices.getFusedLocationProviderClient(context)
                }.getOrNull()

                var resolvedLocation: Location? = null

                if (fusedClient != null) {
                    val tokenSource = CancellationTokenSource()
                    val priority = if (hasFineLocationPermission()) {
                        Priority.PRIORITY_HIGH_ACCURACY
                    } else {
                        Priority.PRIORITY_BALANCED_POWER_ACCURACY
                    }
                    resolvedLocation = withTimeoutOrNull(timeoutMs) {
                        runCatching {
                            fusedClient.getCurrentLocation(priority, tokenSource.token).await()
                        }.getOrNull()
                    }
                    if (resolvedLocation == null) {
                        tokenSource.cancel()
                        resolvedLocation = withTimeoutOrNull(2500L) {
                            runCatching { fusedClient.lastLocation.await() }.getOrNull()
                        }
                    }
                }

                if (resolvedLocation == null) {
                    resolvedLocation = getBestLastKnownFromLocationManager()
                }

                if (resolvedLocation == null) {
                    return@withContext Result.failure(
                        IllegalStateException("Could not determine live location. Ensure GPS/Location is turned on.")
                    )
                }

                val address = reverseGeocode(resolvedLocation.latitude, resolvedLocation.longitude)
                val area = listOfNotNull(
                    address?.subLocality?.takeIf { it.isNotBlank() },
                    address?.locality?.takeIf { it.isNotBlank() },
                    address?.subAdminArea?.takeIf { it.isNotBlank() },
                    address?.adminArea?.takeIf { it.isNotBlank() }
                ).distinct().take(2).joinToString(", ")

                val full = address?.let { addr ->
                    (0..addr.maxAddressLineIndex)
                        .mapNotNull { idx -> addr.getAddressLine(idx)?.takeIf { it.isNotBlank() } }
                        .joinToString(", ")
                }.orEmpty()

                Result.success(
                    DeviceLocationSnapshot(
                        latitude = resolvedLocation.latitude,
                        longitude = resolvedLocation.longitude,
                        accuracyMeters = if (resolvedLocation.hasAccuracy()) resolvedLocation.accuracy else null,
                        cityOrArea = area,
                        fullAddress = full,
                        timestampMillis = System.currentTimeMillis()
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownFromLocationManager(): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }
    }

    private suspend fun reverseGeocode(lat: Double, lng: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = runCatching { Geocoder(context, Locale.getDefault()) }.getOrNull() ?: return null
        return withTimeoutOrNull(3500L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(lat, lng, 1) { addresses ->
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(lat, lng, 1)?.firstOrNull() }.getOrNull()
            }
        }
    }
}
