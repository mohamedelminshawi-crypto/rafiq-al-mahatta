package com.rafiqalmahatta.app.di

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.rafiqalmahatta.app.BuildConfig
import com.rafiqalmahatta.app.audio.AlertAudioManager
import com.rafiqalmahatta.app.audio.HapticManager
import com.rafiqalmahatta.app.data.local.RafiqDatabase
import com.rafiqalmahatta.app.data.location.AndroidGoogleGeocoderHelper
import com.rafiqalmahatta.app.data.location.DeviceLocationFetcher
import com.rafiqalmahatta.app.data.repository.ActiveTripRepository
import com.rafiqalmahatta.app.data.repository.AlertPreferencesRepository
import com.rafiqalmahatta.app.data.repository.SavedPlaceRepository
import com.rafiqalmahatta.app.data.repository.TripHistoryRepository
import com.rafiqalmahatta.app.domain.places.HybridPlaceSearchProvider
import com.rafiqalmahatta.app.domain.places.HybridReverseGeocoderProvider
import com.rafiqalmahatta.app.domain.places.LocalPlaceSearchProvider
import com.rafiqalmahatta.app.domain.places.PlacePickerProvider
import com.rafiqalmahatta.app.domain.places.ReverseGeocoderProvider
import com.rafiqalmahatta.app.domain.routing.OfflineSpeedRouteEtaProvider
import com.rafiqalmahatta.app.domain.routing.RemoteDirectionsRouteEtaProvider
import com.rafiqalmahatta.app.domain.routing.RouteEtaProvider

/**
 * Clean manual dependency injection container for offline-friendly builds and simple testability.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: RafiqDatabase = RafiqDatabase.create(appContext)

    val savedPlaceRepository = SavedPlaceRepository(database.savedPlaceDao())
    val alertPreferencesRepository = AlertPreferencesRepository(database.alertPreferencesDao())
    val tripHistoryRepository = TripHistoryRepository(database.tripHistoryDao())
    val tripContactRepository = com.rafiqalmahatta.app.data.repository.TripContactRepository(database.tripContactDao())
    val activeTripRepository = ActiveTripRepository()

    val deviceLocationFetcher = DeviceLocationFetcher(appContext)
    private val googleGeocoderHelper = AndroidGoogleGeocoderHelper(appContext)
    private val localPlaceSearchProvider = LocalPlaceSearchProvider()

    val reverseGeocoderProvider: ReverseGeocoderProvider = HybridReverseGeocoderProvider(
        localSearchProvider = localPlaceSearchProvider,
        googleReverseGeocoder = { point, preferArabic ->
            googleGeocoderHelper.reverseGeocode(point, preferArabic)
        },
        isNetworkAvailable = ::isNetworkConnected
    )

    val placePickerProvider: PlacePickerProvider = HybridPlaceSearchProvider(
        localProvider = localPlaceSearchProvider,
        googleGeocoderSearch = { query ->
            val preferArabic = com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter.isArabic(
                alertPreferencesRepository.getCurrent().language
            )
            googleGeocoderHelper.searchAddresses(query, preferArabic = preferArabic)
        },
        googlePlacesApiKey = BuildConfig.ROUTING_API_KEY,
        isNetworkAvailable = ::isNetworkConnected,
        reverseGeocodePoint = { point ->
            val lang = alertPreferencesRepository.getCurrent().language
            reverseGeocoderProvider.resolvePlaceName(point, lang, allowNetwork = true)
        }
    )

    val nearbyLandmarksProvider: com.rafiqalmahatta.app.domain.places.NearbyLandmarksProvider =
        com.rafiqalmahatta.app.domain.places.HybridNearbyLandmarksProvider(
            localSearchProvider = localPlaceSearchProvider,
            isNetworkAvailable = ::isNetworkConnected
        )

    val offlineRouteEtaProvider = OfflineSpeedRouteEtaProvider(
        isNetworkAvailable = ::isNetworkConnected
    )

    val routeEtaProvider: RouteEtaProvider = RemoteDirectionsRouteEtaProvider(
        apiKey = BuildConfig.ROUTING_API_KEY,
        fallbackProvider = offlineRouteEtaProvider
    )

    val alertAudioManager = AlertAudioManager(appContext)
    val hapticManager = HapticManager(appContext)
    val autoSmsManager = com.rafiqalmahatta.app.sms.AutoSmsManager(appContext)
    val tripSmsStateStore: com.rafiqalmahatta.app.sms.TripSmsStateStore =
        com.rafiqalmahatta.app.sms.SharedPreferencesTripSmsStateStore(appContext)
    val pendingSmsQueue: com.rafiqalmahatta.app.sms.PendingSmsQueue =
        com.rafiqalmahatta.app.sms.SharedPreferencesPendingSmsQueue(appContext)
    val appUpdateManager = com.rafiqalmahatta.app.update.AppUpdateManager(appContext)

    private fun isNetworkConnected(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
