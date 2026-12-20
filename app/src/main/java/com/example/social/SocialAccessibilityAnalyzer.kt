package com.example.social

/**
 * Pure snapshot representation of an accessibility node used for social media verification,
 * CAPTCHA/login wall detection, notification parsing, and deterministic unit testing.
 */
data class SocialUiNode(
    val text: String = "",
    val contentDescription: String = "",
    val hint: String = "",
    val viewId: String = "",
    val className: String = "",
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isEnabled: Boolean = true,
    val isSelected: Boolean = false,
    val isPassword: Boolean = false,
    val isVisible: Boolean = true,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
) {
    val combinedLabel: String
        get() = listOf(text, contentDescription, hint)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .lowercase()

    val centerY: Int
        get() = if (bottom > top) (top + bottom) / 2 else top
}

data class SecurityCheckpointResult(
    val blocked: Boolean,
    val kind: String = "",
    val message: String = ""
)

data class VerificationOutcome(
    val verified: Boolean,
    val verifiedState: String,
    val message: String
)

data class SocialPostSnapshot(
    val indexOnScreen: Int,
    val signature: String,
    val author: String = "",
    val timestamp: String = "",
    val content: String = "",
    val isPinned: Boolean = false,
    val hasCommentControl: Boolean = false,
    val commentControlLabel: String = "",
    val commentControlCenterY: Int = -1,
    val hasReplyControl: Boolean = false,
    val replyControlLabel: String = "",
    val topBound: Int = 0,
    val bottomBound: Int = 0
)

data class SocialCommentSnapshot(
    val indexOnScreen: Int,
    val signature: String,
    val author: String = "",
    val text: String = "",
    val timestamp: String = "",
    val hasReplyControl: Boolean = false,
    val replyControlLabel: String = "",
    val replyControlCenterY: Int = -1,
    val topBound: Int = 0
)

data class FacebookProfileAnalysis(
    val isProfileScreen: Boolean,
    val isPostsSectionVisible: Boolean,
    val postsTabVisible: Boolean,
    val postsTabSelected: Boolean,
    val isLoading: Boolean,
    val profileName: String = "",
    val posts: List<SocialPostSnapshot> = emptyList()
)

object SocialAccessibilityAnalyzer {

    private val CAPTCHA_KEYWORDS = listOf(
        "captcha",
        "recaptcha",
        "prove you're human",
        "prove you are human",
        "verify you are human",
        "confirm you're human",
        "security check",
        "security verification",
        "type the characters",
        "solve the puzzle",
        "enter the text you see",
        "নিরাপত্তা যাচাই",
        "ক্যাপচা"
    )

    private val CHECKPOINT_KEYWORDS = listOf(
        "two-factor authentication",
        "two factor authentication",
        "enter login code",
        "authentication code",
        "account temporarily locked",
        "we suspended your account",
        "confirm your identity",
        "review recent login",
        "অ্যাকাউন্ট লক",
        "লগইন কোড"
    )

    private val LOGIN_WALL_KEYWORDS = listOf(
        "log into facebook",
        "log in to facebook",
        "create new account",
        "forgotten password",
        "forgot password?",
        "mobile number or email",
        "ফোন নম্বর বা ইমেইল",
        "নতুন অ্যাকাউন্ট তৈরি করুন",
        "পাসওয়ার্ড ভুলে গেছেন"
    )

    private val ERROR_BANNER_KEYWORDS = listOf(
        "couldn't post",
        "could not post",
        "post failed",
        "unable to post",
        "unable to comment",
        "comment couldn't be posted",
        "couldn't send comment",
        "something went wrong",
        "no internet connection",
        "you're offline",
        "action blocked",
        "try again later",
        "পোস্ট করা যায়নি",
        "পোস্ট ব্যর্থ",
        "কমেন্ট পাঠানো যায়নি",
        "ইন্টারনেট সংযোগ নেই"
    )

    private val PUBLISHED_FEEDBACK_KEYWORDS = listOf(
        "your post is now published",
        "post published",
        "posted to facebook",
        "sharing post",
        "uploading",
        "পোস্ট প্রকাশ হয়েছে",
        "পোস্ট করা হয়েছে"
    )

    private val COMPOSER_HEADER_KEYWORDS = listOf(
        "create post",
        "who can see your post",
        "পোস্ট তৈরি",
        "আপনার পোস্ট কে দেখতে পারবে"
    )

