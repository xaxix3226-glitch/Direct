package com.director.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.director.app.model.AssetType
import com.director.app.render.RenderForegroundService
import com.director.app.ui.AppScreen
import com.director.app.ui.AssetsScreen
import com.director.app.ui.CutScreen
import com.director.app.ui.DirectorViewModel
import com.director.app.ui.FinishedScreen
import com.director.app.ui.HomeScreen
import com.director.app.ui.ModelsScreen
import com.director.app.ui.NewVideoScreen
import com.director.app.ui.ProjectDetailScreen
import com.director.app.ui.VideoTrimmerDialog
import com.director.app.ui.theme.DirectorColors
import com.director.app.ui.theme.DirectorTheme
import java.io.File

class MainActivity : ComponentActivity() {
    private var initialReviewProjectId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initialReviewProjectId = intent?.getStringExtra(RenderForegroundService.EXTRA_REVIEW_PROJECT_ID)
        enableEdgeToEdge()
        setContent {
            DirectorTheme {
                val context = LocalContext.current
                val viewModel: DirectorViewModel = viewModel()
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                LaunchedEffect(initialReviewProjectId) {
                    val targetId = initialReviewProjectId
                    if (!targetId.isNullOrBlank()) {
                        initialReviewProjectId = null
                        viewModel.openFinishedById(targetId)
                    }
                }

                val cutVideoPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::startCutWithUri
                )

                val mainVideoPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onMainVideoPicked
                )

