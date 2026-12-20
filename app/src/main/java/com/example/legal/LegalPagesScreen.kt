/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Copyright
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun LegalPageHost(
    section: LegalSection,
    viewModel: LegalViewModel,
    onBack: () -> Unit,
    onOpenSection: (LegalSection) -> Unit,
    modifier: Modifier = Modifier
) {
    if (section == LegalSection.ABOUT_TOLBD) {
        AboutTolbdScreen(
            viewModel = viewModel,
            onBack = onBack,
            onOpenLegalPage = { next ->
                if (next != LegalSection.ABOUT_TOLBD) {
                    onOpenSection(next)
                }
            },
            modifier = modifier
        )
        return
    }

    BackHandler(onBack = onBack)

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    when (section) {
        LegalSection.OWNERSHIP_INFO -> OwnershipInformationPage(
            uiState = uiState,
            onBack = onBack,
            onOpenContact = { onOpenSection(LegalSection.CONTACT_OWNER) },
            modifier = modifier
        )
        LegalSection.COPYRIGHT_NOTICE -> CopyrightNoticePage(
            uiState = uiState,
            onBack = onBack,
            onOpenLicenses = { onOpenSection(LegalSection.OPEN_SOURCE_LICENSES) },
            modifier = modifier
        )
        LegalSection.TERMS_CONDITIONS -> TermsAndConditionsPage(
            uiState = uiState,
            onBack = onBack,
            onOpenContact = { onOpenSection(LegalSection.CONTACT_OWNER) },
            modifier = modifier
        )
        LegalSection.PRIVACY_POLICY -> PrivacyPolicyPage(
            uiState = uiState,
            onBack = onBack,
            onOpenContact = { onOpenSection(LegalSection.CONTACT_OWNER) },
            modifier = modifier
        )
        LegalSection.OPEN_SOURCE_LICENSES -> OpenSourceLicensesPage(
            uiState = uiState,
            onQueryChange = viewModel::updateLicenseQuery,
            onBack = onBack,
            modifier = modifier
        )
        LegalSection.CONTACT_OWNER -> ContactOwnerPage(
            uiState = uiState,
            onBack = onBack,
            modifier = modifier
        )
        LegalSection.APP_VERSION -> ApplicationVersionPage(
            uiState = uiState,
            onBack = onBack,
            onOpenOwnership = { onOpenSection(LegalSection.OWNERSHIP_INFO) },
            onOpenCopyright = { onOpenSection(LegalSection.COPYRIGHT_NOTICE) },
            modifier = modifier
        )
        LegalSection.ABOUT_TOLBD -> Unit
    }
}

@Composable
private fun LegalPageScaffold(
    title: String,
    subtitle: String,
    badgeLabel: String,
    identity: TolbdBrandIdentity,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val myra = MaterialTheme.myraColors
    TolbdLegalBackdrop(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = if (myra.isDark) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                } else {
                    Color.White.copy(alpha = 0.96f)
                },
                shadowElevation = 2.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MyraFloatingCircleButton(
                            onClick = onBack,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            size = 48.dp,
                            restingElevation = if (myra.isDark) 4.dp else 5.dp,
                            modifier = Modifier.testTag("legal_page_back_button")
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StatusBadgePill(label = badgeLabel, accentColor = myra.accentPrimary)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                content()
                TolbdCopyrightFooter(identity = identity)
            }
        }
    }
}

@Composable
private fun OwnershipInformationPage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    onOpenContact: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    LegalPageScaffold(
        title = LegalSection.OWNERSHIP_INFO.title,
        subtitle = "${uiState.identity.brandName} · ${uiState.identity.ownerName}",
        badgeLabel = "OFFICIAL",
        identity = uiState.identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ownership_notice_card"),
            highlighted = true
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = myra.accentPrimary
                )
                Text(
                    text = "OFFICIAL OWNERSHIP NOTICE",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = uiState.ownershipNotice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        TolbdOwnerProfileCard(
            identity = uiState.identity,
            onContactClick = onOpenContact
        )
    }
}

