/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.location.DeviceLocationSnapshot
import com.example.places.LocalPlacesBlock
import com.example.places.LocalPlacesRepository
import com.example.places.PlaceResultItem
import com.example.ui.theme.myraColors
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * ChatGPT-style animated live web search / live location banner shown while fetching real-time results.
 */
@Composable
fun LiveWebSearchAnimatedBanner(
    label: String,
    isLocationSearch: Boolean = false,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val accent = if (isLocationSearch) myra.success else myra.accentPrimary
    val infiniteTransition = rememberInfiniteTransition(label = "live_web_search_anim")

    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val shimmerAlpha by infiniteTransition.animateFloat(
        initialValue = 0.52f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = if (myra.isDark) 0.16f else 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.36f)),
        modifier = modifier.testTag("live_web_search_animated_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 2.2.dp.toPx()
                    val inset = strokePx / 2f
                    // Subtle full track ring
                    drawCircle(
                        color = accent.copy(alpha = 0.22f),
                        radius = (size.minDimension / 2f) - inset,
                        style = Stroke(width = strokePx)
                    )
                    // Sweeping orbital arc
                    drawArc(
                        color = accent,
                        startAngle = orbitAngle,
                        sweepAngle = 105f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    // Secondary counter-arc
                    drawArc(
                        color = myra.accentSecondary.copy(alpha = 0.72f),
                        startAngle = -orbitAngle * 0.8f + 180f,
                        sweepAngle = 48f,
                        useCenter = false,
                        topLeft = Offset(inset + 2f, inset + 2f),
                        size = Size(size.width - strokePx - 4f, size.height - strokePx - 4f),
                        style = Stroke(width = strokePx * 0.75f, cap = StrokeCap.Round)
                    )
                }
                Icon(
                    imageVector = if (isLocationSearch) Icons.Rounded.MyLocation else Icons.Rounded.Public,
                    contentDescription = if (isLocationSearch) "Searching live location" else "Searching the web",
                    tint = accent,
                    modifier = Modifier
                        .size(15.dp)
                        .scale(pulseScale)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = label.ifBlank {
                        if (isLocationSearch) "Finding nearby places..." else "Searching the web..."
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = shimmerAlpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isLocationSearch) "Live GPS & OpenStreetMap" else "Live web results",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Compact Live GPS location toggle/refresh chip for the chat composer mode strip.
 */
@Composable
fun LiveLocationComposerPill(
    isActive: Boolean,
    isFetching: Boolean,
    locationLabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val activeColor = myra.success
    val containerColor = when {
        isActive -> activeColor.copy(alpha = if (myra.isDark) 0.20f else 0.14f)
        else -> MaterialTheme.colorScheme.surface.copy(alpha = if (myra.isDark) 0.72f else 0.90f)
    }
    val borderColor = if (isActive) activeColor.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant

    val pulse = rememberInfiniteTransition(label = "live_gps_dot")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gps_dot_alpha"
    )

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("chat_live_location_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when {
                isFetching -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = myra.accentPrimary
                    )
                }
                isActive -> {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(activeColor.copy(alpha = dotAlpha))
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Enable live location",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Text(
                text = when {
                    isFetching -> "Locating..."
                    isActive && !locationLabel.isNullOrBlank() -> locationLabel.substringBefore(",").take(16)
                    isActive -> "Live GPS"
                    else -> "Location"
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (isActive) activeColor else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Full ChatGPT-style Places section embedded inside an assistant chat message:
 * optional bold heading, rounded inline OpenStreetMap card with floating pills + preview card,
 * and numbered place cards with tappable photos, clickable phone numbers, and directions.
 */
@Composable
fun PlacesMessageSection(
    block: LocalPlacesBlock,
    onOpenImage: (uri: String, caption: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedPlaceId by remember(block.places) {
        mutableStateOf(block.places.firstOrNull()?.id)
    }
    var showExpandedMap by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_places_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (block.title.isNotBlank()) {
            Text(
                text = block.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        InlineChatPlacesMapCard(
            block = block,
            selectedPlaceId = selectedPlaceId,
            onSelectPlace = { selectedPlaceId = it.id },
            onExpandMap = { showExpandedMap = true },
            onOpenImage = onOpenImage
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            block.places.forEachIndexed { index, place ->
                LocalPlaceListCard(
                    index = index,
                    place = place,
                    isSelected = place.id == selectedPlaceId,
                    onSelect = { selectedPlaceId = place.id },
                    onOpenImage = onOpenImage,
                    onOpenDirections = { openPlaceDirections(context, place) },
                    onCallPhone = { openPhoneDialer(context, place.phone) }
                )
            }
        }
    }

    if (showExpandedMap) {
        ExpandedPlacesMapDialog(
            block = block,
            initialSelectedId = selectedPlaceId,
            onOpenImage = onOpenImage,
            onDismiss = { showExpandedMap = false }
        )
    }
}

@Composable
private fun InlineChatPlacesMapCard(
    block: LocalPlacesBlock,
    selectedPlaceId: String?,
    onSelectPlace: (PlaceResultItem) -> Unit,
    onExpandMap: () -> Unit,
    onOpenImage: (uri: String, caption: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    var showAttribution by remember { mutableStateOf(false) }
    val selectedPlace = remember(block.places, selectedPlaceId) {
        block.places.firstOrNull { it.id == selectedPlaceId } ?: block.places.firstOrNull()
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (myra.isDark) Color(0xFF141B29) else Color(0xFFEAF0F6),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(290.dp)
            .testTag("chat_places_inline_map")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            OsmMapCanvasLayer(
                centerLat = block.centerLat,
                centerLng = block.centerLng,
                zoom = block.zoomLevel,
                panOffset = Offset.Zero,
                scaleFactor = 1f,
                userLat = block.userLat,
                userLng = block.userLng,
                places = block.places,
                selectedPlaceId = selectedPlace?.id,
                onSelectPlace = onSelectPlace,
                bottomSafePaddingDp = 92f
            )

            // Subtle neutral tint wash so floating white pills stand out cleanly
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (myra.isDark) Color(0xFF0A1020).copy(alpha = 0.24f)
                        else Color.White.copy(alpha = 0.08f)
                    )
            )

            // Top-left attribution info button (48dp touch target)
            IconButton(
                onClick = { showAttribution = true },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(48.dp)
                    .testTag("chat_map_info_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.94f),
                    shadowElevation = 3.dp,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Map attribution info",
                            tint = Color(0xFF1F2937),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Top-right expand map button (48dp touch target)
            IconButton(
                onClick = onExpandMap,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(48.dp)
                    .testTag("chat_map_expand_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.94f),
                    shadowElevation = 3.dp,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Expand interactive map",
                            tint = Color(0xFF1F2937),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Floating bottom preview card inside the map
            selectedPlace?.let { place ->
                AnimatedContent(
                    targetState = place,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    label = "map_preview_card_anim"
                ) { current ->
                    MapBottomPreviewCard(
                        place = current,
                        onOpenDirections = { openPlaceDirections(context, current) },
                        onOpenImage = {
                            if (current.imageUrl.isNotBlank()) {
                                onOpenImage(current.imageUrl, current.name)
                            } else {
                                openPlaceDirections(context, current)
                            }
                        }
                    )
                }
            }
        }
    }

    if (showAttribution) {
        AlertDialog(
            onDismissRequest = { showAttribution = false },
            title = { Text("Live Map Data") },
            text = {
                Text(
                    "Map tiles and place listings are loaded live from OpenStreetMap contributors " +
                        "(Nominatim & Overpass API). Coordinates and details reflect real public entries."
                )
            },
            confirmButton = {
                TextButton(onClick = { showAttribution = false }) {
                    Text("OK")
                }
            }
        )
    }
}

@Composable
private fun OsmMapCanvasLayer(
    centerLat: Double,
    centerLng: Double,
    zoom: Int,
    panOffset: Offset,
    scaleFactor: Float,
    userLat: Double?,
    userLng: Double?,
    places: List<PlaceResultItem>,
    selectedPlaceId: String?,
    onSelectPlace: (PlaceResultItem) -> Unit,
    bottomSafePaddingDp: Float = 96f
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    val density = LocalDensity.current
    val tilePx = 256f * scaleFactor

    // Gentle dark-mode tint matrix so OSM tiles look pleasant in dark theme without extra API keys
    val tileColorFilter = remember(myra.isDark) {
        if (myra.isDark) {
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -0.82f, 0f, 0f, 0f, 225f,
                        0f, -0.82f, 0f, 0f, 232f,
                        0f, 0f, -0.78f, 0f, 240f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        } else {
            null
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val bottomPadPx = with(density) { bottomSafePaddingDp.dp.toPx() }
        val topPadPx = with(density) { 44.dp.toPx() }
        val sidePadPx = with(density) { 28.dp.toPx() }

        val (centerWorldX, centerWorldY) = LocalPlacesRepository.latLngToWorldPx(centerLat, centerLng, zoom)
        val effCenterX = centerWorldX - panOffset.x / scaleFactor
        val effCenterY = centerWorldY - panOffset.y / scaleFactor

        val minTileX = floor((effCenterX - (widthPx / 2f) / scaleFactor) / 256.0).toInt()
        val maxTileX = ceil((effCenterX + (widthPx / 2f) / scaleFactor) / 256.0).toInt()
        val minTileY = floor((effCenterY - (heightPx / 2f) / scaleFactor) / 256.0).toInt()
        val maxTileY = ceil((effCenterY + (heightPx / 2f) / scaleFactor) / 256.0).toInt()
        val tileDp = with(density) { tilePx.toDp() }

        // Tile grid
        for (ty in minTileY..maxTileY) {
            for (tx in minTileX..maxTileX) {
                val url = LocalPlacesRepository.tileUrl(zoom, tx, ty)
                val screenX = (tx * 256.0 - effCenterX) * scaleFactor + widthPx / 2f
                val screenY = (ty * 256.0 - effCenterY) * scaleFactor + heightPx / 2f
                val tileRequest = remember(url) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .addHeader("User-Agent", LocalPlacesRepository.OSM_USER_AGENT)
                        .crossfade(false)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = tileRequest,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    colorFilter = tileColorFilter,
                    modifier = Modifier
                        .offset { IntOffset(screenX.roundToInt(), screenY.roundToInt()) }
                        .size(tileDp + 1.dp)
                )
            }
        }

        // Pulsing live GPS blue dot if user coordinate is available
        if (userLat != null && userLng != null) {
            val (ux, uy) = LocalPlacesRepository.latLngToWorldPx(userLat, userLng, zoom)
            val screenUx = ((ux - effCenterX) * scaleFactor + widthPx / 2f).toFloat()
            val screenUy = ((uy - effCenterY) * scaleFactor + heightPx / 2f).toFloat()
            if (screenUx in -20f..(widthPx + 20f) && screenUy in -20f..(heightPx + 20f)) {
                LiveUserGpsDot(
                    modifier = Modifier.offset {
                        IntOffset((screenUx - 18f).roundToInt(), (screenUy - 18f).roundToInt())
                    }
                )
            }
        }

        // Selectable floating white pill markers at real projected lat/lng positions
        places.forEachIndexed { idx, place ->
            val (px, py) = LocalPlacesRepository.latLngToWorldPx(place.latitude, place.longitude, zoom)
            val rawX = ((px - effCenterX) * scaleFactor + widthPx / 2f).toFloat()
            val rawY = ((py - effCenterY) * scaleFactor + heightPx / 2f).toFloat()
            val clampedX = rawX.coerceIn(sidePadPx, (widthPx - sidePadPx).coerceAtLeast(sidePadPx))
            val clampedY = rawY.coerceIn(topPadPx, (heightPx - bottomPadPx).coerceAtLeast(topPadPx))
            val isSelected = place.id == selectedPlaceId

            val pillLabel = place.distanceKm?.let { DeviceLocationSnapshot.formatDistance(it) }
                ?: "${idx + 1}"

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (clampedX - with(density) { 28.dp.toPx() }).roundToInt(),
                            (clampedY - with(density) { 24.dp.toPx() }).roundToInt()
                        )
                    }
                    .minimumInteractiveComponentSize()
                    .clickable { onSelectPlace(place) },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) Color(0xFF0F172A) else Color.White,
                    border = BorderStroke(
                        width = if (isSelected) 1.8.dp else 1.dp,
                        color = if (isSelected) myra.accentPrimary else Color(0xFFD5DCE5)
                    ),
                    shadowElevation = if (isSelected) 6.dp else 3.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = iconForCategory(place.categoryLabel),
                            contentDescription = place.name,
                            tint = if (isSelected) Color.White else Color(0xFF111827),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (isSelected) Color.White else Color(0xFF111827),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveUserGpsDot(modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "gps_blue_dot")
    val ringScale by pulse.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gps_ring_scale"
    )
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gps_ring_alpha"
    )
    Box(
        modifier = modifier.size(36.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .scale(ringScale)
                .clip(CircleShape)
                .background(Color(0xFF2563EB).copy(alpha = ringAlpha))
        )
        Surface(
            shape = CircleShape,
            color = Color(0xFF2563EB),
            border = BorderStroke(2.5.dp, Color.White),
            shadowElevation = 3.dp,
            modifier = Modifier.size(14.dp)
        ) {}
    }
}

@Composable
private fun MapBottomPreviewCard(
    place: PlaceResultItem,
    onOpenDirections: () -> Unit,
    onOpenImage: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        onClick = onOpenDirections,
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_map_preview_card")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PlaceThumbnailBox(
                place = place,
                sizeDp = 58,
                cornerDp = 12,
                onClick = onOpenImage
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = place.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFF0F172A),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildList {
                    place.distanceKm?.let { add(DeviceLocationSnapshot.formatDistance(it)) }
                    if (place.categoryLabel.isNotBlank()) add(place.categoryLabel)
                }.joinToString(" · ")
                Text(
                    text = subtitle.ifBlank { place.area.ifBlank { "Location" } },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF475569),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusText = when {
                    place.openingHours.isNotBlank() -> place.openingHours
                    place.phone.isNotBlank() -> place.phone
                    else -> "Tap for directions"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (place.openingHours.isNotBlank()) Color(0xFF15803D) else Color(0xFF2563EB),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = { openPlaceDirections(context, place) },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Directions,
                    contentDescription = "Open directions to ${place.name}",
                    tint = Color(0xFF0F172A)
                )
            }
        }
    }
}

