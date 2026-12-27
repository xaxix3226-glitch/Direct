package com.director.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.director.app.ui.theme.DirectorColors
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun VideoTrimmerDialog(
    session: TrimmerSession,
    onSaveTrim: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val neededLength = session.planAsset.durationSec
    val maxStart = (session.videoDurationSec - neededLength).coerceAtLeast(0.0).toFloat()
    var trimStart by remember(session) {
        mutableFloatStateOf(session.initialTrimStartSec.toFloat().coerceIn(0f, maxStart))
    }

    val exoPlayer = remember(session.videoFile.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(session.videoFile)))
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(trimStart, exoPlayer) {
        val startMs = (trimStart * 1000f).toLong()
        val endMs = ((trimStart + neededLength) * 1000.0).toLong()
        exoPlayer.seekTo(startMs)
        while (true) {
            delay(80)
            if (exoPlayer.currentPosition >= endMs || exoPlayer.currentPosition < startMs) {
                exoPlayer.seekTo(startMs)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = DirectorColors.Surface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, DirectorColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Trim ${session.planAsset.description}",
                    color = DirectorColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Locked window: %.2fs · Total clip: %.2fs",
                        neededLength,
                        session.videoDurationSec
                    ),
                    color = DirectorColors.TextSecondary,
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = DirectorColors.Background,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exoPlayer
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = String.format(
                        Locale.US,
                        "Selected: %.2fs – %.2fs",
                        trimStart,
                        trimStart + neededLength
                    ),
                    color = DirectorColors.AccentVioletLight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )

                Slider(
                    value = trimStart,
                    onValueChange = { trimStart = it },
                    valueRange = 0f..maxStart.coerceAtLeast(0.001f),
                    enabled = maxStart > 0f,
                    colors = SliderDefaults.colors(
                        thumbColor = DirectorColors.AccentVioletLight,
                        activeTrackColor = DirectorColors.AccentViolet,
                        inactiveTrackColor = DirectorColors.SurfaceElevated
                    )
                )

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = "Cancel",
                            color = DirectorColors.TextSecondary
                        )
                    }
                    GradientPrimaryButton(
                        text = "Save trim",
                        onClick = { onSaveTrim(trimStart.toDouble()) }
                    )
                }
            }
        }
    }
}
