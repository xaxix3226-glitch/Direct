package com.director.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.director.app.model.DirectorProject
import com.director.app.model.ProjectReviewState
import com.director.app.ui.theme.DirectorColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    projects: List<DirectorProject>,
    isLoading: Boolean,
    onCutClick: () -> Unit,
    onModelsClick: () -> Unit,
    onNewVideoClick: () -> Unit,
    onProjectClick: (DirectorProject) -> Unit,
    onDeleteClick: (DirectorProject) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DirectorColors.BackdropGradient)
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Director",
                            color = DirectorColors.TextPrimary,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = onModelsClick,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                tint = DirectorColors.TextPrimary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Asymmetric Bento grid matching PDF screen 1 (Quick card hidden per Prompt 23)
                item(key = "bento_actions") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(206.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(DirectorColors.NewVideoTileGradient)
                                .clickable(onClick = onNewVideoClick)
                                .padding(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier
                                    .size(32.dp)
                                    .align(Alignment.TopStart)
                            )
                            Text(
                                text = "New\nvideo",
                                color = Color.White,
                                fontSize = 24.sp,
                                lineHeight = 27.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomStart)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(178.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(DirectorColors.CutTileGradient)
                                .border(1.dp, DirectorColors.CutTileBorder, RoundedCornerShape(28.dp))
                                .clickable(onClick = onCutClick)
                                .padding(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCut,
                                contentDescription = null,
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier
                                    .size(28.dp)
                                    .align(Alignment.TopStart)
                            )
                            Text(
                                text = "Cut",
                                color = DirectorColors.TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.BottomStart)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }

                item(key = "recent_header") {
                    Text(
                        text = "Recent",
                        color = DirectorColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                when {
                    isLoading -> {
                        item(key = "loading") {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp)
                            ) {
                                CircularProgressIndicator(color = DirectorColors.AccentViolet)
                            }
                        }
                    }

                    projects.isEmpty() -> {
                        item(key = "empty") {
                            Surface(
                                color = DirectorColors.Surface.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, DirectorColors.Hairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "No saved projects yet. Tap New video to import a clip and a .ass plan file.",
                                    color = DirectorColors.TextSecondary,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 24.dp)
                                )
                            }
                        }
                    }

                    else -> {
                        items(
                            items = projects,
                            key = { it.id }
                        ) { project ->
                            ProjectRowCard(
                                project = project,
                                onClick = { onProjectClick(project) },
                                onDeleteClick = { onDeleteClick(project) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectRowCard(
    project: DirectorProject,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val isReadyToReview = project.reviewState == ProjectReviewState.READY_TO_REVIEW
    val isExported = project.reviewState == ProjectReviewState.EXPORTED
    val statusText = when {
        isReadyToReview -> "Ready to review"
        isExported -> "Exported"
        else -> "Draft"
    }
    val statusColor = when {
        isReadyToReview -> DirectorColors.AccentVioletLight
        isExported -> DirectorColors.AccentVioletLight.copy(alpha = 0.85f)
        else -> DirectorColors.TextSecondary
    }

    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (isReadyToReview) {
                DirectorColors.AccentViolet.copy(alpha = 0.55f)
            } else {
                DirectorColors.Hairline
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    color = DirectorColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${formatFileSize(project.videoSizeBytes)} · ${formatDate(project.createdAtMillis)}",
                    color = DirectorColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete project",
                    tint = DirectorColors.TextMuted,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

internal fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

internal fun formatDate(millis: Long): String {
    val formatter = SimpleDateFormat("MMM d, yyyy", Locale.US)
    return formatter.format(Date(millis))
}
