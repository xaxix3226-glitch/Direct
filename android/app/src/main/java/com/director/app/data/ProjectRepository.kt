package com.director.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.director.app.model.AssetAnimation
import com.director.app.model.AssetPlacement
import com.director.app.model.AssetType
import com.director.app.model.CropKeyframe
import com.director.app.model.CropMode
import com.director.app.model.DirectorProject
import com.director.app.model.FlashEffect
import com.director.app.model.PlanAsset
import com.director.app.model.ProjectReviewState
import com.director.app.model.SfxEvent
import com.director.app.model.StyleOverride
import com.director.app.model.ZoomEffect
import com.director.app.model.ZoomType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

class ProjectRepository(private val context: Context) {

    private val projectsRoot: File
        get() = File(context.filesDir, "projects").apply { mkdirs() }

    private val indexFile: File
        get() = File(projectsRoot, "projects.json")

    suspend fun loadProjects(): List<DirectorProject> = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext emptyList()
        val raw = runCatching { indexFile.readText() }.getOrNull().orEmpty()
        if (raw.isBlank()) return@withContext emptyList()

        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return@withContext emptyList()
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parseProjectJson(obj)?.let { add(it) }
            }
        }.sortedByDescending { it.createdAtMillis }
    }

    suspend fun getProject(id: String): DirectorProject? = withContext(Dispatchers.IO) {
        loadProjects().firstOrNull { it.id == id }
    }

    suspend fun createOrUpdateProject(
        existingProjectId: String?,
        titleInput: String,
        videoUri: Uri?,
        planUri: Uri?,
        assetTrims: Map<String, Double>
    ): DirectorProject = withContext(Dispatchers.IO) {
        val existing = existingProjectId?.let { id -> loadProjects().firstOrNull { it.id == id } }
        val projectId = existing?.id ?: UUID.randomUUID().toString()
        val projectDir = File(projectsRoot, projectId).apply { mkdirs() }

        try {
            var videoFileName = existing?.videoFileName ?: ""
            var videoRelPath = existing?.videoRelativePath ?: ""
            var videoSizeBytes = existing?.videoSizeBytes ?: 0L
            var videoDurationMillis = existing?.videoDurationMillis ?: 0L
            var videoWidth = existing?.videoWidth ?: 0
            var videoHeight = existing?.videoHeight ?: 0

            if (videoUri != null) {
                val origVideoName = resolveDisplayName(videoUri) ?: "video.mp4"
                val safeVideoName = sanitizeFileName(origVideoName, "video.mp4")
                val destVideo = File(projectDir, safeVideoName)
                videoSizeBytes = copyUriToFile(videoUri, destVideo)
                videoFileName = origVideoName
                videoRelPath = "$projectId/$safeVideoName"
                val probe = probeVideo(destVideo)
                videoDurationMillis = probe.durationMillis
                videoWidth = probe.width
                videoHeight = probe.height
            }

            if (videoRelPath.isBlank()) {
                throw IllegalArgumentException("Select a main video file.")
            }

            var planFileName = existing?.planFileName ?: ""
            var planRelPath = existing?.planRelativePath ?: ""
            var planSizeBytes = existing?.planSizeBytes ?: 0L
            var planEventCount = existing?.planEventCount ?: 0
            var planAssets = existing?.planAssets ?: emptyList()
            var cropKeyframes = existing?.cropKeyframes ?: emptyList()
            var zoomEffects = existing?.zoomEffects ?: emptyList()
            var flashEffects = existing?.flashEffects ?: emptyList()
            var styleOverrides = existing?.styleOverrides ?: emptyList()
            var sfxEvents = existing?.sfxEvents ?: emptyList()

            if (planUri != null) {
                val origPlanName = resolveDisplayName(planUri) ?: "plan.ass"
                if (!origPlanName.endsWith(".ass", ignoreCase = true)) {
                    throw IllegalArgumentException("Plan file must have a .ass extension.")
                }
                val safePlanName = sanitizeFileName(origPlanName, "plan.ass")
                val destPlan = File(projectDir, safePlanName)
                planSizeBytes = copyUriToFile(planUri, destPlan)
                val planText = destPlan.readText(Charsets.UTF_8)
                val parsed = AssPlanParser.parse(planText)

                planFileName = origPlanName
                planRelPath = "$projectId/$safePlanName"
                planEventCount = parsed.dialogueCount
                planAssets = parsed.assets
                cropKeyframes = parsed.cropKeyframes
                zoomEffects = parsed.zoomEffects
                flashEffects = parsed.flashEffects
                styleOverrides = parsed.styleOverrides
                sfxEvents = parsed.sfxEvents
            }

            if (planRelPath.isBlank()) {
                throw IllegalArgumentException("Select a .ass plan file.")
            }

            val derivedTitle = titleInput.trim().ifBlank {
                existing?.title ?: videoFileName.substringBeforeLast('.').ifBlank { "Untitled Project" }
            }

            val project = DirectorProject(
                id = projectId,
                title = derivedTitle,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                videoFileName = videoFileName,
                videoRelativePath = videoRelPath,
                videoSizeBytes = videoSizeBytes,
                videoDurationMillis = videoDurationMillis,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                planFileName = planFileName,
                planRelativePath = planRelPath,
                planSizeBytes = planSizeBytes,
                planEventCount = planEventCount,
                planAssets = planAssets,
                cropKeyframes = cropKeyframes,
                zoomEffects = zoomEffects,
                flashEffects = flashEffects,
                styleOverrides = styleOverrides,
                sfxEvents = sfxEvents,
                assetTrims = assetTrims,
                exportedVideoRelativePath = existing?.exportedVideoRelativePath,
                scheduledAtMillis = existing?.scheduledAtMillis,
                reviewState = existing?.reviewState ?: ProjectReviewState.DRAFT
            )

            val all = loadProjects().filterNot { it.id == projectId }
            saveProjects(listOf(project) + all)
            project
        } catch (t: Throwable) {
            if (existing == null) {
                projectDir.deleteRecursively()
            }
            throw t
        }
    }

    suspend fun saveEditedPlanText(projectId: String, updatedPlanText: String): DirectorProject? =
        withContext(Dispatchers.IO) {
            val current = loadProjects().toMutableList()
            val idx = current.indexOfFirst { it.id == projectId }
            if (idx < 0) return@withContext null

            val existing = current[idx]
            val planFile = resolveStoredFile(existing.planRelativePath)
            planFile.writeText(updatedPlanText, Charsets.UTF_8)
            val parsed = AssPlanParser.parse(updatedPlanText)

            val updated = existing.copy(
                planSizeBytes = planFile.length(),
                planEventCount = parsed.dialogueCount,
                planAssets = parsed.assets,
                cropKeyframes = parsed.cropKeyframes,
                zoomEffects = parsed.zoomEffects,
                flashEffects = parsed.flashEffects,
                styleOverrides = parsed.styleOverrides,
                sfxEvents = parsed.sfxEvents
            )
            current[idx] = updated
            saveProjects(current)
            updated
        }

    suspend fun updateAssetTrim(
        projectId: String,
        assetId: String,
        trimStartSec: Double
    ): DirectorProject? = withContext(Dispatchers.IO) {
        val current = loadProjects().toMutableList()
        val idx = current.indexOfFirst { it.id == projectId }
        if (idx < 0) return@withContext null
        val updatedTrims = current[idx].assetTrims.toMutableMap()
        updatedTrims[assetId] = trimStartSec
        val updated = current[idx].copy(assetTrims = updatedTrims)
        current[idx] = updated
        saveProjects(current)
        updated
    }

    suspend fun markReadyToReview(
        projectId: String,
        exportedRelativePath: String
    ): DirectorProject? = withContext(Dispatchers.IO) {
        val current = loadProjects().toMutableList()
        val idx = current.indexOfFirst { it.id == projectId }
        if (idx < 0) return@withContext null
        val updated = current[idx].copy(
            exportedVideoRelativePath = exportedRelativePath,
            scheduledAtMillis = null,
            reviewState = ProjectReviewState.READY_TO_REVIEW
        )
        current[idx] = updated
        saveProjects(current)
        updated
    }

    suspend fun markExported(projectId: String): DirectorProject? = withContext(Dispatchers.IO) {
        val current = loadProjects().toMutableList()
        val idx = current.indexOfFirst { it.id == projectId }
        if (idx < 0) return@withContext null
        val updated = current[idx].copy(reviewState = ProjectReviewState.EXPORTED)
        current[idx] = updated
        saveProjects(current)
        updated
    }

    suspend fun updateScheduleTime(
        projectId: String,
        scheduledAtMillis: Long?
    ): DirectorProject? = withContext(Dispatchers.IO) {
        val current = loadProjects().toMutableList()
        val idx = current.indexOfFirst { it.id == projectId }
        if (idx < 0) return@withContext null
        val updated = current[idx].copy(scheduledAtMillis = scheduledAtMillis)
        current[idx] = updated
        saveProjects(current)
        updated
    }

    suspend fun deleteProject(projectId: String): List<DirectorProject> = withContext(Dispatchers.IO) {
        val projectDir = File(projectsRoot, projectId)
        if (projectDir.exists()) {
            projectDir.deleteRecursively()
        }
        val remaining = loadProjects().filterNot { it.id == projectId }
        saveProjects(remaining)
        remaining
    }

    fun resolveStoredFile(relativePath: String): File = File(projectsRoot, relativePath)

    fun exportOutputFile(projectId: String): File {
        val projectDir = File(projectsRoot, projectId).apply { mkdirs() }
        return File(projectDir, "rendered_output.mp4")
    }

    fun createCutOutputFile(): File {
        val cutDir = File(context.filesDir, "cuts").apply { mkdirs() }
        return File(cutDir, "cut_${System.currentTimeMillis()}.mp4")
    }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun probeVideo(file: File): VideoProbe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            VideoProbe(durationMillis = duration, width = width, height = height)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun copyUriToFile(uri: Uri, destination: File): Long {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open selected file.")
        var totalBytes = 0L
        input.use { stream ->
            destination.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    totalBytes += read
                }
                out.flush()
            }
        }
        return totalBytes
    }

    private fun parseProjectJson(obj: JSONObject): DirectorProject? {
        val id = obj.optString("id")
        val videoPath = obj.optString("videoRelativePath")
        val planPath = obj.optString("planRelativePath")
        if (id.isBlank() || videoPath.isBlank() || planPath.isBlank()) return null

        val assetsArray = obj.optJSONArray("planAssets") ?: JSONArray()
        val assets = buildList {
            for (i in 0 until assetsArray.length()) {
                val a = assetsArray.optJSONObject(i) ?: continue
                val type = runCatching { AssetType.valueOf(a.optString("type")) }.getOrNull() ?: continue
                val placementType = a.optString("placementType")
                val placement = if (placementType == "full") {
                    AssetPlacement.Full
                } else {
                    AssetPlacement.Box(
                        x = a.optInt("x"),
                        y = a.optInt("y"),
                        width = a.optInt("width", 200)
                    )
                }
                add(
                    PlanAsset(
                        id = a.optString("id"),
                        type = type,
                        description = a.optString("description"),
                        startSec = a.optDouble("startSec"),
                        endSec = a.optDouble("endSec"),
                        placement = placement,
                        animation = AssetAnimation.fromDirective(a.optString("animation"))
                    )
                )
            }
        }

        val cropsArray = obj.optJSONArray("cropKeyframes") ?: JSONArray()
        val crops = buildList {
            for (i in 0 until cropsArray.length()) {
                val c = cropsArray.optJSONObject(i) ?: continue
                val mode = runCatching { CropMode.valueOf(c.optString("mode", CropMode.JUMP.name)) }
                    .getOrDefault(CropMode.JUMP)
                add(CropKeyframe(timeSec = c.optDouble("timeSec"), xPixels = c.optDouble("xPixels"), mode = mode))
            }
        }

        val zoomsArray = obj.optJSONArray("zoomEffects") ?: JSONArray()
        val zooms = buildList {
            for (i in 0 until zoomsArray.length()) {
                val z = zoomsArray.optJSONObject(i) ?: continue
                val type = ZoomType.fromDirective(z.optString("type")) ?: ZoomType.PUNCH
                add(
                    ZoomEffect(
                        startSec = z.optDouble("startSec"),
                        endSec = z.optDouble("endSec"),
                        factor = z.optDouble("factor", 1.15),
                        type = type,
                        focusX = z.optInt("focusX", 540),
                        focusY = z.optInt("focusY", 960)
                    )
                )
            }
        }

        val flashesArray = obj.optJSONArray("flashEffects") ?: JSONArray()
        val flashes = buildList {
            for (i in 0 until flashesArray.length()) {
                val f = flashesArray.optJSONObject(i) ?: continue
                add(
                    FlashEffect(
                        timeSec = f.optDouble("timeSec"),
                        durationSec = f.optDouble("durationSec", 0.15),
                        strength = f.optDouble("strength", 0.92)
                    )
                )
            }
        }

        val stylesArray = obj.optJSONArray("styleOverrides") ?: JSONArray()
        val styles = buildList {
            for (i in 0 until stylesArray.length()) {
                val s = stylesArray.optJSONObject(i) ?: continue
                add(
                    StyleOverride(
                        id = s.optString("id"),
                        opacity = s.optDouble("opacity", 1.0),
                        intensity = s.optDouble("intensity", 1.0)
                    )
                )
            }
        }

        val sfxArray = obj.optJSONArray("sfxEvents") ?: JSONArray()
        val sfxEvents = buildList {
            for (i in 0 until sfxArray.length()) {
                val sfx = sfxArray.optJSONObject(i) ?: continue
                val sfxId = sfx.optString("id")
                if (sfxId.isBlank()) continue
                add(
                    SfxEvent(
                        id = sfxId,
                        timeSec = sfx.optDouble("timeSec", 0.0).coerceAtLeast(0.0),
                        volume = sfx.optDouble("volume", 1.0).coerceIn(0.0, 2.0)
                    )
                )
            }
        }

        val trimsObj = obj.optJSONObject("assetTrims") ?: JSONObject()
        val trims = linkedMapOf<String, Double>()
        trimsObj.keys().forEach { key ->
            trims[key] = trimsObj.optDouble(key, 0.0)
        }

        val exportedPath = obj.optString("exportedVideoRelativePath").takeIf { it.isNotBlank() }
        val scheduledAt = if (obj.has("scheduledAtMillis") && !obj.isNull("scheduledAtMillis")) {
            obj.optLong("scheduledAtMillis")
        } else {
            null
        }
        val reviewState = runCatching {
            ProjectReviewState.valueOf(obj.optString("reviewState", ProjectReviewState.DRAFT.name))
        }.getOrDefault(ProjectReviewState.DRAFT)

        return DirectorProject(
            id = id,
            title = obj.optString("title"),
            createdAtMillis = obj.optLong("createdAtMillis"),
            videoFileName = obj.optString("videoFileName"),
            videoRelativePath = videoPath,
            videoSizeBytes = obj.optLong("videoSizeBytes"),
            videoDurationMillis = obj.optLong("videoDurationMillis"),
            videoWidth = obj.optInt("videoWidth"),
            videoHeight = obj.optInt("videoHeight"),
            planFileName = obj.optString("planFileName"),
            planRelativePath = planPath,
            planSizeBytes = obj.optLong("planSizeBytes"),
            planEventCount = obj.optInt("planEventCount"),
            planAssets = assets,
            cropKeyframes = crops,
            zoomEffects = zooms,
            flashEffects = flashes,
            styleOverrides = styles,
            sfxEvents = sfxEvents,
            assetTrims = trims,
            exportedVideoRelativePath = exportedPath,
            scheduledAtMillis = scheduledAt,
            reviewState = reviewState
        )
    }

    private fun saveProjects(projects: List<DirectorProject>) {
        val array = JSONArray()
        projects.forEach { p ->
            val assetsArray = JSONArray()
            p.planAssets.forEach { a ->
                assetsArray.put(
                    JSONObject().apply {
                        put("id", a.id)
                        put("type", a.type.name)
                        put("description", a.description)
                        put("startSec", a.startSec)
                        put("endSec", a.endSec)
                        if (a.animation != AssetAnimation.NONE) {
                            put("animation", a.animation.directiveName)
                        }
                        when (val pl = a.placement) {
                            AssetPlacement.Full -> put("placementType", "full")
                            is AssetPlacement.Box -> {
                                put("placementType", "box")
                                put("x", pl.x)
                                put("y", pl.y)
                                put("width", pl.width)
                            }
                        }
                    }
                )
            }

            val cropsArray = JSONArray()
            p.cropKeyframes.forEach { c ->
                cropsArray.put(
                    JSONObject().apply {
                        put("timeSec", c.timeSec)
                        put("xPixels", c.xPixels)
                        put("mode", c.mode.name)
                    }
                )
            }

            val zoomsArray = JSONArray()
            p.zoomEffects.forEach { z ->
                zoomsArray.put(
                    JSONObject().apply {
                        put("startSec", z.startSec)
                        put("endSec", z.endSec)
                        put("factor", z.factor)
                        put("type", z.type.directiveName)
                        put("focusX", z.focusX)
                        put("focusY", z.focusY)
                    }
                )
            }

            val flashesArray = JSONArray()
            p.flashEffects.forEach { f ->
                flashesArray.put(
                    JSONObject().apply {
                        put("timeSec", f.timeSec)
                        put("durationSec", f.durationSec)
                        put("strength", f.strength)
                    }
                )
            }

            val stylesArray = JSONArray()
            p.styleOverrides.forEach { s ->
                stylesArray.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("opacity", s.opacity)
                        put("intensity", s.intensity)
                    }
                )
            }

            val sfxArray = JSONArray()
            p.sfxEvents.forEach { sfx ->
                sfxArray.put(
                    JSONObject().apply {
                        put("id", sfx.id)
                        put("timeSec", sfx.timeSec)
                        put("volume", sfx.volume)
                    }
                )
            }

            val trimsObj = JSONObject()
            p.assetTrims.forEach { (k, v) -> trimsObj.put(k, v) }

            val obj = JSONObject().apply {
                put("id", p.id)
                put("title", p.title)
                put("createdAtMillis", p.createdAtMillis)
                put("videoFileName", p.videoFileName)
                put("videoRelativePath", p.videoRelativePath)
                put("videoSizeBytes", p.videoSizeBytes)
                put("videoDurationMillis", p.videoDurationMillis)
                put("videoWidth", p.videoWidth)
                put("videoHeight", p.videoHeight)
                put("planFileName", p.planFileName)
                put("planRelativePath", p.planRelativePath)
                put("planSizeBytes", p.planSizeBytes)
                put("planEventCount", p.planEventCount)
                put("planAssets", assetsArray)
                put("cropKeyframes", cropsArray)
                put("zoomEffects", zoomsArray)
                put("flashEffects", flashesArray)
                put("styleOverrides", stylesArray)
                put("sfxEvents", sfxArray)
                put("assetTrims", trimsObj)
                put("reviewState", p.reviewState.name)
                if (p.exportedVideoRelativePath != null) {
                    put("exportedVideoRelativePath", p.exportedVideoRelativePath)
                }
                if (p.scheduledAtMillis != null) {
                    put("scheduledAtMillis", p.scheduledAtMillis)
                }
            }
            array.put(obj)
        }

        val tempFile = File(projectsRoot, "projects.json.tmp")
        tempFile.writeText(array.toString(2), Charsets.UTF_8)
        if (!tempFile.renameTo(indexFile)) {
            indexFile.writeText(array.toString(2), Charsets.UTF_8)
            tempFile.delete()
        }
    }

    private fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.ifBlank { fallback }
    }
}
