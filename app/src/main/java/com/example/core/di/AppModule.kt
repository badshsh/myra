/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.example.R
import com.example.alarms.AlarmTimerManager
import com.example.automation.AutomationEngine
import com.example.background.AnnouncementEngine
import com.example.brain.GeminiBrainEngine
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.NetworkMonitor
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.LocalPhoneMediaStore
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.gemini.GeminiLiveService
import com.example.gemini.GeminiTextService
import com.example.imagegen.ImageGeneratorRepository
import com.example.memory.MemoryManager
import com.example.personality.PersonalityModeManager
import com.example.personality.ResponseStyleProcessor
import com.example.reminders.ReminderScheduler
import com.example.security.ApiKeyCloudSyncManager
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.videogen.VideoGeneratorRepository
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.session.SmartVoiceSessionController
import com.example.web.WebSearchAndNewsRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideFirebaseAuth(): FirebaseAuth = Firebase.auth

    @Provides
    @Singleton
    fun provideFirebaseFirestore(
        @ApplicationContext context: Context
    ): FirebaseFirestore =
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

    @Provides
    @Singleton
    fun provideFirebaseStorage(): FirebaseStorage = Firebase.storage

    @Provides
    @Singleton
    fun provideDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.myraDataStore

    @Provides
    @Singleton
    fun provideKeystoreCryptoManager(): KeystoreCryptoManager = KeystoreCryptoManager()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideNetworkMonitor(
        @ApplicationContext context: Context
    ): NetworkMonitor = NetworkMonitor(context)

    @Provides
    @Singleton
    fun provideSettingsRepository(
        dataStore: DataStore<Preferences>,
        cryptoManager: KeystoreCryptoManager
    ): SettingsRepository = SettingsRepository(dataStore, cryptoManager)

    @Provides
    @Singleton
    fun provideFirestoreRepository(
        db: FirebaseFirestore,
        auth: FirebaseAuth
    ): FirestoreRepository = FirestoreRepository(db, auth)

    @Provides
    @Singleton
    fun provideApiKeyCloudSyncManager(
        @ApplicationContext context: Context,
        settingsRepository: SettingsRepository,
        firestoreRepository: FirestoreRepository,
        networkMonitor: NetworkMonitor,
        auth: FirebaseAuth
    ): ApiKeyCloudSyncManager = ApiKeyCloudSyncManager(
        projectScope = context.getString(R.string.firestore_database_id),
        settingsRepository = settingsRepository,
        firestoreRepository = firestoreRepository,
        networkMonitor = networkMonitor,
        auth = auth
    )

    @Provides
    @Singleton
    fun provideGeminiTextService(
        settingsRepository: SettingsRepository,
        okHttpClient: OkHttpClient,
        responseStyleProcessor: ResponseStyleProcessor,
        webSearchAndNewsRepository: WebSearchAndNewsRepository
    ): GeminiTextService = GeminiTextService(
        settingsRepository = settingsRepository,
        okHttpClient = okHttpClient,
        responseStyleProcessor = responseStyleProcessor,
        webSearchAndNewsRepository = webSearchAndNewsRepository
    )

    @Provides
    @Singleton
    fun provideUnifiedConversationCoordinator(
        firestoreRepository: FirestoreRepository,
        guestLocalChatRepository: GuestLocalChatRepository,
        localPhoneMediaStore: LocalPhoneMediaStore
    ): UnifiedConversationCoordinator = UnifiedConversationCoordinator(
        firestoreRepository = firestoreRepository,
        guestLocalChatRepository = guestLocalChatRepository,
        localPhoneMediaStore = localPhoneMediaStore
    )

    @Provides
    @Singleton
    fun provideVoiceToolExecutor(
        deviceCommandEngine: DeviceCommandEngine,
        reminderScheduler: ReminderScheduler,
        alarmTimerManager: AlarmTimerManager,
        automationEngine: AutomationEngine,
        settingsRepository: SettingsRepository,
        agentTaskRepository: AgentTaskRepository,
        personalityModeManager: PersonalityModeManager,
        webSearchAndNewsRepository: WebSearchAndNewsRepository,
        imageGeneratorRepository: ImageGeneratorRepository,
        videoGeneratorRepository: VideoGeneratorRepository,
        geminiTextService: GeminiTextService
    ): VoiceToolExecutor = VoiceToolExecutor(
        deviceCommandEngine = deviceCommandEngine,
        reminderScheduler = reminderScheduler,
        alarmTimerManager = alarmTimerManager,
        automationEngine = automationEngine,
        settingsRepository = settingsRepository,
        agentTaskRepository = agentTaskRepository,
        personalityModeManager = personalityModeManager,
        webSearchAndNewsRepository = webSearchAndNewsRepository,
        imageGeneratorRepository = imageGeneratorRepository,
        videoGeneratorRepository = videoGeneratorRepository,
        geminiTextService = geminiTextService
    )

    @Provides
    @Singleton
    fun provideGeminiLiveService(
        @ApplicationContext context: Context,
        voiceToolExecutor: VoiceToolExecutor,
        settingsRepository: SettingsRepository,
        automationEngine: AutomationEngine,
        memoryManager: MemoryManager,
        responseStyleProcessor: ResponseStyleProcessor,
        announcementEngine: AnnouncementEngine,
        smartVoiceSessionController: SmartVoiceSessionController,
        okHttpClient: OkHttpClient,
        unifiedConversationCoordinator: UnifiedConversationCoordinator,
        geminiBrainEngine: GeminiBrainEngine
    ): GeminiLiveService = GeminiLiveService(
        context = context,
        voiceToolExecutor = voiceToolExecutor,
        settingsRepository = settingsRepository,
        automationEngine = automationEngine,
        memoryManager = memoryManager,
        responseStyleProcessor = responseStyleProcessor,
        announcementEngine = announcementEngine,
        smartVoiceController = smartVoiceSessionController,
        okHttpClient = okHttpClient,
        unifiedConversationCoordinator = unifiedConversationCoordinator,
        geminiBrainEngine = geminiBrainEngine
    )
}
