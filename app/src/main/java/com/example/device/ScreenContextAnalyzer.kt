package com.example.device

import android.app.assist.AssistStructure
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import kotlin.math.abs
import kotlin.math.roundToInt

data class RawScreenNode(
    val text: String = "",
    val contentDescription: String = "",
    val hint: String = "",
    val viewId: String = "",
    val className: String = "",
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isPassword: Boolean = false,
    val isVisible: Boolean = true,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val centerXPercent: Float = -1f,
    val centerYPercent: Float = -1f,
    val isScrollable: Boolean = false,
    val isChecked: Boolean = false,
    val isSelected: Boolean = false,
    val isEnabled: Boolean = true,
    val depth: Int = 0,
    val containerHint: String = ""
)

data class ScreenElementNode(
    val index: Int,
    val role: String,
    val label: String,
    val viewIdTail: String = "",
    val centerXPercent: Float = -1f,
    val centerYPercent: Float = -1f,
    val boundsSummary: String = "",
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isScrollable: Boolean = false,
    val isChecked: Boolean = false,
    val isSelected: Boolean = false,
    val isSponsoredOrAd: Boolean = false,
    val containerHint: String = ""
)

data class VisualBandHint(
    val centerXPercent: Float,
    val centerYPercent: Float,
    val topPercent: Float,
    val bottomPercent: Float,
    val contrastScore: Float
)

data class ScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val windowTitle: String = "",
    val visibleTexts: List<String> = emptyList(),
    val interactiveElements: List<String> = emptyList(),
    val redactedSensitiveCount: Int = 0,
    val capturedAtMs: Long = System.currentTimeMillis(),
    val isExternalApp: Boolean = false,
    val structuredElements: List<ScreenElementNode> = emptyList(),
    val ocrTexts: List<String> = emptyList(),
    val inferredSection: String = "",
    val hasScrollableContent: Boolean = false,
    val sponsoredCount: Int = 0,
    val layoutFingerprint: String = ""
)

object ScreenContextAnalyzer {

    private val SENSITIVE_VIEW_KEYWORDS = setOf(
        "password",
        "passcode",
        "pin",
        "otp",
        "cvv",
        "security_code",
        "credit_card",
        "card_number",
        "ssn",
        "secret",
        "token"
    )

    private val EXACT_OR_LEADING_AD_LABELS = listOf(
        "sponsored",
        "ad ·",
        "ad·",
        "ads by",
        "promoted",
        "promoted by",
        "advertisement",
        "paid partnership",
        "visit advertiser",
        "স্পন্সরড",
        "বিজ্ঞাপন",
        "প্রচারিত"
    )

    private val AD_VIEW_ID_HINTS = listOf(
        "ad_badge",
        "sponsored_label",
        "sponsored_badge",
        "promoted_video",
        "ad_cta",
        "ad_attribution",
        "ad_overlay",
        "ad_info_button",
        "ads_badge"
    )

    @Volatile
    var latestAssistSnapshot: ScreenSnapshot? = null
        private set

    @Volatile
    var ocrExtractorOverride: ((Bitmap) -> List<String>)? = null

    fun updateAssistSnapshot(snapshot: ScreenSnapshot?) {
        if (snapshot != null && (snapshot.visibleTexts.isNotEmpty() || snapshot.interactiveElements.isNotEmpty() || snapshot.ocrTexts.isNotEmpty())) {
            latestAssistSnapshot = snapshot
        }
    }

    fun clearAssistSnapshot() {
        latestAssistSnapshot = null
    }

    fun isSensitiveNode(
        isPassword: Boolean,
        viewId: String?,
        label: String?,
        isEditable: Boolean = false
    ): Boolean {
        if (isPassword) return true
        val idLower = viewId.orEmpty().lowercase()
        if (SENSITIVE_VIEW_KEYWORDS.any { keyword -> idLower.contains(keyword) }) return true
        val labelLower = label.orEmpty().lowercase()
        return isEditable && SENSITIVE_VIEW_KEYWORDS.any { keyword ->
            keyword.length >= 3 && labelLower.contains(keyword)
        }
    }

