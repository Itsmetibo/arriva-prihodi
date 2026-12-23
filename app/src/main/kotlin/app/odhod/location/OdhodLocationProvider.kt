package app.odhod.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class UserLocation(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float,
    val timeEpochMs: Long,
)

/**
 * Pure platform location provider using [LocationManager] + [LocationManagerCompat] ONLY
 * (zero Google Play Services dependencies).
 *
 * On Android 12+ (API 31+) includes platform `LocationManager.FUSED_PROVIDER` and races all
 * enabled providers in parallel so indoor fixes on Realme / Xiaomi / Huawei / Pixel phones return
 * quickly instead of stalling 5 s sequentially on GPS.
 */
class OdhodLocationProvider(private val context: Context) {

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isOnline(): Boolean {
        val airplaneOn = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)
        if (airplaneOn) return false

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun observeIsOnline(): Flow<Boolean> = callbackFlow {
        trySend(isOnline())
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isOnline())
            }

            override fun onLost(network: Network) {
                trySend(isOnline())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(isOnline())
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(timeoutMs: Long = 5_000L): UserLocation? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        val cached = bestLastKnownLocation(lm)
        val nowMs = System.currentTimeMillis()
        if (cached != null && nowMs - cached.time <= FRESH_CACHE_MAX_AGE_MS) {
            return cached.toUserLocation()
        }

        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.distinct().filter { provider ->
            runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        }

        if (candidates.isNotEmpty()) {
            val raced = raceProviders(lm, candidates, timeoutMs)
            if (raced != null) return raced.toUserLocation()
        }

        // Re-check lastKnown after provider attempts (e.g. emulator geo fix just arrived)
        return (bestLastKnownLocation(lm) ?: cached)?.toUserLocation()
    }

    /**
     * Races all enabled location providers concurrently:
     * - Returns immediately on the first accurate fix (`<= 100 m`).
     * - If a coarser fix arrives first (e.g. network cell/Wi-Fi indoors), waits up to
     *   [FINE_FIX_GRACE_MS] for a sharper GPS/fused fix, then returns the best fix obtained.
     */
    private class FixResult(val location: Location?)

    private suspend fun raceProviders(
        lm: LocationManager,
        providers: List<String>,
        timeoutMs: Long,
    ): Location? = coroutineScope {
        val channel = Channel<FixResult>(capacity = providers.size)
        val jobs = providers.map { provider ->
            launch {
                val loc = requestSingleFix(lm, provider)
                channel.trySend(FixResult(loc))
            }
        }
        var best: Location? = null
        var remaining = providers.size
        val deadlineMs = System.currentTimeMillis() + timeoutMs
        try {
            while (remaining > 0) {
                val now = System.currentTimeMillis()
                val leftMs = if (best != null) {
                    minOf(deadlineMs - now, FINE_FIX_GRACE_MS)
                } else {
                    deadlineMs - now
                }
                if (leftMs <= 0L) break

                val result = withTimeoutOrNull(leftMs) { channel.receive() } ?: break
                remaining--
                val next = result.location
                if (next != null) {
                    val updated = if (best == null || isBetterFix(next, best)) next else best
                    best = updated
                    if (updated.hasAccuracy() && updated.accuracy <= GOOD_ACCURACY_METERS) {
                        break
                    }
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
            channel.close()
        }
        best
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnownLocation(lm: LocationManager): Location? {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || isBetterFix(loc, best)) {
                best = loc
            }
        }
        return best
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleFix(
        lm: LocationManager,
        provider: String,
    ): Location? = suspendCancellableCoroutine { cont ->
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(
                lm,
                provider,
                signal,
                ContextCompat.getMainExecutor(context),
            ) { location ->
                if (cont.isActive) {
                    cont.resume(location)
                }
            }
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(null)
        }
    }

    private fun Location.toUserLocation(): UserLocation = UserLocation(
        lat = latitude,
        lon = longitude,
        accuracyMeters = accuracy,
        timeEpochMs = time,
    )

    companion object {
        private const val FRESH_CACHE_MAX_AGE_MS = 30_000L
        private const val GOOD_ACCURACY_METERS = 100f
        private const val FINE_FIX_GRACE_MS = 1_500L

        internal fun isBetterFix(candidate: Location, current: Location): Boolean {
            val timeDelta = candidate.time - current.time
            if (timeDelta > 60_000L) return true
            if (timeDelta < -60_000L) return false
            if (candidate.hasAccuracy() && current.hasAccuracy()) {
                return candidate.accuracy < current.accuracy
            }
            return timeDelta >= 0L
        }
    }
}
