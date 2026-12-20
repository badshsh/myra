package com.example.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.social.FacebookAccessibilityDelegate
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Android AccessibilityService enabling MYRA Screen Analysis and Voice Mode automation
 * (reading active screen content, YouTube control, and voice-driven Facebook automation).
 */
class MyraAccessibilityService : AccessibilityService() {

    private val facebookDelegate: FacebookAccessibilityDelegate by lazy {
        FacebookAccessibilityDelegate(this)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "MYRA Accessibility Service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        runCatching {
            val pkg = event?.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                lastObservedPackage = pkg
                if (pkg != packageName) {
                    val now = System.currentTimeMillis()
                    if (now - lastSnapshotCaptureAtMs >= SNAPSHOT_THROTTLE_MS) {
                        val root = rootInActiveWindow
                        if (root != null) {
                            val rootPkg = root.packageName?.toString().orEmpty().ifBlank { pkg }
                            if (rootPkg != packageName) {
                                lastSnapshotCaptureAtMs = now
                                lastExternalSnapshot = buildSnapshotFromRoot(root, isExternalApp = true)
                            }
                        }
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Accessibility event inspection skipped: ${err.message}")
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "MYRA Accessibility Service interrupted")
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun captureScreenSnapshot(preferRecentExternal: Boolean = true): ScreenSnapshot? {
        testSnapshotOverride?.invoke()?.let { return it }
        val root = rootInActiveWindow?.also { runCatching { it.refresh() } }
        val activePkg = runCatching { root?.packageName?.toString().orEmpty() }.getOrDefault("")
        val recentExternal = lastExternalSnapshot
        val now = System.currentTimeMillis()
        val isRecentExternalFresh = recentExternal != null && now - recentExternal.capturedAtMs <= RECENT_EXTERNAL_WINDOW_MS
        if (preferRecentExternal &&
            (root == null || activePkg == packageName) &&
            isRecentExternalFresh
        ) {
            return recentExternal
        }
        if (root != null) {
            return buildSnapshotFromRoot(
                root = root,
                isExternalApp = activePkg.isNotBlank() && activePkg != packageName
            )
        }
        return recentExternal?.takeIf { isRecentExternalFresh } ?: ScreenContextAnalyzer.latestAssistSnapshot
    }

    suspend fun captureScreenBitmapIfSupported(timeoutMs: Long = 2200L): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont: CancellableContinuation<Bitmap?> ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val bmp = try {
                                    val buffer = screenshot.hardwareBuffer
                                    val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                    val software = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                    hwBitmap?.recycle()
                                    buffer.close()
                                    software
                                } catch (e: Exception) {
                                    Log.w(TAG, "HardwareBuffer screenshot decode failed: ${e.message}")
                                    null
                                }
                                if (cont.isActive) cont.resume(bmp)
                            }

                            override fun onFailure(errorCode: Int) {
                                Log.w(TAG, "takeScreenshot failed with error code $errorCode")
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "takeScreenshot threw exception: ${e.message}")
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun buildSnapshotFromRoot(
        root: AccessibilityNodeInfo,
        isExternalApp: Boolean
    ): ScreenSnapshot {
        val pkg = root.packageName?.toString().orEmpty().ifBlank { "active.window" }
        val appLabel = ScreenContextAnalyzer.resolveAppLabel(this, pkg)
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(1).toFloat()
        val screenH = metrics.heightPixels.coerceAtLeast(1).toFloat()
        val rawNodes = collectNodesWithContainerMeta(root).map { (node, depth, containerHint) ->
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString().orEmpty()
            } else {
                ""
            }
            val rect = Rect()
            runCatching { node.getBoundsInScreen(rect) }
            val hasBounds = rect.right > rect.left && rect.bottom > rect.top && rect.right > 0 && rect.bottom > 0
            val cxPct = if (hasBounds) (((rect.left + rect.right) / 2f) / screenW * 100f).coerceIn(0f, 100f) else -1f
            val cyPct = if (hasBounds) (((rect.top + rect.bottom) / 2f) / screenH * 100f).coerceIn(0f, 100f) else -1f
            RawScreenNode(
                text = node.text?.toString().orEmpty(),
                contentDescription = node.contentDescription?.toString().orEmpty(),
                hint = hint,
                viewId = node.viewIdResourceName.orEmpty(),
                className = node.className?.toString().orEmpty(),
                isClickable = node.isClickable,
                isEditable = node.isEditable,
                isPassword = node.isPassword,
                isVisible = node.isVisibleToUser,
                left = if (hasBounds) rect.left else 0,
                top = if (hasBounds) rect.top else 0,
                right = if (hasBounds) rect.right else 0,
                bottom = if (hasBounds) rect.bottom else 0,
                centerXPercent = cxPct,
                centerYPercent = cyPct,
                isScrollable = node.isScrollable,
                isChecked = node.isChecked,
                isSelected = node.isSelected,
                isEnabled = node.isEnabled,
                depth = depth,
                containerHint = containerHint
            )
        }
        return ScreenContextAnalyzer.extractFromRawNodes(
            nodes = rawNodes,
            packageName = pkg,
            appLabel = appLabel,
            isExternalApp = isExternalApp,
            capturedAtMs = System.currentTimeMillis()
        )
    }

