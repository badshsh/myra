/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.authentication.AuthErrorBanner
import com.example.domain.model.ModelCatalog
import com.example.firebase.hasPasswordProvider
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    settingsViewModel: SettingsViewModel,
    profileViewModel: ProfileViewModel,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenCallForYou: () -> Unit = {},
    onOpenAiModels: () -> Unit = {},
    onOpenAboutLegal: () -> Unit = {},
    onOpenSidebar: () -> Unit = {},
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val isGuest by profileViewModel.isGuest.collectAsStateWithLifecycle()
    val profile by profileViewModel.userProfile.collectAsStateWithLifecycle()
    val firebaseUser by profileViewModel.currentUser.collectAsStateWithLifecycle()
    val profileUiState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val settingsUiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val overview by settingsViewModel.agentOverview.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    val effectiveDisplayName = if (isGuest) {
        settings.guestDisplayName
    } else {
        profile?.effectiveFullName?.ifBlank { firebaseUser?.displayName ?: "MYRA Explorer" }
            ?: firebaseUser?.displayName?.ifBlank { "MYRA Explorer" }
            ?: "MYRA Explorer"
    }
    val effectiveEmail = if (isGuest) {
        "Local Guest Session · On-device storage"
    } else {
        profile?.email?.ifBlank { firebaseUser?.email.orEmpty() } ?: firebaseUser?.email.orEmpty()
    }
    val effectiveUid = if (isGuest) {
        "guest-local"
    } else {
        profile?.effectiveUid?.ifBlank { firebaseUser?.uid.orEmpty() } ?: firebaseUser?.uid.orEmpty()
    }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val createdDateText = remember(profile?.createdAt, firebaseUser?.metadata?.creationTimestamp, isGuest) {
        if (isGuest) {
            "On-device session"
        } else {
            val fsDate = profile?.createdAt?.toDate()
            val authDate = firebaseUser?.metadata?.creationTimestamp?.takeIf { it > 0L }?.let { java.util.Date(it) }
            (fsDate ?: authDate)?.let { dateFormatter.format(it) } ?: "Syncing..."
        }
    }
    val completion = remember(profile, isGuest) {
        profile?.completionStats()
    }
    val hasPasswordAuth = firebaseUser?.hasPasswordProvider() == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                MyraFloatingCircleButton(
                    onClick = onOpenSidebar,
                    icon = Icons.Rounded.Menu,
                    contentDescription = "Open MYRA sidebar",
                    size = 48.dp,
                    restingElevation = if (myra.isDark) 4.dp else 6.dp,
                    modifier = Modifier.testTag("profile_open_sidebar_button")
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Profile",
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Identity, account & preferences",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            MyraFloatingCircleButton(
                onClick = onOpenSettings,
                icon = Icons.Rounded.Settings,
                contentDescription = "Open settings",
                size = 48.dp,
                contentColor = myra.accentPrimary,
                restingElevation = if (myra.isDark) 4.dp else 6.dp,
                modifier = Modifier.testTag("profile_settings_shortcut_button")
            )
        }

        val combinedError = profileUiState.errorMessage ?: settingsUiState.errorMessage
        val combinedSuccess = profileUiState.successMessage ?: settingsUiState.feedbackMessage
        if (!combinedError.isNullOrBlank()) {
            AuthErrorBanner(combinedError)
        }
        if (!combinedSuccess.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = myra.success.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, myra.success.copy(alpha = 0.30f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = combinedSuccess,
                    color = myra.success,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Hero Profile Identity Card
        MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .border(
                            width = 2.5.dp,
                            brush = Brush.linearGradient(
                                listOf(myra.accentPrimary, myra.accentSecondary, myra.accentTertiary)
                            ),
                            shape = CircleShape
                        )
                        .padding(4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (!isGuest && !profile?.photoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = profile?.photoUrl,
                            contentDescription = "Profile photo",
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
                                val initials = effectiveDisplayName
                                    .split(" ")
                                    .filter { it.isNotBlank() }
                                    .take(2)
                                    .joinToString("") { it.first().uppercase() }
                                if (initials.isNotBlank()) {
                                    Text(
                                        text = initials,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = myra.accentPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = "Profile avatar",
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = effectiveDisplayName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!isGuest && !profile?.username.isNullOrBlank()) {
                        Text(
                            text = "@${profile?.username}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = myra.accentPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = effectiveEmail.ifBlank { "No email attached" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusBadgePill(
                            label = if (isGuest) "GUEST MODE" else "FIREBASE SYNCED",
                            accentColor = if (isGuest) myra.accentSecondary else myra.success
                        )
                        if (!isGuest && firebaseUser?.isEmailVerified == true) {
                            StatusBadgePill(label = "VERIFIED", accentColor = myra.accentPrimary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "USER ID",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = effectiveUid.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(effectiveUid))
                        Toast.makeText(context, "User ID copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy User ID",
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "MEMBER SINCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = createdDateText,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            MyraPrimaryButton(
                text = "Edit Profile",
                onClick = {
                    profileViewModel.clearNotices()
                    onEditProfile()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_edit_button")
            )

            if (isGuest) {
                Spacer(modifier = Modifier.height(10.dp))
                MyraFloatingOutlinedButton(
                    text = "Sign in with Google (Cloud Sync & Photo Upload)",
                    onClick = { settingsViewModel.upgradeGuestWithGoogle(context, credentialManager) },
                    enabled = !settingsUiState.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_google_upgrade_button")
                )
            }
        }

        // Profile Completion Indicator Card
        if (!isGuest && completion != null) {
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Profile Completion",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    StatusBadgePill(
                        label = "${completion.percentage}%",
                        accentColor = if (completion.percentage == 100) myra.success else myra.accentPrimary
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { completion.fraction.coerceIn(0f, 1f) },
                    color = if (completion.percentage == 100) myra.success else myra.accentPrimary,
                    trackColor = myra.accentPrimary.copy(alpha = 0.14f),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (completion.missingFields.isEmpty()) {
                        "Your profile is 100% complete!"
                    } else {
                        "Add ${completion.missingFields.take(3).joinToString(", ")} to complete your profile."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Detailed Profile Fields Card
        if (!isGuest) {
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Profile Details", style = MaterialTheme.typography.titleMedium)
                    MyraFloatingActionPill(
                        label = "Edit",
                        icon = Icons.Rounded.Edit,
                        onClick = onEditProfile
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                ProfileInfoRow(Icons.Rounded.Badge, "Full Name", effectiveDisplayName)
                ProfileInfoRow(
                    Icons.Rounded.RecordVoiceOver,
                    "Call for you",
                    profile?.effectiveCallForYouName(settings.callForYouName) ?: settings.effectiveCallForYou
                )
                ProfileInfoRow(Icons.Rounded.AlternateEmail, "Username", profile?.username?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "Not set")
                ProfileInfoRow(Icons.Rounded.Email, "Email", effectiveEmail.ifBlank { "Not set" })
                ProfileInfoRow(Icons.Rounded.Phone, "Phone Number", profile?.phoneNumber?.ifBlank { "Not set" } ?: "Not set")
                ProfileInfoRow(Icons.Rounded.Public, "Country", profile?.country?.ifBlank { "Not set" } ?: "Not set")
                ProfileInfoRow(Icons.Rounded.Language, "Language", profile?.effectiveLanguage ?: settings.preferredLanguage)
                ProfileInfoRow(Icons.Rounded.CalendarMonth, "Account Created", createdDateText)
                if (!profile?.bio.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = myra.accentPrimary.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.16f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "BIO / ABOUT ME",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = myra.accentPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = profile?.bio.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }

        // Linked AI Models & Call Identity Card
        val resolvedCallForYou = profile?.effectiveCallForYouName(settings.callForYouName)
            ?: settings.effectiveCallForYou
        MyraGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_linked_ai_card"),
            highlighted = true
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = myra.accentPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Linked AI Models", style = MaterialTheme.typography.titleMedium)
                }
                StatusBadgePill(label = "PROFILE SYNCED", accentColor = myra.success)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Your profile identity, \"Call for you\" name ($resolvedCallForYou), and preferred AI models stay synchronized across Text Chat, Live Voice, and Nano Banana.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))
            ProfileInfoRow(Icons.Rounded.RecordVoiceOver, "Call for you", resolvedCallForYou)
            ProfileInfoRow(Icons.Rounded.Memory, "Text AI", ModelCatalog.displayLabelForModel(settings.activeTextModel))
            ProfileInfoRow(Icons.Rounded.GraphicEq, "Live Voice AI", ModelCatalog.displayLabelForModel(settings.activeVoiceModel))
            ProfileInfoRow(Icons.Rounded.AutoAwesome, "Image AI", ModelCatalog.displayLabelForModel(settings.imageModelId))

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Switch Text Chat Model",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = myra.accentSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModelCatalog.textModels.forEach { option ->
                    MyraFloatingChip(
                        selected = !settings.useCustomTextModel && settings.textModelId == option.id,
                        onClick = { profileViewModel.updateLinkedAiModels(textModelId = option.id) },
                        label = option.displayName
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Switch Live Voice Model",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = myra.accentPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModelCatalog.liveVoiceModels.forEach { option ->
                    MyraFloatingChip(
                        selected = !settings.useCustomVoiceModel && settings.voiceModelId == option.id,
                        onClick = { profileViewModel.updateLinkedAiModels(voiceModelId = option.id) },
                        label = option.displayName
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Switch Nano Banana Image Model",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = myra.accentTertiary
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModelCatalog.imageModels.forEach { option ->
                    MyraFloatingChip(
                        selected = settings.imageModelId == option.id,
                        onClick = { profileViewModel.updateLinkedAiModels(imageModelId = option.id) },
                        label = option.displayName
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MyraFloatingActionPill(
                    label = "Call for you",
                    icon = Icons.Rounded.RecordVoiceOver,
                    onClick = onOpenCallForYou,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_call_for_you_button")
                )
                MyraFloatingActionPill(
                    label = "All AI Models",
                    icon = Icons.Rounded.Memory,
                    accentColor = myra.accentSecondary,
                    onClick = onOpenAiModels,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_ai_models_button")
                )
            }
        }

        // Personal Agent Hub Summary
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Personal Agent Hub", style = MaterialTheme.typography.titleMedium)
                StatusBadgePill(label = "VOICE-MANAGED", accentColor = myra.accentPrimary)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tasks, notes, reminders, alarms, and automation rules stay active hands-free via Voice Mode.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AgentStatTile(
                    icon = Icons.Rounded.CheckCircleOutline,
                    count = overview.pendingTasks,
                    label = "Tasks",
                    accent = myra.accentSecondary,
                    modifier = Modifier.weight(1f)
                )
                AgentStatTile(
                    icon = Icons.Rounded.StickyNote2,
                    count = overview.savedNotes,
                    label = "Notes",
                    accent = myra.accentTertiary,
                    modifier = Modifier.weight(1f)
                )
                AgentStatTile(
                    icon = Icons.Rounded.NotificationsActive,
                    count = overview.activeReminders,
                    label = "Reminders",
                    accent = myra.success,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AgentStatTile(
                    icon = Icons.Rounded.Alarm,
                    count = overview.activeAlarms,
                    label = "Alarms & Timers",
                    accent = myra.warning,
                    modifier = Modifier.weight(1f)
                )
                AgentStatTile(
                    icon = Icons.Rounded.Schedule,
                    count = overview.enabledAutomations,
                    label = "Voice Rules",
                    accent = myra.accentPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Account Management & Security Card
        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Manage Account & Security", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))

            if (!isGuest) {
                if (hasPasswordAuth) {
                    AccountActionRow(
                        icon = Icons.Rounded.Key,
                        title = "Change Password",
                        subtitle = "Requires current password re-authentication",
                        accent = myra.accentPrimary,
                        onClick = { showChangePasswordDialog = true },
                        testTag = "profile_change_password_button"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AccountActionRow(
                        icon = Icons.Rounded.LockReset,
                        title = "Send Password Reset Email",
                        subtitle = "Email a reset link to $effectiveEmail",
                        accent = myra.accentSecondary,
                        onClick = { profileViewModel.sendPasswordResetToCurrentUser() },
                        testTag = "profile_reset_password_button"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                } else {
                    AccountActionRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Google Sign-In Active",
                        subtitle = "Password and recovery managed via your Google Account",
                        accent = myra.success,
                        onClick = {},
                        showChevron = false
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (firebaseUser?.isEmailVerified == false) {
                    AccountActionRow(
                        icon = Icons.Rounded.Email,
                        title = "Verify Email Address",
                        subtitle = "Send verification link to $effectiveEmail",
                        accent = myra.warning,
                        onClick = { profileViewModel.sendVerificationEmail() }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            AccountActionRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Voice & Audio Studio",
                subtitle = "${settings.activeVoiceOption.displayName} · ${settings.voiceLanguageSettings.defaultLanguage} · ${settings.personalityMode.displayName}",
                accent = myra.accentPrimary,
                onClick = onOpenVoiceSettings
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountActionRow(
                icon = Icons.Rounded.AdminPanelSettings,
                title = "Permissions Center",
                subtitle = "Microphone, default assistant, overlay orb & accessibility",
                accent = myra.accentSecondary,
                onClick = onOpenPermissions
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountActionRow(
                icon = Icons.Rounded.Settings,
                title = "All App Settings",
                subtitle = "Models, Wake Word, theme & privacy",
                accent = myra.accentTertiary,
                onClick = onOpenSettings
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountActionRow(
                icon = Icons.Rounded.Info,
                title = "About TOLBD & Legal",
                subtitle = "Owned by Sabbir Khan · Ownership, copyright & contact",
                accent = myra.accentPrimary,
                onClick = onOpenAboutLegal,
                testTag = "profile_about_tolbd_button"
            )
        }

        MyraFloatingButton(
            text = if (isGuest) "Exit Guest Mode" else "Sign Out",
            icon = Icons.AutoMirrored.Rounded.Logout,
            onClick = { settingsViewModel.signOutUser(credentialManager, onSignedOut) },
            containerColor = myra.accentPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_logout_button")
        )

        if (!isGuest) {
            MyraFloatingOutlinedButton(
                text = "Delete Account Permanently",
                icon = Icons.Rounded.DeleteForever,
                accentColor = myra.danger,
                onClick = { showDeleteAccountDialog = true },
                enabled = !profileUiState.isSecurityActionBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_delete_account_button")
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            isBusy = profileUiState.isSecurityActionBusy,
            onDismiss = { showChangePasswordDialog = false },
            onConfirm = { currentPwd, newPwd ->
                profileViewModel.updateAccountPassword(currentPwd, newPwd)
                showChangePasswordDialog = false
            }
        )
    }

    if (showDeleteAccountDialog) {
        DeleteAccountDialog(
            requiresPassword = hasPasswordAuth,
            isBusy = profileUiState.isSecurityActionBusy,
            onDismiss = { showDeleteAccountDialog = false },
            onConfirmDelete = { currentPwd ->
                showDeleteAccountDialog = false
                profileViewModel.deleteAccount(
                    activityContext = context,
                    credentialManager = credentialManager,
                    currentPassword = currentPwd,
                    onAccountDeleted = onSignedOut
                )
            }
        )
    }
}

@Composable
private fun ProfileInfoRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.myraColors.accentPrimary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(114.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AccountActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    showChevron: Boolean = true,
    testTag: String? = null
) {
    Surface(
        onClick = onClick,
        enabled = showChevron,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ChangePasswordDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (currentPassword: String, newPassword: String) -> Unit
) {
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPasswords by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Change Password") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Confirm your current password to update it securely.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                localError?.let { AuthErrorBanner(it) }
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it },
                    label = { Text("Current Password") },
                    singleLine = true,
                    visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text("New Password (min 6 chars)") },
                    singleLine = true,
                    visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Confirm New Password") },
                    trailingIcon = {
                        IconButton(onClick = { showPasswords = !showPasswords }) {
                            Icon(
                                if (showPasswords) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle password"
                            )
                        }
                    },
                    singleLine = true,
                    visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy,
                onClick = {
                    when {
                        currentPassword.isBlank() -> localError = "Enter your current password."
                        newPassword.length < 6 -> localError = "New password must be at least 6 characters."
                        newPassword != confirmPassword -> localError = "New passwords do not match."
                        else -> onConfirm(currentPassword, newPassword)
                    }
                }
            ) {
                Text("Update Password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DeleteAccountDialog(
    requiresPassword: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirmDelete: (currentPassword: String?) -> Unit
) {
    var currentPassword by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Delete Account?", color = MaterialTheme.myraColors.danger) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "This permanently deletes your MYRA profile, uploaded photos, conversations, and preferences from Firebase. This cannot be undone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                localError?.let { AuthErrorBanner(it) }
                if (requiresPassword) {
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = { currentPassword = it },
                        label = { Text("Enter Current Password to Confirm") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = "You will be asked to verify with Google before deletion completes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.myraColors.accentPrimary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy,
                onClick = {
                    if (requiresPassword && currentPassword.isBlank()) {
                        localError = "Current password is required to delete your account."
                    } else {
                        onConfirmDelete(if (requiresPassword) currentPassword else null)
                    }
                }
            ) {
                Text("Delete Forever", color = MaterialTheme.myraColors.danger, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AgentStatTile(
    icon: ImageVector,
    count: Int,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
