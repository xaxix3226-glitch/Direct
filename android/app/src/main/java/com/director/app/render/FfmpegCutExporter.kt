package com.director.app.render

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale

data class CutSegment(
    val id: String,
    val startSec: Double,
    val endSec: Double
) {
    val durationSec: Double
        get() = (endSec - startSec).coerceAtLeast(0.0)
}

object FfmpegCutExporter {

    fun export(
        inputFile: File,
        outputFile: File,
        segments: List<CutSegment>,
        hasAudio: Boolean,
        onProgress: (Float) -> Unit,
        onCompleted: (Result<File>, String) -> Unit
    ): Long {
        val totalOutMs = (segments.sumOf { it.durationSec } * 1000.0).toLong().coerceAtLeast(1L)

        val filterParts = mutableListOf<String>()
        val concatInputs = StringBuilder()

        segments.forEachIndexed { index, seg ->
            val s = formatSec(seg.startSec)
            val e = formatSec(seg.endSec)
            filterParts.add("[0:v]trim=start=$s:end=$e,setpts=PTS-STARTPTS[v$index]")
            concatInputs.append("[v$index]")
            if (hasAudio) {
                filterParts.add("[0:a]atrim=start=$s:end=$e,asetpts=PTS-STARTPTS[a$index]")
                concatInputs.append("[a$index]")
            }
        }

        val audioStreams = if (hasAudio) 1 else 0
        val outTags = if (hasAudio) "[vout][aout]" else "[vout]"
        filterParts.add(
            "${concatInputs}concat=n=${segments.size}:v=1:a=$audioStreams$outTags"
        )

        val args = mutableListOf(
            "-i", inputFile.absolutePath,
            "-filter_complex", filterParts.joinToString(";"),
            "-map", "[vout]"
        )
        if (hasAudio) {
            args.add("-map")
            args.add("[aout]")
        }
        args.addAll(
            listOf(
                "-c:v", "h264_mediacodec",
                "-b:v", "8M",
                "-pix_fmt", "yuv420p"
            )
        )
        if (hasAudio) {
            args.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
        }
        args.addAll(listOf("-movflags", "+faststart", "-y", outputFile.absolutePath))

        val logBuffer = StringBuilder()
        logBuffer.append("ffmpeg ").append(args.joinToString(" ")).append("\n\n")

        val session = FFmpegKit.executeWithArgumentsAsync(
            args.toTypedArray(),
            { completed ->
                val fullLog = logBuffer.toString() + "\n" + (completed.allLogsAsString ?: "")
                val rc = completed.returnCode
                when {
                    ReturnCode.isSuccess(rc) -> onCompleted(Result.success(outputFile), fullLog)
                    ReturnCode.isCancel(rc) -> {
                        if (outputFile.exists()) outputFile.delete()
                        onCompleted(Result.failure(InterruptedException("Cancelled")), fullLog)
                    }
                    else -> {
                        if (outputFile.exists()) outputFile.delete()
                        onCompleted(Result.failure(IllegalStateException("FFmpeg cut export failed.")), fullLog)
                    }
                }
            },
            { log -> logBuffer.append(log.message) },
            { stats ->
                val ratio = (stats.time.toFloat() / totalOutMs.toFloat()).coerceIn(0f, 0.99f)
                onProgress(ratio)
            }
        )

        return session.sessionId
    }

    private fun formatSec(value: Double): String {
        return String.format(Locale.US, "%.3f", value)
    }
}
