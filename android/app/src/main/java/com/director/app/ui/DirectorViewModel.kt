package com.director.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arthenica.ffmpegkit.FFmpegKit
import com.director.app.data.AssPlanParser
import com.director.app.data.AssetLibraryRepository
import com.director.app.data.GallerySaver
import com.director.app.data.ProjectRepository
import com.director.app.data.WaveformExtractor
import com.director.app.data.WhisperModelManager
import com.director.app.model.AssetAnimation
import com.director.app.model.AssetType
import com.director.app.model.CropKeyframe
import com.director.app.model.CropMode
import com.director.app.model.DirectorProject
import com.director.app.model.EditableCaptionLine
import com.director.app.model.EditablePlanItem
import com.director.app.model.FixPlanDiff
import com.director.app.model.LibraryAsset
import com.director.app.model.ParsedAssPlan
import com.director.app.model.PlanAsset
import com.director.app.model.PlanCheckReport
import com.director.app.model.ProjectReviewState
import com.director.app.model.WhisperModelCatalog
import com.director.app.model.WhisperModelSpec
import com.director.app.model.WhisperModelStatus
import com.director.app.render.CutSegment
import com.director.app.render.FfmpegCommandBuilder
import com.director.app.render.FfmpegCutExporter
import com.director.app.render.RenderForegroundService
import com.director.app.render.RenderPhase
import com.director.app.render.RenderScheduleWorker
import com.director.app.render.RenderStateHolder
import com.director.app.render.RenderStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class AppScreen {
    HOME,
    NEW_VIDEO,
    ASSETS,
    CUT,
    FINISHED,
    MODELS,
    PROJECT_DETAIL
}

data class TrimmerSession(
    val planAsset: PlanAsset,
    val libraryAsset: LibraryAsset,
    val videoFile: File,
    val videoDurationSec: Double,
    val initialTrimStartSec: Double
)

data class CutUndoSnapshot(
    val segments: List<CutSegment>,
    val selectedSegmentId: String?
)

data class CutSessionState(
    val sourceUri: Uri,
    val sourceCopiedFile: File,
    val videoTitle: String,
    val hasAudio: Boolean,
    val segments: List<CutSegment>,
    val selectedSegmentId: String?,
    val undoStack: List<CutUndoSnapshot> = emptyList(),
    val waveformPeaks: List<Float> = emptyList(),
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val activeSessionId: Long? = null,
    val exportedCutFile: File? = null,
    val exportStatusMessage: String? = null,
    val exportError: String? = null
)

data class DirectorUiState(
    val screen: AppScreen = AppScreen.HOME,
    val projects: List<DirectorProject> = emptyList(),
    val libraryMap: Map<String, LibraryAsset> = emptyMap(),
    val isLoading: Boolean = true,

    // New video draft state
    val draftProjectId: String? = null,
    val draftTitle: String = "",
    val draftVideoUri: Uri? = null,
    val draftVideoName: String? = null,
    val draftVideoDurationMillis: Long = 0L,
    val draftPlanUri: Uri? = null,
    val draftPlanName: String? = null,
    val draftPlanRawText: String = "",
    val draftParsedPlan: ParsedAssPlan? = null,
    val draftPlanCheckReport: PlanCheckReport? = null,
    val draftAssetTrims: Map<String, Double> = emptyMap(),
    val draftError: String? = null,
    val scheduledNotice: String? = null,

    // Assets flow state
    val activeAssetTarget: PlanAsset? = null,
    val trimmerSession: TrimmerSession? = null,
    val assetErrorDialogMessage: String? = null,
    val missingAssetsWarning: List<PlanAsset>? = null,

    // Cut screen state
    val cutSession: CutSessionState? = null,

    // Finished / Review editor state
    val finishedProject: DirectorProject? = null,
    val finishedPlanText: String = "",
    val finishedUndoStack: List<String> = emptyList(),
    val finishedEditableItems: List<EditablePlanItem> = emptyList(),
    val finishedCropKeyframes: List<CropKeyframe> = emptyList(),
    val finishedCaptionLines: List<EditableCaptionLine> = emptyList(),
    val finishedPendingFixDiff: FixPlanDiff? = null,
    val finishedReplaceTarget: EditablePlanItem? = null,
    val finishedHasPendingChanges: Boolean = false,
    val gallerySaveStatus: String? = null,

    // Custom fonts (no font grid)
    val importedFonts: List<String> = emptyList(),
    val fontImportNotice: String? = null,

    // Render state
    val renderStatus: RenderStatus = RenderStatus(),

    // Whisper models state
    val modelStatuses: Map<String, WhisperModelStatus> = emptyMap(),
    val selectedModelId: String = WhisperModelCatalog.defaultModelId,
    val activeModelImportTarget: WhisperModelSpec? = null,

    // Detail & delete state
    val selectedProject: DirectorProject? = null,
    val selectedPlanPreview: String = "",
    val pendingDeleteProject: DirectorProject? = null
)

class DirectorViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val projectRepo = ProjectRepository(appContext)
    private val libraryRepo = AssetLibraryRepository(appContext)
    private val whisperModelManager = WhisperModelManager(appContext)

    private val _uiState = MutableStateFlow(DirectorUiState())
    val uiState: StateFlow<DirectorUiState> = _uiState.asStateFlow()

    init {
        refreshAll()
        viewModelScope.launch {
            whisperModelManager.statuses.collect { statuses ->
                _uiState.update { it.copy(modelStatuses = statuses) }
            }
        }
        viewModelScope.launch {
            whisperModelManager.selectedModelId.collect { id ->
                _uiState.update { it.copy(selectedModelId = id) }
            }
        }
        viewModelScope.launch {
            RenderStateHolder.status.collect { status ->
                _uiState.update { it.copy(renderStatus = status) }
                if (status.phase == RenderPhase.SUCCEEDED) {
                    refreshAll()
                    val finishedProj = _uiState.value.finishedProject
                    val projId = status.projectId
                    if (_uiState.value.screen == AppScreen.NEW_VIDEO && projId != null) {
                        openFinishedById(projId)
                    } else if (finishedProj != null && finishedProj.id == projId) {
                        _uiState.update { it.copy(finishedHasPendingChanges = false) }
                    }
                }
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            val projects = projectRepo.loadProjects()
            val library = libraryRepo.loadLibraryMap()
            val fonts = FfmpegCommandBuilder.listImportedFonts(appContext)
            _uiState.update { state ->
                state.copy(
                    projects = projects,
                    libraryMap = library,
                    importedFonts = fonts,
                    isLoading = false
                )
            }
        }
    }

    fun onCustomFontPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                FfmpegCommandBuilder.importCustomFont(appContext, uri)
            }
            val fonts = FfmpegCommandBuilder.listImportedFonts(appContext)
            _uiState.update {
                it.copy(
                    importedFonts = fonts,
                    fontImportNotice = result.fold(
                        onSuccess = { name -> "Imported font: $name" },
                        onFailure = { err -> err.message ?: "Failed to import font." }
                    )
                )
            }
        }
    }

    fun openNewVideoScreen() {
        RenderStateHolder.reset()
        _uiState.update {
            it.copy(
                screen = AppScreen.NEW_VIDEO,
                draftProjectId = null,
                draftTitle = "",
                draftVideoUri = null,
                draftVideoName = null,
                draftVideoDurationMillis = 0L,
                draftPlanUri = null,
                draftPlanName = null,
                draftPlanRawText = "",
                draftParsedPlan = null,
                draftPlanCheckReport = null,
                draftAssetTrims = emptyMap(),
                draftError = null,
                scheduledNotice = null,
                gallerySaveStatus = null
            )
        }
    }

    fun navigateHome() {
        _uiState.update {
            it.copy(
                screen = AppScreen.HOME,
                selectedProject = null,
                selectedPlanPreview = "",
                finishedProject = null,
                cutSession = null,
                draftError = null
            )
        }
    }

    fun openAssetsScreen() {
        _uiState.update { it.copy(screen = AppScreen.ASSETS) }
    }

    fun backFromAssetsToNewVideo() {
        _uiState.update { it.copy(screen = AppScreen.NEW_VIDEO, missingAssetsWarning = null) }
    }

    // --- WHISPER MODELS ---
    fun openModelsScreen() {
        _uiState.update { it.copy(screen = AppScreen.MODELS) }
    }

    fun selectWhisperModel(spec: WhisperModelSpec) {
        whisperModelManager.selectModel(spec.id)
    }

    fun downloadOrResumeWhisperModel(spec: WhisperModelSpec) {
        whisperModelManager.startOrResumeDownload(spec)
    }

    fun pauseWhisperModelDownload(spec: WhisperModelSpec) {
        whisperModelManager.pauseDownload(spec.id)
    }

    fun prepareWhisperModelImport(spec: WhisperModelSpec) {
        _uiState.update { it.copy(activeModelImportTarget = spec) }
    }

    fun onWhisperModelFilePicked(uri: Uri?) {
        val target = _uiState.value.activeModelImportTarget
        _uiState.update { it.copy(activeModelImportTarget = null) }
        if (uri == null || target == null) return
        viewModelScope.launch {
            whisperModelManager.importModelFile(target, uri)
        }
    }

    fun deleteWhisperModel(spec: WhisperModelSpec) {
        whisperModelManager.deleteModel(spec)
    }

    // --- CUT FLOW ---
    fun startCutWithUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val name = projectRepo.resolveDisplayName(uri) ?: "clip.mp4"
            val tempDir = File(appContext.filesDir, "cut_sources").apply { mkdirs() }
            val copiedFile = File(tempDir, "src_${System.currentTimeMillis()}.mp4")
            withContext(Dispatchers.IO) {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    copiedFile.outputStream().use { out -> input.copyTo(out) }
                }
            }
            val wave = WaveformExtractor.extract(appContext, Uri.fromFile(copiedFile))
            val probe = withContext(Dispatchers.IO) { libraryRepo.probeVideoUri(Uri.fromFile(copiedFile)) }
            val durSec = ((if (probe.durationMillis > 0) probe.durationMillis else wave.durationMillis) / 1000.0)
                .coerceAtLeast(0.5)
            val initialSeg = CutSegment(id = UUID.randomUUID().toString(), startSec = 0.0, endSec = durSec)

            _uiState.update {
                it.copy(
                    screen = AppScreen.CUT,
                    cutSession = CutSessionState(
                        sourceUri = Uri.fromFile(copiedFile),
                        sourceCopiedFile = copiedFile,
                        videoTitle = name.substringBeforeLast('.'),
                        hasAudio = wave.hasAudio,
                        segments = listOf(initialSeg),
                        selectedSegmentId = initialSeg.id,
                        waveformPeaks = wave.peaks
                    )
                )
            }
        }
    }

    fun selectCutSegment(id: String) {
        _uiState.update { state ->
            state.copy(cutSession = state.cutSession?.copy(selectedSegmentId = id))
        }
    }

    fun splitCutAtTimeline(timelineSec: Double) {
        val session = _uiState.value.cutSession ?: return
        var acc = 0.0
        val newList = mutableListOf<CutSegment>()
        var newSelectedId = session.selectedSegmentId
        var didSplit = false

        for (seg in session.segments) {
            val segStartTimeline = acc
            val segEndTimeline = acc + seg.durationSec
            if (!didSplit && timelineSec > segStartTimeline + 0.08 && timelineSec < segEndTimeline - 0.08) {
                val cutOffset = timelineSec - segStartTimeline
                val splitSourceSec = seg.startSec + cutOffset
                val left = CutSegment(UUID.randomUUID().toString(), seg.startSec, splitSourceSec)
                val right = CutSegment(UUID.randomUUID().toString(), splitSourceSec, seg.endSec)
                newList.add(left)
                newList.add(right)
                newSelectedId = right.id
                didSplit = true
            } else {
                newList.add(seg)
            }
            acc = segEndTimeline
        }

        if (!didSplit) return
        _uiState.update { state ->
            val cur = state.cutSession ?: return@update state
            state.copy(
                cutSession = cur.copy(
                    segments = newList,
                    selectedSegmentId = newSelectedId,
                    undoStack = cur.undoStack + CutUndoSnapshot(cur.segments, cur.selectedSegmentId),
                    exportedCutFile = null,
                    exportStatusMessage = null
                )
            )
        }
    }

    fun deleteSelectedCutSegment() {
        val session = _uiState.value.cutSession ?: return
        if (session.segments.size <= 1 || session.selectedSegmentId == null) return
        val remaining = session.segments.filterNot { it.id == session.selectedSegmentId }
        if (remaining.isEmpty()) return

        _uiState.update { state ->
            val cur = state.cutSession ?: return@update state
            state.copy(
                cutSession = cur.copy(
                    segments = remaining,
                    selectedSegmentId = remaining.first().id,
                    undoStack = cur.undoStack + CutUndoSnapshot(cur.segments, cur.selectedSegmentId),
                    exportedCutFile = null,
                    exportStatusMessage = null
                )
            )
        }
    }

    fun undoCut() {
        val session = _uiState.value.cutSession ?: return
        val prev = session.undoStack.lastOrNull() ?: return
        _uiState.update { state ->
            val cur = state.cutSession ?: return@update state
            state.copy(
                cutSession = cur.copy(
                    segments = prev.segments,
                    selectedSegmentId = prev.selectedSegmentId,
                    undoStack = cur.undoStack.dropLast(1),
                    exportedCutFile = null,
                    exportStatusMessage = null
                )
            )
        }
    }

    fun exportCutVideo() {
        val session = _uiState.value.cutSession ?: return
        val outputFile = projectRepo.createCutOutputFile()
        _uiState.update { state ->
            state.copy(
                cutSession = state.cutSession?.copy(
                    isExporting = true,
                    exportProgress = 0f,
                    exportError = null,
                    exportStatusMessage = null
                )
            )
        }

        val sessionId = FfmpegCutExporter.export(
            inputFile = session.sourceCopiedFile,
            outputFile = outputFile,
            segments = session.segments,
            hasAudio = session.hasAudio,
            onProgress = { progress ->
                _uiState.update { state ->
                    state.copy(cutSession = state.cutSession?.copy(exportProgress = progress))
                }
            },
            onCompleted = { result, log ->
                viewModelScope.launch {
                    result.onSuccess { file ->
                        val galleryRes = GallerySaver.saveVideoToGallery(
                            appContext,
                            file,
                            "${session.videoTitle}_cut"
                        )
                        _uiState.update { state ->
                            state.copy(
                                cutSession = state.cutSession?.copy(
                                    isExporting = false,
                                    exportProgress = 1f,
                                    exportedCutFile = file,
                                    exportStatusMessage = galleryRes.getOrElse { "Exported locally." }
                                )
                            )
                        }
                    }.onFailure { err ->
                        _uiState.update { state ->
                            state.copy(
                                cutSession = state.cutSession?.copy(
                                    isExporting = false,
                                    exportError = err.message ?: log.takeLast(300)
                                )
                            )
                        }
                    }
                }
            }
        )

        _uiState.update { state ->
            state.copy(cutSession = state.cutSession?.copy(activeSessionId = sessionId))
        }
    }

    fun cancelCutExport() {
        _uiState.value.cutSession?.activeSessionId?.let { FFmpegKit.cancel(it) }
        _uiState.update { state ->
            state.copy(cutSession = state.cutSession?.copy(isExporting = false, activeSessionId = null))
        }
    }

    fun useCutInNewVideo(cutFile: File) {
        val uri = Uri.fromFile(cutFile)
        openNewVideoScreen()
        onMainVideoPicked(uri)
    }

    fun discardCutAndExit() {
        _uiState.value.cutSession?.sourceCopiedFile?.delete()
        _uiState.update { it.copy(cutSession = null, screen = AppScreen.HOME) }
    }

    // --- NEW VIDEO & ASSETS ---
    fun onMainVideoPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val name = projectRepo.resolveDisplayName(uri) ?: "video.mp4"
            val probe = withContext(Dispatchers.IO) { libraryRepo.probeVideoUri(uri) }
            val durationSec = if (probe.durationMillis > 0) probe.durationMillis / 1000.0 else null
            _uiState.update { state ->
                val updatedReport = if (state.draftPlanRawText.isNotBlank()) {
                    AssPlanParser.checkPlan(state.draftPlanRawText, videoDurationSec = durationSec)
                } else {
                    state.draftPlanCheckReport
                }
                state.copy(
                    draftVideoUri = uri,
                    draftVideoName = name,
                    draftVideoDurationMillis = probe.durationMillis,
                    draftPlanCheckReport = updatedReport,
                    draftTitle = state.draftTitle.ifBlank { name.substringBeforeLast('.') },
                    draftError = null
                )
            }
        }
    }

    fun onPlanPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val name = projectRepo.resolveDisplayName(uri) ?: ""
            if (!name.endsWith(".ass", ignoreCase = true)) {
                _uiState.update { it.copy(draftError = "Plan file must have a .ass extension.") }
                return@launch
            }

            val videoDurationSec = _uiState.value.draftVideoDurationMillis
                .takeIf { it > 0L }
                ?.let { it / 1000.0 }

            val loadResult = runCatching {
                withContext(Dispatchers.IO) {
                    val content = appContext.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: throw IllegalStateException("Unable to read selected .ass file.")
                    val parsed = AssPlanParser.parse(content)
                    val report = AssPlanParser.checkPlan(content, videoDurationSec = videoDurationSec)
                    Triple(content, parsed, report)
                }
            }.getOrElse { err ->
                _uiState.update { it.copy(draftError = err.message ?: "Unable to parse .ass file.") }
                return@launch
            }

            val (content, parsed, report) = loadResult
            val library = libraryRepo.loadLibraryMap()
            _uiState.update { state ->
                val defaultTrims = state.draftAssetTrims.toMutableMap()
                parsed.assets.forEach { asset ->
                    if (asset.type == AssetType.VIDEO && !defaultTrims.containsKey(asset.id)) {
                        defaultTrims[asset.id] = 0.0
                    }
                }
                val hasAssetsOrSfx = parsed.assets.isNotEmpty() || parsed.sfxEvents.isNotEmpty()
                state.copy(
                    libraryMap = library,
                    draftPlanUri = uri,
                    draftPlanName = name,
                    draftPlanRawText = content,
                    draftParsedPlan = parsed,
                    draftPlanCheckReport = report,
                    draftAssetTrims = defaultTrims,
                    draftError = null,
                    screen = if (!report.hasErrors && hasAssetsOrSfx) AppScreen.ASSETS else AppScreen.NEW_VIDEO
                )
            }
        }
    }

    fun prepareAssetPick(planAsset: PlanAsset) {
        _uiState.update { it.copy(activeAssetTarget = planAsset) }
    }

    fun onAssetFilePicked(uri: Uri?) {
        val target = _uiState.value.activeAssetTarget
        _uiState.update { it.copy(activeAssetTarget = null) }
        if (uri == null || target == null) return

        viewModelScope.launch {
            if (target.type == AssetType.VIDEO) {
                val probe = withContext(Dispatchers.IO) { libraryRepo.probeVideoUri(uri) }
                val videoDurationSec = probe.durationMillis / 1000.0
                val neededSec = target.durationSec

                if (videoDurationSec + 0.001 < neededSec) {
                    _uiState.update {
                        it.copy(
                            assetErrorDialogMessage = String.format(
                                "This video is too short (%.1fs). \"%s\" requires at least %.1fs. Please choose another video.",
                                videoDurationSec,
                                target.description,
                                neededSec
                            )
                        )
                    }
                    return@launch
                }

                val saved = runCatching {
                    libraryRepo.saveAsset(target.id, AssetType.VIDEO, uri)
                }.getOrElse { err ->
                    _uiState.update {
                        it.copy(assetErrorDialogMessage = err.message ?: "Failed to copy video asset.")
                    }
                    return@launch
                }

                val library = libraryRepo.loadLibraryMap()
                val file = libraryRepo.resolveAssetFile(saved)
                val existingTrim = _uiState.value.draftAssetTrims[target.id] ?: 0.0
                val maxTrim = (videoDurationSec - neededSec).coerceAtLeast(0.0)

                _uiState.update {
                    it.copy(
                        libraryMap = library,
                        trimmerSession = TrimmerSession(
                            planAsset = target,
                            libraryAsset = saved,
                            videoFile = file,
                            videoDurationSec = videoDurationSec,
                            initialTrimStartSec = existingTrim.coerceIn(0.0, maxTrim)
                        )
                    )
                }
            } else if (target.type == AssetType.AUDIO) {
                runCatching {
                    libraryRepo.saveAsset(target.id, AssetType.AUDIO, uri)
                }.onSuccess {
                    val library = libraryRepo.loadLibraryMap()
                    _uiState.update { it.copy(libraryMap = library) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(assetErrorDialogMessage = err.message ?: "Failed to copy audio sound.")
                    }
                }
            } else {
                runCatching {
                    libraryRepo.saveAsset(target.id, AssetType.IMAGE, uri)
                }.onSuccess {
                    val library = libraryRepo.loadLibraryMap()
                    _uiState.update { it.copy(libraryMap = library) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(assetErrorDialogMessage = err.message ?: "Failed to copy image asset.")
                    }
                }
            }
        }
    }

    fun openTrimmerForExistingVideo(planAsset: PlanAsset) {
        val libAsset = _uiState.value.libraryMap[planAsset.id] ?: return
        if (libAsset.type != AssetType.VIDEO) return
        val file = libraryRepo.resolveAssetFile(libAsset)
        if (!file.exists()) return

        val durationSec = libAsset.durationMillis / 1000.0
        val neededSec = planAsset.durationSec
        if (durationSec + 0.001 < neededSec) {
            _uiState.update {
                it.copy(
                    assetErrorDialogMessage = String.format(
                        "The stored library video is too short (%.1fs). \"%s\" requires %.1fs. Please replace it with a longer clip.",
                        durationSec,
                        planAsset.description,
                        neededSec
                    )
                )
            }
            return
        }

        val currentTrim = _uiState.value.draftAssetTrims[planAsset.id] ?: 0.0
        val maxTrim = (durationSec - neededSec).coerceAtLeast(0.0)
        _uiState.update {
            it.copy(
                trimmerSession = TrimmerSession(
                    planAsset = planAsset,
                    libraryAsset = libAsset,
                    videoFile = file,
                    videoDurationSec = durationSec,
                    initialTrimStartSec = currentTrim.coerceIn(0.0, maxTrim)
                )
            )
        }
    }

    fun saveTrimStart(assetId: String, trimStartSec: Double) {
        val finishedProjId = _uiState.value.finishedProject?.id
        _uiState.update { state ->
            val updatedTrims = state.draftAssetTrims.toMutableMap()
            updatedTrims[assetId] = trimStartSec
            state.copy(draftAssetTrims = updatedTrims, trimmerSession = null)
        }
        if (finishedProjId != null) {
            viewModelScope.launch {
                val updated = projectRepo.updateAssetTrim(finishedProjId, assetId, trimStartSec)
                if (updated != null) {
                    _uiState.update { it.copy(finishedProject = updated, finishedHasPendingChanges = true) }
                }
            }
        }
    }

    fun dismissTrimmer() {
        _uiState.update { it.copy(trimmerSession = null) }
    }

    fun dismissAssetErrorDialog() {
        _uiState.update { it.copy(assetErrorDialogMessage = null) }
    }

    fun onAssetsContinueClick() {
        val state = _uiState.value
        val plan = state.draftParsedPlan
        val planAssets = plan?.assets.orEmpty()
        val sfxAssets = plan?.sfxEvents.orEmpty()
            .groupBy { it.id }
            .map { (id, events) ->
                PlanAsset(
                    id = id,
                    type = AssetType.AUDIO,
                    description = id,
                    startSec = events.minOf { it.timeSec },
                    endSec = events.maxOf { it.timeSec },
                    placement = com.director.app.model.AssetPlacement.Full
                )
            }
        val missing = (planAssets + sfxAssets).filter { !state.libraryMap.containsKey(it.id) }
        if (missing.isNotEmpty()) {
            _uiState.update { it.copy(missingAssetsWarning = missing) }
        } else {
            _uiState.update { it.copy(screen = AppScreen.NEW_VIDEO) }
        }
    }

    fun dismissMissingAssetsWarning() {
        _uiState.update { it.copy(missingAssetsWarning = null) }
    }

    fun confirmContinueWithMissingAssets() {
        _uiState.update { it.copy(missingAssetsWarning = null, screen = AppScreen.NEW_VIDEO) }
    }

    fun runNow() {
        val report = _uiState.value.draftPlanCheckReport
        if (report != null && report.hasErrors) {
            _uiState.update {
                it.copy(draftError = "Fix ${report.errors.size} plan check error(s) before rendering.")
            }
            return
        }
        viewModelScope.launch {
            val saved = saveDraftProject() ?: return@launch
            _uiState.update { it.copy(gallerySaveStatus = null, scheduledNotice = null) }
            RenderForegroundService.start(appContext, saved.id)
        }
    }

    fun scheduleRender(triggerAtMillis: Long, formattedWhen: String) {
        val report = _uiState.value.draftPlanCheckReport
        if (report != null && report.hasErrors) {
            _uiState.update {
                it.copy(draftError = "Fix ${report.errors.size} plan check error(s) before scheduling.")
            }
            return
        }
        viewModelScope.launch {
            val saved = saveDraftProject() ?: return@launch
            projectRepo.updateScheduleTime(saved.id, triggerAtMillis)
            RenderScheduleWorker.schedule(appContext, saved.id, triggerAtMillis)
            refreshAll()
            _uiState.update { it.copy(scheduledNotice = "Scheduled render for $formattedWhen") }
        }
    }

    fun cancelRender() {
        RenderForegroundService.cancel(appContext)
    }

    private suspend fun saveDraftProject(): DirectorProject? {
        val state = _uiState.value
        val videoUri = state.draftVideoUri
        val planUri = state.draftPlanUri

        if (state.draftProjectId == null && (videoUri == null || planUri == null)) {
            _uiState.update { it.copy(draftError = "Select both a video clip and a .ass plan file.") }
            return null
        }

        return runCatching {
            projectRepo.createOrUpdateProject(
                existingProjectId = state.draftProjectId,
                titleInput = state.draftTitle,
                videoUri = videoUri,
                planUri = planUri,
                assetTrims = state.draftAssetTrims
            )
        }.onSuccess { saved ->
            val projects = projectRepo.loadProjects()
            _uiState.update {
                it.copy(draftProjectId = saved.id, projects = projects, draftError = null)
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(draftError = err.message ?: "Unable to copy project files into app storage.")
            }
        }.getOrNull()
    }

    // --- FINISHED REVIEW & EDIT FLOW ---
    fun openProjectFromHome(project: DirectorProject) {
        if (project.reviewState == ProjectReviewState.READY_TO_REVIEW && project.exportedVideoRelativePath != null) {
            openFinishedById(project.id)
        } else {
            openProjectDetail(project)
        }
    }

    fun openFinishedById(projectId: String) {
        viewModelScope.launch {
            val project = projectRepo.getProject(projectId) ?: return@launch
            val planFile = projectRepo.resolveStoredFile(project.planRelativePath)
            val planText = withContext(Dispatchers.IO) {
                if (planFile.exists()) planFile.readText(Charsets.UTF_8) else ""
            }
            val items = AssPlanParser.extractEditableItems(planText)
            val crops = AssPlanParser.parse(planText).cropKeyframes
            val caps = AssPlanParser.extractCaptionLines(planText)
            _uiState.update {
                it.copy(
                    screen = AppScreen.FINISHED,
                    finishedProject = project,
                    finishedPlanText = planText,
                    finishedUndoStack = emptyList(),
                    finishedEditableItems = items,
                    finishedCropKeyframes = crops,
                    finishedCaptionLines = caps,
                    finishedPendingFixDiff = null,
                    finishedHasPendingChanges = false,
                    gallerySaveStatus = null
                )
            }
        }
    }

    fun commitFinishedItemTiming(item: EditablePlanItem, newStartSec: Double, newEndSec: Double) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.applyTimingChange(prevText, item, newStartSec, newEndSec)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun commitFinishedItemPosition(item: EditablePlanItem, newX: Int, newY: Int) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.applyPositionChange(prevText, item, newX, newY)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun commitFinishedItemOpacity(item: EditablePlanItem, opacity: Double) {
        val project = _uiState.value.finishedProject ?: return
        val targetId = item.assetId ?: item.groupName ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.updateStyleOverride(prevText, targetId, opacity = opacity)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun commitFinishedItemAnimation(item: EditablePlanItem, animation: AssetAnimation) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.changeItemAnimation(prevText, item, animation)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun commitFinishedCropKeyframe(timeSec: Double, xPixels: Double, mode: CropMode) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.updateCropKeyframe(prevText, timeSec, xPixels, mode)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun commitFinishedCaptionEdit(
        line: EditableCaptionLine,
        newStartSec: Double,
        newEndSec: Double,
        newPlainText: String
    ) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.updateCaptionLine(
            prevText,
            line.lineIndex,
            newStartSec,
            newEndSec,
            newPlainText
        )
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun prepareReplaceFinishedItem(item: EditablePlanItem) {
        _uiState.update { it.copy(finishedReplaceTarget = item) }
    }

    fun onFinishedReplaceFilePicked(uri: Uri?) {
        val target = _uiState.value.finishedReplaceTarget
        val project = _uiState.value.finishedProject
        _uiState.update { it.copy(finishedReplaceTarget = null) }
        if (uri == null || target == null || project == null) return

        viewModelScope.launch {
            val mime = appContext.contentResolver.getType(uri).orEmpty()
            val isVideo = mime.startsWith("video/")
            val assetType = if (isVideo) AssetType.VIDEO else AssetType.IMAGE
            val targetId = target.assetId ?: "mg_rep_${target.groupName ?: target.key}".replace(Regex("[^A-Za-z0-9_]"), "_")

            if (isVideo) {
                val probe = withContext(Dispatchers.IO) { libraryRepo.probeVideoUri(uri) }
                val durSec = probe.durationMillis / 1000.0
                val neededSec = (target.endSec - target.startSec).coerceAtLeast(0.1)
                if (durSec + 0.01 < neededSec) {
                    _uiState.update {
                        it.copy(
                            gallerySaveStatus = String.format(
                                "Selected video is too short (%.1fs). Need at least %.1fs.",
                                durSec,
                                neededSec
                            )
                        )
                    }
                    return@launch
                }
            }

            if (target.assetId != null) {
                libraryRepo.backupOriginalAsset(target.assetId)
            }
            val saved = runCatching { libraryRepo.saveAsset(targetId, assetType, uri) }.getOrNull() ?: return@launch
            val library = libraryRepo.loadLibraryMap()
            _uiState.update { it.copy(libraryMap = library) }

            if (target.category == com.director.app.model.TimelineTrackCategory.MOTION_GRAPHICS) {
                val prevText = _uiState.value.finishedPlanText
                val updated = AssPlanParser.replaceMotionGraphicWithAsset(prevText, target, targetId, assetType)
                applyFinishedPlanMutation(project.id, prevText, updated)
            } else {
                _uiState.update { it.copy(finishedHasPendingChanges = true) }
            }

            if (isVideo) {
                val file = libraryRepo.resolveAssetFile(saved)
                val probeSec = saved.durationMillis / 1000.0
                val neededSec = (target.endSec - target.startSec).coerceAtLeast(0.1)
                val planAsset = PlanAsset(
                    id = targetId,
                    type = AssetType.VIDEO,
                    description = target.label,
                    startSec = target.startSec,
                    endSec = target.endSec,
                    placement = com.director.app.model.AssetPlacement.Box(target.posX, target.posY, target.widthPx)
                )
                _uiState.update {
                    it.copy(
                        trimmerSession = TrimmerSession(
                            planAsset = planAsset,
                            libraryAsset = saved,
                            videoFile = file,
                            videoDurationSec = probeSec,
                            initialTrimStartSec = (project.assetTrims[targetId] ?: 0.0)
                                .coerceIn(0.0, (probeSec - neededSec).coerceAtLeast(0.0))
                        )
                    )
                }
            }
        }
    }

    fun restoreFinishedItemOriginal(item: EditablePlanItem) {
        val project = _uiState.value.finishedProject ?: return
        viewModelScope.launch {
            val id = item.assetId ?: return@launch
            if (item.isReplacedGraphic) {
                val prevText = _uiState.value.finishedPlanText
                val updated = AssPlanParser.restoreHiddenMotionGraphic(prevText, id)
                applyFinishedPlanMutation(project.id, prevText, updated)
            } else if (libraryRepo.restoreOriginalAsset(id)) {
                val library = libraryRepo.loadLibraryMap()
                _uiState.update { it.copy(libraryMap = library, finishedHasPendingChanges = true) }
            }
        }
    }

    fun hasOriginalAssetBackup(assetId: String): Boolean = libraryRepo.hasOriginalBackup(assetId)

    fun onFixPlanPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val fixText = withContext(Dispatchers.IO) {
                appContext.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
            }
            if (fixText.isBlank()) return@launch
            val diff = AssPlanParser.previewAndMergeFixPlan(_uiState.value.finishedPlanText, fixText)
            _uiState.update { it.copy(finishedPendingFixDiff = diff) }
        }
    }

    fun confirmApplyFixPlan() {
        val project = _uiState.value.finishedProject ?: return
        val diff = _uiState.value.finishedPendingFixDiff ?: return
        val prevText = _uiState.value.finishedPlanText
        _uiState.update { it.copy(finishedPendingFixDiff = null) }
        applyFinishedPlanMutation(project.id, prevText, diff.mergedPlanText)
    }

    fun dismissFixPlanDiff() {
        _uiState.update { it.copy(finishedPendingFixDiff = null) }
    }

    fun deleteFinishedItem(item: EditablePlanItem) {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedPlanText
        val updatedText = AssPlanParser.deleteItem(prevText, item)
        applyFinishedPlanMutation(project.id, prevText, updatedText)
    }

    fun undoFinishedPlanEdit() {
        val project = _uiState.value.finishedProject ?: return
        val prevText = _uiState.value.finishedUndoStack.lastOrNull() ?: return
        viewModelScope.launch {
            val savedProject = projectRepo.saveEditedPlanText(project.id, prevText)
            val items = AssPlanParser.extractEditableItems(prevText)
            val crops = AssPlanParser.parse(prevText).cropKeyframes
            val caps = AssPlanParser.extractCaptionLines(prevText)
            _uiState.update { state ->
                state.copy(
                    finishedProject = savedProject ?: state.finishedProject,
                    finishedPlanText = prevText,
                    finishedUndoStack = state.finishedUndoStack.dropLast(1),
                    finishedEditableItems = items,
                    finishedCropKeyframes = crops,
                    finishedCaptionLines = caps,
                    finishedHasPendingChanges = state.finishedUndoStack.size > 1
                )
            }
            refreshAll()
        }
    }

    private fun applyFinishedPlanMutation(projectId: String, prevText: String, updatedText: String) {
        if (prevText == updatedText) return
        viewModelScope.launch {
            val savedProject = projectRepo.saveEditedPlanText(projectId, updatedText)
            val items = AssPlanParser.extractEditableItems(updatedText)
            val crops = AssPlanParser.parse(updatedText).cropKeyframes
            val caps = AssPlanParser.extractCaptionLines(updatedText)
            _uiState.update { state ->
                state.copy(
                    finishedProject = savedProject ?: state.finishedProject,
                    finishedPlanText = updatedText,
                    finishedUndoStack = state.finishedUndoStack + prevText,
                    finishedEditableItems = items,
                    finishedCropKeyframes = crops,
                    finishedCaptionLines = caps,
                    finishedHasPendingChanges = true
                )
            }
            refreshAll()
        }
    }

    fun renderFinishedAgain() {
        val project = _uiState.value.finishedProject ?: return
        RenderForegroundService.start(appContext, project.id)
    }

    fun approveAndExportFinished() {
        val project = _uiState.value.finishedProject ?: return
        val relPath = project.exportedVideoRelativePath ?: return
        val file = projectRepo.resolveStoredFile(relPath)
        viewModelScope.launch {
            val res = GallerySaver.saveVideoToGallery(appContext, file, project.title)
            if (res.isSuccess) {
                projectRepo.markExported(project.id)
                refreshAll()
            }
            _uiState.update {
                it.copy(
                    gallerySaveStatus = res.getOrElse { err ->
                        err.message ?: "Failed to save to gallery."
                    }
                )
            }
        }
    }

    fun openProjectDetail(project: DirectorProject) {
        viewModelScope.launch {
            val planFile = projectRepo.resolveStoredFile(project.planRelativePath)
            val preview = withContext(Dispatchers.IO) {
                if (!planFile.exists()) ""
                else planFile.useLines(Charsets.UTF_8) { it.take(80).joinToString("\n") }
            }
            _uiState.update {
                it.copy(
                    screen = AppScreen.PROJECT_DETAIL,
                    selectedProject = project,
                    selectedPlanPreview = preview
                )
            }
        }
    }

    fun resolveProjectFile(relativePath: String): File = projectRepo.resolveStoredFile(relativePath)

    fun requestDelete(project: DirectorProject) {
        _uiState.update { it.copy(pendingDeleteProject = project) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(pendingDeleteProject = null) }
    }

    fun confirmDelete() {
        val target = _uiState.value.pendingDeleteProject ?: return
        viewModelScope.launch {
            val remaining = projectRepo.deleteProject(target.id)
            _uiState.update { state ->
                val clearSelected = state.selectedProject?.id == target.id
                state.copy(
                    projects = remaining,
                    pendingDeleteProject = null,
                    selectedProject = if (clearSelected) null else state.selectedProject,
                    screen = if (clearSelected) AppScreen.HOME else state.screen
                )
            }
        }
    }
}