    fun isFacebookActive(): Boolean = facebookDelegate.isFacebookActive()

    fun isYouTubeActive(): Boolean {
        return findYouTubeRootWindow() != null
    }

    private fun findYouTubeRootWindow(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        if (activeRoot != null && isYouTubeWindow(activeRoot)) {
            return activeRoot
        }
        val windowList = runCatching { windows }.getOrNull().orEmpty().asReversed()
        for (window in windowList) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (isYouTubeWindow(root)) return root
        }
        return null
    }

    suspend fun createPost(
        postText: String,
        attachLatestPhoto: Boolean = false,
        autoPublish: Boolean = true,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.createPost(
        postText = postText,
        attachLatestPhoto = attachLatestPhoto,
        autoPublish = autoPublish,
        checkStop = checkStop
    )

    suspend fun likeCurrentPost(checkStop: () -> Unit = {}): DeviceActionResult =
        facebookDelegate.likeCurrentPost(checkStop)

    suspend fun reactToCurrentPost(
        reaction: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.reactToCurrentPost(reaction, checkStop)

    suspend fun commentOnCurrentPost(
        commentText: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.commentOnCurrentPost(commentText, checkStop)

    suspend fun likeAndCommentCurrentPost(
        commentText: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        val likeRes = facebookDelegate.likeCurrentPost(checkStop)
        delay(350L)
        checkStop()
        val commentRes = facebookDelegate.commentOnCurrentPost(commentText, checkStop)
        val combinedSuccess = likeRes.success && commentRes.success
        return DeviceActionResult(
            success = combinedSuccess,
            verifiedState = "${likeRes.verifiedState}+${commentRes.verifiedState}",
            requiresUserAction = likeRes.requiresUserAction || commentRes.requiresUserAction,
            message = "${likeRes.message} ${commentRes.message}".trim()
        )
    }

    suspend fun shareCurrentPost(
        caption: String = "",
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.shareCurrentPost(caption, checkStop)

    suspend fun openProfileOrPage(
        targetName: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.openProfileOrPage(targetName, checkStop)

    suspend fun discoverProfilePosts(
        limit: Int = 5,
        maxScrolls: Int = 4,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.discoverProfilePosts(limit, maxScrolls, checkStop)

    suspend fun findPostAndOpenComments(
        query: String = "",
        preferNonPinned: Boolean = false,
        maxScrolls: Int = 5,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.findPostAndOpenComments(query, preferNonPinned, maxScrolls, checkStop)

    suspend fun replyToFacebookComment(
        replyText: String,
        targetCommentQuery: String = "",
        postQuery: String = "",
        preferNonPinned: Boolean = false,
        maxScrolls: Int = 4,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.replyToComment(
        replyText = replyText,
        targetCommentQuery = targetCommentQuery,
        postQuery = postQuery,
        preferNonPinned = preferNonPinned,
        maxScrolls = maxScrolls,
        checkStop = checkStop
    )

    suspend fun searchFacebook(
        query: String,
        openFirstResult: Boolean = false,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.searchFacebook(query, openFirstResult, checkStop)

    suspend fun readVisibleNotifications(
        limit: Int = 6,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.readVisibleNotifications(limit, checkStop)

    suspend fun navigateFeed(
        destination: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult = facebookDelegate.navigateFeed(destination, checkStop)

    fun scrollFeedNext(): DeviceActionResult = facebookDelegate.scrollFeedDirection(forward = true)

    fun scrollFeedPrevious(): DeviceActionResult = facebookDelegate.scrollFeedDirection(forward = false)

    suspend fun controlYouTube(action: String, query: String = ""): DeviceActionResult {
        val normalized = action.trim().lowercase()
        val cleanQuery = query.trim()
        var root = findYouTubeRootWindow()
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "youtube_not_visible",
                requiresUserAction = true,
                message = "YouTube is not currently open on screen."
            )

        if (normalized == "next_short" || normalized == "scroll_down" || normalized == "next_reel") {
            val metrics = resources.displayMetrics
            val centerX = metrics.widthPixels / 2f
            val path = Path().apply {
                moveTo(centerX, metrics.heightPixels * 0.76f)
                lineTo(centerX, metrics.heightPixels * 0.24f)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
                .build()
            val ok = dispatchGesture(gesture, null, null)
            return if (ok) {
                DeviceActionResult(true, "youtube_next_short", "Swiped to the next YouTube Short.")
            } else {
                DeviceActionResult(false, "youtube_scroll_failed", "Could not swipe to the next YouTube Short.")
            }
        }

        if (normalized == "play_first_result" || normalized == "open_first_video" || normalized == "play_matching_video") {
            var selectedCandidate: YouTubeVideoCandidate? = null
            var sawSponsoredOnly = false
            var scrollAttempt = 0
            while (scrollAttempt <= 3 && selectedCandidate == null) {
                repeat(if (scrollAttempt == 0) 6 else 2) { attempt ->
                    val currentRoot = findYouTubeRootWindow() ?: root
                    val candidates = collectYouTubeVideoCandidates(currentRoot)
                    sawSponsoredOnly = candidates.isNotEmpty() && candidates.all { it.isSponsored }
                    selectedCandidate = selectBestYouTubeCandidate(candidates, cleanQuery)
                    if (selectedCandidate != null) return@repeat
                    if (attempt < 5) delay(380L)
                }
                if (selectedCandidate == null && scrollAttempt < 3) {
                    scrollScreenDirection("down")
                    delay(420L)
                }
                scrollAttempt++
            }

            val picked = selectedCandidate
                ?: return DeviceActionResult(
                    success = false,
                    verifiedState = if (sawSponsoredOnly) "youtube_only_ads_visible" else "youtube_video_not_found",
                    message = if (sawSponsoredOnly) {
                        "Scrolled past sponsored YouTube ads, but could not find a matching organic video for '${cleanQuery.ifBlank { "your request" }}'."
                    } else {
                        "Opened YouTube results, but couldn't find a matching playable video for '${cleanQuery.ifBlank { "your request" }}'."
                    }
                )
            val clicked = performClickOrTapAwaiting(picked.node)
            if (!clicked) {
                return DeviceActionResult(false, "youtube_click_failed", "Found '${picked.label}' on YouTube, but tapping it did not open playback.")
            }
            var playerOpened = false
            repeat(3) { attempt ->
                delay(if (attempt == 0) 650L else 450L)
                val afterRoot = findYouTubeRootWindow() ?: root
                if (isYouTubePlayerVisible(afterRoot)) {
                    playerOpened = true
                    return@repeat
                }
            }
            return if (playerOpened) {
                DeviceActionResult(
                    success = true,
                    verifiedState = "youtube_player_opened",
                    message = "Playing '${picked.label.take(90)}' on YouTube."
                )
            } else {
                DeviceActionResult(
                    success = false,
                    verifiedState = "youtube_playback_unverified",
                    requiresUserAction = true,
                    message = "Tapped '${picked.label.take(90)}' on YouTube, but could not verify that video playback started."
                )
            }
        }

        var target = findYouTubeActionNode(root, normalized)
        if (target == null && normalized in YOUTUBE_OVERLAY_ACTIONS) {
            // Tap player surface once to reveal hidden playback / fullscreen overlay buttons
            tapYouTubePlayerArea()
            delay(380L)
            root = findYouTubeRootWindow() ?: root
            target = findYouTubeActionNode(root, normalized)
        }

        if (target == null) {
            if (normalized == "like" && isYouTubeAlreadyLiked(root)) {
                return DeviceActionResult(true, "youtube_already_liked", "This YouTube video is already liked.")
            }
            if (normalized == "subscribe" && isYouTubeAlreadySubscribed(root)) {
                return DeviceActionResult(true, "youtube_already_subscribed", "You are already subscribed to this channel.")
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "youtube_control_not_found:$normalized",
                message = "Couldn't find the YouTube '${normalized.replace('_', ' ')}' control on the current screen."
            )
        }

        return if (performClickOrTap(target)) {
            delay(250L)
            DeviceActionResult(
                success = true,
                verifiedState = "youtube:$normalized",
                message = when (normalized) {
                    "skip_ad" -> "Skipped the YouTube ad."
                    "like" -> "Liked the YouTube video."
                    "subscribe" -> "Subscribed to the YouTube channel."
                    "fullscreen" -> "Toggled YouTube fullscreen."
                    "play" -> "Resumed YouTube playback."
                    "pause" -> "Paused YouTube playback."
                    "next" -> "Skipped to the next YouTube video."
                    "previous" -> "Went back to the previous YouTube video."
                    "forward" -> "Fast-forwarded the YouTube video."
                    "rewind" -> "Rewound the YouTube video."
                    else -> "Executed YouTube '${normalized.replace('_', ' ')}'."
                }
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "youtube_click_failed:$normalized",
                message = "Found the YouTube control but tapping it failed."
            )
        }
    }

    private fun tapYouTubePlayerArea() {
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(metrics.widthPixels * 0.5f, metrics.heightPixels * 0.22f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 45L))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun isYouTubeWindow(root: AccessibilityNodeInfo): Boolean {
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        return pkg == YOUTUBE_PACKAGE || pkg.startsWith("com.google.android.apps.youtube")
    }

    private fun isYouTubeAlreadyLiked(root: AccessibilityNodeInfo): Boolean =
        collectNodes(root).any { node ->
            if (!node.isVisibleToUser) return@any false
            val blob = "${node.text ?: ""} ${node.contentDescription ?: ""}".lowercase()
            (blob.contains("unlike") || (blob.contains("like this video") && node.isSelected))
        }

    private fun isYouTubeAlreadySubscribed(root: AccessibilityNodeInfo): Boolean =
        collectNodes(root).any { node ->
            if (!node.isVisibleToUser) return@any false
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            text == "subscribed" || desc.startsWith("subscribed") || desc.contains("unsubscribe from")
        }

    private data class YouTubeVideoCandidate(
        val node: AccessibilityNodeInfo,
        val label: String,
        val top: Int,
        val isSponsored: Boolean
    )

    private fun isYouTubePlayerVisible(root: AccessibilityNodeInfo): Boolean {
        return collectNodes(root).any { node ->
            if (!node.isVisibleToUser) return@any false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            id.contains("player_control_play_pause") ||
                id.contains("fullscreen_button") ||
                id.contains("skip_ad") ||
                desc.contains("enter fullscreen") ||
                desc.contains("pause video") ||
                desc == "like this video"
        }
    }

    private fun collectYouTubeVideoCandidates(root: AccessibilityNodeInfo): List<YouTubeVideoCandidate> {
        val screenHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val screenWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        return collectNodesWithContainerMeta(root).mapNotNull { (node, _, containerHint) ->
            if (!node.isVisibleToUser || !hasValidScreenBounds(node)) return@mapNotNull null
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top < screenHeight * 0.16f || rect.height() < 100) return@mapNotNull null
            val label = resolveReadableNodeLabel(node)
            val blob = buildNodeLabelBlob(node)
            val clickable = node.isClickable || findClickableAncestor(node) != null
            if (!clickable) return@mapNotNull null

            val isUiChrome = blob.contains("search youtube") ||
                blob.contains("voice search") ||
                blob.contains("filter") ||
                blob.contains("sort by") ||
                blob.contains("open menu") ||
                blob.contains("action menu") ||
                blob.contains("subscribe")
            if (isUiChrome) return@mapNotNull null

            val looksLikeVideoCard = blob.contains("play video") ||
                blob.contains("minutes") ||
                blob.contains("seconds") ||
                blob.contains("hours") ||
                blob.contains("views") ||
                blob.contains("ago") ||
                (rect.width() > screenWidth * 0.45f && rect.height() >= 150)
            if (!looksLikeVideoCard) return@mapNotNull null

            val isAd = ScreenContextAnalyzer.isSponsoredOrAdSignal(
                label = "$label $blob",
                viewId = node.viewIdResourceName,
                containerHint = containerHint
            ) || blob.contains("visit advertiser") || blob.contains("shop now")

            YouTubeVideoCandidate(
                node = node,
                label = label.ifBlank { blob },
                top = rect.top,
                isSponsored = isAd
            )
        }.sortedBy { it.top }
    }

    private fun selectBestYouTubeCandidate(
        candidates: List<YouTubeVideoCandidate>,
        query: String
    ): YouTubeVideoCandidate? {
        val organic = candidates.filterNot { it.isSponsored }
        if (organic.isEmpty()) return null
        if (query.isBlank()) return organic.first()

        val scored = organic.map { cand ->
            cand to scoreYouTubeTitleMatch(cand.label, query)
        }.sortedWith(compareByDescending<Pair<YouTubeVideoCandidate, Double>> { it.second }.thenBy { it.first.top })

        val best = scored.firstOrNull() ?: return null
        val meaningfulTokens = tokenizeQuery(query)
        return if (meaningfulTokens.size >= 2 && best.second < 0.25) {
            null
        } else {
            best.first
        }
    }

    private fun findYouTubeActionNode(
        root: AccessibilityNodeInfo,
        action: String
    ): AccessibilityNodeInfo? {
        val nodes = collectNodes(root)
        return nodes.firstOrNull { node ->
            if (!node.isVisibleToUser || (findClickableAncestor(node) == null && !hasValidScreenBounds(node))) {
                return@firstOrNull false
            }
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            when (action) {
                "skip_ad" -> text == "skip" ||
                    text == "skip ad" ||
                    text == "skip ads" ||
                    desc.startsWith("skip ad") ||
                    id.contains("skip_ad")
                "like" -> !desc.contains("dislike") &&
                    !desc.contains("unlike") &&
                    !node.isSelected &&
                    (desc.contains("like this video") || desc == "like" || text == "like" || id.contains("like_button"))
                "subscribe" -> !desc.contains("unsubscribe") &&
                    text != "subscribed" &&
                    (text == "subscribe" || desc == "subscribe" || desc.startsWith("subscribe to") || id.contains("subscribe_button"))
                "fullscreen" -> desc.contains("enter fullscreen") ||
                    desc.contains("exit fullscreen") ||
                    desc == "fullscreen" ||
                    id.contains("fullscreen_button")
                "play" -> desc == "play video" || desc == "play" || id.contains("player_control_play_pause_replay_button")
                "pause" -> desc == "pause video" || desc == "pause" || id.contains("player_control_play_pause_replay_button")
                "play_pause" -> desc == "play video" || desc == "pause video" ||
                    desc == "play" || desc == "pause" || id.contains("player_control_play_pause_replay_button")
                "next" -> desc == "next video" || desc == "next" || id.contains("player_control_next_button")
                "previous" -> desc == "previous video" || desc == "previous" || id.contains("player_control_previous_button")
                "forward" -> desc.contains("fast forward") || desc.contains("forward 10 seconds")
                "rewind" -> desc.contains("rewind") || desc.contains("rewind 10 seconds")
                else -> false
            }
        }
    }

    suspend fun tapElementByTextOrDescription(
        target: String,
        exact: Boolean = false,
        occurrenceIndex: Int = 0
    ): DeviceActionResult {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) {
            return DeviceActionResult(false, "missing_target", "Please specify which button, text, or item to tap.")
        }

        val roots = collectCandidateRoots()
        if (roots.isEmpty()) {
            return DeviceActionResult(false, "no_active_window", "No active screen window is accessible right now.")
        }

        val matches = collectMatchingNodesAcrossRoots(roots, cleanTarget, exact)
        if (matches.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "element_not_found",
                message = "Could not find '$cleanTarget' on the current screen."
            )
        }

        val safeIndex = occurrenceIndex.coerceIn(0, matches.lastIndex)
        val candidate = matches[safeIndex]
        val clicked = performClickOrTapAwaiting(candidate)
        val label = resolveReadableNodeLabel(candidate).ifBlank { cleanTarget }

        return if (clicked) {
            delay(180L)
            DeviceActionResult(
                success = true,
                verifiedState = "tapped:$label",
                message = "Tapped '$label' on screen."
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "tap_failed:$label",
                message = "Found '$label' on screen, but tapping it did not succeed."
            )
        }
    }

    suspend fun tapScreenCoordinates(
        xPercent: Float,
        yPercent: Float,
        longPress: Boolean = false
    ): DeviceActionResult {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.coerceAtLeast(100)
        val height = metrics.heightPixels.coerceAtLeast(100)
        val clampedX = ((xPercent.coerceIn(1f, 99f) / 100f) * width).coerceIn(2f, width - 2f)
        val clampedY = ((yPercent.coerceIn(1f, 99f) / 100f) * height).coerceIn(2f, height - 2f)

        val path = Path().apply { moveTo(clampedX, clampedY) }
        val durationMs = if (longPress) 680L else 65L
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()

        val ok = dispatchGestureAwaiting(gesture, timeoutMs = durationMs + 1200L)
        val actionLabel = if (longPress) "long-pressed" else "tapped"
        val pctLabel = "${xPercent.toInt()}%, ${yPercent.toInt()}%"
        return if (ok) {
            delay(150L)
            DeviceActionResult(
                success = true,
                verifiedState = if (longPress) "long_pressed:$pctLabel" else "tapped:$pctLabel",
                message = "Successfully $actionLabel screen at ($pctLabel)."
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "gesture_failed:$pctLabel",
                message = "Screen touch gesture at ($pctLabel) was cancelled or blocked."
            )
        }
    }

    suspend fun scrollScreenDirection(direction: String): DeviceActionResult {
        val norm = direction.trim().lowercase()
        val roots = collectCandidateRoots()

        // Try accessibility scroll on scrollable node for smooth list scrolling first when direction is down/up/top/bottom
        if (norm in setOf("up", "down", "top", "bottom") && roots.isNotEmpty()) {
            val forward = norm == "down" || norm == "bottom"
            val scrollNode = roots.asSequence()
                .flatMap { collectNodes(it).asSequence() }
                .firstOrNull { it.isVisibleToUser && it.isScrollable }
            if (scrollNode != null) {
                val repeats = if (norm == "top" || norm == "bottom") 3 else 1
                var anyScrolled = false
                repeat(repeats) {
                    val actionId = if (forward) {
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    } else {
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    }
                    if (scrollNode.performAction(actionId)) {
                        anyScrolled = true
                        delay(160L)
                    }
                }
                if (anyScrolled) {
                    return DeviceActionResult(
                        success = true,
                        verifiedState = "scrolled:$norm",
                        message = "Scrolled $norm on screen."
                    )
                }
            }
        }

        // Physical swipe gesture fallback (works across WebViews, Compose, games, Reels, and horizontal carousels)
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.coerceAtLeast(100).toFloat()
        val h = metrics.heightPixels.coerceAtLeast(100).toFloat()
        val (startX, startY, endX, endY) = when (norm) {
            "up", "top" -> listOf(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.78f)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            "right" -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.28f) // down / bottom
        }
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        val ok = dispatchGestureAwaiting(gesture, timeoutMs = 1500L)
        return if (ok) {
            delay(160L)
            DeviceActionResult(
                success = true,
                verifiedState = "swiped:$norm",
                message = "Scrolled $norm on screen."
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "scroll_failed:$norm",
                message = "Could not scroll $norm on this screen."
            )
        }
    }

    suspend fun inputTextOnScreen(
        text: String,
        targetFieldHint: String? = null,
        submit: Boolean = false
    ): DeviceActionResult {
        val roots = collectCandidateRoots()
        if (roots.isEmpty()) {
            return DeviceActionResult(false, "no_active_window", "No active screen window is available for typing.")
        }

        val allNodes = roots.flatMap { collectNodes(it) }
        val hintQuery = targetFieldHint?.trim().orEmpty().lowercase()
        val editableNodes = allNodes.filter { it.isVisibleToUser && it.isEditable && it.isEnabled }
        val targetNode = when {
            hintQuery.isNotEmpty() -> {
                editableNodes.firstOrNull { node ->
                    buildNodeLabelBlob(node).contains(hintQuery) ||
                        node.viewIdResourceName?.lowercase()?.contains(hintQuery) == true
                } ?: allNodes.firstOrNull { node ->
                    node.isVisibleToUser && buildNodeLabelBlob(node).contains(hintQuery)
                }
            }
            else -> editableNodes.firstOrNull { it.isFocused } ?: editableNodes.firstOrNull()
        }

        if (targetNode == null) {
            return DeviceActionResult(
                success = false,
                verifiedState = "input_field_not_found",
                message = if (hintQuery.isNotEmpty()) {
                    "Could not find an input field matching '$targetFieldHint'."
                } else {
                    "No editable text box was found on the current screen."
                }
            )
        }

        performClickOrTapAwaiting(targetNode)
        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(150L)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var setOk = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            // Clipboard paste fallback for custom Compose / WebView inputs
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("MYRA", text))
            setOk = targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        if (!setOk) {
            return DeviceActionResult(
                success = false,
                verifiedState = "text_entry_failed",
                message = "Focused the input field, but Android did not allow inserting text automatically."
            )
        }

        if (submit) {
            delay(180L)
            val imeActioned = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } else {
                false
            }
            if (!imeActioned) {
                val refreshedNodes = collectCandidateRoots().flatMap { collectNodes(it) }
                val submitBtn = refreshedNodes.firstOrNull { node ->
                    if (!node.isVisibleToUser || !node.isEnabled) return@firstOrNull false
                    val blob = buildNodeLabelBlob(node)
                    (node.isClickable || findClickableAncestor(node) != null) &&
                        listOf("send", "search", "submit", "done", "go", "post").any { kw ->
                            blob.trim() == kw || blob.contains(" $kw") || blob.startsWith(kw)
                        }
                }
                if (submitBtn != null) {
                    performClickOrTapAwaiting(submitBtn)
                }
            }
        }

        return DeviceActionResult(
            success = true,
            verifiedState = "typed:${text.length}",
            message = "Typed text into screen field${if (submit) " and submitted" else ""}."
        )
    }

    fun performGlobalNav(action: String): DeviceActionResult {
        val norm = action.trim().lowercase()
        val globalId = when (norm) {
            "back", "go_back" -> GLOBAL_ACTION_BACK
            "home", "go_home" -> GLOBAL_ACTION_HOME
            "recents", "recent_apps", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications", "notification_shade" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return DeviceActionResult(
                success = false,
                verifiedState = "unsupported_nav:$norm",
                message = "Unsupported navigation action '$action'."
            )
        }
        val ok = performGlobalAction(globalId)
        return if (ok) {
            DeviceActionResult(
                success = true,
                verifiedState = "global_nav:$norm",
                message = "Executed system navigation '$norm'."
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "global_nav_failed:$norm",
                message = "Could not execute system navigation '$norm'."
            )
        }
    }

    /**
     * Compares the current Accessibility window tree against [previousSnapshot] (and optional [expectedHint])
     * to verify whether a universal screen interaction produced a visible UI state transition.
     */
    fun verifyUiStateChanged(
        previousSnapshot: ScreenSnapshot?,
        expectedHint: String = ""
    ): DeviceActionResult {
        val current = captureScreenSnapshot(preferRecentExternal = false)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "ui_verification_unavailable",
                message = "Could not capture post-action screen state for verification."
            )

        val cleanHint = expectedHint.trim().lowercase()
        val hintMatched = cleanHint.isNotEmpty() && (
            current.visibleTexts.any { it.lowercase().contains(cleanHint) } ||
                current.interactiveElements.any { it.lowercase().contains(cleanHint) } ||
                current.appLabel.lowercase().contains(cleanHint) ||
                current.windowTitle.lowercase().contains(cleanHint)
            )

        val packageChanged = previousSnapshot != null && previousSnapshot.packageName != current.packageName
        val textsChanged = previousSnapshot != null && (
            previousSnapshot.visibleTexts != current.visibleTexts ||
                previousSnapshot.interactiveElements != current.interactiveElements
            )

        return when {
            hintMatched -> DeviceActionResult(
                success = true,
                verifiedState = "ui_verified_hint:${current.packageName}",
                message = "Verified expected UI state ('$expectedHint') on ${current.appLabel}."
            )
            packageChanged -> DeviceActionResult(
                success = true,
                verifiedState = "ui_transitioned_app:${current.packageName}",
                message = "Verified screen transitioned to ${current.appLabel}."
            )
            textsChanged -> DeviceActionResult(
                success = true,
                verifiedState = "ui_updated:${current.packageName}",
                message = "Verified UI content updated on ${current.appLabel}."
            )
            previousSnapshot == null -> DeviceActionResult(
                success = true,
                verifiedState = "ui_observed:${current.packageName}",
                message = "Observed active UI on ${current.appLabel} (${current.interactiveElements.size} controls)."
            )
            else -> DeviceActionResult(
                success = false,
                verifiedState = "ui_unchanged:${current.packageName}",
                message = "Screen content on ${current.appLabel} did not show a detectable change after interaction."
            )
        }
    }

    private fun collectCandidateRoots(): List<AccessibilityNodeInfo> {
        val roots = ArrayList<AccessibilityNodeInfo>()
        val seenPkgBounds = HashSet<String>()

        fun addIfUnique(root: AccessibilityNodeInfo?) {
            if (root == null) return
            val rect = Rect()
            runCatching { root.getBoundsInScreen(rect) }
            val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
            val key = "$pkg|$rect"
            if (seenPkgBounds.add(key)) {
                roots += root
            }
        }

        val activeRoot = rootInActiveWindow
        addIfUnique(activeRoot)

        val windowRoots = runCatching { windows }.getOrNull().orEmpty()
            .asReversed()
            .mapNotNull { runCatching { it.root }.getOrNull() }
        windowRoots.forEach { addIfUnique(it) }
        return roots
    }

    private fun collectMatchingNodesAcrossRoots(
        roots: List<AccessibilityNodeInfo>,
        query: String,
        exact: Boolean
    ): List<AccessibilityNodeInfo> {
        val cleanQuery = query.trim().lowercase()
        val allCandidates = ArrayList<AccessibilityNodeInfo>()
        val seenBounds = HashSet<String>()

        val queryTokens = cleanQuery.split(Regex("\\s+")).filter { it.length >= 2 }

        for (root in roots) {
            for (node in collectNodes(root)) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.trim().orEmpty()
                } else {
                    ""
                }
                val idTail = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()

                val fields = listOf(text, desc, hint, idTail).filter { it.isNotEmpty() }
                if (fields.isEmpty()) continue

                val joinedFields = fields.joinToString(" ").lowercase()
                val isMatch = if (exact) {
                    fields.any { it.equals(cleanQuery, ignoreCase = true) }
                } else {
                    fields.any { it.lowercase().contains(cleanQuery) } ||
                        (queryTokens.size > 1 && queryTokens.all { tok -> joinedFields.contains(tok) })
                }
                if (!isMatch) continue

                val clickable = findClickableAncestor(node) ?: node
                if (!clickable.isEnabled && !hasValidScreenBounds(node)) continue

                val rect = Rect()
                node.getBoundsInScreen(rect)
                val key = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                if (seenBounds.add(key)) {
                    allCandidates += node
                }
            }
        }

        // Prioritize exact matches & actually clickable elements over plain passive text labels
        return allCandidates.sortedWith(
            compareByDescending<AccessibilityNodeInfo> { node ->
                val t = node.text?.toString()?.trim().orEmpty()
                val d = node.contentDescription?.toString()?.trim().orEmpty()
                if (t.equals(cleanQuery, ignoreCase = true) || d.equals(cleanQuery, ignoreCase = true)) 1 else 0
            }.thenByDescending { node ->
                if (findClickableAncestor(node) != null) 1 else 0
            }
        )
    }

    private fun resolveReadableNodeLabel(node: AccessibilityNodeInfo): String =
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()

    private fun buildNodeLabelBlob(node: AccessibilityNodeInfo): String {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString().orEmpty()
        } else {
            ""
        }
        return "${node.text ?: ""} ${node.contentDescription ?: ""} $hint".lowercase()
    }

    private suspend fun performClickOrTapAwaiting(node: AccessibilityNodeInfo): Boolean {
        val target = findClickableAncestor(node) ?: node
        if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        return dispatchTapOnBoundsAwaiting(node) || (target !== node && dispatchTapOnBoundsAwaiting(target))
    }

    private fun performClickOrTap(node: AccessibilityNodeInfo): Boolean {
        val target = findClickableAncestor(node) ?: node
        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        return dispatchTapOnBounds(node) || (target !== node && dispatchTapOnBounds(target))
    }

    private suspend fun dispatchTapOnBoundsAwaiting(node: AccessibilityNodeInfo): Boolean {
        val gesture = buildTapGestureForBounds(node) ?: return false
        return dispatchGestureAwaiting(gesture, timeoutMs = 1400L)
    }

    private fun dispatchTapOnBounds(node: AccessibilityNodeInfo): Boolean {
        val gesture = buildTapGestureForBounds(node) ?: return false
        return dispatchGesture(gesture, null, null)
    }

    private fun buildTapGestureForBounds(node: AccessibilityNodeInfo): GestureDescription? {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val metrics = resources.displayMetrics
        val maxW = metrics.widthPixels.coerceAtLeast(100)
        val maxH = metrics.heightPixels.coerceAtLeast(100)
        val clampedLeft = rect.left.coerceIn(0, maxW - 1)
        val clampedTop = rect.top.coerceIn(0, maxH - 1)
        val clampedRight = rect.right.coerceIn(0, maxW)
        val clampedBottom = rect.bottom.coerceIn(0, maxH)
        if (clampedRight - clampedLeft <= 2 || clampedBottom - clampedTop <= 2) return null

        val tapX = ((clampedLeft + clampedRight) / 2f).coerceIn(2f, maxW - 2f)
        val tapY = ((clampedTop + clampedBottom) / 2f).coerceIn(2f, maxH - 2f)
        val path = Path().apply {
            moveTo(tapX, tapY)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
    }

    private suspend fun dispatchGestureAwaiting(
        gesture: GestureDescription,
        timeoutMs: Long = 1600L
    ): Boolean {
        val completed = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
                val dispatched = runCatching { dispatchGesture(gesture, callback, null) }.getOrDefault(false)
                if (!dispatched && cont.isActive) {
                    cont.resume(false)
                }
            }
        }
        return completed == true
    }

    private fun hasValidScreenBounds(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect.width() > 4 && rect.height() > 4 && rect.right > 0 && rect.bottom > 0
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var current = node
        var depth = 0
        while (current != null && depth < 8) {
            if (current.isClickable && current.isEnabled) return current
            current = current.parent
            depth++
        }
        return null
    }

    private data class NodeWithMeta(
        val node: AccessibilityNodeInfo,
        val depth: Int,
        val containerHint: String
    )

    private fun collectNodesWithContainerMeta(root: AccessibilityNodeInfo): List<NodeWithMeta> {
        val list = ArrayList<NodeWithMeta>(128)
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        val queue = ArrayDeque<NodeWithMeta>()
        if (visited.add(root)) {
            queue.add(NodeWithMeta(root, 0, ""))
        }
        while (queue.isNotEmpty() && list.size < 1200) {
            val current = queue.removeFirst()
            list.add(current)
            val nodeHint = listOfNotNull(
                current.node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                current.node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                current.node.viewIdResourceName?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" ").take(90)
            val inheritedHint = listOf(current.containerHint, nodeHint)
                .filter { it.isNotBlank() }
                .joinToString(" | ")
                .take(120)
            val count = runCatching { current.node.childCount }.getOrDefault(0)
            for (i in 0 until count) {
                val child = runCatching { current.node.getChild(i) }.getOrNull() ?: continue
                if (visited.add(child)) {
                    queue.add(NodeWithMeta(child, current.depth + 1, inheritedHint))
                }
            }
        }
        return list
    }

    private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>(128)
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        if (visited.add(root)) {
            queue.add(root)
        }
        while (queue.isNotEmpty() && list.size < 1200) {
            val current = queue.removeFirst()
            list.add(current)
            val count = runCatching { current.childCount }.getOrDefault(0)
            for (i in 0 until count) {
                val child = runCatching { current.getChild(i) }.getOrNull() ?: continue
                if (visited.add(child)) {
                    queue.add(child)
                }
            }
        }
        return list
    }

    companion object {
        private const val TAG = "MyraAccessibility"
        private const val SNAPSHOT_THROTTLE_MS = 1200L
        internal const val RECENT_EXTERNAL_WINDOW_MS = 180_000L

        @Volatile
        var testSnapshotOverride: (() -> ScreenSnapshot?)? = null

        @Volatile
        var instance: MyraAccessibilityService? = null
            private set

        @Volatile
        var lastObservedPackage: String? = null
            private set

        @Volatile
        var lastExternalSnapshot: ScreenSnapshot? = null
            private set

        @Volatile
        private var lastSnapshotCaptureAtMs: Long = 0L

        const val YOUTUBE_PACKAGE = "com.google.android.youtube"

        val FACEBOOK_PACKAGES = setOf(
            "com.facebook.katana",
            "com.facebook.lite"
        )

        private val YOUTUBE_OVERLAY_ACTIONS = setOf(
            "play",
            "pause",
            "play_pause",
            "next",
            "previous",
            "forward",
            "rewind",
            "fullscreen"
        )

        internal fun tokenizeQuery(query: String): List<String> {
            val stop = setOf("the", "a", "an", "and", "or", "in", "on", "of", "to", "for", "video", "song", "play", "youtube")
            return query.lowercase()
                .split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.length >= 2 && it !in stop }
                .distinct()
        }

        internal fun scoreYouTubeTitleMatch(candidateTitle: String, query: String): Double {
            val cleanCandidate = candidateTitle.lowercase().trim()
            val cleanQuery = query.lowercase().trim()
            if (cleanCandidate.isEmpty() || cleanQuery.isEmpty()) return 0.0
            if (ScreenContextAnalyzer.isSponsoredOrAdSignal(cleanCandidate)) return -1.0
            var score = if (cleanCandidate.contains(cleanQuery)) {
                1.0
            } else {
                val tokens = tokenizeQuery(cleanQuery)
                if (tokens.isEmpty()) 0.25 else tokens.count { tok -> cleanCandidate.contains(tok) }.toDouble() / tokens.size.toDouble()
            }
            if (cleanCandidate.contains("#shorts") && !cleanQuery.contains("short")) {
                score -= 0.15
            }
            return score.coerceAtLeast(0.0)
        }
    }
}