    fun isSponsoredOrAdSignal(
        label: String?,
        viewId: String? = null,
        containerHint: String? = null
    ): Boolean {
        val rawLabel = label.orEmpty().trim()
        val lowerLabel = rawLabel.lowercase()
        val lowerId = viewId.orEmpty().lowercase()
        val lowerContainer = containerHint.orEmpty().lowercase()

        if (AD_VIEW_ID_HINTS.any { lowerId.contains(it) }) return true
        if (EXACT_OR_LEADING_AD_LABELS.any { kw ->
                lowerContainer == kw ||
                    lowerContainer.startsWith("$kw ") ||
                    lowerContainer.contains("· $kw") ||
                    lowerContainer.contains("$kw ·")
            }
        ) {
            return true
        }
        if (lowerLabel.isEmpty()) return false
        if (lowerLabel == "ad" || lowerLabel.startsWith("ad ") || lowerLabel.contains(" · ad")) return true
        if (EXACT_OR_LEADING_AD_LABELS.any { kw ->
                lowerLabel == kw ||
                    lowerLabel.startsWith(kw) ||
                    lowerLabel.contains(" · $kw") ||
                    lowerLabel.contains("• $kw") ||
                    lowerLabel.contains("|$kw")
            }
        ) {
            return true
        }
        if (lowerLabel.contains("visit advertiser") || lowerLabel.contains("sponsored ·")) return true
        return false
    }

    fun extractFromRawNodes(
        nodes: List<RawScreenNode>,
        packageName: String,
        appLabel: String,
        windowTitle: String = "",
        isExternalApp: Boolean = false,
        capturedAtMs: Long = System.currentTimeMillis()
    ): ScreenSnapshot {
        val visibleTexts = LinkedHashSet<String>()
        val interactive = LinkedHashSet<String>()
        val structured = ArrayList<ScreenElementNode>(40)
        var redactedCount = 0
        var hasScrollable = false
        var sponsoredCount = 0

        for (node in nodes) {
            if (!node.isVisible) continue
            if (node.isScrollable) hasScrollable = true

            val primaryText = node.text.trim()
            val descText = node.contentDescription.trim()
            val hintText = node.hint.trim()
            val candidateLabel = when {
                primaryText.isNotEmpty() -> primaryText
                descText.isNotEmpty() -> descText
                hintText.isNotEmpty() -> hintText
                else -> ""
            }

            if (isSensitiveNode(node.isPassword, node.viewId, candidateLabel, node.isEditable)) {
                redactedCount += 1
                continue
            }

            val isAd = isSponsoredOrAdSignal(
                label = candidateLabel,
                viewId = node.viewId,
                containerHint = node.containerHint
            )
            if (isAd) sponsoredCount++

            if (primaryText.isNotEmpty()) {
                val cleaned = primaryText.replace(Regex("\\s+"), " ").take(220)
                if (cleaned.length >= 2 || cleaned.any { it.isLetterOrDigit() }) {
                    visibleTexts.add(cleaned)
                }
            } else if (descText.isNotEmpty()) {
                val cleanedDesc = descText.replace(Regex("\\s+"), " ").take(180)
                if (cleanedDesc.length >= 2) {
                    visibleTexts.add(cleanedDesc)
                }
            }

            val role = resolveNodeRole(node)
            if ((node.isClickable || node.isEditable) && candidateLabel.isNotEmpty()) {
                val cleanedLabel = candidateLabel.replace(Regex("\\s+"), " ").take(80)
                val entry = "[$role] $cleanedLabel"
                interactive.add(entry)
            }

            if (structured.size < 90 && (candidateLabel.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable)) {
                val cleanLabel = candidateLabel.replace(Regex("\\s+"), " ").take(140)
                val idTail = node.viewId.substringAfterLast('/').trim()
                val boundsStr = if (node.right > node.left && node.bottom > node.top) {
                    "${node.left},${node.top}-${node.right},${node.bottom}"
                } else ""
                structured.add(
                    ScreenElementNode(
                        index = structured.size,
                        role = role,
                        label = cleanLabel.ifBlank { idTail.ifBlank { role } },
                        viewIdTail = idTail,
                        centerXPercent = node.centerXPercent,
                        centerYPercent = node.centerYPercent,
                        boundsSummary = boundsStr,
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        isChecked = node.isChecked,
                        isSelected = node.isSelected,
                        isSponsoredOrAd = isAd,
                        containerHint = node.containerHint.take(80)
                    )
                )
            }

            if (visibleTexts.size >= 110 && interactive.size >= 55 && structured.size >= 90) break
        }

        val visibleList = visibleTexts.take(110)
        val interactiveList = interactive.take(55)
        val resolvedLabel = appLabel.ifBlank { packageName.ifBlank { "Active Screen" } }
        val resolvedTitle = windowTitle.trim().take(120)
        val section = inferScreenSection(
            packageName = packageName,
            windowTitle = resolvedTitle,
            visibleTexts = visibleList,
            interactiveElements = interactiveList,
            structuredElements = structured
        )
        val fingerprint = computeLayoutFingerprint(
            packageName = packageName,
            windowTitle = resolvedTitle,
            visibleTexts = visibleList,
            interactiveElements = interactiveList
        )

        return ScreenSnapshot(
            packageName = packageName,
            appLabel = resolvedLabel,
            windowTitle = resolvedTitle,
            visibleTexts = visibleList,
            interactiveElements = interactiveList,
            redactedSensitiveCount = redactedCount,
            capturedAtMs = capturedAtMs,
            isExternalApp = isExternalApp,
            structuredElements = structured,
            ocrTexts = emptyList(),
            inferredSection = section,
            hasScrollableContent = hasScrollable,
            sponsoredCount = sponsoredCount,
            layoutFingerprint = fingerprint
        )
    }

