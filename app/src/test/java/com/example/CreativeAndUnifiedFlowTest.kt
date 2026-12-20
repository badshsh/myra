package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.chat.ChatFlowEngine
import com.example.chat.ChatViewModel
import com.example.codingagent.AndroidAppCodingAgentService
import com.example.codingagent.AndroidProjectRepository
import com.example.codingagent.GeneratedAndroidProject
import com.example.codingagent.GeneratedAppFile
import com.example.codingagent.GeneratedScreenSpec
import com.example.conversation.UnifiedConversationCoordinator
import com.example.security.KeystoreCryptoManager
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.LocalPhoneMediaStore
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.imagegen.ImageGenAspectRatio
import com.example.imagegen.ImageGeneratorRepository
import com.example.media.ChatImageStorage
import com.example.videogen.VideoGeneratorRepository
import com.example.videogen.VideoMp4Encoder
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CreativeAndUnifiedFlowTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(app).isEmpty()) {
            FirebaseApp.initializeApp(
                app,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:test")
                    .setApiKey("test-api-key")
                    .setProjectId("myra-test-project")
                    .build()
            )
        }
    }

    @After
    fun tearDown() = runBlocking {
        GuestLocalChatRepository(app).clearAll()
        LocalPhoneMediaStore(app).clearAll()
    }

    @Test
    fun `guest local chat repository persists imageUri and sourceMode`() = runBlocking {
        val repo = GuestLocalChatRepository(app)
        repo.clearAll()

        val convId = repo.createConversation(title = "Photo & Voice Thread", modelName = ModelCatalog.DEFAULT_TEXT_MODEL)
        repo.addMessage(
            conversationId = convId,
            role = MessageRole.USER,
            content = "Look at this flower",
            modelName = ModelCatalog.DEFAULT_TEXT_MODEL,
            hasImage = true,
            imageUri = "file:///tmp/test_photo.jpg",
            sourceMode = "text"
        )
        repo.addMessage(
            conversationId = convId,
            role = MessageRole.MODEL,
            content = "Generated artwork ready",
            modelName = "gemini-nano-banana-2.1",
            hasImage = true,
            imageUri = "file:///tmp/gen_art.jpg",
            sourceMode = "image_gen"
        )

        val loaded = repo.observeMessages(convId).first()
        assertEquals(2, loaded.size)
        assertEquals("file:///tmp/test_photo.jpg", loaded[0].imageUri)
        assertEquals("text", loaded[0].sourceMode)
        assertTrue(loaded[0].hasImage)

        assertEquals("file:///tmp/gen_art.jpg", loaded[1].imageUri)
        assertEquals("image_gen", loaded[1].sourceMode)
        assertTrue(loaded[1].hasImage)
    }

    @Test
    fun `unified conversation coordinator syncs voice turns deduplicates and seeds context`() = runBlocking {
        val guestRepo = GuestLocalChatRepository(app)
        guestRepo.clearAll()
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)

        coordinator.bindUser(AppSettings.GUEST_UID)

        val firstConvId = coordinator.appendMessage(
            uid = AppSettings.GUEST_UID,
            role = MessageRole.USER,
            content = "Let us plan my morning study session",
            modelName = ModelCatalog.DEFAULT_TEXT_MODEL,
            sourceMode = "text"
        ).getOrThrow()

        val syncedConvId = coordinator.appendVoiceTurn(
            uid = AppSettings.GUEST_UID,
            userText = "Make it start at 8 AM",
            assistantText = "Done! Starting your focused session at 8 AM.",
            voiceModelName = ModelCatalog.DEFAULT_LIVE_MODEL
        ).getOrThrow()

        assertEquals(firstConvId, syncedConvId)

        // Duplicate flush with identical signature must not insert extra messages
        coordinator.appendVoiceTurn(
            uid = AppSettings.GUEST_UID,
            userText = "Make it start at 8 AM",
            assistantText = "Done! Starting your focused session at 8 AM.",
            voiceModelName = ModelCatalog.DEFAULT_LIVE_MODEL
        ).getOrThrow()

        val messages = guestRepo.observeMessages(firstConvId).first()
        assertEquals(3, messages.size)
        assertEquals("voice", messages[1].sourceMode)
        assertEquals("voice", messages[2].sourceMode)

        val seedContext = coordinator.buildRecentVoiceSeedContext(AppSettings.GUEST_UID, maxMessages = 8)
        assertTrue(seedContext.contains("plan my morning study session"))
        assertTrue(seedContext.contains("Make it start at 8 AM"))
    }

    @Test
    fun `coding agent service parses structured json project cleanly`() {
        val service = AndroidAppCodingAgentService()
        val rawJson = """
            {
              "appName": "HabitPulse",
              "packageName": "com.example.habitpulse",
              "architectureSummary": "MVVM Compose Material 3 habit tracker with StateFlow.",
              "screens": [
                {
                  "name": "Today",
                  "headline": "Daily Habits",
                  "subtitle": "Stay consistent one step at a time",
                  "primaryActionLabel": "Add Habit",
                  "components": ["Streak Card", "Habit Checklist", "Weekly Progress Bar"]
                }
              ],
              "dependencies": ["androidx.compose.material3:material3"],
              "files": [
                {
                  "path": "/app/src/main/java/com/example/habitpulse/MainActivity.kt",
                  "language": "kotlin",
                  "content": "package com.example.habitpulse\nclass MainActivity"
                },
                {
                  "path": "settings.gradle.kts",
                  "language": "gradle",
                  "content": "rootProject.name = \"HabitPulse\""
                }
              ],
              "buildReadme": "Open in Android Studio and press Run."
            }
        """.trimIndent()

        val project = service.parseProjectJson(rawJson, "Build a habit tracker")
        assertEquals("HabitPulse", project.appName)
        assertEquals("com.example.habitpulse", project.packageName)
        assertEquals(1, project.screens.size)
        assertEquals("Today", project.screens.first().name)
        assertEquals(2, project.files.size)
        assertEquals("app/src/main/java/com/example/habitpulse/MainActivity.kt", project.files.first().path)
    }

    @Test
    fun `android project repository exports readable zip archive with generated files and readme`() = runBlocking {
        val guestRepo = GuestLocalChatRepository(app)
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)
        val projectRepo = AndroidProjectRepository(app, coordinator)

        val project = GeneratedAndroidProject(
            id = "proj_test_1",
            appName = "FocusTimer",
            packageName = "com.example.focustimer",
            prompt = "Build a Pomodoro focus timer",
            architectureSummary = "Single-activity Compose M3 timer app.",
            screens = listOf(
                GeneratedScreenSpec(
                    name = "Timer",
                    headline = "25:00 Focus",
                    subtitle = "Deep work block",
                    primaryActionLabel = "Start",
                    components = listOf("Timer Ring", "Session Counter")
                )
            ),
            dependencies = listOf("androidx.compose.material3:material3"),
            files = listOf(
                GeneratedAppFile(
                    path = "app/src/main/java/com/example/focustimer/MainActivity.kt",
                    language = "kotlin",
                    content = "package com.example.focustimer\nfun main() {}"
                ),
                GeneratedAppFile(
                    path = "settings.gradle.kts",
                    language = "gradle",
                    content = "rootProject.name = \"FocusTimer\""
                )
            ),
            buildReadme = "Sync Gradle and run on Android.",
            createdAtMillis = 1_700_000_000_000L
        )

        val zipFile = projectRepo.exportProjectZip(project).getOrThrow()
        assertTrue(zipFile.exists())
        ZipFile(zipFile).use { zip ->
            assertNotNull(zip.getEntry("app/src/main/java/com/example/focustimer/MainActivity.kt"))
            assertNotNull(zip.getEntry("settings.gradle.kts"))
            assertNotNull(zip.getEntry("README.md"))
        }
    }

    @Test
    fun `chat image storage saves and reloads bitmap from stored file uri`() = runBlocking {
        val storage = ChatImageStorage(app)
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }

        val savedUri = storage.saveChatBitmap(bmp, inGeneratedFolder = true)
        assertNotNull(savedUri)
        assertTrue(savedUri!!.startsWith("file://"))

        val reloaded = storage.loadBitmapFromStoredUri(savedUri)
        assertNotNull(reloaded)
        assertEquals(48, reloaded!!.width)
        assertEquals(48, reloaded.height)
    }

    @Test
    fun `model catalog exposes nano banana models and friendly labels`() {
        val ids = ModelCatalog.imageModels.map { it.id }
        assertTrue(ids.contains(ModelCatalog.DEFAULT_IMAGE_MODEL))
        assertTrue(ids.contains(ModelCatalog.FALLBACK_IMAGE_MODEL))
        assertTrue(ids.contains(ModelCatalog.PRO_IMAGE_MODEL))
        assertEquals("Nano Banana 2.1", ModelCatalog.displayLabelForModel(ModelCatalog.DEFAULT_IMAGE_MODEL))
        assertEquals("Nano Banana 2 Lite", ModelCatalog.displayLabelForModel(ModelCatalog.FALLBACK_IMAGE_MODEL))
        assertEquals("Nano Banana Pro", ModelCatalog.displayLabelForModel(ModelCatalog.PRO_IMAGE_MODEL))
    }

    @Test
    fun `image generator repository prioritizes preferred engine detects 429 and stages studio draft`() {
        val guestRepo = GuestLocalChatRepository(app)
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val imageRepo = ImageGeneratorRepository(
            context = app,
            chatImageStorage = ChatImageStorage(app),
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )

        val candidates = imageRepo.buildOrderedCandidateModels(ModelCatalog.PRO_IMAGE_MODEL)
        assertEquals(ModelCatalog.PRO_IMAGE_MODEL, candidates.first())
        assertTrue(candidates.contains(ModelCatalog.DEFAULT_IMAGE_MODEL))
        assertTrue(candidates.contains(ModelCatalog.FALLBACK_IMAGE_MODEL))

        assertTrue(imageRepo.isRateLimitError(IllegalStateException("HTTP 429 Too Many Requests")))
        assertTrue(imageRepo.isRateLimitError(IllegalStateException("RESOURCE_EXHAUSTED: quota exceeded")))
        assertFalse(imageRepo.isRateLimitError(IllegalStateException("HTTP 403 invalid API key")))

        imageRepo.stageLaunchDraft("Neon Dhaka skyline", "file:///tmp/skyline.jpg")
        val draft = imageRepo.consumeLaunchDraft()
        assertNotNull(draft)
        assertEquals("Neon Dhaka skyline", draft!!.prompt)
        assertEquals("file:///tmp/skyline.jpg", draft.referenceImageUri)
        assertNull(imageRepo.consumeLaunchDraft())
    }

    @Test
    fun `chat flow engine parses structured workflow json cleanly`() {
        val engine = ChatFlowEngine()
        val rawJson = """
            {
              "intentSummary": "Design campaign poster and copy",
              "steps": ["Analyze Brand", "Draft Caption", "Render Visual"],
              "needsImageGeneration": true,
              "imagePrompt": "Modern emerald and gold tea festival poster with warm typography",
              "aspectRatio": "16:9",
              "responseDirective": "Present a catchy Bengali + English social post caption.",
              "followUpActions": ["Make shorter", "Translate to Bangla"]
            }
        """.trimIndent()

        val plan = engine.parsePlanJson(rawJson, "Create a tea festival poster")
        assertEquals("Design campaign poster and copy", plan.intentSummary)
        assertEquals(3, plan.steps.size)
        assertTrue(plan.needsImageGeneration)
        assertEquals(ImageGenAspectRatio.LANDSCAPE_16_9, plan.imageAspectRatio)
        assertTrue(plan.imagePrompt.contains("tea festival"))
        assertEquals(listOf("Make shorter", "Translate to Bangla"), plan.followUpActions)
    }

    @Test
    fun `banglish image prompt detection and visual prompt cleaning work accurately`() {
        val guestRepo = GuestLocalChatRepository(app)
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val imageRepo = ImageGeneratorRepository(
            context = app,
            chatImageStorage = ChatImageStorage(app),
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )

        assertTrue(ChatViewModel.looksLikeImageGenerationPrompt("cat image generator koro"))
        assertTrue(ChatViewModel.looksLikeImageGenerationPrompt("cat image banao"))
        assertTrue(ChatViewModel.looksLikeImageGenerationPrompt("sunset photo banao"))
        assertTrue(ChatViewModel.looksLikeImageGenerationPrompt("একটা বিড়ালের ছবি দাও"))
        assertFalse(ChatViewModel.looksLikeImageGenerationPrompt("What is the weather in Dhaka?"))

        assertEquals("cat", imageRepo.cleanVisualPrompt("cat image generator koro"))
        assertEquals("cat", imageRepo.cleanVisualPrompt("cat image banao"))
        assertEquals("neon dragon", imageRepo.cleanVisualPrompt("generate an image of neon dragon"))
        assertEquals("sunset", imageRepo.cleanVisualPrompt("sunset photo dao"))
        assertEquals("image banao", imageRepo.cleanVisualPrompt("image banao"))

        assertTrue(
            imageRepo.isBillingOrQuotaZeroError(
                IllegalStateException("Quota exceeded for metric: generate_content_free_tier, limit: 0")
            )
        )
        assertTrue(
            imageRepo.isRateLimitError(
                IllegalStateException("Quota exceeded for metric: requests, limit: 0")
            )
        )
        assertEquals(
            "MYRA Free Art (Flux)",
            ModelCatalog.displayLabelForModel(ModelCatalog.FREE_FLUX_IMAGE_MODEL)
        )
        assertEquals(
            "MYRA Community Art",
            ModelCatalog.displayLabelForModel(ModelCatalog.FREE_HORDE_IMAGE_MODEL)
        )
    }

    @Test
    fun `video encoder computes 16-pixel aligned dimensions and smooth scene transitions`() {
        val encoder = VideoMp4Encoder()
        assertEquals(960 to 544, encoder.dimensionsForAspectRatio(ImageGenAspectRatio.LANDSCAPE_16_9))
        assertEquals(544 to 960, encoder.dimensionsForAspectRatio(ImageGenAspectRatio.PORTRAIT_9_16))
        assertEquals(800 to 608, encoder.dimensionsForAspectRatio(ImageGenAspectRatio.CLASSIC_4_3))
        assertEquals(720 to 720, encoder.dimensionsForAspectRatio(ImageGenAspectRatio.SQUARE_1_1))

        val early = encoder.computeFrameBlendState(frameIndex = 0, totalFrames = 144, sceneCount = 3)
        assertEquals(0, early.currentScene)
        assertEquals(0f, early.transitionAlpha, 0.001f)

        val crossfade = encoder.computeFrameBlendState(frameIndex = 46, totalFrames = 144, sceneCount = 3)
        assertEquals(0, crossfade.currentScene)
        assertEquals(1, crossfade.nextScene)
        assertTrue(crossfade.transitionAlpha > 0f)

        val finalFrame = encoder.computeFrameBlendState(frameIndex = 143, totalFrames = 144, sceneCount = 3)
        assertEquals(2, finalFrame.currentScene)
        assertEquals(0f, finalFrame.transitionAlpha, 0.001f)
    }

    @Test
    fun `video generator prompt cleaning scene parsing and model labels work accurately`() {
        val guestRepo = GuestLocalChatRepository(app)
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val storage = ChatImageStorage(app)
        val imageRepo = ImageGeneratorRepository(
            context = app,
            chatImageStorage = storage,
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )
        val videoRepo = VideoGeneratorRepository(
            context = app,
            chatImageStorage = storage,
            imageGeneratorRepository = imageRepo,
            videoMp4Encoder = VideoMp4Encoder(),
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )

        assertEquals("sunset ocean waves", videoRepo.cleanVideoPrompt("create a video of sunset ocean waves"))
        assertEquals("dhaka night", videoRepo.cleanVideoPrompt("dhaka night video banao"))
        assertEquals("flying car", videoRepo.cleanVideoPrompt("generate video of flying car"))

        val parsed = videoRepo.parseScenePromptsJson(
            """{"scenes": ["Scene A wide", "Scene B mid", "Scene C closeup"]}""",
            "fallback"
        )
        assertEquals(listOf("Scene A wide", "Scene B mid", "Scene C closeup"), parsed)

        val fallback = videoRepo.parseScenePromptsJson("invalid-json", "golden meadow")
        assertEquals(3, fallback.size)
        assertTrue(fallback[0].contains("golden meadow"))

        assertEquals("Google Veo 2", ModelCatalog.displayLabelForModel(ModelCatalog.VEO_VIDEO_MODEL))
        assertEquals("MYRA Motion Video AI", ModelCatalog.displayLabelForModel(ModelCatalog.FREE_AI_VIDEO_MODEL))
        assertEquals("MYRA Vision Edit", ModelCatalog.displayLabelForModel(ModelCatalog.FREE_VISION_EDIT_MODEL))
    }

    @Test
    fun `gemini style photo edit helpers and chat video or edit intent detection work cleanly`() {
        val guestRepo = GuestLocalChatRepository(app)
        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val imageRepo = ImageGeneratorRepository(
            context = app,
            chatImageStorage = ChatImageStorage(app),
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )

        assertEquals("change background to beach", imageRepo.cleanEditPrompt("edit this photo to change background to beach"))
        assertEquals("add sunglasses", imageRepo.cleanEditPrompt("this photo edit koro add sunglasses"))
        val wrapped = imageRepo.buildGeminiStyleEditPrompt("edit photo change sky to sunset")
        assertTrue(wrapped.contains("change sky to sunset"))
        assertTrue(wrapped.contains("Preserve the main subject"))

        val landscapeBmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
        val portraitBmp = Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888)
        val squareBmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        assertEquals(ImageGenAspectRatio.LANDSCAPE_16_9, imageRepo.detectAspectRatio(landscapeBmp))
        assertEquals(ImageGenAspectRatio.PORTRAIT_9_16, imageRepo.detectAspectRatio(portraitBmp))
        assertEquals(ImageGenAspectRatio.SQUARE_1_1, imageRepo.detectAspectRatio(squareBmp))

        assertTrue(ChatViewModel.looksLikeVideoGenerationPrompt("sunset ocean video banao"))
        assertTrue(ChatViewModel.looksLikeVideoGenerationPrompt("generate a video of dragon flying"))
        assertFalse(ChatViewModel.looksLikeVideoGenerationPrompt("explain photosynthesis"))

        assertTrue(ChatViewModel.looksLikePhotoEditPrompt("change background to paris"))
        assertTrue(ChatViewModel.looksLikePhotoEditPrompt("make it anime style"))
        assertTrue(ChatViewModel.looksLikePhotoEditPrompt("এই ছবিটা এডিট কর"))
        assertFalse(ChatViewModel.looksLikePhotoEditPrompt("what is inside this photo?"))
    }

    @Test
    fun `local phone media store keeps signed-in photos and videos on device only and expands partial video scenes`() = runBlocking {
        val guestRepo = GuestLocalChatRepository(app)
        val phoneMediaStore = LocalPhoneMediaStore(app)
        guestRepo.clearAll()
        phoneMediaStore.clearAll()

        val firestoreRepo = FirestoreRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
        val coordinator = UnifiedConversationCoordinator(firestoreRepo, guestRepo, phoneMediaStore)
        val signedInUid = "signed_in_user_phone_only"
        val convId = "conv_media_local_1"
        coordinator.bindUser(signedInUid)
        coordinator.setActiveConversation(convId, "Local Media Thread")

        val photoConvId = coordinator.appendMessage(
            uid = signedInUid,
            role = MessageRole.MODEL,
            content = "Generated local photo",
            modelName = ModelCatalog.DEFAULT_IMAGE_MODEL,
            hasImage = true,
            imageUri = "file:///storage/local_photo.jpg",
            sourceMode = "image_gen"
        ).getOrThrow()

        val videoConvId = coordinator.appendMessage(
            uid = signedInUid,
            role = MessageRole.MODEL,
            content = "Generated local video",
            modelName = ModelCatalog.FREE_AI_VIDEO_MODEL,
            hasImage = false,
            imageUri = "file:///storage/local_video.mp4",
            sourceMode = "video_gen"
        ).getOrThrow()

        assertEquals(convId, photoConvId)
        assertEquals(convId, videoConvId)

        val storedMedia = phoneMediaStore.observeMessages(signedInUid, convId).first()
        assertEquals(2, storedMedia.size)
        assertEquals("file:///storage/local_photo.jpg", storedMedia[0].imageUri)
        assertTrue(storedMedia[0].hasImage)
        assertEquals("file:///storage/local_video.mp4", storedMedia[1].imageUri)
        assertEquals("video_gen", storedMedia[1].sourceMode)
        assertTrue(guestRepo.observeMessages(convId).first().isEmpty())

        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val storage = ChatImageStorage(app)
        val imageRepo = ImageGeneratorRepository(
            context = app,
            chatImageStorage = storage,
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )
        val videoRepo = VideoGeneratorRepository(
            context = app,
            chatImageStorage = storage,
            imageGeneratorRepository = imageRepo,
            videoMp4Encoder = VideoMp4Encoder(),
            unifiedConversationCoordinator = coordinator,
            settingsRepository = settingsRepo,
            okHttpClient = OkHttpClient()
        )
        val singleFrame = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val expanded = videoRepo.expandToThreeScenesIfPartial(listOf(singleFrame))
        assertEquals(3, expanded.size)
    }
}
