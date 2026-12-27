package com.director.app.model

enum class AssetType {
    IMAGE,
    VIDEO,
    AUDIO
}

enum class AssetAnimation(val directiveName: String, val label: String) {
    NONE("", "Fade"),
    FLOAT("float", "Float"),
    POP("pop", "Pop"),
    SLIDE("slide", "Slide up"),
    BLURIN("blurin", "Blur-in");

    companion object {
        fun fromDirective(raw: String?): AssetAnimation {
            return when (raw?.trim()?.lowercase()) {
                "float" -> FLOAT
                "pop" -> POP
                "slide", "slideup", "slide_up" -> SLIDE
                "blurin", "blur-in", "blur_in" -> BLURIN
                else -> NONE
            }
        }
    }
}

sealed interface AssetPlacement {
    data object Full : AssetPlacement
    data class Box(val x: Int, val y: Int, val width: Int) : AssetPlacement
}

data class PlanAsset(
    val id: String,
    val type: AssetType,
    val description: String,
    val startSec: Double,
    val endSec: Double,
    val placement: AssetPlacement,
    val animation: AssetAnimation = AssetAnimation.NONE
) {
    val durationSec: Double
        get() = (endSec - startSec).coerceAtLeast(0.0)
}

enum class CropMode {
    JUMP,
    GLIDE
}

data class CropKeyframe(
    val timeSec: Double,
    val xPixels: Double,
    val mode: CropMode = CropMode.JUMP
)

data class StyleOverride(
    val id: String,
    val opacity: Double = 1.0,
    val intensity: Double = 1.0
)

enum class ZoomType(val directiveName: String, val label: String) {
    PUNCH("punch", "Punch"),
    SNAP("snap", "Snap"),
    PUSH("push", "Push"),
    PULL("pull", "Pull");

    companion object {
        fun fromDirective(raw: String?): ZoomType? {
            return when (raw?.trim()?.lowercase()) {
                "punch" -> PUNCH
                "snap" -> SNAP
                "push" -> PUSH
                "pull" -> PULL
                else -> null
            }
        }
    }
}

data class ZoomEffect(
    val startSec: Double,
    val endSec: Double,
    val factor: Double,
    val type: ZoomType = ZoomType.PUNCH,
    val focusX: Int = 540,
    val focusY: Int = 960
) {
    val durationSec: Double
        get() = (endSec - startSec).coerceAtLeast(0.0)
}

data class FlashEffect(
    val timeSec: Double,
    val durationSec: Double = 0.15,
    val strength: Double = 0.92
)

data class SfxEvent(
    val id: String,
    val timeSec: Double,
    val volume: Double = 1.0
)

enum class PlanIssueSeverity {
    ERROR,
    WARNING
}

data class PlanIssue(
    val lineNumber: Int,
    val severity: PlanIssueSeverity,
    val message: String,
    val rawLine: String
)

data class PlanCheckReport(
    val issues: List<PlanIssue> = emptyList(),
    val playResX: Int? = null,
    val playResY: Int? = null
) {
    val errors: List<PlanIssue>
        get() = issues.filter { it.severity == PlanIssueSeverity.ERROR }

    val warnings: List<PlanIssue>
        get() = issues.filter { it.severity == PlanIssueSeverity.WARNING }

    val hasErrors: Boolean
        get() = errors.isNotEmpty()

    val isClean: Boolean
        get() = issues.isEmpty()

    fun formatForCopy(): String = issues.joinToString("\n") { issue ->
        val level = if (issue.severity == PlanIssueSeverity.ERROR) "ERROR" else "WARNING"
        val linePrefix = if (issue.lineNumber > 0) "Line ${issue.lineNumber}" else "Plan"
        if (issue.rawLine.isNotBlank()) {
            "[$level] $linePrefix: ${issue.message}\n  ${issue.rawLine}"
        } else {
            "[$level] $linePrefix: ${issue.message}"
        }
    }
}

data class ParsedAssPlan(
    val assets: List<PlanAsset>,
    val cropKeyframes: List<CropKeyframe>,
    val zoomEffects: List<ZoomEffect> = emptyList(),
    val flashEffects: List<FlashEffect> = emptyList(),
    val styleOverrides: List<StyleOverride> = emptyList(),
    val sfxEvents: List<SfxEvent> = emptyList(),
    val removeTargets: List<String> = emptyList(),
    val dialogueCount: Int
)

enum class TimelineTrackCategory {
    MOTION_GRAPHICS,
    B_ROLL,
    CAPTIONS,
    CROP
}

data class EditablePlanItem(
    val key: String,
    val category: TimelineTrackCategory,
    val label: String,
    val startSec: Double,
    val endSec: Double,
    val posX: Int,
    val posY: Int,
    val widthPx: Int,
    val isDurationLocked: Boolean,
    val isFullScreen: Boolean,
    val lineIndices: List<Int>,
    val assetId: String? = null,
    val groupName: String? = null,
    val animation: AssetAnimation = AssetAnimation.NONE,
    val opacity: Double = 1.0,
    val intensity: Double = 1.0,
    val isReplacedGraphic: Boolean = false
)

data class EditableCaptionLine(
    val lineIndex: Int,
    val startSec: Double,
    val endSec: Double,
    val plainText: String,
    val rawText: String,
    val preservedTags: List<String>
)

data class FixPlanDiff(
    val replacedItems: List<String>,
    val addedItems: List<String>,
    val removedItems: List<String>,
    val mergedPlanText: String
) {
    val hasChanges: Boolean
        get() = replacedItems.isNotEmpty() || addedItems.isNotEmpty() || removedItems.isNotEmpty()
}

data class LibraryAsset(
    val id: String,
    val type: AssetType,
    val originalFileName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val durationMillis: Long
)

enum class ProjectReviewState {
    DRAFT,
    READY_TO_REVIEW,
    EXPORTED
}

data class DirectorProject(
    val id: String,
    val title: String,
    val createdAtMillis: Long,
    val videoFileName: String,
    val videoRelativePath: String,
    val videoSizeBytes: Long,
    val videoDurationMillis: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val planFileName: String,
    val planRelativePath: String,
    val planSizeBytes: Long,
    val planEventCount: Int,
    val planAssets: List<PlanAsset> = emptyList(),
    val cropKeyframes: List<CropKeyframe> = emptyList(),
    val zoomEffects: List<ZoomEffect> = emptyList(),
    val flashEffects: List<FlashEffect> = emptyList(),
    val styleOverrides: List<StyleOverride> = emptyList(),
    val sfxEvents: List<SfxEvent> = emptyList(),
    val assetTrims: Map<String, Double> = emptyMap(),
    val exportedVideoRelativePath: String? = null,
    val scheduledAtMillis: Long? = null,
    val reviewState: ProjectReviewState = ProjectReviewState.DRAFT
)
