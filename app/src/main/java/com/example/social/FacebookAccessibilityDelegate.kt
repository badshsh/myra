package com.example.social

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.example.device.DeviceActionResult
import kotlinx.coroutines.delay

/**
 * Encapsulates Accessibility-driven UI automation and post-action verification for Facebook
 * so [com.example.device.MyraAccessibilityService] stays modular and maintainable.
 */
class FacebookAccessibilityDelegate(
    private val service: AccessibilityService
) {

    fun isFacebookActive(): Boolean = findFacebookRootWindow() != null

    fun collectFacebookCandidateRoots(): List<AccessibilityNodeInfo> {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        val roots = mutableListOf<AccessibilityNodeInfo>()
        val windowList = runCatching { service.windows }.getOrNull().orEmpty().asReversed()
        for (window in windowList) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (isFacebookWindow(root) && seen.add(root)) {
                roots.add(root)
            }
        }
        val activeRoot = service.rootInActiveWindow
        if (activeRoot != null && isFacebookWindow(activeRoot) && seen.add(activeRoot)) {
            roots.add(activeRoot)
        }
        return roots
    }

    fun findFacebookRootWindow(): AccessibilityNodeInfo? {
        val activeRoot = service.rootInActiveWindow
        if (activeRoot != null && isFacebookWindow(activeRoot)) {
            return activeRoot
        }
        return collectFacebookCandidateRoots().firstOrNull()
    }

    suspend fun createPost(
        postText: String,
        attachLatestPhoto: Boolean = false,
        autoPublish: Boolean = true,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val cleanPost = postText.trim()
        if (cleanPost.isEmpty() && !attachLatestPhoto) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_post_text",
                requiresUserAction = true,
                message = "Please tell me what you want me to write in your Facebook post."
            )
        }

        var candidateRoots = collectFacebookCandidateRoots()
        var root = candidateRoots.firstOrNull() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently visible on screen."
        )

        checkSecurityWall(candidateRoots)?.let { return it }

        var composerInput = candidateRoots.firstNotNullOfOrNull { r ->
            findPostComposerEditText(r)?.also { root = r }
        }
        if (composerInput == null) {
            var trigger = candidateRoots.firstNotNullOfOrNull { r ->
                findCreatePostTrigger(r)?.also { root = r }
            }
            if (trigger == null) {
                val scrollable = collectNodes(root).firstOrNull { it.isScrollable && it.isVisibleToUser }
                if (scrollable != null) {
                    scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    delay(500L)
                    checkStop()
                    candidateRoots = collectFacebookCandidateRoots()
                    root = candidateRoots.firstOrNull() ?: root
                    checkSecurityWall(candidateRoots)?.let { return it }
                    trigger = candidateRoots.firstNotNullOfOrNull { r ->
                        findCreatePostTrigger(r)?.also { root = r }
                    }
                }
            }

            if (trigger == null) {
                if (cleanPost.isNotEmpty()) copyTextToClipboard("myra_fb_post", cleanPost)
                return DeviceActionResult(
                    success = false,
                    verifiedState = "create_post_trigger_not_found",
                    requiresUserAction = true,
                    message = "Opened Facebook, but couldn't find the Create Post box automatically."
                )
            }

            if (!performClickOrTap(trigger)) {
                if (cleanPost.isNotEmpty()) copyTextToClipboard("myra_fb_post", cleanPost)
                return DeviceActionResult(
                    success = false,
                    verifiedState = "create_post_open_failed",
                    requiresUserAction = true,
                    message = "Could not open the Facebook post composer automatically."
                )
            }

            repeat(14) {
                checkStop()
                delay(350L)
                candidateRoots = collectFacebookCandidateRoots()
                if (candidateRoots.isEmpty()) return@repeat
                checkSecurityWall(candidateRoots)?.let { return it }
                composerInput = candidateRoots.firstNotNullOfOrNull { r ->
                    findPostComposerEditText(r)?.also { root = r }
                }
                if (composerInput != null) return@repeat
            }
        }

        val targetInput = composerInput ?: run {
            if (cleanPost.isNotEmpty()) copyTextToClipboard("myra_fb_post", cleanPost)
            return DeviceActionResult(
                success = false,
                verifiedState = "post_input_not_found",
                requiresUserAction = true,
                message = "Opened Facebook, but couldn't locate the post text box."
            )
        }

        checkStop()
        if (cleanPost.isNotEmpty()) {
            targetInput.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            performClickOrTap(targetInput)
            delay(180L)
            checkStop()

            val inserted = insertTextIntoNode(
                node = targetInput,
                text = cleanPost,
                refreshNode = {
                    collectFacebookCandidateRoots()
                        .firstNotNullOfOrNull { r -> findPostComposerEditText(r) } ?: targetInput
                },
                placeholderHints = listOf("what's on your mind", "আপনার মনে")
            )
            if (!inserted) {
                copyTextToClipboard("myra_fb_post", cleanPost)
                return DeviceActionResult(
                    success = false,
                    verifiedState = "post_text_entry_failed",
                    requiresUserAction = true,
                    message = "Could not enter text into Facebook's post composer automatically."
                )
            }
        }

        if (attachLatestPhoto) {
            checkStop()
            val attachResult = attachTopPhotoFromComposer(checkStop)
            if (!attachResult.success) {
                return attachResult
            }
        }

        if (!autoPublish) {
            return DeviceActionResult(
                success = true,
                verifiedState = "post_draft_prepared",
                requiresUserAction = true,
                message = if (attachLatestPhoto) {
                    "Prepared your Facebook post with the photo in the composer. Say 'confirm publish' or tap Post when ready."
                } else {
                    "Prepared your Facebook post draft '$cleanPost'. Say 'confirm publish' or tap Post when ready."
                }
            )
        }

        delay(450L)
        checkStop()
        var publishButton: AccessibilityNodeInfo? = null
        repeat(8) { attempt ->
            checkStop()
            val rootsNow = collectFacebookCandidateRoots().ifEmpty { listOf(root) }
            checkSecurityWall(rootsNow)?.let { return it }
            val found = rootsNow.firstNotNullOfOrNull { r ->
                findPublishPostButton(r)?.takeIf { btn -> btn.isEnabled || attempt >= 4 }
            }
            publishButton = found
            if (found?.isEnabled == true) return@repeat
            val nextButton = rootsNow.firstNotNullOfOrNull { findNextStepButton(it) }
            if (nextButton != null && performClickOrTap(nextButton)) {
                delay(400L)
            } else {
                delay(250L)
            }
        }

        val targetPublish = publishButton ?: return DeviceActionResult(
            success = false,
            verifiedState = "publish_button_not_found",
            requiresUserAction = true,
            message = "Prepared your Facebook post, but couldn't locate the Post button automatically."
        )

        checkStop()
        if (!performClickOrTap(targetPublish)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "publish_click_failed",
                requiresUserAction = true,
                message = "Prepared your Facebook post, but tapping the Post button failed."
            )
        }

        // Poll and strictly verify publishing result
        var latestOutcome = VerificationOutcome(
            verified = false,
            verifiedState = "publish_unverified",
            message = "Could not verify if Facebook finished publishing the post."
        )
        repeat(10) {
            checkStop()
            delay(500L)
            val rootsAfter = collectFacebookCandidateRoots()
            val uiNodes = rootsAfter.flatMap { captureSocialNodes(it) }
                .ifEmpty {
                    service.rootInActiveWindow?.let { captureSocialNodes(it) }.orEmpty()
                }
            latestOutcome = SocialAccessibilityAnalyzer.verifyPostPublished(uiNodes, cleanPost)
            if (latestOutcome.verified) {
                return DeviceActionResult(
                    success = true,
                    verifiedState = latestOutcome.verifiedState,
                    message = if (attachLatestPhoto && cleanPost.isNotEmpty()) {
                        "Verified: published your Facebook photo post '$cleanPost'."
                    } else if (attachLatestPhoto) {
                        "Verified: published your photo to Facebook."
                    } else {
                        "Verified: published your Facebook post '$cleanPost'."
                    }
                )
            }
            if (latestOutcome.verifiedState in setOf(
                    "captcha_detected",
                    "security_checkpoint_detected",
                    "login_required",
                    "publish_error_detected"
                )
            ) {
                return DeviceActionResult(
                    success = false,
                    verifiedState = latestOutcome.verifiedState,
                    requiresUserAction = true,
                    message = latestOutcome.message
                )
            }
        }

        return DeviceActionResult(
            success = false,
            verifiedState = latestOutcome.verifiedState,
            requiresUserAction = true,
            message = latestOutcome.message
        )
    }

    suspend fun likeCurrentPost(checkStop: () -> Unit = {}): DeviceActionResult {
        checkStop()
        val root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        val alreadyLikedNode = findAlreadyLikedNode(root)
        val likeTarget = findLikeButtonNode(root)
        if (likeTarget == null && alreadyLikedNode != null) {
            return DeviceActionResult(
                success = true,
                verifiedState = "already_liked",
                message = "This Facebook post is already liked."
            )
        }
        if (likeTarget == null) {
            return DeviceActionResult(
                success = false,
                verifiedState = "like_button_not_found",
                message = "I couldn't find a Like button on the visible screen."
            )
        }

        checkStop()
        if (!performClickOrTap(likeTarget)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "click_failed",
                message = "Could not tap the Facebook Like button."
            )
        }

        repeat(4) {
            checkStop()
            delay(300L)
            val updated = findFacebookRootWindow() ?: root
            val outcome = SocialAccessibilityAnalyzer.verifyLikeOrReactionApplied(
                nodesAfter = captureSocialNodes(updated),
                targetReaction = "like"
            )
            if (outcome.verified) {
                return DeviceActionResult(true, outcome.verifiedState, outcome.message)
            }
        }

        return DeviceActionResult(
            success = false,
            verifiedState = "like_unverified",
            message = "Tapped Like, but Facebook did not confirm the Liked state."
        )
    }

    suspend fun reactToCurrentPost(
        reaction: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val cleanReaction = reaction.trim().lowercase().ifBlank { "love" }
        if (cleanReaction == "like") {
            return likeCurrentPost(checkStop)
        }

        val root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        val anchorButton = findLikeButtonNode(root) ?: findAlreadyLikedNode(root)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "reaction_anchor_not_found",
                message = "Couldn't find a Facebook Like/React button on the visible post."
            )

        checkStop()
        if (!dispatchLongPressOnNode(anchorButton)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "reaction_long_press_failed",
                message = "Could not open Facebook's reaction picker on this post."
            )
        }

        var reactionNode: AccessibilityNodeInfo? = null
        repeat(6) {
            checkStop()
            delay(250L)
            val rootsNow = collectFacebookCandidateRoots().ifEmpty { listOf(root) }
            reactionNode = rootsNow.firstNotNullOfOrNull { r -> findReactionOptionNode(r, cleanReaction) }
            if (reactionNode != null) return@repeat
        }

        val targetReactionNode = reactionNode ?: return DeviceActionResult(
            success = false,
            verifiedState = "reaction_option_not_found",
            message = "Opened reactions bar, but couldn't find the '$cleanReaction' reaction button."
        )

        checkStop()
        if (!performClickOrTap(targetReactionNode)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "reaction_click_failed",
                message = "Found '$cleanReaction' reaction, but tapping it failed."
            )
        }

        repeat(4) {
            checkStop()
            delay(320L)
            val updated = findFacebookRootWindow() ?: root
            val outcome = SocialAccessibilityAnalyzer.verifyLikeOrReactionApplied(
                nodesAfter = captureSocialNodes(updated),
                targetReaction = cleanReaction
            )
            if (outcome.verified) {
                return DeviceActionResult(true, outcome.verifiedState, outcome.message)
            }
        }

        return DeviceActionResult(
            success = false,
            verifiedState = "reaction_unverified",
            message = "Tapped '$cleanReaction', but couldn't verify the reaction was saved on the post."
        )
    }

    suspend fun commentOnCurrentPost(
        commentText: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val cleanComment = commentText.trim()
        if (cleanComment.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_comment_text",
                message = "Please tell me what comment text you want me to write."
            )
        }

        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        var inputNode = findCommentEditText(root)
        if (inputNode == null) {
            var commentButton = findCommentButtonNode(root)
            var scrollAttempt = 0
            while (commentButton == null && scrollAttempt < 3) {
                checkStop()
                val scrolled = scrollFeedDirection(forward = true)
                if (!scrolled.success) break
                delay(550L)
                checkStop()
                root = findFacebookRootWindow() ?: break
                checkSecurityWall(listOf(root))?.let { return it }
                inputNode = findCommentEditText(root)
                if (inputNode != null) break
                commentButton = findCommentButtonNode(root)
                scrollAttempt++
            }
            if (inputNode == null) {
                val targetBtn = commentButton ?: return DeviceActionResult(
                    success = false,
                    verifiedState = "comment_button_not_found",
                    message = "I couldn't find the Comment button on the visible Facebook post even after scrolling."
                )
                if (!performClickOrTap(targetBtn)) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "comment_open_failed",
                        message = "Could not open the Facebook comment box."
                    )
                }
                repeat(8) {
                    checkStop()
                    delay(260L)
                    root = findFacebookRootWindow() ?: return@repeat
                    checkSecurityWall(listOf(root))?.let { return it }
                    inputNode = findCommentEditText(root)
                    if (inputNode != null) return@repeat
                }
            }
        }

        val targetInput = inputNode ?: return DeviceActionResult(
            success = false,
            verifiedState = "comment_input_not_found",
            message = "Opened post comments, but the comment text box wasn't ready yet."
        )

        checkStop()
        targetInput.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        performClickOrTap(targetInput)
        delay(140L)

        val inserted = insertTextIntoNode(
            node = targetInput,
            text = cleanComment,
            refreshNode = { findFacebookRootWindow()?.let { findCommentEditText(it) } ?: targetInput },
            placeholderHints = listOf("write a comment", "মন্তব্য লিখুন")
        )
        if (!inserted) {
            return DeviceActionResult(
                success = false,
                verifiedState = "text_entry_failed",
                message = "Could not type the comment into Facebook's comment box."
            )
        }

        delay(350L)
        checkStop()
        val updatedRoot = findFacebookRootWindow() ?: root
        val sendNode = findSendCommentButton(updatedRoot, targetInput)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "send_button_not_found",
                requiresUserAction = true,
                message = "Entered your comment '$cleanComment', but couldn't locate the Send button."
            )

        if (!performClickOrTap(sendNode)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "send_click_failed",
                requiresUserAction = true,
                message = "Entered your comment '$cleanComment', but tapping Send failed."
            )
        }

        var lastOutcome = VerificationOutcome(
            verified = false,
            verifiedState = "comment_unverified",
            message = "Could not verify that Facebook submitted the comment."
        )
        repeat(7) {
            checkStop()
            delay(420L)
            val afterRoot = findFacebookRootWindow() ?: updatedRoot
            lastOutcome = SocialAccessibilityAnalyzer.verifyCommentSubmitted(
                nodesAfter = captureSocialNodes(afterRoot),
                commentText = cleanComment
            )
            if (lastOutcome.verified) {
                return DeviceActionResult(true, lastOutcome.verifiedState, lastOutcome.message)
            }
            if (lastOutcome.verifiedState in setOf(
                    "captcha_detected",
                    "security_checkpoint_detected",
                    "login_required",
                    "comment_error_detected"
                )
            ) {
                return DeviceActionResult(false, lastOutcome.verifiedState, lastOutcome.message, requiresUserAction = true)
            }
        }

        return DeviceActionResult(false, lastOutcome.verifiedState, lastOutcome.message, requiresUserAction = true)
    }

    suspend fun shareCurrentPost(
        caption: String = "",
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        val shareButton = findShareButtonNode(root)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "share_button_not_found",
                message = "I couldn't find a Share button on the visible Facebook post."
            )

        if (!performClickOrTap(shareButton)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "share_open_failed",
                message = "Could not tap the Share button on Facebook."
            )
        }

        var shareConfirmBtn: AccessibilityNodeInfo? = null
        var sheetRoot: AccessibilityNodeInfo = root
        repeat(8) {
            checkStop()
            delay(320L)
            val rootsNow = collectFacebookCandidateRoots().ifEmpty { listOf(root) }
            checkSecurityWall(rootsNow)?.let { return it }
            if (caption.isNotBlank()) {
                val captionBox = rootsNow.firstNotNullOfOrNull { findShareCaptionEditText(it) }
                if (captionBox != null) {
                    insertTextIntoNode(captionBox, caption.trim(), { captionBox }, listOf("say something"))
                    delay(200L)
                }
            }
            shareConfirmBtn = rootsNow.firstNotNullOfOrNull { r ->
                findShareNowButton(r)?.also { sheetRoot = r }
            }
            if (shareConfirmBtn != null) return@repeat
        }

        val targetShareNow = shareConfirmBtn ?: return DeviceActionResult(
            success = false,
            verifiedState = "share_confirm_not_found",
            requiresUserAction = true,
            message = "Opened Facebook Share options, but couldn't find 'Share now' automatically."
        )

        checkStop()
        if (!performClickOrTap(targetShareNow)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "share_click_failed",
                message = "Could not click 'Share now' on Facebook."
            )
        }

        var lastOutcome = VerificationOutcome(false, "share_unverified", "Could not confirm share completed.")
        repeat(6) {
            checkStop()
            delay(420L)
            val rootsAfter = collectFacebookCandidateRoots().ifEmpty { listOf(sheetRoot) }
            lastOutcome = SocialAccessibilityAnalyzer.verifyShareCompleted(
                rootsAfter.flatMap { captureSocialNodes(it) }
            )
            if (lastOutcome.verified) {
                return DeviceActionResult(true, lastOutcome.verifiedState, lastOutcome.message)
            }
        }
        return DeviceActionResult(false, lastOutcome.verifiedState, lastOutcome.message)
    }

    suspend fun searchFacebook(
        query: String,
        openFirstResult: Boolean = false,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return DeviceActionResult(false, "missing_query", "Please say what you want to search on Facebook.")
        }

        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        var searchInput = findSearchEditText(root)
        if (searchInput == null) {
            val searchTrigger = findSearchButtonNode(root)
                ?: return DeviceActionResult(
                    success = false,
                    verifiedState = "search_button_not_found",
                    message = "Could not find Facebook's Search icon on screen."
                )
            if (!performClickOrTap(searchTrigger)) {
                return DeviceActionResult(false, "search_open_failed", "Could not open Facebook search.")
            }
            repeat(7) {
                checkStop()
                delay(280L)
                root = findFacebookRootWindow() ?: return@repeat
                searchInput = findSearchEditText(root)
                if (searchInput != null) return@repeat
            }
        }

        val targetSearchBox = searchInput ?: return DeviceActionResult(
            success = false,
            verifiedState = "search_input_not_found",
            message = "Opened Facebook search, but couldn't find the search input box."
        )

        targetSearchBox.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        performClickOrTap(targetSearchBox)
        delay(120L)
        val inserted = insertTextIntoNode(targetSearchBox, cleanQuery, { findFacebookRootWindow()?.let { findSearchEditText(it) } ?: targetSearchBox }, listOf("search"))
        if (!inserted) {
            return DeviceActionResult(false, "search_entry_failed", "Could not type '$cleanQuery' into Facebook Search.")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            targetSearchBox.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        delay(600L)
        checkStop()

        // Tap search suggestion or submit if IME enter didn't transition
        val updatedRoot = findFacebookRootWindow() ?: root
        val submitNode = findSearchSuggestionOrSubmit(updatedRoot, cleanQuery)
        if (submitNode != null) {
            performClickOrTap(submitNode)
        }

        delay(1200L)
        checkStop()
        val resultsRoot = findFacebookRootWindow() ?: updatedRoot
        checkSecurityWall(listOf(resultsRoot))?.let { return it }

        if (openFirstResult) {
            val resultItem = findTopSearchResultNode(resultsRoot, cleanQuery)
            if (resultItem != null && performClickOrTap(resultItem)) {
                delay(800L)
                return DeviceActionResult(
                    success = true,
                    verifiedState = "profile_or_page_opened",
                    message = "Opened Facebook profile or page for '$cleanQuery'."
                )
            }
            return DeviceActionResult(
                success = false,
                verifiedState = "target_result_not_found",
                message = "Searched Facebook for '$cleanQuery', but couldn't verify opening a matching profile or page automatically."
            )
        }

        return DeviceActionResult(
            success = true,
            verifiedState = "facebook_search_loaded",
            message = "Displayed Facebook search results for '$cleanQuery'."
        )
    }

    suspend fun openProfileOrPage(
        targetName: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val cleanTarget = targetName.trim()
        val wantsOwnProfile = cleanTarget.isEmpty() || cleanTarget.lowercase() in setOf(
            "my profile", "own profile", "profile", "me", "আমার প্রোফাইল", "প্রোফাইল"
        )
        if (wantsOwnProfile) {
            var root = findFacebookRootWindow() ?: return DeviceActionResult(
                success = false,
                verifiedState = "facebook_not_visible",
                requiresUserAction = true,
                message = "Facebook is not currently on screen."
            )
            checkSecurityWall(listOf(root))?.let { return it }

            if (SocialAccessibilityAnalyzer.isFacebookProfileScreen(captureSocialNodes(root))) {
                return DeviceActionResult(
                    success = true,
                    verifiedState = "own_profile_opened",
                    message = "Already on your Facebook profile."
                )
            }

            // Try direct Profile tab first
            val directProfileTab = findNavigationTabNode(root, listOf("profile", "go to profile", "প্রোফাইল"))
            if (directProfileTab != null && performClickOrTap(directProfileTab)) {
                delay(850L)
                checkStop()
                root = findFacebookRootWindow() ?: root
                checkSecurityWall(listOf(root))?.let { return it }
                if (SocialAccessibilityAnalyzer.isFacebookProfileScreen(captureSocialNodes(root))) {
                    return DeviceActionResult(true, "own_profile_opened", "Opened your Facebook profile.")
                }
            }

            // Fallback: open Menu drawer and tap "See your profile" row
            val menuTab = findNavigationTabNode(root, listOf("menu", "মেনু"))
            if (menuTab != null && performClickOrTap(menuTab)) {
                delay(800L)
                checkStop()
                root = findFacebookRootWindow() ?: root
                checkSecurityWall(listOf(root))?.let { return it }
                val seeProfileRow = findMenuProfileRow(root)
                    ?: return DeviceActionResult(
                        success = false,
                        verifiedState = "menu_opened_profile_not_found",
                        requiresUserAction = true,
                        message = "Opened Facebook Menu, but couldn't find the 'See your profile' button to navigate to your profile."
                    )
                if (!performClickOrTap(seeProfileRow)) {
                    return DeviceActionResult(
                        success = false,
                        verifiedState = "profile_open_failed",
                        requiresUserAction = true,
                        message = "Found 'See your profile' in Facebook Menu, but tapping it failed."
                    )
                }
                delay(950L)
                checkStop()
                root = findFacebookRootWindow() ?: root
                checkSecurityWall(listOf(root))?.let { return it }
                return if (SocialAccessibilityAnalyzer.isFacebookProfileScreen(captureSocialNodes(root))) {
                    DeviceActionResult(true, "own_profile_opened", "Opened your Facebook profile.")
                } else {
                    DeviceActionResult(
                        success = false,
                        verifiedState = "profile_open_unverified",
                        requiresUserAction = true,
                        message = "Tapped 'See your profile', but could not verify that your Facebook profile finished loading."
                    )
                }
            }

            return if (directProfileTab != null) {
                DeviceActionResult(
                    success = false,
                    verifiedState = "profile_open_unverified",
                    requiresUserAction = true,
                    message = "Tapped the Facebook profile button, but could not verify your profile screen opened."
                )
            } else {
                DeviceActionResult(
                    success = false,
                    verifiedState = "profile_button_not_found",
                    requiresUserAction = true,
                    message = "Could not find your Facebook profile or menu button on screen."
                )
            }
        }
        return searchFacebook(query = cleanTarget, openFirstResult = true, checkStop = checkStop)
    }

    suspend fun discoverProfilePosts(
        limit: Int = 5,
        maxScrolls: Int = 4,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        root = ensureProfilePostsSectionVisible(root, checkStop)
        checkSecurityWall(listOf(root))?.let { return it }

        val targetLimit = limit.coerceIn(1, 12)
        val discovered = ArrayList<SocialPostSnapshot>()
        val seenSignatures = LinkedHashSet<String>()
        var scrollAttempts = 0

        while (scrollAttempts <= maxScrolls && discovered.size < targetLimit) {
            checkStop()
            root = waitWhileLoading(root, checkStop)
            checkSecurityWall(listOf(root))?.let { return it }

            val analysis = SocialAccessibilityAnalyzer.analyzeFacebookProfile(captureSocialNodes(root))
            for (post in analysis.posts) {
                if (seenSignatures.add(post.signature)) {
                    discovered += post
                    if (discovered.size >= targetLimit) break
                }
            }
            if (discovered.size >= targetLimit || scrollAttempts >= maxScrolls) break

            val scrolled = scrollFeedDirection(forward = true)
            if (!scrolled.success) break
            delay(800L)
            scrollAttempts++
            root = findFacebookRootWindow() ?: root
        }

        if (discovered.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "no_profile_posts_found",
                requiresUserAction = true,
                message = "Scanned the Facebook screen across ${scrollAttempts + 1} view(s), but could not detect readable post boundaries yet."
            )
        }

        val summary = discovered.mapIndexed { idx, post ->
            val pinTag = if (post.isPinned) "[Pinned] " else ""
            val meta = listOf(post.author, post.timestamp).filter { it.isNotBlank() }.joinToString(" · ")
            val snippet = post.content.ifBlank { "(no text snippet)" }.take(90)
            "${idx + 1}. $pinTag${if (meta.isNotBlank()) "$meta: " else ""}$snippet"
        }.joinToString(" | ")

        return DeviceActionResult(
            success = true,
            verifiedState = "profile_posts_discovered:${discovered.size}",
            message = "Found ${discovered.size} Facebook post(s): $summary"
        )
    }

    suspend fun findPostAndOpenComments(
        query: String = "",
        preferNonPinned: Boolean = false,
        maxScrolls: Int = 5,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        root = ensureProfilePostsSectionVisible(root, checkStop)
        checkSecurityWall(listOf(root))?.let { return it }

        val seenSignatures = LinkedHashSet<String>()
        var matchedPost: SocialPostSnapshot? = null
        var matchedRoot: AccessibilityNodeInfo = root
        var scrollAttempts = 0

        while (scrollAttempts <= maxScrolls && matchedPost == null) {
            checkStop()
            root = waitWhileLoading(root, checkStop)
            checkSecurityWall(listOf(root))?.let { return it }

            val posts = SocialAccessibilityAnalyzer.extractPostsFromProfile(captureSocialNodes(root))
            val hit = SocialAccessibilityAnalyzer.selectTargetPost(
                posts = posts,
                query = query,
                preferNonPinned = preferNonPinned,
                skipSignatures = seenSignatures
            )
            if (hit != null) {
                matchedPost = hit
                matchedRoot = root
                break
            }

            posts.forEach { seenSignatures.add(it.signature) }
            if (scrollAttempts >= maxScrolls) break

            val scrolled = scrollFeedDirection(forward = true)
            if (!scrolled.success) break
            delay(850L)
            scrollAttempts++
            root = findFacebookRootWindow() ?: root
        }

        val post = matchedPost ?: return DeviceActionResult(
            success = false,
            verifiedState = "target_post_not_found",
            requiresUserAction = true,
            message = "Scrolled through ${seenSignatures.size} unique post(s) (up to $maxScrolls scroll(s)), but couldn't find a post matching '${query.ifBlank { "first post" }}'."
        )

        val commentButton = findCommentButtonNearY(matchedRoot, post.commentControlCenterY)
            ?: findCommentButtonNode(matchedRoot)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "comment_button_not_found",
                requiresUserAction = true,
                message = "Found the target post (${post.content.ifBlank { post.author }.take(60)}), but could not locate its Comment button."
            )

        if (!performClickOrTap(commentButton)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "comment_button_click_failed",
                requiresUserAction = true,
                message = "Found the Comment control on the matched post, but tapping it failed."
            )
        }

        val commentsOpened = waitForCommentsOpen(checkStop)
        val desc = buildString {
            if (post.isPinned) append("pinned ")
            append("post")
            if (post.author.isNotBlank()) append(" by ${post.author}")
            if (post.content.isNotBlank()) append(" ('${post.content.take(60)}')")
        }
        return if (commentsOpened) {
            DeviceActionResult(
                success = true,
                verifiedState = "post_comments_opened",
                message = "Opened comments on the matched $desc."
            )
        } else {
            DeviceActionResult(
                success = false,
                verifiedState = "comments_open_unverified",
                requiresUserAction = true,
                message = "Tapped Comment on $desc, but could not verify that the comments section opened."
            )
        }
    }

    suspend fun replyToComment(
        replyText: String,
        targetCommentQuery: String = "",
        postQuery: String = "",
        preferNonPinned: Boolean = false,
        maxScrolls: Int = 4,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) {
            return DeviceActionResult(
                success = false,
                verifiedState = "missing_reply_text",
                requiresUserAction = true,
                message = "Please specify the reply text you want to post."
            )
        }
        checkStop()
        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        var comments = SocialAccessibilityAnalyzer.extractCommentsFromScreen(captureSocialNodes(root))
        if (comments.isEmpty()) {
            val openRes = findPostAndOpenComments(
                query = postQuery,
                preferNonPinned = preferNonPinned,
                maxScrolls = maxScrolls,
                checkStop = checkStop
            )
            if (!openRes.success) return openRes
            delay(650L)
            root = findFacebookRootWindow() ?: root
            comments = SocialAccessibilityAnalyzer.extractCommentsFromScreen(captureSocialNodes(root))
        }

        val seenComments = LinkedHashSet<String>()
        var targetComment: SocialCommentSnapshot? = null
        var commentRoot: AccessibilityNodeInfo = root
        var scrollAttempts = 0

        while (scrollAttempts <= maxScrolls && targetComment == null) {
            checkStop()
            root = waitWhileLoading(root, checkStop)
            checkSecurityWall(listOf(root))?.let { return it }

            val visibleComments = SocialAccessibilityAnalyzer.extractCommentsFromScreen(captureSocialNodes(root))
            val unseen = visibleComments.filterNot { it.signature in seenComments }
            val hit = SocialAccessibilityAnalyzer.selectTargetComment(unseen, targetCommentQuery)
            if (hit != null) {
                targetComment = hit
                commentRoot = root
                break
            }
            visibleComments.forEach { seenComments.add(it.signature) }
            if (scrollAttempts >= maxScrolls) break
            val scrolled = scrollFeedDirection(forward = true)
            if (!scrolled.success) break
            delay(750L)
            scrollAttempts++
            root = findFacebookRootWindow() ?: root
        }

        val chosen = targetComment ?: return DeviceActionResult(
            success = false,
            verifiedState = "target_comment_not_found",
            requiresUserAction = true,
            message = "Opened comments, but could not find a comment matching '${targetCommentQuery.ifBlank { "first comment" }}' with a Reply control."
        )

        val replyButton = findReplyButtonNearY(commentRoot, chosen.replyControlCenterY)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "reply_button_not_found",
                requiresUserAction = true,
                message = "Found the comment by ${chosen.author.ifBlank { "user" }}, but could not locate its Reply button."
            )

        if (!performClickOrTap(replyButton)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "reply_button_click_failed",
                requiresUserAction = true,
                message = "Could not tap the Reply button for the matched comment."
            )
        }

        delay(550L)
        checkStop()
        val afterReplyTapRoot = findFacebookRootWindow() ?: commentRoot
        checkSecurityWall(listOf(afterReplyTapRoot))?.let { return it }

        val replyInput = findCommentEditText(afterReplyTapRoot, preferReply = true)
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "reply_input_not_found",
                requiresUserAction = true,
                message = "Tapped Reply, but could not find the reply text box."
            )

        val inserted = insertTextIntoNode(
            node = replyInput,
            text = cleanReply,
            refreshNode = { findFacebookRootWindow()?.let { findCommentEditText(it, preferReply = true) } ?: replyInput },
            placeholderHints = listOf("write a reply", "reply to", "write a comment", "উত্তর লিখুন")
        )
        if (!inserted) {
            return DeviceActionResult(
                success = false,
                verifiedState = "reply_entry_failed",
                requiresUserAction = true,
                message = "Could not type your reply into the Facebook reply box."
            )
        }

        delay(300L)
        checkStop()
        val readyRoot = findFacebookRootWindow() ?: afterReplyTapRoot
        val currentInput = findCommentEditText(readyRoot, preferReply = true) ?: replyInput
        val sendBtn = findSendCommentButton(readyRoot, currentInput)
        val sent = if (sendBtn != null) {
            performClickOrTap(sendBtn)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { currentInput.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) }.getOrDefault(false)
        } else {
            false
        }
        if (!sent) {
            return DeviceActionResult(
                success = false,
                verifiedState = "reply_send_not_found",
                requiresUserAction = true,
                message = "Typed your reply, but could not find or press the Send button."
            )
        }

        delay(1100L)
        checkStop()
        val finalRoot = findFacebookRootWindow() ?: readyRoot
        val outcome = SocialAccessibilityAnalyzer.verifyReplySubmitted(captureSocialNodes(finalRoot), cleanReply)
        return DeviceActionResult(
            success = outcome.verified,
            verifiedState = outcome.verifiedState,
            requiresUserAction = !outcome.verified,
            message = outcome.message
        )
    }

    private suspend fun ensureProfilePostsSectionVisible(
        initialRoot: AccessibilityNodeInfo,
        checkStop: () -> Unit
    ): AccessibilityNodeInfo {
        var root = initialRoot
        val analysis = SocialAccessibilityAnalyzer.analyzeFacebookProfile(captureSocialNodes(root))
        if (analysis.isProfileScreen && analysis.postsTabVisible && !analysis.postsTabSelected && analysis.posts.isEmpty()) {
            val postsTab = findNavigationTabNode(root, listOf("posts", "পোস্ট"))
            if (postsTab != null && performClickOrTap(postsTab)) {
                delay(900L)
                checkStop()
                root = findFacebookRootWindow() ?: root
            }
        }
        return root
    }

    private suspend fun waitWhileLoading(
        initialRoot: AccessibilityNodeInfo,
        checkStop: () -> Unit,
        maxWaits: Int = 3
    ): AccessibilityNodeInfo {
        var root = initialRoot
        repeat(maxWaits) {
            if (!SocialAccessibilityAnalyzer.isFacebookLoadingScreen(captureSocialNodes(root))) {
                return root
            }
            checkStop()
            delay(700L)
            root = findFacebookRootWindow() ?: root
        }
        return root
    }

    private suspend fun waitForCommentsOpen(checkStop: () -> Unit): Boolean {
        repeat(5) {
            checkStop()
            delay(500L)
            val root = findFacebookRootWindow() ?: return@repeat
            val nodes = captureSocialNodes(root)
            val hasCommentInput = findCommentEditText(root) != null
            val hasComments = SocialAccessibilityAnalyzer.extractCommentsFromScreen(nodes).isNotEmpty()
            val hasCommentsHeader = nodes.any {
                val l = it.combinedLabel
                l == "comments" || l == "most relevant" || l == "all comments" || l == "newest" || l == "মন্তব্যসমূহ"
            }
            if (hasCommentInput || hasComments || hasCommentsHeader) return true
        }
        return false
    }

    private fun findMenuProfileRow(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        collectNodes(root).firstOrNull { node ->
            if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) return@firstOrNull false
            val blob = buildNodeLabelBlob(node)
            (blob.contains("see your profile") ||
                blob.contains("view your profile") ||
                blob.contains("go to profile") ||
                blob.contains("আপনার প্রোফাইল দেখুন") ||
                blob.contains("প্রোফাইল দেখুন")) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }

    private fun findCommentButtonNearY(root: AccessibilityNodeInfo, targetY: Int): AccessibilityNodeInfo? {
        val candidates = collectNodes(root).filter { node ->
            if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) return@filter false
            val desc = runCatching { node.contentDescription?.toString()?.trim()?.lowercase().orEmpty() }.getOrDefault("")
            val text = runCatching { node.text?.toString()?.trim()?.lowercase().orEmpty() }.getOrDefault("")
            (COMMENT_BUTTON_LABELS.any { label ->
                text == label || desc == label || desc.startsWith("$label button") || desc.startsWith("comment on ")
            } || Regex("""^\d+\s+comments?$""").matches(text) || Regex("""^\d+\s+comments?$""").matches(desc)) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        if (candidates.isEmpty()) return null
        if (targetY < 0) return candidates.first()
        return candidates.minByOrNull { node ->
            val rect = Rect()
            runCatching { node.getBoundsInScreen(rect) }
            kotlin.math.abs(rect.centerY() - targetY)
        }
    }

    private fun findReplyButtonNearY(root: AccessibilityNodeInfo, targetY: Int): AccessibilityNodeInfo? {
        val candidates = collectNodes(root).filter { node ->
            if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) return@filter false
            val desc = runCatching { node.contentDescription?.toString()?.trim()?.lowercase().orEmpty() }.getOrDefault("")
            val text = runCatching { node.text?.toString()?.trim()?.lowercase().orEmpty() }.getOrDefault("")
            (text == "reply" || desc == "reply" || desc.startsWith("reply to ") || desc.startsWith("reply button") ||
                text == "উত্তর" || text == "রিপ্লাই") &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        if (candidates.isEmpty()) return null
        if (targetY < 0) return candidates.first()
        return candidates.minByOrNull { node ->
            val rect = Rect()
            runCatching { node.getBoundsInScreen(rect) }
            kotlin.math.abs(rect.centerY() - targetY)
        }
    }

    suspend fun readVisibleNotifications(
        limit: Int = 6,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        var root = findFacebookRootWindow() ?: return DeviceActionResult(
            success = false,
            verifiedState = "facebook_not_visible",
            requiresUserAction = true,
            message = "Facebook is not currently on screen."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        val notifTab = findNavigationTabNode(root, listOf("notifications", "notification", "নোটিফিকেশন"))
        val alreadyOnNotif = collectNodes(root).any { node ->
            val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
            t == "notifications" || t == "মার্ক সব পঠিত" || t == "mark all as read"
        }
        if (!alreadyOnNotif && notifTab != null) {
            performClickOrTap(notifTab)
            delay(1300L)
            checkStop()
            root = findFacebookRootWindow() ?: root
            checkSecurityWall(listOf(root))?.let { return it }
        }

        val items = SocialAccessibilityAnalyzer.extractVisibleNotifications(
            nodes = captureSocialNodes(root),
            limit = limit
        )
        return if (items.isEmpty()) {
            DeviceActionResult(
                success = false,
                verifiedState = "no_notifications_visible",
                message = "Opened Facebook, but no readable notifications were visible on screen right now."
            )
        } else {
            val formatted = items.mapIndexed { idx, line -> "${idx + 1}. $line" }.joinToString(" ")
            DeviceActionResult(
                success = true,
                verifiedState = "notifications_read:${items.size}",
                message = "Latest Facebook notifications (${items.size}): $formatted"
            )
        }
    }

    suspend fun navigateFeed(
        destination: String,
        checkStop: () -> Unit = {}
    ): DeviceActionResult {
        checkStop()
        val norm = destination.trim().lowercase()
        val root = findFacebookRootWindow() ?: service.rootInActiveWindow ?: return DeviceActionResult(
            success = false,
            verifiedState = "no_window",
            message = "No active Facebook window visible to navigate."
        )
        checkSecurityWall(listOf(root))?.let { return it }

        return when (norm) {
            "home", "feed", "open_home_feed" -> {
                val tab = findNavigationTabNode(root, listOf("home", "news feed", "feed", "হোম"))
                    ?: return DeviceActionResult(false, "home_tab_not_found", "Could not find the Facebook Home feed tab.")
                if (performClickOrTap(tab)) {
                    delay(500L)
                    DeviceActionResult(true, "feed_home_opened", "Navigated to Facebook Home feed.")
                } else {
                    DeviceActionResult(false, "home_tab_click_failed", "Could not tap Facebook Home tab.")
                }
            }
            "videos", "watch", "reels", "open_videos" -> {
                val tab = findNavigationTabNode(root, listOf("video", "watch", "reels", "ভিডিও"))
                    ?: return DeviceActionResult(false, "videos_tab_not_found", "Could not find the Facebook Video/Reels tab.")
                if (performClickOrTap(tab)) {
                    delay(500L)
                    DeviceActionResult(true, "feed_videos_opened", "Navigated to Facebook Videos.")
                } else {
                    DeviceActionResult(false, "videos_tab_click_failed", "Could not tap Facebook Video tab.")
                }
            }
            "scroll_previous", "previous", "up", "scroll_up" -> scrollFeedDirection(forward = false)
            else -> scrollFeedDirection(forward = true)
        }
    }

    fun scrollFeedDirection(forward: Boolean): DeviceActionResult {
        val root = findFacebookRootWindow() ?: service.rootInActiveWindow ?: return DeviceActionResult(
            success = false,
            verifiedState = "no_window",
            message = "No active window visible to scroll."
        )
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val scrollable = collectNodes(root).firstOrNull { it.isScrollable && it.isVisibleToUser }
        if (scrollable != null && scrollable.performAction(action)) {
            return DeviceActionResult(
                success = true,
                verifiedState = if (forward) "scrolled_next" else "scrolled_previous",
                message = if (forward) "Scrolled to the next post." else "Scrolled back to the previous post."
            )
        }
        val metrics = service.resources.displayMetrics
        val centerX = metrics.widthPixels / 2f
        val startY = if (forward) metrics.heightPixels * 0.72f else metrics.heightPixels * 0.30f
        val endY = if (forward) metrics.heightPixels * 0.28f else metrics.heightPixels * 0.72f
        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        return if (service.dispatchGesture(gesture, null, null)) {
            DeviceActionResult(
                success = true,
                verifiedState = if (forward) "scrolled_next" else "scrolled_previous",
                message = if (forward) "Scrolled down to the next post." else "Scrolled up to the previous post."
            )
        } else {
            DeviceActionResult(false, "scroll_failed", "Could not scroll the screen right now.")
        }
    }

    private suspend fun attachTopPhotoFromComposer(checkStop: () -> Unit): DeviceActionResult {
        val roots = collectFacebookCandidateRoots()
        val photoTrigger = roots.firstNotNullOfOrNull { findPhotoAttachmentButton(it) }
            ?: return DeviceActionResult(
                success = false,
                verifiedState = "photo_button_not_found",
                requiresUserAction = true,
                message = "Could not find Facebook's Photo/Video button inside the post composer."
            )

        if (!performClickOrTap(photoTrigger)) {
            return DeviceActionResult(
                success = false,
                verifiedState = "photo_picker_open_failed",
                requiresUserAction = true,
                message = "Could not open Facebook's photo gallery picker."
            )
        }

        // Wait for photo picker window (may be Android Photo Picker or Facebook's internal gallery)
        var selectedTile = false
        repeat(10) {
            checkStop()
            delay(400L)
            val allRoots = collectAllActiveRoots()
            val candidateTile = allRoots.firstNotNullOfOrNull { findFirstGalleryPhotoTile(it) }
            if (candidateTile != null && performClickOrTap(candidateTile)) {
                selectedTile = true
                return@repeat
            }
        }

        if (!selectedTile) {
            return DeviceActionResult(
                success = false,
                verifiedState = "gallery_photo_not_selected",
                requiresUserAction = true,
                message = "Opened photo picker, but couldn't automatically tap the newest photo."
            )
        }

        delay(500L)
        checkStop()
        // If multi-select picker shows Next/Done/Add button, click it to return to composer
        val postPickRoots = collectAllActiveRoots()
        val doneBtn = postPickRoots.firstNotNullOfOrNull { r ->
            collectNodes(r).firstOrNull { node ->
                if (!node.isVisibleToUser || !node.isEnabled) return@firstOrNull false
                val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                (t in setOf("done", "next", "add", "select", "সম্পন্ন", "পরবর্তী") ||
                    d in setOf("done", "next", "add")) &&
                    (findClickableAncestor(node) != null || hasValidScreenBounds(node))
            }
        }
        if (doneBtn != null) {
            performClickOrTap(doneBtn)
            delay(600L)
        }

        return DeviceActionResult(
            success = true,
            verifiedState = "photo_attached",
            message = "Attached photo to Facebook post composer."
        )
    }

    private fun checkSecurityWall(roots: List<AccessibilityNodeInfo>): DeviceActionResult? {
        val nodes = roots.flatMap { captureSocialNodes(it) }
        val checkpoint = SocialAccessibilityAnalyzer.detectSecurityCheckpoint(nodes)
        return if (checkpoint.blocked) {
            DeviceActionResult(
                success = false,
                verifiedState = checkpoint.kind,
                requiresUserAction = true,
                message = checkpoint.message
            )
        } else {
            null
        }
    }

    private fun captureSocialNodes(root: AccessibilityNodeInfo): List<SocialUiNode> =
        collectNodes(root).mapNotNull { node ->
            runCatching {
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString().orEmpty()
                } else {
                    ""
                }
                val rect = Rect()
                runCatching { node.getBoundsInScreen(rect) }
                val hasBounds = rect.right > rect.left && rect.bottom > rect.top
                SocialUiNode(
                    text = node.text?.toString().orEmpty(),
                    contentDescription = node.contentDescription?.toString().orEmpty(),
                    hint = hint,
                    viewId = node.viewIdResourceName.orEmpty(),
                    className = node.className?.toString().orEmpty(),
                    isClickable = node.isClickable,
                    isEditable = node.isEditable,
                    isEnabled = node.isEnabled,
                    isSelected = node.isSelected,
                    isPassword = node.isPassword,
                    isVisible = node.isVisibleToUser,
                    left = if (hasBounds) rect.left else 0,
                    top = if (hasBounds) rect.top else 0,
                    right = if (hasBounds) rect.right else 0,
                    bottom = if (hasBounds) rect.bottom else 0
                )
            }.getOrNull()
        }

    private suspend fun insertTextIntoNode(
        node: AccessibilityNodeInfo,
        text: String,
        refreshNode: () -> AccessibilityNodeInfo,
        placeholderHints: List<String>
    ): Boolean {
        val setTextArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var inserted = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setTextArgs)
        val expectedPrefix = text.take(12)
        if (inserted) {
            delay(200L)
            val refreshed = refreshNode()
            val currentText = refreshed.text?.toString().orEmpty()
            val looksPlaceholder = placeholderHints.any { currentText.contains(it, ignoreCase = true) }
            if (currentText.isBlank() || looksPlaceholder ||
                (expectedPrefix.isNotEmpty() && !currentText.contains(expectedPrefix, ignoreCase = true))
            ) {
                inserted = pasteViaClipboard(refreshed, text)
            }
        } else {
            inserted = pasteViaClipboard(node, text)
        }
        return inserted
    }

    private fun collectAllActiveRoots(): List<AccessibilityNodeInfo> {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        val list = mutableListOf<AccessibilityNodeInfo>()
        runCatching { service.windows }.getOrNull().orEmpty().asReversed().forEach { w ->
            runCatching { w.root }.getOrNull()?.let { r -> if (seen.add(r)) list.add(r) }
        }
        service.rootInActiveWindow?.let { r -> if (seen.add(r)) list.add(r) }
        return list
    }

    private fun findPhotoAttachmentButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val label = buildNodeLabelBlob(node)
            (label.contains("photo/video") ||
                label == "photo" ||
                label == "photos" ||
                label.contains("add photo") ||
                label.contains("ছবি/ভিডিও") ||
                label.contains("ছবি")) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
    }

    private fun findFirstGalleryPhotoTile(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val screenWidth = service.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        return collectNodes(root).filter { node ->
            if (!node.isVisibleToUser || !hasValidScreenBounds(node)) return@filter false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top < screenHeight * 0.14f || rect.bottom > screenHeight * 0.88f) return@filter false
            if (rect.width() < screenWidth * 0.15f || rect.height() < 80) return@filter false
            val blob = buildNodeLabelBlob(node)
            val id = node.viewIdResourceName.orEmpty().lowercase()
            val cls = node.className?.toString().orEmpty().lowercase()
            val notHeaderOrCamera = !blob.contains("camera") &&
                !blob.contains("recents") &&
                !blob.contains("select multiple") &&
                !blob.contains("cancel") &&
                !blob.contains("ক্যামেরা")
            val looksLikeMediaTile = blob.contains("photo") ||
                blob.contains("image") ||
                blob.contains("gallery") ||
                id.contains("thumbnail") ||
                id.contains("media") ||
                id.contains("grid") ||
                cls.contains("imageview")
            notHeaderOrCamera && looksLikeMediaTile && (findClickableAncestor(node) != null || node.isClickable)
        }.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            rect.top * 10_000 + rect.left
        }
    }

    private fun findReactionOptionNode(root: AccessibilityNodeInfo, reaction: String): AccessibilityNodeInfo? {
        val banglaAliases = when (reaction) {
            "love" -> listOf("love", "ভালোবাসা")
            "care" -> listOf("care", "কেয়ার")
            "haha" -> listOf("haha", "হাহা")
            "wow" -> listOf("wow", "ওয়াও")
            "sad" -> listOf("sad", "দুঃখ")
            "angry" -> listOf("angry", "রাগ")
            else -> listOf(reaction)
        }
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val label = buildNodeLabelBlob(node)
            banglaAliases.any { alias -> label == alias || label.contains("$alias reaction") || label.startsWith("$alias ") } &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
    }

    private fun findShareButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenHeight = service.resources.displayMetrics.heightPixels
        return collectNodes(root).filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            (text == "share" || desc == "share" || desc.startsWith("share button") || text == "শেয়ার") &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            kotlin.math.abs(rect.centerY() - screenHeight / 2)
        }
    }

    private fun findShareCaptionEditText(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val cls = node.className?.toString().orEmpty()
            (node.isEditable || cls.contains("EditText", ignoreCase = true)) &&
                !buildNodeLabelBlob(node).contains("search")
        }

    private fun findShareNowButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@firstOrNull false
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            (text in SHARE_CONFIRM_LABELS || desc in SHARE_CONFIRM_LABELS) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }

    private fun findSearchButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top > screenHeight * 0.25f) return@firstOrNull false
            val label = buildNodeLabelBlob(node)
            (label.contains("search") || label.contains("খুঁজুন")) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
    }

    private fun findSearchEditText(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val cls = node.className?.toString().orEmpty()
            val isEditable = node.isEditable || cls.contains("EditText", ignoreCase = true)
            isEditable && buildNodeLabelBlob(node).let { it.contains("search") || it.contains("খুঁজুন") || it.isBlank() }
        }

    private fun findSearchSuggestionOrSubmit(root: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val qLower = query.trim().lowercase()
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser || node.isEditable) return@firstOrNull false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top < screenHeight * 0.12f) return@firstOrNull false
            val label = buildNodeLabelBlob(node)
            (label.contains("search for $qLower") || label.contains("see results") || label == qLower) &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
    }

    private fun findTopSearchResultNode(root: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return collectNodes(root).filter { node ->
            if (!node.isVisibleToUser || node.isEditable || !hasValidScreenBounds(node)) return@filter false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top < screenHeight * 0.18f) return@filter false
            val label = buildNodeLabelBlob(node)
            val isActionTab = label in setOf("all", "posts", "people", "pages", "groups", "photos", "videos", "filter")
            !isActionTab && tokens.any { label.contains(it) } &&
                (findClickableAncestor(node) != null || node.isClickable)
        }.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            rect.top
        }
    }

    private fun findNavigationTabNode(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? =
        collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            labels.any { l ->
                text == l || desc == l || desc.startsWith("$l tab") || desc.startsWith("$l,")
            } && (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }

    private fun isFacebookWindow(root: AccessibilityNodeInfo): Boolean {
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        if (pkg in FACEBOOK_PACKAGES || pkg.contains("facebook")) return true
        if (pkg.contains("chrome") || pkg.contains("browser") || pkg.contains("webview")) {
            return collectNodes(root).any { node ->
                val text = "${node.text ?: ""} ${node.contentDescription ?: ""}".lowercase()
                text.contains("facebook") || text.contains("what's on your mind")
            }
        }
        return false
    }

    private fun findCreatePostTrigger(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val nodes = collectNodes(root)
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)

        val mindBox = nodes.filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val combined = buildNodeLabelBlob(node)
            CREATE_POST_TRIGGER_PHRASES.any { phrase -> combined.contains(phrase) } &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            rect.top
        }
        if (mindBox != null) return mindBox

        return nodes.firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top > screenHeight * 0.45f || !hasValidScreenBounds(node)) return@firstOrNull false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            (desc == "create" || desc == "create post" || desc == "new post" ||
                text == "create post" || desc.contains("পোস্ট তৈরি")) &&
                (findClickableAncestor(node) != null || node.isClickable)
        }
    }

    private fun findPostComposerEditText(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val nodes = collectNodes(root)
        val inCreateComposerWindow = nodes.any { node ->
            if (!node.isVisibleToUser) return@any false
            val combined = buildNodeLabelBlob(node)
            combined.contains("create post") ||
                combined.contains("পোস্ট তৈরি") ||
                combined.contains("who can see your post")
        }

        val candidates = nodes.filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val cls = node.className?.toString().orEmpty()
            val combined = buildNodeLabelBlob(node)
            val isCommentBox = combined.contains("write a comment") ||
                combined.contains("public comment") ||
                combined.contains("reply to") ||
                combined.contains("মন্তব্য লিখুন")
            if (isCommentBox) return@filter false

            val looksLikePostInput = combined.contains("what's on your mind") ||
                combined.contains("whats on your mind") ||
                combined.contains("say something") ||
                combined.contains("write something") ||
                combined.contains("আপনার মনে") ||
                combined.contains("কিছু লিখুন")
            val isEditableOrEditText = node.isEditable || cls.contains("EditText", ignoreCase = true)

            (isEditableOrEditText && (looksLikePostInput || inCreateComposerWindow)) ||
                (looksLikePostInput && hasValidScreenBounds(node) && !combined.contains("search"))
        }
        return candidates.firstOrNull { it.isEditable } ?: candidates.firstOrNull()
    }

    private fun findPublishPostButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val nodes = collectNodes(root)
        val candidates = nodes.filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val isPublishLabel = POST_PUBLISH_LABELS.any { label ->
                text == label || desc == label || desc == "$label button"
            }
            val notExcluded = !desc.contains("create post") &&
                !text.contains("create post") &&
                !desc.contains("post settings") &&
                !text.contains("post settings")
            isPublishLabel && notExcluded && (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        if (candidates.isEmpty()) return null
        return candidates.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val inHeaderOrFooter = rect.top <= screenHeight * 0.28f || rect.bottom >= screenHeight * 0.78f
            val exactPost = node.text?.toString()?.trim()?.equals("post", ignoreCase = true) == true ||
                node.contentDescription?.toString()?.trim()?.equals("post", ignoreCase = true) == true
            var score = 0
            if (!node.isEnabled) score += 1000
            if (!inHeaderOrFooter) score += 100
            if (!exactPost) score += 10
            score
        }
    }

    private fun findNextStepButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenHeight = service.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@firstOrNull false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.top > screenHeight * 0.28f && rect.bottom < screenHeight * 0.78f) {
                return@firstOrNull false
            }
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            (text == "next" || desc == "next" || text == "পরবর্তী" || desc == "পরবর্তী") &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
    }

    private fun findAlreadyLikedNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return collectNodes(root).firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val combined = listOf(desc, text).filter { it.isNotEmpty() }
            combined.any { value ->
                (value == "liked" ||
                    value == "unlike" ||
                    value.startsWith("unlike ") ||
                    value.startsWith("remove like") ||
                    value.contains("liked button")) ||
                    (value == "like" && node.isSelected)
            }
        }
    }

    private fun findLikeButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val candidates = collectNodes(root).filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val matchesLike = LIKE_LABELS.any { label ->
                text == label || desc == label || desc.startsWith("$label button") || desc.startsWith("$label post")
            }
            val isNotCommentOrUnlike = !desc.contains("unlike") &&
                !text.contains("unlike") &&
                !desc.contains("liked") &&
                !text.contains("liked") &&
                !desc.contains("people liked") &&
                !desc.contains("others liked")
            matchesLike && isNotCommentOrUnlike && !node.isSelected &&
                (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        val screenHeight = service.resources.displayMetrics.heightPixels
        return candidates.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            kotlin.math.abs(rect.centerY() - screenHeight / 2)
        }
    }

    private fun findCommentButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val candidates = collectNodes(root).filter { node ->
            if (!node.isVisibleToUser) return@filter false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            COMMENT_BUTTON_LABELS.any { label ->
                text == label || desc == label || desc.startsWith("$label button") || desc.startsWith("write a comment")
            } && (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        val screenHeight = service.resources.displayMetrics.heightPixels
        return candidates.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            kotlin.math.abs(rect.centerY() - screenHeight / 2)
        }
    }

    private fun findCommentEditText(
        root: AccessibilityNodeInfo,
        preferReply: Boolean = false
    ): AccessibilityNodeInfo? {
        val nodes = collectNodes(root).filter { runCatching { it.isVisibleToUser }.getOrDefault(false) }
        val candidates = nodes.filter { node ->
            val cls = runCatching { node.className?.toString().orEmpty() }.getOrDefault("")
            runCatching { node.isEditable }.getOrDefault(false) || cls.contains("EditText", ignoreCase = true)
        }
        if (candidates.isEmpty()) return null

        val commentMatches = candidates.filterNot { node ->
            val blob = buildNodeLabelBlob(node)
            blob.contains("search") ||
                blob.contains("what's on your mind") ||
                blob.contains("আপনার মনে") ||
                blob.contains("create post")
        }
        val pool = commentMatches.ifEmpty { candidates }
        return pool.maxByOrNull { node ->
            val blob = buildNodeLabelBlob(node)
            val rect = Rect()
            runCatching { node.getBoundsInScreen(rect) }
            var score = rect.bottom
            if (preferReply && (blob.contains("write a reply") || blob.contains("reply to") || blob.contains("উত্তর লিখুন"))) {
                score += 7000
            } else if (blob.contains("write a comment") ||
                blob.contains("write a public comment") ||
                blob.contains("মন্তব্য লিখুন")
            ) {
                score += 5000
            } else if (blob.contains("comment") || blob.contains("reply") || blob.contains("মন্তব্য") || blob.contains("উত্তর")) {
                score += 2500
            }
            if (runCatching { node.isFocused }.getOrDefault(false)) score += 1000
            score
        }
    }

    private fun findSendCommentButton(
        root: AccessibilityNodeInfo,
        editText: AccessibilityNodeInfo
    ): AccessibilityNodeInfo? {
        val editRect = Rect()
        editText.getBoundsInScreen(editRect)
        val nodes = collectNodes(root)

        val labeledSend = nodes.firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            SEND_LABELS.any { label ->
                desc == label || text == label || desc.contains("send comment") || desc.contains("post comment")
            } && (findClickableAncestor(node) != null || hasValidScreenBounds(node))
        }
        if (labeledSend != null) return labeledSend

        return nodes.firstOrNull { node ->
            if (!node.isVisibleToUser || !node.isClickable || node == editText || node.isEditable) {
                return@firstOrNull false
            }
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val verticallyAligned = rect.centerY() in (editRect.top - 40)..(editRect.bottom + 40)
            val toTheRight = rect.left >= editRect.right - 20
            verticallyAligned && toTheRight
        }
    }

    private fun buildNodeLabelBlob(node: AccessibilityNodeInfo): String {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString().orEmpty()
        } else {
            ""
        }
        return "${node.text ?: ""} ${node.contentDescription ?: ""} $hint".lowercase()
    }

    private fun copyTextToClipboard(label: String, text: String): Boolean {
        return try {
            val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            val clip = ClipData.newPlainText(label, text)
            clipboard.setPrimaryClip(clip)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun pasteViaClipboard(node: AccessibilityNodeInfo, text: String): Boolean {
        if (!copyTextToClipboard("myra_facebook_text", text)) return false
        return try {
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshNodeSafe(node: AccessibilityNodeInfo): Boolean =
        runCatching { node.refresh() }.getOrDefault(true)

    private fun performClickOrTap(node: AccessibilityNodeInfo): Boolean {
        refreshNodeSafe(node)
        val target = findClickableAncestor(node) ?: node
        val clicked = runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
        if (clicked) return true
        return dispatchTapOnBounds(node) || (target !== node && dispatchTapOnBounds(target))
    }

    private fun dispatchTapOnBounds(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        if (runCatching { node.getBoundsInScreen(rect) }.isFailure) return false
        if (rect.width() <= 0 || rect.height() <= 0 || rect.left < 0 || rect.top < 0) return false
        val path = Path().apply {
            moveTo(rect.exactCenterX(), rect.exactCenterY())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun dispatchLongPressOnNode(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        if (runCatching { node.getBoundsInScreen(rect) }.isFailure) return false
        if (rect.width() <= 0 || rect.height() <= 0 || rect.left < 0 || rect.top < 0) return false
        val path = Path().apply {
            moveTo(rect.exactCenterX(), rect.exactCenterY())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 650L))
            .build()
        return runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun hasValidScreenBounds(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        if (runCatching { node.getBoundsInScreen(rect) }.isFailure) return false
        return rect.width() > 4 && rect.height() > 4 && rect.right > 0 && rect.bottom > 0
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var current = node
        var depth = 0
        while (current != null && depth < 6) {
            val usable = runCatching { current.isClickable && current.isEnabled }.getOrDefault(false)
            if (usable) return current
            current = runCatching { current.parent }.getOrNull()
            depth++
        }
        return null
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
        val FACEBOOK_PACKAGES = setOf(
            "com.facebook.katana",
            "com.facebook.lite"
        )

        private val CREATE_POST_TRIGGER_PHRASES = listOf(
            "what's on your mind",
            "whats on your mind",
            "write something",
            "create post",
            "create a post",
            "make a post",
            "share something",
            "আপনার মনে কি আছে",
            "আপনার মনে কী আছে",
            "পোস্ট তৈরি করুন",
            "কিছু লিখুন"
        )

        private val POST_PUBLISH_LABELS = setOf(
            "post",
            "publish",
            "share now",
            "share post",
            "share",
            "পোস্ট",
            "পোস্ট করুন",
            "শেয়ার করুন"
        )

        private val SHARE_CONFIRM_LABELS = setOf(
            "share now",
            "share to feed",
            "share post",
            "post",
            "এখনই শেয়ার করুন",
            "শেয়ার করুন"
        )

        private val LIKE_LABELS = setOf("like", "react", "লাইক")
        private val COMMENT_BUTTON_LABELS = setOf("comment", "comments", "leave a comment", "কমেন্ট", "মন্তব্য")
        private val SEND_LABELS = setOf("send", "post", "submit", "reply", "পাঠান", "পোস্ট")
    }
}
