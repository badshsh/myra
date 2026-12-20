/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Copyright
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.presentation.components.MyraFloatingActionPill
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors

@Composable
fun AboutTolbdScreen(
    viewModel: LegalViewModel,
    onBack: () -> Unit,
    onOpenLegalPage: (LegalSection) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val myra = MaterialTheme.myraColors
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val identity = uiState.identity
    val version = uiState.versionDetails

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    TolbdLegalBackdrop(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal Elevated Top Bar
            Surface(
                color = if (myra.isDark) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                } else {
                    Color.White.copy(alpha = 0.96f)
                },
                tonalElevation = if (myra.isDark) 2.dp else 0.dp,
                shadowElevation = if (myra.isDark) 2.dp else 2.dp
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
                            modifier = Modifier.testTag("about_tolbd_back_button")
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(
                                text = "About ${identity.brandName}",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${identity.platform} · ${identity.applicationType}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StatusBadgePill(
                            label = "v${version.versionName}",
                            accentColor = myra.accentPrimary
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Hero Official Brand Identity Card
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(260)) + slideInVertically(tween(280)) { it / 12 }
                ) {
                    TolbdElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tolbd_hero_brand_card"),
                        highlighted = true
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            TolbdBrandLogo(size = 112.dp, animated = true)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = identity.brandName,
                                style = MaterialTheme.typography.displaySmall.merge(
                                    TextStyle(
                                        fontWeight = FontWeight.ExtraBold,
                                        brush = Brush.linearGradient(
                                            listOf(myra.accentPrimary, myra.accentTertiary)
                                        )
                                    )
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = identity.tagline,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(18.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(16.dp))

                            Text(
                                text = "Founded and Owned by",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = identity.ownerName,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            StatusBadgePill(
                                label = identity.ownerStatus,
                                accentColor = myra.accentTertiary
                            )

                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Official Contact:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            MyraFloatingActionPill(
                                label = identity.contactEmail,
                                icon = Icons.Rounded.Email,
                                accentColor = myra.accentPrimary,
                                highlighted = true,
                                onClick = { openOwnerEmailClient(context) },
                                modifier = Modifier.testTag("about_tolbd_hero_email_chip")
                            )

                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = identity.copyrightNotice,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Application Specs Summary Card
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(280, delayMillis = 60))
                ) {
                    TolbdElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Application Overview",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            StatusBadgePill(
                                label = identity.platform.uppercase(),
                                accentColor = myra.accentPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OverviewSpecTile(
                                icon = Icons.Rounded.AutoAwesome,
                                label = "Application Type",
                                value = identity.applicationType,
                                accent = myra.accentPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            OverviewSpecTile(
                                icon = Icons.Rounded.Android,
                                label = "Assistant Release",
                                value = "${identity.assistantTitle} v${version.versionName}",
                                accent = myra.accentTertiary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Developer & Owner Profile Card
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(280, delayMillis = 100))
                ) {
                    TolbdOwnerProfileCard(
                        identity = identity,
                        onContactClick = { onOpenLegalPage(LegalSection.CONTACT_OWNER) }
                    )
                }

                // Legal & Information Menu (8 pages)
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(280, delayMillis = 140))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "LEGAL & INFORMATION MENU",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = myra.accentPrimary,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = if (myra.isDark) MaterialTheme.colorScheme.surface else Color.White,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = if (myra.isDark) 3.dp else 4.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                val menuItems = uiState.menuSections
                                menuItems.forEachIndexed { index, section ->
                                    LegalMenuRow(
                                        section = section,
                                        accent = accentForLegalSection(section),
                                        icon = iconForLegalSection(section),
                                        onClick = { onOpenLegalPage(section) }
                                    )
                                    if (index < menuItems.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                TolbdCopyrightFooter(identity = identity)
            }
        }
    }
}

@Composable
private fun OverviewSpecTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.18f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LegalMenuRow(
    section: LegalSection,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("legal_menu_${section.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.12f),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusBadgePill(label = section.shortBadge, accentColor = accent)
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = section.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Open ${section.title}",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun accentForLegalSection(section: LegalSection): Color {
    val myra = MaterialTheme.myraColors
    return when (section) {
        LegalSection.ABOUT_TOLBD -> myra.accentPrimary
        LegalSection.OWNERSHIP_INFO -> myra.accentTertiary
        LegalSection.COPYRIGHT_NOTICE -> myra.accentPrimary
        LegalSection.TERMS_CONDITIONS -> myra.accentSecondary
        LegalSection.PRIVACY_POLICY -> myra.success
        LegalSection.OPEN_SOURCE_LICENSES -> myra.accentTertiary
        LegalSection.CONTACT_OWNER -> myra.accentPrimary
        LegalSection.APP_VERSION -> myra.accentSecondary
    }
}

private fun iconForLegalSection(section: LegalSection): ImageVector = when (section) {
    LegalSection.ABOUT_TOLBD -> Icons.Rounded.Info
    LegalSection.OWNERSHIP_INFO -> Icons.Rounded.VerifiedUser
    LegalSection.COPYRIGHT_NOTICE -> Icons.Rounded.Copyright
    LegalSection.TERMS_CONDITIONS -> Icons.Rounded.Gavel
    LegalSection.PRIVACY_POLICY -> Icons.Rounded.PrivacyTip
    LegalSection.OPEN_SOURCE_LICENSES -> Icons.Rounded.Code
    LegalSection.CONTACT_OWNER -> Icons.Rounded.Email
    LegalSection.APP_VERSION -> Icons.Rounded.Badge
}
