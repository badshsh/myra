/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.chat

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.places.LocalPlacesRepository
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authentication.AuthErrorBanner
import com.example.core.ChatHapticCue
import com.example.core.performChatHaptic
import com.example.device.ScreenSnapshot
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.domain.model.OrbState
import com.example.imagegen.ImageGenAspectRatio
import com.example.personality.MyraEmotion
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraScreenHeaderBar
import com.example.presentation.components.MyraSparkleOrbBadge
import com.example.presentation.components.OfflineBanner
import com.example.presentation.components.QuickToolsAndRoutinesSheet
import com.example.presentation.components.StatusBadgePill
import androidx.compose.foundation.clickable
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.ui.theme.myraColors
import com.example.videogen.ChatVideoViewerDialog
import com.example.videogen.InlineChatVideoCard
import com.example.vision.CameraVisionCaptureDialog
import com.example.voice.MyraVoiceOrb
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenVoice: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenSidebar: () -> Unit = {},
    onOpenImageStudio: () -> Unit = {},
    onOpenCodingAgent: () -> Unit = {},
    onOpenMuseAgent: () -> Unit = {},
    userName: String = "Explorer",
    photoUrl: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val routingBadgeLabel by viewModel.routingBadgeLabel.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val voicePreviewState by viewModel.voicePreviewState.collectAsStateWithLifecycle()
    val hapticEnabled by rememberUpdatedState(settings.hapticFeedback)
    val myra = MaterialTheme.myraColors

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToBottom by remember {
        derivedStateOf { listState.canScrollForward }
    }
    var showModelMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var showCameraVision by remember { mutableStateOf(false) }
    var showScreenAnalysisDialog by remember { mutableStateOf(false) }
    var showQuickToolsSheet by remember { mutableStateOf(false) }
    var attachAsScreenAnalysis by remember { mutableStateOf(false) }
    var inspectedPhoto by remember { mutableStateOf<Pair<String, String>?>(null) }
    var inspectedVideo by remember { mutableStateOf<Pair<String, String>?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val forScreen = attachAsScreenAnalysis
        attachAsScreenAnalysis = false
        if (uri != null) {
            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
            viewModel.attachImageFromUri(context, uri)
            if (forScreen && uiState.inputText.isBlank()) {
                viewModel.onInputChanged(
                    "Analyze this screen in detail: summarize key information, explain any alerts or UI shown, and answer visible questions."
                )
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraVision = true
        } else {
            Toast.makeText(context, "Camera permission is required for MYRA Camera Vision.", Toast.LENGTH_SHORT).show()
        }
    }

    val runtimeToolPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locationGranted) {
            viewModel.refreshLiveLocation()
        }
        val denied = results.filterValues { !it }.keys
        val nonLocationDenied = denied.filterNot {
            it == Manifest.permission.ACCESS_FINE_LOCATION || it == Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (nonLocationDenied.isNotEmpty()) {
            Toast.makeText(
                context,
                "Grant the requested permission so MYRA can complete that device command.",
                Toast.LENGTH_SHORT
            ).show()
        } else if (!locationGranted && denied.isNotEmpty()) {
            Toast.makeText(
                context,
                "Location permission is needed for live GPS & nearby places.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val speechDictationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                val prefix = uiState.inputText.trim()
                val merged = if (prefix.isEmpty()) spoken else "$prefix $spoken"
                viewModel.onInputChanged(merged)
            }
        }
    }

    fun launchCameraVision() {
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showCameraVision = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchVoiceDictation() {
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to type into MYRA chat...")
        }
        try {
            speechDictationLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Voice dictation is unavailable on this device. Opening Live Voice.", Toast.LENGTH_SHORT).show()
            onOpenVoice()
        }
    }

    fun toggleSpeakMessage(msg: ChatMessage) {
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
        viewModel.toggleSpeakMessage(msg)
    }

    fun openScreenAnalysis() {
        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
        viewModel.refreshScreenAnalysisAvailability(context)
        showScreenAnalysisDialog = true
    }

    LaunchedEffect(viewModel) {
        viewModel.hapticEvents.collect { cue ->
            performChatHaptic(
                view = view,
                composeHaptic = composeHaptic,
                cue = cue,
                enabled = hapticEnabled
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.permissionRequests.collect { permissions ->
            val missing = permissions.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                runtimeToolPermissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    LaunchedEffect(messages.size, uiState.streamingText.length) {
        val total = messages.size + if (uiState.isGenerating) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Minimal Floating-Circle Top Bar matching Reference Screens 2 & 3
        Box(modifier = Modifier.fillMaxWidth()) {
            MyraScreenHeaderBar(
                title = "MYRA",
                subtitle = when {
                    uiState.composerMode == ChatComposerMode.NANO_BANANA ->
                        "${ModelCatalog.displayLabelForModel(uiState.preferredImageModelId)} · Chat"
                    uiState.composerMode == ChatComposerMode.VIDEO ->
                        "${ModelCatalog.displayLabelForModel(ModelCatalog.FREE_AI_VIDEO_MODEL)} · Video"
                    uiState.composerMode == ChatComposerMode.FLOW_AI ->
                        "${ModelCatalog.displayLabelForModel(settings.activeTextModel)} · Flow AI"
                    messages.isEmpty() && routingBadgeLabel == "MYRA Cloud AI" -> null
                    else -> "${ModelCatalog.displayLabelForModel(settings.activeTextModel)} · $routingBadgeLabel"
                },
                showDropdownChevron = true,
                onTitleClick = { showModelMenu = true },
                titleTestTag = "chat_model_selector",
                leftIcon = Icons.Rounded.Menu,
                leftContentDescription = "Open MYRA sidebar",
                onLeftClick = {
                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                    onOpenSidebar()
                },
                leftTestTag = "chat_open_sidebar_button",
                rightIcon = Icons.Rounded.EditNote,
                rightContentDescription = "New conversation",
                onRightClick = {
                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                    viewModel.startNewConversation()
                },
                rightTestTag = "chat_new_conversation_button",
                trailingContent = {
                    MyraFloatingCircleButton(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            showMoreMenu = true
                        },
                        icon = Icons.Rounded.MoreVert,
                        contentDescription = "Open MYRA tools and chat actions",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 6.dp,
                        modifier = Modifier.testTag("chat_more_actions_button")
                    )
                }
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp, top = 58.dp)
            ) {
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 3.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    DropdownMenuItem(
                        text = { Text("Quick Tools & Routines") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Bolt, null, tint = myra.accentSecondary)
                        },
                        onClick = {
                            showMoreMenu = false
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            showQuickToolsSheet = true
                        },
                        modifier = Modifier.testTag("chat_quick_tools_menu_item")
                    )
                    DropdownMenuItem(
                        text = { Text("Screen Analysis") },
                        leadingIcon = {
                            Icon(Icons.Rounded.ScreenshotMonitor, null, tint = myra.accentPrimary)
                        },
                        onClick = {
                            showMoreMenu = false
                            openScreenAnalysis()
                        },
                        modifier = Modifier.testTag("chat_screen_analysis_menu_item")
                    )
                    DropdownMenuItem(
                        text = { Text("Camera Vision") },
                        leadingIcon = {
                            Icon(Icons.Rounded.PhotoCamera, null, tint = myra.accentPrimary)
                        },
                        onClick = {
                            showMoreMenu = false
                            launchCameraVision()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Free AI Image Studio") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Image, null, tint = myra.accentSecondary)
                        },
                        onClick = {
                            showMoreMenu = false
                            onOpenImageStudio()
                        },
                        modifier = Modifier.testTag("chat_image_studio_menu_item")
                    )
                    DropdownMenuItem(
                        text = { Text("Android App Builder") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Code, null, tint = myra.accentPrimary)
                        },
                        onClick = {
                            showMoreMenu = false
                            onOpenCodingAgent()
                        },
                        modifier = Modifier.testTag("chat_coding_agent_menu_item")
                    )
                    DropdownMenuItem(
                        text = { Text("Live Voice Studio") },
                        leadingIcon = {
                            Icon(Icons.Rounded.GraphicEq, null, tint = myra.success)
                        },
                        onClick = {
                            showMoreMenu = false
                            onOpenVoice()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Chat History") },
                        leadingIcon = { Icon(Icons.Rounded.History, null) },
                        onClick = {
                            showMoreMenu = false
                            onOpenHistory()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Profile ($userName)") },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = myra.accentPrimary) },
                        onClick = {
                            showMoreMenu = false
                            onOpenProfile()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                        onClick = {
                            showMoreMenu = false
                            onOpenSettings()
                        }
                    )
                    if (uiState.activeConversationId != null) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Rename Chat") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = {
                                renameText = uiState.activeConversationTitle
                                showMoreMenu = false
                                showRenameDialog = true
                            }
                        )
                        if (messages.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Export / Share Chat") },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    showMoreMenu = false
                                    performChatHaptic(
                                        view,
                                        composeHaptic,
                                        ChatHapticCue.LIGHT_TAP,
                                        hapticEnabled
                                    )
                                    val transcript = formatChatTranscript(
                                        title = uiState.activeConversationTitle,
                                        messages = messages
                                    )
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, uiState.activeConversationTitle)
                                        putExtra(Intent.EXTRA_TEXT, transcript)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(sendIntent, "Share MYRA conversation")
                                        )
                                    }.onFailure {
                                        Toast.makeText(context, "Could not open share sheet.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Delete Chat") },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                viewModel.deleteCurrentConversation()
                            }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 58.dp)
            ) {
                DropdownMenu(
                    expanded = showModelMenu,
                    onDismissRequest = { showModelMenu = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 3.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    val activeTextBg = lerp(
                        MaterialTheme.colorScheme.surface,
                        myra.accentPrimary,
                        if (myra.isDark) 0.24f else 0.12f
                    )
                    val activeImageBg = lerp(
                        MaterialTheme.colorScheme.surface,
                        myra.accentSecondary,
                        if (myra.isDark) 0.24f else 0.14f
                    )
                    val crispPrimary = if (myra.isDark) {
                        myra.accentPrimary
                    } else {
                        lerp(myra.accentPrimary, Color(0xFF075985), 0.45f)
                    }
                    val crispSecondary = if (myra.isDark) {
                        myra.accentSecondary
                    } else {
                        lerp(myra.accentSecondary, Color(0xFF075985), 0.52f)
                    }

                    ModelCatalog.textModels.forEach { option ->
                        val isSelected = uiState.composerMode != ChatComposerMode.NANO_BANANA &&
                            settings.activeTextModel == option.id
                        DropdownMenuItem(
                            modifier = if (isSelected) Modifier.background(activeTextBg) else Modifier,
                            text = {
                                Column {
                                    Text(
                                        text = "${option.displayName} (${option.badge})",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) crispPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$routingBadgeLabel · Text & Vision",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected model",
                                        tint = crispPrimary
                                    )
                                }
                            } else null,
                            onClick = {
                                viewModel.selectQuickModel(option.id)
                                showModelMenu = false
                            }
                        )
                    }
                    HorizontalDivider()
                    Text(
                        text = "Nano Banana Image AI",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = crispSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    ModelCatalog.imageModels.forEach { option ->
                        val isSelected = uiState.composerMode == ChatComposerMode.NANO_BANANA &&
                            uiState.preferredImageModelId == option.id
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = "${option.displayName} (${option.badge})",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) crispSecondary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "In-Chat Image Gen & Photo Remix",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Brush, null, tint = crispSecondary)
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected image model",
                                        tint = crispSecondary
                                    )
                                }
                            } else null,
                            onClick = {
                                viewModel.selectNanoBananaModel(option.id)
                                showModelMenu = false
                            },
                            modifier = Modifier
                                .then(if (isSelected) Modifier.background(activeImageBg) else Modifier)
                                .testTag("chat_menu_image_model_${option.id}")
                        )
                    }
                }
            }
        }

        OfflineBanner(isOnline = isOnline)

        if (!uiState.errorMessage.isNullOrBlank()) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                AuthErrorBanner(uiState.errorMessage.orEmpty())
            }
        }

        // Main Chat Content / Greeting Hero
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (messages.isEmpty() && !uiState.isGenerating) {
                EmptyChatHero(
                    userName = userName,
                    modelName = settings.activeTextModel,
                    onSuggestionClick = viewModel::sendQuickPrompt,
                    onOpenCameraVision = ::launchCameraVision,
                    onOpenScreenAnalysis = ::openScreenAnalysis,
                    onOpenImageStudio = onOpenImageStudio,
                    onOpenCodingAgent = onOpenCodingAgent,
                    onOpenQuickTools = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        showQuickToolsSheet = true
                    },
                    onOpenVoice = onOpenVoice
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val isLastModel = msg.resolvedRole() == MessageRole.MODEL &&
                            msg.id == messages.lastOrNull { it.resolvedRole() == MessageRole.MODEL }?.id
                        ChatBubble(
                            message = msg,
                            markdownEnabled = settings.markdownEnabled,
                            hapticEnabled = hapticEnabled,
                            showRegenerate = isLastModel && !uiState.isGenerating,
                            isSpeaking = voicePreviewState.activeMessageId == msg.id &&
                                (voicePreviewState.isLoading || voicePreviewState.isPlaying),
                            onToggleSpeak = { toggleSpeakMessage(msg) },
                            onCopy = {
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                val readable = LocalPlacesRepository.toReadablePlainText(msg.content)
                                clipboard.setText(AnnotatedString(readable))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            onShare = {
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                val readable = LocalPlacesRepository.toReadablePlainText(msg.content)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, readable)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share MYRA response"))
                                }.onFailure {
                                    Toast.makeText(context, "Could not open share sheet.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onRegenerate = viewModel::regenerateLastResponse,
                            onOpenPhoto = { uri, caption ->
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                inspectedPhoto = uri to caption
                            },
                            onOpenVideo = { uri, caption ->
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                inspectedVideo = uri to caption
                            },
                            onEditPhotoInChat = { uri ->
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                viewModel.stagePhotoForEditInChat(uri)
                            },
                            onRemixInStudio = if (msg.imageUri.isNotBlank() && msg.sourceMode != "video_gen") {
                                {
                                    performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                    viewModel.openPhotoInImageStudio(msg.content, msg.imageUri)
                                    onOpenImageStudio()
                                }
                            } else null
                        )
                    }

                    if (!uiState.isGenerating && messages.lastOrNull()?.resolvedRole() == MessageRole.MODEL) {
                        item(key = "quick_followup_chips") {
                            QuickFollowUpChipsRow(
                                flowFollowUps = uiState.flowFollowUpSuggestions,
                                onPromptSelected = { followUp ->
                                    performChatHaptic(
                                        view,
                                        composeHaptic,
                                        ChatHapticCue.LIGHT_TAP,
                                        hapticEnabled
                                    )
                                    viewModel.sendQuickPrompt(followUp)
                                }
                            )
                        }
                    }

                    if (uiState.isGenerating) {
                        item(key = "streaming_bubble") {
                            StreamingAssistantBubble(
                                streamingText = uiState.streamingText,
                                modelName = when (uiState.composerMode) {
                                    ChatComposerMode.NANO_BANANA -> uiState.preferredImageModelId
                                    ChatComposerMode.VIDEO -> ModelCatalog.FREE_AI_VIDEO_MODEL
                                    else -> settings.activeTextModel
                                },
                                markdownEnabled = settings.markdownEnabled,
                                hapticEnabled = hapticEnabled,
                                flowProgress = uiState.flowProgress,
                                statusNote = uiState.statusNote,
                                isImageMode = uiState.composerMode == ChatComposerMode.NANO_BANANA,
                                isVideoMode = uiState.composerMode == ChatComposerMode.VIDEO,
                                isWebSearching = uiState.isWebSearching,
                                webSearchStatusLabel = uiState.webSearchStatusLabel,
                                isLocationSearch = uiState.isLocationSearch
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom && messages.isNotEmpty(),
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp)
                ) {
                    MyraFloatingCircleButton(
                        onClick = {
                            performChatHaptic(
                                view,
                                composeHaptic,
                                ChatHapticCue.LIGHT_TAP,
                                hapticEnabled
                            )
                            val targetIndex = (messages.size - 1).coerceAtLeast(0)
                            coroutineScope.launch {
                                listState.animateScrollToItem(targetIndex)
                            }
                        },
                        icon = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Scroll to latest message",
                        size = 48.dp,
                        iconSize = 24.dp,
                        contentColor = myra.accentPrimary,
                        restingElevation = 7.dp,
                        modifier = Modifier.testTag("chat_scroll_to_bottom_button")
                    )
                }
            }
        }

        // Attached Image Preview Chip with Gemini-style Edit / Animate Video / Ask toggles
        uiState.attachedBitmap?.let { bmp ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Attached image preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = viewModel::clearAttachedImage)
                            .testTag("chat_remove_attached_image_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.72f),
                            modifier = Modifier.size(24.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove image",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = when (uiState.composerMode) {
                            ChatComposerMode.NANO_BANANA -> "Photo ready · Prompt to edit like Gemini"
                            ChatComposerMode.VIDEO -> "Photo ready · Prompt to animate as Video"
                            else -> "Photo attached · Edit, Animate, or Ask"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = myra.accentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MyraFloatingChip(
                            selected = uiState.composerMode == ChatComposerMode.NANO_BANANA,
                            onClick = { viewModel.setComposerMode(ChatComposerMode.NANO_BANANA) },
                            label = "Edit Photo",
                            accentColor = myra.accentSecondary,
                            modifier = Modifier.testTag("chat_attached_edit_photo_chip")
                        )
                        MyraFloatingChip(
                            selected = uiState.composerMode == ChatComposerMode.VIDEO,
                            onClick = { viewModel.setComposerMode(ChatComposerMode.VIDEO) },
                            label = "Animate Video",
                            accentColor = myra.accentPrimary,
                            modifier = Modifier.testTag("chat_attached_animate_video_chip")
                        )
                        MyraFloatingChip(
                            selected = uiState.composerMode == ChatComposerMode.STANDARD,
                            onClick = { viewModel.setComposerMode(ChatComposerMode.STANDARD) },
                            label = "Ask AI",
                            accentColor = myra.accentPrimary
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !uiState.statusNote.isNullOrBlank(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            uiState.statusNote?.takeIf { it.isNotBlank() }?.let { note ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.35f)),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("chat_tool_status_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Tool activity",
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!uiState.isGenerating) {
                            IconButton(
                                onClick = viewModel::clearStatusNote,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_tool_status_dismiss_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss tool status",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Chat Mode Switcher + Nano Banana + Flow AI + Image Studio Link Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("chat_mode_strip"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MyraFloatingChip(
                    selected = uiState.composerMode == ChatComposerMode.STANDARD,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.setComposerMode(ChatComposerMode.STANDARD)
                    },
                    label = "Chat",
                    accentColor = myra.accentPrimary,
                    modifier = Modifier.testTag("chat_mode_standard")
                )
                MyraFloatingActionPill(
                    label = "Agent",
                    icon = Icons.Rounded.AutoAwesome,
                    accentColor = myra.accentPrimary,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        onOpenMuseAgent()
                    },
                    modifier = Modifier.testTag("chat_open_muse_agent_pill")
                )
                LiveLocationComposerPill(
                    isActive = uiState.liveLocationEnabled && uiState.liveLocation != null,
                    isFetching = uiState.isFetchingLocation,
                    locationLabel = uiState.liveLocation?.shortLabel,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.toggleLiveLocation()
                    }
                )
                if (uiState.currentEmotion.shouldShowChip) {
                    val activeMood = uiState.currentEmotion.emotion
                    val moodColor = when (activeMood) {
                        MyraEmotion.ANNOYED_ANGRY -> myra.danger
                        MyraEmotion.SULKING -> myra.warning
                        MyraEmotion.LAUGHING, MyraEmotion.EXCITED, MyraEmotion.HAPPY, MyraEmotion.PROUD -> myra.accentPrimary
                        MyraEmotion.LOVING, MyraEmotion.SHY -> myra.accentSecondary
                        MyraEmotion.SAD_EMPATHETIC, MyraEmotion.CARING_WORRIED, MyraEmotion.CALM -> myra.success
                        MyraEmotion.PLAYFUL_TEASING, MyraEmotion.SURPRISED, MyraEmotion.NEUTRAL -> myra.accentPrimary
                    }
                    Surface(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            if (activeMood.isIntenseNegative) {
                                viewModel.calmDownEmotion()
                            } else {
                                Toast.makeText(
                                    context,
                                    "MYRA feels ${activeMood.displayLabel} (${activeMood.banglaCue})",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = moodColor.copy(alpha = if (myra.isDark) 0.16f else 0.10f),
                        border = BorderStroke(1.dp, moodColor.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("chat_emotion_mood_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(moodColor)
                            )
                            Text(
                                text = if (activeMood.isIntenseNegative) {
                                    "${activeMood.displayLabel} · Calm"
                                } else {
                                    activeMood.displayLabel
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = moodColor,
                                maxLines = 1
                            )
                        }
                    }
                }
                MyraFloatingChip(
                    selected = uiState.composerMode == ChatComposerMode.NANO_BANANA,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.setComposerMode(ChatComposerMode.NANO_BANANA)
                    },
                    label = "Nano Banana",
                    accentColor = myra.accentSecondary,
                    modifier = Modifier.testTag("chat_mode_nano_banana")
                )
                MyraFloatingChip(
                    selected = uiState.composerMode == ChatComposerMode.VIDEO,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.setComposerMode(ChatComposerMode.VIDEO)
                    },
                    label = "Video AI",
                    accentColor = myra.accentPrimary,
                    modifier = Modifier.testTag("chat_mode_video_ai")
                )
                MyraFloatingChip(
                    selected = uiState.composerMode == ChatComposerMode.FLOW_AI,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.setComposerMode(ChatComposerMode.FLOW_AI)
                    },
                    label = "Flow AI",
                    accentColor = myra.accentPrimary,
                    modifier = Modifier.testTag("chat_mode_flow_ai")
                )
                MyraFloatingActionPill(
                    label = "Image Studio",
                    icon = Icons.Rounded.Image,
                    accentColor = myra.accentSecondary,
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        if (uiState.inputText.isNotBlank()) {
                            viewModel.openPhotoInImageStudio(uiState.inputText, null)
                        }
                        onOpenImageStudio()
                    },
                    modifier = Modifier.testTag("chat_open_image_studio_pill")
                )
            }

            AnimatedVisibility(
                visible = uiState.composerMode == ChatComposerMode.NANO_BANANA ||
                    uiState.composerMode == ChatComposerMode.VIDEO,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .testTag("chat_nano_banana_options"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (uiState.composerMode == ChatComposerMode.NANO_BANANA) {
                            ModelCatalog.imageModels.forEach { option ->
                                val shortName = option.displayName.removePrefix("Nano Banana ").trim()
                                MyraFloatingChip(
                                    selected = uiState.preferredImageModelId == option.id,
                                    onClick = { viewModel.selectNanoBananaModel(option.id) },
                                    label = shortName,
                                    accentColor = myra.accentSecondary,
                                    modifier = Modifier.testTag("chat_nano_engine_${option.id}")
                                )
                            }
                        } else {
                            StatusBadgePill(
                                label = "MP4 VIDEO",
                                accentColor = myra.accentPrimary
                            )
                        }
                        ImageGenAspectRatio.entries.forEach { ratio ->
                            MyraFloatingChip(
                                selected = uiState.selectedAspectRatio == ratio,
                                onClick = { viewModel.selectComposerAspectRatio(ratio) },
                                label = ratio.label,
                                accentColor = myra.accentPrimary,
                                modifier = Modifier.testTag("chat_nano_ratio_${ratio.name.lowercase()}")
                            )
                        }
                    }

                    if (uiState.composerMode == ChatComposerMode.NANO_BANANA && uiState.attachedBitmap != null) {
                        val quickEditPresets = listOf(
                            "Change background to sunset beach",
                            "Studio portrait lighting",
                            "Anime illustration style",
                            "Add stylish sunglasses",
                            "3D cartoon style"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("chat_quick_photo_edits_row"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            quickEditPresets.forEach { editPreset ->
                                MyraFloatingChip(
                                    selected = uiState.inputText.trim() == editPreset,
                                    onClick = { viewModel.onInputChanged(editPreset) },
                                    label = editPreset,
                                    accentColor = myra.accentSecondary
                                )
                            }
                        }
                    } else if (uiState.composerMode == ChatComposerMode.VIDEO) {
                        val videoPresets = if (uiState.attachedBitmap != null) {
                            listOf(
                                "Cinematic slow zoom in",
                                "Gentle wind & sunlight glow",
                                "Smooth orbit camera motion"
                            )
                        } else {
                            listOf(
                                "Sunset ocean waves video",
                                "Cyberpunk Dhaka rain street",
                                "Cute cat running in garden"
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("chat_quick_video_prompts_row"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            videoPresets.forEach { vidPreset ->
                                MyraFloatingChip(
                                    selected = uiState.inputText.trim() == vidPreset,
                                    onClick = { viewModel.onInputChanged(vidPreset) },
                                    label = vidPreset,
                                    accentColor = myra.accentPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Pill Composer + Detached Gradient Sky-Blue Send Circle (matches Reference Screens 2 & 3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 0.dp,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        IconButton(
                            onClick = {
                                performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                                showAttachMenu = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_attach_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Attach photo or launch studio tool",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                            shape = RoundedCornerShape(14.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            shadowElevation = 3.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            if (ModelCatalog.supportsImages(settings.activeTextModel)) {
                                DropdownMenuItem(
                                    text = { Text("Attach Photo") },
                                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null, tint = myra.accentPrimary) },
                                    onClick = {
                                        showAttachMenu = false
                                        attachAsScreenAnalysis = false
                                        imagePicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Camera Vision") },
                                    leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null, tint = myra.accentPrimary) },
                                    onClick = {
                                        showAttachMenu = false
                                        launchCameraVision()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Voice Dictation") },
                                leadingIcon = { Icon(Icons.Rounded.MicNone, null, tint = myra.success) },
                                onClick = {
                                    showAttachMenu = false
                                    launchVoiceDictation()
                                },
                                modifier = Modifier.testTag("chat_voice_dictation_menu_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Free AI Image Studio") },
                                leadingIcon = { Icon(Icons.Rounded.Image, null, tint = myra.accentSecondary) },
                                onClick = {
                                    showAttachMenu = false
                                    onOpenImageStudio()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Android App Builder") },
                                leadingIcon = { Icon(Icons.Rounded.Code, null, tint = myra.accentPrimary) },
                                onClick = {
                                    showAttachMenu = false
                                    onOpenCodingAgent()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Screen Analysis") },
                                leadingIcon = { Icon(Icons.Rounded.ScreenshotMonitor, null, tint = myra.accentPrimary) },
                                onClick = {
                                    showAttachMenu = false
                                    openScreenAnalysis()
                                }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (uiState.inputText.isEmpty()) {
                            Text(
                                text = when (uiState.composerMode) {
                                    ChatComposerMode.NANO_BANANA -> if (uiState.attachedBitmap != null) {
                                        "Describe photo edits like Gemini..."
                                    } else {
                                        "Describe image for Nano Banana..."
                                    }
                                    ChatComposerMode.VIDEO -> if (uiState.attachedBitmap != null) {
                                        "Describe how to animate photo..."
                                    } else {
                                        "Describe AI video to generate..."
                                    }
                                    ChatComposerMode.FLOW_AI -> "Ask Flow AI to plan, write & visualize..."
                                    ChatComposerMode.STANDARD -> if (uiState.attachedBitmap != null) {
                                        "Ask or type edit instructions..."
                                    } else {
                                        "Ask anything..."
                                    }
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = uiState.inputText,
                            onValueChange = viewModel::onInputChanged,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(myra.accentPrimary),
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { viewModel.sendMessage() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_message_input")
                        )
                    }

                    IconButton(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            attachAsScreenAnalysis = false
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_upload_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Upload photo to edit or ask",
                            tint = if (uiState.attachedBitmap != null) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (ModelCatalog.supportsImages(settings.activeTextModel)) {
                        IconButton(
                            onClick = ::launchCameraVision,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_camera_vision_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = "MYRA Camera Vision",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                            onOpenVoice()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_open_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MicNone,
                            contentDescription = "Open MYRA Live voice",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (uiState.isGenerating) {
                MyraFloatingCircleButton(
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        viewModel.stopGeneration()
                    },
                    icon = Icons.Rounded.Stop,
                    contentDescription = "Stop generation",
                    size = 48.dp,
                    iconSize = 20.dp,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    borderColor = Color.Transparent,
                    restingElevation = 0.dp,
                    pulseHalo = false,
                    modifier = Modifier.testTag("chat_stop_button")
                )
            } else {
                val hasPrompt = uiState.inputText.isNotBlank() || uiState.attachedBitmap != null
                MyraFloatingCircleButton(
                    onClick = viewModel::sendMessage,
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send message",
                    size = 48.dp,
                    iconSize = 20.dp,
                    containerColor = if (hasPrompt) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (hasPrompt) {
                        MaterialTheme.colorScheme.background
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    restingElevation = 0.dp,
                    pulseHalo = false,
                    modifier = Modifier.testTag("chat_send_button")
                )
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Rename Conversation") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameCurrentConversation(renameText)
                        showRenameDialog = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCameraVision) {
        CameraVisionCaptureDialog(
            onDismiss = { showCameraVision = false },
            onAttachPhoto = viewModel::attachCameraBitmap,
            onAnalyzeImmediately = viewModel::sendCameraVisionMessage
        )
    }

    if (showScreenAnalysisDialog) {
        ScreenAnalysisDialog(
            snapshot = uiState.availableScreenSnapshot,
            isScreenReaderEnabled = uiState.isScreenReaderEnabled,
            onDismiss = { showScreenAnalysisDialog = false },
            onAnalyzeLiveScreen = { question ->
                showScreenAnalysisDialog = false
                viewModel.analyzeCapturedScreenContext(question)
            },
            onPickScreenshot = {
                showScreenAnalysisDialog = false
                attachAsScreenAnalysis = true
                imagePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onOpenAccessibilitySettings = {
                showScreenAnalysisDialog = false
                PermissionInspector.openAccessibilitySettings(context)
            }
        )
    }

    if (showQuickToolsSheet) {
        QuickToolsAndRoutinesSheet(
            onDismiss = { showQuickToolsSheet = false },
            onRunTool = { toolName, args ->
                viewModel.executeQuickTool(toolName, args)
            },
            onQuickPrompt = { prompt ->
                viewModel.sendQuickPrompt(prompt)
            },
            onCopyMessage = { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
            onOpenImageStudio = onOpenImageStudio,
            onOpenCodingAgent = onOpenCodingAgent
        )
    }

    inspectedPhoto?.let { (uri, caption) ->
        ChatPhotoViewerDialog(
            imageUri = uri,
            caption = caption,
            onSaveToGallery = viewModel::saveChatImageToGallery,
            onResolveShareUri = viewModel::resolveShareableImageUri,
            onDismiss = { inspectedPhoto = null }
        )
    }

    inspectedVideo?.let { (uri, caption) ->
        ChatVideoViewerDialog(
            videoUri = uri,
            caption = caption,
            onSaveToGallery = viewModel::saveChatVideoToGallery,
            onResolveShareUri = viewModel::resolveShareableImageUri,
            onDismiss = { inspectedVideo = null }
        )
    }
}

private data class ChatPromptSuggestion(
    val category: String,
    val prompt: String,
    val icon: ImageVector,
    val accent: Color
)

@Composable
private fun EmptyChatHero(
    userName: String,
    modelName: String,
    onSuggestionClick: (String) -> Unit,
    onOpenCameraVision: () -> Unit,
    onOpenScreenAnalysis: () -> Unit,
    onOpenImageStudio: () -> Unit,
    onOpenCodingAgent: () -> Unit,
    onOpenQuickTools: () -> Unit,
    onOpenVoice: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    var showToolsPanel by remember { mutableStateOf(false) }
    val firstName = remember(userName) {
        userName.trim().substringBefore(" ").ifBlank { "there" }
    }

    val suggestions = listOf(
        ChatPromptSuggestion(
            category = "Daily Plan & Focus",
            prompt = "Build a focused 3-hour work plan with priorities and short breaks",
            icon = Icons.Rounded.AutoAwesome,
            accent = myra.accentPrimary
        ),
        ChatPromptSuggestion(
            category = "Communication Draft",
            prompt = "Draft a polite follow-up email requesting a project timeline update",
            icon = Icons.Rounded.MailOutline,
            accent = myra.success
        ),
        ChatPromptSuggestion(
            category = "Engineering & Code",
            prompt = "Write a clean Kotlin coroutine retry helper with exponential backoff",
            icon = Icons.Rounded.Code,
            accent = myra.accentSecondary
        ),
        ChatPromptSuggestion(
            category = "Bilingual Assistant",
            prompt = "Help me organize today's study and work goals in simple Bangla and English",
            icon = Icons.Rounded.Translate,
            accent = myra.accentTertiary
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        MyraSparkleOrbBadge(size = 44.dp)

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Good to see you, $firstName",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Ask a question, draft something, search nearby places, or start a voice call.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Compact starter prompt grid — immediately useful without extra taps
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            suggestions.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { item ->
                        MyraGlassCard(
                            modifier = Modifier.weight(1f),
                            onClick = { onSuggestionClick(item.prompt) }
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = item.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = item.category,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.prompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Restrained utility action bar
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MyraFloatingActionPill(
                label = "Voice Call",
                onClick = onOpenVoice,
                icon = Icons.Rounded.GraphicEq,
                accentColor = myra.success
            )
            MyraFloatingActionPill(
                label = if (showToolsPanel) "Hide Tools" else "Tools",
                onClick = { showToolsPanel = !showToolsPanel },
                icon = Icons.Rounded.AutoAwesome,
                trailingIcon = Icons.Rounded.KeyboardArrowDown,
                highlighted = showToolsPanel,
                modifier = Modifier.testTag("chat_tools_chip")
            )
            MyraFloatingActionPill(
                label = "Routines",
                onClick = onOpenQuickTools,
                icon = Icons.Rounded.Bolt,
                accentColor = myra.accentSecondary,
                modifier = Modifier.testTag("hero_quick_tools_button")
            )
        }

        AnimatedVisibility(
            visible = showToolsPanel,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(top = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = ModelCatalog.displayLabelForModel(modelName),
                    style = MaterialTheme.typography.labelSmall,
                    color = myra.accentPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MyraGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_camera_vision_button"),
                        highlighted = true,
                        onClick = onOpenCameraVision
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Camera Vision",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Point & analyze",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    MyraGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_screen_analysis_button"),
                        highlighted = true,
                        onClick = onOpenScreenAnalysis
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenshotMonitor,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Screen Analysis",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Explain screen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MyraGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_image_studio_button"),
                        highlighted = true,
                        onClick = onOpenImageStudio
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = myra.accentSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Free Image Studio",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Create & remix art",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    MyraGlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_coding_agent_button"),
                        highlighted = true,
                        onClick = onOpenCodingAgent
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Android App Builder",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Prompt to Kotlin app",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private data class QuickFollowUpOption(
    val label: String,
    val prompt: String
)

@Composable
private fun QuickFollowUpChipsRow(
    flowFollowUps: List<String> = emptyList(),
    onPromptSelected: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    val standardOptions = remember {
        listOf(
            QuickFollowUpOption("Summarize", "Summarize your previous answer in 3 crisp bullet points."),
            QuickFollowUpOption("Shorter", "Make your previous response shorter and more direct."),
            QuickFollowUpOption("Step-by-step", "Break that down into clear step-by-step actions."),
            QuickFollowUpOption("In Bangla", "Explain your previous answer simply in Bangla.")
        )
    }
    val allOptions = remember(flowFollowUps) {
        flowFollowUps.map { label ->
            QuickFollowUpOption(label = label, prompt = label)
        } + standardOptions
    }

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp)
            .testTag("chat_followup_chips_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(allOptions, key = { it.label }) { option ->
            val isFlowAction = flowFollowUps.contains(option.label)
            MyraFloatingActionPill(
                label = option.label,
                icon = if (isFlowAction) Icons.Rounded.Bolt else Icons.Rounded.AutoAwesome,
                highlighted = isFlowAction,
                accentColor = if (isFlowAction) myra.accentPrimary else myra.accentSecondary,
                onClick = { onPromptSelected(option.prompt) }
            )
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    markdownEnabled: Boolean,
    hapticEnabled: Boolean,
    showRegenerate: Boolean,
    isSpeaking: Boolean = false,
    onToggleSpeak: () -> Unit = {},
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRegenerate: () -> Unit,
    onOpenPhoto: (uri: String, caption: String) -> Unit = { _, _ -> },
    onOpenVideo: (uri: String, caption: String) -> Unit = { _, _ -> },
    onEditPhotoInChat: ((uri: String) -> Unit)? = null,
    onRemixInStudio: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    val isUser = message.resolvedRole() == MessageRole.USER
    val timeLabel = remember(message.timestamp) { formatMessageTime(message) }
    val hasViewableVideo = message.sourceMode == "video_gen" && message.imageUri.isNotBlank()
    val hasViewablePhoto = !hasViewableVideo && message.imageUri.isNotBlank()

    if (isUser) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 5.dp
                ),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                    if (message.sourceMode == "voice") {
                        StatusBadgePill(
                            label = "VOICE",
                            accentColor = myra.success
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (hasViewableVideo) {
                        InlineChatVideoCard(
                            videoUri = message.imageUri,
                            caption = message.content,
                            onOpenFullscreen = { onOpenVideo(message.imageUri, message.content) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_user_video_card")
                        )
                        if (message.content.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    } else if (hasViewablePhoto) {
                        ChatBubblePhotoCard(
                            imageUri = message.imageUri,
                            caption = message.content,
                            onClick = { onOpenPhoto(message.imageUri, message.content) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_user_photo_thumbnail")
                        )
                        if (message.content.isNotBlank() && message.content != "[Image attached]") {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    } else if (message.hasImage) {
                        StatusBadgePill(
                            label = "PHOTO ATTACHED",
                            accentColor = myra.accentPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (message.content.isNotBlank() && !(hasViewablePhoto && message.content == "[Image attached]")) {
                        MarkdownMessageText(
                            markdown = message.content,
                            markdownEnabled = false,
                            textColor = MaterialTheme.colorScheme.onSurface,
                            hapticEnabled = hapticEnabled
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                if (hasViewablePhoto && onEditPhotoInChat != null) {
                    MyraFloatingActionPill(
                        label = "Edit Photo",
                        icon = Icons.Rounded.AutoFixHigh,
                        accentColor = myra.accentPrimary,
                        onClick = { onEditPhotoInChat(message.imageUri) },
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .testTag("chat_user_edit_photo_button")
                    )
                }
                if (timeLabel.isNotBlank()) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy prompt",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    } else {
        // Editorial Assistant Turn matching Reference Screen 3 (Orb + "MYRA" header + crisp body + action row)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MyraSparkleOrbBadge(size = 24.dp)
                    Text(
                        text = "MYRA",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (message.sourceMode == "voice") {
                        StatusBadgePill(
                            label = "VOICE",
                            accentColor = myra.success
                        )
                    } else if (message.sourceMode == "video_gen") {
                        StatusBadgePill(
                            label = "VIDEO AI",
                            accentColor = myra.accentPrimary
                        )
                    } else if (message.sourceMode == "image_gen") {
                        StatusBadgePill(
                            label = "NANO BANANA",
                            accentColor = myra.accentSecondary
                        )
                    } else if (message.sourceMode == "flow_ai") {
                        StatusBadgePill(
                            label = "FLOW AI",
                            accentColor = myra.accentPrimary
                        )
                    } else if (message.sourceMode == "coding_agent") {
                        StatusBadgePill(
                            label = "APP BUILDER",
                            accentColor = myra.accentPrimary
                        )
                    }
                }
                val modelLabel = ModelCatalog.displayLabelForModel(message.modelName)
                val metaLabel = if (timeLabel.isNotBlank()) "$modelLabel · $timeLabel" else modelLabel
                Text(
                    text = metaLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            ) {
                    if (hasViewableVideo) {
                        InlineChatVideoCard(
                            videoUri = message.imageUri,
                            caption = message.content,
                            onOpenFullscreen = { onOpenVideo(message.imageUri, message.content) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_model_video_card")
                        )
                        if (message.content.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    } else if (hasViewablePhoto) {
                        ChatBubblePhotoCard(
                            imageUri = message.imageUri,
                            caption = message.content,
                            onClick = { onOpenPhoto(message.imageUri, message.content) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_model_photo_thumbnail")
                        )
                        if (message.content.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                    val parsedPlaces = remember(message.content) {
                        LocalPlacesRepository.extractPlacesBlock(message.content)
                    }
                    if (parsedPlaces.bodyMarkdown.isNotBlank()) {
                        MarkdownMessageText(
                            markdown = parsedPlaces.bodyMarkdown,
                            markdownEnabled = markdownEnabled,
                            textColor = MaterialTheme.colorScheme.onSurface,
                            hapticEnabled = hapticEnabled
                        )
                    }
                    parsedPlaces.placesBlock?.let { placesBlock ->
                        if (parsedPlaces.bodyMarkdown.isNotBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        PlacesMessageSection(
                            block = placesBlock,
                            onOpenImage = onOpenPhoto
                        )
                    }
                }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy response",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share response",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (message.content.isNotBlank()) {
                    IconButton(
                        onClick = onToggleSpeak,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_speak_message_button")
                    ) {
                        Icon(
                            imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isSpeaking) "Stop reading aloud" else "Read response aloud",
                            tint = if (isSpeaking) myra.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (hasViewablePhoto && onEditPhotoInChat != null) {
                    MyraFloatingActionPill(
                        label = "Edit Photo",
                        icon = Icons.Rounded.AutoFixHigh,
                        accentColor = myra.accentPrimary,
                        onClick = { onEditPhotoInChat(message.imageUri) },
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .testTag("chat_edit_photo_button")
                    )
                }
                if (onRemixInStudio != null) {
                    MyraFloatingActionPill(
                        label = "Remix in Studio",
                        icon = Icons.Rounded.Brush,
                        accentColor = myra.accentSecondary,
                        onClick = onRemixInStudio,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .testTag("chat_remix_in_studio_button")
                    )
                }
                if (showRegenerate) {
                    IconButton(
                        onClick = onRegenerate,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Regenerate response",
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubblePhotoCard(
    imageUri: String,
    caption: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
            contentAlignment = Alignment.Center
        ) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(Uri.parse(imageUri))
                    .crossfade(true)
                    .build(),
                contentDescription = caption.ifBlank { "Chat photo attachment" },
                contentScale = ContentScale.Crop,
                loading = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .clip(CircleShape)
                        )
                    }
                },
                error = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tap to inspect image",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            ) {
                Text(
                    text = "Tap to view",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StreamingAssistantBubble(
    streamingText: String,
    modelName: String,
    markdownEnabled: Boolean,
    hapticEnabled: Boolean,
    flowProgress: ChatFlowProgress? = null,
    statusNote: String? = null,
    isImageMode: Boolean = false,
    isVideoMode: Boolean = false,
    isWebSearching: Boolean = false,
    webSearchStatusLabel: String = "",
    isLocationSearch: Boolean = false
) {
    val myra = MaterialTheme.myraColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MyraSparkleOrbBadge(size = 24.dp)
                Text(
                    text = "MYRA",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    ),
                    color = myra.accentPrimary
                )
                if (flowProgress != null) {
                    StatusBadgePill(
                        label = "FLOW AI",
                        accentColor = myra.accentPrimary
                    )
                } else if (isVideoMode) {
                    StatusBadgePill(
                        label = "VIDEO AI",
                        accentColor = myra.accentPrimary
                    )
                } else if (isImageMode) {
                    StatusBadgePill(
                        label = "IMAGE AI",
                        accentColor = myra.accentSecondary
                    )
                }
            }
            Text(
                text = ModelCatalog.displayLabelForModel(modelName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                if (flowProgress != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(myra.accentPrimary.copy(alpha = 0.08f))
                            .padding(10.dp)
                            .testTag("chat_flow_progress_card"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = flowProgress.intentSummary,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = myra.accentPrimary
                        )
                        flowProgress.steps.forEachIndexed { idx, stepLabel ->
                            val isDone = idx < flowProgress.activeStepIndex
                            val isActive = idx == flowProgress.activeStepIndex
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = when {
                                        isDone -> myra.success
                                        isActive -> myra.accentPrimary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "${idx + 1}. $stepLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (isActive || isDone) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
                if (isWebSearching) {
                    LiveWebSearchAnimatedBanner(
                        label = webSearchStatusLabel,
                        isLocationSearch = isLocationSearch,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (streamingText.isBlank()) {
                    if (!isWebSearching) {
                        val typingLabel = when {
                            !statusNote.isNullOrBlank() -> statusNote
                            isVideoMode -> "Directing AI video..."
                            isImageMode -> "Painting your image..."
                            flowProgress != null -> "Thinking & planning..."
                            else -> "MYRA is typing..."
                        }
                        MyraTypingIndicator(
                            label = typingLabel,
                            accentColor = if (isImageMode) myra.accentSecondary else myra.accentPrimary,
                            modifier = Modifier.testTag("chat_typing_animation")
                        )
                    }
                } else {
                    MarkdownMessageText(
                        markdown = streamingText,
                        markdownEnabled = markdownEnabled,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        hapticEnabled = hapticEnabled
                    )
                    MyraTypingIndicator(
                        label = "Typing...",
                        accentColor = myra.accentPrimary,
                        compact = true,
                        modifier = Modifier.testTag("chat_typing_animation")
                    )
                }
            }
        }
    }

@Composable
private fun MyraTypingIndicator(
    label: String,
    accentColor: Color,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "myra_typing_indicator")
    val dotOffsets = listOf(0, 140, 280).map { delayMs ->
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 560, delayMillis = delayMs, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "typing_dot_$delayMs"
        )
    }

    Row(
        modifier = modifier.padding(vertical = if (compact) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            dotOffsets.forEach { progress ->
                val v = progress.value
                val dotSize = if (compact) 6.dp else 8.dp
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .graphicsLayer {
                            translationY = -v * (if (compact) 4f else 6f)
                            val scale = 0.78f + (v * 0.32f)
                            scaleX = scale
                            scaleY = scale
                        }
                        .alpha(0.38f + (v * 0.62f))
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }
        Text(
            text = label,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ScreenAnalysisDialog(
    snapshot: ScreenSnapshot?,
    isScreenReaderEnabled: Boolean,
    onDismiss: () -> Unit,
    onAnalyzeLiveScreen: (String) -> Unit,
    onPickScreenshot: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    var question by remember { mutableStateOf("Summarize and explain what is on this screen.") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.ScreenshotMonitor, contentDescription = null, tint = myra.accentPrimary)
                Text("MYRA Screen Analysis")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (snapshot != null && (snapshot.visibleTexts.isNotEmpty() || snapshot.interactiveElements.isNotEmpty())) {
                    StatusBadgePill(
                        label = "CAPTURED: ${snapshot.appLabel.uppercase()}",
                        accentColor = myra.success
                    )
                    Text(
                        text = snapshot.visibleTexts.take(4).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        label = { Text("What should MYRA analyze?") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Summarize", "Explain", "Translate").forEach { preset ->
                            MyraFloatingActionPill(
                                label = preset,
                                highlighted = question.contains(preset, ignoreCase = true),
                                onClick = {
                                    question = when (preset) {
                                        "Summarize" -> "Summarize the key information on this screen."
                                        "Explain" -> "Explain what this screen means and what I should do next."
                                        else -> "Translate the visible screen text into simple Bangla and English."
                                    }
                                }
                            )
                        }
                    }
                } else {
                    StatusBadgePill(
                        label = if (isScreenReaderEnabled) "SCREEN READER READY" else "PICK SCREENSHOT OR ENABLE READER",
                        accentColor = if (isScreenReaderEnabled) myra.accentPrimary else myra.warning
                    )
                    Text(
                        text = if (isScreenReaderEnabled) {
                            "Switch to any app briefly or pick a screenshot image below to let MYRA analyze what is on screen."
                        } else {
                            "Pick any screenshot image for instant MYRA analysis, or enable MYRA Accessibility Service to inspect live app screens."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (snapshot != null && (snapshot.visibleTexts.isNotEmpty() || snapshot.interactiveElements.isNotEmpty())) {
                TextButton(
                    onClick = { onAnalyzeLiveScreen(question) },
                    modifier = Modifier.testTag("screen_analysis_confirm_button")
                ) {
                    Text("Analyze Screen")
                }
            } else if (!isScreenReaderEnabled) {
                TextButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.testTag("screen_analysis_enable_accessibility_button")
                ) {
                    Text("Enable Reader")
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onPickScreenshot,
                    modifier = Modifier.testTag("screen_analysis_pick_screenshot_button")
                ) {
                    Text("Pick Screenshot")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

internal fun formatMessageTime(message: ChatMessage): String {
    val date = message.timestamp?.toDate() ?: return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}

internal fun formatChatTranscript(title: String, messages: List<ChatMessage>): String {
    val header = title.trim().ifBlank { "MYRA Conversation" }
    val body = messages.joinToString("\n\n") { msg ->
        val speaker = if (msg.resolvedRole() == MessageRole.USER) "You" else "MYRA"
        "$speaker: ${msg.content.trim()}"
    }
    return if (body.isBlank()) header else "$header\n\n$body"
}
