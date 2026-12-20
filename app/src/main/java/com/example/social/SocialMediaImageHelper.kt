package com.example.social

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.generationConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SocialImageResult {
    data class Ready(
        val contentUri: Uri,
        val sourceLabel: String
    ) : SocialImageResult

    data class Unavailable(
        val reason: String
    ) : SocialImageResult
}

/**
 * Resolves user photos or generates bespoke post artwork via Firebase AI Logic
 * (`gemini-nano-banana-2.1`) and saves images to MediaStore Pictures/MYRA so Facebook's
 * media picker can immediately attach them.
 */
@Singleton
class SocialMediaImageHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {

    suspend fun generatePostImageAndSave(prompt: String): SocialImageResult {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return SocialImageResult.Unavailable("Image prompt was empty.")
        }

        return try {
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
            val model = Firebase.ai.generativeModel(
                modelName = IMAGE_GEN_MODEL,
                generationConfig = config
            )
            val bitmap = withTimeout(60_000L) {
                val response = model.generateContent(cleanPrompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            } ?: return SocialImageResult.Unavailable("AI image generator did not return an image.")

            val savedUri = saveBitmapToMediaStore(
                bitmap = bitmap,
                displayName = "MYRA_Post_${System.currentTimeMillis()}.jpg"
            ) ?: return SocialImageResult.Unavailable("Generated image could not be saved to the device gallery.")

            SocialImageResult.Ready(
                contentUri = savedUri,
                sourceLabel = "AI-generated image"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI image generation failed", e)
            SocialImageResult.Unavailable(
                "Could not generate post image: ${e.localizedMessage ?: "image model unavailable"}"
            )
        }
    }

    suspend fun saveBitmapToGalleryIfNeeded(bitmap: Bitmap): SocialImageResult =
        withContext(Dispatchers.IO) {
            val saved = saveBitmapToMediaStore(
                bitmap = bitmap,
                displayName = "MYRA_Capture_${System.currentTimeMillis()}.jpg"
            )
            if (saved != null) {
                SocialImageResult.Ready(saved, "attached image")
            } else {
                SocialImageResult.Unavailable("Could not prepare the selected image in gallery storage.")
            }
        }

    suspend fun findLatestGalleryPhoto(): SocialImageResult = withContext(Dispatchers.IO) {
        try {
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val id = cursor.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    return@withContext SocialImageResult.Ready(uri, "latest gallery photo")
                }
            }
            SocialImageResult.Unavailable("No recent photo found in your gallery. Attach or capture a photo, or ask me to generate one.")
        } catch (se: SecurityException) {
            SocialImageResult.Unavailable("Photo library access permission is needed to attach your latest gallery photo.")
        } catch (e: Exception) {
            SocialImageResult.Unavailable("Could not read gallery photos: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    private suspend fun saveBitmapToMediaStore(
        bitmap: Bitmap,
        displayName: String
    ): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MYRA")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null

            val wrote = resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
            } ?: false

            if (!wrote) {
                resolver.delete(uri, null, null)
                return@runCatching null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }
            uri
        }.getOrNull()
    }

    companion object {
        private const val TAG = "SocialMediaImageHelper"
        const val IMAGE_GEN_MODEL = "gemini-nano-banana-2.1"
    }
}
