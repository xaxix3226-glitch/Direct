package com.director.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.director.app.model.LibraryAsset
import com.director.app.model.ParsedAssPlan
import com.director.app.model.PlanCheckReport
import com.director.app.model.PlanIssueSeverity
import com.director.app.render.RenderPhase
import com.director.app.render.RenderStatus
import com.director.app.ui.theme.DirectorColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewVideoScreen(
    videoUri: Uri?,
    videoName: String?,
    planName: String?,
    parsedPlan: ParsedAssPlan?,
    planCheckReport: PlanCheckReport? = null,
    libraryMap: Map<String, LibraryAsset>,
    renderStatus: RenderStatus,
    scheduledNotice: String?,
    errorMessage: String?,
    onBackClick: () -> Unit,
    onPickVideoClick: () -> Unit,
    onPickPlanClick: () -> Unit,
    onOpenAssetsClick: () -> Unit,
    onRunNowClick: () -> Unit,
    onSchedulePicked: (Long, String) -> Unit,
    onCancelRenderClick: () -> Unit,
    onReviewFinishedClick: () -> Unit
) {
    val context = LocalContext.current
    val hasPlanErrors = planCheckReport?.hasErrors == true
    val isReadyToRender = videoUri != null && parsedPlan != null && !hasPlanErrors
    val isRendering = renderStatus.phase == RenderPhase.RUNNING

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
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = DirectorColors.TextPrimary
                            )
                        }
                    },
                    title = {
                        Text(
                            text = if (isRendering) "Rendering" else "New video",
                            color = DirectorColors.TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        )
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                NineSixteenVideoPickerBox(
                    videoUri = videoUri,
                    videoName = videoName,
                    isRendering = isRendering,
                    onPickVideoClick = onPickVideoClick
                )

                Spacer(modifier = Modifier.height(18.dp))

                if (isRendering) {
                    // PDF Screen 5 Rendering state
                    val pct = (renderStatus.progress * 100).toInt()
                    Text(
                        text = "$pct%",
                        color = DirectorColors.TextPrimary,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { renderStatus.progress.coerceIn(0f, 1f) },
                        color = DirectorColors.AccentViolet,
                        trackColor = DirectorColors.SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Rendering video on device...",
                        color = DirectorColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = onCancelRenderClick,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Cancel",
                            color = DirectorColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    // PDF Screen 2 Plan row
                    Surface(
                        color = DirectorColors.Surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (planName != null) DirectorColors.AccentViolet.copy(alpha = 0.5f) else DirectorColors.Hairline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onPickPlanClick)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Plan",
                                    color = DirectorColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                if (parsedPlan != null) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val zoomPart = if (parsedPlan.zoomEffects.isNotEmpty()) " · ${parsedPlan.zoomEffects.size} zoom" else ""
                                    val flashPart = if (parsedPlan.flashEffects.isNotEmpty()) " · ${parsedPlan.flashEffects.size} flash" else ""
                                    val sfxPart = if (parsedPlan.sfxEvents.isNotEmpty()) " · ${parsedPlan.sfxEvents.size} sfx" else ""
                                    Text(
                                        text = "${parsedPlan.assets.size} assets · ${parsedPlan.dialogueCount} captions · ${parsedPlan.cropKeyframes.size} crop$zoomPart$flashPart$sfxPart",
                                        color = DirectorColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = planName ?: "Choose .ass",
                                    color = if (planName != null) DirectorColors.AccentVioletLight else DirectorColors.TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = DirectorColors.AccentVioletLight,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (parsedPlan != null && (parsedPlan.assets.isNotEmpty() || parsedPlan.sfxEvents.isNotEmpty())) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val uniqueSfxIds = parsedPlan.sfxEvents.map { it.id }.distinct()
                        val totalRequired = parsedPlan.assets.size + uniqueSfxIds.size
                        val addedCount = parsedPlan.assets.count { libraryMap.containsKey(it.id) } +
                            uniqueSfxIds.count { libraryMap.containsKey(it) }
                        Surface(
                            color = DirectorColors.Surface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, DirectorColors.Hairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenAssetsClick)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Column {
                                    Text(
                                        text = "Assets",
                                        color = DirectorColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "$addedCount of $totalRequired added",
                                        color = DirectorColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Manage",
                                        color = DirectorColors.AccentVioletLight,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        tint = DirectorColors.AccentVioletLight,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (planCheckReport != null && planCheckReport.issues.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PlanCheckBox(
                            report = planCheckReport,
                            onCopyClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Plan Check", planCheckReport.formatForCopy())
                                )
                            }
                        )
                    }

                    if (errorMessage != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = errorMessage,
                            color = DirectorColors.Destructive,
                            fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (scheduledNotice != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = scheduledNotice,
                            color = DirectorColors.WaveformMint,
                            fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (renderStatus.phase == RenderPhase.SUCCEEDED) {
                        Spacer(modifier = Modifier.height(14.dp))
                        GradientPrimaryButton(
                            text = "Ready to review · Open Finished",
                            enabled = true,
                            onClick = onReviewFinishedClick,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Side-by-side Schedule (left) and Run now (right) matching PDF Screen 2
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                openDateTimePicker(context) { triggerMillis, formatted ->
                                    onSchedulePicked(triggerMillis, formatted)
                                }
                            },
                            enabled = isReadyToRender,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, DirectorColors.Hairline),
                            contentPadding = PaddingValues(vertical = 15.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = if (isReadyToRender) DirectorColors.TextSecondary else DirectorColors.TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Schedule",
                                color = if (isReadyToRender) DirectorColors.TextPrimary else DirectorColors.TextMuted,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        GradientPrimaryButton(
                            text = "Run now",
                            enabled = isReadyToRender,
                            onClick = onRunNowClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (renderStatus.phase == RenderPhase.FAILED && renderStatus.fullLog.isNotBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    FailureLogBox(
                        log = renderStatus.fullLog,
                        onCopyClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("FFmpeg Log", renderStatus.fullLog))
                        }
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
internal fun GradientPrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgBrush = if (enabled) {
        DirectorColors.PrimaryCtaGradient
    } else {
        Brush.horizontalGradient(listOf(DirectorColors.SurfaceElevated, DirectorColors.SurfaceElevated))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgBrush)
            .alpha(if (enabled) 1f else 0.7f)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Text(
            text = text,
            color = if (enabled) DirectorColors.OnAccentBlue else DirectorColors.TextMuted,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NineSixteenVideoPickerBox(
    videoUri: Uri?,
    videoName: String?,
    isRendering: Boolean,
    onPickVideoClick: () -> Unit
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }

    val exoPlayer = remember(videoUri) {
        if (videoUri == null) null
        else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(videoUri))
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer?.addListener(listener)
        onDispose {
            exoPlayer?.removeListener(listener)
            exoPlayer?.release()
        }
    }

    val stageBrush = remember {
        Brush.radialGradient(
            colors = listOf(Color(0xFF2B2A48), Color(0xFF16142A), Color(0xFF0D0B18))
        )
    }

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth(0.74f)
            .aspectRatio(9f / 16f)
            .clickable(enabled = !isRendering) {
                if (videoUri == null) {
                    onPickVideoClick()
                } else {
                    val player = exoPlayer ?: return@clickable
                    if (player.isPlaying) player.pause() else player.play()
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(stageBrush)
        ) {
            if (exoPlayer != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            player = exoPlayer
                        }
                    },
                    update = { view ->
                        view.player = exoPlayer
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Surface(
                    color = DirectorColors.Background.copy(alpha = 0.62f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .size(56.dp)
                        .align(Alignment.Center)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = DirectorColors.TextPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                if (!isRendering) {
                    Surface(
                        color = DirectorColors.Background.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(16.dp)
                            .clickable(onClick = onPickVideoClick)
                    ) {
                        Text(
                            text = videoName ?: "Change clip",
                            color = DirectorColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "Pick clip",
                            tint = DirectorColors.TextPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Tap to pick clip",
                        color = DirectorColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "9:16 video preview",
                        color = DirectorColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun FailureLogBox(
    log: String,
    onCopyClick: () -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, DirectorColors.Destructive.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Render failed · FFmpeg log",
                    color = DirectorColors.Destructive,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedButton(
                    onClick = onCopyClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        tint = DirectorColors.TextPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Copy",
                        color = DirectorColors.TextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = log,
                color = DirectorColors.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun PlanCheckBox(
    report: PlanCheckReport,
    onCopyClick: () -> Unit
) {
    val borderColor = if (report.hasErrors) {
        DirectorColors.Destructive.copy(alpha = 0.6f)
    } else {
        DirectorColors.AccentViolet.copy(alpha = 0.45f)
    }
    val headingText = buildString {
        if (report.errors.isNotEmpty()) {
            append("${report.errors.size} error${if (report.errors.size == 1) "" else "s"}")
        }
        if (report.errors.isNotEmpty() && report.warnings.isNotEmpty()) {
            append(" · ")
        }
        if (report.warnings.isNotEmpty()) {
            append("${report.warnings.size} warning${if (report.warnings.size == 1) "" else "s"}")
        }
    }
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Plan check · $headingText",
                    color = if (report.hasErrors) DirectorColors.Destructive else DirectorColors.AccentVioletLight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedButton(
                    onClick = onCopyClick,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        tint = DirectorColors.TextPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Copy",
                        color = DirectorColors.TextPrimary,
                        fontSize = 12.sp
                    )
                }
            }
            report.issues.forEach { issue ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val lineLabel = if (issue.lineNumber > 0) "Line ${issue.lineNumber}" else "Plan"
                    val isErr = issue.severity == PlanIssueSeverity.ERROR
                    Text(
                        text = "$lineLabel · ${issue.message}",
                        color = if (isErr) DirectorColors.Destructive else DirectorColors.TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    if (issue.rawLine.isNotBlank()) {
                        Text(
                            text = issue.rawLine,
                            color = DirectorColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

private fun openDateTimePicker(
    context: Context,
    onPicked: (Long, String) -> Unit
) {
    val now = Calendar.getInstance()
    DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            TimePickerDialog(
                context,
                { _, hourOfDay, minute ->
                    val target = Calendar.getInstance().apply {
                        set(Calendar.YEAR, year)
                        set(Calendar.MONTH, month)
                        set(Calendar.DAY_OF_MONTH, dayOfMonth)
                        set(Calendar.HOUR_OF_DAY, hourOfDay)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val formatted = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(target.time)
                    onPicked(target.timeInMillis, formatted)
                },
                now.get(Calendar.HOUR_OF_DAY),
                now.get(Calendar.MINUTE),
                true
            ).show()
        },
        now.get(Calendar.YEAR),
        now.get(Calendar.MONTH),
        now.get(Calendar.DAY_OF_MONTH)
    ).show()
}
