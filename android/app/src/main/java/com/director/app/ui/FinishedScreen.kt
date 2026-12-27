package com.director.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.director.app.model.AssetAnimation
import com.director.app.model.CropKeyframe
import com.director.app.model.CropMode
import com.director.app.model.DirectorProject
import com.director.app.model.EditableCaptionLine
import com.director.app.model.EditablePlanItem
import com.director.app.model.FixPlanDiff
import com.director.app.model.TimelineTrackCategory
import com.director.app.render.RenderPhase
import com.director.app.render.RenderStatus
import com.director.app.ui.theme.DirectorColors
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedScreen(
    project: DirectorProject,
    renderedFile: File,
    editableItems: List<EditablePlanItem>,
    cropKeyframes: List<CropKeyframe>,
    captionLines: List<EditableCaptionLine>,
    pendingFixDiff: FixPlanDiff?,
    canUndo: Boolean,
    hasPendingPlanChanges: Boolean,
    renderStatus: RenderStatus,
    gallerySaveStatus: String?,
    hasAssetBackup: (String) -> Boolean,
    onBackClick: () -> Unit,
    onUndoClick: () -> Unit,
    onCommitItemTiming: (EditablePlanItem, Double, Double) -> Unit,
    onCommitItemPosition: (EditablePlanItem, Int, Int) -> Unit,
    onCommitItemOpacity: (EditablePlanItem, Double) -> Unit,
    onCommitItemAnimation: (EditablePlanItem, AssetAnimation) -> Unit,
    onCommitCropKeyframe: (Double, Double, CropMode) -> Unit,
    onCommitCaptionEdit: (EditableCaptionLine, Double, Double, String) -> Unit,
    onRequestReplaceItem: (EditablePlanItem) -> Unit,
    onRestoreItemOriginal: (EditablePlanItem) -> Unit,
    onDeleteItem: (EditablePlanItem) -> Unit,
    onPickFixPlanClick: () -> Unit,
    onConfirmApplyFixPlan: () -> Unit,
    onDismissFixPlanDiff: () -> Unit,
    onRenderAgainClick: () -> Unit,
    onCancelRenderClick: () -> Unit,
    onApproveAndExportClick: () -> Unit
) {
    val context = LocalContext.current
    val totalDurationSec = (project.videoDurationMillis / 1000.0).coerceAtLeast(1.0)
    val sourceWidthPx = project.videoWidth.takeIf { it > 0 }?.toFloat() ?: 1920f
    val isRendering = renderStatus.phase == RenderPhase.RUNNING && renderStatus.projectId == project.id

    var selectedCategory by remember { mutableStateOf(TimelineTrackCategory.MOTION_GRAPHICS) }
    var isDropdownOpen by remember { mutableStateOf(false) }
    var selectedItemKey by remember { mutableStateOf<String?>(null) }
    var selectedCropIndex by remember { mutableStateOf<Int?>(null) }

    var actionMenuItem by remember { mutableStateOf<EditablePlanItem?>(null) }
    var animPickerItem by remember { mutableStateOf<EditablePlanItem?>(null) }
    var pendingDeleteItem by remember { mutableStateOf<EditablePlanItem?>(null) }
    var isCaptionsSheetOpen by remember { mutableStateOf(false) }
    var editingCaptionLine by remember { mutableStateOf<EditableCaptionLine?>(null) }

    var playheadSec by remember { mutableDoubleStateOf(0.0) }
    var isPlaying by remember { mutableStateOf(false) }

    val motionCount = editableItems.count { it.category == TimelineTrackCategory.MOTION_GRAPHICS }
    val brollCount = editableItems.count { it.category == TimelineTrackCategory.B_ROLL }
    val captionsCount = editableItems.count { it.category == TimelineTrackCategory.CAPTIONS }
    val cropCount = cropKeyframes.size

    val visibleTrackItems = remember(editableItems, selectedCategory) {
        editableItems.filter { it.category == selectedCategory }
    }

    val selectedItem = remember(editableItems, selectedItemKey) {
        editableItems.firstOrNull { it.key == selectedItemKey }
    }

    val selectedCrop = selectedCropIndex?.let { cropKeyframes.getOrNull(it) }

    val exoPlayer = remember(renderedFile.absolutePath, renderStatus.phase) {
        ExoPlayer.Builder(context).build().apply {
            if (renderedFile.exists()) {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(renderedFile)))
                prepare()
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            playheadSec = (exoPlayer.currentPosition / 1000.0).coerceIn(0.0, totalDurationSec)
            delay(40)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DirectorColors.BackdropGradient)
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.Outlined.ChevronLeft,
                                contentDescription = "Back",
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "Review",
                            color = DirectorColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        Text(
                            text = "1080p",
                            color = DirectorColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        IconButton(
                            onClick = onUndoClick,
                            enabled = canUndo && !isRendering
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Undo,
                                contentDescription = "Undo",
                                tint = if (canUndo) DirectorColors.TextPrimary else DirectorColors.TextMuted
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            }
        ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Preview row with floating "Captions" and "Fix" side bubbles on the right edge
            Box(modifier = Modifier.fillMaxWidth()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.64f)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF2B2A48), Color(0xFF16142A), Color(0xFF0D0B18))
                            )
                        )
                ) {
                    val previewW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val previewH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Crop track horizontal drag overlay when Crop track is active
                    if (selectedCategory == TimelineTrackCategory.CROP) {
                        var cropDragDeltaX by remember(selectedCropIndex, selectedCrop?.xPixels) {
                            mutableFloatStateOf(0f)
                        }
                        val baseTargetTime = selectedCrop?.timeSec ?: playheadSec
                        val baseCropX = selectedCrop?.xPixels ?: (sourceWidthPx / 2.0)
                        val mode = selectedCrop?.mode ?: CropMode.JUMP

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(selectedCropIndex, baseTargetTime, baseCropX, mode) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = {
                                            val shiftPx = (-cropDragDeltaX / previewW) * sourceWidthPx
                                            val nextX = (baseCropX + shiftPx).coerceIn(0.0, sourceWidthPx.toDouble())
                                            cropDragDeltaX = 0f
                                            onCommitCropKeyframe(baseTargetTime, nextX, mode)
                                        },
                                        onDragCancel = { cropDragDeltaX = 0f },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            cropDragDeltaX += dragAmount
                                        }
                                    )
                                }
                        ) {
                            Surface(
                                color = DirectorColors.Background.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 10.dp)
                            ) {
                                val previewVal = (baseCropX + (-cropDragDeltaX / previewW) * sourceWidthPx)
                                    .coerceIn(0.0, sourceWidthPx.toDouble()).roundToInt()
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Drag to frame · x=%d (%s)",
                                        previewVal,
                                        if (mode == CropMode.GLIDE) "glide" else "jump"
                                    ),
                                    color = DirectorColors.AccentBlue,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Draggable outline on preview when an item is selected
                    if (selectedItem != null && !selectedItem.isFullScreen && selectedCategory != TimelineTrackCategory.CROP) {
                        var dragOffsetX by remember(selectedItem.key, selectedItem.posX) { mutableFloatStateOf(0f) }
                        var dragOffsetY by remember(selectedItem.key, selectedItem.posY) { mutableFloatStateOf(0f) }

                        val boxNormX = (selectedItem.posX / 1080f).coerceIn(0f, 0.9f)
                        val boxNormY = (selectedItem.posY / 1920f).coerceIn(0f, 0.9f)
                        val boxNormW = (selectedItem.widthPx / 1080f).coerceIn(0.18f, 0.9f)
                        val boxPxW = boxNormW * previewW
                        val boxPxH = (boxPxW * 0.45f).coerceAtLeast(with(LocalDensity.current) { 48.dp.toPx() })

                        val currentPxX = (boxNormX * previewW + dragOffsetX).coerceIn(0f, previewW - boxPxW)
                        val currentPxY = (boxNormY * previewH + dragOffsetY).coerceIn(0f, previewH - boxPxH)

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(currentPxX.roundToInt(), currentPxY.roundToInt()) }
                                .size(
                                    width = with(LocalDensity.current) { boxPxW.toDp() },
                                    height = with(LocalDensity.current) { boxPxH.toDp() }
                                )
                                .pointerInput(selectedItem.key, selectedItem.posX, selectedItem.posY) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            val finalX = ((currentPxX / previewW) * 1080f).roundToInt().coerceIn(0, 1080)
                                            val finalY = ((currentPxY / previewH) * 1920f).roundToInt().coerceIn(0, 1920)
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                            onCommitItemPosition(selectedItem, finalX, finalY)
                                        },
                                        onDragCancel = {
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                            dragOffsetY += dragAmount.y
                                        }
                                    )
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRoundRect(
                                    color = DirectorColors.AccentBlue,
                                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp)
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(DirectorColors.Background.copy(alpha = 0.78f))
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = DirectorColors.TextPrimary
                        )
                    }
                }

                // 7-bubble vertical tool rail matching PDF Screen 6 & 7
                Column(
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp)
                ) {
                    SideBubbleButton(
                        label = "Text",
                        isActive = selectedCategory == TimelineTrackCategory.CAPTIONS,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.TextFields,
                                contentDescription = "Text",
                                tint = if (selectedCategory == TimelineTrackCategory.CAPTIONS) Color.White else DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            selectedCategory = TimelineTrackCategory.CAPTIONS
                            isCaptionsSheetOpen = true
                        }
                    )
                    SideBubbleButton(
                        label = "Media",
                        isActive = selectedCategory == TimelineTrackCategory.B_ROLL,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "Media",
                                tint = if (selectedCategory == TimelineTrackCategory.B_ROLL) Color.White else DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            selectedCategory = TimelineTrackCategory.B_ROLL
                            selectedItemKey = null
                        }
                    )
                    SideBubbleButton(
                        label = "Motion",
                        isActive = selectedCategory == TimelineTrackCategory.MOTION_GRAPHICS,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.TrendingUp,
                                contentDescription = "Motion",
                                tint = if (selectedCategory == TimelineTrackCategory.MOTION_GRAPHICS) Color.White else DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            selectedCategory = TimelineTrackCategory.MOTION_GRAPHICS
                            selectedItemKey = null
                        }
                    )
                    SideBubbleButton(
                        label = "Camera",
                        isActive = selectedCategory == TimelineTrackCategory.CROP,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Videocam,
                                contentDescription = "Camera",
                                tint = if (selectedCategory == TimelineTrackCategory.CROP) Color.White else DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            selectedCategory = TimelineTrackCategory.CROP
                            selectedItemKey = null
                        }
                    )
                    SideBubbleButton(
                        label = "Sound",
                        isActive = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.VolumeUp,
                                contentDescription = "Sound",
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            selectedCategory = TimelineTrackCategory.B_ROLL
                        }
                    )
                    SideBubbleButton(
                        label = "Fix",
                        isActive = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Build,
                                contentDescription = "Fix plan",
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = onPickFixPlanClick
                    )
                    SideBubbleButton(
                        label = "Plan",
                        isActive = false,
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = "Plan",
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = { isCaptionsSheetOpen = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Track dropdown above Main track (now includes Crop)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box {
                    Surface(
                        color = DirectorColors.Surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                        modifier = Modifier.clickable { isDropdownOpen = true }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = categoryLabel(
                                    selectedCategory,
                                    motionCount,
                                    brollCount,
                                    captionsCount,
                                    cropCount
                                ),
                                color = DirectorColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = "Choose track",
                                tint = DirectorColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = isDropdownOpen,
                        onDismissRequest = { isDropdownOpen = false },
                        modifier = Modifier.background(DirectorColors.Surface)
                    ) {
                        listOf(
                            TimelineTrackCategory.MOTION_GRAPHICS,
                            TimelineTrackCategory.B_ROLL,
                            TimelineTrackCategory.CAPTIONS,
                            TimelineTrackCategory.CROP
                        ).forEach { cat ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = categoryLabel(cat, motionCount, brollCount, captionsCount, cropCount),
                                        color = DirectorColors.TextPrimary,
                                        fontSize = 13.sp
                                    )
                                },
                                onClick = {
                                    selectedCategory = cat
                                    selectedItemKey = null
                                    selectedCropIndex = null
                                    isDropdownOpen = false
                                }
                            )
                        }
                    }
                }

                Text(
                    text = "${formatTimecode(playheadSec)} / ${formatTimecode(totalDurationSec)}",
                    color = DirectorColors.TextSecondary,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Editable upper track: either overlay items or Crop keyframes
            if (selectedCategory == TimelineTrackCategory.CROP) {
                CropKeyframeTrack(
                    keyframes = cropKeyframes,
                    selectedIndex = selectedCropIndex,
                    totalDurationSec = totalDurationSec,
                    onSelectIndex = { idx ->
                        selectedCropIndex = idx
                        val kf = cropKeyframes.getOrNull(idx) ?: return@CropKeyframeTrack
                        exoPlayer.pause()
                        playheadSec = kf.timeSec.coerceIn(0.0, totalDurationSec)
                        exoPlayer.seekTo((playheadSec * 1000.0).toLong())
                    },
                    onAddAtTime = { timeSec ->
                        exoPlayer.pause()
                        playheadSec = timeSec.coerceIn(0.0, totalDurationSec)
                        exoPlayer.seekTo((playheadSec * 1000.0).toLong())
                        val defaultX = cropKeyframes.lastOrNull { it.timeSec <= timeSec }?.xPixels
                            ?: (sourceWidthPx / 2.0)
                        onCommitCropKeyframe(playheadSec, defaultX, CropMode.GLIDE)
                    }
                )
            } else {
                EditableOverlayTrack(
                    items = visibleTrackItems,
                    selectedItemKey = selectedItemKey,
                    totalDurationSec = totalDurationSec,
                    onSelectItem = { item ->
                        selectedItemKey = item.key
                        exoPlayer.pause()
                        playheadSec = item.startSec.coerceIn(0.0, totalDurationSec)
                        exoPlayer.seekTo((playheadSec * 1000.0).toLong())
                    },
                    onLongPressItem = { item ->
                        selectedItemKey = item.key
                        actionMenuItem = item
                    },
                    onCommitTiming = onCommitItemTiming
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Main track with white vertical playhead line always at the bottom
            MainVideoBottomTrack(
                totalDurationSec = totalDurationSec,
                playheadSec = playheadSec,
                onScrubTo = { targetSec ->
                    exoPlayer.pause()
                    playheadSec = targetSec.coerceIn(0.0, totalDurationSec)
                    exoPlayer.seekTo((playheadSec * 1000.0).toLong())
                }
            )

            // Selected Crop keyframe panel (mode toggle jump/glide)
            if (selectedCategory == TimelineTrackCategory.CROP && selectedCrop != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = DirectorColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Crop @ %.2fs · x=%d",
                                    selectedCrop.timeSec,
                                    selectedCrop.xPixels.roundToInt()
                                ),
                                color = DirectorColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (selectedCrop.mode == CropMode.GLIDE) "Glides smoothly from previous" else "Jumps immediately",
                                color = DirectorColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        TextButton(
                            onClick = {
                                val nextMode = if (selectedCrop.mode == CropMode.GLIDE) CropMode.JUMP else CropMode.GLIDE
                                onCommitCropKeyframe(selectedCrop.timeSec, selectedCrop.xPixels, nextMode)
                            }
                        ) {
                            Text(
                                text = if (selectedCrop.mode == CropMode.GLIDE) "Switch to jump" else "Switch to glide",
                                color = DirectorColors.AccentBlue,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Selected Item panel with Opacity slider and quick actions
            if (selectedItem != null && selectedCategory != TimelineTrackCategory.CROP) {
                var sliderOpacity by remember(selectedItem.key, selectedItem.opacity) {
                    mutableFloatStateOf(selectedItem.opacity.toFloat().coerceIn(0f, 1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = DirectorColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedItem.label,
                                    color = DirectorColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.2fs – %.2fs · (%d, %d) · %s%s",
                                        selectedItem.startSec,
                                        selectedItem.endSec,
                                        selectedItem.posX,
                                        selectedItem.posY,
                                        selectedItem.animation.label,
                                        if (selectedItem.isDurationLocked) " · locked" else ""
                                    ),
                                    color = DirectorColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            TextButton(onClick = { actionMenuItem = selectedItem }) {
                                Text("Options", color = DirectorColors.AccentBlue, fontSize = 12.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Opacity",
                                color = DirectorColors.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.width(52.dp)
                            )
                            Slider(
                                value = sliderOpacity,
                                onValueChange = { sliderOpacity = it },
                                onValueChangeFinished = {
                                    onCommitItemOpacity(selectedItem, sliderOpacity.toDouble())
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = DirectorColors.AccentBlue,
                                    activeTrackColor = DirectorColors.AccentBlue,
                                    inactiveTrackColor = DirectorColors.SurfaceElevated
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(sliderOpacity * 100).roundToInt()}%",
                                color = DirectorColors.TextPrimary,
                                fontSize = 11.sp,
                                modifier = Modifier.width(36.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (isRendering) {
                Surface(
                    color = DirectorColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Rendering again... ${(renderStatus.progress * 100).toInt()}%",
                            color = DirectorColors.TextPrimary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { renderStatus.progress.coerceIn(0f, 1f) },
                            color = DirectorColors.AccentBlue,
                            trackColor = DirectorColors.SurfaceElevated,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(onClick = onCancelRenderClick) {
                            Text("Cancel", color = DirectorColors.Destructive)
                        }
                    }
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (hasPendingPlanChanges) {
                        OutlinedButton(
                            onClick = onRenderAgainClick,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DirectorColors.AccentBlue),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Render again",
                                color = DirectorColors.AccentBlue,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    GradientPrimaryButton(
                        text = "Approve and export",
                        onClick = onApproveAndExportClick,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (gallerySaveStatus != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = gallerySaveStatus,
                    color = DirectorColors.SuccessCool,
                    fontSize = 12.sp
                )
            }
        }
    }
    }

    // Long-press action menu dialog: Replace, Change animation, Restore original, Delete
    val menuTarget = actionMenuItem
    if (menuTarget != null) {
        val canRestore = menuTarget.isReplacedGraphic ||
            (menuTarget.assetId != null && hasAssetBackup(menuTarget.assetId))
        AlertDialog(
            onDismissRequest = { actionMenuItem = null },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            title = {
                Text(
                    text = menuTarget.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            actionMenuItem = null
                            onRequestReplaceItem(menuTarget)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Replace", color = DirectorColors.TextPrimary, modifier = Modifier.fillMaxWidth())
                    }
                    if (menuTarget.category != TimelineTrackCategory.CAPTIONS) {
                        TextButton(
                            onClick = {
                                actionMenuItem = null
                                animPickerItem = menuTarget
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Change animation", color = DirectorColors.TextPrimary, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (canRestore) {
                        TextButton(
                            onClick = {
                                actionMenuItem = null
                                onRestoreItemOriginal(menuTarget)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Restore original", color = DirectorColors.AccentBlue, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    TextButton(
                        onClick = {
                            actionMenuItem = null
                            pendingDeleteItem = menuTarget
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete", color = DirectorColors.Destructive, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionMenuItem = null }) {
                    Text("Close", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    // Change animation picker dialog
    val animTarget = animPickerItem
    if (animTarget != null) {
        AlertDialog(
            onDismissRequest = { animPickerItem = null },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            title = { Text("Change animation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        AssetAnimation.NONE to "Fade",
                        AssetAnimation.POP to "Pop",
                        AssetAnimation.SLIDE to "Slide up",
                        AssetAnimation.BLURIN to "Blur-in"
                    ).forEach { (anim, label) ->
                        val isCurrent = animTarget.animation == anim
                        TextButton(
                            onClick = {
                                animPickerItem = null
                                onCommitItemAnimation(animTarget, anim)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isCurrent) "$label (current)" else label,
                                color = if (isCurrent) DirectorColors.AccentBlue else DirectorColors.TextPrimary,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { animPickerItem = null }) {
                    Text("Cancel", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    // Captions side bubble dialog
    if (isCaptionsSheetOpen) {
        AlertDialog(
            onDismissRequest = { isCaptionsSheetOpen = false },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            title = { Text("Captions (${captionLines.size})") },
            text = {
                if (captionLines.isEmpty()) {
                    Text(
                        text = "No style C caption lines found in this plan.",
                        color = DirectorColors.TextSecondary,
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 360.dp)
                    ) {
                        items(captionLines, key = { it.lineIndex }) { cap ->
                            Surface(
                                color = DirectorColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DirectorColors.Hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        isCaptionsSheetOpen = false
                                        editingCaptionLine = cap
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = String.format(Locale.US, "%.2fs – %.2fs", cap.startSec, cap.endSec),
                                        color = DirectorColors.AccentBlue,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = cap.plainText.ifBlank { "(empty)" },
                                        color = DirectorColors.TextPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { isCaptionsSheetOpen = false }) {
                    Text("Close", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    // Single caption line editor (preserves all {...} tags)
    val capToEdit = editingCaptionLine
    if (capToEdit != null) {
        var words by remember(capToEdit.lineIndex) { mutableStateOf(capToEdit.plainText) }
        var startText by remember(capToEdit.lineIndex) {
            mutableStateOf(String.format(Locale.US, "%.2f", capToEdit.startSec))
        }
        var endText by remember(capToEdit.lineIndex) {
            mutableStateOf(String.format(Locale.US, "%.2f", capToEdit.endSec))
        }

        AlertDialog(
            onDismissRequest = { editingCaptionLine = null },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            title = { Text("Edit caption") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = words,
                        onValueChange = { words = it },
                        label = { Text("Words") },
                        singleLine = false,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it },
                            label = { Text("Start (s)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it },
                            label = { Text("End (s)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (capToEdit.preservedTags.isNotEmpty()) {
                        Text(
                            text = "Preserving ${capToEdit.preservedTags.size} style tag block(s).",
                            color = DirectorColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = startText.toDoubleOrNull() ?: capToEdit.startSec
                        val e = endText.toDoubleOrNull() ?: capToEdit.endSec
                        onCommitCaptionEdit(capToEdit, s, e, words)
                        editingCaptionLine = null
                    }
                ) {
                    Text("Save", color = DirectorColors.AccentBlue, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCaptionLine = null }) {
                    Text("Cancel", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    // Fix plan preview diff dialog
    if (pendingFixDiff != null) {
        AlertDialog(
            onDismissRequest = onDismissFixPlanDiff,
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            title = { Text("Apply fix plan?") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())
                ) {
                    if (!pendingFixDiff.hasChanges) {
                        Text("No matching updates or removals found in this fix plan.", color = DirectorColors.TextSecondary, fontSize = 13.sp)
                    } else {
                        if (pendingFixDiff.replacedItems.isNotEmpty()) {
                            Text("Will replace:", color = DirectorColors.AccentBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            pendingFixDiff.replacedItems.forEach {
                                Text("• $it", color = DirectorColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                        if (pendingFixDiff.addedItems.isNotEmpty()) {
                            Text("Will add:", color = DirectorColors.SuccessCool, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            pendingFixDiff.addedItems.forEach {
                                Text("• $it", color = DirectorColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                        if (pendingFixDiff.removedItems.isNotEmpty()) {
                            Text("Will remove:", color = DirectorColors.Destructive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            pendingFixDiff.removedItems.forEach {
                                Text("• $it", color = DirectorColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (pendingFixDiff.hasChanges) {
                    TextButton(onClick = onConfirmApplyFixPlan) {
                        Text("Apply", color = DirectorColors.AccentBlue, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissFixPlanDiff) {
                    Text("Cancel", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    val deleteTarget = pendingDeleteItem
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            textContentColor = DirectorColors.TextSecondary,
            title = { Text("Delete item?") },
            text = { Text("Remove \"${deleteTarget.label}\" from the plan?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteItem(deleteTarget)
                        if (selectedItemKey == deleteTarget.key) {
                            selectedItemKey = null
                        }
                        pendingDeleteItem = null
                    }
                ) {
                    Text("Delete", color = DirectorColors.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }) {
                    Text("Cancel", color = DirectorColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SideBubbleButton(
    label: String,
    isActive: Boolean = false,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Surface(
            color = if (isActive) DirectorColors.AccentViolet else DirectorColors.SurfaceElevated,
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                if (isActive) DirectorColors.AccentVioletLight else DirectorColors.Hairline
            ),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                icon()
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = if (isActive) DirectorColors.TextPrimary else DirectorColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun CropKeyframeTrack(
    keyframes: List<CropKeyframe>,
    selectedIndex: Int?,
    totalDurationSec: Double,
    onSelectIndex: (Int) -> Unit,
    onAddAtTime: (Double) -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .pointerInput(totalDurationSec, keyframes.size) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val tappedTime = ratio * totalDurationSec
                        onAddAtTime(tappedTime)
                    }
                }
        ) {
            val trackW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val safeTotal = totalDurationSec.coerceAtLeast(0.1)

            if (keyframes.isEmpty()) {
                Text(
                    text = "Tap track to add crop point",
                    color = DirectorColors.TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            keyframes.forEachIndexed { idx, kf ->
                val isSelected = idx == selectedIndex
                val xPx = ((kf.timeSec / safeTotal).coerceIn(0.0, 1.0) * trackW).toFloat()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .offset { IntOffset((xPx - 14.dp.toPx()).roundToInt(), 0) }
                        .width(28.dp)
                        .fillMaxHeight()
                        .clickable { onSelectIndex(idx) }
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 16.dp else 12.dp)
                            .clip(if (kf.mode == CropMode.GLIDE) CircleShape else RoundedCornerShape(3.dp))
                            .background(if (isSelected) DirectorColors.AccentBlue else DirectorColors.TextPrimary)
                    )
                }
            }
        }
    }
}

@Composable
private fun EditableOverlayTrack(
    items: List<EditablePlanItem>,
    selectedItemKey: String?,
    totalDurationSec: Double,
    onSelectItem: (EditablePlanItem) -> Unit,
    onLongPressItem: (EditablePlanItem) -> Unit,
    onCommitTiming: (EditablePlanItem, Double, Double) -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            val trackW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val safeTotal = totalDurationSec.coerceAtLeast(0.1)

            if (items.isEmpty()) {
                Text(
                    text = "No items in this track",
                    color = DirectorColors.TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            items.forEach { item ->
                val isSelected = item.key == selectedItemKey
                var dragStartDeltaSec by remember(item.key, item.startSec) { mutableDoubleStateOf(0.0) }
                var dragEndDeltaSec by remember(item.key, item.endSec) { mutableDoubleStateOf(0.0) }

                val previewStart = (item.startSec + dragStartDeltaSec).coerceIn(0.0, safeTotal - 0.1)
                val previewEnd = if (item.isDurationLocked) {
                    (previewStart + (item.endSec - item.startSec)).coerceAtMost(safeTotal)
                } else {
                    (item.endSec + dragEndDeltaSec).coerceIn(previewStart + 0.15, safeTotal)
                }

                val leftPx = ((previewStart / safeTotal) * trackW).toFloat()
                val widthPx = (((previewEnd - previewStart) / safeTotal) * trackW)
                    .toFloat()
                    .coerceAtLeast(with(LocalDensity.current) { 36.dp.toPx() })

                Surface(
                    color = if (isSelected) DirectorColors.AccentViolet.copy(alpha = 0.35f)
                    else DirectorColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) DirectorColors.AccentVioletLight else DirectorColors.Hairline
                    ),
                    modifier = Modifier
                        .offset { IntOffset(leftPx.roundToInt(), 0) }
                        .width(with(LocalDensity.current) { widthPx.toDp() })
                        .fillMaxHeight()
                        .pointerInput(item.key) {
                            detectTapGestures(
                                onTap = { onSelectItem(item) },
                                onLongPress = { onLongPressItem(item) }
                            )
                        }
                        .pointerInput(item.key, item.startSec, item.endSec) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (abs(dragStartDeltaSec) > 0.01) {
                                        val dur = item.endSec - item.startSec
                                        val nextStart = (item.startSec + dragStartDeltaSec)
                                            .coerceIn(0.0, (safeTotal - dur).coerceAtLeast(0.0))
                                        onCommitTiming(item, nextStart, nextStart + dur)
                                    }
                                    dragStartDeltaSec = 0.0
                                },
                                onDragCancel = { dragStartDeltaSec = 0.0 },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val deltaSec = (dragAmount / trackW) * safeTotal
                                    dragStartDeltaSec += deltaSec
                                    dragEndDeltaSec = dragStartDeltaSec
                                }
                            )
                        }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = item.label,
                            color = DirectorColors.TextPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(horizontal = 10.dp)
                        )

                        if (isSelected && !item.isDurationLocked) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .width(12.dp)
                                    .fillMaxHeight()
                                    .background(DirectorColors.AccentBlue.copy(alpha = 0.7f))
                                    .pointerInput(item.key, item.startSec, item.endSec) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                val finalStart = (item.startSec + dragStartDeltaSec)
                                                    .coerceIn(0.0, item.endSec - 0.15)
                                                dragStartDeltaSec = 0.0
                                                onCommitTiming(item, finalStart, item.endSec)
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragStartDeltaSec += (dragAmount / trackW) * safeTotal
                                            }
                                        )
                                    }
                            )

                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(12.dp)
                                    .fillMaxHeight()
                                    .background(DirectorColors.AccentBlue.copy(alpha = 0.7f))
                                    .pointerInput(item.key, item.startSec, item.endSec) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                val finalEnd = (item.endSec + dragEndDeltaSec)
                                                    .coerceIn(item.startSec + 0.15, safeTotal)
                                                dragEndDeltaSec = 0.0
                                                onCommitTiming(item, item.startSec, finalEnd)
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragEndDeltaSec += (dragAmount / trackW) * safeTotal
                                            }
                                        )
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MainVideoBottomTrack(
    totalDurationSec: Double,
    playheadSec: Double,
    onScrubTo: (Double) -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .pointerInput(totalDurationSec) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onScrubTo(ratio * totalDurationSec)
                    }
                }
                .pointerInput(totalDurationSec) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onScrubTo(ratio * totalDurationSec)
                    }
                }
        ) {
            drawRoundRect(
                color = DirectorColors.SurfaceElevated,
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                size = Size(size.width, size.height)
            )
            val safeTotal = totalDurationSec.coerceAtLeast(0.1)
            val x = ((playheadSec / safeTotal).coerceIn(0.0, 1.0) * size.width).toFloat()
            drawLine(
                color = Color.White,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 2.5.dp.toPx()
            )
        }
    }
}

private fun categoryLabel(
    category: TimelineTrackCategory,
    motionCount: Int,
    brollCount: Int,
    captionsCount: Int,
    cropCount: Int
): String {
    return when (category) {
        TimelineTrackCategory.MOTION_GRAPHICS -> "Motion graphics ($motionCount)"
        TimelineTrackCategory.B_ROLL -> "B-roll ($brollCount)"
        TimelineTrackCategory.CAPTIONS -> "Captions ($captionsCount)"
        TimelineTrackCategory.CROP -> "Crop ($cropCount)"
    }
}
