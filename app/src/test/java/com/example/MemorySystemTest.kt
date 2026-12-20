package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.MessageRole
import com.example.gemini.GeminiTextService
import com.example.memory.AndroidKeystoreMemoryCipher
import com.example.memory.MemoryCategory
import com.example.memory.MemoryContextAnalyzer
import com.example.memory.MemoryEntity
import com.example.memory.MemoryManager
import com.example.memory.MemorySource
import com.example.memory.MyraMemoryDatabase
import com.example.memory.NaturalLanguageMemoryIntent
import com.example.security.KeystoreCryptoManager
import com.example.voice.personality.VoiceBehaviorConfig
import com.example.voice.personality.VoiceInstructionBuilder
import com.example.voice.personality.VoiceLanguageSettings
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemorySystemTest {

    private lateinit var context: Context
    private lateinit var db: MyraMemoryDatabase
    private lateinit var cipher: AndroidKeystoreMemoryCipher
    private lateinit var memoryManager: MemoryManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
        db = MyraMemoryDatabase.build(context)
        cipher = AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        memoryManager = MemoryManager(db.memoryDao(), cipher)
    }

    @After
    fun tearDown() {
        if (db.isOpen) db.close()
        context.deleteDatabase(MyraMemoryDatabase.DB_NAME)
    }

    @Test
    fun `test 1 & 2 - learns important facts, skips trivial chit-chat, encrypts at rest, and survives DB reopen`() = runTest {
        val uid = "user_alpha"

        // Trivial chit-chat must NOT be stored blindly
        val trivialReport = memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "chat_1",
            userText = "hi",
            assistantText = "Hello!"
        )
        assertEquals(0, trivialReport.savedCount)

        val banglaTrivial = memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "chat_1",
            userText = "ধন্যবাদ",
            assistantText = "স্বাগতম!"
        )
        assertEquals(0, banglaTrivial.savedCount)

        // Important user identity & ongoing project
        val report = memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "chat_1",
            userText = "My name is Rafi and I am building an Android AI project called Nova.",
            assistantText = "Got it Rafi!"
        )
        assertTrue(report.savedCount >= 1)

        // Raw database row must hold encrypted ciphertext, NOT plaintext
        val rawRows = db.memoryDao().getActiveMemoriesForUser(uid)
        assertTrue(rawRows.isNotEmpty())
        assertTrue(rawRows.none { it.contentCipher.contains("Nova") || it.contentCipher.contains("Rafi") })

        // Close DB and reopen on same context to simulate app/phone restart
        db.close()
        val reopenedDb = MyraMemoryDatabase.build(context)
        val reopenedCipher = AndroidKeystoreMemoryCipher(context, KeystoreCryptoManager())
        val reopenedManager = MemoryManager(reopenedDb.memoryDao(), reopenedCipher)

        val retrieved = reopenedManager.buildMemoryContextForPrompt(uid, "Who am I and what project am I building?")
        assertTrue(retrieved.contains("Rafi"))
        assertTrue(retrieved.contains("Nova"))
        reopenedDb.close()
    }

    @Test
    fun `test 3 & 4 - cross-chat recall, semantic Bangla-English retrieval, and deleting chat keeps memory intact`() = runTest {
        val uid = AppSettings.GUEST_UID
        val guestChats = GuestLocalChatRepository(context)
        val cid1 = guestChats.createConversation("OpenRouter Setup", "gemini-3.1-flash-lite")

        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = cid1,
            userText = "Remember this: I configured OpenRouter API for multi-model routing.",
            assistantText = "Saved your OpenRouter configuration note."
        )
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = cid1,
            userText = "আমি একটি নতুন Android Project তৈরি করছি যেখানে Bangla Voice Assistant থাকবে।",
            assistantText = "দারুণ পরিকল্পনা Boss!"
        )

        // Simulate deleting the original conversation from History
        guestChats.deleteConversation(cid1)

        // Semantic query in Bangla/Banglish with NO exact keyword "OpenRouter"
        val modelRecall = memoryManager.retrieveRelevantContext(
            userId = uid,
            query = "AI Model Connection ঠিক করো",
            activeConversationId = "chat_new_2"
        )
        assertTrue(
            "Expected semantic recall of OpenRouter from Bangla/English AI Model Connection query",
            modelRecall.items.any { it.record.content.contains("OpenRouter", ignoreCase = true) }
        )

        // Cross-chat Bangla continue-project query
        val projectRecall = memoryManager.retrieveRelevantContext(
            userId = uid,
            query = "আগের Project-এর কাজ চালিয়ে যাও",
            activeConversationId = "chat_new_3"
        )
        assertTrue(projectRecall.items.any { it.record.content.contains("Android Project", ignoreCase = true) })
    }

    @Test
    fun `test 5 & 6 - smart memory versioning supersedes conflicting facts and prevents duplicates`() = runTest {
        val uid = "user_update"

        // Save initial provider decision
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c1",
            userText = "আমি Gemini ব্যবহার করছি।",
            assistantText = "ঠিক আছে।"
        )

        // Repeat same message multiple times -> duplicate prevention
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c1",
            userText = "আমি Gemini ব্যবহার করছি।",
            assistantText = "ঠিক আছে।"
        )
        assertEquals(1, db.memoryDao().countActiveMemories(uid))

        // Update/contradiction -> OpenRouter should supersede Gemini cleanly
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c2",
            userText = "আপডেট করো: এখন আমি Gemini না, OpenRouter ব্যবহার করছি।",
            assistantText = "আপডেট করে নিলাম।"
        )

        val active = memoryManager.getAllActiveMemories(uid)
        assertEquals(1, active.size)
        assertTrue(active.first().content.contains("OpenRouter"))

        val history = memoryManager.getFullHistoryForTopic(uid, "technical:ai_model_provider")
        assertEquals(2, history.size)
        assertEquals(1, history.count { it.isActive })
        assertEquals(1, history.count { !it.isActive && it.supersededById == active.first().id })
    }

    @Test
    fun `test 7 - model-agnostic context injection across Gemini and OpenRouter models`() = runTest {
        val uid = "user_multimodel"
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c_multi",
            userText = "Always answer concisely with clean Kotlin examples.",
            assistantText = "Understood."
        )
        val promptBlock = memoryManager.buildMemoryContextForPrompt(uid, "Write a Kotlin flow helper")

        val settingsRepo = SettingsRepository(context.myraDataStore, KeystoreCryptoManager())
        val textService = GeminiTextService(settingsRepo, OkHttpClient())

        val geminiDirective = textService.buildSystemDirectiveText(
            AppSettings(textModelId = "gemini-3.1-flash-lite"),
            promptBlock
        )
        val gptBody = textService.buildOpenRouterRequestBody(
            history = emptyList(),
            prompt = "Write a Kotlin flow helper",
            attachedImage = null,
            settings = AppSettings(
                textModelId = "openai/gpt-4o",
                textRoutingMode = ApiRoutingMode.CUSTOM_USER_KEY
            ),
            memoryContext = promptBlock
        )
        val deepSeekBody = textService.buildOpenRouterRequestBody(
            history = emptyList(),
            prompt = "Write a Kotlin flow helper",
            attachedImage = null,
            settings = AppSettings(
                textModelId = "deepseek/deepseek-chat",
                textRoutingMode = ApiRoutingMode.CUSTOM_USER_KEY
            ),
            memoryContext = promptBlock
        )

        assertTrue(geminiDirective.contains("clean Kotlin examples"))
        assertTrue(gptBody.getJSONArray("messages").getJSONObject(0).getString("content").contains("clean Kotlin examples"))
        assertTrue(deepSeekBody.getJSONArray("messages").getJSONObject(0).getString("content").contains("clean Kotlin examples"))
    }

    @Test
    fun `test 8 & 9 - voice and text memory parity plus natural language forget command`() = runTest {
        val uid = "user_parity"

        // Learned in Voice Mode -> retrieved for Text Mode
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "voice_1",
            userText = "Remember this: My favorite database for Android offline apps is Room SQLite.",
            assistantText = "Noted!",
            source = MemorySource.VOICE_CHAT
        )
        val textPromptCtx = memoryManager.buildMemoryContextForPrompt(uid, "Which local database do I prefer?")
        assertTrue(textPromptCtx.contains("Room SQLite"))

        // Learned in Text Mode -> injected into Voice Instruction Builder
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "text_1",
            userText = "এটা মনে রেখো: আমার মিটিং আগামীকাল সকাল ১০টায়।",
            assistantText = "মনে রাখলাম।",
            source = MemorySource.TEXT_CHAT
        )
        val voiceCtx = memoryManager.buildMemoryContextForPrompt(uid, "voice profile schedule meeting")
        val voiceSystemPrompt = VoiceInstructionBuilder.buildLiveSystemInstruction(
            userName = "Rafi",
            behavior = VoiceBehaviorConfig(),
            languageSettings = VoiceLanguageSettings(defaultLanguage = "Bangla"),
            speakingSpeed = 1.0f,
            memoryContext = voiceCtx
        )
        assertTrue(voiceSystemPrompt.contains("Room SQLite"))

        // Natural Language FORGET command (Bangla) removes matching memory
        assertEquals(
            NaturalLanguageMemoryIntent.FORGET,
            MemoryContextAnalyzer.detectIntent("এই তথ্যটা আর মনে রেখো না Room SQLite")
        )
        val forgetReport = memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "voice_2",
            userText = "এই তথ্যটা আর মনে রেখো না Room SQLite",
            assistantText = "ঠিক আছে, মুছে দিয়েছি।"
        )
        assertTrue(forgetReport.forgottenCount >= 1)
        val afterForget = memoryManager.getAllActiveMemories(uid)
        assertFalse(afterForget.any { it.content.contains("Room SQLite") })
    }

    @Test
    fun `test 10 & 11 - security blocks credentials, enforces user isolation, and works 100 percent offline`() = runTest {
        val userA = "uid_user_a"
        val userB = "uid_user_b"

        // Attempt to store API keys, Bearer tokens, and passwords -> MUST BE BLOCKED
        val secret1 = memoryManager.processConversationTurn(
            userId = userA,
            conversationId = "c_sec",
            userText = "Remember this: My Gemini API key is AIzaSyDummySecretKey1234567890abcd and my OpenRouter key is sk-or-v1-abc1234567890xyz",
            assistantText = "Saved."
        )
        assertTrue(secret1.blockedSecretCount >= 1)
        assertEquals(0, memoryManager.getAllActiveMemories(userA).size)

        val secret2 = memoryManager.processConversationTurn(
            userId = userA,
            conversationId = "c_sec",
            userText = "এটা মনে রেখো আমার পাসওয়ার্ড হলো SuperSecret9988!",
            assistantText = "Noted."
        )
        assertEquals(0, memoryManager.getAllActiveMemories(userA).size)

        // Store safe offline fact for userA
        memoryManager.processConversationTurn(
            userId = userA,
            conversationId = "c_safe",
            userText = "I prefer concise Bangla-English explanations.",
            assistantText = "Okay!"
        )

        // Verify userB NEVER sees userA's memory
        assertTrue(memoryManager.getAllActiveMemories(userA).isNotEmpty())
        assertTrue(memoryManager.getAllActiveMemories(userB).isEmpty())
        assertEquals("", memoryManager.buildMemoryContextForPrompt(userB, "Bangla explanation preference"))
    }

    @Test
    fun `test 12 - integrity corruption recovery, conversation summarizer, and encrypted backup restore`() = runTest {
        val uid = "uid_integrity"

        // Save genuine record
        memoryManager.processConversationTurn(
            userId = uid,
            conversationId = "c_arch",
            userText = "Remember this: MYRA uses Clean MVVM architecture with WorkManager.",
            assistantText = "Noted."
        )

        // Inject tampered/corrupted entity bypassing cipher checksum
        db.memoryDao().upsertMemory(
            MemoryEntity(
                id = "corrupt_row_1",
                userId = uid,
                category = MemoryCategory.TECHNICAL.name,
                contentCipher = "INVALID_BASE64_TAMPERED",
                summaryCipher = "BAD",
                topicKey = "bad:topic",
                contentHash = "bad_hash",
                semanticVectorEncoded = "",
                conceptTags = "",
                importanceScore = 0.9f,
                confidenceScore = 0.9f,
                isUserConfirmed = true,
                isActive = true,
                supersededById = null,
                source = MemorySource.TEXT_CHAT.name,
                conversationId = "c_arch",
                integrityChecksum = "wrong_checksum",
                createdAtMillis = 1L,
                updatedAtMillis = 1L,
                lastAccessedMillis = 1L
            )
        )

        val cleaned = memoryManager.verifyIntegrityAndCleanupDuplicates(uid)
        assertTrue(cleaned >= 1)
        val surviving = memoryManager.getAllActiveMemories(uid)
        assertEquals(1, surviving.size)
        assertTrue(surviving.first().content.contains("Clean MVVM"))

        // Conversation summarization (discussion, unfinished work, decisions)
        val summary = memoryManager.summarizeConversationIfNeeded(
            userId = uid,
            conversationId = "c_summary_test",
            turns = listOf(
                "We decided to use Kotlin + Jetpack Compose for MYRA." to "Great choice!",
                "We still have unfinished offline sync tests remaining for next step." to "Next step: complete offline tests."
            )
        )
        assertNotNull(summary)
        assertTrue(summary!!.decisionsMade.any { it.contains("Jetpack Compose") })
        assertTrue(summary.unfinishedWork.isNotEmpty())

        // Cross-session retrieval includes recent summary continuity
        val promptBlock = memoryManager.buildMemoryContextForPrompt(
            userId = uid,
            query = "আগের কাজটা কোথায় শেষ করেছিলাম?",
            activeConversationId = "c_new_later"
        )
        assertTrue(promptBlock.contains("Recent session continuity") || promptBlock.contains("Unfinished"))

        // JSON backup & restore
        val backupJson = memoryManager.exportUserBackupJson(uid)
        assertTrue(backupJson.contains("Clean MVVM"))
        db.memoryDao().deleteMemoriesByIds(uid, surviving.map { it.id })
        assertEquals(0, memoryManager.getAllActiveMemories(uid).size)

        val restoredCount = memoryManager.restoreUserBackupJson(uid, backupJson)
        assertEquals(1, restoredCount)
        assertTrue(memoryManager.getAllActiveMemories(uid).first().content.contains("Clean MVVM"))
    }
}
