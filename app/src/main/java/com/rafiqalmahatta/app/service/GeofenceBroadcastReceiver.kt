package com.rafiqalmahatta.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

/**
 * Receives OS geofence entry transitions registered by [TripTrackingService] as a reliable
 * hardware-assisted backup when network/ETA is unavailable or GPS polling is throttled.
 */
class GeofenceBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w(TAG, "Geofence error code: ${event.errorCode}")
            return
        }
        if (event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER) {
            val serviceIntent = Intent(context, TripTrackingService::class.java).apply {
                action = TripTrackingService.ACTION_GEOFENCE_ENTERED
            }
            runCatching {
                ContextCompat.startForegroundService(context, serviceIntent)
            }.onFailure { err ->
                Log.w(TAG, "Foreground service delivery failed; attempting startService fallback", err)
                runCatching { context.startService(serviceIntent) }
            }
        }
    }

    companion object {
        private const val TAG = "GeofenceReceiver"
    }
}
