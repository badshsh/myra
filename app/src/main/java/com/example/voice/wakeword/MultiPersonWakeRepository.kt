/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.wakeword

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.security.KeystoreCryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@Singleton
class MultiPersonWakeRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    private val legacyProfileStore: WakeWordProfileStore
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val lock = Any()
    private val storageFile: File get() = File(context.filesDir, STORAGE_FILENAME)
    private val avatarDir: File get() = File(context.filesDir, "myra_speaker_avatars")

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<MultiPersonWakeStateSnapshot> = _state.asStateFlow()

    val wakeWords: List<BuiltInWakeWord> = MultiPersonWakeStateSnapshot.builtInWakeWords()
    val persons: List<SpeakerPersonProfile> get() = _state.value.persons

    fun hasAnyEnrolledPerson(): Boolean =
        _state.value.persons.any { it.isEligibleForMatching } ||
            legacyProfileStore.currentProfile()?.isComplete == true

    fun hasSecurityPin(): Boolean {
        val snap = _state.value
        return !snap.securityPinHashHex.isNullOrBlank() && !snap.securityPinSaltHex.isNullOrBlank()
    }

    fun setSecurityPin(pin: String): Result<Unit> {
        val clean = pin.trim()
        if (clean.length !in 4..8 || !clean.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException("PIN must be 4 to 8 digits."))
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
        val digest = sha256Hex("$salt:$clean")
        updateLocked {
            copy(
                securityPinSaltHex = salt,
                securityPinHashHex = digest
            )
        }
        return Result.success(Unit)
    }

    fun verifySecurityPin(pin: String): Boolean {
        val snap = _state.value
        val salt = snap.securityPinSaltHex ?: return false
        val expected = snap.securityPinHashHex ?: return false
        val actual = sha256Hex("$salt:${pin.trim()}")
        return constantTimeEquals(expected, actual)
    }

    fun clearSecurityPin() {
        updateLocked {
            copy(securityPinSaltHex = null, securityPinHashHex = null)
        }
    }

    fun setAllowUnknownSpeakerPrompt(enabled: Boolean) {
        updateLocked {
            copy(
                allowUnknownSpeakerPrompt = enabled,
                policyVersion = MultiPersonWakeStateSnapshot.CURRENT_POLICY_VERSION
            )
        }
    }

    // region Multi-Person Profile CRUD

    fun saveAvatarFromPickerUri(personId: String, sourceUri: Uri): String? {
        return runCatching {
            if (!avatarDir.exists()) avatarDir.mkdirs()
            val target = File(avatarDir, "avatar_${personId.take(16)}.jpg")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            target.absolutePath
        }.getOrNull()
    }

    fun createPersonProfile(
        name: String,
        samples: List<StoredVoiceSampleDto>,
        preferences: SpeakerVoicePreferences = SpeakerVoicePreferences(),
        avatarFilePath: String? = null,
        isOwner: Boolean = _state.value.persons.isEmpty(),
        firebaseUserId: String? = null
    ): Result<SpeakerPersonProfile> {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter the person's name."))
        }
        if (samples.isEmpty()) {
            return Result.failure(IllegalArgumentException("Record at least ${SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES} voice samples."))
        }

        val calibrated = calibrateSpeakerMetrics(samples)
        val now = System.currentTimeMillis()
        val person = SpeakerPersonProfile(
            personId = "person_${UUID.randomUUID().toString().take(10)}",
            name = cleanName,
            avatarFilePath = avatarFilePath,
            firebaseUserId = firebaseUserId,
            isOwner = isOwner,
            status = if (samples.size >= SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES) {
                VoiceProfileStatus.ACTIVE
            } else {
                VoiceProfileStatus.NEEDS_REENROLLMENT
            },
            samples = samples,
            speakerCentroid = calibrated.centroid.toList(),
            medianPitchHz = calibrated.medianPitchHz,
            calibratedThreshold = calibrated.threshold,
            recognitionAccuracyPercent = calibrated.accuracyPercent,
            preferences = preferences,
            createdAtMillis = now,
            updatedAtMillis = now
        )

        updateLocked {
            copy(persons = persons + person)
        }
        syncLegacyOwnerProjectionIfApplicable(person)
        return Result.success(person)
    }

    fun updatePersonProfile(
        personId: String,
        name: String? = null,
        avatarFilePath: String? = null,
        clearAvatar: Boolean = false,
        status: VoiceProfileStatus? = null,
        preferences: SpeakerVoicePreferences? = null,
        newSamples: List<StoredVoiceSampleDto>? = null
    ): Result<SpeakerPersonProfile> {
        val updatedPerson = synchronized(lock) {
            val current = _state.value
            val existing = current.persons.firstOrNull { it.personId == personId }
                ?: return Result.failure(IllegalArgumentException("Voice profile not found."))
            val cleanName = name?.trim()?.takeIf { it.isNotBlank() } ?: existing.name
            val resolvedSamples = newSamples ?: existing.samples
            val calibrated = if (newSamples != null && newSamples.isNotEmpty()) {
                calibrateSpeakerMetrics(newSamples)
            } else {
                null
            }
            val nextAvatar = when {
                clearAvatar -> {
                    existing.avatarFilePath?.let { runCatching { File(it).delete() } }
                    null
                }
                avatarFilePath != null -> {
                    if (existing.avatarFilePath != null && existing.avatarFilePath != avatarFilePath) {
                        runCatching { File(existing.avatarFilePath).delete() }
                    }
                    avatarFilePath
                }
                else -> existing.avatarFilePath
            }
            val next = existing.copy(
                name = cleanName,
                avatarFilePath = nextAvatar,
                status = status ?: if (newSamples != null && newSamples.size >= SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES) {
                    VoiceProfileStatus.ACTIVE
                } else {
                    existing.status
                },
                samples = resolvedSamples,
                speakerCentroid = calibrated?.centroid?.toList() ?: existing.speakerCentroid,
                medianPitchHz = calibrated?.medianPitchHz ?: existing.medianPitchHz,
                calibratedThreshold = calibrated?.threshold ?: existing.calibratedThreshold,
                recognitionAccuracyPercent = calibrated?.accuracyPercent ?: existing.recognitionAccuracyPercent,
                preferences = preferences ?: existing.preferences,
                updatedAtMillis = System.currentTimeMillis()
            )
            persistLocked(
                current.copy(persons = current.persons.map { if (it.personId == personId) next else it })
            )
            next
        }
        syncLegacyOwnerProjectionIfApplicable(updatedPerson)
        return Result.success(updatedPerson)
    }

    fun recordMatchedTimestamp(personId: String) {
        updateLocked {
            val now = System.currentTimeMillis()
            copy(
                persons = persons.map { p ->
                    if (p.personId == personId) p.copy(lastMatchedAtMillis = now) else p
                }
            )
        }
    }

    /**
     * Permanently deletes a person's voice profile, saved voiceprints, avatar file, and preferences.
     */
    fun deletePersonProfile(personId: String): Boolean {
        var deletedTarget: SpeakerPersonProfile? = null
        synchronized(lock) {
            val current = _state.value
            val target = current.persons.firstOrNull { it.personId == personId } ?: return false
            deletedTarget = target
            target.avatarFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
            val remaining = current.persons.filterNot { it.personId == personId }
            persistLocked(current.copy(persons = remaining))
        }
        val deleted = deletedTarget ?: return false
        if (deleted.isOwner && _state.value.persons.none { it.isOwner && it.isEnrolled }) {
            legacyProfileStore.clearProfile()
        }
        return true
    }

    // endregion

    private fun syncLegacyOwnerProjectionIfApplicable(person: SpeakerPersonProfile) {
        if (!person.isOwner || !person.isEnrolled) return
        val voiceSamples = person.samples.map { it.toVoicePrintSample() }
        val myraGroup = voiceSamples.filter { it.phraseType == WakePhraseType.MYRA }.ifEmpty {
            voiceSamples.take((voiceSamples.size + 1) / 2)
        }
        val heyGroup = voiceSamples.filter { it.phraseType == WakePhraseType.HEY_MYRA }.ifEmpty {
            voiceSamples.drop(myraGroup.size).ifEmpty { myraGroup }
        }
        if (myraGroup.size >= 5 && heyGroup.size >= 5) {
            val legacy = WakeWordSpeakerVerifier.buildEnrolledProfile(
                myraSamples = myraGroup.take(5),
                heyMyraSamples = heyGroup.take(5),
                enrolledAtMillis = person.createdAtMillis
            )
            legacyProfileStore.saveProfile(legacy)
        }
    }

    private fun updateLocked(transform: MultiPersonWakeStateSnapshot.() -> MultiPersonWakeStateSnapshot) {
        synchronized(lock) {
            val next = _state.value.transform()
            persistLocked(next)
        }
    }

    private fun persistLocked(snapshot: MultiPersonWakeStateSnapshot) {
        val rawJson = json.encodeToString(snapshot)
        val payload = runCatching {
            val encrypted = cryptoManager.encrypt(rawJson)
            if (encrypted.isNotBlank()) "enc:$encrypted" else "raw:$rawJson"
        }.getOrElse {
            Log.w(TAG, "Encrypted storage unavailable, using app-private file", it)
            "raw:$rawJson"
        }
        storageFile.writeText(payload, Charsets.UTF_8)
        _state.value = snapshot
    }

    private fun loadInitialState(): MultiPersonWakeStateSnapshot {
        val loadedRaw = runCatching {
            if (!storageFile.exists()) return@runCatching null
            val raw = storageFile.readText(Charsets.UTF_8)
            val decodedJson = when {
                raw.startsWith("enc:") -> cryptoManager.decrypt(raw.removePrefix("enc:"))
                raw.startsWith("raw:") -> raw.removePrefix("raw:")
                else -> raw
            }
            if (decodedJson.isBlank()) return@runCatching null
            json.decodeFromString<MultiPersonWakeStateSnapshot>(decodedJson)
        }.onFailure {
            Log.w(TAG, "Failed to read multi-person wake store: ${it.message}")
        }.getOrNull()

        var state = loadedRaw ?: MultiPersonWakeStateSnapshot(
            policyVersion = MultiPersonWakeStateSnapshot.CURRENT_POLICY_VERSION
        )
        var needsPersist = false

        if (loadedRaw != null && state.policyVersion < MultiPersonWakeStateSnapshot.CURRENT_POLICY_VERSION) {
            state = state.copy(
                allowUnknownSpeakerPrompt = false,
                autoEnrollUnknownSpeakers = false,
                policyVersion = MultiPersonWakeStateSnapshot.CURRENT_POLICY_VERSION
            )
            needsPersist = true
        }

        // Migrate any existing single-speaker voiceprint into Person 1 automatically once
        if (!state.legacyMigrated && state.persons.isEmpty()) {
            val legacy = legacyProfileStore.currentProfile()
            if (legacy != null && legacy.isComplete) {
                val combinedSamples = buildList {
                    legacy.myraSamples.forEach { s ->
                        add(StoredVoiceSampleDto.fromSample(s, wakePhraseText = "Myra", qualityScore = 0.90f))
                    }
                    legacy.heyMyraSamples.forEach { s ->
                        add(StoredVoiceSampleDto.fromSample(s, wakePhraseText = "Hey Myra", qualityScore = 0.90f))
                    }
                }
                val owner = SpeakerPersonProfile(
                    personId = "person_owner_primary",
                    name = "Owner",
                    isOwner = true,
                    status = VoiceProfileStatus.ACTIVE,
                    samples = combinedSamples,
                    speakerCentroid = legacy.speakerCentroid.toList(),
                    medianPitchHz = legacy.medianPitchHz,
                    calibratedThreshold = legacy.calibratedThreshold.coerceAtLeast(0.75f),
                    recognitionAccuracyPercent = 92,
                    createdAtMillis = legacy.enrolledAtMillis,
                    updatedAtMillis = System.currentTimeMillis()
                )
                state = state.copy(
                    persons = listOf(owner),
                    legacyMigrated = true
                )
                needsPersist = true
            }
        }
        if (needsPersist) {
            runCatching { persistLocked(state) }
        }
        return state
    }

    data class CalibratedMetrics(
        val centroid: FloatArray,
        val medianPitchHz: Float,
        val threshold: Float,
        val accuracyPercent: Int
    )

    companion object {
        private const val TAG = "MultiPersonWakeRepo"
        private const val STORAGE_FILENAME = "myra_multi_person_wake_profiles.dat"

        fun inferLanguageTag(phrase: String): String {
            val hasBn = phrase.any { it in '\u0980'..'\u09FF' }
            val hasEn = phrase.any { it in 'a'..'z' || it in 'A'..'Z' }
            return when {
                hasBn && hasEn -> "mixed"
                hasBn -> "bn"
                else -> "en"
            }
        }

        fun calibrateSpeakerMetrics(samples: List<StoredVoiceSampleDto>): CalibratedMetrics {
            val validVectors = samples.map { it.featureVector.toFloatArray() }.filter { it.isNotEmpty() }
            if (validVectors.isEmpty()) {
                return CalibratedMetrics(FloatArray(0), 0f, 0.72f, 0)
            }
            val dim = validVectors.first().size
            val sum = FloatArray(dim)
            validVectors.forEach { vec ->
                for (i in 0 until min(dim, vec.size)) {
                    sum[i] += vec[i]
                }
            }
            val centroid = normalizeL2(sum)

            val pitches = samples.mapNotNull { s -> s.estimatedPitchHz.takeIf { it in 70f..440f } }.sorted()
            val medianPitch = if (pitches.isNotEmpty()) pitches[pitches.size / 2] else 0f

            val sims = validVectors.indices.map { i ->
                val others = validVectors.filterIndexed { idx, _ -> idx != i }
                val looCentroid = if (others.isNotEmpty()) {
                    val acc = FloatArray(dim)
                    others.forEach { v ->
                        for (k in 0 until min(dim, v.size)) acc[k] += v[k]
                    }
                    normalizeL2(acc)
                } else {
                    centroid
                }
                WakeWordSpeakerVerifier.cosineSimilarity(validVectors[i], looCentroid)
            }
            val meanSim = sims.average().toFloat()
            val variance = sims.sumOf { ((it - meanSim) * (it - meanSim)).toDouble() } / max(1, sims.size)
            val std = sqrt(variance).toFloat()
            val threshold = (meanSim - max(0.06f, std * 2.0f)).coerceIn(0.75f, 0.88f)
            val accuracyPercent = (meanSim * 100f).toInt().coerceIn(55, 99)

            return CalibratedMetrics(
                centroid = centroid,
                medianPitchHz = medianPitch,
                threshold = threshold,
                accuracyPercent = accuracyPercent
            )
        }

        private fun normalizeL2(vec: FloatArray): FloatArray {
            var normSq = 0.0
            for (v in vec) normSq += v * v
            val inv = if (normSq > 1e-12) (1.0 / sqrt(normSq)).toFloat() else 0f
            return FloatArray(vec.size) { i -> vec[i] * inv }
        }

        private fun sha256Hex(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return bytes.toHex()
        }

        private fun ByteArray.toHex(): String = joinToString("") { b -> "%02x".format(b) }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            if (a.length != b.length) return false
            var diff = 0
            for (i in a.indices) {
                diff = diff or (a[i].code xor b[i].code)
            }
            return diff == 0
        }
    }
}
