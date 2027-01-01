package com.rafiqalmahatta.app.ui.favorites

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsTransit
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rafiqalmahatta.app.domain.engine.AnnouncementFormatter
import com.rafiqalmahatta.app.domain.model.GeoPoint
import com.rafiqalmahatta.app.domain.model.PlaceCategory
import com.rafiqalmahatta.app.domain.model.SavedPlace
import com.rafiqalmahatta.app.ui.accessibility.AccessibleChoiceTile
import com.rafiqalmahatta.app.ui.accessibility.localized
import com.rafiqalmahatta.app.ui.home.AddManualPlaceDialog

/**
 * Tab 2 — Dedicated Favorites & Saved Places Screen with Add, Edit (including GPS capture),
 * Favorite toggling, and Delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    isArabic: Boolean,
    savedPlaces: List<SavedPlace>,
    onSelectPlace: (SavedPlace) -> Unit,
    onToggleFavorite: (SavedPlace) -> Unit,
    onDeletePlace: (SavedPlace) -> Unit,
    onUpdatePlace: (SavedPlace) -> Unit = {},
    onCaptureCurrentGps: suspend () -> Pair<GeoPoint, String>? = { null },
    onAddManualPlace: (name: String, address: String, lat: Double, lng: Double, category: PlaceCategory, leadMinutes: Int, isFavorite: Boolean) -> Unit
) {
    var showFavoritesOnly by remember { mutableStateOf(true) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingPlace by remember { mutableStateOf<SavedPlace?>(null) }
    var pendingDeletePlace by remember { mutableStateOf<SavedPlace?>(null) }

    val favorites = remember(savedPlaces) { savedPlaces.filter { it.isFavorite } }
    val displayed = if (showFavoritesOnly) favorites else savedPlaces

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = localized(isArabic, "الأماكن المفضلة", "Favorite Places"),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "filter_bar") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AccessibleChoiceTile(
                        label = localized(isArabic, "المفضلة (${favorites.size})", "Favorites (${favorites.size})"),
                        selectedOption = showFavoritesOnly,
                        onSelect = { showFavoritesOnly = true },
                        modifier = Modifier.weight(1f)
                    )
                    AccessibleChoiceTile(
                        label = localized(isArabic, "كل المحفوظة (${savedPlaces.size})", "All Saved (${savedPlaces.size})"),
                        selectedOption = !showFavoritesOnly,
                        onSelect = { showFavoritesOnly = false },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item(key = "add_place_btn") {
                OutlinedButton(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                ) {
                    Icon(imageVector = Icons.Default.AddLocationAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = localized(isArabic, "إضافة مكان جديد إلى المفضلة", "Add New Place to Favorites"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            if (displayed.isEmpty()) {
                item(key = "empty_fav") {
                    Text(
                        text = localized(
                            isArabic,
                            "لا توجد أماكن هنا بعد. يمكنك البحث في تبويب «البحث» والضغط على النجمة لإضافة أي شارع أو محطة إلى المفضلة.",
                            "No places here yet. Search in the Search tab and tap the star to bookmark any street or station."
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            } else {
                items(displayed, key = { it.id }) { place ->
                    FavoritePlaceCard(
                        isArabic = isArabic,
                        place = place,
                        onClick = { onSelectPlace(place) },
                        onEdit = { editingPlace = place },
                        onToggleFavorite = { onToggleFavorite(place) },
                        onDelete = { pendingDeletePlace = place }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }

    if (showAddDialog) {
        AddManualPlaceDialog(
            isArabic = isArabic,
            onCaptureCurrentGps = onCaptureCurrentGps,
            onDismiss = { showAddDialog = false },
            onSave = { name, address, lat, lng, category, leadMin, isFav ->
                onAddManualPlace(name, address, lat, lng, category, leadMin, isFav)
                showAddDialog = false
            }
        )
    }

    val placeToEdit = editingPlace
    if (placeToEdit != null) {
        AddManualPlaceDialog(
            isArabic = isArabic,
            initialPlace = placeToEdit,
            onCaptureCurrentGps = onCaptureCurrentGps,
            onDismiss = { editingPlace = null },
            onSave = { name, address, lat, lng, category, leadMin, isFav ->
                onUpdatePlace(
                    placeToEdit.copy(
                        name = name,
                        address = address,
                        latitude = lat,
                        longitude = lng,
                        category = category,
                        defaultLeadTimeMinutes = leadMin,
                        isFavorite = isFav
                    )
                )
                editingPlace = null
            }
        )
    }

    val placeToDelete = pendingDeletePlace
    if (placeToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletePlace = null },
            title = {
                Text(
                    text = localized(isArabic, "تأكيد الحذف", "Confirm Deletion"),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = localized(
                        isArabic,
                        "هل تريد بالتأكيد حذف «${placeToDelete.name}» من الأماكن المحفوظة؟",
                        "Are you sure you want to delete \"${placeToDelete.name}\" from saved places?"
                    ),
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePlace(placeToDelete)
                        pendingDeletePlace = null
                    }
                ) {
                    Text(
                        text = localized(isArabic, "حذف", "Delete"),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePlace = null }) {
                    Text(localized(isArabic, "إلغاء", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun FavoritePlaceCard(
    isArabic: Boolean,
    place: SavedPlace,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    val icon = when (place.category) {
        PlaceCategory.HOME -> Icons.Default.Home
        PlaceCategory.WORK -> Icons.Default.Work
        PlaceCategory.STATION -> Icons.Default.DirectionsTransit
        PlaceCategory.FAVORITE -> Icons.Default.Star
        PlaceCategory.CUSTOM -> Icons.Default.LocationOn
    }

    val leadTimeDesc = localized(
        isArabic,
        "تنبيه قبل ${AnnouncementFormatter.formatMinutesArabic(place.defaultLeadTimeMinutes)}",
        "Alert ${place.defaultLeadTimeMinutes} min before arrival"
    )
    val editLabel = localized(isArabic, "تعديل ${place.name}", "Edit ${place.name}")
    val favLabel = if (place.isFavorite) {
        localized(isArabic, "إزالة من المفضلة", "Remove from favorites")
    } else {
        localized(isArabic, "إضافة للمفضلة", "Add to favorites")
    }
    val deleteLabel = localized(isArabic, "حذف", "Delete")

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            if (place.isFavorite) 2.dp else 1.5.dp,
            if (place.isFavorite) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 84.dp)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(editLabel) { onEdit(); true },
                    CustomAccessibilityAction(favLabel) { onToggleFavorite(); true },
                    CustomAccessibilityAction(deleteLabel) { onDelete(); true }
                )
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {}
            ) {
                Text(text = place.name, style = MaterialTheme.typography.titleMedium)
                if (place.address.isNotBlank()) {
                    Text(
                        text = place.address,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = leadTimeDesc,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier
                    .size(46.dp)
                    .semantics { contentDescription = editLabel }
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .size(46.dp)
                    .semantics { contentDescription = favLabel }
            ) {
                Icon(
                    imageVector = if (place.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = null,
                    tint = if (place.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(46.dp)
                    .semantics { contentDescription = deleteLabel }
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
