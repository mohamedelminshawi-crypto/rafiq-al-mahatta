package com.rafiqalmahatta.app.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.rafiqalmahatta.app.domain.model.GeoPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class AccurateLocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float?,
    val isPrecisePermissionGranted: Boolean,
    val isStaleFallback: Boolean = false,
    val provider: String? = null
)

/**
 * Acquires the highest-accuracy fresh GPS/GNSS fix possible for "Where Am I" ("أين أنا"):
 * - Never settles immediately for a stale cached cell-tower fix (sets maxUpdateAgeMillis = 0).
 * - Samples active high-accuracy FusedLocation updates + raw Android GPS_PROVIDER in parallel
 *   for up to 7.5 seconds, exiting early as soon as a tight GNSS lock (<= 18m) is achieved.
 * - Rejects stale fixes (> 20s old) and selects the best accuracy fix observed in the window.
 */
class DeviceLocationFetcher(context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient = LocationServices.getFusedLocationProviderClient(appContext)
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFineLocationPermission() || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = locationManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            runCatching {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(true)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocationFix(): AccurateLocationFix? {
        if (!hasLocationPermission()) return null
        val hasFine = hasFineLocationPermission()

        // 1. Multi-sample active high-accuracy acquisition (Fused + raw GPS_PROVIDER in parallel)
        val freshBest = acquireBestFreshLocation(hasFine = hasFine)
        if (freshBest != null) {
            return AccurateLocationFix(
                point = GeoPoint(freshBest.latitude, freshBest.longitude),
                accuracyMeters = if (freshBest.hasAccuracy()) freshBest.accuracy else null,
                isPrecisePermissionGranted = hasFine,
                isStaleFallback = false,
                provider = freshBest.provider
            )
        }

        // 2. Last-resort fallback: last known location (marked stale if older than 2 minutes)
        val lastKnown = fetchBestLastKnownLocation(hasFine) ?: return null
        val ageMs = locationAgeMillis(lastKnown)
        return AccurateLocationFix(
            point = GeoPoint(lastKnown.latitude, lastKnown.longitude),
            accuracyMeters = if (lastKnown.hasAccuracy()) lastKnown.accuracy else null,
            isPrecisePermissionGranted = hasFine,
            isStaleFallback = ageMs > STALE_FALLBACK_THRESHOLD_MS,
            provider = lastKnown.provider
        )
    }

    suspend fun getCurrentLocation(): GeoPoint? = getCurrentLocationFix()?.point

    @SuppressLint("MissingPermission")
    private suspend fun acquireBestFreshLocation(hasFine: Boolean): Location? =
        withContext(Dispatchers.Main.immediate) {
            val startedAtNanos = SystemClock.elapsedRealtimeNanos()
            val lockTargetReached = CompletableDeferred<Location>()
            var bestLocation: Location? = null
            val lockObj = Any()

            fun considerCandidate(candidate: Location?) {
                if (candidate == null) return
                val pt = GeoPoint(candidate.latitude, candidate.longitude)
                if (!pt.isValid()) return

                // Ignore stale cached locations (> 20 seconds old)
                val ageMs = locationAgeMillis(candidate)
                if (ageMs > MAX_FRESH_LOCATION_AGE_MS) return

                val acc = if (candidate.hasAccuracy() && candidate.accuracy > 0f) candidate.accuracy else 999f
                val elapsedSinceStartMs = (SystemClock.elapsedRealtimeNanos() - startedAtNanos) / 1_000_000L

                val selectedBest: Location = synchronized(lockObj) {
                    val current = bestLocation
                    if (current == null || isBetterLocation(candidate, current)) {
                        bestLocation = candidate
                    }
                    bestLocation!!
                }

                // Exit early once we have a crisp GPS lock, or after 3s with good accuracy
                val bestAcc = if (selectedBest.hasAccuracy() && selectedBest.accuracy > 0f) selectedBest.accuracy else 999f
                val crispLock = bestAcc <= EXCELLENT_ACCURACY_METERS
                val goodAfterWarmup = elapsedSinceStartMs >= GOOD_ACCURACY_MIN_WAIT_MS && bestAcc <= GOOD_ACCURACY_METERS
                val coarseOnlyReady = !hasFine && elapsedSinceStartMs >= 1_500L && acc < 5_000f

                if ((crispLock || goodAfterWarmup || coarseOnlyReady) && !lockTargetReached.isCompleted) {
                    lockTargetReached.complete(selectedBest)
                }
            }

            val fusedCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    for (loc in result.locations) {
                        considerCandidate(loc)
                    }
                }
            }

            val gpsListener = LocationListener { loc ->
                considerCandidate(loc)
            }

            val cts = CancellationTokenSource()

            // Start active high-frequency fused updates (forces GNSS radio on)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
                .setMinUpdateIntervalMillis(250L)
                .setMaxUpdateDelayMillis(0L)
                .setGranularity(if (hasFine) Granularity.GRANULARITY_FINE else Granularity.GRANULARITY_COARSE)
                .setWaitForAccurateLocation(hasFine)
                .build()

            runCatching {
                fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            }

            // Also listen directly to raw hardware GPS_PROVIDER when Fine permission & GPS are available
            val lm = locationManager
            var registeredGpsListener = false
            if (hasFine && lm != null && runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                runCatching {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        500L,
                        0f,
                        gpsListener,
                        Looper.getMainLooper()
                    )
                    registeredGpsListener = true
                }
            }

            // Kick off a zero-cache CurrentLocationRequest in parallel as an active trigger
            val triggerJob = launch {
                val currentReq = CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setGranularity(if (hasFine) Granularity.GRANULARITY_FINE else Granularity.GRANULARITY_COARSE)
                    .setMaxUpdateAgeMillis(0L)
                    .setDurationMillis(MAX_ACQUISITION_WINDOW_MS)
                    .build()
                val single = runCatching {
                    fusedClient.getCurrentLocation(currentReq, cts.token).await()
                }.getOrNull()
                considerCandidate(single)
            }

            // Secondary early-exit watcher: if we already have a <= 35m fix by 3.2s, stop waiting
            val warmupWatcherJob = launch {
                delay(GOOD_ACCURACY_MIN_WAIT_MS)
                val current = synchronized(lockObj) { bestLocation }
                if (current != null) {
                    val acc = if (current.hasAccuracy() && current.accuracy > 0f) current.accuracy else 999f
                    if (acc <= GOOD_ACCURACY_METERS && !lockTargetReached.isCompleted) {
                        lockTargetReached.complete(current)
                    }
                }
            }

            try {
                withTimeoutOrNull(MAX_ACQUISITION_WINDOW_MS) {
                    lockTargetReached.await()
                }
            } finally {
                cts.cancel()
                triggerJob.cancel()
                warmupWatcherJob.cancel()
                runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
                if (registeredGpsListener && lm != null) {
                    runCatching { lm.removeUpdates(gpsListener) }
                }
            }

            synchronized(lockObj) { bestLocation }
        }

    @SuppressLint("MissingPermission")
    private suspend fun fetchBestLastKnownLocation(hasFine: Boolean): Location? {
        val candidates = mutableListOf<Location>()
        withTimeoutOrNull(2_000L) {
            runCatching { fusedClient.lastLocation.await() }.getOrNull()
        }?.let { candidates += it }

        val lm = locationManager
        if (lm != null) {
            if (hasFine) {
                runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                    ?.let { candidates += it }
            }
            runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                ?.let { candidates += it }
        }

        return candidates.reduceOrNull { best, next ->
            if (isBetterLocation(next, best)) next else best
        }
    }

    private fun isBetterLocation(candidate: Location, currentBest: Location): Boolean {
        val candidateAgeMs = locationAgeMillis(candidate)
        val bestAgeMs = locationAgeMillis(currentBest)

        val candidateAcc = if (candidate.hasAccuracy() && candidate.accuracy > 0f) candidate.accuracy else 999f
        val bestAcc = if (currentBest.hasAccuracy() && currentBest.accuracy > 0f) currentBest.accuracy else 999f

        // Strongly prefer fresh fixes over stale ones
        if (bestAgeMs - candidateAgeMs > 30_000L && candidateAcc <= bestAcc * 2f) return true
        if (candidateAgeMs - bestAgeMs > 30_000L) return false

        // Clearly more accurate fix wins
        if (candidateAcc + 3f < bestAcc) return true

        // Similar accuracy (within 5m): prefer hardware GPS or newer fix
        val accDiff = candidateAcc - bestAcc
        if (accDiff <= 5f) {
            val candidateIsGps = candidate.provider == LocationManager.GPS_PROVIDER
            val bestIsGps = currentBest.provider == LocationManager.GPS_PROVIDER
            if (candidateIsGps && !bestIsGps) return true
            if (candidate.elapsedRealtimeNanos > currentBest.elapsedRealtimeNanos) return true
        }
        return false
    }

    private fun locationAgeMillis(loc: Location): Long {
        val elapsedNanos = loc.elapsedRealtimeNanos
        if (elapsedNanos > 0L) {
            return ((SystemClock.elapsedRealtimeNanos() - elapsedNanos) / 1_000_000L).coerceAtLeast(0L)
        }
        return (System.currentTimeMillis() - loc.time).coerceAtLeast(0L)
    }

    companion object {
        private const val MAX_ACQUISITION_WINDOW_MS = 7_500L
        private const val GOOD_ACCURACY_MIN_WAIT_MS = 3_000L
        private const val EXCELLENT_ACCURACY_METERS = 18f
        private const val GOOD_ACCURACY_METERS = 35f
        private const val MAX_FRESH_LOCATION_AGE_MS = 20_000L
        private const val STALE_FALLBACK_THRESHOLD_MS = 120_000L
    }
}
