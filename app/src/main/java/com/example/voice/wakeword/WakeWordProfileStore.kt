package com.example.voice.wakeword

import android.content.Context
import android.util.Log
import com.example.security.KeystoreCryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WakeWordProfileStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private val storageFile: File
        get() = File(context.filesDir, PROFILE_FILENAME)

    private val _profileFlow = MutableStateFlow<EnrolledSpeakerProfile?>(loadSync())
    val profileFlow: StateFlow<EnrolledSpeakerProfile?> = _profileFlow.asStateFlow()

    fun currentProfile(): EnrolledSpeakerProfile? = _profileFlow.value

    @Synchronized
    fun saveProfile(profile: EnrolledSpeakerProfile) {
        val json = serializeProfile(profile)
        val payload = runCatching {
            val encrypted = cryptoManager.encrypt(json)
            if (encrypted.isNotBlank()) "enc:$encrypted" else "raw:$json"
        }.getOrElse {
            Log.w(TAG, "Falling back to raw local profile storage", it)
            "raw:$json"
        }
        storageFile.writeText(payload, Charsets.UTF_8)
        _profileFlow.value = profile
    }

    @Synchronized
    fun clearProfile() {
        runCatching {
            if (storageFile.exists()) storageFile.delete()
        }
        _profileFlow.value = null
    }

    @Synchronized
    private fun loadSync(): EnrolledSpeakerProfile? {
        return runCatching {
            val file = storageFile
            if (!file.exists()) return null
            val raw = file.readText(Charsets.UTF_8)
            val jsonText = when {
                raw.startsWith("enc:") -> cryptoManager.decrypt(raw.removePrefix("enc:"))
                raw.startsWith("raw:") -> raw.removePrefix("raw:")
                else -> raw
            }
            if (jsonText.isBlank()) return null
            deserializeProfile(jsonText)
        }.onFailure {
            Log.w(TAG, "Unable to load wake-word voiceprint profile: ${it.message}")
        }.getOrNull()
    }

    companion object {
        private const val TAG = "WakeWordProfileStore"
        private const val PROFILE_FILENAME = "myra_wake_voiceprint.dat"

        internal fun serializeProfile(profile: EnrolledSpeakerProfile): String {
            return JSONObject().apply {
                put("version", profile.version)
                put("enrolledAtMillis", profile.enrolledAtMillis)
                put("medianPitchHz", profile.medianPitchHz.toDouble())
                put("calibratedThreshold", profile.calibratedThreshold.toDouble())
                put("speakerCentroid", floatArrayToJson(profile.speakerCentroid))
                put("myraEnvelope", floatArrayToJson(profile.myraEnvelope))
                put("heyMyraEnvelope", floatArrayToJson(profile.heyMyraEnvelope))
                put("myraSamples", samplesToJson(profile.myraSamples))
                put("heyMyraSamples", samplesToJson(profile.heyMyraSamples))
            }.toString()
        }

        internal fun deserializeProfile(jsonText: String): EnrolledSpeakerProfile {
            val obj = JSONObject(jsonText)
            return EnrolledSpeakerProfile(
                version = obj.optInt("version", 1),
                myraSamples = jsonToSamples(obj.optJSONArray("myraSamples"), WakePhraseType.MYRA),
                heyMyraSamples = jsonToSamples(obj.optJSONArray("heyMyraSamples"), WakePhraseType.HEY_MYRA),
                speakerCentroid = jsonToFloatArray(obj.optJSONArray("speakerCentroid")),
                myraEnvelope = jsonToFloatArray(obj.optJSONArray("myraEnvelope")),
                heyMyraEnvelope = jsonToFloatArray(obj.optJSONArray("heyMyraEnvelope")),
                medianPitchHz = obj.optDouble("medianPitchHz", 0.0).toFloat(),
                calibratedThreshold = obj.optDouble("calibratedThreshold", 0.78).toFloat(),
                enrolledAtMillis = obj.optLong("enrolledAtMillis", 0L)
            )
        }

        private fun samplesToJson(samples: List<VoicePrintSample>): JSONArray {
            val arr = JSONArray()
            samples.forEach { sample ->
                arr.put(
                    JSONObject().apply {
                        put("phraseType", sample.phraseType.name)
                        put("featureVector", floatArrayToJson(sample.featureVector))
                        put("envelope", floatArrayToJson(sample.envelope))
                        put("estimatedPitchHz", sample.estimatedPitchHz.toDouble())
                        put("durationMs", sample.durationMs)
                        put("rmsLevel", sample.rmsLevel.toDouble())
                        put("temporalTrajectory", floatArrayToJson(sample.temporalTrajectory))
                        put("temporalDeltas", floatArrayToJson(sample.temporalDeltas))
                        put("syllablePeakCount", sample.syllablePeakCount)
                        put("fineTrajectory", floatArrayToJson(sample.fineTrajectory))
                    }
                )
            }
            return arr
        }

        private fun jsonToSamples(arr: JSONArray?, fallbackType: WakePhraseType): List<VoicePrintSample> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val phraseType = WakePhraseType.entries.firstOrNull {
                        it.name == obj.optString("phraseType")
                    } ?: fallbackType
                    add(
                        VoicePrintSample(
                            phraseType = phraseType,
                            featureVector = jsonToFloatArray(obj.optJSONArray("featureVector")),
                            envelope = jsonToFloatArray(obj.optJSONArray("envelope")),
                            estimatedPitchHz = obj.optDouble("estimatedPitchHz", 0.0).toFloat(),
                            durationMs = obj.optInt("durationMs", 0),
                            rmsLevel = obj.optDouble("rmsLevel", 0.0).toFloat(),
                            temporalTrajectory = jsonToFloatArray(obj.optJSONArray("temporalTrajectory")),
                            temporalDeltas = jsonToFloatArray(obj.optJSONArray("temporalDeltas")),
                            syllablePeakCount = obj.optInt("syllablePeakCount", 0),
                            fineTrajectory = jsonToFloatArray(obj.optJSONArray("fineTrajectory"))
                        )
                    )
                }
            }
        }

        private fun floatArrayToJson(values: FloatArray): JSONArray {
            val arr = JSONArray()
            values.forEach { arr.put(it.toDouble()) }
            return arr
        }

        private fun jsonToFloatArray(arr: JSONArray?): FloatArray {
            if (arr == null) return FloatArray(0)
            return FloatArray(arr.length()) { idx -> arr.optDouble(idx, 0.0).toFloat() }
        }
    }
}
