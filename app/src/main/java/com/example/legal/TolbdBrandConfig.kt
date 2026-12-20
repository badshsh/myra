/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import android.os.Build
import com.example.BuildConfig

enum class LegalSection(
    val title: String,
    val subtitle: String,
    val shortBadge: String
) {
    ABOUT_TOLBD(
        title = "About TOLBD",
        subtitle = "Brand vision, founder identity & overview",
        shortBadge = "BRAND"
    ),
    OWNERSHIP_INFO(
        title = "Ownership Information",
        subtitle = "Official Ownership Notice & founder profile",
        shortBadge = "OWNER"
    ),
    COPYRIGHT_NOTICE(
        title = "Copyright Notice",
        subtitle = "Protected original assets & third-party rights",
        shortBadge = "© 2026"
    ),
    TERMS_CONDITIONS(
        title = "Terms & Conditions",
        subtitle = "Usage guidelines, acceptable use & liability",
        shortBadge = "TERMS"
    ),
    PRIVACY_POLICY(
        title = "Privacy Policy",
        subtitle = "Account data, voice, camera & local storage",
        shortBadge = "PRIVACY"
    ),
    OPEN_SOURCE_LICENSES(
        title = "Open Source Licenses",
        subtitle = "Third-party SDKs, libraries & attributions",
        shortBadge = "OSS"
    ),
    CONTACT_OWNER(
        title = "Contact Owner",
        subtitle = "Reach Sabbir Khan at hr019553@gmail.com",
        shortBadge = "EMAIL"
    ),
    APP_VERSION(
        title = "Application Version",
        subtitle = "Build release, platform & runtime specs",
        shortBadge = "v${BuildConfig.VERSION_NAME}"
    )
}

data class TolbdBrandIdentity(
    val brandName: String = "TOLBD",
    val tagline: String = "Innovation. Intelligence. Simplicity.",
    val ownerName: String = "Sabbir Khan",
    val ownerStatus: String = "Founder & Sole Owner",
    val ownerCardPosition: String = "Founder & Owner",
    val ownershipType: String = "Independently Owned",
    val contactEmail: String = "hr019553@gmail.com",
    val copyrightNotice: String = "© 2026 TOLBD. All Rights Reserved.",
    val copyrightYear: String = "2026",
    val platform: String = "Android",
    val applicationType: String = "AI Personal Assistant",
    val assistantTitle: String = "MYRA",
    val footerLines: List<String> = listOf(
        "© 2026 TOLBD",
        "Owned & Developed by Sabbir Khan",
        "All Rights Reserved."
    )
)

data class AppVersionDetails(
    val assistantName: String,
    val brandName: String,
    val versionName: String,
    val versionCode: Int,
    val applicationId: String,
    val buildType: String,
    val platform: String,
    val applicationType: String,
    val androidVersion: String,
    val apiLevel: Int,
    val deviceSummary: String
)

data class OpenSourceLibraryNotice(
    val name: String,
    val group: String,
    val licenseName: String,
    val copyrightHolder: String,
    val description: String
)

data class LegalDocumentSection(
    val heading: String,
    val body: String
)

object TolbdBrandConfig {

    val identity = TolbdBrandIdentity()

    const val OFFICIAL_OWNERSHIP_NOTICE =
        "TOLBD is an independently developed brand owned by Sabbir Khan.\n\n" +
            "The original software code, application architecture, original UI/UX designs, " +
            "branding elements, logos, graphics, animations and other original creative materials " +
            "developed for TOLBD belong to their respective rights holders, subject to applicable " +
            "intellectual property laws.\n\n" +
            "Unauthorized copying, redistribution, commercial exploitation or reproduction of " +
            "protected TOLBD materials without permission is prohibited, except where permitted " +
            "by applicable law.\n\n" +
            "All third-party software, open-source libraries, AI models and external services " +
            "remain subject to their respective licenses and terms.\n\n" +
            "Copyright © 2026 TOLBD. All Rights Reserved."

    fun buildMailtoUri(subject: String = "TOLBD Inquiry", body: String = ""): String {
        val encodedSubject = android.net.Uri.encode(subject)
        val encodedBody = android.net.Uri.encode(body)
        return "mailto:${identity.contactEmail}?subject=$encodedSubject&body=$encodedBody"
    }

    fun currentAppVersionDetails(): AppVersionDetails {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val device = listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Android Device" }
        return AppVersionDetails(
            assistantName = identity.assistantTitle,
            brandName = identity.brandName,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            applicationId = BuildConfig.APPLICATION_ID,
            buildType = BuildConfig.BUILD_TYPE.replaceFirstChar { it.uppercase() },
            platform = identity.platform,
            applicationType = identity.applicationType,
            androidVersion = "Android ${Build.VERSION.RELEASE ?: "14+"}",
            apiLevel = Build.VERSION.SDK_INT,
            deviceSummary = device
        )
    }
}