                val planPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onPlanPicked
                )

                val assetPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onAssetFilePicked
                )

                val modelImportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onWhisperModelFilePicked
                )

                val fontImportPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onCustomFontPicked
                )

                val fixPlanPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onFixPlanPicked
                )

                val replaceItemPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                    onResult = viewModel::onFinishedReplaceFilePicked
                )

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { viewModel.runNow() }
                )

                when (state.screen) {
                    AppScreen.HOME -> {
                        HomeScreen(
                            projects = state.projects,
                            isLoading = state.isLoading,
                            onCutClick = { cutVideoPicker.launch(arrayOf("video/*")) },
                            onModelsClick = viewModel::openModelsScreen,
                            onNewVideoClick = viewModel::openNewVideoScreen,
                            onProjectClick = viewModel::openProjectFromHome,
                            onDeleteClick = viewModel::requestDelete
                        )
                    }

                    AppScreen.CUT -> {
                        val cutSession = state.cutSession
                        if (cutSession != null) {
                            CutScreen(
                                sourceUri = cutSession.sourceUri,
                                videoTitle = cutSession.videoTitle,
                                segments = cutSession.segments,
                                selectedSegmentId = cutSession.selectedSegmentId,
                                waveformPeaks = cutSession.waveformPeaks,
                                canUndo = cutSession.undoStack.isNotEmpty(),
                                isExporting = cutSession.isExporting,
                                exportProgress = cutSession.exportProgress,
                                exportedCutFile = cutSession.exportedCutFile,
                                exportStatusMessage = cutSession.exportStatusMessage,
                                exportError = cutSession.exportError,
                                onSplitAtTimelineSec = viewModel::splitCutAtTimeline,
                                onDeleteSelected = viewModel::deleteSelectedCutSegment,
                                onSelectSegment = viewModel::selectCutSegment,
                                onUndo = viewModel::undoCut,
                                onExportClick = viewModel::exportCutVideo,
                                onCancelExport = viewModel::cancelCutExport,
                                onUseInNewVideo = viewModel::useCutInNewVideo,
                                onDiscardAndExit = viewModel::discardCutAndExit
                            )
                        }
                    }

                    AppScreen.NEW_VIDEO -> {
                        NewVideoScreen(
                            videoUri = state.draftVideoUri,
                            videoName = state.draftVideoName,
                            planName = state.draftPlanName,
                            parsedPlan = state.draftParsedPlan,
                            planCheckReport = state.draftPlanCheckReport,
                            libraryMap = state.libraryMap,
                            renderStatus = state.renderStatus,
                            scheduledNotice = state.scheduledNotice,
                            errorMessage = state.draftError,
                            onBackClick = viewModel::navigateHome,
                            onPickVideoClick = { mainVideoPicker.launch(arrayOf("video/*")) },
                            onPickPlanClick = { planPicker.launch(arrayOf("*/*")) },
                            onOpenAssetsClick = viewModel::openAssetsScreen,
                            onRunNowClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.runNow()
                                }
                            },
                            onSchedulePicked = viewModel::scheduleRender,
                            onCancelRenderClick = viewModel::cancelRender,
                            onReviewFinishedClick = {
                                val projId = state.renderStatus.projectId ?: state.draftProjectId
                                if (projId != null) {
                                    viewModel.openFinishedById(projId)
                                }
                            }
                        )
                    }

                    AppScreen.ASSETS -> {
                        AssetsScreen(
                            assets = state.draftParsedPlan?.assets.orEmpty(),
                            sfxEvents = state.draftParsedPlan?.sfxEvents.orEmpty(),
                            libraryMap = state.libraryMap,
                            assetTrims = state.draftAssetTrims,
                            missingAssetsWarning = state.missingAssetsWarning,
                            errorDialogMessage = state.assetErrorDialogMessage,
                            onBackClick = viewModel::backFromAssetsToNewVideo,
                            onAddOrReplaceClick = { planAsset ->
                                viewModel.prepareAssetPick(planAsset)
                                val mime = when (planAsset.type) {
                                    AssetType.VIDEO -> "video/*"
                                    AssetType.AUDIO -> "audio/*"
                                    AssetType.IMAGE -> "image/*"
                                }
                                assetPicker.launch(arrayOf(mime))
                            },
                            onTrimVideoClick = viewModel::openTrimmerForExistingVideo,
                            onContinueClick = viewModel::onAssetsContinueClick,
                            onDismissMissingWarning = viewModel::dismissMissingAssetsWarning,
                            onConfirmContinueMissing = viewModel::confirmContinueWithMissingAssets,
                            onDismissErrorDialog = viewModel::dismissAssetErrorDialog
                        )
                    }

                    AppScreen.FINISHED -> {
                        val project = state.finishedProject
                        val relPath = project?.exportedVideoRelativePath
                        val renderedFile = relPath?.let { viewModel.resolveProjectFile(it) } ?: File("")
                        if (project != null) {
                            FinishedScreen(
                                project = project,
                                renderedFile = renderedFile,
                                editableItems = state.finishedEditableItems,
                                cropKeyframes = state.finishedCropKeyframes,
                                captionLines = state.finishedCaptionLines,
                                pendingFixDiff = state.finishedPendingFixDiff,
                                canUndo = state.finishedUndoStack.isNotEmpty(),
                                hasPendingPlanChanges = state.finishedHasPendingChanges,
                                renderStatus = state.renderStatus,
                                gallerySaveStatus = state.gallerySaveStatus,
                                hasAssetBackup = viewModel::hasOriginalAssetBackup,
                                onBackClick = viewModel::navigateHome,
                                onUndoClick = viewModel::undoFinishedPlanEdit,
                                onCommitItemTiming = viewModel::commitFinishedItemTiming,
                                onCommitItemPosition = viewModel::commitFinishedItemPosition,
                                onCommitItemOpacity = viewModel::commitFinishedItemOpacity,
                                onCommitItemAnimation = viewModel::commitFinishedItemAnimation,
                                onCommitCropKeyframe = viewModel::commitFinishedCropKeyframe,
                                onCommitCaptionEdit = viewModel::commitFinishedCaptionEdit,
                                onRequestReplaceItem = { item ->
                                    viewModel.prepareReplaceFinishedItem(item)
                                    replaceItemPicker.launch(arrayOf("image/*", "video/*"))
                                },
                                onRestoreItemOriginal = viewModel::restoreFinishedItemOriginal,
                                onDeleteItem = viewModel::deleteFinishedItem,
                                onPickFixPlanClick = { fixPlanPicker.launch(arrayOf("*/*")) },
                                onConfirmApplyFixPlan = viewModel::confirmApplyFixPlan,
                                onDismissFixPlanDiff = viewModel::dismissFixPlanDiff,
                                onRenderAgainClick = viewModel::renderFinishedAgain,
                                onCancelRenderClick = viewModel::cancelRender,
                                onApproveAndExportClick = viewModel::approveAndExportFinished
                            )
                        }
                    }

                    AppScreen.MODELS -> {
                        ModelsScreen(
                            modelStatuses = state.modelStatuses,
                            selectedModelId = state.selectedModelId,
                            importedFonts = state.importedFonts,
                            fontImportNotice = state.fontImportNotice,
                            onBackClick = viewModel::navigateHome,
                            onSelectDefault = viewModel::selectWhisperModel,
                            onDownloadOrResume = viewModel::downloadOrResumeWhisperModel,
                            onPause = viewModel::pauseWhisperModelDownload,
                            onImportClick = { spec ->
                                viewModel.prepareWhisperModelImport(spec)
                                modelImportPicker.launch(arrayOf("*/*"))
                            },
                            onDeleteClick = viewModel::deleteWhisperModel,
                            onImportFontClick = { fontImportPicker.launch(arrayOf("*/*")) }
                        )
                    }

                    AppScreen.PROJECT_DETAIL -> {
                        val project = state.selectedProject
                        if (project != null) {
                            ProjectDetailScreen(
                                project = project,
                                planPreview = state.selectedPlanPreview,
                                exportedVideoFile = project.exportedVideoRelativePath?.let {
                                    viewModel.resolveProjectFile(it)
                                },
                                onBackClick = viewModel::navigateHome,
                                onDeleteClick = { viewModel.requestDelete(project) }
                            )
                        }
                    }
                }

                val trimmerSession = state.trimmerSession
                if (trimmerSession != null) {
                    VideoTrimmerDialog(
                        session = trimmerSession,
                        onSaveTrim = { trimStart ->
                            viewModel.saveTrimStart(trimmerSession.planAsset.id, trimStart)
                        },
                        onDismiss = viewModel::dismissTrimmer
                    )
                }

                val pendingDelete = state.pendingDeleteProject
                if (pendingDelete != null) {
                    AlertDialog(
                        onDismissRequest = viewModel::dismissDelete,
                        containerColor = DirectorColors.Surface,
                        titleContentColor = DirectorColors.TextPrimary,
                        textContentColor = DirectorColors.TextSecondary,
                        title = { Text("Delete project?") },
                        text = {
                            Text("This removes \"${pendingDelete.title}\" and its copied files from Director storage.")
                        },
                        confirmButton = {
                            TextButton(onClick = viewModel::confirmDelete) {
                                Text(
                                    text = "Delete",
                                    color = DirectorColors.Destructive
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = viewModel::dismissDelete) {
                                Text(
                                    text = "Cancel",
                                    color = DirectorColors.TextSecondary
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        initialReviewProjectId = intent.getStringExtra(RenderForegroundService.EXTRA_REVIEW_PROJECT_ID)
    }
}
