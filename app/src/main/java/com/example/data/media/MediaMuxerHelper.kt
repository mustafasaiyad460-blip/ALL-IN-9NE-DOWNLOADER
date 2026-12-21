package com.example.data.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

data class MuxResult(
    val success: Boolean,
    val error: String? = null
)

/**
 * Hardened, lossless on-device media muxer built strictly on Android's native
 * MediaExtractor + MediaMuxer APIs (zero re-encoding, zero extra dependencies).
 *
 * - Supports MP4 (H.264/HEVC/AV1 + AAC) AND WebM (VP9 + Opus) for 4K/2K streams.
 * - Uses FileDescriptor data sources to avoid scoped-path quirks on custom Android ROMs.
 * - Masks MediaExtractor sample flags safely so partial/encrypted flag bits never crash muxing.
 * - Normalizes timestamps >= 0 and returns an explicit MuxResult with exact failure details.
 */
object MediaMuxerHelper {
    private const val MIN_BUFFER_SIZE = 1024 * 1024 // 1 MB sample buffer

    fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        useWebmContainer: Boolean = false
    ): MuxResult {
        if (!videoFile.exists() || videoFile.length() < 1024L) {
            return MuxResult(false, "Downloaded video stream is empty.")
        }
        if (!audioFile.exists() || audioFile.length() < 512L) {
            return MuxResult(false, "Downloaded audio stream is empty.")
        }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var videoFis: FileInputStream? = null
        var audioFis: FileInputStream? = null
        var muxer: MediaMuxer? = null
        var started = false

        return try {
            videoFis = FileInputStream(videoFile)
            audioFis = FileInputStream(audioFile)
            videoExtractor.setDataSource(videoFis.fd)
            audioExtractor.setDataSource(audioFis.fd)

            val videoTrackIdx = findTrackIndex(videoExtractor, "video/")
            val audioTrackIdx = findTrackIndex(audioExtractor, "audio/")
            if (videoTrackIdx < 0) {
                return MuxResult(false, "No readable video track found in stream.")
            }
            if (audioTrackIdx < 0) {
                return MuxResult(false, "No readable audio track found in stream.")
            }

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIdx)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIdx)
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()

            if (outputFile.exists()) outputFile.delete()
            val outputFormat = if (useWebmContainer) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)

            val muxVideoTrack = try {
                muxer.addTrack(videoFormat)
            } catch (e: Exception) {
                return MuxResult(false, "Unsupported video codec ($videoMime): ${e.message}")
            }

            val muxAudioTrack = try {
                muxer.addTrack(audioFormat)
            } catch (e: Exception) {
                return MuxResult(false, "Unsupported audio codec ($audioMime): ${e.message}")
            }

            muxer.start()
            started = true

            val maxInputVideo = videoFormat.getSafeMaxInputSize(MIN_BUFFER_SIZE)
            val maxInputAudio = audioFormat.getSafeMaxInputSize(MIN_BUFFER_SIZE)
            val buffer = ByteBuffer.allocate(maxOf(maxInputVideo, maxInputAudio, MIN_BUFFER_SIZE))
            val bufferInfo = MediaCodec.BufferInfo()

            val videoSamples = copyTrack(
                extractor = videoExtractor,
                muxer = muxer,
                muxTrackIndex = muxVideoTrack,
                buffer = buffer,
                bufferInfo = bufferInfo,
                enforceMonotonic = false
            )
            if (videoSamples == 0) {
                return MuxResult(false, "Video stream contained no readable frames.")
            }

            copyTrack(
                extractor = audioExtractor,
                muxer = muxer,
                muxTrackIndex = muxAudioTrack,
                buffer = buffer,
                bufferInfo = bufferInfo,
                enforceMonotonic = true
            )

            muxer.stop()
            started = false
            if (outputFile.exists() && outputFile.length() > 1024L) {
                MuxResult(true)
            } else {
                MuxResult(false, "Merged output file was empty.")
            }
        } catch (e: Exception) {
            runCatching { outputFile.delete() }
            MuxResult(false, e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching {
                if (started) muxer?.stop()
            }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { videoFis?.close() }
            runCatching { audioFis?.close() }
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) {
                return i
            }
        }
        return -1
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo,
        enforceMonotonic: Boolean
    ): Int {
        var count = 0
        var lastPts = 0L
        var basePtsOffset: Long? = null

        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val rawPts = extractor.sampleTime
            if (basePtsOffset == null) {
                basePtsOffset = if (rawPts < 0L) rawPts else 0L
            }
            val shiftedPts = (rawPts - basePtsOffset).coerceAtLeast(0L)
            val safePts = if (enforceMonotonic) {
                if (count > 0 && shiftedPts <= lastPts) lastPts + 1L else shiftedPts
            } else {
                shiftedPts
            }
            lastPts = safePts

            // Only carry the KEY_FRAME flag; other MediaExtractor flags crash MediaMuxer on Android 10+
            val rawFlags = extractor.sampleFlags
            val safeFlags = if ((rawFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = safePts
            bufferInfo.flags = safeFlags

            muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
            count++
            extractor.advance()
        }
        return count
    }

    private fun MediaFormat.getSafeMaxInputSize(fallback: Int): Int = runCatching {
        if (containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(fallback)
        } else fallback
    }.getOrDefault(fallback)
}