    private val PUBLISH_BUTTON_LABELS = setOf(
        "post",
        "publish",
        "share now",
        "share post",
        "পোস্ট",
        "পোস্ট করুন",
        "শেয়ার করুন"
    )

    private val REACTION_KEYWORDS = setOf(
        "liked",
        "unlike",
        "love",
        "care",
        "haha",
        "wow",
        "sad",
        "angry",
        "লাইক করেছেন",
        "রিঅ্যাক্ট"
    )

    private val NOTIFICATION_IGNORED_LABELS = setOf(
        "notifications",
        "mark all as read",
        "more options",
        "search",
        "menu",
        "home",
        "watch",
        "video",
        "friends",
        "profile",
        "marketplace",
        "back",
        "নতুন",
        "নোটিফিকেশন",
        "সব পঠিত হিসেবে চিহ্নিত করুন"
    )

    fun detectSecurityCheckpoint(nodes: List<SocialUiNode>): SecurityCheckpointResult {
        val visible = nodes.filter { it.isVisible }
        if (visible.isEmpty()) return SecurityCheckpointResult(blocked = false)

        for (node in visible) {
            val label = node.combinedLabel
            if (CAPTCHA_KEYWORDS.any { label.contains(it) }) {
                return SecurityCheckpointResult(
                    blocked = true,
                    kind = "captcha_detected",
                    message = "Facebook displayed a security CAPTCHA or human verification check. Stopped automation for your safety — please complete verification manually."
                )
            }
            if (CHECKPOINT_KEYWORDS.any { label.contains(it) }) {
                return SecurityCheckpointResult(
                    blocked = true,
                    kind = "security_checkpoint_detected",
                    message = "Facebook requested an identity or two-factor security check. MYRA stopped immediately and never bypasses security protections."
                )
            }
        }

        val hasPasswordField = visible.any { it.isPassword }
        val loginSignalCount = LOGIN_WALL_KEYWORDS.count { kw ->
            visible.any { it.combinedLabel.contains(kw) }
        }
        if (hasPasswordField || loginSignalCount >= 2) {
            return SecurityCheckpointResult(
                blocked = true,
                kind = "login_required",
                message = "Facebook is asking for account login. Please sign in to your own Facebook account first — MYRA never bypasses login protections."
            )
        }

        return SecurityCheckpointResult(blocked = false)
    }

    fun detectErrorBanner(nodes: List<SocialUiNode>): String? {
        for (node in nodes) {
            if (!node.isVisible) continue
            val label = node.combinedLabel
            val match = ERROR_BANNER_KEYWORDS.firstOrNull { label.contains(it) }
            if (match != null) {
                return node.text.ifBlank { node.contentDescription }.ifBlank { match }
            }
        }
        return null
    }

