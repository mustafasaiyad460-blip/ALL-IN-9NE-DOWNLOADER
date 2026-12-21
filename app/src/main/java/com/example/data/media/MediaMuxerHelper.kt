package com.example.data.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Fast, lossless on-device MP4 muxer built strictly on Android's native
 * MediaExtractor + MediaMuxer APIs (zero re-encoding, zero extra dependencies).
 * Combines a YouTube H.264 (avc1) adaptive video track with an AAC (mp4a) audio track
 * into a single universally playable MP4 file ready for Gallery & Downloads.
 */
object MediaMuxerHelper {
    private const val BUFFER_SIZE = 1024 * 1024 // 1 MB sample buffer

    fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean {
        if (!videoFile.exists() || videoFile.length() == 0L) return false
        if (!audioFile.exists() || audioFile.length() == 0L) return false

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false

        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIdx = findTrackIndex(videoExtractor, "video/")
            val audioTrackIdx = findTrackIndex(audioExtractor, "audio/")
            if (videoTrackIdx < 0 || audioTrackIdx < 0) {
                return false
            }

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIdx)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIdx)

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()
            started = true

            val maxInputVideo = videoFormat.getSafeMaxInputSize(BUFFER_SIZE)
            val maxInputAudio = audioFormat.getSafeMaxInputSize(BUFFER_SIZE)
            val buffer = ByteBuffer.allocate(maxOf(maxInputVideo, maxInputAudio, BUFFER_SIZE))
            val bufferInfo = MediaCodec.BufferInfo()

            copyTrack(videoExtractor, muxer, muxVideoTrack, buffer, bufferInfo)
            copyTrack(audioExtractor, muxer, muxAudioTrack, buffer, bufferInfo)

            muxer.stop()
            started = false
            outputFile.exists() && outputFile.length() > 1024L
        } catch (_: Exception) {
            runCatching { outputFile.delete() }
            false
        } finally {
            runCatching {
                if (started) muxer?.stop()
            }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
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
        bufferInfo: MediaCodec.BufferInfo
    ) {
        var lastPts = -1L
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val rawPts = extractor.sampleTime
            val safePts = if (rawPts < lastPts) lastPts + 1L else rawPts.coerceAtLeast(0L)
            lastPts = safePts

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = safePts
            bufferInfo.flags = extractor.sampleFlags

            muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    private fun MediaFormat.getSafeMaxInputSize(fallback: Int): Int = runCatching {
        if (containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(fallback)
        } else fallback
    }.getOrDefault(fallback)
}
