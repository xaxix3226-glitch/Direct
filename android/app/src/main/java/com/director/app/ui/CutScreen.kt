package com.director.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.director.app.render.CutSegment
import com.director.app.ui.theme.DirectorColors
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CutScreen(
    sourceUri: Uri,
    videoTitle: String,
    segments: List<CutSegment>,
    selectedSegmentId: String?,
    waveformPeaks: List<Float>,
    canUndo: Boolean,
    isExporting: Boolean,
    exportProgress: Float,
    exportedCutFile: File?,
    exportStatusMessage: String?,
    exportError: String?,
    onSplitAtTimelineSec: (Double) -> Unit,
    onDeleteSelected: () -> Unit,
    onSelectSegment: (String) -> Unit,
    onUndo: () -> Unit,
    onExportClick: () -> Unit,
    onCancelExport: () -> Unit,
    onUseInNewVideo: (File) -> Unit,
    onDiscardAndExit: () -> Unit
) {
    val context = LocalContext.current
    val totalDurationSec = remember(segments) {
        segments.sumOf { it.durationSec }.coerceAtLeast(0.0)
    }

    var timelineSec by remember { mutableDoubleStateOf(0.0) }
    var isPlaying by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var lastSeekElapsedMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(totalDurationSec) {
        if (timelineSec > totalDurationSec) {
            timelineSec = totalDurationSec
        }
    }

    val exoPlayer = remember(sourceUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(sourceUri))
            prepare()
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

    fun timelineToSourceSec(tSec: Double): Double {
        var remaining = tSec.coerceIn(0.0, totalDurationSec)
        for (seg in segments) {
            if (remaining <= seg.durationSec) {
                return seg.startSec + remaining
            }
            remaining -= seg.durationSec
        }
        return segments.lastOrNull()?.endSec ?: 0.0
    }

    fun sourceToTimelineSec(srcSec: Double): Double {
        var acc = 0.0
        for (seg in segments) {
            if (srcSec >= seg.startSec && srcSec <= seg.endSec) {
                return acc + (srcSec - seg.startSec)
            }
            acc += seg.durationSec
        }
        return timelineSec
    }

    fun scrubToTimeline(targetTimelineSec: Double, forceImmediate: Boolean) {
        val clamped = targetTimelineSec.coerceIn(0.0, totalDurationSec)
        timelineSec = clamped
        val now = System.currentTimeMillis()
        if (forceImmediate || now - lastSeekElapsedMs >= 45L) {
            lastSeekElapsedMs = now
            exoPlayer.seekTo((timelineToSourceSec(clamped) * 1000.0).toLong())
        }
    }

    LaunchedEffect(isPlaying, segments) {
        while (isPlaying) {
            val srcSec = exoPlayer.currentPosition / 1000.0
            val activeSegIndex = segments.indexOfFirst { srcSec >= it.startSec - 0.03 && srcSec <= it.endSec + 0.03 }
            if (activeSegIndex >= 0) {
                val seg = segments[activeSegIndex]
                if (srcSec >= seg.endSec - 0.03) {
                    val next = segments.getOrNull(activeSegIndex + 1)
                    if (next != null) {
                        exoPlayer.seekTo((next.startSec * 1000.0).toLong())
                    } else {
                        exoPlayer.pause()
                        timelineSec = totalDurationSec
                    }
                } else {
                    timelineSec = sourceToTimelineSec(srcSec)
                }
            } else if (segments.isNotEmpty()) {
                val nextSeg = segments.firstOrNull { it.startSec > srcSec }
                if (nextSeg != null) {
                    exoPlayer.seekTo((nextSeg.startSec * 1000.0).toLong())
                } else {
                    exoPlayer.pause()
                }
            }
            delay(40)
        }
    }

    BackHandler(enabled = !isExporting) {
        showDiscardDialog = true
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
                        IconButton(
                            onClick = {
                                if (!isExporting) showDiscardDialog = true
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = DirectorColors.TextPrimary
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "Cut",
                            color = DirectorColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    },
                    actions = {
                        TextButton(
                            onClick = onExportClick,
                            enabled = !isExporting && segments.isNotEmpty()
                        ) {
                            Text(
                                text = "Export",
                                color = if (!isExporting && segments.isNotEmpty())
                                    DirectorColors.AccentVioletLight
                                else DirectorColors.TextMuted,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Large video preview
            Surface(
                color = DirectorColors.Surface,
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, DirectorColors.Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF2B2A48), Color(0xFF16142A), Color(0xFF0D0B18))
                            )
                        )
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                if (timelineSec >= totalDurationSec - 0.05) {
                                    scrubToTimeline(0.0, forceImmediate = true)
                                }
                                exoPlayer.play()
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(DirectorColors.Background.copy(alpha = 0.78f))
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = DirectorColors.TextPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            // Transport row: timecode / play / undo (PDF Screen 4)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${formatTimecode(timelineSec)} / ${formatTimecode(totalDurationSec)}",
                    color = DirectorColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "${segments.size} part${if (segments.size == 1) "" else "s"}",
                    color = DirectorColors.TextMuted,
                    fontSize = 12.sp
                )
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo && !isExporting,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        tint = if (canUndo) DirectorColors.TextPrimary else DirectorColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Static video track with waveform & moving white line (velocity-scaled scrubbing)
            StaticCutTrackWithWaveform(
                segments = segments,
                selectedSegmentId = selectedSegmentId,
                totalDurationSec = totalDurationSec,
                timelineSec = timelineSec,
                waveformPeaks = waveformPeaks,
                onTapTimeline = { targetSec ->
                    exoPlayer.pause()
                    scrubToTimeline(targetSec, forceImmediate = true)
                    // Select segment tapped
                    var acc = 0.0
                    for (seg in segments) {
                        if (targetSec >= acc && targetSec <= acc + seg.durationSec) {
                            onSelectSegment(seg.id)
                            break
                        }
                        acc += seg.durationSec
                    }
                },
                onScrubDelta = { deltaPx, trackWidthPx, velocityPxPerSec, isEnd ->
                    if (exoPlayer.isPlaying) exoPlayer.pause()
                    if (trackWidthPx > 0f && totalDurationSec > 0.0) {
                        // Base 1:1 track delta, accelerated smoothly for longer, faster drags on hour-long clips
                        val speedNorm = (abs(velocityPxPerSec) / 900f).coerceIn(0f, 4.5f)
                        val accelMultiplier = 1.0 + (speedNorm * speedNorm)
                        val deltaSec = (deltaPx / trackWidthPx) * totalDurationSec * accelMultiplier
                        scrubToTimeline(timelineSec + deltaSec, forceImmediate = isEnd)
                    }
                }
            )

            // Split / Delete actions (PDF Screen 4 pill chips)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onSplitAtTimelineSec(timelineSec) },
                    enabled = !isExporting && totalDurationSec > 0.2,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCut,
                        contentDescription = null,
                        tint = DirectorColors.TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Split", color = DirectorColors.TextPrimary, fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = onDeleteSelected,
                    enabled = !isExporting && segments.size > 1 && selectedSegmentId != null,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = if (segments.size > 1) DirectorColors.Destructive else DirectorColors.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Delete",
                        color = if (segments.size > 1) DirectorColors.Destructive else DirectorColors.TextMuted,
                        fontSize = 13.sp
                    )
                }
            }

            if (isExporting) {
                Surface(
                    color = DirectorColors.Surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Exporting cut...",
                                color = DirectorColors.TextPrimary,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "${(exportProgress * 100).toInt()}%",
                                color = DirectorColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { exportProgress.coerceIn(0f, 1f) },
                            color = DirectorColors.AccentBlue,
                            trackColor = DirectorColors.SurfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onCancelExport) {
                            Text("Cancel", color = DirectorColors.Destructive)
                        }
                    }
                }
            }

            if (exportStatusMessage != null) {
                Text(
                    text = exportStatusMessage,
                    color = DirectorColors.SuccessCool,
                    fontSize = 12.sp
                )
            }

            if (exportError != null) {
                Text(
                    text = exportError,
                    color = DirectorColors.Destructive,
                    fontSize = 12.sp
                )
            }

            if (exportedCutFile != null && exportedCutFile.exists()) {
                GradientPrimaryButton(
                    text = "Use in New video",
                    onClick = { onUseInNewVideo(exportedCutFile) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            textContentColor = DirectorColors.TextSecondary,
            title = { Text("Discard cuts?") },
            text = { Text("Unsaved cuts on this clip will be lost if you leave.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDiscardAndExit()
                    }
                ) {
                    Text("Discard", color = DirectorColors.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep editing", color = DirectorColors.TextPrimary)
                }
            }
        )
    }
}

