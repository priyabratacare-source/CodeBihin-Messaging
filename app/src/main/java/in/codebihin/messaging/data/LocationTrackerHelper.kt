package `in`.codebihin.messaging.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Reliable location fetcher for all Android devices (including Infinix Smart 6 HD / Android Go).
 * Tries recent last-known fix first, then GPS (5s), then Network (5s), then older last-known fix,
 * so both in-chat live location and `internal_map` Owner tracking stay smooth indoors and outdoors.
 */
object LocationTrackerHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasBackgroundLocationPermission(context: Context): Boolean {
        if (!hasLocationPermission(context)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isLocationServicesEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { lm.isLocationEnabled }.getOrDefault(false)
        } else {
            runCatching {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    fun getLocationStatus(context: Context): Pair<String, String> {
        if (!hasLocationPermission(context)) {
            return "DENIED" to "Location permission not granted"
        }
        if (!isLocationServicesEnabled(context)) {
            return "GPS_OFF" to "Device GPS / Location toggle is OFF"
        }
        return if (hasBackgroundLocationPermission(context)) {
            "ALL_TIME" to ""
        } else {
            "WHILE_USING" to "Foreground only (enable Allow all the time for background)"
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getBestLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        // If we have a recent fix (< 2 minutes old), return it immediately
        if (best != null && (System.currentTimeMillis() - best.time) < 120_000L) {
            return best
        }

        // Try GPS first (5s) for outdoor precision, then Network (5s) for fast indoor lock
        val gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val netEnabled = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)

        if (gpsEnabled) {
            val freshGps = withTimeoutOrNull(5_000L) {
                requestSingleFix(lm, LocationManager.GPS_PROVIDER)
            }
            if (freshGps != null) return freshGps
        }
        if (netEnabled) {
            val freshNet = withTimeoutOrNull(5_000L) {
                requestSingleFix(lm, LocationManager.NETWORK_PROVIDER)
            }
            if (freshNet != null) return freshNet
        }
        // Fall back to older cached fix so indoor devices don't stay blank
        return best
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleFix(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cs = CancellationSignal()
                cont.invokeOnCancellation { cs.cancel() }
                runCatching {
                    lm.getCurrentLocation(provider, cs, { it.run() }) { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
                runCatching {
                    lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    /**
     * Syncs device coordinates into Supabase `live_locations` (`room_id = 'internal_map'`).
     * Returns empty string on success, or a concise diagnostic reason when skipped/failed.
     */
    suspend fun syncInternalMap(context: Context, uid: String, displayName: String): String {
        if (uid.isBlank()) return "Not signed in"
        val (status, err) = getLocationStatus(context)
        if (status == "DENIED" || status == "GPS_OFF") return err
        val loc = getBestLocation(context) ?: return "Waiting for GPS/Network lock"
        SupabaseHelper.upsertLiveLocation(
            roomId = "internal_map",
            userId = uid,
            displayName = displayName.ifBlank { uid },
            latitude = loc.latitude,
            longitude = loc.longitude,
            durationMinutes = 120,
            active = true
        )
        return ""
    }
}
