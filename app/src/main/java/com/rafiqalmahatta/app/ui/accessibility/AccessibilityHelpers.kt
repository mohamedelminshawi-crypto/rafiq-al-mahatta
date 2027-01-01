package com.rafiqalmahatta.app.ui.accessibility

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.SharedFlow

/**
 * Listens for discrete accessibility announcements (trip start, mode change, alert fired, snooze)
 * and delivers them cleanly to TalkBack without spamming routine GPS ticks.
 */
@Composable
fun TalkBackEventAnnouncer(events: SharedFlow<String>) {
    val view = LocalView.current
    LaunchedEffect(events, view) {
        events.collect { message ->
            if (message.isNotBlank()) {
                @Suppress("DEPRECATION")
                view.announceForAccessibility(message)
            }
        }
    }
}

@Composable
fun AccessibleSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp)
            .semantics { heading() }
    )
}

@Composable
fun AccessiblePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentDescriptionText: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    enabled: Boolean = true
) {
    val buttonModifier = modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 60.dp)
        .let { base ->
            if (contentDescriptionText != null) {
                base.semantics { contentDescription = contentDescriptionText }
            } else {
                base
            }
        }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        modifier = buttonModifier
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null)
            Spacer(modifier = Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
fun AccessibleChoiceTile(
    label: String,
    selectedOption: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    val containerColor = if (selectedOption) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val borderColor = if (selectedOption) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    val textColor = if (selectedOption) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selectedOption) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .semantics(mergeDescendants = true) {
                selected = selectedOption
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = textColor
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * Unified TalkBack-friendly Material 3 dropdown selector used across Settings, Trip Setup,
 * and Active Trip for TTS engines, music selection, minutes, repeats, and offline radius.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> AccessibleDropdownSelector(
    label: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    isSelected: (T) -> Boolean,
    onSelect: (T, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            singleLine = false,
            maxLines = 2,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, optionLabel) ->
                val selected = isSelected(value)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = optionLabel,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(value, optionLabel)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                )
            }
        }
    }
}

/**
 * Shares the user's current street/place name and Google Maps link via Android's native Share sheet.
 */
fun shareLocationViaIntent(
    context: Context,
    placeName: String,
    latitude: Double,
    longitude: Double,
    isArabic: Boolean
) {
    val mapsUrl = "https://maps.google.com/?q=$latitude,$longitude"
    val text = if (isArabic) {
        "موقعي الحالي: $placeName\n$mapsUrl"
    } else {
        "My current location: $placeName\n$mapsUrl"
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, placeName)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooserTitle = if (isArabic) "مشاركة موقعي الحالي" else "Share My Current Location"
    runCatching {
        context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
    }
}

/**
 * Simple bilingual helper keeping Arabic & English copy concise and crystal-clear for TalkBack.
 */
fun localized(isArabic: Boolean, ar: String, en: String): String = if (isArabic) ar else en
