package com.example

import com.example.data.repository.ProfileStorageRepository
import com.example.domain.model.ProfileValidator
import com.example.domain.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserProfileSystemTest {

    @Test
    fun `user profile effective helpers fall back smoothly for legacy docs`() {
        val legacyProfile = UserProfile(
            id = "doc_123",
            userId = "user_123",
            uid = "",
            displayName = "Aria Rahman",
            fullName = "",
            preferredLanguage = "Bengali",
            language = ""
        )

        assertEquals("user_123", legacyProfile.effectiveUid)
        assertEquals("Aria Rahman", legacyProfile.effectiveFullName)
        assertEquals("Bengali", legacyProfile.effectiveLanguage)

        val idFallbackOnly = UserProfile(id = "doc_only")
        assertEquals("doc_only", idFallbackOnly.effectiveUid)
        assertEquals("English", idFallbackOnly.effectiveLanguage)

        val modernProfile = UserProfile(
            id = "uid_999",
            userId = "uid_999",
            uid = "uid_999",
            displayName = "Old Name",
            fullName = "Aria N. Rahman",
            preferredLanguage = "English",
            language = "Japanese"
        )
        assertEquals("uid_999", modernProfile.effectiveUid)
        assertEquals("Aria N. Rahman", modernProfile.effectiveFullName)
        assertEquals("Japanese", modernProfile.effectiveLanguage)
    }

    @Test
    fun `profile completion stats calculates accurate counts and missing labels`() {
        val emptyProfile = UserProfile(
            uid = "u1",
            language = "" ,
            preferredLanguage = ""
        )
        // effectiveLanguage still falls back to "English", so 1/8 = 12%
        val baseStats = emptyProfile.completionStats()
        assertEquals(1, baseStats.completedCount)
        assertEquals(8, baseStats.totalCount)
        assertEquals(12, baseStats.percentage)
        assertTrue(baseStats.missingFields.containsAll(listOf("Profile photo", "Full name", "Username", "Email", "Phone number", "Bio", "Country")))

        val completeProfile = UserProfile(
            uid = "u1",
            fullName = "Nadia Karim",
            username = "nadia.k",
            email = "nadia@example.com",
            phoneNumber = "+880 1711-000111",
            photoUrl = "https://firebasestorage.googleapis.com/v0/b/test/o/avatar.jpg",
            bio = "Product designer & AI enthusiast.",
            country = "Bangladesh",
            language = "Bengali"
        )
        val fullStats = completeProfile.completionStats()
        assertEquals(8, fullStats.completedCount)
        assertEquals(8, fullStats.totalCount)
        assertEquals(100, fullStats.percentage)
        assertEquals(1f, fullStats.fraction)
        assertTrue(fullStats.missingFields.isEmpty())
    }

    @Test
    fun `profile validator accepts valid profiles and rejects invalid inputs`() {
        assertNull(
            ProfileValidator.validate(
                fullName = "Samir Hasan",
                username = "samir_hasan.01",
                phoneNumber = "+1 (555) 234-5678",
                bio = "Building helpful voice tools.",
                country = "United States",
                language = "English"
            )
        )
        // Optional fields can be blank
        assertNull(
            ProfileValidator.validate(
                fullName = "Samir",
                username = "",
                phoneNumber = "",
                bio = "",
                country = "",
                language = "English"
            )
        )

        assertNotNull(ProfileValidator.validate("   ", "valid_user", "", "", "", "English"))
        assertNotNull(ProfileValidator.validate("A".repeat(81), "valid_user", "", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "ab", "", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "bad user!", "", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "a".repeat(33), "", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "valid_user", "123", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "valid_user", "abc-phone", "", "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "valid_user", "", "x".repeat(301), "", "English"))
        assertNotNull(ProfileValidator.validate("Samir", "valid_user", "", "", "c".repeat(65), "English"))
        assertNotNull(ProfileValidator.validate("Samir", "valid_user", "", "", "", "  "))
    }

    @Test
    fun `profile call for you and linked AI model helpers resolve with safe fallbacks`() {
        val blankProfile = UserProfile(fullName = "Sabbir Khan", callForYouName = "")
        assertEquals("Sir", blankProfile.effectiveCallForYouName("Sir"))
        assertEquals("Sabbir", blankProfile.effectiveCallForYouName(""))
        assertEquals("Boss", UserProfile().effectiveCallForYouName(""))

        val customProfile = UserProfile(
            fullName = "Sabbir Khan",
            callForYouName = "Captain",
            preferredTextModelId = "gemini-3.8-flash",
            preferredVoiceModelId = "gemini-2.5-flash-native-audio-preview-12-2025",
            preferredImageModelId = "gemini-3-pro-image"
        )
        assertEquals("Captain", customProfile.effectiveCallForYouName("Sir"))
        assertEquals("gemini-3.8-flash", customProfile.resolvedPreferredTextModel())
        assertEquals("gemini-2.5-flash-native-audio-preview-12-2025", customProfile.resolvedPreferredVoiceModel())
        assertEquals("gemini-3-pro-image", customProfile.resolvedPreferredImageModel())

        assertNull(ProfileValidator.validateCallForYouName("Boss"))
        assertNull(ProfileValidator.validateCallForYouName(""))
        assertNotNull(ProfileValidator.validateCallForYouName("A".repeat(41)))
    }

    @Test
    fun `storage image validator enforces allowed mime types and 5MB cap`() {
        val maxBytes = ProfileStorageRepository.MAX_PROFILE_IMAGE_BYTES

        assertEquals("image/jpeg", ProfileStorageRepository.validateImageMetadata("image/jpeg", 1024).getOrNull())
        assertEquals("image/jpg", ProfileStorageRepository.validateImageMetadata(" IMAGE/JPG ", maxBytes).getOrNull())
        assertEquals("image/png", ProfileStorageRepository.validateImageMetadata("image/png", 512_000).getOrNull())
        assertEquals("image/webp", ProfileStorageRepository.validateImageMetadata("image/webp", 250_000).getOrNull())

        assertFalse(ProfileStorageRepository.validateImageMetadata("image/gif", 1024).isSuccess)
        assertFalse(ProfileStorageRepository.validateImageMetadata("application/pdf", 1024).isSuccess)
        assertFalse(ProfileStorageRepository.validateImageMetadata(null, 1024).isSuccess)
        assertFalse(ProfileStorageRepository.validateImageMetadata("image/jpeg", 0).isSuccess)
        assertFalse(ProfileStorageRepository.validateImageMetadata("image/jpeg", -5).isSuccess)
        assertFalse(ProfileStorageRepository.validateImageMetadata("image/png", maxBytes + 1).isSuccess)
    }
}
