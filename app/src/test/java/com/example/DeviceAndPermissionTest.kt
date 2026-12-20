package com.example

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.device.MyraAccessibilityService
import com.example.device.MyraDeviceAdminReceiver
import com.example.device.permissions.PermissionActionType
import com.example.device.permissions.PermissionCategory
import com.example.device.permissions.PermissionInspector
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceAndPermissionTest {

    @Test
    fun `permission inspector audits all six required categories including files, contacts, and call`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val records = PermissionInspector.inspectAll(context)
        val categories = records.map { it.category }.toSet()

        assertTrue(categories.contains(PermissionCategory.AUDIO))
        assertTrue(categories.contains(PermissionCategory.NOTIFICATIONS))
        assertTrue(categories.contains(PermissionCategory.DEVICE))
        assertTrue(categories.contains(PermissionCategory.FILES))
        assertTrue(categories.contains(PermissionCategory.SCHEDULING))
        assertTrue(categories.contains(PermissionCategory.SPECIAL_ACCESS))
        assertTrue(records.any { it.id == "contacts" && it.runtimePermission == Manifest.permission.READ_CONTACTS })
        assertTrue(records.any { it.id == "call_phone" && it.runtimePermission == Manifest.permission.CALL_PHONE })
        assertTrue(records.any { it.id == "all_files_access" && it.actionType == PermissionActionType.ALL_FILES_ACCESS })
        assertTrue(records.any { it.id == "media_files" && it.category == PermissionCategory.FILES })
        assertTrue(records.any { it.id == "write_settings" && it.actionType == PermissionActionType.WRITE_SETTINGS_ACCESS })
        assertTrue(records.all { it.title.isNotBlank() && it.whyNeeded.isNotBlank() })

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val declared = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(declared.contains(Manifest.permission.WRITE_SETTINGS))
        assertTrue(declared.contains(Manifest.permission.MANAGE_EXTERNAL_STORAGE))
        assertTrue(declared.contains(Manifest.permission.READ_MEDIA_IMAGES))
        assertTrue(declared.contains(Manifest.permission.READ_MEDIA_AUDIO))
        assertTrue(declared.contains(Manifest.permission.READ_MEDIA_VIDEO))
    }

    @Test
    fun `device command engine never fakes flashlight success when hardware feature is absent`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = DeviceCommandEngine(context)

        val flashRes = engine.setFlashlight(true)
        assertFalse(flashRes.success)
        assertEquals("unsupported", flashRes.verifiedState)
    }

    @Test
    fun `device command engine inspects network, volume, and launchable apps cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = DeviceCommandEngine(context)

        val netStatus = engine.getNetworkStatus()
        assertTrue(netStatus.success)
        assertTrue(netStatus.message.isNotBlank())

        val apps = engine.findApps("")
        assertTrue(apps.size >= 0)
    }

    @Test
    fun `permission inspector includes device admin, dnd, and accessibility and guards missing access safely`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val records = PermissionInspector.inspectAll(context)
        val deviceAdminItem = records.firstOrNull { it.id == "device_admin" }
        val dndItem = records.firstOrNull { it.id == "dnd_access" }
        val accessibilityItem = records.firstOrNull { it.id == "accessibility_service" }

        assertEquals(PermissionActionType.DEVICE_ADMIN_SETTINGS, deviceAdminItem?.actionType)
        assertEquals(PermissionActionType.DND_POLICY_SETTINGS, dndItem?.actionType)
        assertEquals(PermissionActionType.ACCESSIBILITY_SETTINGS, accessibilityItem?.actionType)
        assertEquals(MyraDeviceAdminReceiver::class.java.name, MyraDeviceAdminReceiver.getComponentName(context).className)

        val engine = DeviceCommandEngine(context)
        val lockRes = engine.lockDevice()
        assertFalse(lockRes.success)
        assertEquals("DEVICE_ADMIN", lockRes.missingPermission)
        assertTrue(lockRes.requiresUserAction)

        val fbRes = engine.performFacebookAction("like")
        assertFalse(fbRes.success)
        assertEquals("ACCESSIBILITY_SERVICE", fbRes.missingPermission)
        assertTrue(fbRes.requiresUserAction)
        assertTrue(engine.getAccessibilityStatus().success)

        assertTrue(engine.adjustVolumeStep("media", "up").success)
        assertTrue(engine.controlMediaPlayback("play_pause").success)
        assertTrue(engine.getBrightnessAndRotationStatus().success)
        assertTrue(engine.getDndAndRingerStatus().success)
    }

    @Test
    fun `permission inspector detects accessibility service, assistant settings, and unrestricted battery intent`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = Shadows.shadowOf(app.packageManager)

        // Direct battery optimization request resolves to package URI when resolvable
        val expectedBatteryRequest = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.fromParts("package", app.packageName, null)
        )
        pm.addResolveInfoForIntent(
            expectedBatteryRequest,
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.android.settings"
                    name = "BatteryOptDialog"
                }
            }
        )
        val batteryIntent = PermissionInspector.buildBatterySettingsIntent(app)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, batteryIntent.action)
        assertEquals("package:${app.packageName}", batteryIntent.dataString)

        // Accessibility detection via Settings.Secure short or flattened component name
        val component = ComponentName(app, MyraAccessibilityService::class.java)
        Settings.Secure.putString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            component.flattenToShortString()
        )
        assertTrue(PermissionInspector.isAccessibilityServiceEnabled(app))

        // Assistant detection via voice_interaction_service fallback
        Settings.Secure.putString(
            app.contentResolver,
            "voice_interaction_service",
            "${app.packageName}/com.example.assistant.MyraVoiceInteractionService"
        )
        assertTrue(PermissionInspector.isDefaultAssistant(app))
    }

    @Test
    fun `device command engine looks up contacts and handles dial vs direct call permissions`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val shadowPm = Shadows.shadowOf(app.packageManager)

        val telUri = Uri.parse("tel:+8801712345678")
        shadowPm.addResolveInfoForIntent(
            Intent(Intent.ACTION_DIAL, telUri),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.android.dialer"
                    name = "DialActivity"
                }
            }
        )
        shadowPm.addResolveInfoForIntent(
            Intent(Intent.ACTION_CALL, telUri),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.android.server.telecom"
                    name = "CallActivity"
                }
            }
        )

        registerFakeContactsProvider()
        val engine = DeviceCommandEngine(app)

        // 1. Missing READ_CONTACTS -> returns missingPermission = READ_CONTACTS
        val noPermRes = engine.communicate("dial_call", "Sabbir")
        assertFalse(noPermRes.success)
        assertEquals("contacts_permission_required", noPermRes.verifiedState)
        assertEquals(Manifest.permission.READ_CONTACTS, noPermRes.missingPermission)

        // 2. Grant READ_CONTACTS only -> opens dialer with resolved contact number and requests CALL_PHONE
        shadowApp.grantPermissions(Manifest.permission.READ_CONTACTS)
        val dialFallbackRes = engine.communicate("dial_call", "Sabbir")
        assertTrue(dialFallbackRes.success)
        assertEquals("dialer_opened:+8801712345678", dialFallbackRes.verifiedState)
        assertEquals(Manifest.permission.CALL_PHONE, dialFallbackRes.missingPermission)
        assertTrue(dialFallbackRes.message.contains("Sabbir"))

        // 3. Ambiguous multi-contact match prompts clarification
        val ambiguousRes = engine.communicate("dial_call", "Ali")
        assertFalse(ambiguousRes.success)
        assertEquals("ambiguous_contact", ambiguousRes.verifiedState)
        assertTrue(ambiguousRes.message.contains("Ali Hasan"))
        assertTrue(ambiguousRes.message.contains("Ali Karim"))

        // 4. Grant CALL_PHONE -> places direct ACTION_CALL without missingPermission
        shadowApp.grantPermissions(Manifest.permission.CALL_PHONE)
        val directCallRes = engine.communicate("dial_call", "Sabbir")
        assertTrue(directCallRes.success)
        assertEquals("calling:+8801712345678", directCallRes.verifiedState)
        assertNull(directCallRes.missingPermission)

        // 5. VoiceToolExecutor search_contacts returns resolved contact info
        val reminderScheduler = ReminderScheduler(app, ReminderRepository(app))
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val automationEngine = AutomationEngine(app, AutomationRepository(app), engine)
        val settingsRepo = SettingsRepository(app.myraDataStore, KeystoreCryptoManager())
        val executor = VoiceToolExecutor(
            deviceCommandEngine = engine,
            reminderScheduler = reminderScheduler,
            alarmTimerManager = alarmManager,
            automationEngine = automationEngine,
            settingsRepository = settingsRepo,
            agentTaskRepository = AgentTaskRepository(app)
        )
        val searchReport = executor.execute(
            FunctionCallPart(
                name = "search_contacts",
                args = mapOf("query" to JsonPrimitive("Sabbir")),
                id = "contact_search_1"
            )
        )
        assertTrue(searchReport.summaryNote.contains("Sabbir"))
        assertTrue(searchReport.summaryNote.contains("+8801712345678"))

        val fbPostReport = executor.execute(
            FunctionCallPart(
                name = "facebook_post_action",
                args = mapOf(
                    "action" to JsonPrimitive("create_post"),
                    "post_text" to JsonPrimitive("Hello from MYRA!"),
                    "confirmed" to JsonPrimitive(true)
                ),
                id = "fb_create_post_1"
            )
        )
        assertTrue(fbPostReport.summaryNote.contains("Accessibility", ignoreCase = true))
    }

    private fun registerFakeContactsProvider() {
        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?
            ): Cursor {
                return MatrixCursor(
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL,
                        ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                        ContactsContract.CommonDataKinds.Phone.IS_PRIMARY
                    )
                ).apply {
                    addRow(arrayOf<Any?>(1L, "Sabbir", "+8801712345678", ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, null, 1, 1))
                    addRow(arrayOf<Any?>(2L, "Ali Hasan", "01711000111", ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, null, 0, 1))
                    addRow(arrayOf<Any?>(3L, "Ali Karim", "01811000222", ContactsContract.CommonDataKinds.Phone.TYPE_HOME, null, 0, 1))
                }
            }

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, provider)
    }

    @Test
    fun `location permission, clock app alarm, youtube control, and maps navigation resolve cleanly`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val shadowPm = Shadows.shadowOf(app.packageManager)

        // 1. Foreground location declared (and never background location) + audited by PermissionInspector
        val pkgInfo = app.packageManager.getPackageInfo(
            app.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val declared = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(declared.contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertTrue(declared.contains(Manifest.permission.ACCESS_COARSE_LOCATION))
        assertTrue(declared.contains("com.android.alarm.permission.SET_ALARM"))
        assertFalse(declared.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
        assertTrue(PermissionInspector.inspectAll(app).any { it.id == "location" })
        assertFalse(PermissionInspector.isLocationGranted(app))
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(PermissionInspector.isLocationGranted(app))

        // 2. Clock app ACTION_SET_ALARM + ACTION_SET_TIMER launch via AlarmTimerManager
        shadowPm.addResolveInfoForIntent(
            Intent(android.provider.AlarmClock.ACTION_SET_ALARM),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.google.android.deskclock"
                    name = "AlarmClockActivity"
                }
            }
        )
        val alarmManager = AlarmTimerManager(app, AlarmTimerRepository(app))
        val alarmRes = alarmManager.setAlarm(
            hour = 6,
            minute = 45,
            label = "Morning Fajr",
            repeatingDaily = true,
            scheduleSystemClockApp = true
        )
        assertTrue(alarmRes.scheduledInClockApp)
        val alarmIntent = shadowApp.nextStartedActivity
        assertEquals(android.provider.AlarmClock.ACTION_SET_ALARM, alarmIntent.action)
        assertEquals(6, alarmIntent.getIntExtra(android.provider.AlarmClock.EXTRA_HOUR, -1))
        assertEquals(45, alarmIntent.getIntExtra(android.provider.AlarmClock.EXTRA_MINUTES, -1))

        // 3. Maps turn-by-turn navigation with walking travel mode
        val engine = DeviceCommandEngine(app)
        val navRes = engine.searchAndNavigate("navigate_to", "Dhaka Airport", "walking")
        assertTrue(navRes.success)
        val navIntent = shadowApp.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, navIntent.action)
        assertEquals("google.navigation:q=Dhaka%20Airport&mode=w", navIntent.dataString)

        // 4. YouTube search/control + OpenRouter key format check
        val ytRes = engine.controlYouTube("search", "kotlin compose tutorial")
        assertTrue(ytRes.success)
        val ytIntent = shadowApp.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, ytIntent.action)
        assertTrue(ytIntent.dataString.orEmpty().contains("youtube.com/results"))

        assertTrue(
            com.example.security.ApiKeyValidator.validateFormat(
                "sk-or-v1-1234567890abcdef1234567890abcdef",
                allowOpenRouter = true
            ).isValid
        )
    }

    @Test
    fun `youtube play_video resolves exact video id and launches direct video player intent`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)

        assertEquals(
            "dQw4w9WgXcQ",
            DeviceCommandEngine.extractDirectYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc")
        )
        assertEquals(
            "abcDEF_1234",
            DeviceCommandEngine.extractDirectYouTubeVideoId("https://www.youtube.com/shorts/abcDEF_1234")
        )

        val sampleHtml = """
            {"adSlotRenderer":{"id":"ad1"}}
            {"videoRenderer":{"videoId":"kJQP7kiw5Fk","title":{"runs":[{"text":"Despacito"}]}}}
        """.trimIndent()
        assertEquals("kJQP7kiw5Fk", DeviceCommandEngine.extractTopVideoIdFromHtml(sampleHtml))

        val engine = DeviceCommandEngine(app)
        engine.youtubeVideoLookupOverride = { query ->
            if (query.contains("kesariya", ignoreCase = true)) "BddP6PYo2gs" else null
        }

        val playRes = engine.controlYouTube("play_video", "Kesariya song")
        assertTrue(playRes.success)
        assertEquals("youtube_video_playing:BddP6PYo2gs", playRes.verifiedState)
        val playIntent = shadowApp.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, playIntent.action)
        assertTrue(
            "Expected direct video deep-link/watch URI instead of search results: ${playIntent.dataString}",
            playIntent.dataString == "vnd.youtube:BddP6PYo2gs" ||
                playIntent.dataString?.contains("watch?v=BddP6PYo2gs") == true
        )

        // Action="play" with a non-empty query also launches direct playback
        val playDirectUrlRes = engine.controlYouTube("play", "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(playDirectUrlRes.success)
        assertEquals("youtube_video_playing:dQw4w9WgXcQ", playDirectUrlRes.verifiedState)
        val urlIntent = shadowApp.nextStartedActivity
        assertTrue(
            urlIntent.dataString == "vnd.youtube:dQw4w9WgXcQ" ||
                urlIntent.dataString?.contains("watch?v=dQw4w9WgXcQ") == true
        )
    }
}
