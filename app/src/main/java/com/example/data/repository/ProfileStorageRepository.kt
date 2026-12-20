/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storageMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileStorageRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: FirebaseStorage,
    private val auth: FirebaseAuth
) {
    companion object {
        const val MAX_PROFILE_IMAGE_BYTES = 5 * 1024 * 1024 // 5 MB
        val ALLOWED_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )

        fun validateImageMetadata(mimeType: String?, byteCount: Int): Result<String> {
            val normalizedMime = mimeType?.trim()?.lowercase().orEmpty()
            if (normalizedMime !in ALLOWED_MIME_TYPES) {
                return Result.failure(
                    IllegalArgumentException("Unsupported image format. Please choose a JPG, PNG, or WebP image.")
                )
            }
            if (byteCount <= 0) {
                return Result.failure(IllegalArgumentException("Selected image file is empty."))
            }
            if (byteCount > MAX_PROFILE_IMAGE_BYTES) {
                return Result.failure(
                    IllegalArgumentException("Profile image must be 5 MB or smaller.")
                )
            }
            return Result.success(normalizedMime)
        }
    }

    suspend fun uploadProfilePhoto(
        userId: String,
        imageUri: Uri,
        previousPhotoUrl: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val currentUid = auth.currentUser?.uid
                ?: return@withContext Result.failure(
                    IllegalStateException("You must be signed in to upload a profile picture.")
                )
            check(currentUid == userId) { "Signed-in user mismatch for Storage upload." }

            val rawMime = context.contentResolver.getType(imageUri)
            val bytes = readBoundedBytes(imageUri)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Could not read selected image file.")
                )

            val validMime = validateImageMetadata(rawMime, bytes.size).getOrElse { err ->
                return@withContext Result.failure(err)
            }
            val extension = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(validMime)
                ?.takeIf { it.isNotBlank() }
                ?: "jpg"

            val fileName = "avatar_${System.currentTimeMillis()}.$extension"
            val targetRef = storage.reference
                .child("users")
                .child(userId)
                .child("profile")
                .child(fileName)

            val metadata = storageMetadata {
                contentType = validMime
                setCustomMetadata("uid", userId)
            }

            targetRef.putBytes(bytes, metadata).await()
            val downloadUrl = targetRef.downloadUrl.await().toString()

            if (!previousPhotoUrl.isNullOrBlank() && previousPhotoUrl != downloadUrl) {
                deleteProfilePhotoIfManaged(userId, previousPhotoUrl)
            }

            Result.success(downloadUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteProfilePhotoIfManaged(userId: String, photoUrl: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                if (photoUrl.isNullOrBlank()) return@withContext Result.success(Unit)
                val currentUid = auth.currentUser?.uid ?: return@withContext Result.success(Unit)
                if (currentUid != userId) return@withContext Result.success(Unit)

                val isFirebaseUrl = photoUrl.contains("firebasestorage", ignoreCase = true) ||
                    photoUrl.startsWith("gs://", ignoreCase = true)
                if (!isFirebaseUrl) return@withContext Result.success(Unit)

                val ref = storage.getReferenceFromUrl(photoUrl)
                if (ref.path.contains("/users/$userId/profile")) {
                    ref.delete().await()
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort cleanup so already-deleted files do not block profile saves or account deletion
                Result.success(Unit)
            }
        }

    suspend fun deleteAllProfilePhotos(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val currentUid = auth.currentUser?.uid ?: return@withContext Result.success(Unit)
            if (currentUid != userId) return@withContext Result.success(Unit)
            val folderRef = storage.reference.child("users").child(userId).child("profile")
            val items = folderRef.listAll().await().items
            items.forEach { item ->
                runCatching { item.delete().await() }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success(Unit)
        }
    }

    private fun readBoundedBytes(uri: Uri): ByteArray? {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        return input.use { stream ->
            val buffer = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_PROFILE_IMAGE_BYTES) {
                    throw IllegalArgumentException("Profile image must be 5 MB or smaller.")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }
}
