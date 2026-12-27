package com.director.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.director.app.model.AssetPlacement
import com.director.app.model.AssetType
import com.director.app.model.LibraryAsset
import com.director.app.model.PlanAsset
import com.director.app.model.SfxEvent
import com.director.app.ui.theme.DirectorColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetsScreen(
    assets: List<PlanAsset>,
    sfxEvents: List<SfxEvent>,
    libraryMap: Map<String, LibraryAsset>,
    assetTrims: Map<String, Double>,
    missingAssetsWarning: List<PlanAsset>?,
    errorDialogMessage: String?,
    onBackClick: () -> Unit,
    onAddOrReplaceClick: (PlanAsset) -> Unit,
    onTrimVideoClick: (PlanAsset) -> Unit,
    onContinueClick: () -> Unit,
    onDismissMissingWarning: () -> Unit,
    onConfirmContinueMissing: () -> Unit,
    onDismissErrorDialog: () -> Unit
) {
    val groupedSfx = remember(sfxEvents) { sfxEvents.groupBy { it.id } }
    val sfxPlanAssets = remember(groupedSfx) {
        groupedSfx.map { (id, events) ->
            PlanAsset(
                id = id,
                type = AssetType.AUDIO,
                description = id,
                startSec = events.minOf { it.timeSec },
                endSec = events.maxOf { it.timeSec },
                placement = AssetPlacement.Full
            )
        }
    }
    val combinedAssets = remember(assets, sfxPlanAssets) { assets + sfxPlanAssets }
    val addedCount = combinedAssets.count { libraryMap.containsKey(it.id) }

    val extraSounds = remember(libraryMap, groupedSfx) {
        libraryMap.values
            .filter { it.type == AssetType.AUDIO && it.id !in groupedSfx.keys }
            .sortedBy { it.id.lowercase() }
    }

    var showAddSoundDialog by remember { mutableStateOf(false) }
    var newSoundName by remember { mutableStateOf("") }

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
                            text = "Assets",
                            color = DirectorColors.TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        Text(
                            text = "$addedCount of ${combinedAssets.size} added",
                            color = DirectorColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 16.dp)
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DirectorColors.Background.copy(alpha = 0.92f))
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    GradientPrimaryButton(
                        text = "Continue",
                        enabled = true,
                        onClick = onContinueClick,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        ) { innerPadding ->
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                itemsIndexed(combinedAssets, key = { index, item -> "${item.type.name}_${item.id}_$index" }) { index, asset ->
                    val libraryMatch = libraryMap[asset.id]
                    val trimStart = assetTrims[asset.id] ?: 0.0
                    val sfxSummary = if (asset.type == AssetType.AUDIO) {
                        groupedSfx[asset.id]?.joinToString(", ") { ev ->
                            String.format(Locale.US, "%.1fs (%d%%)", ev.timeSec, (ev.volume * 100.0).roundToInt())
                        }
                    } else {
                        null
                    }
                    AssetRowCard(
                        number = index + 1,
                        asset = asset,
                        sfxSummary = sfxSummary,
                        libraryAsset = libraryMatch,
                        trimStartSec = trimStart,
                        onAddOrReplaceClick = { onAddOrReplaceClick(asset) },
                        onTrimClick = { onTrimVideoClick(asset) }
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = DirectorColors.Surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Sound library",
                                        color = DirectorColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Store audio files for ; sfx: cues",
                                        color = DirectorColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        newSoundName = ""
                                        showAddSoundDialog = true
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, DirectorColors.Hairline),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "Add sound",
                                        color = DirectorColors.AccentVioletLight,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            extraSounds.forEach { sound ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sound.id,
                                            color = DirectorColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = sound.originalFileName,
                                            color = DirectorColors.WaveformMint,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            onAddOrReplaceClick(
                                                PlanAsset(
                                                    id = sound.id,
                                                    type = AssetType.AUDIO,
                                                    description = sound.id,
                                                    startSec = 0.0,
                                                    endSec = 0.0,
                                                    placement = AssetPlacement.Full
                                                )
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "Replace",
                                            color = DirectorColors.TextPrimary,
                                            fontSize = 11.sp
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

    if (showAddSoundDialog) {
        AlertDialog(
            onDismissRequest = { showAddSoundDialog = false },
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            textContentColor = DirectorColors.TextSecondary,
            title = { Text("Add sound to library") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the sound id used in ; sfx: id|time|volume.",
                        fontSize = 12.sp,
                        color = DirectorColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = newSoundName,
                        onValueChange = { newSoundName = it },
                        singleLine = true,
                        placeholder = { Text("e.g. whoosh", color = DirectorColors.TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DirectorColors.AccentViolet,
                            unfocusedBorderColor = DirectorColors.Hairline,
                            focusedTextColor = DirectorColors.TextPrimary,
                            unfocusedTextColor = DirectorColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newSoundName.trim().isNotEmpty(),
                    onClick = {
                        val cleanedId = newSoundName.trim()
                        showAddSoundDialog = false
                        onAddOrReplaceClick(
                            PlanAsset(
                                id = cleanedId,
                                type = AssetType.AUDIO,
                                description = cleanedId,
                                startSec = 0.0,
                                endSec = 0.0,
                                placement = AssetPlacement.Full
                            )
                        )
                    }
                ) {
                    Text(
                        text = "Pick audio",
                        color = if (newSoundName.trim().isNotEmpty()) DirectorColors.AccentVioletLight else DirectorColors.TextMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSoundDialog = false }) {
                    Text("Cancel", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    if (missingAssetsWarning != null) {
        val namesList = missingAssetsWarning.joinToString("\n") {
            val tag = if (it.type == AssetType.AUDIO) "sound" else it.type.name.lowercase()
            "• ${it.description} ($tag · ${it.id})"
        }
        AlertDialog(
            onDismissRequest = onDismissMissingWarning,
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            textContentColor = DirectorColors.TextSecondary,
            title = { Text("Missing assets") },
            text = {
                Text("These assets are missing and will be skipped during rendering:\n\n$namesList")
            },
            confirmButton = {
                TextButton(onClick = onConfirmContinueMissing) {
                    Text(
                        text = "Continue anyway",
                        color = DirectorColors.AccentVioletLight,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMissingWarning) {
                    Text("Go back", color = DirectorColors.TextSecondary)
                }
            }
        )
    }

    if (errorDialogMessage != null) {
        AlertDialog(
            onDismissRequest = onDismissErrorDialog,
            containerColor = DirectorColors.Surface,
            titleContentColor = DirectorColors.TextPrimary,
            textContentColor = DirectorColors.TextSecondary,
            title = { Text("Asset error") },
            text = { Text(errorDialogMessage) },
            confirmButton = {
                TextButton(onClick = onDismissErrorDialog) {
                    Text("OK", color = DirectorColors.AccentVioletLight)
                }
            }
        )
    }
}

@Composable
private fun AssetRowCard(
    number: Int,
    asset: PlanAsset,
    sfxSummary: String?,
    libraryAsset: LibraryAsset?,
    trimStartSec: Double,
    onAddOrReplaceClick: () -> Unit,
    onTrimClick: () -> Unit
) {
    val typeIcon = when (asset.type) {
        AssetType.VIDEO -> Icons.Outlined.Movie
        AssetType.AUDIO -> Icons.Outlined.VolumeUp
        AssetType.IMAGE -> Icons.Outlined.Image
    }
    val typeLabel = when (asset.type) {
        AssetType.VIDEO -> "Video"
        AssetType.AUDIO -> "Sound"
        AssetType.IMAGE -> "Image"
    }
    val metaLine = if (asset.type == AssetType.AUDIO) {
        "$typeLabel · ${sfxSummary ?: String.format(Locale.US, "%.1fs", asset.startSec)}"
    } else {
        val placementLabel = when (val pl = asset.placement) {
            AssetPlacement.Full -> "full"
            is AssetPlacement.Box -> "${pl.x},${pl.y},${pl.width}"
        }
        val timeRange = String.format(Locale.US, "%.1f–%.1fs", asset.startSec, asset.endSec)
        val animPart = if (asset.animation.directiveName.isNotEmpty()) " · ${asset.animation.directiveName}" else ""
        "$typeLabel · $timeRange · $placementLabel$animPart"
    }

    Surface(
        color = DirectorColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (libraryAsset != null) DirectorColors.AccentViolet.copy(alpha = 0.4f) else DirectorColors.Hairline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text(
                text = "$number",
                color = DirectorColors.AccentVioletLight,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(18.dp)
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF2A2548), Color(0xFF19162D))
                        )
                    )
                    .border(1.dp, DirectorColors.Hairline, RoundedCornerShape(12.dp))
            ) {
                Icon(
                    imageVector = typeIcon,
                    contentDescription = null,
                    tint = DirectorColors.AccentVioletLight,
                    modifier = Modifier.size(19.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = asset.description,
                    color = DirectorColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = metaLine,
                    color = DirectorColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (libraryAsset != null) {
                    val trimInfo = if (asset.type == AssetType.VIDEO) {
                        String.format(
                            Locale.US,
                            " · trim %.1f–%.1fs",
                            trimStartSec,
                            trimStartSec + asset.durationSec
                        )
                    } else {
                        ""
                    }
                    Text(
                        text = "${libraryAsset.originalFileName}$trimInfo",
                        color = DirectorColors.WaveformMint,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (libraryAsset != null && asset.type == AssetType.VIDEO) {
                    OutlinedButton(
                        onClick = onTrimClick,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DirectorColors.Hairline),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Trim", color = DirectorColors.TextPrimary, fontSize = 11.sp)
                    }
                }

                if (libraryAsset != null) {
                    IconButton(
                        onClick = onAddOrReplaceClick,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "Replace asset",
                            tint = DirectorColors.AccentVioletLight,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    TextButton(onClick = onAddOrReplaceClick) {
                        Text(
                            text = "Add",
                            color = DirectorColors.AccentVioletLight,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
