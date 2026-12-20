package com.example.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import java.util.concurrent.Executors

private const val TAG_CAMERA_VISION = "MyraCameraVision"

@Composable
fun CameraVisionCaptureDialog(
    onDismiss: () -> Unit,
    onAttachPhoto: (Bitmap) -> Unit,
    onAnalyzeImmediately: (Bitmap, String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val myra = MaterialTheme.myraColors

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener(
                { runCatching { providerFuture.get().unbindAll() } },
                ContextCompat.getMainExecutor(context)
            )
            captureExecutor.shutdown()
        }
    }

    LaunchedEffect(lensFacing, capturedBitmap == null) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        if (capturedBitmap != null) {
            providerFuture.addListener(
                { runCatching { providerFuture.get().unbindAll() } },
                ContextCompat.getMainExecutor(context)
            )
            return@LaunchedEffect
        }
        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        imageCapture
                    )
                    cameraError = null
                } catch (e: Exception) {
                    Log.w(TAG_CAMERA_VISION, "Unable to start camera preview", e)
                    cameraError = "Could not open camera preview (${e.localizedMessage ?: "hardware unavailable"})."
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = myra.accentPrimary
                        )
                        Column {
                            Text(
                                text = "MYRA Camera Vision",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = if (capturedBitmap == null) "Point camera and capture frame" else "Choose an action for this photo",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    MyraFloatingCircleButton(
                        onClick = onDismiss,
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close MYRA Camera Vision",
                        size = 48.dp,
                        restingElevation = if (myra.isDark) 4.dp else 5.dp,
                        modifier = Modifier.testTag("camera_vision_close_button")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF0A0D18)),
                    contentAlignment = Alignment.Center
                ) {
                    val photo = capturedBitmap
                    if (photo != null) {
                        Image(
                            bitmap = photo.asImageBitmap(),
                            contentDescription = "Captured MYRA Vision image",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (cameraError != null) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = cameraError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = myra.danger
                            )
                        }
                    } else {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize()
                        )
                        StatusBadgePill(
                            label = if (lensFacing == CameraSelector.LENS_FACING_BACK) "BACK CAMERA" else "FRONT CAMERA",
                            accentColor = Color(0xFF38BDF8),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val photo = capturedBitmap
                if (photo == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MyraFloatingCircleButton(
                            onClick = {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    CameraSelector.LENS_FACING_FRONT
                                } else {
                                    CameraSelector.LENS_FACING_BACK
                                }
                            },
                            icon = Icons.Rounded.Cameraswitch,
                            contentDescription = "Switch front or back camera",
                            size = 50.dp,
                            restingElevation = if (myra.isDark) 4.dp else 6.dp,
                            modifier = Modifier.testTag("camera_vision_switch_lens_button")
                        )

                        MyraFloatingCircleButton(
                            onClick = {
                                if (!isCapturing && cameraError == null) {
                                    isCapturing = true
                                    imageCapture.takePicture(
                                        captureExecutor,
                                        object : ImageCapture.OnImageCapturedCallback() {
                                            override fun onCaptureSuccess(image: ImageProxy) {
                                                val rotated = runCatching {
                                                    imageProxyToRotatedBitmap(
                                                        image = image,
                                                        mirrorHorizontally = lensFacing == CameraSelector.LENS_FACING_FRONT
                                                    )
                                                }.getOrNull()
                                                image.close()
                                                ContextCompat.getMainExecutor(context).execute {
                                                    isCapturing = false
                                                    if (rotated != null) {
                                                        capturedBitmap = rotated
                                                    } else {
                                                        cameraError = "Could not process captured frame."
                                                    }
                                                }
                                            }

                                            override fun onError(exception: ImageCaptureException) {
                                                ContextCompat.getMainExecutor(context).execute {
                                                    isCapturing = false
                                                    cameraError = "Capture failed: ${exception.localizedMessage}"
                                                }
                                            }
                                        }
                                    )
                                }
                            },
                            icon = Icons.Rounded.PhotoCamera,
                            contentDescription = "Capture photo for MYRA Vision",
                            enabled = !isCapturing && cameraError == null,
                            size = 68.dp,
                            iconSize = 30.dp,
                            containerColor = myra.accentPrimary,
                            contentColor = Color.White,
                            borderColor = Color.White.copy(alpha = 0.4f),
                            restingElevation = 10.dp,
                            pulseHalo = cameraError == null && !isCapturing,
                            modifier = Modifier.testTag("camera_vision_capture_button")
                        )

                        Spacer(modifier = Modifier.size(50.dp))
                    }
                } else {
                    Text(
                        text = "Instant MYRA Vision Analysis",
                        style = MaterialTheme.typography.labelLarge,
                        color = myra.accentPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val quickVisionPrompts = listOf(
                            "Describe" to "Describe what you see in this photo clearly and point out important details.",
                            "Read Text" to "Extract and organize all readable text shown in this photo.",
                            "Translate" to "Read and translate the visible text in this photo into simple English and Bangla.",
                            "Explain / Solve" to "Analyze what is shown here and help solve or explain it step by step."
                        )
                        quickVisionPrompts.forEach { (label, prompt) ->
                            MyraFloatingActionPill(
                                label = label,
                                icon = Icons.Rounded.AutoAwesome,
                                accentColor = myra.accentPrimary,
                                onClick = {
                                    onAnalyzeImmediately(photo, prompt)
                                    onDismiss()
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MyraFloatingOutlinedButton(
                            text = "Retake",
                            icon = Icons.Rounded.Refresh,
                            onClick = { capturedBitmap = null },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("camera_vision_retake_button")
                        )
                        MyraFloatingButton(
                            text = "Attach to Chat",
                            icon = Icons.Rounded.Check,
                            onClick = {
                                onAttachPhoto(photo)
                                onDismiss()
                            },
                            containerColor = myra.accentPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("camera_vision_use_photo_button")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LiveCameraVisionCard(
    onFrameCaptured: (Bitmap) -> Unit,
    onCloseVision: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val myra = MaterialTheme.myraColors
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var bindError by remember { mutableStateOf<String?>(null) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var activeAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeAnalysis?.clearAnalyzer() }
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener(
                { runCatching { providerFuture.get().unbindAll() } },
                ContextCompat.getMainExecutor(context)
            )
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(lensFacing) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()
                        .also { imageAnalysis ->
                            imageAnalysis.setAnalyzer(analysisExecutor) { image ->
                                try {
                                    val bmp = imageProxyToRotatedBitmap(
                                        image = image,
                                        mirrorHorizontally = lensFacing == CameraSelector.LENS_FACING_FRONT
                                    )
                                    if (bmp != null) {
                                        onFrameCaptured(bmp)
                                    }
                                } finally {
                                    image.close()
                                }
                            }
                        }
                    activeAnalysis = analysis

                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                    bindError = null
                } catch (e: Exception) {
                    Log.w(TAG_CAMERA_VISION, "Live camera vision failed", e)
                    bindError = "Camera unavailable: ${e.localizedMessage ?: "check permissions"}"
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0A0D18),
        border = BorderStroke(1.dp, myra.accentSecondary.copy(alpha = 0.65f))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bindError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bindError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = myra.danger
                    )
                }
            } else {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBadgePill(
                    label = "MYRA VISION · LIVE",
                    accentColor = Color(0xFF34D399)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MyraFloatingCircleButton(
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                        icon = Icons.Rounded.Cameraswitch,
                        contentDescription = "Switch live vision camera",
                        size = 48.dp,
                        containerColor = Color.Black.copy(alpha = 0.65f),
                        contentColor = Color.White,
                        borderColor = Color.White.copy(alpha = 0.25f),
                        restingElevation = 6.dp,
                        modifier = Modifier.testTag("voice_camera_flip_button")
                    )
                    MyraFloatingCircleButton(
                        onClick = onCloseVision,
                        icon = Icons.Rounded.Close,
                        contentDescription = "Turn off live camera vision",
                        size = 48.dp,
                        containerColor = Color.Black.copy(alpha = 0.65f),
                        contentColor = Color(0xFFFB7185),
                        borderColor = Color(0xFFFB7185).copy(alpha = 0.45f),
                        restingElevation = 6.dp,
                        modifier = Modifier.testTag("voice_camera_close_button")
                    )
                }
            }
        }
    }
}

private fun imageProxyToRotatedBitmap(
    image: ImageProxy,
    mirrorHorizontally: Boolean
): Bitmap? {
    val base = image.toBitmap()
    val rotation = image.imageInfo.rotationDegrees
    if (rotation == 0 && !mirrorHorizontally) return base

    val matrix = Matrix().apply {
        if (rotation != 0) postRotate(rotation.toFloat())
        if (mirrorHorizontally) postScale(-1f, 1f)
    }
    return try {
        Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true).also { rotated ->
            if (rotated !== base) base.recycle()
        }
    } catch (_: Exception) {
        base
    }
}
