/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import kotlin.math.cos
import kotlin.math.sin

fun openOwnerEmailClient(
    context: Context,
    subject: String = "TOLBD — Inquiry",
    body: String = ""
) {
    val mailtoUri = Uri.parse(TolbdBrandConfig.buildMailtoUri(subject = subject, body = body))
    val emailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(Intent.createChooser(emailIntent, "Contact ${TolbdBrandConfig.identity.ownerName}"))
    }.onFailure {
        Toast.makeText(
            context,
            "No email app found. Contact: ${TolbdBrandConfig.identity.contactEmail}",
            Toast.LENGTH_LONG
        ).show()
    }
}

@Composable
fun TolbdLegalBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val bgTop = if (myra.isDark) MaterialTheme.colorScheme.background else Color.White
    val bgBottom = if (myra.isDark) MaterialTheme.colorScheme.surface else Color(0xFFF6F9FF)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        myra.accentPrimary.copy(alpha = if (myra.isDark) 0.14f else 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.18f, size.height * 0.14f),
                    radius = size.maxDimension * 0.48f
                ),
                radius = size.maxDimension * 0.48f,
                center = Offset(size.width * 0.18f, size.height * 0.14f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        myra.accentTertiary.copy(alpha = if (myra.isDark) 0.14f else 0.09f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.24f),
                    radius = size.maxDimension * 0.45f
                ),
                radius = size.maxDimension * 0.45f,
                center = Offset(size.width * 0.85f, size.height * 0.24f)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
fun TolbdElevatedCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val myra = MaterialTheme.myraColors
    val shape = RoundedCornerShape(24.dp)
    val containerColor = if (myra.isDark) {
        MaterialTheme.colorScheme.surface
    } else {
        Color.White
    }
    val border = if (highlighted) {
        BorderStroke(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                listOf(
                    myra.accentPrimary.copy(alpha = 0.45f),
                    myra.accentTertiary.copy(alpha = 0.45f)
                )
            )
        )
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    val cardModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    Surface(
        modifier = cardModifier,
        shape = shape,
        color = containerColor,
        border = border,
        shadowElevation = if (myra.isDark) 3.dp else 4.dp,
        tonalElevation = if (myra.isDark) 2.dp else 0.dp
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            content = content
        )
    }
}

@Composable
fun TolbdBrandLogo(
    size: Dp = 104.dp,
    animated: Boolean = true,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val infiniteTransition = rememberInfiniteTransition(label = "tolbd_logo")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tolbd_pulse"
    )
    val scaleFactor = if (animated) pulse else 1f

    val blueAccent = myra.accentPrimary
    val purpleAccent = myra.accentTertiary

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = this.size.minDimension
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val outerRadius = minDim * 0.48f * scaleFactor

            // Soft blue-to-purple aura behind emblem
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        blueAccent.copy(alpha = 0.22f),
                        purpleAccent.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius
                ),
                radius = outerRadius,
                center = center
            )

            // Precision outer orbital ring
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(blueAccent.copy(alpha = 0.55f), purpleAccent.copy(alpha = 0.55f))
                ),
                radius = minDim * 0.43f,
                center = center,
                style = Stroke(width = minDim * 0.022f)
            )

            // Rounded jewel emblem core
            val cardSize = minDim * 0.68f
            val topLeft = Offset(center.x - cardSize / 2f, center.y - cardSize / 2f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(blueAccent, purpleAccent),
                    start = topLeft,
                    end = Offset(topLeft.x + cardSize, topLeft.y + cardSize)
                ),
                topLeft = topLeft,
                size = Size(cardSize, cardSize),
                cornerRadius = CornerRadius(minDim * 0.19f, minDim * 0.19f)
            )

            // Subtle inner glass highlight arc
            drawRoundRect(
                color = Color.White.copy(alpha = 0.28f),
                topLeft = Offset(topLeft.x + minDim * 0.02f, topLeft.y + minDim * 0.02f),
                size = Size(cardSize - minDim * 0.04f, cardSize - minDim * 0.04f),
                cornerRadius = CornerRadius(minDim * 0.17f, minDim * 0.17f),
                style = Stroke(width = minDim * 0.015f)
            )

            // Stylized precision "T" monogram path
            val tTopY = center.y - minDim * 0.13f
            val tBottomY = center.y + minDim * 0.16f
            val tHalfWidth = minDim * 0.16f
            val tPath = Path().apply {
                moveTo(center.x - tHalfWidth, tTopY)
                lineTo(center.x + tHalfWidth, tTopY)
                moveTo(center.x, tTopY)
                lineTo(center.x, tBottomY)
            }
            drawPath(
                path = tPath,
                color = Color.White,
                style = Stroke(
                    width = minDim * 0.068f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // Orbiting intelligence spark dot on upper-right orbital ring
            val angleRad = Math.toRadians(-38.0)
            val orbitR = minDim * 0.43f
            val dotCenter = Offset(
                center.x + (orbitR * cos(angleRad)).toFloat(),
                center.y + (orbitR * sin(angleRad)).toFloat()
            )
            drawCircle(
                color = Color.White,
                radius = minDim * 0.045f,
                center = dotCenter
            )
            drawCircle(
                color = purpleAccent,
                radius = minDim * 0.028f,
                center = dotCenter
            )
        }
    }
}

