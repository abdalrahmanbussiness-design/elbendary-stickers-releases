package com.elbendary.stickers

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

object AudioExtractor {

    fun extractAudioFromVideo(
        context: Context,
        videoUri: Uri,
        startMs: Long = 0L,
        endMs: Long = 10_000L
    ): File? {
        val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
        val outFile = File(audioDir, "vid_audio_${System.currentTimeMillis()}.m4a")

        val safeStartMs = startMs.coerceAtLeast(0L)
        val safeEndMs = endMs.coerceAtLeast(safeStartMs + 500L).coerceAtMost(safeStartMs + 10_000L)

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex == -1) return null
            val audioFormat = format ?: return null

            extractor.selectTrack(audioTrackIndex)
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val mux = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val writeTrack = mux.addTrack(audioFormat)
            mux.start()

            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            var baseTimeUs: Long = -1L

            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                val sampleTime = extractor.sampleTime
                if (sampleTime > endUs) break
                if (baseTimeUs < 0L) baseTimeUs = sampleTime
                info.presentationTimeUs = (sampleTime - baseTimeUs).coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                mux.writeSampleData(writeTrack, buffer, info)
                extractor.advance()
            }

            mux.stop()
            mux.release()
            muxer = null
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        } catch (e: Exception) {
            outFile.delete()
            null
        } finally {
            try { extractor.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }
}
