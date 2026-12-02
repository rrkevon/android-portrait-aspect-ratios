package com.rozhaustech.orientationlab

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * MediaRecorder stores the camera clock (time since boot) as the picture time.
 * Players start at zero, so the clip looks frozen on the first frame.
 * This copies the file with each track's clock shifted so the first sample is at zero.
 */
internal object Mp4TimestampRebase {
    fun rebaseToZero(context: Context, uri: Uri): String {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val temp = File(context.cacheDir, "orientlab-rebase.mp4")
        try {
            extractor.setDataSource(context, uri, null)
            val trackCount = extractor.trackCount
            if (trackCount <= 0) return "rebase skipped: no tracks"
            if (temp.exists()) temp.delete()
            val created = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = created
            created.setOrientationHint(0)
            val map = IntArray(trackCount)
            var videoTrack = -1
            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) videoTrack = i
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.removeKey(MediaFormat.KEY_DURATION)
                }
                map[i] = created.addTrack(format)
            }
            created.start()
            for (i in 0 until trackCount) extractor.selectTrack(i)

            val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            val firstPts = LongArray(trackCount) { Long.MIN_VALUE }
            val lastPts = LongArray(trackCount) { -1L }
            val counts = IntArray(trackCount)
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                var pts = extractor.sampleTime
                if (firstPts[track] == Long.MIN_VALUE) firstPts[track] = pts
                pts -= firstPts[track]
                if (pts < 0L) pts = 0L
                if (pts <= lastPts[track]) pts = lastPts[track] + 1L
                lastPts[track] = pts
                var flags = 0
                if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                info.set(0, size, pts, flags)
                buffer.position(0)
                buffer.limit(size)
                created.writeSampleData(map[track], buffer, info)
                counts[track]++
                extractor.advance()
            }
            created.stop()
            created.release()
            muxer = null
            val videoSamples = if (videoTrack >= 0) counts[videoTrack] else 0
            if (videoSamples <= 0) {
                temp.delete()
                return "rebase skipped: no video samples (counts=${counts.joinToString()})"
            }
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                temp.inputStream().use { input -> input.copyTo(out) }
            } ?: return "rebase failed: could not rewrite recording"
            val shifted = if (videoTrack >= 0) firstPts[videoTrack] else 0L
            return "rebase ok videoSamples=$videoSamples shiftedUs=$shifted counts=${counts.joinToString()}"
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            if (temp.exists()) temp.delete()
        }
    }
}
