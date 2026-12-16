package com.falls.kiwimessages.ui

import android.content.Context
import android.provider.ContactsContract
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PickableContact(
    val name: String,
    val phone: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewMessageScreen(
    hasContactsPermission: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onBack: () -> Unit,
    onSendNewMessage: (recipients: List<String>, body: String) -> Unit
) {
    val context = LocalContext.current
    var toInput by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<PickableContact>>(emptyList()) }
    val selectedRecipients = remember { mutableStateListOf<PickableContact>() }

    LaunchedEffect(hasContactsPermission) {
        contacts = if (hasContactsPermission) {
            loadPhoneContacts(context)
        } else {
            emptyList()
        }
    }

    fun toggleRecipient(contact: PickableContact) {
        val existingIdx = selectedRecipients.indexOfFirst {
            it.phone.filter(Char::isDigit) == contact.phone.filter(Char::isDigit) &&
                    contact.phone.filter(Char::isDigit).isNotEmpty()
        }
        if (existingIdx >= 0) {
            selectedRecipients.removeAt(existingIdx)
        } else {
            selectedRecipients.add(contact)
        }
        toInput = ""
    }

    val filteredContacts = remember(contacts, toInput) {
        val q = toInput.trim()
        if (q.isEmpty()) {
            contacts
        } else {
            contacts.filter {
                it.name.contains(q, ignoreCase = true) ||
                        it.phone.contains(q, ignoreCase = true)
            }
        }
    }

    val quickRowContacts = remember(filteredContacts) {
        filteredContacts.take(8)
    }

    val colorScheme = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colorScheme.background,
        topBar = {
            Surface(
                color = colorScheme.surface,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "To",
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        OutlinedTextField(
                            value = toInput,
                            onValueChange = { toInput = it },
                            placeholder = {
                                Text(
                                    text = "Name or phone number",
                                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colorScheme.onSurface,
                                unfocusedTextColor = colorScheme.onSurface,
                                cursorColor = accentColor,
                                focusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                unfocusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                focusedBorderColor = accentColor,
                                unfocusedBorderColor = colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                    }

                    if (selectedRecipients.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 48.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            selectedRecipients.forEach { person ->
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            start = 4.dp,
                                            end = 8.dp,
                                            top = 3.dp,
                                            bottom = 3.dp
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(accentColor.copy(alpha = 0.2f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = person.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = accentColor
                                            )
                                        }
                                        Text(
                                            text = person.name,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Remove ${person.name}",
                                            tint = colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clip(CircleShape)
                                                .clickable { selectedRecipients.remove(person) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = {
                            Text(
                                text = "Type a message",
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        },
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colorScheme.onSurface,
                            unfocusedTextColor = colorScheme.onSurface,
                            cursorColor = accentColor,
                            focusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            unfocusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = colorScheme.outlineVariant
                        ),
                        modifier = Modifier.weight(1f),
                        maxLines = 4
                    )
                    val canSend = draft.trim().isNotEmpty() &&
                            (selectedRecipients.isNotEmpty() || toInput.trim().isNotEmpty())
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (canSend) accentColor else colorScheme.surfaceVariant)
                            .clickable(enabled = canSend) {
                                val recipients = buildList {
                                    selectedRecipients.forEach { add(it.phone) }
                                    val manual = toInput.trim()
                                    if (manual.isNotEmpty() && none {
                                            it.filter(Char::isDigit) == manual.filter(Char::isDigit) &&
                                                    manual.filter(Char::isDigit).isNotEmpty()
                                        }
                                    ) {
                                        add(manual)
                                    }
                                }
                                val cleanBody = draft.trim()
                                if (recipients.isNotEmpty() && cleanBody.isNotEmpty()) {
                                    onSendNewMessage(recipients, cleanBody)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = if (canSend) Color.White else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (quickRowContacts.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(quickRowContacts, key = { "${it.name}_${it.phone}" }) { contact ->
                        val isPicked = selectedRecipients.any {
                            it.phone.filter(Char::isDigit) == contact.phone.filter(Char::isDigit)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .animateItem()
                                .width(68.dp)
                                .clickable { toggleRecipient(contact) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isPicked) accentColor.copy(alpha = 0.22f)
                                        else colorScheme.surfaceVariant
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = contact.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = if (isPicked) accentColor else colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = contact.name,
                                fontSize = 12.sp,
                                color = colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                HorizontalDivider(color = colorScheme.outlineVariant)
            }

            Text(
                text = if (hasContactsPermission) "Contacts (tap to select multiple)" else "Enter a phone number above",
                style = MaterialTheme.typography.labelMedium,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredContacts, key = { "list_${it.name}_${it.phone}" }) { contact ->
                    val isPicked = selectedRecipients.any {
                        it.phone.filter(Char::isDigit) == contact.phone.filter(Char::isDigit)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .background(
                                if (isPicked) accentColor.copy(alpha = 0.10f)
                                else Color.Transparent
                            )
                            .clickable { toggleRecipient(contact) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isPicked) accentColor else colorScheme.surfaceVariant
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isPicked) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text(
                                    text = contact.name.firstOrNull()?.uppercaseChar()?.toString() ?: "#",
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.name,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = colorScheme.onBackground
                            )
                            Text(
                                text = contact.phone,
                                fontSize = 13.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun loadPhoneContacts(context: Context): List<PickableContact> =
    withContext(Dispatchers.IO) {
        val list = mutableListOf<PickableContact>()
        val seenPhones = mutableSetOf<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx).orEmpty().trim()
                    val phone = cursor.getString(numIdx).orEmpty().trim()
                    val digits = phone.filter { it.isDigit() }
                    if (name.isNotEmpty() && digits.length >= 7 && seenPhones.add(digits)) {
                        list.add(PickableContact(name = name, phone = phone))
                    }
                }
            }
            list
        } catch (_: SecurityException) {
            emptyList()
        }
    }