@Composable
private fun CopyrightNoticePage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    onOpenLicenses: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    LegalPageScaffold(
        title = LegalSection.COPYRIGHT_NOTICE.title,
        subtitle = uiState.identity.copyrightNotice,
        badgeLabel = "© ${uiState.identity.copyrightYear}",
        identity = uiState.identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("copyright_notice_hero"),
            highlighted = true
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Copyright,
                    contentDescription = null,
                    tint = myra.accentTertiary,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    Text(
                        text = uiState.identity.copyrightNotice,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Owned & Developed by ${uiState.identity.ownerName} (${uiState.identity.ownerStatus})",
                        style = MaterialTheme.typography.bodySmall,
                        color = myra.accentPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "OFFICIAL OWNERSHIP NOTICE",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = myra.accentTertiary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = uiState.ownershipNotice,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        uiState.copyrightSections.forEach { doc ->
            LegalSectionDocumentCard(doc = doc, accent = myra.accentPrimary)
        }

        MyraFloatingOutlinedButton(
            text = "View Third-Party Open Source Licenses",
            icon = Icons.Rounded.Code,
            onClick = onOpenLicenses,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun TermsAndConditionsPage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    onOpenContact: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    LegalPageScaffold(
        title = LegalSection.TERMS_CONDITIONS.title,
        subtitle = "${uiState.identity.brandName} · Effective ${uiState.identity.copyrightYear}",
        badgeLabel = "TERMS",
        identity = uiState.identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Gavel, contentDescription = null, tint = myra.accentPrimary)
                Text(
                    text = "Usage & Licensing Terms",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "These terms govern your personal use of the ${uiState.identity.brandName} ${uiState.identity.applicationType} on ${uiState.identity.platform}.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        uiState.termsSections.forEach { doc ->
            LegalSectionDocumentCard(doc = doc, accent = myra.accentSecondary)
        }

        MyraFloatingOutlinedButton(
            text = "Questions? Contact ${uiState.identity.ownerName}",
            icon = Icons.Rounded.Email,
            onClick = onOpenContact,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PrivacyPolicyPage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    onOpenContact: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    LegalPageScaffold(
        title = LegalSection.PRIVACY_POLICY.title,
        subtitle = "Data protection, user control & security",
        badgeLabel = "PRIVACY",
        identity = uiState.identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.PrivacyTip, contentDescription = null, tint = myra.success)
                Text(
                    text = "Your Privacy Matters",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${uiState.identity.brandName} isolates account profiles, encrypted device keys, and optional cloud history under strict user-scoped access controls.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        uiState.privacySections.forEach { doc ->
            LegalSectionDocumentCard(doc = doc, accent = myra.success)
        }

        MyraFloatingOutlinedButton(
            text = "Privacy Inquiries: ${uiState.identity.contactEmail}",
            icon = Icons.Rounded.Email,
            accentColor = myra.success,
            onClick = onOpenContact,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun OpenSourceLicensesPage(
    uiState: LegalUiState,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    LegalPageScaffold(
        title = LegalSection.OPEN_SOURCE_LICENSES.title,
        subtitle = "${uiState.allLicenses.size} third-party libraries attributed",
        badgeLabel = "THIRD-PARTY",
        identity = uiState.identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Text(
                text = "Third-Party Attribution Notice",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "All third-party libraries, SDKs, and external AI models remain owned by their respective copyright holders under their open-source or service licenses.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = uiState.licenseSearchQuery,
            onValueChange = onQueryChange,
            placeholder = { Text("Search libraries or licenses (e.g. Compose, Firebase, Apache)") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (uiState.licenseSearchQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = if (myra.isDark) MaterialTheme.colorScheme.surface else Color.White,
                unfocusedContainerColor = if (myra.isDark) MaterialTheme.colorScheme.surface else Color.White,
                focusedBorderColor = myra.accentPrimary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("oss_license_search_input")
        )

        if (uiState.filteredLicenses.isEmpty()) {
            TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("No matching libraries", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Try searching \"Apache\", \"MIT\", \"Firebase\", or \"Kotlin\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            uiState.filteredLicenses.forEach { lib ->
                TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = lib.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        StatusBadgePill(label = lib.licenseName, accentColor = myra.accentTertiary)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${lib.group} · © ${lib.copyrightHolder}",
                        style = MaterialTheme.typography.labelSmall,
                        color = myra.accentPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = lib.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContactOwnerPage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val identity = uiState.identity

    val topics = remember {
        listOf("General Inquiry", "App Support", "Licensing & Copyright", "Business & Feedback")
    }
    var selectedTopic by remember { mutableStateOf(topics.first()) }
    var customSubject by remember { mutableStateOf("") }
    var messageBody by remember { mutableStateOf("") }

    LegalPageScaffold(
        title = LegalSection.CONTACT_OWNER.title,
        subtitle = identity.contactEmail,
        badgeLabel = "DIRECT",
        identity = identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdOwnerProfileCard(
            identity = identity,
            onContactClick = {
                openOwnerEmailClient(
                    context = context,
                    subject = "${identity.brandName} — ${customSubject.ifBlank { selectedTopic }}",
                    body = messageBody
                )
            }
        )

        TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Send Message to ${identity.ownerName}",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Choose a topic and launch your preferred email application addressed to ${identity.contactEmail}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topics.forEach { topic ->
                    MyraFloatingChip(
                        selected = selectedTopic == topic,
                        onClick = { selectedTopic = topic },
                        label = topic
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = customSubject,
                onValueChange = { customSubject = it },
                label = { Text("Subject (Optional)") },
                placeholder = { Text("${identity.brandName} — $selectedTopic") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = messageBody,
                onValueChange = { messageBody = it },
                label = { Text("Message (Optional)") },
                placeholder = { Text("Write a brief note before opening your email client...") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(14.dp))

            MyraFloatingButton(
                text = "Open Email App",
                icon = Icons.Rounded.Email,
                onClick = {
                    val subject = "${identity.brandName} — ${customSubject.ifBlank { selectedTopic }}"
                    openOwnerEmailClient(
                        context = context,
                        subject = subject,
                        body = messageBody
                    )
                },
                containerColor = myra.accentPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("contact_owner_send_email_button")
            )

            Spacer(modifier = Modifier.height(8.dp))
            MyraFloatingOutlinedButton(
                text = "Copy ${identity.contactEmail}",
                icon = Icons.Rounded.ContentCopy,
                onClick = {
                    clipboard.setText(AnnotatedString(identity.contactEmail))
                    Toast.makeText(context, "Copied ${identity.contactEmail}", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ApplicationVersionPage(
    uiState: LegalUiState,
    onBack: () -> Unit,
    onOpenOwnership: () -> Unit,
    onOpenCopyright: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val identity = uiState.identity
    val version = uiState.versionDetails

    LegalPageScaffold(
        title = LegalSection.APP_VERSION.title,
        subtitle = "${identity.brandName} · ${identity.assistantTitle}",
        badgeLabel = "v${version.versionName}",
        identity = identity,
        onBack = onBack,
        modifier = modifier
    ) {
        TolbdElevatedCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TolbdBrandLogo(size = 86.dp, animated = false)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "${identity.brandName} · ${version.assistantName}",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Version ${version.versionName} (Build ${version.versionCode})",
                    style = MaterialTheme.typography.titleMedium,
                    color = myra.accentPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                StatusBadgePill(
                    label = "${version.platform.uppercase()} · ${version.applicationType.uppercase()}",
                    accentColor = myra.accentTertiary
                )
            }
        }

        TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Android, contentDescription = null, tint = myra.success)
                Text(
                    text = "Build & Runtime Specifications",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            VersionSpecRow("Official Brand", identity.brandName)
            VersionSpecRow("Application Owner", "${identity.ownerName} (${identity.ownerStatus})")
            VersionSpecRow("Assistant Name", version.assistantName)
            VersionSpecRow("Application Type", version.applicationType)
            VersionSpecRow("Platform", version.platform)
            VersionSpecRow("Version Name", version.versionName)
            VersionSpecRow("Version Code", version.versionCode.toString())
            VersionSpecRow("Application ID", version.applicationId)
            VersionSpecRow("Build Variant", version.buildType)
            VersionSpecRow("OS & API Level", "${version.androidVersion} (API ${version.apiLevel})")
            VersionSpecRow("Device", version.deviceSummary, showDivider = false)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MyraFloatingOutlinedButton(
                text = "Ownership",
                onClick = onOpenOwnership,
                modifier = Modifier.weight(1f)
            )
            MyraFloatingOutlinedButton(
                text = "Copyright",
                onClick = onOpenCopyright,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun VersionSpecRow(
    label: String,
    value: String,
    showDivider: Boolean = true
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun LegalSectionDocumentCard(
    doc: LegalDocumentSection,
    accent: Color
) {
    TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = doc.heading,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = accent
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = doc.body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