    fun verifyPostPublished(
        nodesAfter: List<SocialUiNode>,
        postText: String
    ): VerificationOutcome {
        val checkpoint = detectSecurityCheckpoint(nodesAfter)
        if (checkpoint.blocked) {
            return VerificationOutcome(false, checkpoint.kind, checkpoint.message)
        }
        val error = detectErrorBanner(nodesAfter)
        if (error != null) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "publish_error_detected",
                message = "Facebook reported an error while publishing: $error"
            )
        }

        val visible = nodesAfter.filter { it.isVisible }
        val hasConfirmationText = visible.any { node ->
            val label = node.combinedLabel
            PUBLISHED_FEEDBACK_KEYWORDS.any { label.contains(it) }
        }
        if (hasConfirmationText) {
            return VerificationOutcome(
                verified = true,
                verifiedState = "post_published_verified",
                message = "Verified: your Facebook post has been published."
            )
        }

        val inCreateComposer = visible.any { node ->
            val label = node.combinedLabel
            COMPOSER_HEADER_KEYWORDS.any { label.contains(it) }
        }
        val publishButtonStillVisible = visible.any { node ->
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            PUBLISH_BUTTON_LABELS.any { it == text || it == desc }
        }
        val snippet = postText.trim().take(18).lowercase()
        val draftStillEditable = visible.any { node ->
            node.isEditable &&
                snippet.isNotEmpty() &&
                node.text.trim().lowercase().contains(snippet)
        }

        if (inCreateComposer && (publishButtonStillVisible || draftStillEditable)) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "composer_still_open",
                message = "Publishing was not verified because the Facebook post composer remained open."
            )
        }

        val backOnFeed = visible.any { node ->
            val label = node.combinedLabel
            label.contains("what's on your mind") ||
                label.contains("আপনার মনে") ||
                (label.contains("create post") && !inCreateComposer)
        } || visible.count { n ->
            val l = n.combinedLabel
            l == "like" || l == "comment" || l == "share"
        } >= 2

        if (backOnFeed) {
            return VerificationOutcome(
                verified = true,
                verifiedState = "post_published_verified",
                message = "Verified: composer closed cleanly and returned to Facebook feed."
            )
        }

        return VerificationOutcome(
            verified = false,
            verifiedState = "publish_unverified",
            message = "Could not verify that Facebook published the post (no confirmation or feed return detected)."
        )
    }

    fun verifyCommentSubmitted(
        nodesAfter: List<SocialUiNode>,
        commentText: String
    ): VerificationOutcome {
        val checkpoint = detectSecurityCheckpoint(nodesAfter)
        if (checkpoint.blocked) {
            return VerificationOutcome(false, checkpoint.kind, checkpoint.message)
        }
        val error = detectErrorBanner(nodesAfter)
        if (error != null) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "comment_error_detected",
                message = "Facebook failed to send the comment: $error"
            )
        }

        val visible = nodesAfter.filter { it.isVisible }
        val normalizedComment = commentText.trim().lowercase()
        val stillInsideEditableInput = visible.any { node ->
            node.isEditable &&
                normalizedComment.isNotEmpty() &&
                node.text.trim().lowercase() == normalizedComment
        }
        if (stillInsideEditableInput) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "comment_still_in_input",
                message = "The comment remained unsubmitted inside the text box."
            )
        }

        val appearsInList = visible.any { node ->
            !node.isEditable &&
                normalizedComment.isNotEmpty() &&
                node.text.trim().lowercase().contains(normalizedComment)
        }
        val editableCleared = visible.any { node ->
            node.isEditable && (node.text.isBlank() ||
                node.combinedLabel.contains("write a comment") ||
                node.combinedLabel.contains("মন্তব্য লিখুন"))
        }
        val hasPostedFeedback = visible.any { node ->
            val l = node.combinedLabel
            l.contains("comment posted") || l.contains("posting") || l.contains("just now") || l.contains("এখনই")
        }

        return if (appearsInList || (editableCleared && hasPostedFeedback)) {
            VerificationOutcome(
                verified = true,
                verifiedState = "comment_verified",
                message = "Verified: comment '${commentText.trim()}' was submitted."
            )
        } else {
            VerificationOutcome(
                verified = false,
                verifiedState = "comment_unverified",
                message = "Tapped Send, but couldn't confirm '${commentText.trim()}' appeared in the comments list."
            )
        }
    }

    fun verifyReplySubmitted(
        nodesAfter: List<SocialUiNode>,
        replyText: String
    ): VerificationOutcome {
        val checkpoint = detectSecurityCheckpoint(nodesAfter)
        if (checkpoint.blocked) {
            return VerificationOutcome(false, checkpoint.kind, checkpoint.message)
        }
        val error = detectErrorBanner(nodesAfter)
        if (error != null) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "reply_error_detected",
                message = "Facebook failed to send the reply: $error"
            )
        }
        val visible = nodesAfter.filter { it.isVisible }
        val normalizedReply = replyText.trim().lowercase()
        val stillEditable = visible.any { node ->
            node.isEditable &&
                normalizedReply.isNotEmpty() &&
                node.text.trim().lowercase() == normalizedReply
        }
        if (stillEditable) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "reply_still_in_input",
                message = "The reply remained unsubmitted inside the input box."
            )
        }
        val appearsInList = visible.any { node ->
            !node.isEditable &&
                normalizedReply.isNotEmpty() &&
                node.text.trim().lowercase().contains(normalizedReply)
        }
        val explicitReplySent = visible.any { node ->
            val l = node.combinedLabel
            l.contains("reply posted") || l.contains("replied") || l.contains("just now") || l.contains("এখনই")
        }
        return if (appearsInList || explicitReplySent) {
            VerificationOutcome(
                verified = true,
                verifiedState = "reply_verified",
                message = "Verified: reply '${replyText.trim()}' was published."
            )
        } else {
            VerificationOutcome(
                verified = false,
                verifiedState = "reply_unverified",
                message = "Tapped Send, but couldn't verify that the reply '${replyText.trim()}' was published."
            )
        }
    }

    fun verifyLikeOrReactionApplied(
        nodesAfter: List<SocialUiNode>,
        targetReaction: String
    ): VerificationOutcome {
        val checkpoint = detectSecurityCheckpoint(nodesAfter)
        if (checkpoint.blocked) {
            return VerificationOutcome(false, checkpoint.kind, checkpoint.message)
        }
        val error = detectErrorBanner(nodesAfter)
        if (error != null) {
            return VerificationOutcome(false, "reaction_error_detected", "Facebook error: $error")
        }

        val expected = targetReaction.trim().lowercase().ifBlank { "like" }
        val visible = nodesAfter.filter { it.isVisible }
        val reacted = visible.any { node ->
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            val matchesExpected = when (expected) {
                "like" -> text == "liked" ||
                    text == "unlike" ||
                    desc.startsWith("unlike") ||
                    desc.contains("remove like") ||
                    ((text == "like" || desc == "like") && node.isSelected)
                else -> text == expected ||
                    desc.contains("remove $expected") ||
                    desc.startsWith("unreact") ||
                    ((text.contains(expected) || desc.contains(expected)) && node.isSelected)
            }
            matchesExpected || REACTION_KEYWORDS.any { kw ->
                kw != "unlike" && (text == kw && node.isSelected)
            }
        }
        return if (reacted) {
            VerificationOutcome(
                verified = true,
                verifiedState = if (expected == "like") "like_verified" else "reaction_${expected}_verified",
                message = "Verified: '$expected' reaction applied to the post."
            )
        } else {
            VerificationOutcome(
                verified = false,
                verifiedState = "reaction_unverified",
                message = "Could not verify that Facebook registered your '$expected' reaction."
            )
        }
    }

    fun verifyShareCompleted(nodesAfter: List<SocialUiNode>): VerificationOutcome {
        val checkpoint = detectSecurityCheckpoint(nodesAfter)
        if (checkpoint.blocked) {
            return VerificationOutcome(false, checkpoint.kind, checkpoint.message)
        }
        val error = detectErrorBanner(nodesAfter)
        if (error != null) {
            return VerificationOutcome(false, "share_error_detected", "Facebook share failed: $error")
        }

        val visible = nodesAfter.filter { it.isVisible }
        val shareDialogStillOpen = visible.any { node ->
            val label = node.combinedLabel
            label == "share now" || label == "write something about this" || label == "share to a group"
        }
        if (shareDialogStillOpen) {
            return VerificationOutcome(
                verified = false,
                verifiedState = "share_sheet_still_open",
                message = "Share options were still open on screen, so sharing could not be verified."
            )
        }
        val shareConfirmed = visible.any { node ->
            val label = node.combinedLabel
            label.contains("shared to") ||
                label.contains("post shared") ||
                label.contains("shared your post") ||
                label.contains("শেয়ার হয়েছে") ||
                label.contains("what's on your mind") ||
                label.contains("আপনার মনে")
        } || visible.count { n ->
            val l = n.combinedLabel
            l == "like" || l == "comment" || l == "share"
        } >= 2

        return if (shareConfirmed) {
            VerificationOutcome(
                verified = true,
                verifiedState = "share_verified",
                message = "Verified: post shared on Facebook."
            )
        } else {
            VerificationOutcome(
                verified = false,
                verifiedState = "share_unverified",
                message = "Share sheet closed, but couldn't confirm the post was actually shared."
            )
        }
    }

    fun isFacebookProfileScreen(nodes: List<SocialUiNode>): Boolean {
        val visible = nodes.filter { it.isVisible }
        if (visible.isEmpty()) return false
        val labels = visible.map { it.combinedLabel }.filter { it.isNotEmpty() }
        val profileSignals = listOf(
            "edit profile", "add to story", "see your about info", "profile picture",
            "cover photo", "friends", "followers", "following", "message", "follow",
            "প্রোফাইল এডিট", "স্টোরিতে যোগ করুন", "বন্ধু"
        ).count { sig -> labels.any { it.contains(sig) } }
        val hasPostsTab = labels.any { it == "posts" || it == "posts tab" || it == "পোস্ট" }
        val hasMenuDrawerOnly = labels.any { it.contains("see your profile") || it.contains("view your profile") } &&
            labels.any { it.contains("settings & privacy") || it.contains("log out") }
        if (hasMenuDrawerOnly) return false
        return profileSignals >= 2 || (hasPostsTab && profileSignals >= 1)
    }

    fun isFacebookLoadingScreen(nodes: List<SocialUiNode>): Boolean {
        val visible = nodes.filter { it.isVisible }
        return visible.any { node ->
            val label = node.combinedLabel
            label == "loading" || label == "loading..." || label.contains("loading posts") ||
                label.contains("loading comments") || label.contains("refreshing") ||
                label.contains("লোড হচ্ছে")
        }
    }

    fun analyzeFacebookProfile(nodes: List<SocialUiNode>): FacebookProfileAnalysis {
        val visible = nodes.filter { it.isVisible }
        val isProfile = isFacebookProfileScreen(visible)
        val isLoading = isFacebookLoadingScreen(visible)
        val postsTabNode = visible.firstOrNull { node ->
            val t = node.text.trim().lowercase()
            val d = node.contentDescription.trim().lowercase()
            t == "posts" || d == "posts" || d == "posts tab" || t == "পোস্ট"
        }
        val posts = extractPostsFromProfile(visible)
        val postsHeaderVisible = visible.any { node ->
            val t = node.text.trim().lowercase()
            t == "posts" || t == "featured" || t == "pinned post" || t == "pinned" || t == "পোস্টসমূহ"
        }
        val profileName = visible.firstOrNull { node ->
            val text = node.text.trim()
            !node.isEditable &&
                text.length in 2..50 &&
                !isActionChromeLabel(text.lowercase()) &&
                !TIMESTAMP_REGEX.containsMatchIn(text.lowercase()) &&
                node.top in 0..550
        }?.text?.trim().orEmpty()

        return FacebookProfileAnalysis(
            isProfileScreen = isProfile,
            isPostsSectionVisible = posts.isNotEmpty() || postsHeaderVisible || postsTabNode?.isSelected == true,
            postsTabVisible = postsTabNode != null,
            postsTabSelected = postsTabNode?.isSelected == true,
            isLoading = isLoading,
            profileName = profileName,
            posts = posts
        )
    }

    /**
     * Extracts individual Facebook post boundaries from flat or bounded accessibility nodes.
     * Anchors posts around action bars (Like / Comment / Share) and detects Pinned markers,
     * author names, timestamps, and post body text while building a stable duplicate signature.
     */
    fun extractPostsFromProfile(nodes: List<SocialUiNode>): List<SocialPostSnapshot> {
        val visible = nodes.filter { it.isVisible }
        if (visible.isEmpty()) return emptyList()

        val hasRealBounds = visible.count { it.bottom > it.top } >= 3
        val ordered = if (hasRealBounds) {
            visible.sortedWith(compareBy<SocialUiNode> { it.top }.thenBy { it.left })
        } else {
            visible
        }

        // Locate Comment action nodes as reliable per-post anchors
        val commentAnchorIndices = ordered.indices.filter { idx ->
            val node = ordered[idx]
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            isPostCommentActionLabel(text, desc)
        }

        if (commentAnchorIndices.isEmpty()) {
            return emptyList()
        }

        val posts = ArrayList<SocialPostSnapshot>(commentAnchorIndices.size)
        var prevEndIdx = 0
        var prevBottomBound = -1

        for ((postIdx, commentIdx) in commentAnchorIndices.withIndex()) {
            val commentNode = ordered[commentIdx]
            // Avoid merging duplicate nested comment labels inside the same post action bar
            if (hasRealBounds && prevBottomBound >= 0 && kotlin.math.abs(commentNode.centerY - prevBottomBound) < 30 && postIdx > 0) {
                continue
            }

            // Include adjacent Like/Share nodes in the same post boundary
            var endIdx = commentIdx
            while (endIdx + 1 < ordered.size) {
                val next = ordered[endIdx + 1]
                val nl = next.text.trim().lowercase()
                val nd = next.contentDescription.trim().lowercase()
                val sameBarByBounds = hasRealBounds && kotlin.math.abs(next.centerY - commentNode.centerY) <= 65
                val isActionLabel = isPostShareActionLabel(nl, nd) || isPostLikeActionLabel(nl, nd) ||
                    nl == "send" || nd == "send"
                if (isActionLabel && (!hasRealBounds || sameBarByBounds)) {
                    endIdx++
                } else {
                    break
                }
            }

            val slice = if (hasRealBounds) {
                val minY = if (prevBottomBound >= 0) prevBottomBound + 15 else 0
                val maxY = commentNode.bottom.coerceAtLeast(commentNode.top) + 45
                ordered.filter { n -> n.centerY in minY..maxY }
            } else {
                // Sequential fallback when bounds aren't populated (unit tests / virtual trees)
                val sliceStart = if (postIdx == 0) 0 else prevEndIdx + 1
                ordered.subList(sliceStart, (endIdx + 1).coerceAtMost(ordered.size))
            }

            val topBound = slice.minOfOrNull { it.top } ?: commentNode.top
            val bottomBound = slice.maxOfOrNull { it.bottom }.takeIf { (it ?: 0) > 0 } ?: commentNode.bottom

            val isPinned = slice.any { n ->
                val l = n.combinedLabel
                l == "pinned" || l == "pinned post" || l.startsWith("pinned post") ||
                    l.contains("pinned by") || l == "পিন করা" || l == "পিন পোস্ট"
            }

            val textCandidates = slice.mapNotNull { n ->
                val raw = n.text.trim().ifBlank { n.contentDescription.trim() }.replace(Regex("\\s+"), " ")
                val low = raw.lowercase()
                when {
                    raw.isBlank() -> null
                    n.isEditable -> null
                    isActionChromeLabel(low) -> null
                    isPinnedMarkerLabel(low) -> null
                    isPostLikeActionLabel(low, low) || isPostCommentActionLabel(low, low) || isPostShareActionLabel(low, low) -> null
                    else -> raw
                }
            }.distinct()

            val timestamp = textCandidates.firstOrNull { TIMESTAMP_REGEX.containsMatchIn(it.lowercase()) || it.lowercase() in setOf("just now", "yesterday", "এখনই") }.orEmpty()
            val nonTimestamp = textCandidates.filterNot { it == timestamp }
            val author = nonTimestamp.firstOrNull { it.length in 2..48 && !it.contains('.') && it.count { c -> c == ' ' } <= 5 }.orEmpty()
            val contentLines = nonTimestamp.filterNot { it == author }
                .filterNot { REACTION_COUNT_REGEX.matches(it.lowercase()) }
            val content = contentLines.joinToString(" ").trim().take(280)

            val replyNode = slice.firstOrNull { n -> isReplyControlLabel(n.text.trim().lowercase(), n.contentDescription.trim().lowercase()) }
            val sigRaw = "${author.lowercase()}|${timestamp.lowercase()}|${content.lowercase().take(120)}|$isPinned"
            val signature = if (sigRaw.replace("|", "").replace("true", "").replace("false", "").isBlank()) {
                "post_${postIdx}_${commentNode.text.lowercase()}_${topBound}"
            } else {
                sigRaw.hashCode().toUInt().toString(16)
            }

            if (author.isNotEmpty() || content.isNotEmpty() || timestamp.isNotEmpty() || isPinned) {
                posts += SocialPostSnapshot(
                    indexOnScreen = posts.size,
                    signature = signature,
                    author = author,
                    timestamp = timestamp,
                    content = content,
                    isPinned = isPinned,
                    hasCommentControl = true,
                    commentControlLabel = commentNode.text.ifBlank { commentNode.contentDescription }.ifBlank { "Comment" },
                    commentControlCenterY = commentNode.centerY,
                    hasReplyControl = replyNode != null,
                    replyControlLabel = replyNode?.let { it.text.ifBlank { it.contentDescription } }.orEmpty(),
                    topBound = topBound,
                    bottomBound = bottomBound
                )
            }

            prevEndIdx = endIdx
            prevBottomBound = bottomBound
        }

        return posts
    }

    /**
     * Selects the requested post from extracted posts while skipping already inspected signatures.
     * Supports "first post" (default top post, or first ordinary non-pinned when preferNonPinned=true)
     * and keyword matching against author/content.
     */
    fun selectTargetPost(
        posts: List<SocialPostSnapshot>,
        query: String,
        preferNonPinned: Boolean = false,
        skipSignatures: Set<String> = emptySet()
    ): SocialPostSnapshot? {
        val candidates = posts.filterNot { it.signature in skipSignatures }
        if (candidates.isEmpty()) return null

        val cleanQuery = query.trim().lowercase()
        val wantsNonPinned = preferNonPinned ||
            cleanQuery.contains("non-pinned") ||
            cleanQuery.contains("not pinned") ||
            cleanQuery.contains("unpinned") ||
            cleanQuery.contains("ordinary") ||
            cleanQuery.contains("latest") ||
            cleanQuery.contains("newest")

        val wantsPinned = cleanQuery.contains("pinned") && !wantsNonPinned
        if (wantsPinned) {
            return candidates.firstOrNull { it.isPinned }
        }

        val isFirstPostRequest = cleanQuery.isEmpty() ||
            cleanQuery in setOf("first", "first post", "1st", "1st post", "top post", "latest post", "ordinary first post", "প্রথম পোস্ট", "প্রথম") ||
            (cleanQuery.contains("first") && cleanQuery.contains("post")) ||
            (cleanQuery.contains("latest") && cleanQuery.contains("post")) ||
            cleanQuery.contains("প্রথম")

        if (isFirstPostRequest) {
            return if (wantsNonPinned) {
                candidates.firstOrNull { !it.isPinned }
            } else {
                candidates.firstOrNull()
            }
        }

        val stop = setOf("the", "a", "an", "on", "my", "in", "of", "to", "for", "post", "facebook", "profile", "find", "open")
        val tokens = cleanQuery.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in stop }
        if (tokens.isEmpty()) {
            return if (wantsNonPinned) candidates.firstOrNull { !it.isPinned } else candidates.firstOrNull()
        }
        return candidates.mapNotNull { post ->
            val blob = "${post.author} ${post.content} ${post.timestamp}".lowercase()
            val hits = tokens.count { tok -> blob.contains(tok) }
            if (hits == 0) null else post to hits
        }.maxByOrNull { it.second }?.first
    }

    /**
     * Extracts individual comments and their associated Reply controls from an open Facebook comments sheet.
     */
    fun extractCommentsFromScreen(nodes: List<SocialUiNode>): List<SocialCommentSnapshot> {
        val visible = nodes.filter { it.isVisible }
        if (visible.isEmpty()) return emptyList()

        val hasBounds = visible.count { it.bottom > it.top } >= 3
        val ordered = if (hasBounds) {
            visible.sortedWith(compareBy<SocialUiNode> { it.top }.thenBy { it.left })
        } else {
            visible
        }

        val replyIndices = ordered.indices.filter { idx ->
            val n = ordered[idx]
            isReplyControlLabel(n.text.trim().lowercase(), n.contentDescription.trim().lowercase())
        }
        if (replyIndices.isEmpty()) return emptyList()

        val comments = ArrayList<SocialCommentSnapshot>(replyIndices.size)
        var prevReplyIdx = -1
        for ((idx, replyIdx) in replyIndices.withIndex()) {
            val replyNode = ordered[replyIdx]
            val start = prevReplyIdx + 1
            val slice = ordered.subList(start.coerceAtMost(replyIdx), replyIdx)
            val lines = slice.mapNotNull { n ->
                val raw = n.text.trim().ifBlank { n.contentDescription.trim() }.replace(Regex("\\s+"), " ")
                val low = raw.lowercase()
                when {
                    raw.isBlank() -> null
                    n.isEditable -> null
                    isActionChromeLabel(low) -> null
                    isPostLikeActionLabel(low, low) || isPostCommentActionLabel(low, low) || isPostShareActionLabel(low, low) -> null
                    isReplyControlLabel(low, low) -> null
                    low.contains("write a comment") || low.contains("write a reply") || low.contains("মন্তব্য লিখুন") -> null
                    else -> raw
                }
            }.distinct()

            val timestamp = lines.firstOrNull { TIMESTAMP_REGEX.containsMatchIn(it.lowercase()) || it.lowercase() == "just now" }.orEmpty()
            val bodyCandidates = lines.filterNot { it == timestamp }
            val author = bodyCandidates.firstOrNull { it.length in 2..40 && it.count { c -> c == ' ' } <= 4 }.orEmpty()
            val body = bodyCandidates.drop(if (author.isNotEmpty() && bodyCandidates.size > 1) 1 else 0).joinToString(" ").trim()

            if (author.isNotEmpty() || body.isNotEmpty()) {
                val sig = "${author.lowercase()}|${body.lowercase().take(100)}|$timestamp".hashCode().toUInt().toString(16)
                comments += SocialCommentSnapshot(
                    indexOnScreen = idx,
                    signature = sig,
                    author = author,
                    text = body.ifBlank { author },
                    timestamp = timestamp,
                    hasReplyControl = true,
                    replyControlLabel = replyNode.text.ifBlank { replyNode.contentDescription }.ifBlank { "Reply" },
                    replyControlCenterY = replyNode.centerY,
                    topBound = slice.minOfOrNull { it.top } ?: replyNode.top
                )
            }
            prevReplyIdx = replyIdx
        }
        return comments
    }

    fun selectTargetComment(
        comments: List<SocialCommentSnapshot>,
        targetQuery: String
    ): SocialCommentSnapshot? {
        if (comments.isEmpty()) return null
        val clean = targetQuery.trim().lowercase()
        if (clean.isEmpty() || clean in setOf("first", "first comment", "top", "top comment", "latest", "প্রথম কমেন্ট")) {
            return comments.first()
        }
        val tokens = clean.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }
        if (tokens.isEmpty()) return comments.first()
        return comments.mapNotNull { c ->
            val blob = "${c.author} ${c.text}".lowercase()
            val hits = tokens.count { blob.contains(it) }
            if (hits == 0) null else c to hits
        }.maxByOrNull { it.second }?.first
    }

    private fun isPostCommentActionLabel(text: String, desc: String): Boolean =
        text == "comment" || text == "comments" || text == "কমেন্ট" || text == "মন্তব্য" ||
            desc == "comment" || desc == "comments" || desc.startsWith("comment button") ||
            desc.startsWith("comment on ") || Regex("""^\d+\s+comments?$""").matches(text) ||
            Regex("""^\d+\s+comments?$""").matches(desc)

    private fun isPostLikeActionLabel(text: String, desc: String): Boolean =
        text == "like" || text == "liked" || text == "unlike" || text == "লাইক" ||
            desc == "like" || desc.startsWith("like button") || desc.startsWith("unlike")

    private fun isPostShareActionLabel(text: String, desc: String): Boolean =
        text == "share" || text == "শেয়ার" || desc == "share" || desc.startsWith("share button")

    private fun isReplyControlLabel(text: String, desc: String): Boolean =
        text == "reply" || desc == "reply" || desc.startsWith("reply to ") || desc.startsWith("reply button") ||
            text == "উত্তর" || text == "রিপ্লাই"

    private fun isPinnedMarkerLabel(label: String): Boolean =
        label == "pinned" || label == "pinned post" || label.startsWith("pinned post") ||
            label == "পিন করা" || label == "পিন পোস্ট"

    private fun isActionChromeLabel(lower: String): Boolean = lower in setOf(
        "home", "friends", "video", "watch", "marketplace", "notifications", "menu",
        "search", "back", "navigate up", "more", "more options", "posts", "about",
        "photos", "videos", "reels", "edit profile", "add to story", "see your about info",
        "what's on your mind?", "create post", "filters", "manage posts", "featured",
        "intro", "details", "all", "send", "hide", "report", "copy link"
    )

    private val TIMESTAMP_REGEX = Regex("""(?i)\b(?:\d+\s*(?:s|sec|m|min|mins|h|hr|hrs|d|w|wk|mo|y|yr)|just now|yesterday|today)\b|(?:[০-৯]+\s*(?:মিনিট|ঘণ্টা|দিন|সপ্তাহ))""")
    private val REACTION_COUNT_REGEX = Regex("""(?i)^\d+(?:[.,]\d+)?[kmb]?\s*(?:likes?|comments?|shares?|reactions?|views?)?$""")

    fun extractVisibleNotifications(nodes: List<SocialUiNode>, limit: Int = 6): List<String> {
        val result = LinkedHashSet<String>()
        for (node in nodes) {
            if (!node.isVisible) continue
            val raw = node.text.trim().ifBlank { node.contentDescription.trim() }
            if (raw.length < 10) continue
            val normalized = raw.replace(Regex("\\s+"), " ").trim()
            val lower = normalized.lowercase()
            if (lower in NOTIFICATION_IGNORED_LABELS) continue
            if (lower.startsWith("tab ") || lower.startsWith("navigate up")) continue
            val looksLikeNotification = lower.contains("liked") ||
                lower.contains("commented") ||
                lower.contains("reacted") ||
                lower.contains("shared") ||
                lower.contains("mentioned") ||
                lower.contains("tagged") ||
                lower.contains("friend request") ||
                lower.contains("birthday") ||
                lower.contains("invited") ||
                lower.contains("লাইক") ||
                lower.contains("কমেন্ট") ||
                lower.contains("মন্তব্য") ||
                lower.contains("শেয়ার") ||
                Regex("""\b\d+\s*[mhwd]\b""").containsMatchIn(lower) ||
                normalized.length >= 24
            if (looksLikeNotification) {
                result.add(normalized.take(180))
                if (result.size >= limit.coerceAtLeast(1)) break
            }
        }
        return result.toList()
    }
}
