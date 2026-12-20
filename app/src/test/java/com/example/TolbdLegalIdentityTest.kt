/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.legal.LegalRepository
import com.example.legal.LegalSection
import com.example.legal.LegalViewModel
import com.example.legal.TolbdBrandConfig
import com.example.domain.model.AppSettings
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.ResponseStyleProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TolbdLegalIdentityTest {

    @Test
    fun `official brand identity preserves exact required owner and legal metadata`() {
        val identity = TolbdBrandConfig.identity

        assertEquals("TOLBD", identity.brandName)
        assertEquals("Innovation. Intelligence. Simplicity.", identity.tagline)
        assertEquals("Sabbir Khan", identity.ownerName)
        assertEquals("Founder & Sole Owner", identity.ownerStatus)
        assertEquals("Founder & Owner", identity.ownerCardPosition)
        assertEquals("Independently Owned", identity.ownershipType)
        assertEquals("hr019553@gmail.com", identity.contactEmail)
        assertEquals("© 2026 TOLBD. All Rights Reserved.", identity.copyrightNotice)
        assertEquals("Android", identity.platform)
        assertEquals("AI Personal Assistant", identity.applicationType)
        assertEquals(
            listOf(
                "© 2026 TOLBD",
                "Owned & Developed by Sabbir Khan",
                "All Rights Reserved."
            ),
            identity.footerLines
        )
    }

    @Test
    fun `official ownership notice and legal menu expose all 8 required pages`() {
        val repo = LegalRepository()
        val notice = repo.getOfficialOwnershipNotice()

        assertTrue(notice.contains("TOLBD is an independently developed brand owned by Sabbir Khan."))
        assertTrue(notice.contains("All third-party software, open-source libraries, AI models and external services remain subject to their respective licenses and terms."))
        assertTrue(notice.contains("Copyright © 2026 TOLBD. All Rights Reserved."))

        val sections = repo.getLegalMenuSections()
        assertEquals(8, sections.size)
        assertTrue(
            sections.containsAll(
                listOf(
                    LegalSection.ABOUT_TOLBD,
                    LegalSection.OWNERSHIP_INFO,
                    LegalSection.COPYRIGHT_NOTICE,
                    LegalSection.TERMS_CONDITIONS,
                    LegalSection.PRIVACY_POLICY,
                    LegalSection.OPEN_SOURCE_LICENSES,
                    LegalSection.CONTACT_OWNER,
                    LegalSection.APP_VERSION
                )
            )
        )

        val version = repo.getVersionDetails()
        assertEquals("TOLBD", version.brandName)
        assertEquals("Android", version.platform)
        assertEquals("AI Personal Assistant", version.applicationType)
        assertEquals(BuildConfig.APPLICATION_ID, version.applicationId)
        assertEquals(BuildConfig.VERSION_NAME, version.versionName)
    }

    @Test
    fun `legal view model filters open source licenses and builds owner mailto uri`() {
        val vm = LegalViewModel(LegalRepository())
        val initialCount = vm.uiState.value.allLicenses.size
        assertTrue(initialCount >= 8)

        vm.updateLicenseQuery("Firebase")
        assertTrue(vm.uiState.value.filteredLicenses.isNotEmpty())
        assertTrue(vm.uiState.value.filteredLicenses.all {
            it.name.contains("Firebase", ignoreCase = true) ||
                it.group.contains("firebase", ignoreCase = true) ||
                it.description.contains("Firebase", ignoreCase = true)
        })

        vm.updateLicenseQuery("nonexistent-dependency-xyz")
        assertTrue(vm.uiState.value.filteredLicenses.isEmpty())

        vm.updateLicenseQuery("")
        assertEquals(initialCount, vm.uiState.value.filteredLicenses.size)

        val mailto = vm.buildContactMailto("Licensing", "Hello Sabbir")
        assertTrue(mailto.startsWith("mailto:hr019553@gmail.com?subject="))
        assertTrue(mailto.contains("Licensing"))
        assertTrue(mailto.contains("Hello%20Sabbir"))
    }

    @Test
    fun `app version is 2_0 and AI instructions declare Sabbir Khan as MYRA owner`() {
        assertEquals("2.0", BuildConfig.VERSION_NAME)
        assertEquals(2, BuildConfig.VERSION_CODE)

        val version = LegalRepository().getVersionDetails()
        assertEquals("2.0", version.versionName)
        assertEquals(2, version.versionCode)

        val processor = ResponseStyleProcessor(BehaviorController(BehaviorProfileRepository()))
        val textPrompt = processor.buildTextChatSystemInstruction(settings = AppSettings())
        val voicePrompt = processor.buildLiveVoiceSystemInstruction(settings = AppSettings(), userName = "User")

        assertTrue(textPrompt.contains("Sabbir Khan"))
        assertTrue(voicePrompt.contains("Sabbir Khan"))
    }
}
