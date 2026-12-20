package com.example.settings

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.device.permissions.OsPermissionStatus
import com.example.device.permissions.PermissionActionType
import com.example.device.permissions.PermissionCategory
import com.example.device.permissions.PermissionInspector
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun PermissionsSubScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var triedAccessibilitySettings by remember { mutableStateOf(false) }
    var triedBatteryDirectPrompt by remember { mutableStateOf(false) }

    var pendingSingleRuntimePerm by remember { mutableStateOf<String?>(null) }
    var pendingGroupRuntimePerms by remember { mutableStateOf<List<String>>(emptyList()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionAudit(context)
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val perm = pendingSingleRuntimePerm
        pendingSingleRuntimePerm = null
        if (!granted && perm != null && PermissionInspector.isPermanentlyDeniedInActivity(context, perm)) {
            Toast.makeText(
                context,
                "Permission blocked by Android. Tap Permissions in App Info to enable it.",
                Toast.LENGTH_LONG
            ).show()
            runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
        }
        viewModel.refreshPermissionAudit(context)
    }

    val multiplePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val perms = pendingGroupRuntimePerms
        pendingGroupRuntimePerms = emptyList()
        val anyStillMissing = perms.filter { perm -> results[perm] != true }
        if (anyStillMissing.isNotEmpty() &&
            anyStillMissing.all { perm -> PermissionInspector.isPermanentlyDeniedInActivity(context, perm) }
        ) {
            Toast.makeText(
                context,
                "Permission blocked by Android. Open App Info -> Permissions to enable it.",
                Toast.LENGTH_LONG
            ).show()
            runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
        }
        viewModel.refreshPermissionAudit(context)
    }

    val specialAccessLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissionAudit(context)
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.refreshPermissionAudit(context)
        if (result.resultCode != Activity.RESULT_OK && !PermissionInspector.isDefaultAssistant(context)) {
            val openedFallback = PermissionInspector.openDefaultAssistantFallbackSettings(context)
            if (!openedFallback) {
                Toast.makeText(
                    context,
                    "Open Android Settings -> Apps -> Default apps -> Digital assistant app and select MYRA.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissionAudit(context)
        if (!PermissionInspector.isBatteryOptimizationIgnored(context)) {
            triedBatteryDirectPrompt = true
        }
    }

    val grouped = uiState.permissionAudit.groupBy { it.category }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 0.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        MyraFloatingCircleButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            size = 48.dp,
                            restingElevation = if (myra.isDark) 4.dp else 5.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Permissions Center",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    MyraFloatingActionPill(
                        label = "Recheck",
                        icon = Icons.Rounded.Refresh,
                        onClick = { viewModel.refreshPermissionAudit(context) },
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("permissions_recheck_button")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "MYRA always reads live permission states directly from Android OS — never cached flags.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionCategory.entries.forEach { category ->
                val items = grouped[category].orEmpty()
                if (items.isNotEmpty()) {
                    Text(
                        text = category.title.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = myra.accentPrimary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        text = category.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    items.forEach { item ->
                        val badgeColor = when (item.status) {
                            OsPermissionStatus.GRANTED, OsPermissionStatus.NOT_REQUIRED -> myra.success
                            OsPermissionStatus.DENIED -> myra.warning
                            OsPermissionStatus.PERMANENTLY_DENIED -> myra.danger
                            OsPermissionStatus.UNSUPPORTED -> myra.accentPrimary
                        }
                        MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusBadgePill(label = item.status.label.uppercase(), accentColor = badgeColor)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Why needed: ${item.whyNeeded}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "How to revoke: ${item.howToRevoke}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (item.status != OsPermissionStatus.GRANTED &&
                                item.status != OsPermissionStatus.NOT_REQUIRED &&
                                item.status != OsPermissionStatus.UNSUPPORTED &&
                                item.actionType != PermissionActionType.NONE
                            ) {
                                Spacer(modifier = Modifier.height(10.dp))
                                MyraFloatingButton(
                                    text = when (item.actionType) {
                                        PermissionActionType.RUNTIME_PERMISSION,
                                        PermissionActionType.RUNTIME_PERMISSION_GROUP -> "Grant Permission"
                                        PermissionActionType.DEFAULT_ASSISTANT_ROLE -> "Set MYRA as Default Assistant"
                                        PermissionActionType.DEVICE_ADMIN_SETTINGS -> "Activate Device Admin"
                                        PermissionActionType.ACCESSIBILITY_SETTINGS -> "Enable Accessibility Service"
                                        PermissionActionType.DND_POLICY_SETTINGS -> "Grant Do Not Disturb Access"
                                        PermissionActionType.BATTERY_OPTIMIZATION_SETTINGS -> "Allow Unrestricted Battery"
                                        PermissionActionType.EXACT_ALARM_SETTINGS -> "Allow Exact Alarms"
                                        PermissionActionType.WRITE_SETTINGS_ACCESS -> "Allow Modify System Settings"
                                        PermissionActionType.OVERLAY_PERMISSION -> "Allow Floating MYRA Orb"
                                        PermissionActionType.ALL_FILES_ACCESS -> "Allow All Files Access"
                                        PermissionActionType.APP_DETAILS_SETTINGS -> "Open App Settings to Enable"
                                        PermissionActionType.NONE -> "Open System Setting"
                                    },
                                    onClick = {
                                        when (item.actionType) {
                                            PermissionActionType.RUNTIME_PERMISSION -> {
                                                item.runtimePermission?.let { perm ->
                                                    viewModel.markPermissionRequested(perm)
                                                    pendingSingleRuntimePerm = perm
                                                    runtimePermLauncher.launch(perm)
                                                }
                                            }
                                            PermissionActionType.RUNTIME_PERMISSION_GROUP -> {
                                                val perms = item.runtimePermissions.ifEmpty {
                                                    listOfNotNull(item.runtimePermission)
                                                }
                                                if (perms.isNotEmpty()) {
                                                    perms.forEach { viewModel.markPermissionRequested(it) }
                                                    pendingGroupRuntimePerms = perms
                                                    multiplePermLauncher.launch(perms.toTypedArray())
                                                }
                                            }
                                            PermissionActionType.DEFAULT_ASSISTANT_ROLE -> {
                                                runCatching {
                                                    roleLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildDefaultAssistantIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    if (!PermissionInspector.openDefaultAssistantFallbackSettings(context)) {
                                                        Toast.makeText(
                                                            context,
                                                            "Open Settings -> Apps -> Default apps -> Digital assistant app.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                            PermissionActionType.EXACT_ALARM_SETTINGS -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildExactAlarmSettingsIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    PermissionInspector.openExactAlarmSettings(context)
                                                }
                                            }
                                            PermissionActionType.DEVICE_ADMIN_SETTINGS -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildDeviceAdminIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    if (!PermissionInspector.openDeviceAdminSettings(context)) {
                                                        Toast.makeText(
                                                            context,
                                                            "Open Android Settings -> Security -> Device admin apps -> MYRA.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                            PermissionActionType.ACCESSIBILITY_SETTINGS -> {
                                                triedAccessibilitySettings = true
                                                if (!PermissionInspector.openAccessibilitySettings(context)) {
                                                    Toast.makeText(
                                                        context,
                                                        "Open Android Settings -> Accessibility -> MYRA Voice Automation & Screen.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                            PermissionActionType.DND_POLICY_SETTINGS -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildDndPolicySettingsIntent()
                                                        )
                                                    )
                                                }.onFailure {
                                                    PermissionInspector.openDndPolicySettings(context)
                                                }
                                            }
                                            PermissionActionType.WRITE_SETTINGS_ACCESS -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildWriteSettingsIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    PermissionInspector.openWriteSettings(context)
                                                }
                                            }
                                            PermissionActionType.BATTERY_OPTIMIZATION_SETTINGS -> {
                                                runCatching {
                                                    batteryLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildBatterySettingsIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    if (!PermissionInspector.openBatteryOptimizationSettings(context)) {
                                                        Toast.makeText(
                                                            context,
                                                            "Open App Info -> Battery -> Unrestricted.",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                            PermissionActionType.OVERLAY_PERMISSION -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildOverlaySettingsIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    PermissionInspector.openOverlaySettings(context)
                                                }
                                            }
                                            PermissionActionType.ALL_FILES_ACCESS -> {
                                                runCatching {
                                                    specialAccessLauncher.launch(
                                                        PermissionInspector.prepareForActivityLauncher(
                                                            context,
                                                            PermissionInspector.buildAllFilesAccessIntent(context)
                                                        )
                                                    )
                                                }.onFailure {
                                                    PermissionInspector.openAllFilesAccessSettings(context)
                                                }
                                            }
                                            PermissionActionType.APP_DETAILS_SETTINGS -> {
                                                runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
                                            }
                                            PermissionActionType.NONE -> Unit
                                        }
                                    },
                                    containerColor = myra.accentPrimary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("permission_action_${item.id}")
                                )

                                if (item.actionType == PermissionActionType.ACCESSIBILITY_SETTINGS && triedAccessibilitySettings) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Greyed out on Android 13+? Tap 'Open App Info (Allow Restricted Settings)', tap the top-right ⋮ menu -> 'Allow restricted settings', then open Accessibility again.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = myra.warning
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    MyraFloatingOutlinedButton(
                                        text = "Open App Info (Allow Restricted Settings)",
                                        onClick = {
                                            runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                if (item.actionType == PermissionActionType.BATTERY_OPTIMIZATION_SETTINGS && triedBatteryDirectPrompt) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    MyraFloatingOutlinedButton(
                                        text = "Open App Battery Settings List",
                                        onClick = {
                                            runCatching {
                                                context.startActivity(PermissionInspector.buildBatteryOptimizationListIntent(context))
                                            }.onFailure {
                                                runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                if (item.actionType == PermissionActionType.DEFAULT_ASSISTANT_ROLE) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    MyraFloatingOutlinedButton(
                                        text = "Open Default Assistant System Settings",
                                        onClick = {
                                            PermissionInspector.openDefaultAssistantFallbackSettings(context)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            MyraFloatingOutlinedButton(
                text = "Open Android App Info & Permissions",
                icon = Icons.Rounded.Settings,
                onClick = { runCatching { context.startActivity(PermissionInspector.buildAppDetailsIntent(context)) } },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
