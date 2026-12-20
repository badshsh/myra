/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.places

import android.net.Uri
import android.util.Log
import com.example.location.DeviceLocationSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

@Serializable
data class PlaceResultItem(
    val id: String,
    val name: String,
    val categoryLabel: String = "Place",
    val address: String = "",
    val area: String = "",
    val phone: String = "",
    val openingHours: String = "",
    val website: String = "",
    val imageUrl: String = "",
    val latitude: Double,
    val longitude: Double,
    val distanceKm: Double? = null
)

@Serializable
data class LocalPlacesBlock(
    val title: String,
    val query: String,
    val areaLabel: String = "",
    val centerLat: Double,
    val centerLng: Double,
    val zoomLevel: Int = 13,
    val userLat: Double? = null,
    val userLng: Double? = null,
    val retrievedAt: String = "",
    val places: List<PlaceResultItem> = emptyList()
)

data class LocalPlaceQueryIntent(
    val rawPrompt: String,
    val searchTerm: String,
    val locationHint: String,
    val useDeviceLocation: Boolean,
    val displayTitle: String
)

data class ParsedPlacesMessage(
    val bodyMarkdown: String,
    val placesBlock: LocalPlacesBlock?
)

@Singleton
class LocalPlacesRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    suspend fun searchPlaces(
        intent: LocalPlaceQueryIntent,
        userLocation: DeviceLocationSnapshot? = null,
        maxResults: Int = 8
    ): LocalPlacesBlock? = withContext(Dispatchers.IO) {
        try {
            val geocodedCenter = if (intent.locationHint.isNotBlank()) {
                geocodeArea(intent.locationHint)
            } else {
                null
            }

            val effectiveCenterLat = geocodedCenter?.first
                ?: userLocation?.latitude
            val effectiveCenterLng = geocodedCenter?.second
                ?: userLocation?.longitude

            val areaName = geocodedCenter?.third
                ?.takeIf { it.isNotBlank() }
                ?: intent.locationHint.ifBlank { userLocation?.cityOrArea.orEmpty() }

            val nominatimQuery = buildString {
                append(intent.searchTerm.ifBlank { "shop" })
                if (intent.locationHint.isNotBlank()) {
                    append(" ")
                    append(intent.locationHint)
                } else if (userLocation != null && userLocation.cityOrArea.isNotBlank()) {
                    append(" ")
                    append(userLocation.cityOrArea)
                }
            }.trim()

            val results = mutableListOf<PlaceResultItem>()
            val primary = fetchNominatimPlaces(
                query = nominatimQuery,
                centerLat = effectiveCenterLat,
                centerLng = effectiveCenterLng,
                userLocation = userLocation,
                limit = maxResults
            )
            results += primary

            // Fallback to English category synonyms for Bangla/Banglish searches (e.g. "printer dokan" -> "print shop")
            if (results.size < 3) {
                val altTerms = synonymQueriesFor(intent.searchTerm)
                for (alt in altTerms) {
                    if (results.size >= maxResults) break
                    val q = listOf(alt, areaName.substringBefore(",")).filter { it.isNotBlank() }.joinToString(" ")
                    val extra = fetchNominatimPlaces(
                        query = q,
                        centerLat = effectiveCenterLat,
                        centerLng = effectiveCenterLng,
                        userLocation = userLocation,
                        limit = maxResults
                    )
                    extra.forEach { item ->
                        if (results.none { it.name.equals(item.name, ignoreCase = true) }) {
                            results += item
                        }
                    }
                }
            }

            // If we have a center coordinate and Nominatim returned sparse hits, query live OSM Overpass nearby.
            if (results.size < 4 && effectiveCenterLat != null && effectiveCenterLng != null) {
                val overpassHits = fetchOverpassNearby(
                    searchTerm = intent.searchTerm,
                    centerLat = effectiveCenterLat,
                    centerLng = effectiveCenterLng,
                    userLocation = userLocation,
                    limit = maxResults
                )
                overpassHits.forEach { item ->
                    if (results.none { it.name.equals(item.name, ignoreCase = true) }) {
                        results += item
                    }
                }
            }

            val trimmed = results
                .filter { it.name.isNotBlank() }
                .sortedBy { it.distanceKm ?: Double.MAX_VALUE }
                .take(maxResults)

            if (trimmed.isEmpty()) return@withContext null

            val viewport = computeViewport(trimmed, userLocation)
            val nowLabel = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault()).format(Date())

            LocalPlacesBlock(
                title = intent.displayTitle.ifBlank {
                    if (areaName.isNotBlank()) "Places in $areaName" else "Nearby places"
                },
                query = intent.rawPrompt,
                areaLabel = areaName,
                centerLat = viewport.first,
                centerLng = viewport.second,
                zoomLevel = viewport.third,
                userLat = userLocation?.latitude,
                userLng = userLocation?.longitude,
                retrievedAt = nowLabel,
                places = trimmed
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Local places search failed", e)
            null
        }
    }

    private fun geocodeArea(area: String): Triple<Double, Double, String>? {
        val encoded = URLEncoder.encode(area.trim(), StandardCharsets.UTF_8.name())
        val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=jsonv2&addressdetails=1&limit=1"
        val raw = executeGet(url) ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val first = arr.optJSONObject(0) ?: return null
        val lat = first.optString("lat").toDoubleOrNull() ?: return null
        val lng = first.optString("lon").toDoubleOrNull() ?: return null
        val addrObj = first.optJSONObject("address")
        val label = listOfNotNull(
            addrObj?.optString("city")?.takeIf { it.isNotBlank() },
            addrObj?.optString("town")?.takeIf { it.isNotBlank() },
            addrObj?.optString("county")?.takeIf { it.isNotBlank() },
            addrObj?.optString("state_district")?.takeIf { it.isNotBlank() },
            first.optString("name").takeIf { it.isNotBlank() }
        ).firstOrNull().orEmpty()
        return Triple(lat, lng, label.ifBlank { area })
    }

    private fun fetchNominatimPlaces(
        query: String,
        centerLat: Double?,
        centerLng: Double?,
        userLocation: DeviceLocationSnapshot?,
        limit: Int
    ): List<PlaceResultItem> {
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        val viewboxParam = if (centerLat != null && centerLng != null) {
            val delta = 0.22
            "&viewbox=${centerLng - delta},${centerLat + delta},${centerLng + delta},${centerLat - delta}"
        } else ""
        val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=jsonv2&addressdetails=1&extratags=1&limit=$limit$viewboxParam"
        val raw = executeGet(url) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<PlaceResultItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lng = obj.optString("lon").toDoubleOrNull() ?: continue
            val displayName = obj.optString("display_name").trim()
            val name = obj.optString("name").trim()
                .ifBlank { displayName.substringBefore(",").trim() }
            if (name.isBlank()) continue
            val typeRaw = obj.optString("type").trim()
            val categoryRaw = obj.optString("category").trim()
            val addressObj = obj.optJSONObject("address")
            val extras = obj.optJSONObject("extratags")

            val area = listOfNotNull(
                addressObj?.optString("suburb")?.takeIf { it.isNotBlank() },
                addressObj?.optString("neighbourhood")?.takeIf { it.isNotBlank() },
                addressObj?.optString("city")?.takeIf { it.isNotBlank() },
                addressObj?.optString("town")?.takeIf { it.isNotBlank() },
                addressObj?.optString("county")?.takeIf { it.isNotBlank() },
                addressObj?.optString("state_district")?.takeIf { it.isNotBlank() }
            ).distinct().take(2).joinToString(", ")

            val road = addressObj?.optString("road")?.trim().orEmpty()
            val cleanAddr = listOf(road, area).filter { it.isNotBlank() }.joinToString(", ")
                .ifBlank { displayName.split(",").take(3).joinToString(",").trim() }

            val phone = extras?.optString("phone")?.takeIf { it.isNotBlank() }
                ?: extras?.optString("contact:phone")?.takeIf { it.isNotBlank() }
                ?: extras?.optString("contact:mobile")?.takeIf { it.isNotBlank() }
                ?: ""

            val openingHours = extras?.optString("opening_hours")?.trim().orEmpty()
            val website = sanitizeHttpUrl(
                extras?.optString("website")?.takeIf { it.isNotBlank() }
                    ?: extras?.optString("contact:website").orEmpty()
            )
            val imageUrl = sanitizeHttpUrl(extras?.optString("image").orEmpty())
            val distance = userLocation?.distanceKmTo(lat, lng)

            out += PlaceResultItem(
                id = obj.optString("place_id").ifBlank { "${i}_${name.hashCode()}" },
                name = name,
                categoryLabel = prettifyCategory(typeRaw, categoryRaw),
                address = cleanAddr,
                area = area,
                phone = phone,
                openingHours = openingHours,
                website = website,
                imageUrl = imageUrl,
                latitude = lat,
                longitude = lng,
                distanceKm = distance
            )
        }
        return out
    }

    private fun fetchOverpassNearby(
        searchTerm: String,
        centerLat: Double,
        centerLng: Double,
        userLocation: DeviceLocationSnapshot?,
        limit: Int
    ): List<PlaceResultItem> {
        val filter = overpassTagFilterFor(searchTerm) ?: return emptyList()
        val radius = 5000
        val overpassQuery = """
            [out:json][timeout:10];
            (
              node$filter(around:$radius,$centerLat,$centerLng);
              way$filter(around:$radius,$centerLat,$centerLng);
            );
            out center $limit;
        """.trimIndent()
        val encoded = URLEncoder.encode(overpassQuery, StandardCharsets.UTF_8.name())
        val raw = executeGet("https://overpass-api.de/api/interpreter?data=$encoded") ?: return emptyList()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val elements = root.optJSONArray("elements") ?: return emptyList()
        val out = mutableListOf<PlaceResultItem>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val name = tags.optString("name").trim().ifBlank { tags.optString("name:en").trim() }
            if (name.isBlank()) continue
            val centerObj = el.optJSONObject("center")
            val lat = el.optDouble("lat").takeIf { !it.isNaN() }
                ?: centerObj?.optDouble("lat")?.takeIf { !it.isNaN() }
                ?: continue
            val lng = el.optDouble("lon").takeIf { !it.isNaN() }
                ?: centerObj?.optDouble("lon")?.takeIf { !it.isNaN() }
                ?: continue
            val street = tags.optString("addr:street").trim()
            val suburb = tags.optString("addr:suburb").trim().ifBlank { tags.optString("addr:city").trim() }
            val address = listOf(street, suburb).filter { it.isNotBlank() }.joinToString(", ")
            val phone = tags.optString("phone").ifBlank { tags.optString("contact:phone") }
            val categoryRaw = tags.optString("shop").ifBlank {
                tags.optString("amenity").ifBlank { tags.optString("office") }
            }
            out += PlaceResultItem(
                id = "osm_${el.optLong("id")}",
                name = name,
                categoryLabel = prettifyCategory(categoryRaw, ""),
                address = address,
                area = suburb,
                phone = phone,
                openingHours = tags.optString("opening_hours"),
                website = sanitizeHttpUrl(tags.optString("website").ifBlank { tags.optString("contact:website") }),
                imageUrl = sanitizeHttpUrl(tags.optString("image")),
                latitude = lat,
                longitude = lng,
                distanceKm = userLocation?.distanceKmTo(lat, lng)
            )
        }
        return out
    }

    private fun executeGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", OSM_USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", "bn,en;q=0.8")
            .get()
            .build()
        return okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "Places HTTP ${resp.code} for $url")
                null
            } else {
                resp.body?.string()
            }
        }
    }

    companion object {
        private const val TAG = "LocalPlacesRepo"
        const val OSM_USER_AGENT = "MyraAndroidApp/2.0 (Android; contact: hr019553@gmail.com)"
        const val PLACES_FENCE_TAG = "myra-places"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val PLACE_KEYWORDS = listOf(
            "printer", "printing", "print shop", "press", "photocopy", "xerox", "stationery",
            "restaurant", "cafe", "coffee", "tea shop", "bakery", "fast food", "biryani", "hotel",
            "hospital", "clinic", "doctor", "pharmacy", "medicine", "dental", "diagnostic",
            "bank", "atm", "mobile shop", "computer shop", "electronics", "repair", "salon",
            "supermarket", "grocery", "market", "mall", "shopping", "boutique", "clothing",
            "school", "college", "university", "mosque", "masjid", "gym", "fitness",
            "petrol pump", "gas station", "fuel", "garage", "mechanic", "bakery", "sweet",
            "book shop", "library", "optician", "hardware", "furniture",
            // Bangla & Banglish place words (including common phonetic typos)
            "dokan", "dokaan", "dhokan", "dhokaan", "pinter", "printr", "printar",
            "resturent", "farmesi", "farmacy", "haspatal", "hosptal", "bazar", "bajar",
            "দোকান", "প্রিন্টিং", "প্রিন্টার", "ফটোকপি", "রেস্টুরেন্ট",
            "ক্যাফে", "হোটেল", "হাসপাতাল", "ফার্মেসি", "ওষুধের", "ব্যাংক", "এটিএম",
            "মার্কেট", "শপ", "বাসা", "এলাকা", "কাছে", "বাজার", "মসজিদ", "স্কুল", "কলেজ"
        )

        private val NEAR_ME_MARKERS = listOf(
            "near me", "nearby", "closest", "nearest", "around me", "in my area",
            "amar kache", "amar pashe", "kacher", "আমার কাছে", "আমার পাশে", "কাছাকাছি", "আশেপাশে"
        )

        fun detectLocalPlaceQuery(prompt: String, hasLiveLocation: Boolean = false): LocalPlaceQueryIntent? {
            val clean = prompt.trim()
            if (clean.isBlank()) return null
            val lower = clean.lowercase(Locale.ROOT)
            val isInformational = lower.startsWith("what is ") ||
                lower.startsWith("how does ") ||
                lower.startsWith("how to ") ||
                lower.startsWith("explain ") ||
                lower.contains("কী?") ||
                lower.contains("কীভাবে কাজ করে")
            if (isInformational) return null

            val hasPlaceWord = PLACE_KEYWORDS.any { lower.contains(it) }
            val hasNearMe = NEAR_ME_MARKERS.any { lower.contains(it) }
            val hasLocationPreposition = Regex("(?i)\\b(in|at|near|around|te|er|ar|ea)\\b").containsMatchIn(clean) ||
                clean.contains("এ ") || clean.contains("এর ") || clean.contains("তে ")

            if (!hasPlaceWord && !hasNearMe) return null
            if (!hasNearMe && !hasLocationPreposition && !hasLiveLocation) return null

            val locationHint = extractLocationHint(clean, hasNearMe)
            val searchTerm = extractSearchTerm(clean, locationHint)
            if (searchTerm.isBlank() && locationHint.isBlank() && !hasLiveLocation) return null

            val displayLocation = locationHint.split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
            val title = when {
                displayLocation.isNotBlank() && searchTerm.isNotBlank() ->
                    "$displayLocation — ${searchTerm.replaceFirstChar { it.uppercaseChar() }}"
                hasNearMe && searchTerm.isNotBlank() ->
                    "Nearby ${searchTerm.replaceFirstChar { it.uppercaseChar() }}"
                else -> "Places Found"
            }

            return LocalPlaceQueryIntent(
                rawPrompt = clean,
                searchTerm = searchTerm.ifBlank { clean },
                locationHint = displayLocation,
                useDeviceLocation = hasNearMe || displayLocation.isBlank(),
                displayTitle = title
            )
        }

        private fun extractLocationHint(prompt: String, isNearMe: Boolean): String {
            if (isNearMe) return ""
            // Pattern: "<Place> ar/er/te/ea/e kono <thing>" (e.g. "gazipur ea kono pinter ar dhokan asa")
            Regex("(?i)^([a-zA-Z\\u0980-\\u09FF\\s]{3,28}?)\\s+(?:ar|er|te|ea|e|এ|এর|তে)\\s+").find(prompt)
                ?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { candidate ->
                    val lc = candidate.lowercase(Locale.ROOT)
                    PLACE_KEYWORDS.none { lc.contains(it) } &&
                        !lc.startsWith("show ") && !lc.startsWith("find ") && !lc.startsWith("where ")
                }
                ?.let { return it }

            // Pattern: "... in/near/at <Location>"
            Regex("(?i)\\b(?:in|near|at|around)\\s+([a-zA-Z\\u0980-\\u09FF\\s,'-]{2,32})$").find(prompt)
                ?.groupValues?.getOrNull(1)?.trim()?.trimEnd('?', '.', '।')
                ?.let { return it }

            return ""
        }

        private fun extractSearchTerm(prompt: String, locationHint: String): String {
            val lower = prompt.lowercase(Locale.ROOT)
            val normalizedMap = listOf(
                listOf("printer", "pinter", "printr", "printar", "printing", "print shop", "প্রিন্টিং", "প্রিন্টার") to "printing shop",
                listOf("photocopy", "xerox", "ফটোকপি") to "photocopy",
                listOf("pharmacy", "farmesi", "farmacy", "medicine", "ফার্মেসি", "ওষুধ") to "pharmacy",
                listOf("hospital", "haspatal", "hosptal", "clinic", "হাসপাতাল") to "hospital",
                listOf("restaurant", "resturent", "biryani", "রেস্টুরেন্ট") to "restaurant",
                listOf("cafe", "coffee", "ক্যাফে") to "cafe",
                listOf("hotel", "হোটেল") to "hotel",
                listOf("bank", "ব্যাংক") to "bank",
                listOf("atm", "এটিএম") to "atm",
                listOf("mobile shop", "মোবাইল") to "mobile phone shop",
                listOf("computer shop", "কম্পিউটার") to "computer shop",
                listOf("book shop", "stationery", "বইয়ের") to "books",
                listOf("supermarket", "grocery", "bazar", "bajar", "মার্কেট", "বাজার") to "supermarket",
                listOf("mosque", "masjid", "মসজিদ") to "mosque",
                listOf("gym", "fitness") to "gym",
                listOf("petrol pump", "gas station", "fuel") to "fuel",
                listOf("salon") to "hairdresser",
                listOf("school", "স্কুল") to "school",
                listOf("college", "কলেজ") to "college",
                listOf("university") to "university",
                listOf("dokan", "dokaan", "dhokan", "dhokaan", "দোকান") to "shop"
            )
            normalizedMap.firstOrNull { (keys, _) -> keys.any { lower.contains(it) } }?.let { (_, mapped) ->
                return mapped
            }

            var cleaned = prompt
            if (locationHint.isNotBlank()) cleaned = cleaned.replace(locationHint, "", ignoreCase = true)
            return cleaned
                .replace(Regex("(?i)\\b(ar|er|te|ea|kono|ase|asa|ache|near|me|nearby|find|show|in|at|any|best|good|please|dokan|dokaan|dhokan|dhokaan|shop)\\b"), " ")
                .replace(Regex("[?.,।]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun synonymQueriesFor(searchTerm: String): List<String> = when (searchTerm.lowercase(Locale.ROOT)) {
            "printing shop" -> listOf("copyshop", "print", "digital print", "press")
            "pharmacy" -> listOf("chemist", "drugstore")
            "supermarket" -> listOf("grocery", "market")
            "cafe" -> listOf("coffee shop", "tea")
            else -> emptyList()
        }

        private fun overpassTagFilterFor(searchTerm: String): String? = when (searchTerm.lowercase(Locale.ROOT)) {
            "printing shop", "photocopy" -> """["shop"~"copyshop|printing|stationery"]"""
            "pharmacy" -> """["amenity"="pharmacy"]"""
            "hospital" -> """["amenity"~"hospital|clinic"]"""
            "restaurant" -> """["amenity"="restaurant"]"""
            "cafe" -> """["amenity"="cafe"]"""
            "hotel" -> """["tourism"="hotel"]"""
            "bank" -> """["amenity"="bank"]"""
            "atm" -> """["amenity"="atm"]"""
            "supermarket" -> """["shop"~"supermarket|convenience"]"""
            "mobile phone shop" -> """["shop"="mobile_phone"]"""
            "computer shop" -> """["shop"="computer"]"""
            "books" -> """["shop"~"books|stationery"]"""
            "mosque" -> """["amenity"="place_of_worship"]["religion"="muslim"]"""
            "fuel" -> """["amenity"="fuel"]"""
            "gym" -> """["leisure"="fitness_centre"]"""
            else -> null
        }

        private fun prettifyCategory(type: String, category: String): String {
            val raw = type.takeIf { it.isNotBlank() && it != "yes" } ?: category.ifBlank { "place" }
            return raw.replace("_", " ").split(" ")
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        }

        fun sanitizeHttpUrl(raw: String): String {
            val clean = raw.trim()
            if (clean.isBlank()) return ""
            val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return ""
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            return if ((scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()) clean else ""
        }

        fun encodePlacesBlock(block: LocalPlacesBlock): String {
            val payload = json.encodeToString(block)
            return "```$PLACES_FENCE_TAG\n$payload\n```"
        }

        fun extractPlacesBlock(markdown: String): ParsedPlacesMessage {
            val regex = Regex("```$PLACES_FENCE_TAG\\s*\\n([\\s\\S]*?)\\n```")
            val match = regex.find(markdown) ?: return ParsedPlacesMessage(markdown, null)
            val block = runCatching {
                json.decodeFromString<LocalPlacesBlock>(match.groupValues[1].trim())
            }.getOrNull() ?: return ParsedPlacesMessage(markdown, null)
            val body = markdown.replace(match.value, "").trim()
            return ParsedPlacesMessage(bodyMarkdown = body, placesBlock = block)
        }

        /** Converts a message containing a fenced myra-places block into clean readable text for Copy / Share / TTS. */
        fun toReadablePlainText(markdown: String): String {
            val parsed = extractPlacesBlock(markdown)
            val block = parsed.placesBlock ?: return markdown
            return buildString {
                if (parsed.bodyMarkdown.isNotBlank()) {
                    appendLine(parsed.bodyMarkdown.trim())
                    appendLine()
                }
                if (block.title.isNotBlank()) appendLine(block.title)
                block.places.forEachIndexed { idx, p ->
                    append("${idx + 1}. ${p.name}")
                    if (p.categoryLabel.isNotBlank()) append(" (${p.categoryLabel})")
                    if (p.area.isNotBlank()) append(" — ${p.area}")
                    if (p.phone.isNotBlank()) append(" · Phone: ${p.phone}")
                    appendLine()
                }
            }.trim()
        }

        fun computeViewport(
            places: List<PlaceResultItem>,
            userLocation: DeviceLocationSnapshot? = null
        ): Triple<Double, Double, Int> {
            val lats = places.map { it.latitude } + listOfNotNull(userLocation?.latitude)
            val lngs = places.map { it.longitude } + listOfNotNull(userLocation?.longitude)
            val minLat = lats.minOrNull() ?: 23.9999
            val maxLat = lats.maxOrNull() ?: 23.9999
            val minLng = lngs.minOrNull() ?: 90.4203
            val maxLng = lngs.maxOrNull() ?: 90.4203
            val centerLat = (minLat + maxLat) / 2.0
            val centerLng = (minLng + maxLng) / 2.0
            val span = max(maxLat - minLat, maxLng - minLng)
            val zoom = when {
                span < 0.005 -> 16
                span < 0.015 -> 15
                span < 0.04 -> 14
                span < 0.09 -> 13
                span < 0.2 -> 12
                span < 0.45 -> 11
                else -> 10
            }
            return Triple(centerLat, centerLng, zoom)
        }

        /** Web Mercator projection helpers for exact real-world pin placement over OSM tiles. */
        fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
            val scale = 256.0 * 2.0.pow(zoom.toDouble())
            val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
            val x = (lng + 180.0) / 360.0 * scale
            val latRad = Math.toRadians(clampedLat)
            val y = (1.0 - ln(tan(latRad) + 1.0 / kotlin.math.cos(latRad)) / PI) / 2.0 * scale
            return x to y
        }

        fun tileUrl(zoom: Int, x: Int, y: Int): String {
            val maxTile = (1 shl zoom) - 1
            val wrappedX = ((x % (maxTile + 1)) + (maxTile + 1)) % (maxTile + 1)
            val clampedY = min(max(y, 0), maxTile)
            return "https://tile.openstreetmap.org/$zoom/$wrappedX/$clampedY.png"
        }

        fun formatPlacesForPrompt(block: LocalPlacesBlock): String = buildString {
            appendLine("[Live OpenStreetMap Places Results for '${block.query}' — Area: ${block.areaLabel}]")
            block.places.forEachIndexed { idx, p ->
                append("${idx + 1}. ${p.name} (${p.categoryLabel})")
                if (p.area.isNotBlank()) append(" — ${p.area}")
                if (p.phone.isNotBlank()) append(" · Phone: ${p.phone}")
                if (p.openingHours.isNotBlank()) append(" · Hours: ${p.openingHours}")
                p.distanceKm?.let { append(" · ${DeviceLocationSnapshot.formatDistance(it)}") }
                appendLine()
            }
            append("Summarize these real places concisely in the user's language (do NOT invent ratings, phone numbers, or addresses that are not listed above).")
        }
    }
}
