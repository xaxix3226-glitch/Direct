package com.director.app.model

data class WhisperModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeLabel: String,
    val expectedBytes: Long,
    val description: String,
    val isDefault: Boolean = false
)

enum class WhisperModelState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    READY,
    ERROR
}

data class WhisperModelStatus(
    val spec: WhisperModelSpec,
    val state: WhisperModelState = WhisperModelState.NOT_DOWNLOADED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.expectedBytes,
    val errorMessage: String? = null,
    val verifiedCheck: Boolean = false,
    val isImported: Boolean = false
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

object WhisperModelCatalog {
    const val BASE_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main"

    val models: List<WhisperModelSpec> = listOf(
        WhisperModelSpec(
            id = "tiny.en",
            displayName = "tiny.en",
            fileName = "ggml-tiny.en.bin",
            downloadUrl = "$BASE_URL/ggml-tiny.en.bin",
            approxSizeLabel = "75 MB",
            expectedBytes = 77_704_715L,
            description = "Fastest transcription, smallest download"
        ),
        WhisperModelSpec(
            id = "base.en",
            displayName = "base.en",
            fileName = "ggml-base.en.bin",
            downloadUrl = "$BASE_URL/ggml-base.en.bin",
            approxSizeLabel = "142 MB",
            expectedBytes = 147_964_211L,
            description = "Balanced speed and accuracy (default)",
            isDefault = true
        ),
        WhisperModelSpec(
            id = "small.en-q5_1",
            displayName = "small.en-q5_1",
            fileName = "ggml-small.en-q5_1.bin",
            downloadUrl = "$BASE_URL/ggml-small.en-q5_1.bin",
            approxSizeLabel = "190 MB",
            expectedBytes = 190_085_487L,
            description = "More accurate, quantized for smaller size"
        ),
        WhisperModelSpec(
            id = "small.en",
            displayName = "small.en",
            fileName = "ggml-small.en.bin",
            downloadUrl = "$BASE_URL/ggml-small.en.bin",
            approxSizeLabel = "470 MB",
            expectedBytes = 487_614_201L,
            description = "Most accurate, slowest"
        )
    )

    val defaultModelId: String = models.first { it.isDefault }.id
}
