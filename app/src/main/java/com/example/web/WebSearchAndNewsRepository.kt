package com.example.web

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class WebEndpointsConfig(
    val duckDuckGoHtmlBaseUrl: String = "https://html.duckduckgo.com/html/",
    val duckDuckGoInstantBaseUrl: String = "https://api.duckduckgo.com/",
    val googleNewsRssBaseUrl: String = "https://news.google.com",
    val wikipediaOpenSearchBaseUrl: String = "https://en.wikipedia.org/w/api.php"
)

data class WebResultItem(
    val title: String,
    val url: String,
    val snippet: String,
    val source: String = "",
    val publishedAt: String = ""
)

data class WebSearchReport(
    val success: Boolean,
    val query: String,
    val retrievedAt: String,
    val results: List<WebResultItem>,
    val summaryText: String,
    val errorMessage: String? = null
)

data class NewsArticleItem(
    val title: String,
    val source: String,
    val publishedAt: String,
    val url: String,
    val summary: String = ""
)

data class NewsDigestReport(
    val success: Boolean,
    val topic: String,
    val regionLabel: String,
    val retrievedAt: String,
    val articles: List<NewsArticleItem>,
    val summaryText: String,
    val errorMessage: String? = null
)

enum class LiveQueryKind {
    LATEST_NEWS,
    WEB_SEARCH
}

data class LiveQueryIntent(
    val kind: LiveQueryKind,
    val queryOrTopic: String
)