    fun mergeOcrFallback(
        snapshot: ScreenSnapshot?,
        ocrLines: List<String>,
        visualBands: List<VisualBandHint> = emptyList(),
        packageNameFallback: String = "active.window",
        appLabelFallback: String = "Active Screen"
    ): ScreenSnapshot? {
        val cleanOcr = ocrLines
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(60)
        if (snapshot == null && cleanOcr.isEmpty() && visualBands.isEmpty()) return null

        val base = snapshot ?: ScreenSnapshot(
            packageName = packageNameFallback,
            appLabel = appLabelFallback,
            isExternalApp = true
        )
        val mergedVisible = (base.visibleTexts + cleanOcr).distinct().take(90)
        val syntheticStructured = if (base.structuredElements.isEmpty() && visualBands.isNotEmpty()) {
            visualBands.take(12).mapIndexed { idx, band ->
                val labelHint = cleanOcr.getOrNull(idx) ?: "Visual Region ${idx + 1}"
                ScreenElementNode(
                    index = idx,
                    role = "VisualOCR",
                    label = labelHint.take(100),
                    centerXPercent = band.centerXPercent,
                    centerYPercent = band.centerYPercent,
                    isClickable = true,
                    isSponsoredOrAd = isSponsoredOrAdSignal(labelHint)
                )
            }
        } else {
            base.structuredElements
        }

        val updatedSection = if (base.inferredSection.isNotBlank()) {
            base.inferredSection
        } else {
            inferScreenSection(
                packageName = base.packageName,
                windowTitle = base.windowTitle,
                visibleTexts = mergedVisible,
                interactiveElements = base.interactiveElements,
                structuredElements = syntheticStructured
            )
        }
        val fp = computeLayoutFingerprint(
            packageName = base.packageName,
            windowTitle = base.windowTitle,
            visibleTexts = mergedVisible,
            interactiveElements = base.interactiveElements
        )
        return base.copy(
            visibleTexts = mergedVisible,
            ocrTexts = cleanOcr,
            structuredElements = syntheticStructured,
            inferredSection = updatedSection,
            sponsoredCount = maxOf(base.sponsoredCount, cleanOcr.count { isSponsoredOrAdSignal(it) }),
            layoutFingerprint = fp
        )
    }

