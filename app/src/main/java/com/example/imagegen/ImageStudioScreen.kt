/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.imagegen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.authentication.AuthErrorBanner
import com.example.chat.ChatPhotoViewerDialog
import com.example.domain.model.ModelCatalog
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.MyraScreenHeaderBar
import com.example.presentation.components.OfflineBanner
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import com.example.videogen.ChatVideoViewerDialog
import com.example.videogen.GeneratedVideoRecord
import com.example.videogen.InlineChatVideoCard
import com.example.vision.CameraVisionCaptureDialog
import kotlinx.coroutines.launch

@Composable
fun ImageStudioScreen(
    viewModel: ImageStudioViewModel,
    onBack: () -> Unit,
    onSendToChatComplete: () -> Unit,
    onOpenChat: () -> Unit = onSendToChatComplete,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val videoUiState by viewModel.videoUiState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val videoHistory by viewModel.videoHistory.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val myra = MaterialTheme.myraColors

    var fullscreenRecord by remember { mutableStateOf<GeneratedImageRecord?>(null) }
    var fullscreenVideo by remember { mutableStateOf<GeneratedVideoRecord?>(null) }
    var showCameraCapture by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.consumeStagedDraftIfNeeded()
    }

    val referencePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachReferenceFromUri(context, uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraCapture = true
        } else {
            Toast.makeText(context, "Camera permission is required to capture a photo.", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchCameraCapture() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showCameraCapture = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val samplePrompts = remember {
        listOf(
            "Futuristic Dhaka skyline at golden sunset with glowing sky-blue monorail",
            "Minimal 3D floating glass orb with glowing cyan nebula inside",
            "Cozy rain-drenched Dhaka rooftop cafe with warm fairy lights",
            "Editorial product shot of sleek smartwatch on obsidian stone"
        )
    }

    val quickEditPrompts = remember {
        listOf(
            "Change background to sunset beach with golden glow",
            "Studio portrait lighting with soft cinematic bokeh",
            "Turn into vibrant Studio Ghibli anime illustration",
            "Add stylish dark sunglasses and neon highlights",
            "3D Pixar cartoon character portrait"
        )
    }

    val videoSamplePrompts = remember {
        listOf(
            "Sunset ocean waves crashing softly with golden mist, cinematic drone shot",
            "Cyberpunk Dhaka neon street in gentle rain with glowing reflections",
            "Cute tabby cat running happily across a sunlit flower garden",
            "Floating luminous glass orb spinning slowly in a starry nebula"
        )
    }

    val videoPhotoMotionPrompts = remember {
        listOf(
            "Animate with slow cinematic camera zoom and soft light shimmer",
            "Add gentle breeze motion and warm golden hour glow",
            "Smooth cinematic orbit camera motion around the subject"
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("image_studio_screen")
    ) {
        MyraScreenHeaderBar(
            title = if (controls.studioMode == StudioMode.VIDEO_AI) "MYRA Video Studio" else "Nano Banana Studio",
            subtitle = if (controls.studioMode == StudioMode.VIDEO_AI) {
                "Veo 2 & Motion AI · Chat Sync ${if (controls.autoLinkToChat) "On" else "Off"}"
            } else {
                "${ModelCatalog.displayLabelForModel(controls.preferredModelId)} · Chat Sync ${if (controls.autoLinkToChat) "On" else "Off"}"
            },
            showDropdownChevron = false,
            leftIcon = Icons.AutoMirrored.Rounded.ArrowBack,
            leftContentDescription = "Back",
            onLeftClick = onBack,
            leftTestTag = "image_studio_back_button",
            trailingContent = {
                MyraFloatingActionPill(
                    label = "In Chat",
                    icon = Icons.AutoMirrored.Rounded.Send,
                    highlighted = true,
                    onClick = onOpenChat,
                    modifier = Modifier.testTag("image_studio_open_chat_pill")
                )
            }
        )

        OfflineBanner(isOnline = isOnline)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!controls.statusNotice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = myra.accentPrimary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = controls.statusNotice.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = viewModel::clearStatusNotice,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss notice", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Studio Mode Switcher: Photo & Edit AI vs Video AI
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyraFloatingChip(
                        selected = controls.studioMode == StudioMode.PHOTO_EDIT,
                        onClick = { viewModel.selectStudioMode(StudioMode.PHOTO_EDIT) },
                        label = StudioMode.PHOTO_EDIT.label,
                        accentColor = myra.accentSecondary,
                        modifier = Modifier.testTag("studio_mode_photo")
                    )
                    MyraFloatingChip(
                        selected = controls.studioMode == StudioMode.VIDEO_AI,
                        onClick = { viewModel.selectStudioMode(StudioMode.VIDEO_AI) },
                        label = StudioMode.VIDEO_AI.label,
                        accentColor = myra.accentPrimary,
                        modifier = Modifier.testTag("studio_mode_video")
                    )
                }

                // Prompt & Creation Controls Card
                MyraGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = true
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
                            Icon(
                                imageVector = if (controls.studioMode == StudioMode.VIDEO_AI) {
                                    Icons.Rounded.Videocam
                                } else {
                                    Icons.Rounded.AutoAwesome
                                },
                                contentDescription = null,
                                tint = myra.accentPrimary
                            )
                            Text(
                                text = when {
                                    controls.studioMode == StudioMode.VIDEO_AI && controls.referenceBitmap != null ->
                                        "Animate uploaded photo"
                                    controls.studioMode == StudioMode.VIDEO_AI ->
                                        "Describe your AI video"
                                    controls.referenceBitmap != null ->
                                        "Describe photo edits like Gemini"
                                    else -> "Describe your image"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        StatusBadgePill(
                            label = if (controls.studioMode == StudioMode.VIDEO_AI) "MP4 AI" else "FREE",
                            accentColor = if (controls.studioMode == StudioMode.VIDEO_AI) myra.accentPrimary else myra.success
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = controls.prompt,
                        onValueChange = viewModel::updatePrompt,
                        placeholder = {
                            Text(
                                when {
                                    controls.studioMode == StudioMode.VIDEO_AI && controls.referenceBitmap != null ->
                                        "e.g., Slow cinematic zoom in with golden sunlight and gentle wind..."
                                    controls.studioMode == StudioMode.VIDEO_AI ->
                                        "e.g., Sunset over Sundarbans river with boat gliding smoothly..."
                                    controls.referenceBitmap != null ->
                                        "e.g., Change background to neon Tokyo street, add sunglasses, studio lighting..."
                                    else ->
                                        "e.g., Sunset over Sundarbans river with warm mist, cinematic..."
                                }
                            )
                        },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("image_studio_prompt_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    val activeSuggestions = when {
                        controls.studioMode == StudioMode.VIDEO_AI && controls.referenceBitmap != null ->
                            videoPhotoMotionPrompts
                        controls.studioMode == StudioMode.VIDEO_AI ->
                            videoSamplePrompts
                        controls.referenceBitmap != null ->
                            quickEditPrompts
                        else -> samplePrompts
                    }

                    // Sample inspiration / Gemini-style edit prompts
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activeSuggestions.forEach { suggestion ->
                            MyraFloatingChip(
                                selected = controls.prompt.trim() == suggestion,
                                onClick = { viewModel.updatePrompt(suggestion) },
                                label = suggestion.take(30) + if (suggestion.length > 30) "..." else ""
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Aspect Ratio",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImageGenAspectRatio.entries.forEach { ratio ->
                            MyraFloatingChip(
                                selected = controls.aspectRatio == ratio,
                                onClick = { viewModel.selectAspectRatio(ratio) },
                                label = "${ratio.label} ${ratio.badge}",
                                modifier = Modifier.testTag("image_ratio_${ratio.name.lowercase()}")
                            )
                        }
                    }

                    if (controls.studioMode == StudioMode.PHOTO_EDIT) {
                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "Art Style",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ImageGenStylePreset.entries.forEach { style ->
                                MyraFloatingChip(
                                    selected = controls.style == style,
                                    onClick = { viewModel.selectStyle(style) },
                                    label = style.label,
                                    accentColor = myra.accentSecondary,
                                    modifier = Modifier.testTag("image_style_${style.name.lowercase()}")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "Nano Banana Engine (Auto-Failover)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ModelCatalog.imageModels.forEach { option ->
                                MyraFloatingChip(
                                    selected = controls.preferredModelId == option.id,
                                    onClick = { viewModel.selectModel(option.id) },
                                    label = option.displayName,
                                    accentColor = myra.accentPrimary,
                                    modifier = Modifier.testTag("image_model_${option.id}")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Photo Upload + Camera + Auto-Link to Chat Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MyraFloatingActionPill(
                            label = if (controls.referenceBitmap == null) "Upload Photo" else "Change Photo",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = {
                                referencePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("image_studio_pick_reference_button")
                        )

                        MyraFloatingActionPill(
                            label = "Camera",
                            icon = Icons.Rounded.PhotoCamera,
                            onClick = ::launchCameraCapture,
                            modifier = Modifier.testTag("image_studio_camera_button")
                        )

                        MyraFloatingActionPill(
                            label = if (controls.autoLinkToChat) "Save to Phone Chat: ON" else "Save to Phone Chat: OFF",
                            icon = Icons.Rounded.Link,
                            highlighted = controls.autoLinkToChat,
                            accentColor = if (controls.autoLinkToChat) myra.success else myra.accentPrimary,
                            onClick = { viewModel.toggleAutoLinkToChat(!controls.autoLinkToChat) },
                            modifier = Modifier.testTag("image_studio_autolink_toggle")
                        )

                        controls.referenceBitmap?.let { bmp ->
                            Box {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Reference image preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .minimumInteractiveComponentSize()
                                        .clickable(onClick = viewModel::clearReferenceBitmap)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.72f),
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Remove reference photo",
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (controls.studioMode == StudioMode.VIDEO_AI) {
                        MyraPrimaryButton(
                            text = if (videoUiState is VideoGenUiState.Loading) {
                                "Synthesizing AI Video..."
                            } else if (controls.referenceBitmap != null) {
                                "Animate Photo to Video"
                            } else {
                                "Generate Video"
                            },
                            icon = Icons.Rounded.Videocam,
                            enabled = videoUiState !is VideoGenUiState.Loading && isOnline,
                            onClick = viewModel::generateVideo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("studio_generate_video_button")
                        )
                    } else {
                        MyraPrimaryButton(
                            text = if (uiState is ImageGenUiState.Loading) {
                                "Synthesizing Image..."
                            } else if (controls.referenceBitmap != null) {
                                "Edit Photo"
                            } else {
                                "Generate Image"
                            },
                            icon = Icons.Rounded.Brush,
                            enabled = uiState !is ImageGenUiState.Loading && isOnline,
                            onClick = viewModel::generate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("image_studio_generate_button")
                        )
                    }
                }

                // Result Canvas Area + Recent Creations
                if (controls.studioMode == StudioMode.VIDEO_AI) {
                    when (val vState = videoUiState) {
                        is VideoGenUiState.Idle -> {
                            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = "Ready to direct AI video",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "Describe any scene or upload a photo to animate into a playable MP4 video with Veo 2 / MYRA Motion AI.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        is VideoGenUiState.Loading -> {
                            ImageSynthesisShimmerCard(
                                aspectRatio = controls.aspectRatio,
                                statusProgress = controls.generationProgress ?: "Directing AI video scenes...",
                                isVideoMode = true
                            )
                        }

                        is VideoGenUiState.Error -> {
                            AuthErrorBanner(vState.message)
                        }

                        is VideoGenUiState.Success -> {
                            val vRecord = vState.record
                            MyraGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("video_studio_result_card"),
                                highlighted = true
                            ) {
                                InlineChatVideoCard(
                                    videoUri = vRecord.videoUri,
                                    caption = vRecord.prompt,
                                    onOpenFullscreen = { fullscreenVideo = vRecord },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = vRecord.prompt,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ModelCatalog.displayLabelForModel(vRecord.modelId)} · ${vRecord.durationSeconds}s MP4 · ${vRecord.aspectRatioLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MyraFloatingActionPill(
                                        label = "Save MP4",
                                        icon = Icons.Rounded.Download,
                                        onClick = {
                                            scope.launch {
                                                viewModel.saveVideoToGallery(vRecord).fold(
                                                    onSuccess = {
                                                        Toast.makeText(context, "Saved to Movies/MYRA", Toast.LENGTH_SHORT).show()
                                                    },
                                                    onFailure = { err ->
                                                        Toast.makeText(context, err.localizedMessage ?: "Save failed", Toast.LENGTH_SHORT).show()
                                                    }
                                                )
                                            }
                                        },
                                        modifier = Modifier.testTag("video_studio_save_button")
                                    )
                                    MyraFloatingActionPill(
                                        label = "Share MP4",
                                        icon = Icons.Rounded.Share,
                                        onClick = {
                                            val shareUri = viewModel.resolveShareableVideoUri(vRecord.videoUri)
                                            if (shareUri != null) {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "video/mp4"
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Share generated video"))
                                            }
                                        },
                                        modifier = Modifier.testTag("video_studio_share_button")
                                    )
                                    MyraFloatingActionPill(
                                        label = "Send to Chat",
                                        icon = Icons.AutoMirrored.Rounded.Send,
                                        highlighted = true,
                                        onClick = {
                                            viewModel.sendVideoRecordToChat(vRecord, onSendToChatComplete)
                                        },
                                        modifier = Modifier.testTag("video_studio_send_to_chat_button")
                                    )
                                }
                            }
                        }
                    }

                    if (videoHistory.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Recent Videos (${videoHistory.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                items(videoHistory, key = { it.id }) { item ->
                                    Surface(
                                        onClick = { viewModel.selectVideoHistoryRecord(item) },
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .width(136.dp)
                                            .testTag("video_history_${item.id}")
                                    ) {
                                        Column {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(104.dp)
                                            ) {
                                                if (item.thumbnailUri.isNotBlank()) {
                                                    SubcomposeAsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(Uri.parse(item.thumbnailUri))
                                                            .crossfade(true)
                                                            .build(),
                                                        contentDescription = item.prompt,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Videocam,
                                                            contentDescription = null,
                                                            tint = myra.accentPrimary
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    shape = CircleShape,
                                                    color = Color.Black.copy(alpha = 0.65f),
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(6.dp)
                                                ) {
                                                    Text(
                                                        text = "${item.durationSeconds}s",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .minimumInteractiveComponentSize()
                                                        .clickable { viewModel.deleteVideoHistoryRecord(item) }
                                                ) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = Color.Black.copy(alpha = 0.6f),
                                                        modifier = Modifier.size(26.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.DeleteOutline,
                                                                contentDescription = "Delete video",
                                                                tint = Color.White,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Text(
                                                text = item.prompt,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    when (val state = uiState) {
                        is ImageGenUiState.Idle -> {
                            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = myra.accentPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = "Ready to visualize or edit photos",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "Enter a prompt or upload a photo to edit like Gemini. Creations can be zoomed, saved, shared, or synced straight to Chat.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        is ImageGenUiState.Loading -> {
                            ImageSynthesisShimmerCard(
                                aspectRatio = controls.aspectRatio,
                                statusProgress = controls.generationProgress
                            )
                        }

                        is ImageGenUiState.Error -> {
                            AuthErrorBanner(state.message)
                        }

                        is ImageGenUiState.Success -> {
                            val record = state.record
                            MyraGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("image_studio_result_card"),
                                highlighted = true
                            ) {
                                Surface(
                                    onClick = { fullscreenRecord = record },
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(
                                            when (record.aspectRatioLabel) {
                                                "16:9" -> 16f / 9f
                                                "9:16" -> 9f / 16f
                                                "4:3" -> 4f / 3f
                                                else -> 1f
                                            }
                                        )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        SubcomposeAsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(Uri.parse(record.imageUri))
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = record.prompt,
                                            contentScale = ContentScale.Crop,
                                            loading = { CircularProgressIndicator() },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.56f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(10.dp)
                                        ) {
                                            Text(
                                                text = "Tap to zoom",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = record.prompt,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ModelCatalog.displayLabelForModel(record.modelId)} · ${record.styleLabel} · ${record.aspectRatioLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MyraFloatingActionPill(
                                        label = "Save",
                                        icon = Icons.Rounded.Download,
                                        onClick = {
                                            scope.launch {
                                                viewModel.saveToGallery(record).fold(
                                                    onSuccess = {
                                                        Toast.makeText(context, "Saved to Pictures/MYRA", Toast.LENGTH_SHORT).show()
                                                    },
                                                    onFailure = { err ->
                                                        Toast.makeText(context, err.localizedMessage ?: "Save failed", Toast.LENGTH_SHORT).show()
                                                    }
                                                )
                                            }
                                        },
                                        modifier = Modifier.testTag("image_studio_save_button")
                                    )
                                    MyraFloatingActionPill(
                                        label = "Share",
                                        icon = Icons.Rounded.Share,
                                        onClick = {
                                            val shareUri = viewModel.resolveShareableUri(record)
                                            if (shareUri != null) {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "image/*"
                                                    putExtra(Intent.EXTRA_STREAM, shareUri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Share generated image"))
                                            }
                                        },
                                        modifier = Modifier.testTag("image_studio_share_button")
                                    )
                                    MyraFloatingActionPill(
                                        label = "Remix",
                                        icon = Icons.Rounded.Edit,
                                        accentColor = myra.accentSecondary,
                                        onClick = { viewModel.remixRecord(record) },
                                        modifier = Modifier.testTag("image_studio_remix_button")
                                    )
                                    MyraFloatingActionPill(
                                        label = "Send to Chat",
                                        icon = Icons.AutoMirrored.Rounded.Send,
                                        highlighted = true,
                                        onClick = {
                                            viewModel.sendRecordToChat(record, onSendToChatComplete)
                                        },
                                        modifier = Modifier.testTag("image_studio_send_to_chat_button")
                                    )
                                }
                            }
                        }
                    }

                    // Recent Generated Creations Gallery
                    if (history.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Recent Creations (${history.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                items(history, key = { it.id }) { item ->
                                    Surface(
                                        onClick = { viewModel.selectHistoryRecord(item) },
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .width(126.dp)
                                            .testTag("image_history_${item.id}")
                                    ) {
                                        Column {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(104.dp)
                                            ) {
                                                SubcomposeAsyncImage(
                                                    model = ImageRequest.Builder(context)
                                                        .data(Uri.parse(item.imageUri))
                                                        .crossfade(true)
                                                        .build(),
                                                    contentDescription = item.prompt,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .minimumInteractiveComponentSize()
                                                        .clickable { viewModel.deleteHistoryRecord(item) }
                                                ) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = Color.Black.copy(alpha = 0.6f),
                                                        modifier = Modifier.size(26.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.DeleteOutline,
                                                                contentDescription = "Delete creation",
                                                                tint = Color.White,
                                                                modifier = Modifier.size(14.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Text(
                                                text = item.prompt,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    fullscreenRecord?.let { rec ->
        ChatPhotoViewerDialog(
            imageUri = rec.imageUri,
            caption = rec.prompt,
            onSaveToGallery = {
                viewModel.saveToGallery(rec)
            },
            onResolveShareUri = {
                viewModel.resolveShareableUri(rec)
            },
            onDismiss = { fullscreenRecord = null }
        )
    }

    fullscreenVideo?.let { vid ->
        ChatVideoViewerDialog(
            videoUri = vid.videoUri,
            caption = vid.prompt,
            onSaveToGallery = { uri -> viewModel.saveVideoToGallery(uri) },
            onResolveShareUri = viewModel::resolveShareableVideoUri,
            onDismiss = { fullscreenVideo = null }
        )
    }

    if (showCameraCapture) {
        CameraVisionCaptureDialog(
            onDismiss = { showCameraCapture = false },
            onAttachPhoto = { bmp ->
                viewModel.attachCameraBitmap(bmp)
                showCameraCapture = false
            },
            onAnalyzeImmediately = { bmp, promptText ->
                viewModel.attachCameraBitmap(bmp)
                if (promptText.isNotBlank()) {
                    viewModel.updatePrompt(promptText)
                }
                showCameraCapture = false
            }
        )
    }
}

@Composable
private fun ImageSynthesisShimmerCard(
    aspectRatio: ImageGenAspectRatio,
    statusProgress: String? = null,
    isVideoMode: Boolean = false
) {
    val myra = MaterialTheme.myraColors
    val transition = rememberInfiniteTransition(label = "imageShimmer")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerOffset"
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            myra.accentSecondary.copy(alpha = 0.14f),
            myra.accentPrimary.copy(alpha = 0.34f),
            myra.accentSecondary.copy(alpha = 0.14f)
        ),
        start = Offset(shift - 400f, 0f),
        end = Offset(shift, 400f)
    )

    MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(
                    when (aspectRatio) {
                        ImageGenAspectRatio.LANDSCAPE_16_9 -> 16f / 9f
                        ImageGenAspectRatio.PORTRAIT_9_16 -> 9f / 16f
                        ImageGenAspectRatio.CLASSIC_4_3 -> 4f / 3f
                        ImageGenAspectRatio.SQUARE_1_1 -> 1f
                    }
                )
                .clip(RoundedCornerShape(18.dp))
                .background(shimmerBrush),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(20.dp)
            ) {
                CircularProgressIndicator(color = myra.accentPrimary)
                Text(
                    text = statusProgress ?: if (isVideoMode) {
                        "Generating AI video (may take 30–75s)..."
                    } else {
                        "Generating image (may take 30–60s)..."
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (isVideoMode) {
                        "Directing scenes and encoding playable H.264 MP4"
                    } else {
                        "Nano Banana auto-failover protects against rate limits"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