@Singleton
class WebSearchAndNewsRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    private var endpoints: WebEndpointsConfig = WebEndpointsConfig()

    private data class CachedSearchEntry(val timestampMs: Long, val report: WebSearchReport)
    private data class CachedNewsEntry(val timestampMs: Long, val report: NewsDigestReport)

    private val cacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, CachedSearchEntry>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSearchEntry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val newsCache = object : LinkedHashMap<String, CachedNewsEntry>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedNewsEntry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    internal constructor(
        okHttpClient: OkHttpClient,
        endpointsConfig: WebEndpointsConfig
    ) : this(okHttpClient) {
        this.endpoints = endpointsConfig
    }

    suspend fun searchWeb(
        query: String,
        languageHint: String = "auto",
        maxResults: Int = 6
    ): WebSearchReport = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().replace(Regex("\\s+"), " ")
        val nowLabel = currentDateTimeLabel()
        if (cleanQuery.isBlank()) {
            return@withContext WebSearchReport(
                success = false,
                query = "",
                retrievedAt = nowLabel,
                results = emptyList(),
                summaryText = "Please provide a search query to look up on the web.",
                errorMessage = "Empty query"
            )
        }

        val cappedLimit = maxResults.coerceIn(1, 10)
        val cacheKey = "${endpoints.duckDuckGoHtmlBaseUrl}|${cleanQuery.lowercase(Locale.ROOT)}|${languageHint.lowercase(Locale.ROOT)}|$cappedLimit"
        synchronized(cacheLock) {
            val cached = searchCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.timestampMs < CACHE_TTL_MS) {
                return@withContext cached.report
            }
        }

        try {
            val combined = coroutineScope {
                val ddgHtmlDeferred = async { runCatching { fetchDuckDuckGoHtml(cleanQuery, cappedLimit) }.getOrNull() }
                val instantDeferred = async { runCatching { fetchDuckDuckGoInstant(cleanQuery) }.getOrNull() }
                val newsDeferred = async {
                    runCatching {
                        val region = resolveNewsRegion(cleanQuery, languageHint)
                        fetchGoogleNewsRssSearch(cleanQuery, region, limit = 4).map {
                            WebResultItem(
                                title = it.title,
                                url = it.url,
                                snippet = it.summary.ifBlank { "${it.source} • ${it.publishedAt}".trim(' ', '•') },
                                source = it.source,
                                publishedAt = it.publishedAt
                            )
                        }
                    }.getOrNull()
                }
                val ddgItems = ddgHtmlDeferred.await().orEmpty()
                val instantItems = instantDeferred.await().orEmpty()
                val newsItems = newsDeferred.await().orEmpty()

                val merged = LinkedHashMap<String, WebResultItem>()
                fun addAllUnique(items: List<WebResultItem>) {
                    for (item in items) {
                        val key = item.title.lowercase(Locale.ROOT).trim()
                        if (key.isNotBlank() && !merged.containsKey(key)) {
                            merged[key] = item
                        }
                    }
                }
                addAllUnique(instantItems)
                addAllUnique(ddgItems)
                addAllUnique(newsItems)

                if (merged.isEmpty()) {
                    val wikiItems = runCatching { fetchWikipediaOpenSearch(cleanQuery, limit = 4) }.getOrNull().orEmpty()
                    addAllUnique(wikiItems)
                }
                merged.values.take(cappedLimit)
            }

            if (combined.isEmpty()) {
                return@withContext WebSearchReport(
                    success = false,
                    query = cleanQuery,
                    retrievedAt = nowLabel,
                    results = emptyList(),
                    summaryText = "No live web results were returned for '$cleanQuery' at $nowLabel. Check network connectivity or try rephrasing your query.",
                    errorMessage = "No search results returned"
                )
            }

            val summary = buildString {
                appendLine("Live web search results for '$cleanQuery' (Retrieved: $nowLabel):")
                combined.forEachIndexed { index, item ->
                    append("${index + 1}. ${item.title}")
                    if (item.source.isNotBlank()) append(" [${item.source}]")
                    if (item.publishedAt.isNotBlank()) append(" (${item.publishedAt})")
                    appendLine()
                    if (item.snippet.isNotBlank()) {
                        appendLine("   Summary: ${item.snippet}")
                    }
                    if (item.url.isNotBlank()) {
                        appendLine("   URL: ${item.url}")
                    }
                }
            }.trim()

            val report = WebSearchReport(
                success = true,
                query = cleanQuery,
                retrievedAt = nowLabel,
                results = combined,
                summaryText = summary
            )
            synchronized(cacheLock) {
                searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), report)
            }
            report
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Web search failed for '$cleanQuery'", e)
            WebSearchReport(
                success = false,
                query = cleanQuery,
                retrievedAt = nowLabel,
                results = emptyList(),
                summaryText = "Web search encountered an error (${e.localizedMessage ?: "network error"}).",
                errorMessage = e.localizedMessage
            )
        }
    }

    suspend fun fetchLatestNews(
        topic: String = "",
        languageOrRegion: String = "auto",
        maxItems: Int = 8
    ): NewsDigestReport = withContext(Dispatchers.IO) {
        val cleanTopic = normalizeNewsTopic(topic).replace(Regex("\\s+"), " ")
        val region = resolveNewsRegion(cleanTopic, languageOrRegion)
        val nowLabel = currentDateTimeLabel()
        val limit = maxItems.coerceIn(1, 12)
        val cacheKey = "${endpoints.googleNewsRssBaseUrl}|${cleanTopic.lowercase(Locale.ROOT)}|${region.ceid}|$limit"
        synchronized(cacheLock) {
            val cached = newsCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.timestampMs < CACHE_TTL_MS) {
                return@withContext cached.report
            }
        }

        try {
            val (primaryArticles, fallbackArticles) = coroutineScope {
                val primaryDeferred = async {
                    if (cleanTopic.isBlank()) {
                        fetchGoogleNewsTopHeadlines(region, limit)
                    } else {
                        fetchGoogleNewsRssSearch(cleanTopic, region, limit)
                    }
                }
                val usFallbackDeferred = if (region.ceid != "US:en") {
                    async {
                        val usRegion = NewsRegion("en-US", "US", "US:en", "Global / English")
                        runCatching {
                            if (cleanTopic.isBlank()) {
                                fetchGoogleNewsTopHeadlines(usRegion, limit)
                            } else {
                                fetchGoogleNewsRssSearch(cleanTopic, usRegion, limit)
                            }
                        }.getOrDefault(emptyList())
                    }
                } else {
                    null
                }
                val primary = primaryDeferred.await()
                val fallback = if (primary.size < 3 && usFallbackDeferred != null) {
                    usFallbackDeferred.await().take((limit - primary.size).coerceAtLeast(0))
                } else {
                    emptyList()
                }
                primary to fallback
            }

            val merged = LinkedHashMap<String, NewsArticleItem>()
            (primaryArticles + fallbackArticles).forEach { article ->
                val key = article.title.lowercase(Locale.ROOT).trim()
                if (key.isNotBlank() && !merged.containsKey(key)) {
                    merged[key] = article
                }
            }
            val finalArticles = merged.values.take(limit)

            if (finalArticles.isEmpty()) {
                return@withContext NewsDigestReport(
                    success = false,
                    topic = cleanTopic.ifBlank { "Top Headlines" },
                    regionLabel = region.label,
                    retrievedAt = nowLabel,
                    articles = emptyList(),
                    summaryText = "Could not retrieve updated news right now for '${cleanTopic.ifBlank { "top headlines" }}'. Please check your internet connection and try again.",
                    errorMessage = "Empty news feed"
                )
            }

            val topicDisplay = cleanTopic.ifBlank { "Top Headlines" }
            val digest = buildString {
                appendLine("Latest updated news for $topicDisplay (${region.label} • Retrieved: $nowLabel):")
                finalArticles.forEachIndexed { index, item ->
                    append("${index + 1}. ${item.title}")
                    if (item.source.isNotBlank()) append(" — ${item.source}")
                    if (item.publishedAt.isNotBlank()) append(" (${item.publishedAt})")
                    appendLine()
                    if (item.summary.isNotBlank() && !item.summary.equals(item.title, ignoreCase = true)) {
                        appendLine("   Details: ${item.summary}")
                    }
                }
            }.trim()

            val report = NewsDigestReport(
                success = true,
                topic = topicDisplay,
                regionLabel = region.label,
                retrievedAt = nowLabel,
                articles = finalArticles,
                summaryText = digest
            )
            synchronized(cacheLock) {
                newsCache[cacheKey] = CachedNewsEntry(System.currentTimeMillis(), report)
            }
            report
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Latest news fetch failed for topic='$topic'", e)
            NewsDigestReport(
                success = false,
                topic = cleanTopic.ifBlank { "Top Headlines" },
                regionLabel = region.label,
                retrievedAt = nowLabel,
                articles = emptyList(),
                summaryText = "Failed to load latest news (${e.localizedMessage ?: "network error"}).",
                errorMessage = e.localizedMessage
            )
        }
    }

    internal fun parseDuckDuckGoHtml(html: String, limit: Int): List<WebResultItem> {
        if (html.isBlank()) return emptyList()
        val items = mutableListOf<WebResultItem>()
        val anchorRegex = Regex(
            """<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val snippetRegex = Regex(
            """<(?:a|div|span)[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div|span)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        val anchors = anchorRegex.findAll(html).toList()
        for (i in anchors.indices) {
            if (items.size >= limit) break
            val match = anchors[i]
            val rawHref = decodeHtmlEntities(match.groupValues[1])
            val cleanUrl = extractDuckDuckGoTargetUrl(rawHref)
            val title = cleanHtmlText(match.groupValues[2])
            if (title.isBlank()) continue

            val nextStart = if (i + 1 < anchors.size) anchors[i + 1].range.first else html.length
            val blockSlice = html.substring(match.range.last + 1, nextStart.coerceAtMost(html.length))
            val snippet = snippetRegex.find(blockSlice)?.let { cleanHtmlText(it.groupValues[1]) }.orEmpty()

            val sourceHost = runCatching {
                android.net.Uri.parse(cleanUrl).host?.removePrefix("www.").orEmpty()
            }.getOrDefault("")

            items += WebResultItem(
                title = title,
                url = cleanUrl,
                snippet = snippet,
                source = sourceHost
            )
        }
        return items
    }

    internal fun parseGoogleNewsRss(xml: String, limit: Int): List<NewsArticleItem> {
        if (xml.isBlank()) return emptyList()
        val items = mutableListOf<NewsArticleItem>()
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var inItem = false
        var currentTag = ""
        var title = ""
        var link = ""
        var pubDate = ""
        var source = ""
        var description = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && items.size < limit) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.orEmpty().lowercase(Locale.ROOT)
                    if (currentTag == "item") {
                        inItem = true
                        title = ""
                        link = ""
                        pubDate = ""
                        source = ""
                        description = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inItem) {
                        val text = parser.text.orEmpty()
                        when (currentTag) {
                            "title" -> title += text
                            "link" -> link += text
                            "pubdate" -> pubDate += text
                            "source" -> source += text
                            "description" -> description += text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val endTag = parser.name.orEmpty().lowercase(Locale.ROOT)
                    if (endTag == "item" && inItem) {
                        inItem = false
                        val cleanTitle = cleanHtmlText(title)
                        if (cleanTitle.isNotBlank()) {
                            val cleanSource = cleanHtmlText(source).ifBlank {
                                cleanTitle.substringAfterLast(" - ", missingDelimiterValue = "").trim()
                            }
                            val strippedTitle = if (cleanSource.isNotBlank() && cleanTitle.endsWith(" - $cleanSource")) {
                                cleanTitle.removeSuffix(" - $cleanSource").trim()
                            } else {
                                cleanTitle
                            }
                            val cleanDesc = cleanHtmlText(description)
                                .removeSuffix(cleanSource)
                                .trim()
                            items += NewsArticleItem(
                                title = strippedTitle,
                                source = cleanSource,
                                publishedAt = formatRssTimestamp(pubDate.trim()),
                                url = link.trim(),
                                summary = if (cleanDesc.length > 20 && !cleanDesc.equals(strippedTitle, ignoreCase = true)) {
                                    cleanDesc.take(240)
                                } else {
                                    ""
                                }
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return items
    }

    private fun fetchDuckDuckGoHtml(query: String, limit: Int): List<WebResultItem> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val base = endpoints.duckDuckGoHtmlBaseUrl.trimEnd('/')
        val url = "$base/?q=$encoded"
        val html = executeGet(url) ?: return emptyList()
        return parseDuckDuckGoHtml(html, limit)
    }

    private fun fetchDuckDuckGoInstant(query: String): List<WebResultItem> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val base = endpoints.duckDuckGoInstantBaseUrl.trimEnd('/')
        val url = "$base/?q=$encoded&format=json&no_html=1&skip_disambig=1"
        val raw = executeGet(url) ?: return emptyList()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<WebResultItem>()
        val heading = obj.optString("Heading").trim()
        val abstractText = obj.optString("AbstractText").trim()
        val abstractUrl = obj.optString("AbstractURL").trim()
        val abstractSource = obj.optString("AbstractSource").trim()
        if (abstractText.isNotBlank()) {
            out += WebResultItem(
                title = heading.ifBlank { query },
                url = abstractUrl,
                snippet = abstractText,
                source = abstractSource.ifBlank { "DuckDuckGo" }
            )
        }
        val answer = obj.optString("Answer").trim()
        if (answer.isNotBlank()) {
            out += WebResultItem(
                title = "Direct Answer: $query",
                url = abstractUrl,
                snippet = answer,
                source = "Instant Answer"
            )
        }
        return out
    }

    private fun fetchWikipediaOpenSearch(query: String, limit: Int): List<WebResultItem> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = "${endpoints.wikipediaOpenSearchBaseUrl}?action=opensearch&search=$encoded&limit=$limit&namespace=0&format=json"
        val raw = executeGet(url) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        if (array.length() < 4) return emptyList()
        val titles = array.optJSONArray(1) ?: return emptyList()
        val snippets = array.optJSONArray(2)
        val urls = array.optJSONArray(3)
        val items = mutableListOf<WebResultItem>()
        for (i in 0 until titles.length()) {
            val title = titles.optString(i).trim()
            if (title.isBlank()) continue
            val snippet = snippets?.optString(i).orEmpty().trim()
            val link = urls?.optString(i).orEmpty().trim()
            items += WebResultItem(
                title = title,
                url = link,
                snippet = snippet,
                source = "Wikipedia"
            )
        }
        return items
    }

    private fun fetchGoogleNewsTopHeadlines(region: NewsRegion, limit: Int): List<NewsArticleItem> {
        val base = endpoints.googleNewsRssBaseUrl.trimEnd('/')
        val url = "$base/rss?hl=${region.hl}&gl=${region.gl}&ceid=${URLEncoder.encode(region.ceid, StandardCharsets.UTF_8.name())}"
        val xml = executeGet(url) ?: return emptyList()
        return parseGoogleNewsRss(xml, limit)
    }

    private fun fetchGoogleNewsRssSearch(topic: String, region: NewsRegion, limit: Int): List<NewsArticleItem> {
        val encodedTopic = URLEncoder.encode(topic, StandardCharsets.UTF_8.name())
        val base = endpoints.googleNewsRssBaseUrl.trimEnd('/')
        val url = "$base/rss/search?q=$encodedTopic&hl=${region.hl}&gl=${region.gl}&ceid=${URLEncoder.encode(region.ceid, StandardCharsets.UTF_8.name())}"
        val xml = executeGet(url) ?: return emptyList()
        return parseGoogleNewsRss(xml, limit)
    }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/rss+xml, application/xml, text/xml, application/json, text/html;q=0.9, */*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9,bn-BD;q=0.8,bn;q=0.7")
            .get()
            .build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTP ${response.code} from $url")
                null
            } else {
                response.body?.string()
            }
        }
    }

    private fun extractDuckDuckGoTargetUrl(rawHref: String): String {
        val decodedHref = decodeHtmlEntities(rawHref).trim()
        val normalized = when {
            decodedHref.startsWith("//") -> "https:$decodedHref"
            decodedHref.startsWith("/") -> "https://duckduckgo.com$decodedHref"
            else -> decodedHref
        }
        val uddgIndex = normalized.indexOf("uddg=")
        if (uddgIndex >= 0) {
            val encodedPart = normalized.substring(uddgIndex + 5).substringBefore('&')
            val decoded = runCatching { URLDecoder.decode(encodedPart, StandardCharsets.UTF_8.name()) }.getOrNull()
            if (!decoded.isNullOrBlank() && (decoded.startsWith("https://") || decoded.startsWith("http://"))) {
                return decoded
            }
        }
        return if (normalized.startsWith("https://") || normalized.startsWith("http://")) normalized else ""
    }

    private fun cleanHtmlText(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutTags = raw.replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(withoutTags)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decodeHtmlEntities(raw: String): String {
        var text = raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&#x27;", "'")
            .replace("&#x2F;", "/")
        val decimalEntityRegex = Regex("&#(\\d+);")
        text = decimalEntityRegex.replace(text) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) {
                String(Character.toChars(code))
            } else {
                ""
            }
        }
        return text
    }

    private fun formatRssTimestamp(raw: String): String {
        if (raw.isBlank()) return ""
        val inputFormats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, d MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in inputFormats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.ENGLISH).parse(raw)
            }.getOrNull()
            if (parsed != null) {
                return SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault()).format(parsed)
            }
        }
        return raw
    }

    private fun currentDateTimeLabel(): String =
        SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a z", Locale.getDefault()).format(Date())

    private fun normalizeNewsTopic(rawTopic: String): String {
        val cleaned = rawTopic.trim()
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in setOf(
                "", "top", "top news", "top headlines", "headlines", "latest",
                "latest news", "update", "update news", "updated news", "today",
                "today news", "today's news", "breaking", "breaking news",
                "ajker news", "ajker khobor", "khobor", "news", "general",
                "আজকের খবর", "নতুন খবর", "আপডেট খবর", "খবর"
            )
        ) {
            return ""
        }
        return cleaned
    }

    internal data class NewsRegion(
        val hl: String,
        val gl: String,
        val ceid: String,
        val label: String
    )

    internal fun resolveNewsRegion(queryOrTopic: String, languageHint: String): NewsRegion {
        val combined = "$queryOrTopic $languageHint".lowercase(Locale.ROOT)
        val hasBanglaScript = combined.any { it in '\u0980'..'\u09FF' }
        val wantsBangla = hasBanglaScript ||
            combined.contains("bangla") ||
            combined.contains("bengali") ||
            combined.contains("khobor") ||
            combined.contains("ajker")
        val wantsBangladesh = combined.contains("bangladesh") ||
            combined.contains("dhaka") ||
            combined.contains("bd")
        val wantsHindi = combined.contains("hindi")
        val wantsIndia = combined.contains("india")

        return when {
            wantsBangla -> NewsRegion("bn", "BD", "BD:bn", "Bangladesh (Bangla)")
            wantsBangladesh -> NewsRegion("en-BD", "BD", "BD:en", "Bangladesh (English)")
            wantsHindi -> NewsRegion("hi", "IN", "IN:hi", "India (Hindi)")
            wantsIndia -> NewsRegion("en-IN", "IN", "IN:en", "India (English)")
            else -> NewsRegion("en-US", "US", "US:en", "World (English)")
        }
    }

    companion object {
        private const val TAG = "WebSearchAndNewsRepo"
        private const val CACHE_TTL_MS = 90_000L
        private const val MAX_CACHE_ENTRIES = 24

        fun detectLiveQueryIntent(prompt: String): LiveQueryIntent? {
            val trimmed = prompt.trim()
            if (trimmed.isBlank()) return null
            val lower = trimmed.lowercase(Locale.ROOT)

            val newsKeywords = listOf(
                "latest news", "updated news", "update news", "breaking news", "today news",
                "today's news", "top news", "news headlines", "current news", "news update",
                "ajker news", "ajker khobor", "khobor ki", "notun khobor", "update khobor",
                "আজকের খবর", "নতুন খবর", "আপডেট নিউজ", "আপডেট খবর", "খবর বল"
            )
            if (newsKeywords.any { lower.contains(it) } ||
                (lower.contains("news") && (lower.contains("today") || lower.contains("latest") ||
                    lower.contains("update") || lower.contains("recent") || lower.contains("bangladesh") ||
                    lower.contains("world") || lower.contains("bolo") || lower.contains("daw") || lower.contains("tell")))
            ) {
                val cleanedTopic = trimmed
                    .replace(Regex("(?i)(tell me|give me|what is|what are|the|latest|updated|update|breaking|today's|today|top|current|ajker|bolo|daw|please)"), " ")
                    .replace(Regex("(?i)\\b(news|khobor|headlines)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                return LiveQueryIntent(LiveQueryKind.LATEST_NEWS, cleanedTopic)
            }

            val searchKeywords = listOf(
                "web search", "search the web", "search on web", "search online", "google search",
                "search google", "search on google", "google e search", "google koro", "search koro",
                "look up online", "ওয়েব সার্চ", "সার্চ কর", "গুগলে দেখ"
            )
            if (searchKeywords.any { lower.contains(it) }) {
                val cleanedQuery = trimmed
                    .replace(Regex("(?i)(web search|search the web|search on web|search online|google search|search google|search on google|google e search|google koro|search koro|look up online|for|koro|please)"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .ifBlank { trimmed }
                return LiveQueryIntent(LiveQueryKind.WEB_SEARCH, cleanedQuery)
            }

            val freshnessTriggers = listOf(
                "today's weather", "weather today", "weather in ", "score today", "match score",
                "live score", "current price", "stock price", "dollar rate", "exchange rate",
                "bitcoin price", "who won", "happening right now", "current prime minister",
                "current president", "2026"
            )
            if (freshnessTriggers.any { lower.contains(it) }) {
                return LiveQueryIntent(LiveQueryKind.WEB_SEARCH, trimmed)
            }
            return null
        }
    }
}
