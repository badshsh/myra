/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.data.repository

import com.example.domain.model.ApiKeySyncProfile
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.ChatMessage
import com.example.domain.model.Conversation
import com.example.domain.model.KeyHealthStatus
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.domain.model.PermissionPreferencesProfile
import com.example.domain.model.UserProfile
import com.example.domain.model.VoicePreferenceProfile
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.security.CloudApiKeyCipher
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.example.voice.selection.VoiceCatalog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import android.content.Context
import com.google.firebase.firestore.DocumentReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private val userDocPrefs by lazy {
        runCatching {
            auth.app.applicationContext.getSharedPreferences(PREFS_USER_DOC_MAP, Context.MODE_PRIVATE)
        }.getOrNull()
    }

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    private fun resolveUserDocId(expectedUid: String): String {
        val currentUser = auth.currentUser
        return if (currentUser != null && currentUser.uid == expectedUid) {
            UserDocumentIdResolver.resolveTargetDocId(
                uid = currentUser.uid,
                email = currentUser.email,
                emailVerified = currentUser.isEmailVerified
            )
        } else {
            expectedUid.trim()
        }
    }

    private fun resolveDocIdForObserver(userId: String): String {
        val currentUser = auth.currentUser
        return if (currentUser != null && currentUser.uid == userId) {
            UserDocumentIdResolver.resolveTargetDocId(
                uid = currentUser.uid,
                email = currentUser.email,
                emailVerified = currentUser.isEmailVerified
            )
        } else {
            userId.trim()
        }
    }

    private fun getCachedDocId(uid: String): String? =
        runCatching { userDocPrefs?.getString(uid, null)?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun setCachedDocId(uid: String, docId: String) {
        runCatching { userDocPrefs?.edit()?.putString(uid, docId)?.apply() }
    }

    private fun clearCachedDocId(uid: String) {
        runCatching { userDocPrefs?.edit()?.remove(uid)?.apply() }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val docId = resolveDocIdForObserver(userId)
        val path = "users/$docId"
        emitAll(
            db.collection("users").document(docId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getUserProfile(userId: String): Result<UserProfile?> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val snap = db.collection("users").document(docId).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    /**
     * Ensures the authenticated user's profile lives at `users/{normalizedVerifiedEmail}`
     * (falling back to `users/{uid}` only if email is unavailable or unverified).
     * Automatically performs non-destructive migration from a legacy UID doc or previous
     * email doc (preserving all fields and subcollections) and only deletes the source doc
     * after verifying the destination document and subcollection counts.
     */
    suspend fun ensureUserProfile(
        user: FirebaseUser,
        preferredFullName: String? = null,
        previousEmailDocId: String? = null
    ): Result<UserProfile> {
        val uid = user.uid
        val targetDocId = UserDocumentIdResolver.resolveTargetDocId(
            uid = uid,
            email = user.email,
            emailVerified = user.isEmailVerified
        )
        val normalizedEmail = UserDocumentIdResolver.normalizeEmail(user.email).take(160)
        val path = "users/$targetDocId"
        return try {
            val currentUid = requireUserId()
            check(currentUid == uid) { "Signed-in user mismatch" }

            val targetRef = db.collection("users").document(targetDocId)
            val cachedDocId = getCachedDocId(uid)
            val candidateSourceIds = linkedSetOf<String>().apply {
                previousEmailDocId?.trim()?.takeIf { it.isNotEmpty() && it != targetDocId }?.let(::add)
                cachedDocId?.takeIf { it != targetDocId }?.let(::add)
                if (uid != targetDocId) add(uid)
            }

            // Migrate any legacy UID or previous email doc safely before creating a fresh profile.
            for (sourceId in candidateSourceIds) {
                runCatching {
                    migrateUserDocumentInternal(
                        sourceDocId = sourceId,
                        targetDocId = targetDocId,
                        uid = uid,
                        normalizedEmail = normalizedEmail,
                        fallbackDisplayName = preferredFullName ?: user.displayName.orEmpty(),
                        fallbackPhotoUrl = user.photoUrl?.toString()?.take(1000)
                    )
                }
            }

            val existingSnap = targetRef.get().await()
            if (existingSnap.exists()) {
                val profile = existingSnap.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(id = targetDocId, userId = uid, uid = uid)

                val backfill = mutableMapOf<String, Any>()
                if (profile.uid.isBlank()) backfill["uid"] = uid
                if (profile.fullName.isBlank()) {
                    val resolved = (preferredFullName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: profile.displayName.takeIf { it.isNotBlank() }
                        ?: user.displayName?.takeIf { it.isNotBlank() }
                        ?: "MYRA Explorer").take(80)
                    backfill["fullName"] = resolved
                }
                if (profile.language.isBlank()) {
                    backfill["language"] = profile.preferredLanguage.ifBlank { "English" }.take(40)
                }
                if (normalizedEmail.isNotBlank() && UserDocumentIdResolver.normalizeEmail(profile.email) != normalizedEmail) {
                    backfill["email"] = normalizedEmail
                }
                if (backfill.isNotEmpty()) {
                    backfill["updatedAt"] = FieldValue.serverTimestamp()
                    targetRef.update(backfill).await()
                    val refreshed = targetRef.get().await().toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: profile
                    setCachedDocId(uid, targetDocId)
                    return Result.success(refreshed)
                }
                setCachedDocId(uid, targetDocId)
                return Result.success(profile)
            }

            val pendingName = preferredFullName ?: com.example.firebase.PendingRegistrationName.consume()
            val resolvedName = (pendingName?.trim()?.takeIf { it.isNotEmpty() }
                ?: user.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: normalizedEmail.substringBefore("@").takeIf { it.isNotBlank() }
                ?: "MYRA Explorer").take(80)
            val photoUrl = user.photoUrl?.toString()?.take(1000)
            val phone = (user.phoneNumber ?: "").take(24)

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "uid" to uid,
                "displayName" to resolvedName,
                "fullName" to resolvedName,
                "username" to "",
                "email" to normalizedEmail,
                "phoneNumber" to phone,
                "bio" to "",
                "country" to "",
                "preferredLanguage" to "English",
                "language" to "English",
                "personality" to "BALANCED",
                "personalityMode" to PersonalityMode.DEFAULT.name,
                "voiceName" to "Aoede",
                "callForYouName" to "",
                "preferredTextModelId" to ModelCatalog.DEFAULT_TEXT_MODEL,
                "preferredVoiceModelId" to ModelCatalog.DEFAULT_LIVE_MODEL,
                "preferredImageModelId" to ModelCatalog.DEFAULT_IMAGE_MODEL,
                "setupCompleted" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!photoUrl.isNullOrBlank()) {
                payload["photoUrl"] = photoUrl
            }
            targetRef.set(payload).await()
            val created = targetRef.get().await().toObject(
                UserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: UserProfile(
                id = targetDocId,
                userId = uid,
                uid = uid,
                displayName = resolvedName,
                fullName = resolvedName,
                email = normalizedEmail,
                phoneNumber = phone,
                photoUrl = photoUrl,
                preferredLanguage = "English",
                language = "English",
                setupCompleted = false
            )
            setCachedDocId(uid, targetDocId)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Explicitly migrates a known legacy/random-ID user document belonging to `expectedUid`
     * to `users/{normalizedVerifiedEmail}`. Leaves unmatched documents untouched.
     */
    suspend fun migrateLegacyRandomIdDocument(
        oldDocId: String,
        expectedUid: String,
        targetEmail: String,
        emailVerified: Boolean
    ): Result<UserMigrationResult> {
        val cleanOldId = oldDocId.trim()
        val targetDocId = UserDocumentIdResolver.resolveTargetDocId(
            uid = expectedUid,
            email = targetEmail,
            emailVerified = emailVerified
        )
        if (cleanOldId.isEmpty() || cleanOldId == targetDocId) {
            return Result.success(
                UserMigrationResult(
                    status = UserMigrationStatus.ALREADY_EXISTS,
                    oldDocId = cleanOldId,
                    targetDocId = targetDocId,
                    message = "Source and destination document IDs match."
                )
            )
        }
        return try {
            val uid = requireUserId()
            check(uid == expectedUid) { "Signed-in user mismatch" }
            val result = migrateUserDocumentInternal(
                sourceDocId = cleanOldId,
                targetDocId = targetDocId,
                uid = uid,
                normalizedEmail = UserDocumentIdResolver.normalizeEmail(targetEmail).take(160),
                fallbackDisplayName = auth.currentUser?.displayName.orEmpty(),
                fallbackPhotoUrl = auth.currentUser?.photoUrl?.toString()?.take(1000)
            )
            if (result.status == UserMigrationStatus.MIGRATED || result.status == UserMigrationStatus.ALREADY_EXISTS) {
                setCachedDocId(uid, targetDocId)
            }
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetDocId")
            Result.failure(e)
        }
    }

    private suspend fun migrateUserDocumentInternal(
        sourceDocId: String,
        targetDocId: String,
        uid: String,
        normalizedEmail: String,
        fallbackDisplayName: String,
        fallbackPhotoUrl: String?
    ): UserMigrationResult {
        val sourceRef = db.collection("users").document(sourceDocId)
        val sourceSnap = sourceRef.get().await()
        if (!sourceSnap.exists()) {
            return UserMigrationResult(
                status = UserMigrationStatus.NO_SOURCE_DOC,
                oldDocId = sourceDocId,
                targetDocId = targetDocId,
                message = "No source document found at users/$sourceDocId."
            )
        }
        val sourceData = sourceSnap.data.orEmpty()
        if (!UserDocumentIdResolver.matchesOwnerUid(sourceData, uid)) {
            return UserMigrationResult(
                status = UserMigrationStatus.UNMATCHED_SKIPPED,
                oldDocId = sourceDocId,
                targetDocId = targetDocId,
                message = "Skipped users/$sourceDocId because owner UID does not match authenticated user."
            )
        }

        val targetRef = db.collection("users").document(targetDocId)
        val targetSnap = targetRef.get().await()
        if (!targetSnap.exists()) {
            val payload = UserDocumentIdResolver.mergeUserDocumentForMigration(
                oldData = sourceData,
                uid = uid,
                normalizedEmail = normalizedEmail,
                fallbackDisplayName = fallbackDisplayName,
                fallbackPhotoUrl = fallbackPhotoUrl,
                fallbackCreatedAt = FieldValue.serverTimestamp(),
                updatedAtValue = FieldValue.serverTimestamp()
            )
            targetRef.set(payload).await()
        } else {
            val existingTarget = targetSnap.data.orEmpty()
            val backfill = UserDocumentIdResolver.buildMissingFieldsBackfill(
                existingTarget = existingTarget,
                sourceData = sourceData
            ).toMutableMap()
            if (backfill.isNotEmpty()) {
                backfill["updatedAt"] = FieldValue.serverTimestamp()
                targetRef.update(backfill).await()
            }
        }

        val copiedSubcollectionDocs = copyUserSubcollections(sourceRef, targetRef)

        val verifyTargetSnap = targetRef.get().await()
        val verifiedProfile = verifyTargetSnap.exists() &&
            UserDocumentIdResolver.verifyMigratedDocumentData(
                migrated = verifyTargetSnap.data.orEmpty(),
                expectedUid = uid,
                expectedTargetDocId = targetDocId,
                sourceData = sourceData
            )
        val verifiedSubcollections = copiedSubcollectionDocs >= 0
        if (!verifiedProfile || !verifiedSubcollections) {
            return UserMigrationResult(
                status = UserMigrationStatus.VERIFICATION_FAILED,
                oldDocId = sourceDocId,
                targetDocId = targetDocId,
                migratedSubcollectionDocs = copiedSubcollectionDocs.coerceAtLeast(0),
                message = "Destination verification failed; source document users/$sourceDocId preserved."
            )
        }

        deleteUserSubcollections(sourceRef)
        sourceRef.delete().await()
        return UserMigrationResult(
            status = if (targetSnap.exists()) UserMigrationStatus.ALREADY_EXISTS else UserMigrationStatus.MIGRATED,
            oldDocId = sourceDocId,
            targetDocId = targetDocId,
            migratedSubcollectionDocs = copiedSubcollectionDocs,
            message = "Migrated users/$sourceDocId to users/$targetDocId and verified before cleanup."
        )
    }

    /**
     * Copies `preferences/{voice,permissions,apiKeys}` plus all conversation and message docs
     * non-destructively (never overwrites an already-existing destination document).
     * Returns the count of verified destination documents, or -1 if count verification fails.
     */
    private suspend fun copyUserSubcollections(
        fromRef: DocumentReference,
        toRef: DocumentReference
    ): Int {
        var copiedOrVerified = 0
        for (prefName in PREFERENCE_DOC_IDS) {
            val srcSnap = fromRef.collection("preferences").document(prefName).get().await()
            if (!srcSnap.exists()) continue
            val destRef = toRef.collection("preferences").document(prefName)
            val destSnap = destRef.get().await()
            if (!destSnap.exists()) {
                srcSnap.data?.let { destRef.set(it).await() }
            }
            if (!destRef.get().await().exists()) return -1
            copiedOrVerified++
        }

        val srcConversations = fromRef.collection("conversations").get().await()
        for (srcConv in srcConversations.documents) {
            val destConvRef = toRef.collection("conversations").document(srcConv.id)
            if (!destConvRef.get().await().exists()) {
                srcConv.data?.let { destConvRef.set(it).await() }
            }
            if (!destConvRef.get().await().exists()) return -1
            copiedOrVerified++

            val srcMessages = srcConv.reference.collection("messages").get().await()
            for (srcMsg in srcMessages.documents) {
                val destMsgRef = destConvRef.collection("messages").document(srcMsg.id)
                if (!destMsgRef.get().await().exists()) {
                    srcMsg.data?.let { destMsgRef.set(it).await() }
                }
                copiedOrVerified++
            }
            val destMsgCount = destConvRef.collection("messages").get().await().size()
            if (destMsgCount < srcMessages.size()) return -1
        }
        return copiedOrVerified
    }

    private suspend fun deleteUserSubcollections(userRef: DocumentReference) {
        val convs = userRef.collection("conversations").get().await()
        for (conv in convs.documents) {
            val msgs = conv.reference.collection("messages").get().await()
            for (chunk in msgs.documents.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            conv.reference.delete().await()
        }
        for (prefName in PREFERENCE_DOC_IDS) {
            runCatching { userRef.collection("preferences").document(prefName).delete().await() }
        }
    }

    suspend fun updateUserProfile(
        userId: String,
        displayName: String? = null,
        preferredLanguage: String? = null,
        personality: String? = null,
        personalityMode: String? = null,
        voiceName: String? = null,
        callForYouName: String? = null,
        preferredTextModelId: String? = null,
        preferredVoiceModelId: String? = null,
        preferredImageModelId: String? = null,
        setupCompleted: Boolean? = null
    ): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            displayName?.trim()?.takeIf { it.isNotEmpty() }?.let { safeName ->
                val bounded = safeName.take(80)
                updates["displayName"] = bounded
                updates["fullName"] = bounded
            }
            preferredLanguage?.trim()?.takeIf { it.isNotEmpty() }?.let { safeLang ->
                val bounded = safeLang.take(40)
                updates["preferredLanguage"] = bounded
                updates["language"] = bounded
            }
            personality?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["personality"] = it.take(40)
            }
            personalityMode?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["personalityMode"] = it.take(40)
            }
            voiceName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["voiceName"] = it.take(40)
            }
            callForYouName?.trim()?.let {
                updates["callForYouName"] = it.take(40)
            }
            preferredTextModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredTextModelId"] = it.take(120)
            }
            preferredVoiceModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredVoiceModelId"] = it.take(120)
            }
            preferredImageModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredImageModelId"] = it.take(120)
            }
            setupCompleted?.let { updates["setupCompleted"] = it }

            db.collection("users").document(docId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfileDetails(
        userId: String,
        fullName: String,
        username: String,
        phoneNumber: String,
        bio: String,
        country: String,
        language: String,
        callForYouName: String? = null,
        preferredTextModelId: String? = null,
        preferredVoiceModelId: String? = null,
        preferredImageModelId: String? = null,
        photoUrl: String? = null,
        updatePhotoUrl: Boolean = false
    ): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }

            val cleanName = fullName.trim()
            val cleanUsername = username.trim()
            val cleanPhone = phoneNumber.trim()
            val cleanBio = bio.trim()
            val cleanCountry = country.trim()
            val cleanLanguage = language.trim()

            val validationError = com.example.domain.model.ProfileValidator.validate(
                fullName = cleanName,
                username = cleanUsername,
                phoneNumber = cleanPhone,
                bio = cleanBio,
                country = cleanCountry,
                language = cleanLanguage
            )
            require(validationError == null) { validationError ?: "Invalid profile fields." }

            val updates = mutableMapOf<String, Any>(
                "displayName" to cleanName,
                "fullName" to cleanName,
                "username" to cleanUsername,
                "phoneNumber" to cleanPhone,
                "bio" to cleanBio,
                "country" to cleanCountry,
                "preferredLanguage" to cleanLanguage,
                "language" to cleanLanguage,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            callForYouName?.trim()?.let {
                updates["callForYouName"] = it.take(40)
            }
            preferredTextModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredTextModelId"] = it.take(120)
            }
            preferredVoiceModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredVoiceModelId"] = it.take(120)
            }
            preferredImageModelId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                updates["preferredImageModelId"] = it.take(120)
            }
            if (updatePhotoUrl) {
                val safePhoto = photoUrl?.trim()?.take(1000)
                if (safePhoto.isNullOrEmpty()) {
                    updates["photoUrl"] = FieldValue.delete()
                } else {
                    updates["photoUrl"] = safePhoto
                }
            }

            db.collection("users").document(docId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAllUserData(userId: String): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            clearAllConversations(uid).getOrThrow()
            val userDoc = db.collection("users").document(docId)
            deleteUserSubcollections(userDoc)
            userDoc.delete().await()
            val cached = getCachedDocId(uid)
            if (cached != null && cached != docId) {
                runCatching {
                    val legacyRef = db.collection("users").document(cached)
                    val snap = legacyRef.get().await()
                    if (snap.exists() && UserDocumentIdResolver.matchesOwnerUid(snap.data.orEmpty(), uid)) {
                        deleteUserSubcollections(legacyRef)
                        legacyRef.delete().await()
                    }
                }
            }
            clearCachedDocId(uid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun syncVoicePreferences(userId: String, settings: AppSettings): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/voice"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val voice = VoiceCatalog.resolveVoice(settings.voiceName)
            val payload = mapOf(
                "userId" to uid,
                "selectedVoice" to voice.apiVoiceName.take(40),
                "voiceCategory" to voice.category.name,
                "language" to settings.voiceLanguageSettings.defaultLanguage.ifBlank { "English" }.take(40),
                "speakingSpeed" to settings.speakingSpeed.toDouble().coerceIn(0.5, 2.0),
                "personality" to BehaviorProfileRepository.toCompatibleVoicePreset(settings.personalityMode).name.take(40),
                "personalityMode" to settings.personalityMode.name.take(40),
                "responseStyle" to settings.voiceBehavior.responseStyle.name.take(40),
                "emotionalStyle" to settings.voiceBehavior.emotionalStyle.name.take(40),
                "customPrompt" to settings.voiceBehavior.customPrompt.take(2000),
                "interruptionEnabled" to settings.interruptionEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(docId)
                .collection("preferences").document("voice")
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun getVoicePreferences(userId: String): Result<VoicePreferenceProfile?> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/voice"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val snap = db.collection("users").document(docId)
                .collection("preferences").document("voice")
                .get()
                .await()
            val profile = if (snap.exists()) {
                snap.toObject(
                    VoicePreferenceProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun syncPermissionPreferences(userId: String, settings: AppSettings): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/permissions"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val payload = mapOf(
                "userId" to uid,
                "saveVoiceTranscripts" to settings.saveVoiceTranscripts,
                "backgroundListeningOptIn" to settings.backgroundListeningEnabled,
                "wakePhraseEnabled" to settings.wakePhraseEnabled,
                "onboardingStep" to settings.onboardingStep.coerceIn(0, 15),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(docId)
                .collection("preferences").document("permissions")
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun getPermissionPreferences(userId: String): Result<PermissionPreferencesProfile?> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/permissions"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val snap = db.collection("users").document(docId)
                .collection("preferences").document("permissions")
                .get()
                .await()
            val profile = if (snap.exists()) {
                snap.toObject(
                    PermissionPreferencesProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun syncApiKeys(
        userId: String,
        encryptedTextApiKey: String,
        encryptedVoiceApiKey: String,
        maskedTextKey: String,
        maskedVoiceKey: String,
        textRoutingMode: ApiRoutingMode,
        voiceRoutingMode: ApiRoutingMode,
        textKeyStatus: KeyHealthStatus,
        voiceKeyStatus: KeyHealthStatus,
        syncEnabled: Boolean,
        clientUpdatedAtMillis: Long
    ): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/apiKeys"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val safeEncryptedText = encryptedTextApiKey.take(2048)
            val safeEncryptedVoice = encryptedVoiceApiKey.take(2048)
            val safeMaskedText = maskedTextKey.ifBlank { "Not set" }.take(64)
            val safeMaskedVoice = maskedVoiceKey.ifBlank { "Not set" }.take(64)
            val payload = mapOf(
                "userId" to uid,
                "encryptedTextApiKey" to safeEncryptedText,
                "encryptedVoiceApiKey" to safeEncryptedVoice,
                "maskedTextKey" to safeMaskedText,
                "maskedVoiceKey" to safeMaskedVoice,
                "textRoutingMode" to textRoutingMode.name,
                "voiceRoutingMode" to voiceRoutingMode.name,
                "textKeyStatus" to textKeyStatus.name,
                "voiceKeyStatus" to voiceKeyStatus.name,
                "syncEnabled" to syncEnabled,
                "keyVersion" to CloudApiKeyCipher.KEY_VERSION,
                "clientUpdatedAtMillis" to clientUpdatedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(docId)
                .collection("preferences").document("apiKeys")
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun getSyncedApiKeys(userId: String): Result<ApiKeySyncProfile?> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/apiKeys"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val snap = db.collection("users").document(docId)
                .collection("preferences").document("apiKeys")
                .get()
                .await()
            val profile = if (snap.exists()) {
                snap.toObject(
                    ApiKeySyncProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeSyncedApiKeys(userId: String): Flow<ApiKeySyncProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val docId = resolveDocIdForObserver(userId)
        val path = "users/$docId/preferences/apiKeys"
        emitAll(
            db.collection("users").document(docId)
                .collection("preferences").document("apiKeys")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            ApiKeySyncProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun deleteSyncedApiKeys(userId: String): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/preferences/apiKeys"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            db.collection("users").document(docId)
                .collection("preferences").document("apiKeys")
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val docId = resolveDocIdForObserver(userId)
        val path = "users/$docId/conversations"
        emitAll(
            db.collection("users").document(docId).collection("conversations")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createConversation(
        userId: String,
        title: String,
        modelName: String
    ): Result<String> {
        val docId = resolveUserDocId(userId)
        var path = "users/$docId/conversations"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docRef = db.collection("users").document(docId).collection("conversations").document()
            path = docRef.path
            val safeTitle = title.trim().ifEmpty { "New Conversation" }.take(140)
            val safeModel = modelName.trim().ifEmpty { ModelCatalog.DEFAULT_TEXT_MODEL }.take(100)
            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "modelName" to safeModel,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun renameConversation(
        userId: String,
        conversationId: String,
        newTitle: String
    ): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val safeTitle = newTitle.trim().take(140)
            require(safeTitle.isNotEmpty()) { "Conversation title cannot be empty" }
            db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
                .update(
                    mapOf(
                        "title" to safeTitle,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(userId: String, conversationId: String): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val convRef = db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
            val messages = convRef.collection("messages").get().await()
            for (chunk in messages.documents.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            convRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllConversations(userId: String): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/conversations"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val convs = db.collection("users").document(docId).collection("conversations").get().await()
            for (conv in convs.documents) {
                deleteConversation(uid, conv.id).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> = flow {
        require(userId.isNotBlank() && conversationId.isNotBlank()) {
            "User ID and conversation ID must not be blank"
        }
        val docId = resolveDocIdForObserver(userId)
        val path = "users/$docId/conversations/$conversationId/messages"
        emitAll(
            db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
                .collection("messages")
                .orderBy("timestamp", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMessage(
        userId: String,
        conversationId: String,
        role: MessageRole,
        content: String,
        modelName: String,
        hasImage: Boolean = false,
        imageUri: String = "",
        sourceMode: String = "text"
    ): Result<String> {
        val docId = resolveUserDocId(userId)
        var path = "users/$docId/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val convRef = db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            path = msgRef.path

            val safeContent = content.take(32000)
            val safeModel = modelName.trim().ifEmpty { ModelCatalog.DEFAULT_TEXT_MODEL }.take(100)
            // Photos and videos are stored strictly on-device and never synced to cloud Firestore.
            val cleanSourceMode = sourceMode.trim().ifBlank { "text" }.take(24)

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "conversationId" to conversationId,
                "role" to role.wireValue,
                "content" to safeContent,
                "modelName" to safeModel,
                "hasImage" to false,
                "sourceMode" to cleanSourceMode,
                "timestamp" to FieldValue.serverTimestamp()
            )
            msgRef.set(payload).await()
            convRef.update(
                mapOf(
                    "modelName" to safeModel,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun getRecentMessages(
        userId: String,
        conversationId: String,
        limit: Long = 10L
    ): List<ChatMessage> {
        if (userId.isBlank() || conversationId.isBlank()) return emptyList()
        return try {
            val uid = requireUserId()
            if (uid != userId) return emptyList()
            val docId = resolveUserDocId(uid)
            val snap = db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
                .collection("messages")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 30L))
                .get()
                .await()
            snap.toObjects(
                ChatMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).reversed()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun deleteMessage(
        userId: String,
        conversationId: String,
        messageId: String
    ): Result<Unit> {
        val docId = resolveUserDocId(userId)
        val path = "users/$docId/conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            db.collection("users").document(docId)
                .collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        private const val PREFS_USER_DOC_MAP = "myra_user_doc_map"
        private val PREFERENCE_DOC_IDS = listOf("voice", "permissions", "apiKeys")
    }
}