@Composable
private fun StaticCutTrackWithWaveform(
    segments: List<CutSegment>,
    selectedSegmentId: String?,
    totalDurationSec: Double,
    timelineSec: Double,
    waveformPeaks: List<Float>,
    onTapTimeline: (Double) -> Unit,
    onScrubDelta: (deltaPx: Float, trackWidthPx: Float, velocityPxPerSec: Float, isEnd: Boolean) -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
    ) {
        var lastMoveNanos by remember { mutableLongStateOf(0L) }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .pointerInput(segments, totalDurationSec) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onTapTimeline(ratio * totalDurationSec)
                    }
                }
                .pointerInput(segments, totalDurationSec) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            lastMoveNanos = System.nanoTime()
                        },
                        onDragEnd = {
                            onScrubDelta(0f, size.width.toFloat(), 0f, true)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val now = System.nanoTime()
                            val dtSec = ((now - lastMoveNanos).coerceAtLeast(1_000_000L)) / 1_000_000_000f
                            lastMoveNanos = now
                            val velocity = dragAmount / dtSec
                            onScrubDelta(dragAmount, size.width.toFloat(), velocity, false)
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            val safeTotal = totalDurationSec.coerceAtLeast(0.001)
            val stripH = h * 0.56f
            val waveTop = stripH + 6.dp.toPx()
            val waveH = (h - waveTop).coerceAtLeast(8f)

            // Draw remaining segment blocks in top half
            var accSec = 0.0
            segments.forEach { seg ->
                val startX = ((accSec / safeTotal) * w).toFloat()
                val segW = ((seg.durationSec / safeTotal) * w).toFloat()
                val isSelected = seg.id == selectedSegmentId
                drawRoundRect(
                    color = if (isSelected) DirectorColors.AccentViolet.copy(alpha = 0.35f)
                    else DirectorColors.SurfaceElevated,
                    topLeft = Offset(startX + 1.5f, 0f),
                    size = Size((segW - 3f).coerceAtLeast(2f), stripH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                if (isSelected) {
                    drawRect(
                        color = DirectorColors.AccentVioletLight,
                        topLeft = Offset(startX + 1.5f, 0f),
                        size = Size((segW - 3f).coerceAtLeast(2f), 2.5.dp.toPx())
                    )
                }
                accSec += seg.durationSec
            }

            // Draw mint-teal audio waveform bars in bottom half (PDF Screen 4)
            if (waveformPeaks.isNotEmpty()) {
                val barSlot = w / waveformPeaks.size
                val barWidth = (barSlot * 0.62f).coerceAtLeast(2f)
                waveformPeaks.forEachIndexed { idx, amp ->
                    val cx = idx * barSlot + barSlot / 2f
                    val barH = (amp * waveH).coerceAtLeast(4f)
                    drawLine(
                        color = DirectorColors.WaveformMint,
                        start = Offset(cx, waveTop + waveH - barH),
                        end = Offset(cx, waveTop + waveH),
                        strokeWidth = barWidth
                    )
                }
            }

            // Draw moving white vertical playhead line across both strips
            val playheadX = ((timelineSec / safeTotal).coerceIn(0.0, 1.0) * w).toFloat()
            drawLine(
                color = Color.White,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, h),
                strokeWidth = 2.5.dp.toPx()
            )
        }
    }
}

internal fun formatTimecode(seconds: Double): String {
    val totalMs = (seconds.coerceAtLeast(0.0) * 1000.0).toLong()
    val tenths = (totalMs % 1000L) / 100L
    val totalSec = totalMs / 1000L
    val s = totalSec % 60L
    val totalMin = totalSec / 60L
    val m = totalMin % 60L
    val h = totalMin / 60L
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d.%d", h, m, s, tenths)
    } else {
        String.format(Locale.US, "%02d:%02d.%d", m, s, tenths)
    }
}
