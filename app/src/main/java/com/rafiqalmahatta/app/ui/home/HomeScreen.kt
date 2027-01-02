package com.rafiqalmahatta.app.ui.home

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsTransit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.geo.GeoMath
import com.rafiqalmahatta.app.domain.model.AppLanguage
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.PlaceSearchResult
import com.rafiqalmahatta.app.domain.model.PlaceSearchSource
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.domain.model.TripState
import com.rafiqalmahatta.app.domain.model.WhereAmIResult
import com.rafiqalmahatta.app.domain.places.NearbyLandmark
import com.rafiqalmahatta.app.domain.places.NearbyLandmarksResult
import com.rafiqalmahatta.app.ui.accessibility.AccessibleChoiceTile
import com.rafiqalmahatta.app.ui.accessibility.AccessibleDropdownSelector
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.AccessibleSectionHeader
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.accessibility.shareLocationViaIntent
import kotlinx.coroutines.launch

/**
 * Tab 1 — Search, Instant "Where Am I" ("أين أنا"), and "Nearby Landmarks" ("المعالم القريبة") Screen.
 * Opens first on app launch with side-by-side "أين أنا الآن؟" and "المعالم القريبة" buttons,
 * active trip banner, Google Maps + Photon + Nominatim multi-source search bar, map link pasting/sharing,
 * voice search, and quick favorites.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchHomeScreen(
    isArabic: Boolean,
    isDarkTheme: Boolean,
    savedPlaces: List<SavedPlace>,
    searchQuery: String,
    searchResults: List<PlaceSearchResult>,
    isSearching: Boolean,
    tripState: TripState,
    hasLocationPermission: Boolean,
    hasFineLocationPermission: Boolean = hasLocationPermission,
    whereAmIResult: WhereAmIResult?,
    isLocatingWhereAmI: Boolean,
    whereAmIError: String?,
    nearbyLandmarksResult: NearbyLandmarksResult? = null,
    isLocatingNearbyLandmarks: Boolean = false,
    nearbyLandmarksError: String? = null,
    sharedLocationNotice: String? = null,
    focusHomeTitleTrigger: Int = 0,
    appUpdateState: com.rafiqalmahatta.app.update.AppUpdateState = com.rafiqalmahatta.app.update.AppUpdateState.Idle,
    updateNotificationsEnabled: Boolean = true,
    dismissedUpdateVersion: String? = null,
    onDownloadUpdate: (com.rafiqalmahatta.app.update.AppReleaseInfo) -> Unit = {},
    onInstallPreparedApk: (java.io.File) -> Boolean = { false },
    onDismissUpdateForSession: (String) -> Unit = {},
    onClearSharedLocationNotice: () -> Unit = {},
    onLocateAndSpeakWhereAmI: () -> Unit,
    onSaveWhereAmIToFavorites: () -> Unit,
    onLocateAndSpeakNearbyLandmarks: () -> Unit = {},
    onDismissNearbyLandmarks: () -> Unit = {},
    onSelectNearbyLandmark: (NearbyLandmark) -> Unit = {},
    onSaveNearbyLandmarkToFavorites: (NearbyLandmark) -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onTriggerImmediateSearch: () -> Unit,
    onPasteLinkFromClipboard: (String) -> Unit = onSearchQueryChange,
    onSelectSavedPlace: (SavedPlace) -> Unit,
    onSelectSearchResult: (PlaceSearchResult) -> Unit,
    onSaveSearchResultToFavorites: (PlaceSearchResult) -> Unit,
    onCaptureCurrentGps: suspend () -> Pair<GeoPoint, String>? = { null },
    onAddManualPlace: (name: String, address: String, lat: Double, lng: Double, category: PlaceCategory, leadMinutes: Int, isFavorite: Boolean) -> Unit,
    onToggleDarkMode: () -> Unit,
    onOpenActiveTrip: () -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val clipboardManager = LocalClipboardManager.current
    val homeTitleFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var showAddPlaceDialog by remember { mutableStateOf(false) }
    var showUpdateDetailsDialog by remember { mutableStateOf<com.rafiqalmahatta.app.update.AppReleaseInfo?>(null) }
    var askedFineLocationUpgrade by remember { mutableStateOf(false) }
    var pendingLocationAction by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(focusHomeTitleTrigger) {
        if (focusHomeTitleTrigger > 0) {
            runCatching { homeTitleFocusRequester.requestFocus() }
        }
    }

    val dismissKeyboard: () -> Unit = {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    val performSearchAndHideKeyboard: () -> Unit = {
        dismissKeyboard()
        onTriggerImmediateSearch()
    }

    val whereAmIPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val action = pendingLocationAction
        pendingLocationAction = null
        if (granted || hasLocationPermission) {
            if (action == "nearby_landmarks") {
                onLocateAndSpeakNearbyLandmarks()
            } else {
                onLocateAndSpeakWhereAmI()
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    localized(
                        isArabic,
                        "يرجى منح إذن الموقع لمعرفة موقعك والمعالم القريبة.",
                        "Please grant location permission to locate yourself and nearby landmarks."
                    )
                )
            }
        }
    }

    val triggerWithLocationPermission: (String, () -> Unit) -> Unit = { actionKey, onGranted ->
        val shouldRequestFine = !hasFineLocationPermission && !askedFineLocationUpgrade
        if (!hasLocationPermission || shouldRequestFine) {
            askedFineLocationUpgrade = true
            pendingLocationAction = actionKey
            whereAmIPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            onGranted()
        }
    }

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onSearchQueryChange(spoken)
            }
        }
    }

    val quickFavorites = remember(savedPlaces) { savedPlaces.filter { it.isFavorite }.take(4) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = localized(isArabic, "رفيق المحطة — البحث", "Rafiq Al-Mahatta — Search"),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier
                            .let { mod ->
                                importFocusModifier(mod, homeTitleFocusRequester)
                            }
                            .semantics { heading() }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                actions = {
                    IconButton(
                        onClick = onToggleDarkMode,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics {
                                contentDescription = if (isDarkTheme) {
                                    localized(isArabic, "الوضع الفاتح", "Light Mode")
                                } else {
                                    localized(isArabic, "الوضع الداكن", "Dark Mode")
                                }
                            }
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 0. Accessible App Update Banner (when automatic startup check finds a newer version)
            if (updateNotificationsEnabled) {
                when (val upd = appUpdateState) {
                    is com.rafiqalmahatta.app.update.AppUpdateState.UpdateAvailable -> {
                        if (dismissedUpdateVersion != upd.release.versionName) {
                            item(key = "app_update_banner") {
                                val sizeText = com.rafiqalmahatta.app.update.AppUpdateParser
                                    .formatFileSize(upd.release.apkSizeBytes, isArabic)
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(14.dp)
                                    ) {
                                        Text(
                                            text = localized(
                                                isArabic,
                                                "يتوفر تحديث جديد لتطبيق رفيق المحطة",
                                                "New Update Available for Rafiq Al-Mahatta"
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.semantics { heading() }
                                        )
                                        Text(
                                            text = localized(
                                                isArabic,
                                                "الإصدار الحالي: ${com.rafiqalmahatta.app.BuildConfig.VERSION_NAME} • الإصدار الجديد: ${upd.release.versionName}" +
                                                    if (sizeText != null) " • الحجم: $sizeText" else "",
                                                "Current: v${com.rafiqalmahatta.app.BuildConfig.VERSION_NAME} • New: v${upd.release.versionName}" +
                                                    if (sizeText != null) " • Size: $sizeText" else ""
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Button(
                                                onClick = { onDownloadUpdate(upd.release) },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text(localized(isArabic, "تنزيل التحديث", "Download"))
                                            }
                                            OutlinedButton(
                                                onClick = { showUpdateDetailsDialog = upd.release },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 48.dp)
                                            ) {
                                                Text(localized(isArabic, "عرض التفاصيل", "Details"))
                                            }
                                        }
                                        TextButton(
                                            onClick = { onDismissUpdateForSession(upd.release.versionName) },
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text(localized(isArabic, "تذكيري لاحقًا", "Remind Me Later"))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is com.rafiqalmahatta.app.update.AppUpdateState.Downloading -> {
                        item(key = "app_update_downloading") {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Text(
                                        text = if (upd.progressPercent >= 0) {
                                            localized(isArabic, "جارٍ تنزيل التحديث (${upd.release.versionName}): ${upd.progressPercent}%", "Downloading update (${upd.release.versionName}): ${upd.progressPercent}%")
                                        } else {
                                            localized(isArabic, "جارٍ تنزيل التحديث (${upd.release.versionName})...", "Downloading update (${upd.release.versionName})...")
                                        },
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    if (upd.progressPercent >= 0) {
                                        LinearProgressIndicator(
                                            progress = { upd.progressPercent / 100f },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                    is com.rafiqalmahatta.app.update.AppUpdateState.ReadyToInstall -> {
                        item(key = "app_update_ready") {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Text(
                                        text = if (upd.deferredForActiveTrip) {
                                            localized(
                                                isArabic,
                                                "اكتمل تنزيل التحديث (${upd.release.versionName}) وتم تأجيل التثبيت حتى انتهاء الرحلة النشطة.",
                                                "Update (${upd.release.versionName}) downloaded and deferred until your active trip finishes."
                                            )
                                        } else {
                                            localized(
                                                isArabic,
                                                "اكتمل تنزيل التحديث (${upd.release.versionName}) وجاهز للتثبيت.",
                                                "Update (${upd.release.versionName}) is ready to install."
                                            )
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Button(
                                        onClick = { onInstallPreparedApk(upd.apkFile) },
                                        enabled = tripState !is TripState.Active,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(localized(isArabic, "متابعة التثبيت الآن", "Proceed to Install"))
                                    }
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }

            // 1. Top Row: "المعالم القريبة" on the Right & "أين أنا الآن؟" on the Left (matching RTL/LTR visual positions)
            item(key = "where_am_i") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val renderWhereAmIButton: @Composable (Modifier) -> Unit = { btnModifier ->
                        AccessiblePrimaryButton(
                            text = if (isLocatingWhereAmI) {
                                localized(isArabic, "جارٍ التحديد...", "Locating...")
                            } else {
                                localized(isArabic, "أين أنا الآن؟", "Where Am I?")
                            },
                            icon = Icons.Default.MyLocation,
                            enabled = !isLocatingWhereAmI,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            onClick = {
                                triggerWithLocationPermission("where_am_i", onLocateAndSpeakWhereAmI)
                            },
                            modifier = btnModifier.defaultMinSize(minHeight = 68.dp)
                        )
                    }
                    val renderNearbyButton: @Composable (Modifier) -> Unit = { btnModifier ->
                        AccessiblePrimaryButton(
                            text = if (isLocatingNearbyLandmarks) {
                                localized(isArabic, "جارٍ البحث...", "Searching...")
                            } else {
                                localized(isArabic, "المعالم القريبة", "Nearby Landmarks")
                            },
                            icon = Icons.Default.Explore,
                            enabled = !isLocatingNearbyLandmarks,
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            onClick = {
                                triggerWithLocationPermission("nearby_landmarks", onLocateAndSpeakNearbyLandmarks)
                            },
                            modifier = btnModifier.defaultMinSize(minHeight = 68.dp)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isArabic) {
                            // In RTL: first item is visual RIGHT, second item is visual LEFT
                            renderNearbyButton(Modifier.weight(1f))
                            renderWhereAmIButton(Modifier.weight(1f))
                        } else {
                            // In LTR: first item is visual LEFT, second item is visual RIGHT
                            renderWhereAmIButton(Modifier.weight(1f))
                            renderNearbyButton(Modifier.weight(1f))
                        }
                    }

                    if (isLocatingWhereAmI) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = localized(isArabic, "جارٍ التقاط إشارة GPS دقيقة واسم الشارع...", "Locking precise GPS & street address..."),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (isLocatingNearbyLandmarks) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = localized(isArabic, "جارٍ رصد أبرز المعالم القريبة منك واتجاهاتها...", "Finding prominent nearby landmarks & directions..."),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (whereAmIError != null) {
                        Text(
                            text = whereAmIError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (nearbyLandmarksError != null) {
                        Text(
                            text = nearbyLandmarksError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (whereAmIResult != null) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Text(
                                    text = localized(isArabic, "موقعك الحالي:", "Your Current Location:"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = whereAmIResult.placeName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                val accuracyNote = when {
                                    whereAmIResult.isApproximateOnly -> localized(
                                        isArabic,
                                        "إذن الموقع تقريبي فقط — فعّل الموقع الدقيق من إعدادات التطبيق لدقة أعلى",
                                        "Approximate location permission only — enable Precise Location in app settings"
                                    )
                                    whereAmIResult.accuracyMeters != null -> {
                                        val meters = whereAmIResult.accuracyMeters.toInt().coerceAtLeast(1)
                                        if (whereAmIResult.isStaleFallback) {
                                            localized(
                                                isArabic,
                                                "آخر موقع محفوظ (الدقة التقريبية: $meters متر)",
                                                "Last known fix (~$meters m accuracy)"
                                            )
                                        } else {
                                            localized(
                                                isArabic,
                                                "دقة الإشارة: ~$meters متر",
                                                "GPS accuracy: ~$meters m"
                                            )
                                        }
                                    }
                                    else -> null
                                }
                                if (accuracyNote != null) {
                                    Text(
                                        text = accuracyNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onSaveWhereAmIToFavorites()
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    localized(isArabic, "تم حفظ موقعك الحالي في المفضلة", "Saved current location to favorites")
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.BookmarkAdd, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(localized(isArabic, "حفظ بالمفضلة", "Save"))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            shareLocationViaIntent(
                                                context = context,
                                                placeName = whereAmIResult.placeName,
                                                latitude = whereAmIResult.location.latitude,
                                                longitude = whereAmIResult.location.longitude,
                                                isArabic = isArabic
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.Share, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(localized(isArabic, "مشاركة موقعي", "Share"))
                                    }
                                }
                            }
                        }
                    }

                    if (nearbyLandmarksResult != null) {
                        val lang = if (isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "أبرز المعالم القريبة (${nearbyLandmarksResult.landmarks.size})",
                                            "Nearby Landmarks (${nearbyLandmarksResult.landmarks.size})"
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier
                                            .weight(1f)
                                            .semantics { heading() }
                                    )
                                    IconButton(
                                        onClick = onDismissNearbyLandmarks,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .semantics {
                                                contentDescription = localized(isArabic, "إغلاق", "Dismiss")
                                            }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }

                                if (nearbyLandmarksResult.landmarks.isEmpty()) {
                                    Text(
                                        text = localized(
                                            isArabic,
                                            "لم يتم العثور على معالم مسجلة في محيطك المباشر. تأكد من الاتصال بالإنترنت ثم أعد المحاولة.",
                                            "No registered landmarks were found nearby. Check your internet connection and try again."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                } else {
                                    nearbyLandmarksResult.landmarks.forEach { landmark ->
                                        val isAlreadyFav = savedPlaces.any {
                                            it.isFavorite && (
                                                it.name == landmark.name ||
                                                    (kotlin.math.abs(it.latitude - landmark.latitude) < 0.0004 &&
                                                        kotlin.math.abs(it.longitude - landmark.longitude) < 0.0004)
                                                )
                                        }
                                        val distanceText = AnnouncementFormatter.formatDistance(landmark.distanceMeters, lang)
                                        val directionText = localized(
                                            isArabic,
                                            "باتجاه ${landmark.directionLabel}",
                                            "to the ${landmark.directionLabel}"
                                        )
                                        val subtitle = buildString {
                                            if (landmark.typeLabel.isNotBlank()) {
                                                append(landmark.typeLabel)
                                                append(" • ")
                                            }
                                            append(distanceText)
                                            append(" • ")
                                            append(directionText)
                                        }
                                        Surface(
                                            onClick = { onSelectNearbyLandmark(landmark) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 64.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.LocationOn,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .semantics(mergeDescendants = true) {}
                                                ) {
                                                    Text(
                                                        text = landmark.name,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = subtitle,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        onSaveNearbyLandmarkToFavorites(landmark)
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(
                                                                localized(
                                                                    isArabic,
                                                                    "تمت إضافة ${landmark.name} إلى المفضلة",
                                                                    "Added ${landmark.name} to favorites"
                                                                )
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .semantics {
                                                            contentDescription = if (isAlreadyFav) {
                                                                localized(isArabic, "في المفضلة", "In favorites")
                                                            } else {
                                                                localized(isArabic, "إضافة للمفضلة", "Add to favorites")
                                                            }
                                                        }
                                                ) {
                                                    Icon(
                                                        imageVector = if (isAlreadyFav) Icons.Default.Star else Icons.Default.StarBorder,
                                                        contentDescription = null,
                                                        tint = if (isAlreadyFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Active Trip Quick Banner
            if (tripState is TripState.Active) {
                item(key = "active_banner") {
                    ActiveTripQuickBanner(
                        isArabic = isArabic,
                        destinationName = tripState.snapshot.config.destination.name,
                        etaMinutes = tripState.snapshot.estimatedMinutesRemaining,
                        distanceMeters = tripState.snapshot.remainingDistanceMeters,
                        onOpenActiveTrip = onOpenActiveTrip
                    )
                }
            }

            // 3. Multi-Source Google Maps + Street Search Bar + Link Pasting
            item(key = "search_bar") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccessibleSectionHeader(
                        title = localized(isArabic, "البحث عن وجهة أو لصق رابط موقع", "Search Destination or Paste Map Link")
                    )

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { performSearchAndHideKeyboard() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp),
                        label = {
                            Text(
                                localized(
                                    isArabic,
                                    "اكتب اسماً أو الصق رابط خرائط جوجل",
                                    "Place name or Google Maps link"
                                )
                            )
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (searchQuery.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            onSearchQueryChange("")
                                            onClearSharedLocationNotice()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .semantics {
                                                contentDescription = localized(isArabic, "مسح", "Clear")
                                            }
                                    ) {
                                        Icon(imageVector = Icons.Default.Clear, contentDescription = null)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        dismissKeyboard()
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(
                                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                            )
                                            putExtra(
                                                RecognizerIntent.EXTRA_LANGUAGE,
                                                if (isArabic) "ar-EG" else "en-US"
                                            )
                                            putExtra(
                                                RecognizerIntent.EXTRA_PROMPT,
                                                localized(isArabic, "قل اسم الشارع أو المنطقة أو المحطة", "Say street, district, or station name")
                                            )
                                        }
                                        runCatching { voiceSearchLauncher.launch(intent) }
                                            .onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        localized(
                                                            isArabic,
                                                            "الإدخال الصوتي غير متاح على هذا الجهاز.",
                                                            "Voice search is not available on this device."
                                                        )
                                                    )
                                                }
                                            }
                                    },
                                    modifier = Modifier
                                        .size(50.dp)
                                        .semantics {
                                            contentDescription = localized(isArabic, "بحث بالصوت", "Voice search")
                                        }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    )

                    // Explicit Search (hides keyboard) + Paste Map Link action row
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { performSearchAndHideKeyboard() },
                            enabled = searchQuery.isNotBlank() && !isSearching,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Search, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "بحث", "Search"),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                dismissKeyboard()
                                val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
                                if (pasted.isBlank()) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            localized(
                                                isArabic,
                                                "الحافظة فارغة. انسخ رابط موقع من خرائط جوجل أو واتساب أولاً.",
                                                "Clipboard is empty. Copy a link from Google Maps or WhatsApp first."
                                            )
                                        )
                                    }
                                } else {
                                    onPasteLinkFromClipboard(pasted)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 54.dp)
                        ) {
                            Icon(imageVector = Icons.Default.ContentPaste, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = localized(isArabic, "لصق رابط", "Paste Link"),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }

                    if (isSearching) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    if (sharedLocationNotice != null) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Link,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = sharedLocationNotice,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onClearSharedLocationNotice,
                                    modifier = Modifier.semantics {
                                        contentDescription = localized(isArabic, "إغلاق", "Dismiss")
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            dismissKeyboard()
                            showAddPlaceDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                    ) {
                        Icon(imageVector = Icons.Default.AddLocationAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = localized(
                                isArabic,
                                "إضافة مكان أو إحداثيات يدوياً",
                                "Add Place / Manual Coordinates"
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // 4. Live Search Results (Map Links + Google Maps Geocoder + Photon + Nominatim + Local)
            if (searchQuery.isNotBlank()) {
                item(key = "search_header") {
                    AccessibleSectionHeader(
                        title = localized(
                            isArabic,
                            "نتائج البحث (${searchResults.size})",
                            "Search Results (${searchResults.size})"
                        )
                    )
                }
                if (!isSearching && searchResults.isEmpty()) {
                    item(key = "no_results") {
                        Text(
                            text = localized(
                                isArabic,
                                "لا توجد نتائج مطابقة. جرّب كتابة اسم الشارع متبوعاً باسم المدينة (مثال: شارع فيصل الجيزة) أو الصق رابط خرائط جوجل (مثل maps.app.goo.gl).",
                                "No matching results. Try adding city name (e.g., Faisal St Giza) or paste a Google Maps link (e.g., maps.app.goo.gl)."
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(searchResults, key = { it.id }) { result ->
                        val isSavedFav = savedPlaces.any {
                            it.isFavorite && (
                                it.name == result.name ||
                                    (kotlin.math.abs(it.latitude - result.latitude) < 0.0004 &&
                                        kotlin.math.abs(it.longitude - result.longitude) < 0.0004)
                                )
                        }
                        SearchResultCard(
                            isArabic = isArabic,
                            result = result,
                            isAlreadyFavorite = isSavedFav,
                            onSelect = {
                                dismissKeyboard()
                                onSelectSearchResult(result)
                            },
                            onSaveFavorite = {
                                dismissKeyboard()
                                onSaveSearchResultToFavorites(result)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        localized(
                                            isArabic,
                                            "تمت إضافة ${result.name} إلى المفضلة",
                                            "Added ${result.name} to favorites"
                                        )
                                    )
                                }
                            }
                        )
                    }
                }
            } else if (quickFavorites.isNotEmpty()) {
                // Quick-start preview of top favorites on Search tab when query is empty
                item(key = "quick_fav_header") {
                    AccessibleSectionHeader(
                        title = localized(isArabic, "بدء سريع من المفضلة", "Quick Start from Favorites")
                    )
                }
                items(quickFavorites, key = { "qfav_${it.id}" }) { place ->
                    Card(
                        onClick = { onSelectSavedPlace(place) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 72.dp)
                            .semantics(mergeDescendants = true) {}
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = place.name, style = MaterialTheme.typography.titleMedium)
                                if (place.address.isNotBlank()) {
                                    Text(
                                        text = place.address,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }

    if (showAddPlaceDialog) {
        AddManualPlaceDialog(
            isArabic = isArabic,
            onCaptureCurrentGps = onCaptureCurrentGps,
            onDismiss = { showAddPlaceDialog = false },
            onSave = { name, address, lat, lng, category, leadMin, isFav ->
                onAddManualPlace(name, address, lat, lng, category, leadMin, isFav)
                showAddPlaceDialog = false
            }
        )
    }

    showUpdateDetailsDialog?.let { release ->
        val sizeText = com.rafiqalmahatta.app.update.AppUpdateParser
            .formatFileSize(release.apkSizeBytes, isArabic)
        val notes = if (isArabic) release.changelogAr else release.changelogEn
        AlertDialog(
            onDismissRequest = { showUpdateDetailsDialog = null },
            title = {
                Text(
                    text = localized(
                        isArabic,
                        "تفاصيل التحديث (${release.versionName})",
                        "Update Details (v${release.versionName})"
                    ),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = localized(
                            isArabic,
                            "الإصدار الحالي: ${com.rafiqalmahatta.app.BuildConfig.VERSION_NAME}",
                            "Current version: v${com.rafiqalmahatta.app.BuildConfig.VERSION_NAME}"
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = localized(
                            isArabic,
                            "الإصدار الجديد: ${release.versionName}",
                            "New version: v${release.versionName}"
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (sizeText != null) {
                        Text(
                            text = localized(isArabic, "حجم التحديث: $sizeText", "Download size: $sizeText"),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (notes.isNotBlank()) {
                        Text(
                            text = localized(isArabic, "أهم التحسينات والإصلاحات:", "What's new:"),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUpdateDetailsDialog = null
                        onDownloadUpdate(release)
                    }
                ) {
                    Text(localized(isArabic, "تنزيل التحديث", "Download Update"))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showUpdateDetailsDialog = null
                        onDismissUpdateForSession(release.versionName)
                    }
                ) {
                    Text(localized(isArabic, "تذكيري لاحقًا", "Remind Me Later"))
                }
            }
        )
    }
}

private fun importFocusModifier(
    modifier: Modifier,
    requester: androidx.compose.ui.focus.FocusRequester
): Modifier = modifier
    .focusRequester(requester)
    .focusable()

@Composable
private fun ActiveTripQuickBanner(
    isArabic: Boolean,
    destinationName: String,
    etaMinutes: Int?,
    distanceMeters: Double?,
    onOpenActiveTrip: () -> Unit
) {
    val etaLabel = when {
        etaMinutes != null -> localized(
            isArabic,
            "متبقي حوالي ${AnnouncementFormatter.formatMinutesArabic(etaMinutes)}",
            "About $etaMinutes min remaining"
        )
        distanceMeters != null -> AnnouncementFormatter.formatDistance(
            distanceMeters,
            if (isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
        )
        else -> localized(isArabic, "جارٍ التتبع...", "Tracking active...")
    }

    Surface(
        onClick = onOpenActiveTrip,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 76.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Navigation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = localized(isArabic, "رحلة نشطة: $destinationName", "Active Trip: $destinationName"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = etaLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    isArabic: Boolean,
    result: PlaceSearchResult,
    isAlreadyFavorite: Boolean,
    onSelect: () -> Unit,
    onSaveFavorite: () -> Unit
) {
    val (sourceIcon, sourceLabel) = when (result.source) {
        PlaceSearchSource.GOOGLE_MAPS -> Icons.Default.Map to localized(isArabic, "خرائط جوجل", "Google Maps")
        PlaceSearchSource.STREET_MAP -> Icons.Default.Public to localized(isArabic, "خريطة الشوارع", "Street Map")
        PlaceSearchSource.LOCAL_STATION -> Icons.Default.DirectionsTransit to localized(isArabic, "محطة معروفة", "Transit Hub")
        PlaceSearchSource.COORDINATES -> Icons.Default.LocationOn to localized(isArabic, "إحداثيات", "Coordinates")
    }

    Card(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 80.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Icon(
                imageVector = sourceIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {}
            ) {
                Text(text = result.name, style = MaterialTheme.typography.titleMedium)
                if (result.subtitle.isNotBlank()) {
                    Text(
                        text = result.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(
                onClick = onSaveFavorite,
                modifier = Modifier
                    .size(52.dp)
                    .semantics {
                        contentDescription = if (isAlreadyFavorite) {
                            localized(isArabic, "في المفضلة", "In favorites")
                        } else {
                            localized(isArabic, "إضافة للمفضلة", "Add to favorites")
                        }
                    }
            ) {
                Icon(
                    imageVector = if (isAlreadyFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = if (isAlreadyFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
fun AddManualPlaceDialog(
    isArabic: Boolean,
    initialPlace: SavedPlace? = null,
    onCaptureCurrentGps: (suspend () -> Pair<GeoPoint, String>?)? = null,
    onDismiss: () -> Unit,
    onSave: (name: String, address: String, lat: Double, lng: Double, category: PlaceCategory, leadMinutes: Int, isFavorite: Boolean) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val isEditing = initialPlace != null

    var name by remember(initialPlace) { mutableStateOf(initialPlace?.name ?: "") }
    var address by remember(initialPlace) { mutableStateOf(initialPlace?.address ?: "") }
    var coordsInput by remember(initialPlace) {
        mutableStateOf(
            if (initialPlace != null) "${initialPlace.latitude}, ${initialPlace.longitude}"
            else "30.0444, 31.2357"
        )
    }
    var leadInput by remember(initialPlace) {
        mutableStateOf((initialPlace?.defaultLeadTimeMinutes ?: 5).toString())
    }
    var category by remember(initialPlace) {
        mutableStateOf(initialPlace?.category ?: PlaceCategory.STATION)
    }
    var isFavorite by remember(initialPlace) {
        mutableStateOf(initialPlace?.isFavorite ?: true)
    }
    var isCapturingGps by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val parsedLead = leadInput.toIntOrNull()?.coerceIn(1, 60) ?: 5
    val leadPresets = listOf(2, 3, 5, 10, 15, 20, 30).map { min ->
        min to localized(isArabic, "قبل ${AnnouncementFormatter.formatMinutesArabic(min)}", "$min min")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isEditing) {
                    localized(isArabic, "تعديل المكان", "Edit Place")
                } else {
                    localized(isArabic, "إضافة وجهة جديدة", "Add New Destination")
                },
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMessage = null },
                    singleLine = true,
                    label = { Text(localized(isArabic, "اسم المكان (مثال: المنزل أو شارع فيصل)", "Place Name")) }
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    label = { Text(localized(isArabic, "وصف اختياري", "Optional Description")) }
                )
                OutlinedTextField(
                    value = coordsInput,
                    onValueChange = { coordsInput = it; errorMessage = null },
                    singleLine = true,
                    label = { Text(localized(isArabic, "إحداثيات أو رابط خرائط جوجل", "Coordinates or Google Maps URL")) },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
                                if (pasted.isNotBlank()) {
                                    coordsInput = pasted
                                    errorMessage = null
                                    if (name.isBlank()) {
                                        com.rafiqalmahatta.app.domain.places.MapLinkResolver
                                            .parseDirect(pasted)
                                            .label
                                            ?.let { name = it }
                                    }
                                }
                            },
                            modifier = Modifier.semantics {
                                contentDescription = localized(isArabic, "لصق", "Paste")
                            }
                        ) {
                            Icon(imageVector = Icons.Default.ContentPaste, contentDescription = null)
                        }
                    }
                )

                if (onCaptureCurrentGps != null) {
                    OutlinedButton(
                        onClick = {
                            if (isCapturingGps) return@OutlinedButton
                            scope.launch {
                                isCapturingGps = true
                                errorMessage = null
                                try {
                                    val captured = onCaptureCurrentGps.invoke()
                                    if (captured != null) {
                                        val (pt, resolvedAddress) = captured
                                        coordsInput = "${pt.latitude}, ${pt.longitude}"
                                        if (address.isBlank()) address = resolvedAddress
                                        if (name.isBlank()) name = resolvedAddress
                                    } else {
                                        errorMessage = localized(
                                            isArabic,
                                            "تعذّر التقاط GPS. تأكد من تفعيل الموقع ومنح الإذن.",
                                            "Could not acquire GPS. Check Location & permission."
                                        )
                                    }
                                } finally {
                                    isCapturingGps = false
                                }
                            }
                        },
                        enabled = !isCapturingGps,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(imageVector = Icons.Default.MyLocation, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isCapturingGps) {
                                localized(isArabic, "جارٍ التقاط موقعك...", "Capturing GPS...")
                            } else {
                                localized(isArabic, "استخدام موقعي الحالي (GPS)", "Use My Current GPS Location")
                            }
                        )
                    }
                }

                AccessibleDropdownSelector(
                    label = localized(isArabic, "وقت التنبيه (دقائق)", "Alert Lead Time"),
                    selectedLabel = localized(
                        isArabic,
                        "قبل ${AnnouncementFormatter.formatMinutesArabic(parsedLead)}",
                        "$parsedLead min"
                    ),
                    options = leadPresets,
                    isSelected = { it == parsedLead },
                    onSelect = { min, _ -> leadInput = min.toString() }
                )

                OutlinedTextField(
                    value = leadInput,
                    onValueChange = { leadInput = it.filter { ch -> ch.isDigit() } },
                    singleLine = true,
                    label = { Text(localized(isArabic, "تخصيص الدقائق (1 إلى 60)", "Custom Minutes (1-60)")) }
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AccessibleChoiceTile(
                        label = localized(isArabic, "محطة", "Station"),
                        selectedOption = category == PlaceCategory.STATION,
                        onSelect = { category = PlaceCategory.STATION },
                        modifier = Modifier.weight(1f)
                    )
                    AccessibleChoiceTile(
                        label = localized(isArabic, "منزل", "Home"),
                        selectedOption = category == PlaceCategory.HOME,
                        onSelect = { category = PlaceCategory.HOME },
                        modifier = Modifier.weight(1f)
                    )
                    AccessibleChoiceTile(
                        label = localized(isArabic, "عمل", "Work"),
                        selectedOption = category == PlaceCategory.WORK,
                        onSelect = { category = PlaceCategory.WORK },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = localized(isArabic, "حفظ في المفضلة", "Add to Favorites"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Switch(
                        checked = isFavorite,
                        onCheckedChange = { isFavorite = it }
                    )
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            AccessiblePrimaryButton(
                text = if (isEditing) {
                    localized(isArabic, "حفظ التعديلات", "Save Changes")
                } else {
                    localized(isArabic, "حفظ المكان", "Save Place")
                },
                onClick = {
                    val point = GeoMath.parseCoordinates(coordsInput)
                        ?: com.rafiqalmahatta.app.domain.places.ArabicTextNormalizer.extractCoordsFromMapsUrl(coordsInput)
                    when {
                        name.isBlank() -> errorMessage = localized(
                            isArabic,
                            "يرجى إدخال اسم للمكان.",
                            "Please enter a place name."
                        )
                        point == null -> errorMessage = localized(
                            isArabic,
                            "صيغة الإحداثيات غير صحيحة. مثال: 30.0444, 31.2357 أو رابط خرائط جوجل.",
                            "Invalid coordinates or Google Maps URL."
                        )
                        else -> {
                            val lead = leadInput.toIntOrNull()?.coerceIn(1, 60) ?: 5
                            onSave(name, address, point.latitude, point.longitude, category, lead, isFavorite)
                        }
                    }
                }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(localized(isArabic, "إلغاء", "Cancel"))
            }
        }
    )
}
