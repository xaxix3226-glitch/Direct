package com.director.app.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.director.app.model.AssetType
import com.director.app.model.LibraryAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class VideoProbe(
    val durationMillis: Long,
    val width: Int,
    val height: Int
)

class AssetLibraryRepository(private val context: Context) {

    private val libraryRoot: File
        get() = File(context.filesDir, "asset_library").apply { mkdirs() }

    private val indexFile: File
        get() = File(libraryRoot, "library.json")

    suspend fun loadLibraryMap(): Map<String, LibraryAsset> = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext emptyMap()
        val raw = runCatching { indexFile.readText() }.getOrNull().orEmpty()
        if (raw.isBlank()) return@withContext emptyMap()

        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return@withContext emptyMap()
        val map = linkedMapOf<String, LibraryAsset>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val relPath = obj.optString("relativePath")
            val typeName = obj.optString("type")
            if (id.isBlank() || relPath.isBlank()) continue
            val file = File(libraryRoot, relPath)
            if (!file.exists()) continue

            val type = runCatching { AssetType.valueOf(typeName) }.getOrNull() ?: continue
            map[id] = LibraryAsset(
                id = id,
                type = type,
                originalFileName = obj.optString("originalFileName"),
                relativePath = relPath,
                sizeBytes = obj.optLong("sizeBytes"),
                durationMillis = obj.optLong("durationMillis")
            )
        }
        map
    }

    suspend fun saveAsset(
        assetId: String,
        expectedType: AssetType,
        uri: Uri
    ): LibraryAsset = withContext(Dispatchers.IO) {
        val safeId = sanitizeSegment(assetId, "asset")
        val assetDir = File(libraryRoot, safeId).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val fallbackName = when (expectedType) {
            AssetType.VIDEO -> "asset.mp4"
            AssetType.AUDIO -> "sound.mp3"
            AssetType.IMAGE -> "asset.png"
        }
        val displayName = resolveDisplayName(uri) ?: fallbackName
        val safeFileName = sanitizeSegment(displayName, fallbackName)
        val destFile = File(assetDir, safeFileName)

        try {
            val sizeBytes = copyUriToFile(uri, destFile)
            val durationMillis = if (expectedType == AssetType.VIDEO || expectedType == AssetType.AUDIO) {
                runCatching { probeVideo(destFile).durationMillis }.getOrDefault(0L)
            } else {
                0L
            }

            val asset = LibraryAsset(
                id = assetId,
                type = expectedType,
                originalFileName = displayName,
                relativePath = "$safeId/$safeFileName",
                sizeBytes = sizeBytes,
                durationMillis = durationMillis
            )

            val updatedMap = loadLibraryMap().toMutableMap()
            updatedMap[assetId] = asset
            persistLibrary(updatedMap.values.toList())
            asset
        } catch (t: Throwable) {
            assetDir.deleteRecursively()
            throw t
        }
    }

    fun resolveAssetFile(asset: LibraryAsset): File = File(libraryRoot, asset.relativePath)

    private fun backupDir(assetId: String): File =
        File(libraryRoot, "_backup_${sanitizeSegment(assetId, "asset")}")

    suspend fun backupOriginalAsset(assetId: String) = withContext(Dispatchers.IO) {
        val current = loadLibraryMap()[assetId] ?: return@withContext
        val srcFile = resolveAssetFile(current)
        if (!srcFile.exists()) return@withContext
        val bDir = backupDir(assetId).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        srcFile.copyTo(File(bDir, srcFile.name), overwrite = true)
        File(bDir, "meta.json").writeText(
            JSONObject().apply {
                put("id", current.id)
                put("type", current.type.name)
                put("originalFileName", current.originalFileName)
                put("fileName", srcFile.name)
                put("sizeBytes", current.sizeBytes)
                put("durationMillis", current.durationMillis)
            }.toString(),
            Charsets.UTF_8
        )
    }

    fun hasOriginalBackup(assetId: String): Boolean {
        return File(backupDir(assetId), "meta.json").exists()
    }

    suspend fun restoreOriginalAsset(assetId: String): Boolean = withContext(Dispatchers.IO) {
        val bDir = backupDir(assetId)
        val metaFile = File(bDir, "meta.json")
        if (!metaFile.exists()) return@withContext false
        val obj = runCatching { JSONObject(metaFile.readText(Charsets.UTF_8)) }.getOrNull() ?: return@withContext false
        val fileName = obj.optString("fileName")
        val backedUpFile = File(bDir, fileName)
        if (!backedUpFile.exists()) return@withContext false

        val safeId = sanitizeSegment(assetId, "asset")
        val destDir = File(libraryRoot, safeId).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val destFile = File(destDir, fileName)
        backedUpFile.copyTo(destFile, overwrite = true)
        val restored = LibraryAsset(
            id = assetId,
            type = runCatching { AssetType.valueOf(obj.optString("type")) }.getOrDefault(AssetType.IMAGE),
            originalFileName = obj.optString("originalFileName"),
            relativePath = "$safeId/$fileName",
            sizeBytes = obj.optLong("sizeBytes"),
            durationMillis = obj.optLong("durationMillis")
        )
        val map = loadLibraryMap().toMutableMap()
        map[assetId] = restored
        persistLibrary(map.values.toList())
        bDir.deleteRecursively()
        true
    }

    fun probeVideo(file: File): VideoProbe {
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

    fun probeVideoUri(uri: Uri): VideoProbe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            VideoProbe(durationMillis = duration, width = width, height = height)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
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

    private fun copyUriToFile(uri: Uri, destination: File): Long {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open selected file.")
        var total = 0L
        input.use { stream ->
            destination.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                out.flush()
            }
        }
        return total
    }

    private fun persistLibrary(items: List<LibraryAsset>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type.name)
                    put("originalFileName", item.originalFileName)
                    put("relativePath", item.relativePath)
                    put("sizeBytes", item.sizeBytes)
                    put("durationMillis", item.durationMillis)
                }
            )
        }
        val tmp = File(libraryRoot, "library.json.tmp")
        tmp.writeText(array.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(array.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun sanitizeSegment(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.ifBlank { fallback }
    }
}
