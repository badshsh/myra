/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.data.repository

import java.util.Locale

enum class UserMigrationStatus {
    MIGRATED,
    ALREADY_EXISTS,
    UNMATCHED_SKIPPED,
    VERIFICATION_FAILED,
    NO_SOURCE_DOC
}

data class UserMigrationResult(
    val status: UserMigrationStatus,
    val oldDocId: String,
    val targetDocId: String,
    val migratedSubcollectionDocs: Int = 0,
    val message: String = ""
)

/**
 * Pure, deterministic helpers for mapping verified Firebase Auth users to email-keyed
 * Firestore document IDs inside the existing `users` collection while keeping Firebase Auth
 * `uid` as the permanent ownership identity field.
 */
object UserDocumentIdResolver {
    private val EMAIL_DOC_ID_REGEX = Regex("^[a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}$")

    val ALLOWED_USER_PROFILE_KEYS: Set<String> = setOf(
        "userId",
        "uid",
        "displayName",
        "fullName",
        "username",
        "email",
        "phoneNumber",
        "photoUrl",
        "bio",
        "country",
        "preferredLanguage",
        "language",
        "personality",
        "personalityMode",
        "voiceName",
        "callForYouName",
        "preferredTextModelId",
        "preferredVoiceModelId",
        "preferredImageModelId",
        "setupCompleted",
        "createdAt",
        "updatedAt"
    )

    fun normalizeEmail(email: String?): String =
        email?.trim()?.lowercase(Locale.ROOT).orEmpty()

    fun isValidEmailDocId(id: String): Boolean {
        if (id.length !in 3..160) return false
        return EMAIL_DOC_ID_REGEX.matches(id)
    }

    /**
     * Uses normalized verified email as the document ID inside `users`.
     * Falls back to `uid` only when email is unavailable or not yet verified.
     */
    fun resolveTargetDocId(
        uid: String,
        email: String?,
        emailVerified: Boolean
    ): String {
        val normalized = normalizeEmail(email)
        return if (emailVerified && isValidEmailDocId(normalized)) {
            normalized
        } else {
            uid.trim()
        }
    }

    fun matchesOwnerUid(data: Map<String, Any?>, expectedUid: String): Boolean {
        val targetUid = expectedUid.trim()
        if (targetUid.isEmpty()) return false
        val docUid = (data["uid"] as? String)?.trim().orEmpty()
        val docUserId = (data["userId"] as? String)?.trim().orEmpty()
        val uidMatches = docUid.isEmpty() || docUid == targetUid
        val userIdMatches = docUserId.isEmpty() || docUserId == targetUid
        return (docUid == targetUid || docUserId == targetUid) && uidMatches && userIdMatches
    }

    /**
     * Builds the destination `users/{targetDocId}` payload from an existing legacy/previous
     * user document, preserving all allowed profile fields and original `createdAt` while
     * keeping permanent `uid` and `userId` anchored to Firebase Auth `uid`.
     */
    fun mergeUserDocumentForMigration(
        oldData: Map<String, Any?>,
        uid: String,
        normalizedEmail: String,
        fallbackDisplayName: String,
        fallbackPhotoUrl: String? = null,
        fallbackCreatedAt: Any? = null,
        updatedAtValue: Any? = null
    ): Map<String, Any> {
        val merged = mutableMapOf<String, Any>()
        oldData.forEach { (key, value) ->
            if (key in ALLOWED_USER_PROFILE_KEYS && value != null) {
                merged[key] = value
            }
        }
        val cleanName = (merged["displayName"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: (merged["fullName"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackDisplayName.trim().ifBlank { "MYRA Explorer" }
        val boundedName = cleanName.take(80)

        merged["userId"] = uid
        merged["uid"] = uid
        merged["displayName"] = boundedName
        if ((merged["fullName"] as? String).isNullOrBlank()) {
            merged["fullName"] = boundedName
        }
        if (normalizedEmail.isNotBlank()) {
            merged["email"] = normalizedEmail.take(160)
        } else if (merged["email"] !is String) {
            merged["email"] = ""
        }
        if ((merged["preferredLanguage"] as? String).isNullOrBlank()) {
            merged["preferredLanguage"] = (merged["language"] as? String)?.takeIf { it.isNotBlank() } ?: "English"
        }
        if ((merged["language"] as? String).isNullOrBlank()) {
            merged["language"] = (merged["preferredLanguage"] as? String)?.takeIf { it.isNotBlank() } ?: "English"
        }
        if (merged["setupCompleted"] !is Boolean) {
            merged["setupCompleted"] = false
        }
        if (!merged.containsKey("photoUrl") && !fallbackPhotoUrl.isNullOrBlank()) {
            merged["photoUrl"] = fallbackPhotoUrl.take(1000)
        }
        if (!merged.containsKey("createdAt") && fallbackCreatedAt != null) {
            merged["createdAt"] = fallbackCreatedAt
        }
        if (updatedAtValue != null) {
            merged["updatedAt"] = updatedAtValue
        }
        return merged
    }

    /**
     * Computes non-destructive backfill fields when a target email document already exists
     * alongside a legacy/previous document, so existing user edits are never overwritten.
     */
    fun buildMissingFieldsBackfill(
        existingTarget: Map<String, Any?>,
        sourceData: Map<String, Any?>
    ): Map<String, Any> {
        val updates = mutableMapOf<String, Any>()
        sourceData.forEach { (key, value) ->
            if (key !in ALLOWED_USER_PROFILE_KEYS || value == null) return@forEach
            if (key == "userId" || key == "uid" || key == "email" || key == "createdAt" || key == "updatedAt") {
                return@forEach
            }
            val currentVal = existingTarget[key]
            val currentMissing = currentVal == null || (currentVal is String && currentVal.isBlank())
            val sourceUseful = value !is String || value.isNotBlank()
            if (currentMissing && sourceUseful) {
                updates[key] = value
            }
        }
        return updates
    }

    /**
     * Verifies a migrated destination user document before deleting any source document.
     */
    fun verifyMigratedDocumentData(
        migrated: Map<String, Any?>,
        expectedUid: String,
        expectedTargetDocId: String,
        sourceData: Map<String, Any?>
    ): Boolean {
        if (migrated["userId"] != expectedUid) return false
        if (migrated["uid"] != expectedUid) return false
        if (isValidEmailDocId(expectedTargetDocId)) {
            val migratedEmail = normalizeEmail(migrated["email"] as? String)
            if (migratedEmail != expectedTargetDocId) return false
        }
        // Ensure no populated allowed profile field from the source doc was lost.
        for ((key, sourceValue) in sourceData) {
            if (key !in ALLOWED_USER_PROFILE_KEYS || sourceValue == null) continue
            if (key == "email" || key == "updatedAt" || key == "userId" || key == "uid") continue
            if (!migrated.containsKey(key) || migrated[key] == null) return false
            if (sourceValue is String && sourceValue.isNotBlank() && (migrated[key] as? String).isNullOrBlank()) {
                return false
            }
        }
        return true
    }
}