    /**
     * Lightweight pure-Android bitmap luminance/edge band scanner for offline/fallback OCR region
     * localization when the Accessibility tree exposes sparse or missing node labels.
     */
    fun detectVisualTextRegionsFromBitmap(
        bitmap: Bitmap,
        maxRegions: Int = 10
    ): List<VisualBandHint> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 16 || h < 16) return emptyList()

        val rowStep = (h / 48).coerceAtLeast(1)
        val colStep = (w / 32).coerceAtLeast(1)
        val rowScores = FloatArray((h + rowStep - 1) / rowStep)

        var rIdx = 0
        var y = 0
        while (y < h && rIdx < rowScores.size) {
            var prevLum = -1f
            var transitions = 0f
            var x = 0
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val lum = (Color.red(px) * 0.299f + Color.green(px) * 0.587f + Color.blue(px) * 0.114f)
                if (prevLum >= 0f && abs(lum - prevLum) > 28f) {
                    transitions += 1f
                }
                prevLum = lum
                x += colStep
            }
            rowScores[rIdx] = transitions / ((w / colStep).coerceAtLeast(1))
            rIdx++
            y += rowStep
        }

        val bands = mutableListOf<VisualBandHint>()
        var inBand = false
        var startRow = 0
        var peakScore = 0f
        for (i in rowScores.indices) {
            val active = rowScores[i] >= 0.08f
            if (active && !inBand) {
                inBand = true
                startRow = i
                peakScore = rowScores[i]
            } else if (active && inBand) {
                if (rowScores[i] > peakScore) peakScore = rowScores[i]
            } else if (!active && inBand) {
                inBand = false
                val topPct = ((startRow * rowStep).toFloat() / h * 100f).coerceIn(0f, 100f)
                val bottomPct = (((i * rowStep).toFloat() / h) * 100f).coerceIn(topPct, 100f)
                if (bottomPct - topPct >= 1.5f) {
                    bands += VisualBandHint(
                        centerXPercent = 50f,
                        centerYPercent = ((topPct + bottomPct) / 2f).coerceIn(2f, 98f),
                        topPercent = topPct,
                        bottomPercent = bottomPct,
                        contrastScore = peakScore
                    )
                }
            }
        }
        if (inBand) {
            val topPct = ((startRow * rowStep).toFloat() / h * 100f).coerceIn(0f, 100f)
            val bottomPct = 98f
            bands += VisualBandHint(
                centerXPercent = 50f,
                centerYPercent = ((topPct + bottomPct) / 2f).coerceIn(2f, 98f),
                topPercent = topPct,
                bottomPercent = bottomPct,
                contrastScore = peakScore
            )
        }
        return bands.sortedByDescending { it.contrastScore }.take(maxRegions)
    }

    fun shouldUseOcrFallback(snapshot: ScreenSnapshot?): Boolean {
        if (snapshot == null) return true
        val meaningfulTexts = snapshot.visibleTexts.count { it.length >= 3 }
        return meaningfulTexts < 3 || snapshot.interactiveElements.isEmpty()
    }

    fun inferScreenSection(
        packageName: String,
        windowTitle: String,
        visibleTexts: List<String>,
        interactiveElements: List<String>,
        structuredElements: List<ScreenElementNode>
    ): String {
        val blob = (listOf(packageName, windowTitle) + visibleTexts.take(25) + interactiveElements.take(15))
            .joinToString(" ")
            .lowercase()

        return when {
            "captcha" in blob || "two-factor" in blob || "enter login code" in blob || "security check" in blob ->
                "Security / Login Check"
            "comment" in blob && ("write a comment" in blob || "add a comment" in blob || "মন্তব্য" in blob) ->
                "Comments Sheet"
            "com.android.settings" in packageName.lowercase() || "settings" in windowTitle.lowercase() ->
                "Android Settings"
            "contacts" in packageName.lowercase() || ("first name" in blob && "phone" in blob && "save" in blob) ||
                "create contact" in blob || "new contact" in blob ->
                "Contacts / Save Contact"
            "youtube" in packageName.lowercase() && ("skip ad" in blob || "enter fullscreen" in blob || "subscribe" in blob && "like this video" in blob) ->
                "YouTube Player"
            "youtube" in packageName.lowercase() || ("search results" in blob && ("views" in blob || "minutes" in blob)) ->
                "YouTube Search / Feed"
            "facebook" in packageName.lowercase() && ("edit profile" in blob || "add to story" in blob || ("posts" in blob && ("about" in blob || "friends" in blob || "followers" in blob))) ->
                if ("pinned" in blob || ("like" in blob && "comment" in blob)) "Facebook Profile Posts" else "Facebook Profile"
            "facebook" in packageName.lowercase() && ("what's on your mind" in blob || "like" in blob && "share" in blob) ->
                "Facebook Feed"
            "dialog" in windowTitle.lowercase() || ("cancel" in blob && ("ok" in blob || "allow" in blob || "confirm" in blob || "delete" in blob)) ->
                "Dialog / Confirmation Popup"
            structuredElements.any { it.isEditable } && ("search" in blob || "query" in blob) ->
                "Search / Input View"
            else -> "App Screen"
        }
    }

    fun computeLayoutFingerprint(
        packageName: String,
        windowTitle: String,
        visibleTexts: List<String>,
        interactiveElements: List<String>
    ): String {
        val core = buildString {
            append(packageName.lowercase())
            append('|')
            append(windowTitle.lowercase())
            append('|')
            append(visibleTexts.take(12).joinToString(";"))
            append('|')
            append(interactiveElements.take(10).joinToString(";"))
        }
        return "${packageName}:${core.hashCode()}"
    }

    private fun resolveNodeRole(node: RawScreenNode): String = when {
        node.isEditable -> "Input"
        node.className.contains("Button", ignoreCase = true) -> "Button"
        node.className.contains("Switch", ignoreCase = true) || node.className.contains("Toggle", ignoreCase = true) -> "Switch"
        node.className.contains("CheckBox", ignoreCase = true) -> "Checkbox"
        node.isScrollable -> "ScrollList"
        node.isClickable -> "Control"
        else -> "Text"
    }

    fun formatForAiPrompt(
        snapshot: ScreenSnapshot,
        maxChars: Int = 3000
    ): String = buildString {
        appendLine("App: ${snapshot.appLabel} (${snapshot.packageName.ifBlank { "unknown" }})")
        if (snapshot.windowTitle.isNotBlank()) {
            appendLine("Window: ${snapshot.windowTitle}")
        }
        if (snapshot.inferredSection.isNotBlank()) {
            appendLine("Detected Section: ${snapshot.inferredSection} | Scrollable: ${snapshot.hasScrollableContent} | Sponsored/Ad Items: ${snapshot.sponsoredCount}")
        }
        if (snapshot.visibleTexts.isNotEmpty()) {
            appendLine("Visible Screen Text:")
            for (line in snapshot.visibleTexts) {
                if (length >= maxChars - 560) break
                appendLine("- $line")
            }
        }
        if (snapshot.ocrTexts.isNotEmpty() && length < maxChars - 400) {
            appendLine("OCR Fallback Text:")
            for (ocr in snapshot.ocrTexts) {
                if (length >= maxChars - 280) break
                appendLine("- $ocr")
            }
        }
        if (snapshot.structuredElements.isNotEmpty() && length < maxChars - 180) {
            appendLine("Interactive & Structured UI Elements:")
            for (el in snapshot.structuredElements.filter { it.isClickable || it.isEditable || it.isSponsoredOrAd || it.isChecked || it.isSelected }) {
                if (length >= maxChars - 60) break
                val coordTag = if (el.centerXPercent >= 0f && el.centerYPercent >= 0f) {
                    " @(${el.centerXPercent.roundToInt()}%,${el.centerYPercent.roundToInt()}%)"
                } else ""
                val adTag = if (el.isSponsoredOrAd) " [AD/SPONSORED]" else ""
                val stateTag = buildList {
                    if (el.isChecked) add("checked")
                    if (el.isSelected) add("selected")
                }.joinToString(",").let { if (it.isNotEmpty()) " [$it]" else "" }
                appendLine("- #${el.index} [${el.role}] ${el.label}$coordTag$stateTag$adTag")
            }
        } else if (snapshot.interactiveElements.isNotEmpty() && length < maxChars - 120) {
            appendLine("Interactive Controls:")
            for (ctrl in snapshot.interactiveElements) {
                if (length >= maxChars - 40) break
                appendLine("- $ctrl")
            }
        }
        if (snapshot.redactedSensitiveCount > 0) {
            appendLine("(${snapshot.redactedSensitiveCount} password/sensitive field(s) redacted for privacy.)")
        }
    }.trim()

    fun extractFromAssistStructure(
        context: Context,
        structure: AssistStructure?
    ): ScreenSnapshot? {
        if (structure == null || structure.windowNodeCount <= 0) return null
        val nodes = ArrayList<RawScreenNode>(64)
        var detectedPkg = ""
        var detectedTitle = ""

        for (i in 0 until structure.windowNodeCount) {
            val window = structure.getWindowNodeAt(i)
            val title = window.title?.toString().orEmpty()
            if (detectedTitle.isBlank() && title.isNotBlank()) {
                detectedTitle = title
            }
            val root = window.rootViewNode ?: continue
            if (detectedPkg.isBlank()) {
                detectedPkg = root.idPackage?.toString().orEmpty()
            }
            collectAssistViewNodes(root, nodes, limit = 260, depth = 0)
        }

        val resolvedPkg = detectedPkg.ifBlank { "active.window" }
        val appLabel = resolveAppLabel(context, resolvedPkg)
        return extractFromRawNodes(
            nodes = nodes,
            packageName = resolvedPkg,
            appLabel = appLabel,
            windowTitle = detectedTitle,
            isExternalApp = resolvedPkg != context.packageName,
            capturedAtMs = System.currentTimeMillis()
        )
    }

    private fun collectAssistViewNodes(
        node: AssistStructure.ViewNode,
        out: MutableList<RawScreenNode>,
        limit: Int,
        depth: Int
    ) {
        if (out.size >= limit) return
        val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hint.orEmpty()
        } else {
            ""
        }
        val inputType = node.inputType
        val isPasswordInput = (inputType and android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) ==
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            (inputType and android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) ==
            android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD ||
            (inputType and android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ==
            android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD

        out.add(
            RawScreenNode(
                text = node.text?.toString().orEmpty(),
                contentDescription = node.contentDescription?.toString().orEmpty(),
                hint = hintText,
                viewId = node.idEntry.orEmpty(),
                className = node.className.orEmpty(),
                isClickable = node.isClickable,
                isEditable = inputType != 0,
                isPassword = isPasswordInput,
                isVisible = node.visibility == android.view.View.VISIBLE,
                left = node.left,
                top = node.top,
                right = node.left + node.width,
                bottom = node.top + node.height,
                isChecked = node.isChecked,
                isSelected = node.isSelected,
                isEnabled = node.isEnabled,
                depth = depth
            )
        )
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            node.getChildAt(i)?.let { collectAssistViewNodes(it, out, limit, depth + 1) }
        }
    }

    fun resolveAppLabel(context: Context, packageName: String): String {
        if (packageName.isBlank() || packageName == "active.window") return "Active Screen"
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }
}
