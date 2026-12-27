package com.director.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.director.app.model.DirectorProject
import com.director.app.ui.theme.DirectorColors
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectDetailScreen(
    project: DirectorProject,
    planPreview: String,
    exportedVideoFile: File?,
    onBackClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val context = LocalContext.current
    val hasExport = exportedVideoFile != null && exportedVideoFile.exists()

    val exoPlayer = remember(exportedVideoFile?.absolutePath) {
        if (!hasExport || exportedVideoFile == null) null
        else ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(exportedVideoFile)))
            prepare()
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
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
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = DirectorColors.TextPrimary
                        )
                    }
                },
                title = {
                    Text(
                        text = project.title,
                        color = DirectorColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(onClick = onDeleteClick) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete project",
                            tint = DirectorColors.TextSecondary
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
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (exoPlayer != null) {
                Surface(
                    color = DirectorColors.Surface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .aspectRatio(9f / 16f)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = true
                                player = exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            Surface(
                color = DirectorColors.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DirectorColors.Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    DetailRow(label = "Video file", value = project.videoFileName)
                    DetailDivider()
                    DetailRow(label = "Video size", value = formatFileSize(project.videoSizeBytes))
                    DetailDivider()
                    DetailRow(label = "Plan file", value = project.planFileName)
                    DetailDivider()
                    DetailRow(
                        label = "Plan details",
                        value = "${formatFileSize(project.planSizeBytes)} · ${project.planAssets.size} assets · ${project.planEventCount} captions"
                    )
                    DetailDivider()
                    DetailRow(label = "Stored", value = formatDate(project.createdAtMillis))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Plan preview (.ass)",
                color = DirectorColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Surface(
                color = DirectorColors.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DirectorColors.Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = planPreview.ifBlank { "Empty .ass file" },
                    color = DirectorColors.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = DirectorColors.TextMuted,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = DirectorColors.TextPrimary,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun DetailDivider() {
    HorizontalDivider(
        color = DirectorColors.Hairline,
        thickness = 1.dp,
        modifier = Modifier.padding(vertical = 10.dp)
    )
}
