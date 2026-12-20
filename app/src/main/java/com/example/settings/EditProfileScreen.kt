/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.authentication.AuthErrorBanner
import com.example.domain.model.ModelCatalog
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

private val suggestedCountries = listOf(
    "Bangladesh",
    "United States",
    "United Kingdom",
    "India",
    "Canada",
    "Japan",
    "Germany"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(
    profileViewModel: ProfileViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile by profileViewModel.userProfile.collectAsStateWithLifecycle()
    val settings by profileViewModel.settings.collectAsStateWithLifecycle()
    val isGuest by profileViewModel.isGuest.collectAsStateWithLifecycle()
    val uiState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    BackHandler(enabled = !uiState.isSavingProfile) {
        profileViewModel.clearNotices()
        onBack()
    }

    val seedKey = if (isGuest) "guest_${settings.guestDisplayName}" else (profile?.effectiveUid ?: "none")
    var fullName by remember(seedKey, profile?.effectiveFullName) {
        mutableStateOf(
            if (isGuest) settings.guestDisplayName else profile?.effectiveFullName.orEmpty()
        )
    }
    var username by remember(seedKey, profile?.username) {
        mutableStateOf(profile?.username.orEmpty())
    }
    var phoneNumber by remember(seedKey, profile?.phoneNumber) {
        mutableStateOf(profile?.phoneNumber.orEmpty())
    }
    var bio by remember(seedKey, profile?.bio) {
        mutableStateOf(profile?.bio.orEmpty())
    }
    var country by remember(seedKey, profile?.country) {
        mutableStateOf(profile?.country.orEmpty())
    }
    var language by remember(seedKey, profile?.effectiveLanguage) {
        mutableStateOf(
            if (isGuest) settings.preferredLanguage else profile?.effectiveLanguage ?: settings.preferredLanguage
        )
    }
    var callForYouName by remember(seedKey, profile?.callForYouName, settings.callForYouName) {
        mutableStateOf(
            profile?.callForYouName?.ifBlank { settings.callForYouName } ?: settings.callForYouName
        )
    }
    var linkedTextModel by remember(seedKey, settings.activeTextModel, profile?.preferredTextModelId) {
        mutableStateOf(
            settings.activeTextModel.ifBlank { profile?.resolvedPreferredTextModel().orEmpty() }
                .ifBlank { ModelCatalog.DEFAULT_TEXT_MODEL }
        )
    }
    var linkedVoiceModel by remember(seedKey, settings.activeVoiceModel, profile?.preferredVoiceModelId) {
        mutableStateOf(
            settings.activeVoiceModel.ifBlank { profile?.resolvedPreferredVoiceModel().orEmpty() }
                .ifBlank { ModelCatalog.DEFAULT_LIVE_MODEL }
        )
    }
    var linkedImageModel by remember(seedKey, settings.imageModelId, profile?.preferredImageModelId) {
        mutableStateOf(
            settings.imageModelId.ifBlank { profile?.resolvedPreferredImageModel().orEmpty() }
                .ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL }
        )
    }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var removeExistingPhoto by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri
            removeExistingPhoto = false
            profileViewModel.clearNotices()
        }
    }

    LaunchedEffect(uiState.profileSavedEvent) {
        if (uiState.profileSavedEvent) {
            profileViewModel.clearNotices()
            onBack()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 1.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyraFloatingCircleButton(
                        onClick = {
                            if (!uiState.isSavingProfile) {
                                profileViewModel.clearNotices()
                                onBack()
                            }
                        },
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 5.dp,
                        modifier = Modifier.testTag("edit_profile_back_button")
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Edit Profile",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = if (isGuest) "Local guest identity" else "Synced with Firebase Firestore & Storage",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                AuthErrorBanner(uiState.errorMessage.orEmpty())
            }
            if (!uiState.successMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = myra.success.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.successMessage.orEmpty(),
                        color = myra.success,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // Profile Picture Picker Card
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val previewModel: Any? = when {
                        selectedPhotoUri != null -> selectedPhotoUri
                        removeExistingPhoto -> null
                        !isGuest && !profile?.photoUrl.isNullOrBlank() -> profile?.photoUrl
                        else -> null
                    }

                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .border(
                                width = 2.5.dp,
                                brush = Brush.linearGradient(
                                    listOf(myra.accentSecondary, myra.accentPrimary, myra.accentTertiary)
                                ),
                                shape = CircleShape
                            )
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewModel != null) {
                            AsyncImage(
                                model = previewModel,
                                contentDescription = "Selected profile picture",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = "Default avatar",
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(54.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    if (!isGuest) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MyraFloatingOutlinedButton(
                                text = if (previewModel == null) "Upload Photo" else "Change Photo",
                                icon = Icons.Rounded.CameraAlt,
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !uiState.isSavingProfile,
                                modifier = Modifier.testTag("edit_profile_pick_photo_button")
                            )
                            if (previewModel != null) {
                                MyraFloatingActionPill(
                                    label = "Remove",
                                    icon = Icons.Rounded.DeleteOutline,
                                    accentColor = myra.danger,
                                    onClick = {
                                        if (!uiState.isSavingProfile) {
                                            selectedPhotoUri = null
                                            removeExistingPhoto = true
                                        }
                                    },
                                    modifier = Modifier.testTag("edit_profile_remove_photo_button")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "JPG, PNG, or WebP up to 5 MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        StatusBadgePill(label = "SIGN IN FOR PHOTO UPLOAD", accentColor = myra.accentSecondary)
                    }
                }
            }

            // Personal Details Form Card
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Personal Information", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("Full Name *") },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_profile_full_name_input")
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = callForYouName,
                    onValueChange = { if (it.length <= 40) callForYouName = it },
                    label = { Text("Call for you (What MYRA calls you)") },
                    placeholder = { Text("e.g. Boss, Sir, Bhai, Captain") },
                    leadingIcon = { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null) },
                    supportingText = { Text("${callForYouName.length}/40 chars · Leave empty for Boss") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_profile_call_for_you_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Boss", "Sir", "Bhai", "Friend").forEach { preset ->
                        MyraFloatingChip(
                            selected = callForYouName.trim().equals(preset, ignoreCase = true),
                            onClick = { callForYouName = preset },
                            label = preset
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))

                if (!isGuest) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username") },
                        leadingIcon = { Icon(Icons.Rounded.AlternateEmail, contentDescription = null) },
                        supportingText = { Text("3–32 chars: letters, numbers, dots, or underscores") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_profile_username_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = profile?.email.orEmpty(),
                        onValueChange = {},
                        readOnly = true,
                        enabled = false,
                        label = { Text("Email Address (Firebase Auth)") },
                        leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                        supportingText = { Text("Managed by Firebase Authentication") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it },
                        label = { Text("Phone Number") },
                        leadingIcon = { Icon(Icons.Rounded.Phone, contentDescription = null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_profile_phone_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = bio,
                        onValueChange = { if (it.length <= 300) bio = it },
                        label = { Text("Bio / About Me") },
                        supportingText = { Text("${bio.length}/300 characters") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_profile_bio_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = country,
                        onValueChange = { country = it },
                        label = { Text("Country") },
                        leadingIcon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_profile_country_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestedCountries.forEach { presetCountry ->
                            MyraFloatingChip(
                                selected = country.equals(presetCountry, ignoreCase = true),
                                onClick = { country = presetCountry },
                                label = presetCountry
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Preferred Language", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModelCatalog.supportedLanguages.forEach { lang ->
                        MyraFloatingChip(
                            selected = language.equals(lang, ignoreCase = true),
                            onClick = { language = lang },
                            label = lang
                        )
                    }
                }
            }

            // Link Profile to AI Models Card
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_profile_ai_models_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Linked AI Models", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Bind your preferred Text, Live Voice, and Nano Banana models to your profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text("Text Chat Model", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModelCatalog.textModels.forEach { option ->
                        MyraFloatingChip(
                            selected = linkedTextModel == option.id,
                            onClick = { linkedTextModel = option.id },
                            label = option.displayName
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Live Voice Model", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModelCatalog.liveVoiceModels.forEach { option ->
                        MyraFloatingChip(
                            selected = linkedVoiceModel == option.id,
                            onClick = { linkedVoiceModel = option.id },
                            label = option.displayName
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Nano Banana Image Model", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModelCatalog.imageModels.forEach { option ->
                        MyraFloatingChip(
                            selected = linkedImageModel == option.id,
                            onClick = { linkedImageModel = option.id },
                            label = option.displayName
                        )
                    }
                }
            }

            if (uiState.isSavingProfile) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = myra.accentPrimary,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (uiState.isUploadingPhoto) "Uploading profile photo..." else "Saving profile changes...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = myra.accentPrimary
                    )
                }
            }

            MyraPrimaryButton(
                text = if (uiState.isSavingProfile) "Saving..." else "Save Changes",
                onClick = {
                    profileViewModel.saveEditedProfile(
                        fullName = fullName,
                        username = username,
                        phoneNumber = phoneNumber,
                        bio = bio,
                        country = country,
                        language = language,
                        newPhotoUri = selectedPhotoUri,
                        removeExistingPhoto = removeExistingPhoto,
                        callForYouName = callForYouName,
                        preferredTextModelId = linkedTextModel,
                        preferredVoiceModelId = linkedVoiceModel,
                        preferredImageModelId = linkedImageModel
                    )
                },
                enabled = !uiState.isSavingProfile,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_profile_save_button")
            )

            MyraFloatingOutlinedButton(
                text = "Cancel",
                onClick = {
                    profileViewModel.clearNotices()
                    onBack()
                },
                enabled = !uiState.isSavingProfile,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_profile_cancel_button")
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
