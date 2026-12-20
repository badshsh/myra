package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.alarms.AlarmTimerManager
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationEngine
import com.example.automation.AutomationRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.myraDataStore
import com.example.device.DeviceCommandEngine
import com.example.domain.model.AppSettings
import com.example.firebase.requestGoogleIdTokenCredential
import com.example.gemini.VoiceToolRegistry
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.ResponseStyleProcessor
import com.example.reminders.ReminderRepository
import com.example.reminders.ReminderScheduler
import com.example.security.KeystoreCryptoManager
import com.example.tasks.AgentTaskRepository
import com.example.voice.commands.VoiceToolExecutor
import com.example.web.LiveQueryKind
import com.example.web.WebEndpointsConfig
import com.example.web.WebSearchAndNewsRepository
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.ai.type.FunctionCallPart
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebNewsAndAuthTest {

    private fun buildMockRepo(): WebSearchAndNewsRepository {
        val sampleDdgHtml = """
            <html><body>
              <div class="result results_links">
                <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fnews&amp;rut=123">Kotlin 2.4 Released &amp; Highlights</a>
                <a class="result__snippet">Official Kotlin 2.4 update brings faster K2 compilation and Android tooling improvements.</a>
              </div>
              <div class="result results_links">
                <a class="result__a" href="https://developer.android.com/jetpack">Android Jetpack Compose Updates</a>
                <a class="result__snippet">Compose 2026 release notes and Material 3 adaptive components.</a>
              </div>
            </body></html>
        """.trimIndent()

        val sampleRssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Top Stories - Google News</title>
                <item>
                  <title>Bangladesh Tech Startups Expand AI Infrastructure - The Daily Star</title>
                  <link>https://news.google.com/rss/articles/bd-tech-1</link>
                  <pubDate>Thu, 10 Dec 2026 08:30:00 GMT</pubDate>
                  <source url="https://thedailystar.net">The Daily Star</source>
                  <description>&lt;a href="https://thedailystar.net"&gt;Dhaka tech ecosystem grows rapidly in 2026 with new cloud hubs.&lt;/a&gt;</description>
                </item>
                <item>
                  <title>বাংলাদেশ ক্রিকেট দলের নতুন সিরিজ ঘোষণা - প্রথম আলো</title>
                  <link>https://news.google.com/rss/articles/bd-cricket-2</link>
                  <pubDate>Thu, 10 Dec 2026 07:15:00 GMT</pubDate>
                  <source url="https://prothomalo.com">প্রথম আলো</source>
                  <description>আগামী মাসে ঢাকায় অনুষ্ঠিত হবে আন্তর্জাতিক সিরিজ।</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val mockInterceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, body, mime) = when {
                url.contains("ddg-html") -> Triple(200, sampleDdgHtml, "text/html")
                url.contains("ddg-instant") -> Triple(200, """{"Heading":"","AbstractText":"","Answer":""}""", "application/json")
                url.contains("gnews") -> Triple(200, sampleRssXml, "application/rss+xml")
                else -> Triple(404, "", "text/plain")
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("OK")
                .body(body.toResponseBody(mime.toMediaType()))
                .build()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(mockInterceptor)
            .build()

        return WebSearchAndNewsRepository(
            okHttpClient = client,
            endpointsConfig = WebEndpointsConfig(
                duckDuckGoHtmlBaseUrl = "https://mock.local/ddg-html",
                duckDuckGoInstantBaseUrl = "https://mock.local/ddg-instant",
                googleNewsRssBaseUrl = "https://mock.local/gnews",
                wikipediaOpenSearchBaseUrl = "https://mock.local/wiki"
            )
        )
    }

    @Test
    fun `web search repository parses html, instant fallback, and live news rss cleanly`() = runBlocking {
        val repo = buildMockRepo()

        val searchReport = repo.searchWeb("Kotlin 2.4", languageHint = "English", maxResults = 5)
        assertTrue(searchReport.success)
        assertTrue(searchReport.results.isNotEmpty())
        assertEquals("https://kotlinlang.org/news", searchReport.results.first().url)
        assertTrue(searchReport.results.first().title.contains("Kotlin 2.4"))
        assertTrue(searchReport.summaryText.contains("Official Kotlin 2.4 update"))

        val newsReport = repo.fetchLatestNews(topic = "Bangladesh", languageOrRegion = "Bangla", maxItems = 5)
        assertTrue(newsReport.success)
        assertEquals(2, newsReport.articles.size)
        assertEquals("The Daily Star", newsReport.articles[0].source)
        assertEquals("Bangladesh Tech Startups Expand AI Infrastructure", newsReport.articles[0].title)
        assertEquals("প্রথম আলো", newsReport.articles[1].source)
        assertTrue(newsReport.summaryText.contains("The Daily Star"))
    }

    @Test
    fun `live query intent detector recognizes English, Bangla, and Banglish search and news queries`() {
        val news1 = WebSearchAndNewsRepository.detectLiveQueryIntent("Ajker updated news bolo")
        assertNotNull(news1)
        assertEquals(LiveQueryKind.LATEST_NEWS, news1!!.kind)

        val news2 = WebSearchAndNewsRepository.detectLiveQueryIntent("আজকের খবর বল")
        assertNotNull(news2)
        assertEquals(LiveQueryKind.LATEST_NEWS, news2!!.kind)

        val search1 = WebSearchAndNewsRepository.detectLiveQueryIntent("Web search koro Android 16 features")
        assertNotNull(search1)
        assertEquals(LiveQueryKind.WEB_SEARCH, search1!!.kind)
        assertTrue(search1.queryOrTopic.contains("Android 16"))

        val normalChat = WebSearchAndNewsRepository.detectLiveQueryIntent("Write a Kotlin coroutine example")
        assertNull(normalChat)
    }

    @Test
    fun `voice tool executor runs web_search, get_latest_news, and web_search navigation cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val engine = DeviceCommandEngine(app)
        val executor = VoiceToolExecutor(
            deviceCommandEngine = engine,
            reminderScheduler = ReminderScheduler(app, ReminderRepository(app)),
            alarmTimerManager = AlarmTimerManager(app, AlarmTimerRepository(app)),
            automationEngine = AutomationEngine(app, AutomationRepository(app), engine),
            settingsRepository = SettingsRepository(app.myraDataStore, KeystoreCryptoManager()),
            agentTaskRepository = AgentTaskRepository(app),
            webSearchAndNewsRepository = buildMockRepo()
        )

        assertEquals(99, VoiceToolRegistry.declarations.size)

        val webReport = executor.execute(
            FunctionCallPart(
                name = "web_search",
                args = mapOf("query" to JsonPrimitive("Kotlin 2.4")),
                id = "web_1"
            )
        )
        val webObj = webReport.responsePart.response
        assertEquals("true", webObj["success"]?.jsonPrimitive?.content)
        assertTrue((webObj["count"]?.jsonPrimitive?.intOrNull ?: 0) >= 2)
        assertTrue(webObj["results"]?.jsonArray?.isNotEmpty() == true)
        assertTrue(webReport.summaryNote.contains("live web results", ignoreCase = true))

        val newsReport = executor.execute(
            FunctionCallPart(
                name = "get_latest_news",
                args = mapOf(
                    "topic" to JsonPrimitive("Bangladesh"),
                    "language" to JsonPrimitive("Bangla")
                ),
                id = "news_1"
            )
        )
        val newsObj = newsReport.responsePart.response
        assertEquals("true", newsObj["success"]?.jsonPrimitive?.content)
        assertEquals(2, newsObj["count"]?.jsonPrimitive?.intOrNull)
        assertTrue(newsObj["summary"]?.jsonPrimitive?.content?.contains("Bangladesh Tech Startups") == true)

        val navWebReport = executor.execute(
            FunctionCallPart(
                name = "agent_search_and_navigate",
                args = mapOf(
                    "mode" to JsonPrimitive("web_search"),
                    "query" to JsonPrimitive("Jetpack Compose")
                ),
                id = "nav_web_1"
            )
        )
        assertEquals("true", navWebReport.responsePart.response["success"]?.jsonPrimitive?.content)
        assertTrue((navWebReport.responsePart.response["count"]?.jsonPrimitive?.intOrNull ?: 0) >= 1)
    }

    @Test
    fun `system instructions include current date and live web search and news tools`() {
        val processor = ResponseStyleProcessor(BehaviorController(BehaviorProfileRepository()))
        val textDirective = processor.buildTextChatSystemInstruction(
            settings = AppSettings(),
            userPrompt = "ajker news bolo",
            toolsEnabled = true
        )
        assertTrue(textDirective.contains("Current Local Date:"))
        assertTrue(textDirective.contains("web_search"))
        assertTrue(textDirective.contains("get_latest_news"))

        val voiceDirective = processor.buildLiveVoiceSystemInstruction(
            settings = AppSettings(),
            userName = "Sabbir"
        )
        assertTrue(voiceDirective.contains("Current Local Date:"))
        assertTrue(voiceDirective.contains("web_search"))
        assertTrue(voiceDirective.contains("get_latest_news"))
    }

    @Test
    fun `google credential helper falls back to GetGoogleIdOption when primary Sign-In with Google has no credential`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val seenOptions = mutableListOf<String>()

        val fakeCredentialManager = object : CredentialManager {
            override suspend fun getCredential(
                context: android.content.Context,
                request: GetCredentialRequest
            ): GetCredentialResponse {
                val option = request.credentialOptions.single()
                seenOptions += option::class.java.simpleName
                if (option is GetSignInWithGoogleOption) {
                    throw NoCredentialException("No SIWG button credential")
                }
                check(option is GetGoogleIdOption)
                val data = Bundle().apply {
                    putString("com.google.android.libraries.identity.googleid.BUNDLE_KEY_ID", "user@example.com")
                    putString("com.google.android.libraries.identity.googleid.BUNDLE_KEY_ID_TOKEN", "fake.jwt.token")
                }
                return GetCredentialResponse(CustomCredential(TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, data))
            }

            override suspend fun createCredential(
                context: android.content.Context,
                request: androidx.credentials.CreateCredentialRequest
            ): androidx.credentials.CreateCredentialResponse {
                throw UnsupportedOperationException()
            }

            override suspend fun clearCredentialState(
                request: androidx.credentials.ClearCredentialStateRequest
            ) = Unit

            override suspend fun prepareGetCredential(
                request: GetCredentialRequest
            ): androidx.credentials.PrepareGetCredentialResponse {
                throw UnsupportedOperationException()
            }

            override fun createSettingsPendingIntent(): android.app.PendingIntent {
                throw UnsupportedOperationException()
            }

            override fun createCredentialAsync(
                context: android.content.Context,
                request: androidx.credentials.CreateCredentialRequest,
                cancellationSignal: android.os.CancellationSignal?,
                executor: java.util.concurrent.Executor,
                callback: androidx.credentials.CredentialManagerCallback<androidx.credentials.CreateCredentialResponse, androidx.credentials.exceptions.CreateCredentialException>
            ) = Unit

            override fun getCredentialAsync(
                context: android.content.Context,
                request: GetCredentialRequest,
                cancellationSignal: android.os.CancellationSignal?,
                executor: java.util.concurrent.Executor,
                callback: androidx.credentials.CredentialManagerCallback<GetCredentialResponse, androidx.credentials.exceptions.GetCredentialException>
            ) = Unit

            override fun getCredentialAsync(
                context: android.content.Context,
                pendingGetCredentialHandle: androidx.credentials.PrepareGetCredentialResponse.PendingGetCredentialHandle,
                cancellationSignal: android.os.CancellationSignal?,
                executor: java.util.concurrent.Executor,
                callback: androidx.credentials.CredentialManagerCallback<GetCredentialResponse, androidx.credentials.exceptions.GetCredentialException>
            ) = Unit

            override fun prepareGetCredentialAsync(
                request: GetCredentialRequest,
                cancellationSignal: android.os.CancellationSignal?,
                executor: java.util.concurrent.Executor,
                callback: androidx.credentials.CredentialManagerCallback<androidx.credentials.PrepareGetCredentialResponse, androidx.credentials.exceptions.GetCredentialException>
            ) = Unit

            override fun clearCredentialStateAsync(
                request: androidx.credentials.ClearCredentialStateRequest,
                cancellationSignal: android.os.CancellationSignal?,
                executor: java.util.concurrent.Executor,
                callback: androidx.credentials.CredentialManagerCallback<Void?, androidx.credentials.exceptions.ClearCredentialException>
            ) = Unit
        }

        val cred = requestGoogleIdTokenCredential(
            activityContext = activity,
            credentialManager = fakeCredentialManager,
            clientId = "test-client-id.apps.googleusercontent.com"
        )
        assertEquals(listOf("GetSignInWithGoogleOption", "GetGoogleIdOption"), seenOptions)
        assertEquals("fake.jwt.token", cred.idToken)
    }
}
