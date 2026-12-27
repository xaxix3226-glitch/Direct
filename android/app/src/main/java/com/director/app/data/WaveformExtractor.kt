package com.director.app.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs

data class WaveformResult(
    val peaks: List<Float>,
    val durationMillis: Long,
    val hasAudio: Boolean
)

object WaveformExtractor {

    /**
     * Samples audio evenly across the full duration so even hour-long videos extract quickly
     * without allocating large PCM buffers in memory.
     */
    suspend fun extract(
        context: Context,
        uri: Uri,
        bucketCount: Int = 180
    ): WaveformResult = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            var maxDurationUs = 0L

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    fmt.getLong(MediaFormat.KEY_DURATION)
                } else {
                    0L
                }
                if (dur > maxDurationUs) maxDurationUs = dur
                if (mime.startsWith("audio/") && audioTrackIndex == -1) {
                    audioTrackIndex = i
                    audioFormat = fmt
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null || maxDurationUs <= 0L) {
                return@withContext WaveformResult(
                    peaks = List(bucketCount) { 0.08f },
                    durationMillis = (maxDurationUs / 1000L).coerceAtLeast(0L),
                    hasAudio = false
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            val codec = MediaCodec.createDecoderByType(mime)
            val peaks = FloatArray(bucketCount)

            try {
                codec.configure(audioFormat, null, null, 0)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                val stepUs = (maxDurationUs / bucketCount).coerceAtLeast(1_000L)

                for (bucket in 0 until bucketCount) {
                    val targetUs = bucket * stepUs
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()

                    var bucketPeak = 0f
                    var decodedSamples = 0
                    var attempts = 0

                    while (decodedSamples < 256 && attempts < 8) {
                        attempts++
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                } else {
                                    codec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        sampleSize,
                                        extractor.sampleTime,
                                        0
                                    )
                                    extractor.advance()
                                }
                            }
                        }

                        val outIdx = codec.dequeueOutputBuffer(bufferInfo, 5_000L)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                while (shortBuf.hasRemaining() && decodedSamples < 512) {
                                    val amp = abs(shortBuf.get().toInt()) / 32768f
                                    if (amp > bucketPeak) bucketPeak = amp
                                    decodedSamples++
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }

                    peaks[bucket] = bucketPeak.coerceIn(0.05f, 1f)
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            val maxPeak = peaks.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
            val normalized = peaks.map { (it / maxPeak).coerceIn(0.06f, 1f) }
            WaveformResult(
                peaks = normalized,
                durationMillis = maxDurationUs / 1000L,
                hasAudio = true
            )
        } catch (_: Throwable) {
            WaveformResult(
                peaks = List(bucketCount) { 0.1f },
                durationMillis = 0L,
                hasAudio = false
            )
        } finally {
            runCatching { extractor.release() }
        }
    }
}
