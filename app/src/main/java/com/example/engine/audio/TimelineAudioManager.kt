package com.example.engine.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import com.example.engine.model.AudioTrackData
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Offline Timeline Audio Track manager for DraftRig 3D:
 * - Imports local MP3/WAV/M4A via zero-permission SAF OpenDocument into app cache
 * - Extracts normalized waveform amplitude peaks for Timeline display AND real-time AUTO_LIP_SYNC
 * - Provides synchronized playback (play/pause/seek/volume/mute/release)
 * - Muxes compatible AAC/M4A audio track directly into exported MP4 files in VideoExporter
 */
class TimelineAudioManager {

    private var mediaPlayer: MediaPlayer? = null
    private var preparedPath: String? = null

    fun prepareAndSync(track: AudioTrackData?, frameTimeMs: Long, isPlaying: Boolean) {
        val path = track?.localCachePath
        if (track == null || path.isNullOrBlank() || !File(path).exists()) {
            release()
            return
        }
        val mp = if (preparedPath == path && mediaPlayer != null) {
            mediaPlayer!!
        } else {
            release()
            runCatching {
                MediaPlayer().apply {
                    setDataSource(path)
                    prepare()
                    preparedPath = path
                    mediaPlayer = this
                }
            }.getOrNull() ?: return
        }

        val gain = if (track.muted) 0f else track.volume.coerceIn(0f, 1f)
        runCatching { mp.setVolume(gain, gain) }

        val targetMs = frameTimeMs.coerceIn(0L, (mp.duration.toLong() - 50L).coerceAtLeast(0L)).toInt()
        if (isPlaying) {
            if (!mp.isPlaying) {
                runCatching {
                    mp.seekTo(targetMs)
                    mp.start()
                }
            } else if (abs(mp.currentPosition - targetMs) > 260) {
                runCatching { mp.seekTo(targetMs) }
            }
        } else {
            if (mp.isPlaying) {
                runCatching { mp.pause() }
            }
        }
    }

    fun pause() {
        runCatching {
            if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause()
        }
    }

