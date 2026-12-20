package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists user-attached and AI-generated images inside app-private storage so chat bubbles
 * and full-screen viewers load reliably offline/online, and provides zero-permission
 * MediaStore gallery saving and FileProvider sharing URIs.
 */
@Singleton
class ChatImageStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val chatImagesDir: File
        get() = File(context.filesDir, "chat_images").apply { mkdirs() }

    private val generatedImagesDir: File
        get() = File(context.filesDir, "generated_images").apply { mkdirs() }

    private val generatedVideosDir: File
        get() = File(context.filesDir, "generated_videos").apply { mkdirs() }

    fun allocateGeneratedVideoFile(prefix: String = "myra_vid"): File =
        File(
            generatedVideosDir,
            "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.mp4"
        )

    suspend fun saveChatBitmap(
        bitmap: Bitmap,
        inGeneratedFolder: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = if (inGeneratedFolder) generatedImagesDir else chatImagesDir
            val file = File(targetDir, "myra_img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    suspend fun loadBitmapFromStoredUri(storedUri: String): Bitmap? = withContext(Dispatchers.IO) {
        if (storedUri.isBlank()) return@withContext null
        runCatching {
            val parsed = Uri.parse(storedUri)
            if (parsed.scheme == "file" || parsed.scheme == null) {
                val path = parsed.path ?: storedUri
                BitmapFactory.decodeFile(path)
            } else {
                context.contentResolver.openInputStream(parsed)?.use { input ->
                    BitmapFactory.decodeStream(input)
                }
            }
        }.getOrNull()
    }

    fun resolveShareableUri(storedUri: String): Uri? {
        if (storedUri.isBlank()) return null
        val parsed = Uri.parse(storedUri)
        return when (parsed.scheme) {
            "content" -> parsed
            "file", null -> {
                val file = File(parsed.path ?: storedUri)
                if (!file.exists()) return null
                runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
            else -> null
        }
    }

    suspend fun saveImageToGallery(
        bitmap: Bitmap? = null,
        storedUri: String? = null,
        displayNamePrefix: String = "MYRA"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedBitmap = bitmap
                ?: storedUri?.let { loadBitmapFromStoredUri(it) }
                ?: error("Image data is no longer available on this device.")

            val fileName = "${displayNamePrefix}_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MYRA")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry for image.")

            val wrote = resolver.openOutputStream(insertedUri)?.use { out ->
                resolvedBitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            } ?: false

            if (!wrote) {
                resolver.delete(insertedUri, null, null)
                error("Failed to write image bytes to gallery.")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, doneValues, null, null)
            }
            insertedUri
        }
    }

    suspend fun saveVideoToGallery(
        storedUri: String,
        displayNamePrefix: String = "MYRA_VIDEO"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = Uri.parse(storedUri)
            val sourceFile = File(parsed.path ?: storedUri)
            require(sourceFile.exists() && sourceFile.length() > 0L) {
                "Video file is no longer available on this device."
            }
            val fileName = "${displayNamePrefix}_${System.currentTimeMillis()}.mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/MYRA")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry for video.")

            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Failed to open video output stream.")
            } catch (e: Exception) {
                resolver.delete(insertedUri, null, null)
                throw e
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, doneValues, null, null)
            }
            insertedUri
        }
    }
}