@Composable
fun TolbdOwnerProfileCard(
    identity: TolbdBrandIdentity = TolbdBrandConfig.identity,
    modifier: Modifier = Modifier,
    onContactClick: (() -> Unit)? = null
) {
    val myra = MaterialTheme.myraColors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    TolbdElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tolbd_owner_profile_card"),
        highlighted = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DEVELOPER & OWNER PROFILE",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = myra.accentPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = identity.ownerName,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
            StatusBadgePill(
                label = identity.ownershipType.uppercase(),
                accentColor = myra.accentTertiary
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(10.dp))

        OwnerMetaRow(
            icon = Icons.Rounded.Business,
            label = "Brand",
            value = identity.brandName,
            accent = myra.accentPrimary
        )
        OwnerMetaRow(
            icon = Icons.Rounded.Person,
            label = "Owner",
            value = identity.ownerName,
            accent = myra.accentTertiary
        )
        OwnerMetaRow(
            icon = Icons.Rounded.Badge,
            label = "Position",
            value = identity.ownerCardPosition,
            accent = myra.accentPrimary
        )
        OwnerMetaRow(
            icon = Icons.Rounded.VerifiedUser,
            label = "Ownership",
            value = identity.ownershipType,
            accent = myra.success
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Clickable email row with clipboard copy
        Surface(
            onClick = {
                if (onContactClick != null) {
                    onContactClick()
                } else {
                    openOwnerEmailClient(context)
                }
            },
            shape = RoundedCornerShape(16.dp),
            color = myra.accentPrimary.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, myra.accentPrimary.copy(alpha = 0.24f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tolbd_owner_email_row")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AlternateEmail,
                    contentDescription = null,
                    tint = myra.accentPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Contact",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = identity.contactEmail,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = myra.accentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(identity.contactEmail))
                        Toast.makeText(context, "Copied ${identity.contactEmail}", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy owner email",
                        tint = myra.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        MyraFloatingButton(
            text = "Email ${identity.ownerName}",
            icon = Icons.Rounded.Email,
            onClick = {
                if (onContactClick != null) {
                    onContactClick()
                } else {
                    openOwnerEmailClient(context)
                }
            },
            containerColor = myra.accentPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tolbd_contact_owner_cta")
        )
    }
}

@Composable
private fun OwnerMetaRow(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = accent.copy(alpha = 0.12f),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
fun TolbdCopyrightFooter(
    identity: TolbdBrandIdentity = TolbdBrandConfig.identity,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp, horizontal = 12.dp)
            .testTag("tolbd_copyright_footer"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier
                .widthIn(max = 220.dp)
                .padding(bottom = 14.dp)
        )
        identity.footerLines.forEachIndexed { index, line ->
            Text(
                text = line,
                style = if (index == 0) {
                    MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = if (index == 0) {
                    MaterialTheme.myraColors.accentPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center
            )
        }
    }
}
