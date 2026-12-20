/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LegalRepository @Inject constructor() {

    fun getBrandIdentity(): TolbdBrandIdentity = TolbdBrandConfig.identity

    fun getVersionDetails(): AppVersionDetails = TolbdBrandConfig.currentAppVersionDetails()

    fun getLegalMenuSections(): List<LegalSection> = LegalSection.entries

    fun getOfficialOwnershipNotice(): String = TolbdBrandConfig.OFFICIAL_OWNERSHIP_NOTICE

    fun getCopyrightSections(): List<LegalDocumentSection> = listOf(
        LegalDocumentSection(
            heading = "Protected Original Materials",
            body = "The original Kotlin source code, Jetpack Compose layouts, visual hierarchy, custom animations, TOLBD brand insignia, voice wake-word workflows, and original application architecture created specifically for TOLBD are owned by Sabbir Khan (Founder & Sole Owner), Copyright © 2026 TOLBD. All Rights Reserved."
        ),
        LegalDocumentSection(
            heading = "Restrictions Without Authorization",
            body = "No part of the original TOLBD software, user interface designs, branding assets, or proprietary source modules may be copied, redistributed, mirrored, sublicensed, or used commercially without prior written permission from Sabbir Khan (hr019553@gmail.com), except as permitted by applicable law."
        ),
        LegalDocumentSection(
            heading = "Third-Party Software & External AI Models",
            body = "TOLBD does not claim ownership over external AI models (including Gemini models accessed through Firebase AI Logic), Google Play Services, Android OS APIs, Firebase infrastructure, or open-source third-party libraries. Those technologies remain the property of their respective owners and are governed by their individual licenses and terms."
        )
    )

    fun getTermsAndConditionsSections(): List<LegalDocumentSection> = listOf(
        LegalDocumentSection(
            heading = "1. Acceptance of Terms",
            body = "By accessing or using this Android AI Personal Assistant built under the TOLBD brand, you agree to these Terms & Conditions. If you do not agree, please discontinue use of the application."
        ),
        LegalDocumentSection(
            heading = "2. Proprietary Rights & License to Use",
            body = "TOLBD grants you a limited, personal, non-exclusive, non-transferable, revocable license to use the application for personal, lawful purposes. All intellectual property rights in original TOLBD code, UI designs, and branding remain solely with Sabbir Khan."
        ),
        LegalDocumentSection(
            heading = "3. AI Responses & Accuracy",
            body = "Responses, screen analyses, camera vision interpretations, and voice transcriptions are powered by generative AI models and automated processing. Outputs are provided for informational assistance only and should not replace qualified professional, legal, medical, or financial advice."
        ),
        LegalDocumentSection(
            heading = "4. User Accounts & Conduct",
            body = "When signing in with Google or Email & Password, you are responsible for safeguarding your account credentials. You agree not to misuse the service, bypass security rules, scrape data, or employ the assistant for unlawful or harmful activities."
        ),
        LegalDocumentSection(
            heading = "5. Third-Party Services & Updates",
            body = "Cloud authentication, Firestore profile synchronization, Firebase Storage photo hosting, and AI inference depend on external third-party platforms that may update or experience downtime independently of TOLBD."
        ),
        LegalDocumentSection(
            heading = "6. Limitation of Liability & Contact",
            body = "To the extent permitted by applicable law, TOLBD and Sabbir Khan provide the application 'as is' without implied warranties and shall not be liable for indirect or consequential damages. Questions may be sent to hr019553@gmail.com."
        )
    )

    fun getPrivacyPolicySections(): List<LegalDocumentSection> = listOf(
        LegalDocumentSection(
            heading = "1. Account & Profile Information",
            body = "When you create or sign into an account, Firebase Authentication stores your authentication identifier and email. Your profile document in Cloud Firestore stores only user-managed details (such as full name, username, phone number, bio, country, language, and optional profile photo URL). Passwords are never stored in Firestore."
        ),
        LegalDocumentSection(
            heading = "2. Profile Pictures & Cloud Storage",
            body = "Uploaded profile images are validated for supported formats (JPG, PNG, WebP) and size before upload to Firebase Storage under your authenticated user folder. Replaced or deleted profile photos are automatically removed."
        ),
        LegalDocumentSection(
            heading = "3. Voice, Wake Word & On-Device Preferences",
            body = "Microphone audio for Live Voice and enrolled wake-word speaker verification samples are processed only when invoked or explicitly enabled by you. Wake-word voiceprints and API credentials stored via Keystore remain encrypted locally on your Android device."
        ),
        LegalDocumentSection(
            heading = "4. Camera Vision & Screen Analysis",
            body = "Camera frames and optional screen analysis captures are processed solely on demand when you trigger those tools, and are never collected silently in the background."
        ),
        LegalDocumentSection(
            heading = "5. Your Control & Account Deletion",
            body = "You can update profile fields, switch to Guest Mode, clear conversation history, or permanently delete your account and associated profile data at any time from your Profile screen. For privacy questions, contact hr019553@gmail.com."
        )
    )

    fun getOpenSourceNotices(): List<OpenSourceLibraryNotice> = listOf(
        OpenSourceLibraryNotice(
            name = "AndroidX Core, Lifecycle, Activity, Navigation & WorkManager",
            group = "androidx.*",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Android Open Source Project",
            description = "Core Android Jetpack architecture, lifecycle-aware Compose state, type-safe navigation, and background task scheduling."
        ),
        OpenSourceLibraryNotice(
            name = "Jetpack Compose & Material 3",
            group = "androidx.compose.*",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Android Open Source Project",
            description = "Declarative UI toolkit, Material Design 3 components, graphics, and animations."
        ),
        OpenSourceLibraryNotice(
            name = "CameraX",
            group = "androidx.camera.*",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Android Open Source Project",
            description = "Lifecycle-aware camera capture and preview integration."
        ),
        OpenSourceLibraryNotice(
            name = "Room & DataStore Preferences",
            group = "androidx.room / androidx.datastore",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Android Open Source Project",
            description = "Local SQLite persistence and asynchronous preference storage."
        ),
        OpenSourceLibraryNotice(
            name = "Jetpack Credential Manager & Google Identity",
            group = "androidx.credentials / com.google.android.libraries.identity.googleid",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Android Open Source Project & Google LLC",
            description = "Modern credential and Google Sign-In integration."
        ),
        OpenSourceLibraryNotice(
            name = "Kotlin, Coroutines & Kotlinx Serialization",
            group = "org.jetbrains.kotlin / kotlinx",
            licenseName = "Apache License 2.0",
            copyrightHolder = "JetBrains s.r.o. and Kotlin Contributors",
            description = "Kotlin language runtime, structured concurrency, and JSON/route serialization."
        ),
        OpenSourceLibraryNotice(
            name = "Firebase Android SDKs (Auth, Firestore, Storage, App Check, AI Logic)",
            group = "com.google.firebase.*",
            licenseName = "Apache License 2.0",
            copyrightHolder = "Google LLC",
            description = "Firebase authentication, database synchronization, cloud storage, App Check, and Gemini AI Logic client SDKs."
        ),
        OpenSourceLibraryNotice(
            name = "Dagger Hilt",
            group = "com.google.dagger:hilt-android",
            licenseName = "Apache License 2.0",
            copyrightHolder = "The Dagger Authors / Google LLC",
            description = "Compile-time dependency injection for Android and ViewModels."
        ),
        OpenSourceLibraryNotice(
            name = "Coil Compose",
            group = "io.coil-kt:coil-compose",
            licenseName = "Apache License 2.0",
            copyrightHolder = "Coil Contributors",
            description = "Asynchronous image loading for Jetpack Compose."
        ),
        OpenSourceLibraryNotice(
            name = "OkHttp, Retrofit & Moshi",
            group = "com.squareup.*",
            licenseName = "Apache License 2.0",
            copyrightHolder = "Square, Inc.",
            description = "HTTP networking, REST client abstractions, and JSON parsing."
        ),
        OpenSourceLibraryNotice(
            name = "Robolectric (Test Suite)",
            group = "org.robolectric:robolectric",
            licenseName = "MIT License",
            copyrightHolder = "Robolectric Contributors",
            description = "Local JVM Android unit testing framework."
        ),
        OpenSourceLibraryNotice(
            name = "JUnit 4 (Test Suite)",
            group = "junit:junit",
            licenseName = "Eclipse Public License 1.0",
            copyrightHolder = "JUnit Contributors",
            description = "Unit testing framework."
        )
    )
}
