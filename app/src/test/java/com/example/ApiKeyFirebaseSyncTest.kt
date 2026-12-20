package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiKeySyncProfile
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.KeyHealthStatus
import com.example.security.ApiKeyCloudSyncPhase
import com.example.security.ApiKeySyncUiStatus
import com.example.security.CloudApiKeyCipher
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApiKeyFirebaseSyncTest {

    private fun newSettingsRepository(name: String): SettingsRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dsFile = File(context.filesDir, "${name}_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { dsFile }
        )
        return SettingsRepository(dataStore, KeystoreCryptoManager())
    }

    @Test
    fun `cloud api key cipher encrypts and decrypts per user and project scope`() {
        val uid = "google_user_123"
        val scope = "ai-studio-android-myra-444d43d2-34b6-45dc-a2cb-ae52ad7e79c6"
        val geminiKey = "AIzaSyTestFakeCloudSyncKey0123456789"
        val openRouterKey = "sk-or-v1-fake-openrouter-key-9876543210"

        val enc1 = CloudApiKeyCipher.encryptForUser(geminiKey, uid, scope)
        val enc2 = CloudApiKeyCipher.encryptForUser(geminiKey, uid, scope)
        val encOr = CloudApiKeyCipher.encryptForUser(openRouterKey, uid, scope)

        assertTrue(enc1.startsWith("v1:"))
        assertTrue(enc1.length <= 2048)
        assertNotEquals(enc1, enc2)
        assertFalse(enc1.contains(geminiKey))
        assertFalse(encOr.contains(openRouterKey))

        assertEquals(geminiKey, CloudApiKeyCipher.decryptForUser(enc1, uid, scope))
        assertEquals(geminiKey, CloudApiKeyCipher.decryptForUser(enc2, uid, scope))
        assertEquals(openRouterKey, CloudApiKeyCipher.decryptForUser(encOr, uid, scope))
    }

    @Test
    fun `cloud api key cipher blocks cross user decryption and tampered payloads`() {
        val scope = "ai-studio-android-myra-444d43d2-34b6-45dc-a2cb-ae52ad7e79c6"
        val secretKey = "AIzaSyTestFakeCrossUserSecret99887766"
        val encrypted = CloudApiKeyCipher.encryptForUser(secretKey, "alice_uid", scope)

        assertEquals("", CloudApiKeyCipher.decryptForUser(encrypted, "bob_uid", scope))
        assertEquals("", CloudApiKeyCipher.decryptForUser(encrypted, "alice_uid", "other_project"))
        assertEquals("", CloudApiKeyCipher.decryptForUser("invalid-no-prefix", "alice_uid", scope))
        assertEquals("", CloudApiKeyCipher.decryptForUser(encrypted.dropLast(4) + "AAAA", "alice_uid", scope))
        assertEquals("", CloudApiKeyCipher.encryptForUser("   ", "alice_uid", scope))
    }

    @Test
    fun `api key sync profile safely resolves valid and unknown enum values`() {
        val valid = ApiKeySyncProfile(
            userId = "u1",
            textRoutingMode = ApiRoutingMode.CUSTOM_USER_KEY.name,
            voiceRoutingMode = ApiRoutingMode.FIREBASE_AI_LOGIC.name,
            textKeyStatus = KeyHealthStatus.VERIFIED.name,
            voiceKeyStatus = KeyHealthStatus.VALID_FORMAT.name
        )
        assertEquals(ApiRoutingMode.CUSTOM_USER_KEY, valid.resolvedTextRoutingMode())
        assertEquals(ApiRoutingMode.FIREBASE_AI_LOGIC, valid.resolvedVoiceRoutingMode())
        assertEquals(KeyHealthStatus.VERIFIED, valid.resolvedTextKeyStatus())
        assertEquals(KeyHealthStatus.VALID_FORMAT, valid.resolvedVoiceKeyStatus())

        val unknown = ApiKeySyncProfile(
            userId = "u1",
            textRoutingMode = "UNEXPECTED_MODE",
            voiceRoutingMode = "INVALID",
            textKeyStatus = "UNKNOWN",
            voiceKeyStatus = ""
        )
        assertEquals(ApiRoutingMode.FIREBASE_AI_LOGIC, unknown.resolvedTextRoutingMode())
        assertEquals(ApiRoutingMode.FIREBASE_AI_LOGIC, unknown.resolvedVoiceRoutingMode())
        assertEquals(KeyHealthStatus.NOT_CONFIGURED, unknown.resolvedTextKeyStatus())
        assertEquals(KeyHealthStatus.NOT_CONFIGURED, unknown.resolvedVoiceKeyStatus())
    }

    @Test
    fun `settings repository persists firebase sync preferences and timestamps`() = runBlocking {
        val repo = newSettingsRepository("api_sync_prefs")

        val initial = repo.settingsFlow.first()
        assertTrue(initial.apiKeyCloudSyncEnabled)
        assertEquals(0L, initial.lastApiKeySyncAtMillis)
        assertEquals(0L, initial.localApiKeyUpdatedAtMillis)

        repo.setApiKeyCloudSyncEnabled(false)
        repo.setRoutingModes(ApiRoutingMode.CUSTOM_USER_KEY, ApiRoutingMode.FIREBASE_AI_LOGIC)
        repo.markApiKeySynced(1_700_000_000_000L)

        val updated = repo.settingsFlow.first()
        assertFalse(updated.apiKeyCloudSyncEnabled)
        assertEquals(ApiRoutingMode.CUSTOM_USER_KEY, updated.textRoutingMode)
        assertEquals(ApiRoutingMode.FIREBASE_AI_LOGIC, updated.voiceRoutingMode)
        assertEquals(1_700_000_000_000L, updated.lastApiKeySyncAtMillis)
        assertTrue(updated.localApiKeyUpdatedAtMillis > 0L)

        repo.restoreSyncedApiKeys(
            plainTextKey = "",
            plainVoiceKey = "",
            textRoutingMode = ApiRoutingMode.FIREBASE_AI_LOGIC,
            voiceRoutingMode = ApiRoutingMode.FIREBASE_AI_LOGIC,
            textKeyStatus = KeyHealthStatus.NOT_CONFIGURED,
            voiceKeyStatus = KeyHealthStatus.NOT_CONFIGURED,
            syncEnabled = true,
            remoteUpdatedAtMillis = 1_700_000_100_000L,
            syncedAtMillis = 1_700_000_200_000L
        )

        val restored = repo.settingsFlow.first()
        assertTrue(restored.apiKeyCloudSyncEnabled)
        assertEquals(1_700_000_100_000L, restored.localApiKeyUpdatedAtMillis)
        assertEquals(1_700_000_200_000L, restored.lastApiKeySyncAtMillis)
        assertEquals(KeyHealthStatus.NOT_CONFIGURED, restored.textKeyStatus)
    }

    @Test
    fun `sync ui status defaults remain clean and non-blocking`() {
        val status = ApiKeySyncUiStatus()
        assertEquals(ApiKeyCloudSyncPhase.SYNCED, status.phase)
        assertFalse(status.hasCloudBackup)
        assertFalse(status.hasPendingLocalChanges)
        assertEquals(0L, status.lastSyncedAtMillis)
    }
}
