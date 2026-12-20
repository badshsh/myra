/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.location.DeviceLocationSnapshot
import com.example.places.LocalPlacesBlock
import com.example.places.LocalPlacesRepository
import com.example.places.PlaceResultItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlacesAndLocationFeatureTest {

    @Test
    fun detectLocalPlaceQuery_parsesBanglishGazipurPrinterQuery() {
        val intent = LocalPlacesRepository.detectLocalPlaceQuery(
            prompt = "Gazipur ar kono printer Dokan ase",
            hasLiveLocation = false
        )
        assertNotNull(intent)
        assertEquals("Gazipur", intent!!.locationHint)
        assertEquals("printing shop", intent.searchTerm)

        val typoIntent = LocalPlacesRepository.detectLocalPlaceQuery(
            prompt = "gazipur ea kono pinter ar dhokan asa",
            hasLiveLocation = false
        )
        assertNotNull(typoIntent)
        assertEquals("Gazipur", typoIntent!!.locationHint)
        assertEquals("printing shop", typoIntent.searchTerm)
        assertEquals("Gazipur — Printing shop", typoIntent.displayTitle)
    }

    @Test
    fun detectLocalPlaceQuery_parsesNearMeQueriesAndRequiresDeviceLocation() {
        val en = LocalPlacesRepository.detectLocalPlaceQuery("restaurant near me", hasLiveLocation = false)
        assertNotNull(en)
        assertTrue(en!!.useDeviceLocation)
        assertEquals("restaurant", en.searchTerm)

        val bn = LocalPlacesRepository.detectLocalPlaceQuery("amar kache pharmacy", hasLiveLocation = false)
        assertNotNull(bn)
        assertTrue(bn!!.useDeviceLocation)
        assertEquals("pharmacy", bn.searchTerm)
    }

    @Test
    fun detectLocalPlaceQuery_ignoresInformationalQuestions() {
        assertNull(LocalPlacesRepository.detectLocalPlaceQuery("What is a printer?", hasLiveLocation = true))
        assertNull(LocalPlacesRepository.detectLocalPlaceQuery("How does a pharmacy work?", hasLiveLocation = true))
        assertNull(LocalPlacesRepository.detectLocalPlaceQuery("প্রিন্টার কী?", hasLiveLocation = true))
    }

    @Test
    fun encodeAndExtractPlacesBlock_roundTripsPreservingMarkdownAndFields() {
        val place = PlaceResultItem(
            id = "p1",
            name = "Gazipur Print House",
            categoryLabel = "Copyshop",
            address = "Joydebpur Road, Gazipur",
            area = "Joydebpur, Gazipur",
            phone = "01700-000000",
            openingHours = "09:00-21:00",
            website = "https://example.com",
            imageUrl = "https://example.com/photo.jpg",
            latitude = 23.9999,
            longitude = 90.4203,
            distanceKm = 1.4
        )
        val block = LocalPlacesBlock(
            title = "Gazipur — Printing shop",
            query = "Gazipur ar kono printer Dokan ase",
            areaLabel = "Gazipur",
            centerLat = 23.9999,
            centerLng = 90.4203,
            zoomLevel = 14,
            userLat = 23.9910,
            userLng = 90.4150,
            retrievedAt = "Dec 20, 2026 9:48 PM",
            places = listOf(place)
        )
        val message = "হ্যাঁ, গাজীপুরে কিছু প্রিন্টিং দোকান পাওয়া গেছে।\n\n${LocalPlacesRepository.encodePlacesBlock(block)}"
        val parsed = LocalPlacesRepository.extractPlacesBlock(message)

        assertEquals("হ্যাঁ, গাজীপুরে কিছু প্রিন্টিং দোকান পাওয়া গেছে।", parsed.bodyMarkdown)
        val placesBlock = parsed.placesBlock
        assertNotNull(placesBlock)
        assertEquals(1, placesBlock!!.places.size)
        val restored = placesBlock.places.first()
        assertEquals("Gazipur Print House", restored.name)
        assertEquals("01700-000000", restored.phone)
        assertEquals(23.9999, restored.latitude, 0.0001)

        val readable = LocalPlacesRepository.toReadablePlainText(message)
        assertTrue(readable.contains("Gazipur Print House"))
        assertTrue(readable.contains("01700-000000"))
        assertTrue(!readable.contains("myra-places"))
    }

    @Test
    fun sanitizeHttpUrl_blocksDangerousSchemesAndAcceptsHttpHttps() {
        assertEquals("https://example.com/a.png", LocalPlacesRepository.sanitizeHttpUrl("https://example.com/a.png"))
        assertEquals("http://example.com/b.jpg", LocalPlacesRepository.sanitizeHttpUrl("http://example.com/b.jpg"))
        assertEquals("", LocalPlacesRepository.sanitizeHttpUrl("javascript:alert(1)"))
        assertEquals("", LocalPlacesRepository.sanitizeHttpUrl("file:///etc/passwd"))
        assertEquals("", LocalPlacesRepository.sanitizeHttpUrl("content://media/external/images/1"))
        assertEquals("", LocalPlacesRepository.sanitizeHttpUrl("not-a-url"))
    }

    @Test
    fun mercatorProjectionAndTileUrl_handleBoundsAndWrapping() {
        val (x, y) = LocalPlacesRepository.latLngToWorldPx(0.0, 0.0, 1)
        assertEquals(256.0, x, 0.01)
        assertEquals(256.0, y, 0.01)

        val wrapped = LocalPlacesRepository.tileUrl(zoom = 2, x = -1, y = 99)
        assertEquals("https://tile.openstreetmap.org/2/3/3.png", wrapped)

        val viewport = LocalPlacesRepository.computeViewport(
            places = listOf(
                PlaceResultItem(id = "a", name = "A", latitude = 23.99, longitude = 90.41),
                PlaceResultItem(id = "b", name = "B", latitude = 24.00, longitude = 90.42)
            )
        )
        assertEquals(23.995, viewport.first, 0.001)
        assertEquals(90.415, viewport.second, 0.001)
        assertTrue(viewport.third in 10..16)
    }

    @Test
    fun deviceLocationSnapshot_formatsDistanceAndPromptContext() {
        val km = DeviceLocationSnapshot.haversineKm(23.9999, 90.4203, 24.0099, 90.4203)
        assertTrue(km in 1.0..1.2)
        assertEquals("Nearby", DeviceLocationSnapshot.formatDistance(0.02))
        assertEquals("450 m", DeviceLocationSnapshot.formatDistance(0.45))
        assertEquals("2.3 km", DeviceLocationSnapshot.formatDistance(2.34))
        assertEquals("14 km", DeviceLocationSnapshot.formatDistance(14.2))

        val snap = DeviceLocationSnapshot(
            latitude = 23.9999,
            longitude = 90.4203,
            accuracyMeters = 18.4f,
            cityOrArea = "Joydebpur, Gazipur"
        )
        assertTrue(snap.toPromptContext().contains("Joydebpur, Gazipur"))
        assertTrue(snap.toPromptContext().contains("lat=23.999900"))
        assertTrue(snap.toPromptContext().contains("±18m"))
    }
}
