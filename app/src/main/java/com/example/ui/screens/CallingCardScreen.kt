package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AppPreferences
import com.example.data.CallingCardVisibility
import com.example.data.ContactCallingCard
import com.example.data.LocalContactEntity
import com.example.sip.SipAccountConfig
import com.example.ui.components.ContactAvatar
import com.example.ui.theme.CallGreenBright
import com.example.ui.theme.CallRed
import com.example.ui.theme.CallScreenBottom
import com.example.ui.theme.CallScreenTop

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallingCardScreen(
    accountConfig: SipAccountConfig,
    preferences: AppPreferences,
    contacts: List<LocalContactEntity>,
    onCopyPhoto: (Uri, String, (String) -> Unit) -> Unit,
    onSaveYourCard: (name: String, photoUri: String, visibility: CallingCardVisibility) -> Unit,
    onSaveContactCard: (ContactCallingCard) -> Unit,
    onRemoveContactCard: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var showEditYourCard by remember { mutableStateOf(false) }
    var showCreateContactCard by remember { mutableStateOf(false) }
    var previewCard by remember { mutableStateOf<Pair<String, Pair<String, String>>?>(null) }

    val yourDisplayName = preferences.yourCallingCardName.ifBlank {
        accountConfig.displayName.ifBlank { accountConfig.username.ifBlank { "Your Name" } }
    }
    val yourNumber = accountConfig.username.ifBlank { "SIP Line" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calling card") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Your calling card", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Personalize how your calling card appears on outgoing calls and previews.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                if (preferences.yourCallingCardPhotoUri.isNotBlank()) {
                                    AsyncImage(
                                        model = preferences.yourCallingCardPhotoUri,
                                        contentDescription = yourDisplayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.PersonOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(yourDisplayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                Text(yourNumber, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Visible to: ${preferences.callingCardVisibility.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { showEditYourCard = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).testTag("your_calling_card_edit_button")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit")
                            }
                            Button(
                                onClick = {
                                    previewCard = Triple(yourDisplayName, yourNumber, preferences.yourCallingCardPhotoUri)
                                        .let { it.first to (it.second to it.third) }
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).testTag("your_calling_card_preview_button")
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Preview")
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Contact calling card", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "Customize full-screen photos & titles shown during calls with a contact.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = { showCreateContactCard = true },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("create_contact_calling_card_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create")
                    }
                }
            }

            val savedCards = preferences.contactCallingCards.values.toList()
            if (savedCards.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No contact calling cards yet", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Tap Create to pick a portrait photo for any contact on your Call Screen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(savedCards, key = { it.number }) { card ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                previewCard = card.displayName.ifBlank { card.number } to (card.number to card.photoUri)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(name = card.displayName.ifBlank { card.number }, photoUri = card.photoUri.takeIf { it.isNotBlank() }, size = 46.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(card.displayName.ifBlank { card.number }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(card.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = {
                                previewCard = card.displayName.ifBlank { card.number } to (card.number to card.photoUri)
                            }) {
                                Icon(Icons.Rounded.Visibility, contentDescription = "Preview calling card")
                            }
                            IconButton(onClick = { onRemoveContactCard(card.number) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove calling card")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditYourCard) {
        EditYourCallingCardDialog(
            initialName = yourDisplayName,
            initialPhotoUri = preferences.yourCallingCardPhotoUri,
            initialVisibility = preferences.callingCardVisibility,
            onCopyPhoto = onCopyPhoto,
            onDismiss = { showEditYourCard = false },
            onSave = { name, photo, vis ->
                onSaveYourCard(name, photo, vis)
                showEditYourCard = false
            }
        )
    }

    if (showCreateContactCard) {
        CreateContactCallingCardDialog(
            contacts = contacts,
            onCopyPhoto = onCopyPhoto,
            onDismiss = { showCreateContactCard = false },
            onSave = { card ->
                onSaveContactCard(card)
                showCreateContactCard = false
            }
        )
    }

    previewCard?.let { (name, numAndPhoto) ->
        CallingCardFullPreviewDialog(
            displayName = name,
            number = numAndPhoto.first,
            photoUri = numAndPhoto.second,
            onDismiss = { previewCard = null }
        )
    }
}

@Composable
private fun EditYourCallingCardDialog(
    initialName: String,
    initialPhotoUri: String,
    initialVisibility: CallingCardVisibility,
    onCopyPhoto: (Uri, String, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, CallingCardVisibility) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var photoUri by remember { mutableStateOf(initialPhotoUri) }
    var visibility by remember { mutableStateOf(initialVisibility) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onCopyPhoto(uri, "mycard") { copied -> photoUri = copied }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your calling card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(name = name.ifBlank { "Me" }, photoUri = photoUri.takeIf { it.isNotBlank() }, size = 56.dp)
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick photo")
                    }
                    if (photoUri.isNotBlank()) {
                        TextButton(onClick = { photoUri = "" }) { Text("Clear") }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Who can see your calling card", style = MaterialTheme.typography.labelLarge)
                CallingCardVisibility.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { visibility = option }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = visibility == option, onClick = { visibility = option })
                        Spacer(Modifier.width(6.dp))
                        Text(option.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name.trim(), photoUri, visibility) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CreateContactCallingCardDialog(
    contacts: List<LocalContactEntity>,
    onCopyPhoto: (Uri, String, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (ContactCallingCard) -> Unit
) {
    var number by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onCopyPhoto(uri, "contact") { copied -> photoUri = copied }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create calling card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (contacts.isNotEmpty()) {
                    Text("Quick fill from contacts:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        contacts.take(3).forEach { c ->
                            OutlinedButton(
                                onClick = {
                                    name = c.name
                                    number = c.number
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Contact name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text("Phone or SIP number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(name = name.ifBlank { "?" }, photoUri = photoUri.takeIf { it.isNotBlank() }, size = 54.dp)
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Choose photo")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = number.isNotBlank(),
                onClick = {
                    onSave(
                        ContactCallingCard(
                            number = number.trim(),
                            displayName = name.trim().ifBlank { number.trim() },
                            photoUri = photoUri
                        )
                    )
                }
            ) { Text("Save Card") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CallingCardFullPreviewDialog(
    displayName: String,
    number: String,
    photoUri: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(CallScreenTop, CallScreenBottom, Color(0xFF071322))
                    )
                )
        ) {
            if (photoUri.isNotBlank()) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.72f)
                                )
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = Color.White)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Incoming SIP call…",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.85f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = displayName,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "SIP • $number",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.82f)
                )
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Surface(shape = CircleShape, color = CallRed, modifier = Modifier.size(70.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.CallEnd, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                    Surface(shape = CircleShape, color = CallGreenBright, modifier = Modifier.size(70.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Call, contentDescription = null, tint = Color(0xFF052E16), modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    }
}
