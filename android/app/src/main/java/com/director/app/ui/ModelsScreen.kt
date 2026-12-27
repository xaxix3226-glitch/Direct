package com.director.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.director.app.model.WhisperModelCatalog
import com.director.app.model.WhisperModelSpec
import com.director.app.model.WhisperModelState
import com.director.app.model.WhisperModelStatus
import com.director.app.ui.theme.DirectorColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    modelStatuses: Map<String, WhisperModelStatus>,
    selectedModelId: String,
    importedFonts: List<String>,
    fontImportNotice: String?,
    onBackClick: () -> Unit,
    onSelectDefault: (WhisperModelSpec) -> Unit,
    onDownloadOrResume: (WhisperModelSpec) -> Unit,
    onPause: (WhisperModelSpec) -> Unit,
    onImportClick: (WhisperModelSpec) -> Unit,
    onDeleteClick: (WhisperModelSpec) -> Unit,
    onImportFontClick: () -> Unit
) {
    var section by remember { mutableStateOf("root") }
    var qualityIdx by remember { mutableIntStateOf(1) }
    var fpsIdx by remember { mutableIntStateOf(1) }
    var bitrateIdx by remember { mutableIntStateOf(1) }
    var notificationsOn by remember { mutableStateOf(true) }

    val qualities = listOf("720p", "1080p", "4K")
    val fpsOptions = listOf("24", "30", "60")
    val bitrateOptions = listOf("6 Mbps", "8 Mbps", "12 Mbps", "16 Mbps")

    val screenTitle = when (section) {
        "models" -> "Transcription model"
        "fonts" -> "Fonts"
        else -> "Settings"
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
                                if (section == "root") onBackClick() else section = "root"
                            }
                        ) {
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
                            text = screenTitle,
                            color = DirectorColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (section) {
                    "root" -> {
                        item(key = "export_quality") {
                            SettingsNavRow("Export quality", qualities[qualityIdx]) {
                                qualityIdx = (qualityIdx + 1) % qualities.size
                            }
                        }
                        item(key = "frame_rate") {
                            SettingsNavRow("Frame rate", fpsOptions[fpsIdx]) {
                                fpsIdx = (fpsIdx + 1) % fpsOptions.size
                            }
                        }
                        item(key = "bitrate") {
                            SettingsNavRow("Bitrate", bitrateOptions[bitrateIdx]) {
                                bitrateIdx = (bitrateIdx + 1) % bitrateOptions.size
                            }
                        }
                        item(key = "transcription_model") {
                            SettingsNavRow("Transcription model", selectedModelId) {
                                section = "models"
                            }
                        }
                        item(key = "fonts") {
                            SettingsNavRow(
                                "Fonts",
                                if (importedFonts.isNotEmpty()) "${importedFonts.size} custom" else "Import"
                            ) {
                                section = "fonts"
                            }
                        }
                        item(key = "notifications") {
                            SettingsNavRow("Notifications", if (notificationsOn) "On" else "Off") {
                                notificationsOn = !notificationsOn
                            }
                        }
                    }

                    "models" -> {
                        items(WhisperModelCatalog.models, key = { it.id }) { spec ->
                            val status = modelStatuses[spec.id] ?: WhisperModelStatus(spec = spec)
                            val isSelected = spec.id == selectedModelId
                            WhisperModelCard(
                                status = status,
                                isSelected = isSelected,
                                onSelectDefault = { onSelectDefault(spec) },
                                onDownloadOrResume = { onDownloadOrResume(spec) },
                                onPause = { onPause(spec) },
                                onImportClick = { onImportClick(spec) },
                                onDeleteClick = { onDeleteClick(spec) }
                            )
                        }
                    }

                    "fonts" -> {
                        item(key = "custom_font_import") {
                            Surface(
                                color = DirectorColors.Surface,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, DirectorColors.Hairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "Custom fonts",
                                        color = DirectorColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "18 Google Fonts bundled. Import .ttf or .otf files to use them in .ass plans.",
                                        color = DirectorColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                    if (importedFonts.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Imported: ${importedFonts.joinToString(", ")}",
                                            color = DirectorColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (!fontImportNotice.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = fontImportNotice,
                                            color = DirectorColors.AccentVioletLight,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    GradientPrimaryButton(
                                        text = "Import font (.ttf / .otf)",
                                        onClick = onImportFontClick,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, DirectorColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)
        ) {
            Text(
                text = label,
                color = DirectorColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = value,
                    color = DirectorColors.AccentVioletLight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = DirectorColors.AccentVioletLight.copy(alpha = 0.8f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun WhisperModelCard(
    status: WhisperModelStatus,
    isSelected: Boolean,
    onSelectDefault: () -> Unit,
    onDownloadOrResume: () -> Unit,
    onPause: () -> Unit,
    onImportClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val spec = status.spec
    val borderColor = when {
        status.state == WhisperModelState.READY && isSelected -> DirectorColors.AccentBlue.copy(alpha = 0.6f)
        isSelected -> DirectorColors.AccentBlue.copy(alpha = 0.35f)
        else -> DirectorColors.Hairline
    }

    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        color = DirectorColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val defaultTag = if (isSelected) " · Selected" else if (spec.isDefault) " · Default" else ""
                    Text(
                        text = "${spec.approxSizeLabel}$defaultTag · ${spec.description}",
                        color = DirectorColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }

                if (status.state == WhisperModelState.READY || status.state == WhisperModelState.PAUSED) {
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete model",
                            tint = DirectorColors.TextSecondary
                        )
                    }
                }
            }

            if (status.state == WhisperModelState.READY) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircleOutline,
                        contentDescription = null,
                        tint = DirectorColors.SuccessCool,
                        modifier = Modifier.size(16.dp)
                    )
                    val origin = if (status.isImported) "Imported" else "Downloaded"
                    Text(
                        text = "$origin · Verified (${formatFileSize(status.downloadedBytes)})",
                        color = DirectorColors.SuccessCool,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (status.state == WhisperModelState.DOWNLOADING ||
                status.state == WhisperModelState.PAUSED ||
                status.state == WhisperModelState.VERIFYING
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                val pct = (status.progress * 100).toInt()
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = when (status.state) {
                            WhisperModelState.VERIFYING -> "Checking file integrity..."
                            WhisperModelState.PAUSED -> "Paused · ${formatFileSize(status.downloadedBytes)} / ${formatFileSize(status.totalBytes)}"
                            else -> "${formatFileSize(status.downloadedBytes)} / ${formatFileSize(status.totalBytes)}"
                        },
                        color = DirectorColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = String.format(Locale.US, "%d%%", pct),
                        color = DirectorColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { status.progress },
                    color = DirectorColors.AccentBlue,
                    trackColor = DirectorColors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            if (status.state == WhisperModelState.ERROR && !status.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = status.errorMessage,
                    color = DirectorColors.Destructive,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                when (status.state) {
                    WhisperModelState.NOT_DOWNLOADED,
                    WhisperModelState.ERROR -> {
                        Button(
                            onClick = onDownloadOrResume,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DirectorColors.AccentBlue,
                                contentColor = DirectorColors.OnAccentBlue
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (status.downloadedBytes > 0L) "Resume" else "Download",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    WhisperModelState.PAUSED -> {
                        Button(
                            onClick = onDownloadOrResume,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DirectorColors.AccentBlue,
                                contentColor = DirectorColors.OnAccentBlue
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "Resume",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    WhisperModelState.DOWNLOADING -> {
                        OutlinedButton(
                            onClick = onPause,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DirectorColors.Hairline),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Pause,
                                contentDescription = null,
                                tint = DirectorColors.TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Pause",
                                color = DirectorColors.TextPrimary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    WhisperModelState.VERIFYING -> Unit

                    WhisperModelState.READY -> {
                        if (!isSelected) {
                            Button(
                                onClick = onSelectDefault,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DirectorColors.AccentBlue,
                                    contentColor = DirectorColors.OnAccentBlue
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Use model",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (status.state != WhisperModelState.DOWNLOADING && status.state != WhisperModelState.VERIFYING) {
                    OutlinedButton(
                        onClick = onImportClick,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = DirectorColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (status.state == WhisperModelState.READY) "Replace file" else "Import file",
                            color = DirectorColors.TextPrimary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
