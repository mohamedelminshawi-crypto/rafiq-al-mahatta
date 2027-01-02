package com.rafiqalmahatta.app.ui.contacts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rafiqalmahatta.app.domain.model.TripContact
import com.rafiqalmahatta.app.ui.accessibility.AccessiblePrimaryButton
import com.rafiqalmahatta.app.ui.accessibility.localized

/**
 * Full-accessibility multi-contact manager dialog allowing users to:
 * - Add multiple contacts (from phonebook or manual entry)
 * - Edit existing contacts
 * - Delete contacts with confirmation
 * - Independently enable or disable trip SMS updates per contact
 */
@Composable
fun ContactsManagerDialog(
    isArabic: Boolean,
    contacts: List<TripContact>,
    onAddOrUpdateContact: (id: Long, name: String, phone: String, enabled: Boolean) -> Unit,
    onToggleContactEnabled: (TripContact, Boolean) -> Unit,
    onDeleteContact: (TripContact) -> Unit,
    onDismiss: () -> Unit
) {
    var editingContact by remember { mutableStateOf<TripContact?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var deletingContact by remember { mutableStateOf<TripContact?>(null) }

    val enabledCount = contacts.count { it.isEnabled && it.phoneNumber.isNotBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = localized(isArabic, "إدارة جهات الاتصال للرحلة", "Manage Trip Contacts"),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = localized(
                        isArabic,
                        "المفعّلون لاستلام الرسائل: $enabledCount من ${contacts.size}",
                        "Enabled recipients: $enabledCount of ${contacts.size}"
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                AccessiblePrimaryButton(
                    text = localized(isArabic, "إضافة جهة اتصال جديدة", "Add New Contact"),
                    icon = Icons.Default.PersonAdd,
                    onClick = {
                        editingContact = null
                        showEditorDialog = true
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 52.dp)
                )

                if (contacts.isEmpty()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = localized(
                                isArabic,
                                "لم تتم إضافة أي جهات اتصال بعد. أضف شخصًا واحدًا أو أكثر ليصلهم إشعار تلقائي بمراحل رحلتك.",
                                "No contacts added yet. Add one or more contacts to receive automatic trip updates."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    contacts.forEach { contact ->
                        ContactListItemCard(
                            isArabic = isArabic,
                            contact = contact,
                            onToggleEnabled = { checked -> onToggleContactEnabled(contact, checked) },
                            onEdit = {
                                editingContact = contact
                                showEditorDialog = true
                            },
                            onDelete = { deletingContact = contact }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(localized(isArabic, "إغلاق", "Close"))
            }
        }
    )

    if (showEditorDialog) {
        ContactEditorDialog(
            isArabic = isArabic,
            existing = editingContact,
            onDismiss = {
                showEditorDialog = false
                editingContact = null
            },
            onSave = { name, phone, enabled ->
                onAddOrUpdateContact(editingContact?.id ?: 0L, name, phone, enabled)
                showEditorDialog = false
                editingContact = null
            }
        )
    }

    deletingContact?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingContact = null },
            title = {
                Text(
                    text = localized(isArabic, "حذف جهة اتصال", "Delete Contact"),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = localized(
                        isArabic,
                        "هل تريد حذف ${target.name} (${target.phoneNumber}) من قائمة جهات الاتصال للرحلة؟",
                        "Delete ${target.name} (${target.phoneNumber}) from trip contacts?"
                    ),
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteContact(target)
                        deletingContact = null
                    }
                ) {
                    Text(
                        text = localized(isArabic, "حذف", "Delete"),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingContact = null }) {
                    Text(localized(isArabic, "إلغاء", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun ContactListItemCard(
    isArabic: Boolean,
    contact: TripContact,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val statusText = if (contact.isEnabled) {
        localized(isArabic, "مفعّل لاستقبال الرسائل", "Enabled for SMS")
    } else {
        localized(isArabic, "متوقف مؤقتًا", "Disabled")
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (contact.isEnabled) 1.5.dp else 1.dp,
            color = if (contact.isEnabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Surface(
                onClick = { onToggleEnabled(!contact.isEnabled) },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        stateDescription = statusText
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = contact.name.ifBlank { contact.phoneNumber },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = contact.phoneNumber,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (contact.isEnabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = contact.isEnabled,
                        onCheckedChange = null
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = localized(
                                isArabic,
                                "تعديل بيانات ${contact.name}",
                                "Edit ${contact.name}"
                            )
                        }
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = localized(
                                isArabic,
                                "حذف ${contact.name}",
                                "Delete ${contact.name}"
                            )
                        }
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
}

@Composable
private fun ContactEditorDialog(
    isArabic: Boolean,
    existing: TripContact?,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String, enabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var phone by remember(existing) { mutableStateOf(existing?.phoneNumber.orEmpty()) }
    var enabled by remember(existing) { mutableStateOf(existing?.isEnabled ?: true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            val picked = resolvePhonebookContact(context, uri)
            if (picked != null) {
                name = picked.first
                phone = picked.second
                errorText = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (existing == null) {
                    localized(isArabic, "إضافة جهة اتصال", "Add Contact")
                } else {
                    localized(isArabic, "تعديل جهة الاتصال", "Edit Contact")
                },
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val pickIntent = Intent(
                            Intent.ACTION_PICK,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                        )
                        runCatching { contactPickerLauncher.launch(pickIntent) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                ) {
                    Icon(imageVector = Icons.Default.Contacts, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(localized(isArabic, "اختيار من دفتر الهاتف", "Pick from Phonebook"))
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(localized(isArabic, "الاسم", "Name")) },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = phone,
                    onValueChange = {
                        phone = it
                        errorText = null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    label = { Text(localized(isArabic, "رقم الهاتف", "Phone Number")) },
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Surface(
                    onClick = { enabled = !enabled },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            stateDescription = if (enabled) {
                                localized(isArabic, "مفعّل", "Enabled")
                            } else {
                                localized(isArabic, "متوقف", "Disabled")
                            }
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = localized(isArabic, "استقبال رسائل تحديثات الرحلة", "Receive trip SMS updates"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = enabled, onCheckedChange = null)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmedPhone = phone.trim()
                    if (trimmedPhone.filter { it.isDigit() }.length < 5) {
                        errorText = localized(
                            isArabic,
                            "يرجى إدخال رقم هاتف صحيح.",
                            "Please enter a valid phone number."
                        )
                    } else {
                        onSave(name.trim().ifBlank { trimmedPhone }, trimmedPhone, enabled)
                    }
                }
            ) {
                Text(localized(isArabic, "حفظ", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(localized(isArabic, "إلغاء", "Cancel"))
            }
        }
    )
}

private fun resolvePhonebookContact(context: Context, uri: Uri): Pair<String, String>? {
    return runCatching {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                if (number.isNotBlank()) name to number else null
            } else null
        }
    }.getOrNull()
}
