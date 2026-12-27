package com.director.app.data

import android.content.Context
import android.net.Uri
import com.director.app.model.WhisperModelCatalog
import com.director.app.model.WhisperModelSpec
import com.director.app.model.WhisperModelState
import com.director.app.model.WhisperModelStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class WhisperModelManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("director_whisper_prefs", Context.MODE_PRIVATE)
    private val modelsDir: File
        get() = File(context.filesDir, "whisper_models").apply { mkdirs() }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<String, Job>()

    private val _statuses = MutableStateFlow(loadInitialStatuses())
    val statuses: StateFlow<Map<String, WhisperModelStatus>> = _statuses.asStateFlow()

    private val _selectedModelId = MutableStateFlow(
        prefs.getString(KEY_SELECTED_MODEL, WhisperModelCatalog.defaultModelId)
            ?: WhisperModelCatalog.defaultModelId
    )
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private fun loadInitialStatuses(): Map<String, WhisperModelStatus> {
        return WhisperModelCatalog.models.associate { spec ->
            val finalFile = File(modelsDir, spec.fileName)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            val status = when {
                finalFile.exists() && isValidGgmlFile(finalFile, spec.expectedBytes) -> {
                    WhisperModelStatus(
                        spec = spec,
                        state = WhisperModelState.READY,
                        downloadedBytes = finalFile.length(),
                        totalBytes = finalFile.length(),
                        verifiedCheck = true,
                        isImported = prefs.getBoolean("imported_${spec.id}", false)
                    )
                }

                partFile.exists() && partFile.length() > 0L -> {
                    WhisperModelStatus(
                        spec = spec,
                        state = WhisperModelState.PAUSED,
                        downloadedBytes = partFile.length(),
                        totalBytes = prefs.getLong("total_${spec.id}", spec.expectedBytes)
                    )
                }

                else -> WhisperModelStatus(spec = spec)
            }
            spec.id to status
        }
    }

    fun selectModel(modelId: String) {
        if (WhisperModelCatalog.models.none { it.id == modelId }) return
        prefs.edit().putString(KEY_SELECTED_MODEL, modelId).apply()
        _selectedModelId.value = modelId
    }

    fun startOrResumeDownload(spec: WhisperModelSpec) {
        if (activeJobs[spec.id]?.isActive == true) return
        val job = scope.launch {
            val partFile = File(modelsDir, "${spec.fileName}.part")
            val finalFile = File(modelsDir, spec.fileName)
            var existingBytes = if (partFile.exists()) partFile.length() else 0L

            updateStatus(spec.id) {
                it.copy(
                    state = WhisperModelState.DOWNLOADING,
                    downloadedBytes = existingBytes,
                    errorMessage = null
                )
            }

            var connection: HttpURLConnection? = null
            try {
                val url = URL(spec.downloadUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    if (existingBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingBytes-")
                    }
                }
                connection.connect()

                val code = connection.responseCode
                val isResumed = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException("Server returned HTTP $code")
                }

                if (!isResumed) {
                    existingBytes = 0L
                }

                val contentLength = connection.contentLengthLong
                val totalBytes = when {
                    isResumed && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    else -> spec.expectedBytes
                }
                prefs.edit().putLong("total_${spec.id}", totalBytes).apply()

                var downloaded = existingBytes
                connection.inputStream.use { input ->
                    FileOutputStream(partFile, isResumed).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var lastUiPush = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiPush >= 120L || downloaded >= totalBytes) {
                                lastUiPush = now
                                updateStatus(spec.id) {
                                    it.copy(
                                        state = WhisperModelState.DOWNLOADING,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes
                                    )
                                }
                            }
                        }
                        output.flush()
                    }
                }

                updateStatus(spec.id) {
                    it.copy(
                        state = WhisperModelState.VERIFYING,
                        downloadedBytes = partFile.length(),
                        totalBytes = totalBytes
                    )
                }

                if (!isValidGgmlFile(partFile, spec.expectedBytes)) {
                    partFile.delete()
                    throw IOException("File check failed. Expected a valid GGML Whisper model (~${spec.approxSizeLabel}).")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                prefs.edit().putBoolean("imported_${spec.id}", false).apply()

                updateStatus(spec.id) {
                    it.copy(
                        state = WhisperModelState.READY,
                        downloadedBytes = finalFile.length(),
                        totalBytes = finalFile.length(),
                        verifiedCheck = true,
                        isImported = false,
                        errorMessage = null
                    )
                }
            } catch (_: CancellationException) {
                val partialLen = if (partFile.exists()) partFile.length() else 0L
                updateStatus(spec.id) {
                    it.copy(
                        state = if (partialLen > 0L) WhisperModelState.PAUSED else WhisperModelState.NOT_DOWNLOADED,
                        downloadedBytes = partialLen
                    )
                }
            } catch (t: Throwable) {
                val partialLen = if (partFile.exists()) partFile.length() else 0L
                updateStatus(spec.id) {
                    it.copy(
                        state = WhisperModelState.ERROR,
                        downloadedBytes = partialLen,
                        errorMessage = t.message ?: "Download failed."
                    )
                }
            } finally {
                connection?.disconnect()
                activeJobs.remove(spec.id)
            }
        }
        activeJobs[spec.id] = job
    }

    fun pauseDownload(modelId: String) {
        activeJobs[modelId]?.cancel()
    }

    suspend fun importModelFile(spec: WhisperModelSpec, uri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            pauseDownload(spec.id)
            val tempFile = File(modelsDir, "${spec.fileName}.import")
            val finalFile = File(modelsDir, spec.fileName)
            val partFile = File(modelsDir, "${spec.fileName}.part")
            try {
                updateStatus(spec.id) { it.copy(state = WhisperModelState.VERIFYING, errorMessage = null) }
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Unable to open selected model file.")
                input.use { stream ->
                    tempFile.outputStream().use { out ->
                        stream.copyTo(out, bufferSize = 64 * 1024)
                        out.flush()
                    }
                }

                if (!isValidGgmlFile(tempFile, expectedBytes = null)) {
                    tempFile.delete()
                    throw IOException("Selected file is not a valid Whisper GGML (.bin) model.")
                }

                if (partFile.exists()) partFile.delete()
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                prefs.edit().putBoolean("imported_${spec.id}", true).apply()

                updateStatus(spec.id) {
                    it.copy(
                        state = WhisperModelState.READY,
                        downloadedBytes = finalFile.length(),
                        totalBytes = finalFile.length(),
                        verifiedCheck = true,
                        isImported = true,
                        errorMessage = null
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                tempFile.delete()
                updateStatus(spec.id) {
                    it.copy(
                        state = WhisperModelState.ERROR,
                        errorMessage = t.message ?: "Import failed."
                    )
                }
                Result.failure(t)
            }
        }

    fun deleteModel(spec: WhisperModelSpec) {
        pauseDownload(spec.id)
        File(modelsDir, spec.fileName).delete()
        File(modelsDir, "${spec.fileName}.part").delete()
        prefs.edit().remove("imported_${spec.id}").remove("total_${spec.id}").apply()
        updateStatus(spec.id) {
            WhisperModelStatus(spec = spec)
        }
    }

    fun getReadyModelFile(modelId: String): File? {
        val spec = WhisperModelCatalog.models.firstOrNull { it.id == modelId } ?: return null
        val file = File(modelsDir, spec.fileName)
        return file.takeIf { it.exists() && isValidGgmlFile(it, expectedBytes = null) }
    }

    private fun isValidGgmlFile(file: File, expectedBytes: Long?): Boolean {
        if (!file.exists() || file.length() < 1024L * 1024L) return false
        if (expectedBytes != null && file.length() < (expectedBytes * 0.90).toLong()) return false
        // Verify GGML magic header ('lmgg' = 0x67676d6c little-endian).
        val header = ByteArray(4)
        return try {
            FileInputStream(file).use { input ->
                if (input.read(header) != 4) return false
            }
            header[0] == 0x6c.toByte() &&
                header[1] == 0x6d.toByte() &&
                header[2] == 0x67.toByte() &&
                header[3] == 0x67.toByte()
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateStatus(modelId: String, transform: (WhisperModelStatus) -> WhisperModelStatus) {
        _statuses.update { map ->
            val current = map[modelId] ?: return@update map
            map + (modelId to transform(current))
        }
    }

    companion object {
        private const val KEY_SELECTED_MODEL = "selected_model_id"
    }
}
