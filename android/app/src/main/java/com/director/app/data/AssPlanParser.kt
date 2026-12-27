package com.director.app.data

import com.director.app.model.AssetAnimation
import com.director.app.model.AssetPlacement
import com.director.app.model.AssetType
import com.director.app.model.CropKeyframe
import com.director.app.model.CropMode
import com.director.app.model.EditableCaptionLine
import com.director.app.model.EditablePlanItem
import com.director.app.model.FixPlanDiff
import com.director.app.model.FlashEffect
import com.director.app.model.ParsedAssPlan
import com.director.app.model.PlanAsset
import com.director.app.model.PlanCheckReport
import com.director.app.model.PlanIssue
import com.director.app.model.PlanIssueSeverity
import com.director.app.model.SfxEvent
import com.director.app.model.StyleOverride
import com.director.app.model.TimelineTrackCategory
import com.director.app.model.ZoomEffect
import com.director.app.model.ZoomType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object AssPlanParser {

    private val posRegex = Regex("""\\pos\(\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*\)""")
    private val moveRegex = Regex(
        """\\move\(\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)(?:\s*,\s*[-+]?\d+(?:\.\d+)?\s*,\s*[-+]?\d+(?:\.\d+)?)?\s*\)"""
    )
    private val tagBlockRegex = Regex("""\{[^}]*\}""")
    private val animTagRegex = Regex(
        """\\(?:fad\([^)]*\)|fade\([^)]*\)|blur\d+(?:\.\d+)?|t\([^)]*\)|fscx\d+(?:\.\d+)?|fscy\d+(?:\.\d+)?)"""
    )

    const val CANVAS_WIDTH = 1080
    const val CANVAS_HEIGHT = 1920

    private val assTimestampRegex = Regex("""^(\d+):([0-5]?\d):([0-5]?\d(?:\.\d{1,3})?)$""")
    private val validAssetAnimations = setOf("float", "pop", "slide", "slideup", "slide_up", "blurin", "blur-in", "blur_in", "fade", "none")

    fun parse(content: String): ParsedAssPlan {
        val assets = mutableListOf<PlanAsset>()
        val crops = mutableListOf<CropKeyframe>()
        val zooms = mutableListOf<ZoomEffect>()
        val flashes = mutableListOf<FlashEffect>()
        val styles = linkedMapOf<String, StyleOverride>()
        val sfxList = mutableListOf<SfxEvent>()
        val removeTargets = mutableListOf<String>()
        var dialogueCount = 0

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("Dialogue:", ignoreCase = true)) {
                dialogueCount++
                return@forEach
            }

            if (!line.startsWith(";")) return@forEach
            val commentBody = line.removePrefix(";").trim()

            when {
                commentBody.startsWith("asset:", ignoreCase = true) -> {
                    parseAssetDirective(commentBody.substringAfter(":").trim())?.let {
                        assets.add(it)
                    }
                }

                commentBody.startsWith("crop:", ignoreCase = true) -> {
                    crops.addAll(parseCropDirective(commentBody.substringAfter(":").trim()))
                }

                commentBody.startsWith("zoom:", ignoreCase = true) -> {
                    zooms.addAll(parseZoomDirective(commentBody.substringAfter(":").trim()))
                }

                commentBody.startsWith("flash:", ignoreCase = true) -> {
                    flashes.addAll(parseFlashDirective(commentBody.substringAfter(":").trim()))
                }

                commentBody.startsWith("style:", ignoreCase = true) -> {
                    parseStyleDirective(commentBody.substringAfter(":").trim())?.let {
                        styles[it.id] = it
                    }
                }

                commentBody.startsWith("sfx:", ignoreCase = true) -> {
                    parseSfxDirective(commentBody.substringAfter(":").trim())?.let {
                        sfxList.add(it)
                    }
                }

                commentBody.startsWith("remove:", ignoreCase = true) -> {
                    val target = commentBody.substringAfter(":").trim()
                    if (target.isNotBlank()) {
                        removeTargets.add(target)
                    }
                }
            }
        }

        return ParsedAssPlan(
            assets = assets,
            cropKeyframes = crops.sortedBy { it.timeSec },
            zoomEffects = zooms.sortedBy { it.startSec },
            flashEffects = flashes.sortedBy { it.timeSec },
            styleOverrides = styles.values.toList(),
            sfxEvents = sfxList.sortedBy { it.timeSec },
            removeTargets = removeTargets,
            dialogueCount = dialogueCount
        )
    }

    /**
     * Validates a .ass plan before rendering, reporting bad lines, bad times,
     * out-of-range values, canvas mismatches, and unknown names.
     */
    fun checkPlan(
        content: String,
        isFixPlan: Boolean = false,
        videoDurationSec: Double? = null,
        existingPlanTargets: Set<String>? = null
    ): PlanCheckReport {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val issues = mutableListOf<PlanIssue>()

        var playResX: Int? = null
        var playResY: Int? = null
        var currentSection = ""
        val declaredStyles = mutableSetOf<String>()
        val seenAssetIds = mutableMapOf<String, Int>()
        val knownDialogueNames = mutableSetOf<String>()
        val styleDirectives = mutableListOf<Triple<Int, String, String>>()
        val removeDirectives = mutableListOf<Triple<Int, String, String>>()

        fun addIssue(lineNumber: Int, severity: PlanIssueSeverity, message: String, rawLine: String) {
            issues.add(
                PlanIssue(
                    lineNumber = lineNumber,
                    severity = severity,
                    message = message,
                    rawLine = rawLine.trim()
                )
            )
        }

        fun checkDurationBound(lineNumber: Int, timeSec: Double, label: String, rawLine: String) {
            if (videoDurationSec != null && videoDurationSec > 0.0 && timeSec > videoDurationSec + 0.05) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.WARNING,
                    "$label (${formatSec(timeSec)}s) is past video end (${formatSec(videoDurationSec)}s).",
                    rawLine
                )
            }
        }

        lines.forEachIndexed { idx, rawLine ->
            val lineNumber = idx + 1
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed

            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                currentSection = trimmed.lowercase()
                return@forEachIndexed
            }

            if (currentSection == "[script info]" && !trimmed.startsWith(";")) {
                if (trimmed.startsWith("PlayResX:", ignoreCase = true)) {
                    val value = trimmed.substringAfter(":").trim().toIntOrNull()
                    if (value == null || value <= 0) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Invalid PlayResX value.", rawLine)
                    } else {
                        playResX = value
                    }
                } else if (trimmed.startsWith("PlayResY:", ignoreCase = true)) {
                    val value = trimmed.substringAfter(":").trim().toIntOrNull()
                    if (value == null || value <= 0) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Invalid PlayResY value.", rawLine)
                    } else {
                        playResY = value
                    }
                }
                return@forEachIndexed
            }

            if ((currentSection == "[v4+ styles]" || currentSection == "[v4 styles]") &&
                trimmed.startsWith("Style:", ignoreCase = true)
            ) {
                val styleName = trimmed.substringAfter(":").trim().substringBefore(",").trim()
                if (styleName.isNotBlank()) {
                    declaredStyles.add(styleName.lowercase())
                }
                return@forEachIndexed
            }

            if (currentSection == "[events]" && trimmed.startsWith("Format:", ignoreCase = true)) {
                val cols = trimmed.substringAfter(":").split(",").map { it.trim().lowercase() }
                if ("name" !in cols) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.WARNING,
                        "Events Format line is missing the Name field used to group items.",
                        rawLine
                    )
                }
                return@forEachIndexed
            }

            if (trimmed.startsWith("Dialogue:", ignoreCase = true)) {
                val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10)
                if (fields.size < 10) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.ERROR,
                        "Malformed Dialogue line: expected 10 comma-separated fields, found ${fields.size}.",
                        rawLine
                    )
                    return@forEachIndexed
                }

                val startSec = parseAssTimestampStrict(fields[1])
                val endSec = parseAssTimestampStrict(fields[2])
                if (startSec == null) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.ERROR,
                        "Invalid Dialogue start time \"${fields[1].trim()}\" (expected H:MM:SS.cc).",
                        rawLine
                    )
                }
                if (endSec == null) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.ERROR,
                        "Invalid Dialogue end time \"${fields[2].trim()}\" (expected H:MM:SS.cc).",
                        rawLine
                    )
                }
                if (startSec != null && endSec != null) {
                    if (endSec <= startSec) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Dialogue end time (${formatSec(endSec)}s) must be after start time (${formatSec(startSec)}s).",
                            rawLine
                        )
                    } else {
                        checkDurationBound(lineNumber, endSec, "Dialogue end", rawLine)
                    }
                }

                val styleName = fields[3].trim()
                if (styleName.isBlank()) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.WARNING,
                        "Dialogue line has an empty Style field.",
                        rawLine
                    )
                } else if (declaredStyles.isNotEmpty() && styleName.lowercase() !in declaredStyles) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.WARNING,
                        "Unknown Dialogue style \"$styleName\" (not listed in V4+ Styles).",
                        rawLine
                    )
                }

                val name = fields[4].trim()
                if (name.isNotBlank()) {
                    knownDialogueNames.add(name.lowercase())
                }
                return@forEachIndexed
            }

            if (!trimmed.startsWith(";")) return@forEachIndexed
            val commentBody = trimmed.removePrefix(";").trim()

            when {
                commentBody.startsWith("asset:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    val parts = payload.split("|").map { it.trim() }
                    if (parts.size < 5) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Malformed ; asset: line. Expected id|image or video|description|start-end|full or x,y,width|animation.",
                            rawLine
                        )
                        return@forEachIndexed
                    }
                    val id = parts[0]
                    if (id.isBlank()) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Asset id cannot be empty.", rawLine)
                    } else {
                        val lowerId = id.lowercase()
                        val prevLine = seenAssetIds[lowerId]
                        if (prevLine != null) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Duplicate asset id \"$id\" (already defined on line $prevLine).",
                                rawLine
                            )
                        } else {
                            seenAssetIds[lowerId] = lineNumber
                        }
                    }

                    val assetType = parts[1].lowercase()
                    if (assetType != "image" && assetType != "video") {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Invalid asset type \"${parts[1]}\" (expected \"image\" or \"video\").",
                            rawLine
                        )
                    }

                    val range = parseTimeRangeStrict(parts[3])
                    if (range == null) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Invalid asset time range \"${parts[3]}\" (expected start-end in seconds).",
                            rawLine
                        )
                    } else {
                        val (s, e) = range
                        if (s < 0.0) {
                            addIssue(lineNumber, PlanIssueSeverity.ERROR, "Asset start time cannot be negative.", rawLine)
                        } else if (e <= s) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Asset end time (${formatSec(e)}s) must be after start time (${formatSec(s)}s).",
                                rawLine
                            )
                        } else {
                            checkDurationBound(lineNumber, e, "Asset \"$id\" end", rawLine)
                        }
                    }

                    val placement = parts[4]
                    if (!placement.equals("full", ignoreCase = true)) {
                        val coords = placement.split(",").map { it.trim().toDoubleOrNull() }
                        if (coords.size != 3 || coords.any { it == null }) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid asset placement \"$placement\" (expected \"full\" or \"x,y,width\").",
                                rawLine
                            )
                        } else {
                            val x = coords[0]!!
                            val y = coords[1]!!
                            val w = coords[2]!!
                            if (w <= 0.0) {
                                addIssue(lineNumber, PlanIssueSeverity.ERROR, "Asset width must be greater than 0.", rawLine)
                            } else if (x > CANVAS_WIDTH || y > CANVAS_HEIGHT || x + w < 0.0) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.WARNING,
                                    "Asset \"$id\" is placed outside the ${CANVAS_WIDTH}x${CANVAS_HEIGHT} canvas.",
                                    rawLine
                                )
                            }
                        }
                    }

                    val animRaw = parts.getOrNull(5)?.trim().orEmpty()
                    if (animRaw.isNotEmpty() && animRaw.lowercase() !in validAssetAnimations) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Unknown asset animation \"$animRaw\" (expected float, pop, slide, blurin, or fade).",
                            rawLine
                        )
                    }
                }

                commentBody.startsWith("crop:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    if (payload.isBlank()) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Empty ; crop: line.", rawLine)
                        return@forEachIndexed
                    }
                    payload.split(",").forEach { rawEntry ->
                        val entry = rawEntry.trim()
                        if (entry.isEmpty()) return@forEach
                        val sep = when {
                            entry.contains(">") -> ">"
                            entry.contains("=") -> "="
                            else -> null
                        }
                        if (sep == null) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid crop entry \"$entry\" (expected seconds=x or seconds>x).",
                                rawLine
                            )
                            return@forEach
                        }
                        val pieces = entry.split(sep).map { it.trim() }
                        if (pieces.size != 2) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Malformed crop entry \"$entry\".",
                                rawLine
                            )
                            return@forEach
                        }
                        val t = pieces[0].toDoubleOrNull()
                        val x = pieces[1].toDoubleOrNull()
                        if (t == null || t < 0.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid crop time \"${pieces[0]}\" (must be 0 or greater).",
                                rawLine
                            )
                        } else {
                            checkDurationBound(lineNumber, t, "Crop keyframe", rawLine)
                        }
                        if (x == null || x < 0.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid crop x position \"${pieces[1]}\" (must be 0 or greater in source pixels).",
                                rawLine
                            )
                        }
                    }
                }

                commentBody.startsWith("zoom:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    if (payload.isBlank()) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Empty ; zoom: line.", rawLine)
                        return@forEachIndexed
                    }
                    if (payload.contains("|")) {
                        val parts = payload.split("|").map { it.trim() }
                        if (parts.size < 3) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Malformed ; zoom: line. Expected type|start-end|amount|x,y.",
                                rawLine
                            )
                            return@forEachIndexed
                        }
                        val zType = ZoomType.fromDirective(parts[0])
                        if (zType == null) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Unknown zoom type \"${parts[0]}\" (expected punch, snap, push, or pull).",
                                rawLine
                            )
                        }
                        val range = parseTimeRangeStrict(parts[1])
                        if (range == null) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid zoom time range \"${parts[1]}\" (expected start-end in seconds).",
                                rawLine
                            )
                        } else {
                            val (s, e) = range
                            if (s < 0.0) {
                                addIssue(lineNumber, PlanIssueSeverity.ERROR, "Zoom start time cannot be negative.", rawLine)
                            } else if (e <= s) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Zoom end time (${formatSec(e)}s) must be after start time (${formatSec(s)}s).",
                                    rawLine
                                )
                            } else {
                                checkDurationBound(lineNumber, e, "Zoom end", rawLine)
                            }
                        }
                        val amount = parts[2].toDoubleOrNull()
                        if (amount == null || amount <= 1.0 || amount > 4.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid zoom amount \"${parts[2]}\" (expected a number between 1.01 and 4.0).",
                                rawLine
                            )
                        }
                        val focusRaw = parts.getOrNull(3)
                        if (!focusRaw.isNullOrBlank()) {
                            val coords = focusRaw.split(",").map { it.trim().toDoubleOrNull() }
                            if (coords.size != 2 || coords.any { it == null }) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Invalid zoom focus point \"$focusRaw\" (expected x,y on ${CANVAS_WIDTH}x${CANVAS_HEIGHT}).",
                                    rawLine
                                )
                            } else {
                                val fx = coords[0]!!
                                val fy = coords[1]!!
                                if (fx < 0.0 || fx > CANVAS_WIDTH || fy < 0.0 || fy > CANVAS_HEIGHT) {
                                    addIssue(
                                        lineNumber,
                                        PlanIssueSeverity.WARNING,
                                        "Zoom focus point ($focusRaw) is outside the ${CANVAS_WIDTH}x${CANVAS_HEIGHT} canvas.",
                                        rawLine
                                    )
                                }
                            }
                        }
                    } else {
                        // Legacy start-end=factor format
                        payload.split(",").forEach { entry ->
                            val trimmedEntry = entry.trim()
                            val pieces = trimmedEntry.split("=").map { it.trim() }
                            if (pieces.size != 2) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Invalid ; zoom: entry \"$trimmedEntry\" (expected type|start-end|amount|x,y).",
                                    rawLine
                                )
                                return@forEach
                            }
                            val range = parseTimeRangeStrict(pieces[0])
                            val amount = pieces[1].toDoubleOrNull()
                            if (range == null || range.first < 0.0 || range.second <= range.first) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Invalid zoom time range \"${pieces[0]}\".",
                                    rawLine
                                )
                            } else {
                                checkDurationBound(lineNumber, range.second, "Zoom end", rawLine)
                            }
                            if (amount == null || amount <= 1.0 || amount > 4.0) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Invalid zoom amount \"${pieces[1]}\" (expected 1.01 to 4.0).",
                                    rawLine
                                )
                            }
                        }
                    }
                }

                commentBody.startsWith("flash:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    if (payload.isBlank()) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Empty ; flash: line.", rawLine)
                        return@forEachIndexed
                    }
                    payload.split(",").forEach { rawToken ->
                        val token = rawToken.trim()
                        if (token.isEmpty()) return@forEach
                        val parts = token.split("|").map { it.trim() }
                        val t = parts.getOrNull(0)?.toDoubleOrNull()
                        if (t == null || t < 0.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid flash time \"${parts.getOrNull(0).orEmpty()}\" (expected seconds >= 0).",
                                rawLine
                            )
                        } else {
                            checkDurationBound(lineNumber, t, "Flash", rawLine)
                        }
                        val strengthRaw = parts.getOrNull(1)
                        if (!strengthRaw.isNullOrBlank()) {
                            val strength = strengthRaw.toDoubleOrNull()
                            if (strength == null || strength < 0.0 || strength > 1.0) {
                                addIssue(
                                    lineNumber,
                                    PlanIssueSeverity.ERROR,
                                    "Invalid flash strength \"$strengthRaw\" (expected 0.0 to 1.0).",
                                    rawLine
                                )
                            }
                        }
                    }
                }

                commentBody.startsWith("sfx:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    val parts = payload.split("|").map { it.trim() }
                    if (parts.size < 2) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Malformed ; sfx: line. Expected id|seconds|volume.",
                            rawLine
                        )
                        return@forEachIndexed
                    }
                    val id = parts[0]
                    if (id.isBlank()) {
                        addIssue(lineNumber, PlanIssueSeverity.ERROR, "Sound effect id cannot be empty.", rawLine)
                    }
                    val t = parts[1].toDoubleOrNull()
                    if (t == null || t < 0.0) {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Invalid sound time \"${parts[1]}\" (expected seconds >= 0).",
                            rawLine
                        )
                    } else {
                        checkDurationBound(lineNumber, t, "Sound \"$id\"", rawLine)
                    }
                    val volRaw = parts.getOrNull(2)
                    if (!volRaw.isNullOrBlank()) {
                        val vol = volRaw.toDoubleOrNull()
                        if (vol == null || vol < 0.0 || vol > 2.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid sound volume \"$volRaw\" (expected 0.0 to 2.0).",
                                rawLine
                            )
                        }
                    }
                }

                commentBody.startsWith("style:", ignoreCase = true) -> {
                    val payload = commentBody.substringAfter(":").trim()
                    styleDirectives.add(Triple(lineNumber, payload, rawLine))
                }

                commentBody.startsWith("remove:", ignoreCase = true) -> {
                    val target = commentBody.substringAfter(":").trim()
                    removeDirectives.add(Triple(lineNumber, target, rawLine))
                }
            }
        }

        if (playResX != null && playResY != null && (playResX != CANVAS_WIDTH || playResY != CANVAS_HEIGHT)) {
            addIssue(
                0,
                PlanIssueSeverity.WARNING,
                "Plan canvas is ${playResX}x${playResY}; Director renders at ${CANVAS_WIDTH}x${CANVAS_HEIGHT}.",
                "PlayResX: $playResX, PlayResY: $playResY"
            )
        }

        val knownNames = buildSet {
            addAll(seenAssetIds.keys)
            addAll(knownDialogueNames)
            existingPlanTargets?.forEach { add(it.lowercase()) }
        }

        // Validate ; style: directives and verify target names exist
        styleDirectives.forEach { (lineNumber, payload, rawLine) ->
            val parts = payload.split("|").map { it.trim() }
            val target = parts.firstOrNull().orEmpty()
            if (target.isBlank() || parts.size < 2) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.ERROR,
                    "Malformed ; style: line. Expected id or Name|opacity=0.8|intensity=1.0.",
                    rawLine
                )
                return@forEach
            }
            var hasValidProp = false
            parts.drop(1).forEach { token ->
                if (token.isEmpty()) return@forEach
                val kv = token.split("=").map { it.trim() }
                if (kv.size != 2) {
                    addIssue(
                        lineNumber,
                        PlanIssueSeverity.ERROR,
                        "Invalid style option \"$token\" (expected opacity=... or intensity=...).",
                        rawLine
                    )
                    return@forEach
                }
                val num = kv[1].toDoubleOrNull()
                when (kv[0].lowercase()) {
                    "opacity" -> {
                        if (num == null || num < 0.0 || num > 1.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid opacity \"${kv[1]}\" (expected 0.0 to 1.0).",
                                rawLine
                            )
                        } else {
                            hasValidProp = true
                        }
                    }
                    "intensity" -> {
                        if (num == null || num < 0.0 || num > 3.0) {
                            addIssue(
                                lineNumber,
                                PlanIssueSeverity.ERROR,
                                "Invalid intensity \"${kv[1]}\" (expected 0.0 to 3.0).",
                                rawLine
                            )
                        } else {
                            hasValidProp = true
                        }
                    }
                    else -> {
                        addIssue(
                            lineNumber,
                            PlanIssueSeverity.ERROR,
                            "Unknown style property \"${kv[0]}\" (expected opacity or intensity).",
                            rawLine
                        )
                    }
                }
            }
            if (!hasValidProp) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.ERROR,
                    "Style line for \"$target\" has no valid opacity or intensity setting.",
                    rawLine
                )
            }
            if (target.lowercase() !in knownNames) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.ERROR,
                    "Unknown name \"$target\" in ; style: (no asset id or Dialogue Name matches it).",
                    rawLine
                )
            }
        }

        // Validate ; remove: directives (fix plans only)
        removeDirectives.forEach { (lineNumber, target, rawLine) ->
            if (!isFixPlan) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.ERROR,
                    "\"; remove:\" is only allowed in fix plans.",
                    rawLine
                )
            } else if (target.isBlank()) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.ERROR,
                    "Empty ; remove: target (expected Name or id).",
                    rawLine
                )
            } else if (existingPlanTargets != null && target.lowercase() !in existingPlanTargets.map { it.lowercase() }.toSet()) {
                addIssue(
                    lineNumber,
                    PlanIssueSeverity.WARNING,
                    "Unknown name \"$target\" in ; remove: (not found in current plan).",
                    rawLine
                )
            }
        }

        return PlanCheckReport(
            issues = issues.sortedWith(compareBy<PlanIssue> { it.lineNumber }.thenBy { it.severity }),
            playResX = playResX,
            playResY = playResY
        )
    }

    fun extractEditableItems(content: String): List<EditablePlanItem> {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val result = mutableListOf<EditablePlanItem>()
        val styleMap = mutableMapOf<String, StyleOverride>()
        val hiddenMgIds = mutableSetOf<String>()

        lines.forEach { raw ->
            val t = raw.trim()
            if (t.startsWith(";")) {
                val body = t.removePrefix(";").trim()
                if (body.startsWith("style:", ignoreCase = true)) {
                    parseStyleDirective(body.substringAfter(":").trim())?.let {
                        styleMap[it.id] = it
                    }
                } else if (body.startsWith("hidden_mg_", ignoreCase = true)) {
                    val hiddenId = body.removePrefix("hidden_mg_").substringBefore(":").trim()
                    if (hiddenId.isNotBlank()) hiddenMgIds.add(hiddenId)
                }
            }
        }

        data class DialogueEntry(
            val lineIndex: Int,
            val startSec: Double,
            val endSec: Double,
            val style: String,
            val name: String,
            val textField: String
        )

        val motionGroups = linkedMapOf<String, MutableList<DialogueEntry>>()
        val captionGroups = linkedMapOf<String, MutableList<DialogueEntry>>()

        lines.forEachIndexed { idx, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.startsWith(";")) {
                val comment = trimmed.removePrefix(";").trim()
                if (comment.startsWith("asset:", ignoreCase = true)) {
                    val asset = parseAssetDirective(comment.substringAfter(":").trim())
                    if (asset != null) {
                        val (px, py, width, isFull) = when (val pl = asset.placement) {
                            AssetPlacement.Full -> listOf(0, 0, 1080, 1)
                            is AssetPlacement.Box -> listOf(pl.x, pl.y, pl.width, 0)
                        }
                        val ov = styleMap[asset.id]
                        result.add(
                            EditablePlanItem(
                                key = "asset_${asset.id}_$idx",
                                category = TimelineTrackCategory.B_ROLL,
                                label = asset.description,
                                startSec = asset.startSec,
                                endSec = asset.endSec,
                                posX = px,
                                posY = py,
                                widthPx = width,
                                isDurationLocked = asset.type == AssetType.VIDEO,
                                isFullScreen = isFull == 1,
                                lineIndices = listOf(idx),
                                assetId = asset.id,
                                groupName = asset.id,
                                animation = asset.animation,
                                opacity = ov?.opacity ?: 1.0,
                                intensity = ov?.intensity ?: 1.0,
                                isReplacedGraphic = asset.id in hiddenMgIds
                            )
                        )
                    }
                }
                return@forEachIndexed
            }

            if (trimmed.startsWith("Dialogue:", ignoreCase = true)) {
                val payload = trimmed.substringAfter(":").trimStart()
                val fields = payload.split(",", limit = 10)
                if (fields.size >= 10) {
                    val startSec = parseAssTimestamp(fields[1])
                    val endSec = parseAssTimestamp(fields[2])
                    val style = fields[3].trim()
                    val name = fields[4].trim()
                    val text = fields[9]
                    val entry = DialogueEntry(idx, startSec, endSec, style, name, text)
                    val isCaption = style.equals("C", ignoreCase = true)
                    val groupKey = if (name.isNotBlank()) {
                        "${if (isCaption) "cap" else "mg"}_$name"
                    } else {
                        "${if (isCaption) "cap" else "mg"}_line_$idx"
                    }
                    val bucket = if (isCaption) captionGroups else motionGroups
                    bucket.getOrPut(groupKey) { mutableListOf() }.add(entry)
                }
            }
        }

        fun addDialogueGroups(
            groups: Map<String, List<DialogueEntry>>,
            category: TimelineTrackCategory
        ) {
            groups.forEach { (key, entries) ->
                val minStart = entries.minOf { it.startSec }
                val maxEnd = entries.maxOf { it.endSec }
                val first = entries.first()
                val label = first.name.ifBlank {
                    first.textField.replace(tagBlockRegex, "").replace("\\N", " ").trim()
                        .ifBlank { if (category == TimelineTrackCategory.CAPTIONS) "Caption" else "Motion graphic" }
                }
                val styleKey = first.name.ifBlank { key }
                val ov = styleMap[styleKey]
                val (px, py) = extractCoords(first.textField, fallbackY = if (category == TimelineTrackCategory.CAPTIONS) 1620 else 960)
                result.add(
                    EditablePlanItem(
                        key = key,
                        category = category,
                        label = label,
                        startSec = minStart,
                        endSec = maxEnd,
                        posX = px,
                        posY = py,
                        widthPx = 360,
                        isDurationLocked = false,
                        isFullScreen = false,
                        lineIndices = entries.map { it.lineIndex },
                        groupName = styleKey,
                        animation = detectDialogueAnimation(first.textField),
                        opacity = ov?.opacity ?: 1.0,
                        intensity = ov?.intensity ?: 1.0
                    )
                )
            }
        }

        addDialogueGroups(motionGroups, TimelineTrackCategory.MOTION_GRAPHICS)
        addDialogueGroups(captionGroups, TimelineTrackCategory.CAPTIONS)

        return result.sortedBy { it.startSec }
    }

    fun extractCaptionLines(content: String): List<EditableCaptionLine> {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val captions = mutableListOf<EditableCaptionLine>()
        lines.forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) return@forEachIndexed
            val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10)
            if (fields.size < 10) return@forEachIndexed
            if (!fields[3].trim().equals("C", ignoreCase = true)) return@forEachIndexed
            val rawText = fields[9]
            val tags = tagBlockRegex.findAll(rawText).map { it.value }.toList()
            val plain = rawText.replace(tagBlockRegex, "").replace("\\N", "\n").trim()
            captions.add(
                EditableCaptionLine(
                    lineIndex = idx,
                    startSec = parseAssTimestamp(fields[1]),
                    endSec = parseAssTimestamp(fields[2]),
                    plainText = plain,
                    rawText = rawText,
                    preservedTags = tags
                )
            )
        }
        return captions.sortedBy { it.startSec }
    }

    fun updateCaptionLine(
        content: String,
        lineIndex: Int,
        newStartSec: Double,
        newEndSec: Double,
        newPlainText: String
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val raw = lines.getOrNull(lineIndex) ?: return content
        val trimmed = raw.trim()
        if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) return content
        val prefix = raw.substringBefore(":") + ": "
        val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10).toMutableList()
        if (fields.size < 10) return content

        val clampedStart = newStartSec.coerceAtLeast(0.0)
        val clampedEnd = newEndSec.coerceAtLeast(clampedStart + 0.05)
        fields[1] = formatAssTimestamp(clampedStart)
        fields[2] = formatAssTimestamp(clampedEnd)

        val oldText = fields[9]
        val leadingTags = Regex("""^(?:\{[^}]*\})+""").find(oldText)?.value.orEmpty()
        val trailingTags = Regex("""(?:\{[^}]*\})+$""").find(oldText)?.value
            ?.takeIf { it != leadingTags }
            .orEmpty()
        val formattedWords = newPlainText.replace("\n", "\\N")
        fields[9] = "$leadingTags$formattedWords$trailingTags"

        lines[lineIndex] = prefix + fields.joinToString(",")
        return lines.joinToString("\n")
    }

    fun updateStyleOverride(
        content: String,
        targetId: String,
        opacity: Double? = null,
        intensity: Double? = null
    ): String {
        if (targetId.isBlank()) return content
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val existingIdx = lines.indexOfFirst { raw ->
            val t = raw.trim()
            t.startsWith(";") &&
                t.removePrefix(";").trim().startsWith("style:", ignoreCase = true) &&
                t.removePrefix(";").trim().substringAfter(":").trim().substringBefore("|").trim()
                    .equals(targetId, ignoreCase = true)
        }

        val current = if (existingIdx >= 0) {
            parseStyleDirective(lines[existingIdx].trim().removePrefix(";").trim().substringAfter(":").trim())
        } else {
            null
        }

        val nextOpacity = (opacity ?: current?.opacity ?: 1.0).coerceIn(0.0, 1.0)
        val nextIntensity = (intensity ?: current?.intensity ?: 1.0).coerceIn(0.0, 3.0)
        val newLine = "; style: $targetId|opacity=${formatSec(nextOpacity)}|intensity=${formatSec(nextIntensity)}"

        if (existingIdx >= 0) {
            lines[existingIdx] = newLine
        } else {
            val insertAt = lines.indexOfFirst { it.trim().startsWith("Dialogue:", ignoreCase = true) }
                .takeIf { it >= 0 } ?: lines.size
            lines.add(insertAt, newLine)
        }
        return lines.joinToString("\n")
    }

    fun updateCropKeyframe(
        content: String,
        targetTimeSec: Double,
        newXPixels: Double,
        mode: CropMode? = null
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val existingLineIdx = lines.indexOfFirst { raw ->
            val t = raw.trim()
            t.startsWith(";") && t.removePrefix(";").trim().startsWith("crop:", ignoreCase = true)
        }

        val current = parse(content).cropKeyframes.toMutableList()
        val matchIdx = current.indexOfFirst { abs(it.timeSec - targetTimeSec) < 0.08 }
        val clampedX = newXPixels.coerceAtLeast(0.0)
        if (matchIdx >= 0) {
            val prev = current[matchIdx]
            current[matchIdx] = prev.copy(xPixels = clampedX, mode = mode ?: prev.mode)
        } else {
            current.add(CropKeyframe(timeSec = targetTimeSec.coerceAtLeast(0.0), xPixels = clampedX, mode = mode ?: CropMode.JUMP))
        }
        val sorted = current.sortedBy { it.timeSec }
        val cropLine = "; crop: " + sorted.joinToString(", ") { kf ->
            val sep = if (kf.mode == CropMode.GLIDE) ">" else "="
            "${formatSec(kf.timeSec)}$sep${kf.xPixels.roundToInt()}"
        }

        if (existingLineIdx >= 0) {
            lines[existingLineIdx] = cropLine
        } else {
            val insertAt = lines.indexOfFirst { it.trim().startsWith("Dialogue:", ignoreCase = true) }
                .takeIf { it >= 0 } ?: lines.size
            lines.add(insertAt, cropLine)
        }
        return lines.joinToString("\n")
    }

    fun changeItemAnimation(
        content: String,
        item: EditablePlanItem,
        newAnimation: AssetAnimation
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()

        if (item.category == TimelineTrackCategory.B_ROLL) {
            val idx = item.lineIndices.firstOrNull() ?: return content
            val raw = lines.getOrNull(idx) ?: return content
            val payload = raw.trim().removePrefix(";").trim().substringAfter(":").trim()
            val parts = payload.split("|").map { it.trim() }.toMutableList()
            if (parts.size >= 5) {
                while (parts.size > 5) parts.removeAt(parts.lastIndex)
                if (newAnimation != AssetAnimation.NONE) {
                    parts.add(newAnimation.directiveName)
                }
                lines[idx] = "; asset: ${parts.joinToString("|")}"
            }
            return lines.joinToString("\n")
        }

        val animTag = when (newAnimation) {
            AssetAnimation.NONE -> "\\fad(200,200)"
            AssetAnimation.POP -> "\\fad(120,160)\\fscx75\\fscy75\\t(0,220,0.6,\\fscx106\\fscy106)\\t(220,340,\\fscx100\\fscy100)"
            AssetAnimation.SLIDE -> "\\fad(180,180)"
            AssetAnimation.BLURIN -> "\\blur16\\t(0,400,0.6,\\blur0)\\fad(180,180)"
            AssetAnimation.FLOAT -> "\\fad(200,200)"
        }

        item.lineIndices.forEach { idx ->
            val raw = lines.getOrNull(idx) ?: return@forEach
            val trimmed = raw.trim()
            if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) return@forEach
            val prefix = raw.substringBefore(":") + ": "
            val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10).toMutableList()
            if (fields.size < 10) return@forEach

            var text = fields[9]
            // Strip only animation tags inside {...}, preserving text, font, colors, and \pos.
            text = tagBlockRegex.replace(text) { m ->
                val cleaned = m.value.removePrefix("{").removeSuffix("}").replace(animTagRegex, "")
                if (cleaned.isBlank()) "" else "{$cleaned}"
            }

            if (newAnimation == AssetAnimation.SLIDE) {
                val (cx, cy) = extractCoords(text, 960)
                text = if (posRegex.containsMatchIn(text)) {
                    posRegex.replace(text) { "\\move($cx,${cy + 100},$cx,$cy,0,380)" }
                } else {
                    "{\\move($cx,${cy + 100},$cx,$cy,0,380)}$text"
                }
            }

            fields[9] = if (text.startsWith("{")) {
                "{$animTag" + text.removePrefix("{")
            } else {
                "{$animTag}$text"
            }
            lines[idx] = prefix + fields.joinToString(",")
        }

        return lines.joinToString("\n")
    }

    fun replaceMotionGraphicWithAsset(
        content: String,
        item: EditablePlanItem,
        assetId: String,
        assetType: AssetType
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val lineSet = item.lineIndices.toSet()
        for (i in lines.indices) {
            if (i in lineSet) {
                lines[i] = "; hidden_mg_$assetId: ${lines[i]}"
            }
        }
        val typeWord = if (assetType == AssetType.VIDEO) "video" else "image"
        val px = (item.posX - item.widthPx / 2).coerceIn(0, 1080)
        val py = (item.posY - 120).coerceIn(0, 1920)
        val assetLine = "; asset: $assetId|$typeWord|${item.label}|${formatSec(item.startSec)}-${formatSec(item.endSec)}|$px,$py,${item.widthPx}"
        val insertAt = item.lineIndices.firstOrNull()?.coerceIn(0, lines.size) ?: lines.size
        lines.add(insertAt, assetLine)
        return lines.joinToString("\n")
    }

    fun restoreHiddenMotionGraphic(content: String, assetId: String): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val hiddenPrefix = "; hidden_mg_$assetId: "
        val out = mutableListOf<String>()
        lines.forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.startsWith("; asset:", ignoreCase = true)) {
                val id = trimmed.removePrefix(";").trim().substringAfter(":").trim().substringBefore("|").trim()
                if (id == assetId) return@forEach
            }
            if (raw.startsWith(hiddenPrefix)) {
                out.add(raw.removePrefix(hiddenPrefix))
            } else {
                out.add(raw)
            }
        }
        return out.joinToString("\n")
    }

    fun previewAndMergeFixPlan(currentText: String, fixText: String): FixPlanDiff {
        val currentLines = currentText.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val replaced = mutableListOf<String>()
        val added = mutableListOf<String>()
        val removed = mutableListOf<String>()

        val removeNames = mutableSetOf<String>()
        val fixAssets = linkedMapOf<String, String>()
        val fixStyles = linkedMapOf<String, String>()
        val fixDialoguesByName = linkedMapOf<String, MutableList<String>>()
        var fixCropLine: String? = null
        var fixZoomLine: String? = null
        var fixFlashLine: String? = null

        fixText.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.startsWith(";")) {
                val body = trimmed.removePrefix(";").trim()
                when {
                    body.startsWith("remove:", ignoreCase = true) -> {
                        val name = body.substringAfter(":").trim()
                        if (name.isNotBlank()) removeNames.add(name)
                    }
                    body.startsWith("asset:", ignoreCase = true) -> {
                        val payload = body.substringAfter(":").trim()
                        val id = payload.substringBefore("|").trim()
                        if (id.isNotBlank()) fixAssets[id] = "; asset: $payload"
                    }
                    body.startsWith("style:", ignoreCase = true) -> {
                        val payload = body.substringAfter(":").trim()
                        val id = payload.substringBefore("|").trim()
                        if (id.isNotBlank()) fixStyles[id] = "; style: $payload"
                    }
                    body.startsWith("crop:", ignoreCase = true) -> fixCropLine = trimmed
                    body.startsWith("zoom:", ignoreCase = true) -> fixZoomLine = trimmed
                    body.startsWith("flash:", ignoreCase = true) -> fixFlashLine = trimmed
                }
            } else if (trimmed.startsWith("Dialogue:", ignoreCase = true)) {
                val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10)
                if (fields.size >= 10) {
                    val name = fields[4].trim()
                    if (name.isNotBlank()) {
                        fixDialoguesByName.getOrPut(name) { mutableListOf() }.add(rawLine.trimEnd('\r'))
                    }
                }
            }
        }

        // Apply ; remove: name
        if (removeNames.isNotEmpty()) {
            val lowerRemoves = removeNames.map { it.lowercase() }.toSet()
            val actuallyRemoved = mutableSetOf<String>()
            val kept = currentLines.filter { raw ->
                val t = raw.trim()
                if (t.startsWith(";")) {
                    val b = t.removePrefix(";").trim()
                    if (b.startsWith("asset:", ignoreCase = true) ||
                        b.startsWith("style:", ignoreCase = true) ||
                        b.startsWith("sfx:", ignoreCase = true)
                    ) {
                        val id = b.substringAfter(":").trim().substringBefore("|").trim()
                        if (id.lowercase() in lowerRemoves) {
                            actuallyRemoved.add(id)
                            return@filter false
                        }
                    }
                } else if (t.startsWith("Dialogue:", ignoreCase = true)) {
                    val fields = t.substringAfter(":").trimStart().split(",", limit = 10)
                    val name = fields.getOrNull(4)?.trim().orEmpty()
                    if (name.isNotBlank() && name.lowercase() in lowerRemoves) {
                        actuallyRemoved.add(name)
                        return@filter false
                    }
                }
                true
            }
            currentLines.clear()
            currentLines.addAll(kept)
            removed.addAll(actuallyRemoved)
        }

        // Apply ; asset: replacements/additions
        fixAssets.forEach { (id, newLine) ->
            val idx = currentLines.indexOfFirst { raw ->
                val t = raw.trim()
                t.startsWith(";") &&
                    t.removePrefix(";").trim().startsWith("asset:", ignoreCase = true) &&
                    t.removePrefix(";").trim().substringAfter(":").trim().substringBefore("|").trim()
                        .equals(id, ignoreCase = true)
            }
            if (idx >= 0) {
                currentLines[idx] = newLine
                replaced.add("Asset: $id")
            } else {
                val insertAt = currentLines.indexOfFirst { it.trim().startsWith("Dialogue:", ignoreCase = true) }
                    .takeIf { it >= 0 } ?: currentLines.size
                currentLines.add(insertAt, newLine)
                added.add("Asset: $id")
            }
        }

        // Apply ; style: replacements/additions
        fixStyles.forEach { (id, newLine) ->
            val idx = currentLines.indexOfFirst { raw ->
                val t = raw.trim()
                t.startsWith(";") &&
                    t.removePrefix(";").trim().startsWith("style:", ignoreCase = true) &&
                    t.removePrefix(";").trim().substringAfter(":").trim().substringBefore("|").trim()
                        .equals(id, ignoreCase = true)
            }
            if (idx >= 0) {
                currentLines[idx] = newLine
                replaced.add("Style: $id")
            } else {
                val insertAt = currentLines.indexOfFirst { it.trim().startsWith("Dialogue:", ignoreCase = true) }
                    .takeIf { it >= 0 } ?: currentLines.size
                currentLines.add(insertAt, newLine)
                added.add("Style: $id")
            }
        }

        // Replace single directive lines if present in fix plan
        fun upsertDirective(prefix: String, label: String, newLine: String?) {
            if (newLine == null) return
            val idx = currentLines.indexOfFirst { raw ->
                val t = raw.trim()
                t.startsWith(";") && t.removePrefix(";").trim().startsWith(prefix, ignoreCase = true)
            }
            if (idx >= 0) {
                currentLines[idx] = newLine
                replaced.add(label)
            } else {
                val insertAt = currentLines.indexOfFirst { it.trim().startsWith("Dialogue:", ignoreCase = true) }
                    .takeIf { it >= 0 } ?: currentLines.size
                currentLines.add(insertAt, newLine)
                added.add(label)
            }
        }

        upsertDirective("crop:", "Crop keyframes", fixCropLine)
        upsertDirective("zoom:", "Zoom effects", fixZoomLine)
        upsertDirective("flash:", "Flash effects", fixFlashLine)

        // Apply Dialogue groups by Name
        fixDialoguesByName.forEach { (name, newLines) ->
            val firstIdx = currentLines.indexOfFirst { raw ->
                val t = raw.trim()
                if (!t.startsWith("Dialogue:", ignoreCase = true)) return@indexOfFirst false
                val fields = t.substringAfter(":").trimStart().split(",", limit = 10)
                fields.getOrNull(4)?.trim().equals(name, ignoreCase = true)
            }
            if (firstIdx >= 0) {
                val filtered = currentLines.filterNot { raw ->
                    val t = raw.trim()
                    if (!t.startsWith("Dialogue:", ignoreCase = true)) return@filterNot false
                    val fields = t.substringAfter(":").trimStart().split(",", limit = 10)
                    fields.getOrNull(4)?.trim().equals(name, ignoreCase = true)
                }.toMutableList()
                val safeInsert = firstIdx.coerceIn(0, filtered.size)
                filtered.addAll(safeInsert, newLines)
                currentLines.clear()
                currentLines.addAll(filtered)
                replaced.add("Graphic: $name (${newLines.size} lines)")
            } else {
                currentLines.addAll(newLines)
                added.add("Graphic: $name (${newLines.size} lines)")
            }
        }

        return FixPlanDiff(
            replacedItems = replaced,
            addedItems = added,
            removedItems = removed,
            mergedPlanText = currentLines.joinToString("\n")
        )
    }

    fun applyTimingChange(
        content: String,
        item: EditablePlanItem,
        newStartSec: Double,
        newEndSec: Double
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val oldDuration = (item.endSec - item.startSec).coerceAtLeast(0.05)
        val clampedStart = newStartSec.coerceAtLeast(0.0)
        val clampedEnd = newEndSec.coerceAtLeast(clampedStart + 0.1)
        val newDuration = clampedEnd - clampedStart
        val deltaStart = clampedStart - item.startSec

        if (item.category == TimelineTrackCategory.B_ROLL) {
            val idx = item.lineIndices.firstOrNull() ?: return content
            val raw = lines.getOrNull(idx) ?: return content
            val comment = raw.trim().removePrefix(";").trim()
            val payload = comment.substringAfter(":").trim()
            val parts = payload.split("|").map { it.trim() }.toMutableList()
            if (parts.size >= 5) {
                parts[3] = "${formatSec(clampedStart)}-${formatSec(clampedEnd)}"
                lines[idx] = "; asset: ${parts.joinToString("|")}"
            }
        } else {
            val scale = if (oldDuration > 0.05) newDuration / oldDuration else 1.0
            val isPureShift = abs(newDuration - oldDuration) < 0.02
            item.lineIndices.forEach { idx ->
                val raw = lines.getOrNull(idx) ?: return@forEach
                val trimmed = raw.trim()
                if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) return@forEach
                val prefix = raw.substringBefore(":") + ": "
                val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10).toMutableList()
                if (fields.size < 10) return@forEach

                val s = parseAssTimestamp(fields[1])
                val e = parseAssTimestamp(fields[2])
                val updatedS: Double
                val updatedE: Double
                if (isPureShift) {
                    updatedS = (s + deltaStart).coerceAtLeast(0.0)
                    updatedE = (e + deltaStart).coerceAtLeast(updatedS + 0.05)
                } else {
                    updatedS = (clampedStart + (s - item.startSec) * scale).coerceAtLeast(0.0)
                    updatedE = (clampedStart + (e - item.startSec) * scale).coerceAtLeast(updatedS + 0.05)
                }
                fields[1] = formatAssTimestamp(updatedS)
                fields[2] = formatAssTimestamp(updatedE)
                lines[idx] = prefix + fields.joinToString(",")
            }
        }

        return lines.joinToString("\n")
    }

    fun applyPositionChange(
        content: String,
        item: EditablePlanItem,
        newX: Int,
        newY: Int
    ): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }.toMutableList()
        val dx = newX - item.posX
        val dy = newY - item.posY

        if (item.category == TimelineTrackCategory.B_ROLL) {
            val idx = item.lineIndices.firstOrNull() ?: return content
            val raw = lines.getOrNull(idx) ?: return content
            val comment = raw.trim().removePrefix(";").trim()
            val payload = comment.substringAfter(":").trim()
            val parts = payload.split("|").map { it.trim() }.toMutableList()
            if (parts.size >= 5 && !parts[4].equals("full", ignoreCase = true)) {
                parts[4] = "${newX.coerceIn(0, 1080)},${newY.coerceIn(0, 1920)},${item.widthPx}"
                lines[idx] = "; asset: ${parts.joinToString("|")}"
            }
        } else {
            item.lineIndices.forEach { idx ->
                val raw = lines.getOrNull(idx) ?: return@forEach
                val trimmed = raw.trim()
                if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) return@forEach
                val prefix = raw.substringBefore(":") + ": "
                val fields = trimmed.substringAfter(":").trimStart().split(",", limit = 10).toMutableList()
                if (fields.size < 10) return@forEach

                fields[9] = translateDialogueTextCoords(fields[9], dx, dy, newX, newY)
                lines[idx] = prefix + fields.joinToString(",")
            }
        }

        return lines.joinToString("\n")
    }

    fun deleteItem(content: String, item: EditablePlanItem): String {
        val lines = content.split("\n").map { it.trimEnd('\r') }
        val toRemove = item.lineIndices.toSet()
        return lines.filterIndexed { idx, _ -> idx !in toRemove }.joinToString("\n")
    }

    private fun detectDialogueAnimation(text: String): AssetAnimation {
        return when {
            text.contains("\\blur", ignoreCase = true) -> AssetAnimation.BLURIN
            text.contains("\\fscx", ignoreCase = true) -> AssetAnimation.POP
            text.contains("\\move(", ignoreCase = true) -> AssetAnimation.SLIDE
            else -> AssetAnimation.NONE
        }
    }

    private fun translateDialogueTextCoords(
        text: String,
        dx: Int,
        dy: Int,
        fallbackX: Int,
        fallbackY: Int
    ): String {
        if (moveRegex.containsMatchIn(text)) {
            return moveRegex.replace(text) { m ->
                val x1 = (m.groupValues[1].toDoubleOrNull() ?: 540.0) + dx
                val y1 = (m.groupValues[2].toDoubleOrNull() ?: 960.0) + dy
                val x2 = (m.groupValues[3].toDoubleOrNull() ?: 540.0) + dx
                val y2 = (m.groupValues[4].toDoubleOrNull() ?: 960.0) + dy
                val suffix = m.value.substringAfter(m.groupValues[4]).removeSuffix(")")
                "\\move(${x1.roundToInt()},${y1.roundToInt()},${x2.roundToInt()},${y2.roundToInt()}$suffix)"
            }
        }
        if (posRegex.containsMatchIn(text)) {
            return posRegex.replace(text) { m ->
                val px = (m.groupValues[1].toDoubleOrNull() ?: 540.0) + dx
                val py = (m.groupValues[2].toDoubleOrNull() ?: 960.0) + dy
                "\\pos(${px.roundToInt()},${py.roundToInt()})"
            }
        }
        return if (text.startsWith("{")) {
            "{\\pos($fallbackX,$fallbackY)" + text.removePrefix("{")
        } else {
            "{\\pos($fallbackX,$fallbackY)}$text"
        }
    }

    private fun extractCoords(text: String, fallbackY: Int): Pair<Int, Int> {
        posRegex.find(text)?.let { m ->
            val x = m.groupValues[1].toDoubleOrNull()?.roundToInt() ?: 540
            val y = m.groupValues[2].toDoubleOrNull()?.roundToInt() ?: fallbackY
            return x to y
        }
        moveRegex.find(text)?.let { m ->
            val x = m.groupValues[1].toDoubleOrNull()?.roundToInt() ?: 540
            val y = m.groupValues[2].toDoubleOrNull()?.roundToInt() ?: fallbackY
            return x to y
        }
        return 540 to fallbackY
    }

    private fun parseAssTimestamp(raw: String): Double {
        return parseAssTimestampStrict(raw) ?: 0.0
    }

    private fun parseAssTimestampStrict(raw: String): Double? {
        val m = assTimestampRegex.matchEntire(raw.trim()) ?: return null
        val h = m.groupValues[1].toDoubleOrNull() ?: return null
        val min = m.groupValues[2].toDoubleOrNull() ?: return null
        val s = m.groupValues[3].toDoubleOrNull() ?: return null
        return h * 3600.0 + min * 60.0 + s
    }

    private fun parseTimeRangeStrict(raw: String): Pair<Double, Double>? {
        val pieces = raw.trim().split("-")
        if (pieces.size != 2) return null
        val start = pieces[0].trim().toDoubleOrNull() ?: return null
        val end = pieces[1].trim().toDoubleOrNull() ?: return null
        return start to end
    }

    private fun formatAssTimestamp(seconds: Double): String {
        val clamped = seconds.coerceAtLeast(0.0)
        val totalCs = (clamped * 100.0).roundToInt()
        val cs = totalCs % 100
        val totalSec = totalCs / 100
        val s = totalSec % 60
        val totalMin = totalSec / 60
        val m = totalMin % 60
        val h = totalMin / 60
        return String.format(Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }

    private fun formatSec(seconds: Double): String {
        return String.format(Locale.US, "%.2f", seconds).trimEnd('0').trimEnd('.')
    }

    private fun parseAssetDirective(payload: String): PlanAsset? {
        val parts = payload.split("|").map { it.trim() }
        if (parts.size < 5) return null

        val id = parts[0]
        if (id.isBlank()) return null

        val type = when (parts[1].lowercase()) {
            "image" -> AssetType.IMAGE
            "video" -> AssetType.VIDEO
            else -> return null
        }

        val description = parts[2].ifBlank { id }

        val timeParts = parts[3].split("-").map { it.trim().toDoubleOrNull() }
        if (timeParts.size != 2 || timeParts[0] == null || timeParts[1] == null) return null
        val startSec = timeParts[0]!!
        val endSec = timeParts[1]!!
        if (endSec <= startSec) return null

        val placementRaw = parts[4]
        val placement = if (placementRaw.equals("full", ignoreCase = true)) {
            AssetPlacement.Full
        } else {
            val coords = placementRaw.split(",").mapNotNull { it.trim().toIntOrNull() }
            if (coords.size != 3) return null
            AssetPlacement.Box(x = coords[0], y = coords[1], width = coords[2].coerceAtLeast(2))
        }

        val animation = AssetAnimation.fromDirective(parts.getOrNull(5))

        return PlanAsset(
            id = id,
            type = type,
            description = description,
            startSec = startSec,
            endSec = endSec,
            placement = placement,
            animation = animation
        )
    }

    private fun parseCropDirective(payload: String): List<CropKeyframe> {
        if (payload.isBlank()) return emptyList()
        return payload.split(",").mapNotNull { rawEntry ->
            val entry = rawEntry.trim()
            val (sep, mode) = when {
                entry.contains(">") -> ">" to CropMode.GLIDE
                entry.contains("=") -> "=" to CropMode.JUMP
                else -> return@mapNotNull null
            }
            val pieces = entry.split(sep).map { it.trim().toDoubleOrNull() }
            if (pieces.size == 2 && pieces[0] != null && pieces[1] != null) {
                CropKeyframe(timeSec = pieces[0]!!, xPixels = pieces[1]!!, mode = mode)
            } else {
                null
            }
        }
    }

    private fun parseStyleDirective(payload: String): StyleOverride? {
        val parts = payload.split("|").map { it.trim() }
        val id = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        var opacity = 1.0
        var intensity = 1.0
        parts.drop(1).forEach { token ->
            val kv = token.split("=").map { it.trim() }
            if (kv.size == 2) {
                val value = kv[1].toDoubleOrNull() ?: return@forEach
                when (kv[0].lowercase()) {
                    "opacity" -> opacity = value.coerceIn(0.0, 1.0)
                    "intensity" -> intensity = value.coerceIn(0.0, 3.0)
                }
            }
        }
        return StyleOverride(id = id, opacity = opacity, intensity = intensity)
    }

    private fun parseZoomDirective(payload: String): List<ZoomEffect> {
        if (payload.isBlank()) return emptyList()
        if (payload.contains("|")) {
            val parts = payload.split("|").map { it.trim() }
            if (parts.size < 3) return emptyList()
            val type = ZoomType.fromDirective(parts[0]) ?: return emptyList()
            val range = parseTimeRangeStrict(parts[1]) ?: return emptyList()
            val (start, end) = range
            val factor = parts[2].toDoubleOrNull() ?: return emptyList()
            if (start < 0.0 || end <= start || factor <= 1.0) return emptyList()
            val coords = parts.getOrNull(3)
                ?.split(",")
                ?.mapNotNull { it.trim().toDoubleOrNull()?.roundToInt() }
            val fx = if (coords != null && coords.size == 2) coords[0] else CANVAS_WIDTH / 2
            val fy = if (coords != null && coords.size == 2) coords[1] else CANVAS_HEIGHT / 2
            return listOf(
                ZoomEffect(
                    startSec = start,
                    endSec = end,
                    factor = factor.coerceIn(1.01, 4.0),
                    type = type,
                    focusX = fx,
                    focusY = fy
                )
            )
        }
        return payload.split(",").mapNotNull { entry ->
            val pieces = entry.split("=").map { it.trim() }
            if (pieces.size != 2) return@mapNotNull null
            val range = parseTimeRangeStrict(pieces[0]) ?: return@mapNotNull null
            val (start, end) = range
            val factor = pieces[1].toDoubleOrNull() ?: return@mapNotNull null
            if (start < 0.0 || end <= start || factor <= 1.0) return@mapNotNull null
            ZoomEffect(
                startSec = start,
                endSec = end,
                factor = factor.coerceIn(1.01, 4.0),
                type = ZoomType.PUNCH,
                focusX = CANVAS_WIDTH / 2,
                focusY = CANVAS_HEIGHT / 2
            )
        }
    }

    private fun parseFlashDirective(payload: String): List<FlashEffect> {
        if (payload.isBlank()) return emptyList()
        return payload.split(",").mapNotNull { rawToken ->
            val parts = rawToken.trim().split("|").map { it.trim() }
            val t = parts.getOrNull(0)?.toDoubleOrNull() ?: return@mapNotNull null
            if (t < 0.0) return@mapNotNull null
            val strength = parts.getOrNull(1)?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 0.92
            FlashEffect(timeSec = t, durationSec = 0.15, strength = strength)
        }
    }

    private fun parseSfxDirective(payload: String): SfxEvent? {
        val parts = payload.split("|").map { it.trim() }
        val id = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        val timeSec = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        if (timeSec < 0.0) return null
        val volume = parts.getOrNull(2)?.toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: 1.0
        return SfxEvent(id = id, timeSec = timeSec, volume = volume)
    }
}