    fun release() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        preparedPath = null
    }

    companion object {
        /**
         * Imports an offline audio file (MP3/WAV/M4A) from SAF URI into app-private storage,
         * reads its duration, and extracts a normalized 96-bucket waveform peak envelope.
         */
        fun importAudioFromUri(context: Context, uri: Uri): Result<AudioTrackData> = runCatching {
            val displayName = queryDisplayName(context, uri) ?: "Audio_${System.currentTimeMillis()}.mp3"
            val ext = displayName.substringAfterLast('.', "mp3").lowercase().take(5)
            val dir = File(context.filesDir, "audio_tracks").apply { mkdirs() }
            val outFile = File(dir, "track_${System.currentTimeMillis()}.$ext")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            } ?: error("Unable to read selected audio file")

            val durationMs = extractDurationMs(outFile).coerceAtLeast(1000L)
            val peaks = extractWaveformPeaks(outFile, bucketCount = 96)

            AudioTrackData(
                uri = uri.toString(),
                localCachePath = outFile.absolutePath,
                displayName = displayName,
                durationMs = durationMs,
                volume = 1.0f,
                muted = false,
                driveAutoLipSync = true,
                waveformPeaks = peaks
            )
        }

        /**
         * Pure-Kotlin PCM-16 amplitude bucket envelope extractor (used for WAV files and unit tests).
         */
        fun computePcm16WaveformPeaks(samples: ShortArray, bucketCount: Int = 64): List<Float> {
            val buckets = bucketCount.coerceIn(8, 256)
            if (samples.isEmpty()) return List(buckets) { 0f }
            val step = (samples.size.toFloat() / buckets.toFloat()).coerceAtLeast(1f)
            val out = ArrayList<Float>(buckets)
            var maxRms = 0.001f
            val rawRms = FloatArray(buckets)
            for (b in 0 until buckets) {
                val start = (b * step).toInt().coerceIn(0, samples.lastIndex)
                val end = ((b + 1) * step).toInt().coerceIn(start + 1, samples.size)
                var sumSq = 0.0
                for (i in start until end) {
                    val v = samples[i] / 32768.0
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
                rawRms[b] = rms
                if (rms > maxRms) maxRms = rms
            }
            for (b in 0 until buckets) {
                out.add((rawRms[b] / maxRms).coerceIn(0f, 1f))
            }
            return out
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? {
            return runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
        }

        private fun extractDurationMs(file: File): Long {
            val mmr = MediaMetadataRetriever()
            return try {
                mmr.setDataSource(file.absolutePath)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 3000L
            } catch (_: Throwable) {
                3000L
            } finally {
                runCatching { mmr.release() }
            }
        }

        private fun extractWaveformPeaks(file: File, bucketCount: Int): List<Float> {
            // Stream-bounded read (max 1 MB) to avoid OOM on large audio files while preserving WAV header check
            val data = runCatching {
                val len = file.length().coerceAtLeast(1L)
                val maxRead = minOf(len, 1_048_576L).toInt()
                file.inputStream().use { ins ->
                    val buf = ByteArray(maxRead)
                    var readTotal = 0
                    while (readTotal < maxRead) {
                        val n = ins.read(buf, readTotal, maxRead - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    buf.copyOf(readTotal)
                }
            }.getOrNull()

            if (data != null && data.size > 44 &&
                data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() &&
                data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte()
            ) {
                val sampleCount = ((data.size - 44) / 2).coerceAtMost(480_000)
                if (sampleCount > 0) {
                    val pcm = ShortArray(sampleCount)
                    for (i in 0 until sampleCount) {
                        val lo = data[44 + i * 2].toInt() and 0xFF
                        val hi = data[44 + i * 2 + 1].toInt()
                        pcm[i] = ((hi shl 8) or lo).toShort()
                    }
                    return computePcm16WaveformPeaks(pcm, bucketCount)
                }
            }

            // Fallback byte-energy envelope from bounded compressed stream (fast, never blocks UI on long MP3s)
            return if (data != null && data.isNotEmpty()) {
                val sampleLen = minOf(data.size, 512_000)
                val pcmApprox = ShortArray(sampleLen) { i -> ((data[i].toInt() - 128) * 200).toShort() }
                computePcm16WaveformPeaks(pcmApprox, bucketCount)
            } else {
                List(bucketCount) { i -> (0.25f + 0.55f * abs(kotlin.math.sin(i * 0.45))).toFloat() }
            }
        }

        /**
         * Muxes an existing AAC/M4A audio file cleanly alongside an exported H.264 video track into
         * [outputMp4]. Returns true if audio was muxed, or false if the audio format isn't directly
         * muxable by Android MediaMuxer (caller safely keeps the video-only MP4).
         */
        fun tryMuxAudioIntoMp4(
            videoOnlyMp4: File,
            audioTrack: AudioTrackData?,
            outputMp4: File,
            maxDurationUs: Long
        ): Boolean {
            if (audioTrack == null || audioTrack.muted || audioTrack.localCachePath.isNullOrBlank()) return false
            val audioFile = File(audioTrack.localCachePath)
            if (!audioFile.exists()) return false

            var vExt: MediaExtractor? = null
            var aExt: MediaExtractor? = null
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            var muxerStopped = false
            return try {
                vExt = MediaExtractor().apply { setDataSource(videoOnlyMp4.absolutePath) }
                aExt = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }

                var vTrackIdx = -1
                for (i in 0 until vExt.trackCount) {
                    val mime = vExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        vTrackIdx = i; break
                    }
                }
                var aTrackIdx = -1
                for (i in 0 until aExt.trackCount) {
                    val mime = aExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/mp4a") || mime.equals("audio/aac", ignoreCase = true)) {
                        aTrackIdx = i; break
                    }
                }
                if (vTrackIdx < 0 || aTrackIdx < 0) return false

                vExt.selectTrack(vTrackIdx)
                aExt.selectTrack(aTrackIdx)
                val vFmt = vExt.getTrackFormat(vTrackIdx)
                val aFmt = aExt.getTrackFormat(aTrackIdx)
                muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val outVideoTrack = muxer.addTrack(vFmt)
                val outAudioTrack = muxer.addTrack(aFmt)
                muxer.start()
                muxerStarted = true

                val vMax = if (vFmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) vFmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
                val aMax = if (aFmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) aFmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
                val bufSize = maxOf(1024 * 1024, maxOf(vMax, aMax)).coerceAtMost(4 * 1024 * 1024)
                val buf = ByteBuffer.allocate(bufSize)
                val info = MediaCodec.BufferInfo()

                fun mapSampleFlags(extractorFlags: Int): Int {
                    var flags = 0
                    if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                    }
                    if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                        flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                    }
                    return flags
                }

                // Copy video samples
                while (true) {
                    val size = vExt.readSampleData(buf, 0)
                    if (size < 0) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = vExt.sampleTime
                    info.flags = mapSampleFlags(vExt.sampleFlags)
                    muxer.writeSampleData(outVideoTrack, buf, info)
                    vExt.advance()
                }
                // Copy audio samples up to video duration
                while (true) {
                    val size = aExt.readSampleData(buf, 0)
                    if (size < 0) break
                    val pts = aExt.sampleTime
                    if (pts > maxDurationUs) break
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = pts
                    info.flags = mapSampleFlags(aExt.sampleFlags)
                    muxer.writeSampleData(outAudioTrack, buf, info)
                    aExt.advance()
                }
                muxer.stop()
                muxerStopped = true
                outputMp4.exists() && outputMp4.length() > 0L
            } catch (_: Throwable) {
                false
            } finally {
                if (muxerStarted && !muxerStopped) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                runCatching { vExt?.release() }
                runCatching { aExt?.release() }
            }
        }
    }
}