@Composable
private fun LocalPlaceListCard(
    index: Int,
    place: PlaceResultItem,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onOpenImage: (uri: String, caption: String) -> Unit,
    onOpenDirections: () -> Unit,
    onCallPhone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) {
            myra.accentPrimary.copy(alpha = if (myra.isDark) 0.10f else 0.06f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = if (myra.isDark) 0.72f else 0.96f)
        },
        border = BorderStroke(
            width = if (isSelected) 1.4.dp else 1.dp,
            color = if (isSelected) myra.accentPrimary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("chat_place_card_$index")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            PlaceThumbnailBox(
                place = place,
                sizeDp = 100,
                cornerDp = 14,
                onClick = {
                    if (place.imageUrl.isNotBlank()) {
                        onOpenImage(place.imageUrl, place.name)
                    } else {
                        onOpenDirections()
                    }
                }
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "${index + 1}. ${place.name}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val locationLine = place.address.ifBlank { place.area }
                if (locationLine.isNotBlank()) {
                    Text(
                        text = locationLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (place.phone.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onCallPhone)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Call,
                            contentDescription = "Call ${place.name}",
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "ফোন: ${place.phone}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = myra.success.copy(alpha = if (myra.isDark) 0.22f else 0.16f)
                    ) {
                        Text(
                            text = place.categoryLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (myra.isDark) Color(0xFF6EE7B7) else Color(0xFF14532D),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 140.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Surface(
                        onClick = onOpenDirections,
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("chat_place_directions_button_$index")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Directions,
                                contentDescription = "Directions to ${place.name}",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = place.distanceKm?.let { DeviceLocationSnapshot.formatDistance(it) } ?: "Map",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceThumbnailBox(
    place: PlaceResultItem,
    sizeDp: Int,
    cornerDp: Int,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val myra = MaterialTheme.myraColors
    val safeImageUrl = remember(place.imageUrl) { LocalPlacesRepository.sanitizeHttpUrl(place.imageUrl) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(cornerDp.dp),
        color = myra.accentPrimary.copy(alpha = if (myra.isDark) 0.16f else 0.10f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(sizeDp.dp)
            .testTag("chat_place_thumbnail_${place.id}")
    ) {
        if (safeImageUrl.isNotBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(safeImageUrl)
                    .addHeader("User-Agent", LocalPlacesRepository.OSM_USER_AGENT)
                    .crossfade(true)
                    .build(),
                contentDescription = place.name,
                contentScale = ContentScale.Crop,
                loading = {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                },
                error = {
                    PlaceCategoryPlaceholder(place.categoryLabel)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            PlaceCategoryPlaceholder(place.categoryLabel)
        }
    }
}

@Composable
private fun PlaceCategoryPlaceholder(categoryLabel: String) {
    val myra = MaterialTheme.myraColors
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = iconForCategory(categoryLabel),
                contentDescription = categoryLabel,
                tint = myra.accentPrimary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = "Map",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ExpandedPlacesMapDialog(
    block: LocalPlacesBlock,
    initialSelectedId: String?,
    onOpenImage: (uri: String, caption: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedPlaceId by remember(block.places, initialSelectedId) {
        mutableStateOf(initialSelectedId ?: block.places.firstOrNull()?.id)
    }
    var zoom by remember(block.zoomLevel) { mutableIntStateOf(block.zoomLevel) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var pinchScale by remember { mutableFloatStateOf(1f) }
    val selectedPlace = block.places.firstOrNull { it.id == selectedPlaceId } ?: block.places.firstOrNull()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(zoom) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        panOffset += pan
                        val next = (pinchScale * gestureZoom).coerceIn(0.8f, 2.2f)
                        if (next >= 1.7f && zoom < 18) {
                            zoom += 1
                            pinchScale = 1f
                        } else if (next <= 0.85f && zoom > 4) {
                            zoom -= 1
                            pinchScale = 1f
                        } else {
                            pinchScale = next
                        }
                    }
                }
                .testTag("expanded_places_map_dialog")
        ) {
            OsmMapCanvasLayer(
                centerLat = block.centerLat,
                centerLng = block.centerLng,
                zoom = zoom,
                panOffset = panOffset,
                scaleFactor = 1f,
                userLat = block.userLat,
                userLng = block.userLng,
                places = block.places,
                selectedPlaceId = selectedPlace?.id,
                onSelectPlace = { selectedPlaceId = it.id },
                bottomSafePaddingDp = 165f
            )

            // Top header overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.96f),
                    shadowElevation = 4.dp
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("expanded_map_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close map",
                            tint = Color(0xFF0F172A)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.96f),
                    shadowElevation = 4.dp
                ) {
                    Text(
                        text = block.areaLabel.ifBlank { "Live Map" },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF0F172A),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.size(48.dp))
            }

            // Right-side Zoom controls
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.96f), shadowElevation = 4.dp) {
                    IconButton(
                        onClick = { if (zoom < 18) zoom += 1 },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Zoom in", tint = Color(0xFF0F172A))
                    }
                }
                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.96f), shadowElevation = 4.dp) {
                    IconButton(
                        onClick = { if (zoom > 4) zoom -= 1 },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Zoom out", tint = Color(0xFF0F172A))
                    }
                }
            }

            // Bottom place detail sheet
            selectedPlace?.let { place ->
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaceThumbnailBox(
                                place = place,
                                sizeDp = 64,
                                cornerDp = 12,
                                onClick = {
                                    if (place.imageUrl.isNotBlank()) {
                                        onOpenImage(place.imageUrl, place.name)
                                    } else {
                                        openPlaceDirections(context, place)
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = place.address.ifBlank { place.categoryLabel },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = { openPlaceDirections(context, place) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 11.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Directions, contentDescription = "Directions", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Directions", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                            if (place.phone.isNotBlank()) {
                                Surface(
                                    onClick = { openPhoneDialer(context, place.phone) },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Call, contentDescription = "Call", modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Call", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            if (LocalPlacesRepository.sanitizeHttpUrl(place.website).isNotBlank()) {
                                IconButton(
                                    onClick = { openPlaceWebsite(context, place.website) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Language, contentDescription = "Open website")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun iconForCategory(categoryLabel: String): ImageVector {
    val lc = categoryLabel.lowercase(Locale.ROOT)
    return when {
        lc.contains("print") || lc.contains("copy") || lc.contains("stationery") -> Icons.Rounded.Print
        lc.contains("restaurant") || lc.contains("cafe") || lc.contains("bakery") || lc.contains("food") -> Icons.Rounded.Restaurant
        lc.contains("pharmacy") || lc.contains("chemist") || lc.contains("drug") -> Icons.Rounded.LocalPharmacy
        lc.contains("hospital") || lc.contains("clinic") || lc.contains("doctor") -> Icons.Rounded.LocalHospital
        lc.contains("shop") || lc.contains("store") || lc.contains("market") || lc.contains("mall") -> Icons.Rounded.Storefront
        lc.contains("place") -> Icons.Rounded.Place
        else -> Icons.Rounded.LocationOn
    }
}

private fun openPlaceDirections(context: Context, place: PlaceResultItem) {
    val geoUri = Uri.parse(
        "geo:${place.latitude},${place.longitude}?q=${place.latitude},${place.longitude}(${Uri.encode(place.name)})"
    )
    val webFallback = Uri.parse(
        "https://www.openstreetmap.org/?mlat=${place.latitude}&mlon=${place.longitude}#map=16/${place.latitude}/${place.longitude}"
    )
    val opened = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
        true
    }.getOrDefault(false)
    if (!opened) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, webFallback))
        }.onFailure {
            Toast.makeText(context, "Could not open maps app on this device.", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun openPhoneDialer(context: Context, rawPhone: String) {
    val sanitized = rawPhone.replace(Regex("[^0-9+#*]"), "")
    if (sanitized.isBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized")))
    }.onFailure {
        Toast.makeText(context, "Could not open dialer.", Toast.LENGTH_SHORT).show()
    }
}

private fun openPlaceWebsite(context: Context, rawUrl: String) {
    val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(rawUrl)
    if (safeUrl.isBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
    }.onFailure {
        Toast.makeText(context, "Could not open website.", Toast.LENGTH_SHORT).show()
    }
}
