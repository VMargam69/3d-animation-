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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Offline Timeline Audio Track manager for DraftRig 3D:
 * - Imports local MP3/WAV/M4A via zero-permission SAF OpenDocument into app cache
 * - Decodes PCM-16 mono offline (WAV parser + Android MediaExtractor/MediaCodec) for waveform
 *   amplitude peaks AND 30 Hz Pro Lip-Sync viseme analysis
 * - Provides synchronized playback (play/pause/seek/volume/mute/release)
 * - Muxes compatible AAC/M4A audio track directly into exported MP4 files in VideoExporter
 */
class TimelineAudioManager {

    class DecodedPcm(
        val samples: ShortArray,
        val sampleRateHz: Int
    )

    private var mediaPlayer: MediaPlayer? = null
    private var preparedPath: String? = null

    fun prepareAndSync(track: AudioTrackData?, frameTimeMs: Long, isPlaying: Boolean) {
        val path = track?.localCachePath
        if (track == null || path.isNullOrBlank() || !File(path).exists()) {
            release()
            return
        }
        val existingMp = mediaPlayer
        val mp = if (preparedPath == path && existingMp != null) {
            existingMp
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

        val durationMs = runCatching { mp.duration.toLong() }.getOrElse {
            release()
            return
        }
        val targetMs = frameTimeMs.coerceIn(0L, (durationMs - 50L).coerceAtLeast(0L)).toInt()
        val currentlyPlaying = runCatching { mp.isPlaying }.getOrElse {
            release()
            return
        }
        if (isPlaying) {
            if (!currentlyPlaying) {
                runCatching {
                    mp.seekTo(targetMs)
                    mp.start()
                }
            } else {
                val curPos = runCatching { mp.currentPosition }.getOrNull()
                if (curPos != null && abs(curPos - targetMs) > 260) {
                    runCatching { mp.seekTo(targetMs) }
                }
            }
        } else if (currentlyPlaying) {
            runCatching { mp.pause() }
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
        private const val MAX_DECODED_MONO_SAMPLES = 4_800_000
        private const val MAX_CODEC_ITERATIONS = 200_000

        /**
         * Imports an offline audio file (MP3/WAV/M4A) from SAF URI into app-private storage,
         * reads its duration, decodes mono PCM-16 offline, and generates both a 96-bucket waveform
         * peak envelope and a 30 Hz Pro Lip-Sync viseme track.
         */
        fun importAudioFromUri(context: Context, uri: Uri): Result<AudioTrackData> = runCatching {
            val displayName = queryDisplayName(context, uri) ?: "Audio_${System.currentTimeMillis()}.mp3"
            val ext = displayName.substringAfterLast('.', "mp3").lowercase().take(5)
            val dir = File(context.filesDir, "audio_tracks").apply { mkdirs() }
            val outFile = File(dir, "track_${System.currentTimeMillis()}.$ext")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            } ?: error("Unable to read selected audio file")

            val decoded = decodePcm16Mono(outFile)
            val metaDurationMs = extractDurationMs(outFile)
            val decodedDurationMs = if (decoded != null && decoded.sampleRateHz > 0) {
                (decoded.samples.size.toLong() * 1000L) / decoded.sampleRateHz.toLong()
            } else {
                0L
            }
            val durationMs = maxOf(metaDurationMs, decodedDurationMs).coerceAtLeast(1000L)

            val peaks: List<Float>
            val lipSyncFrames: List<LipSyncFrame>
            if (decoded != null && decoded.samples.isNotEmpty()) {
                peaks = computePcm16WaveformPeaks(decoded.samples, bucketCount = 96)
                lipSyncFrames = NativeLipSyncBridge.analyzePcm16(
                    samples = decoded.samples,
                    sampleRateHz = decoded.sampleRateHz,
                    fps = ProLipSyncAnalyzer.DEFAULT_FPS
                ).map { it.toLegacyFrame() }
            } else {
                peaks = extractWaveformPeaks(outFile, bucketCount = 96)
                lipSyncFrames = emptyList()
            }

            AudioTrackData(
                uri = uri.toString(),
                localCachePath = outFile.absolutePath,
                displayName = displayName,
                durationMs = durationMs,
                volume = 1.0f,
                muted = false,
                driveAutoLipSync = true,
                waveformPeaks = peaks,
                lipSyncFrames = lipSyncFrames,
                lipSyncSampleRateHz = ProLipSyncAnalyzer.DEFAULT_FPS
            )
        }

        /**
         * Decodes a local WAV or compressed audio file (MP3/M4A/AAC/OGG) into a memory-bounded
         * mono PCM-16 [DecodedPcm] buffer offline. Returns null if decoding fails so callers can
         * gracefully fall back to waveform-only lip-sync.
         */
        fun decodePcm16Mono(file: File): DecodedPcm? {
            if (!file.exists() || file.length() <= 12L) return null
            decodeWavPcm16Mono(file)?.let { return it }
            return decodeCompressedPcm16Mono(file)
        }

        /**
         * Pure-Kotlin streaming RIFF/WAVE PCM decoder supporting 8/16/24-bit integer PCM and
         * 32-bit IEEE float WAV files with arbitrary metadata chunks before `fmt ` / `data`.
         */
        internal fun decodeWavPcm16Mono(file: File): DecodedPcm? = runCatching {
            FileInputStream(file).use { ins ->
                val header = ByteArray(12)
                if (readFully(ins, header, 12) < 12) return@runCatching null
                if (header[0] != 'R'.code.toByte() || header[1] != 'I'.code.toByte() ||
                    header[2] != 'F'.code.toByte() || header[3] != 'F'.code.toByte() ||
                    header[8] != 'W'.code.toByte() || header[9] != 'A'.code.toByte() ||
                    header[10] != 'V'.code.toByte() || header[11] != 'E'.code.toByte()
                ) {
                    return@runCatching null
                }

                var audioFormat = -1
                var numChannels = 1
                var sampleRate = 0
                var bitsPerSample = 0
                val chunkHdr = ByteArray(8)

                while (readFully(ins, chunkHdr, 8) == 8) {
                    val c0 = chunkHdr[0].toInt() and 0xFF
                    val c1 = chunkHdr[1].toInt() and 0xFF
                    val c2 = chunkHdr[2].toInt() and 0xFF
                    val c3 = chunkHdr[3].toInt() and 0xFF
                    val chunkSize = readLeInt(chunkHdr, 4).toLong() and 0xFFFFFFFFL

                    val isFmt = c0 == 'f'.code && c1 == 'm'.code && c2 == 't'.code && c3 == ' '.code
                    val isData = c0 == 'd'.code && c1 == 'a'.code && c2 == 't'.code && c3 == 'a'.code

                    if (isFmt) {
                        val readLen = chunkSize.coerceAtMost(65536L).toInt()
                        if (readLen < 16) return@runCatching null
                        val fmtBuf = ByteArray(readLen)
                        if (readFully(ins, fmtBuf, readLen) < 16) return@runCatching null
                        audioFormat = readLeUShort(fmtBuf, 0)
                        numChannels = readLeUShort(fmtBuf, 2).coerceIn(1, 8)
                        sampleRate = readLeInt(fmtBuf, 4).coerceIn(8000, 192000)
                        bitsPerSample = readLeUShort(fmtBuf, 14)
                        val remaining = chunkSize - readLen + (chunkSize and 1L)
                        if (remaining > 0L) skipFully(ins, remaining)
                    } else if (isData) {
                        if (sampleRate <= 0 || bitsPerSample <= 0) return@runCatching null
                        if (audioFormat != 1 && audioFormat != 3) return@runCatching null
                        val bytesPerSample = bitsPerSample / 8
                        val frameBytes = bytesPerSample * numChannels
                        if (frameBytes <= 0) return@runCatching null

                        val totalFrames = (chunkSize / frameBytes.toLong()).coerceAtLeast(0L)
                        if (totalFrames <= 0L) return@runCatching null

                        val stride = if (totalFrames > MAX_DECODED_MONO_SAMPLES) {
                            ((totalFrames + MAX_DECODED_MONO_SAMPLES - 1L) / MAX_DECODED_MONO_SAMPLES).toInt()
                                .coerceAtLeast(1)
                        } else {
                            1
                        }
                        val outCount = ((totalFrames + stride - 1L) / stride.toLong())
                            .coerceAtMost(MAX_DECODED_MONO_SAMPLES.toLong()).toInt()
                        val out = ShortArray(outCount)
                        var outIdx = 0
                        var frameCounter = 0L

                        val ioFramesPerChunk = (65536 / frameBytes).coerceAtLeast(256)
                        val ioBuf = ByteArray(ioFramesPerChunk * frameBytes)
                        var bytesRemaining = chunkSize

                        while (bytesRemaining >= frameBytes && outIdx < outCount) {
                            val toRead = minOf(bytesRemaining, ioBuf.size.toLong()).toInt()
                            val alignedToRead = (toRead / frameBytes) * frameBytes
                            if (alignedToRead <= 0) break
                            val actuallyRead = readFully(ins, ioBuf, alignedToRead)
                            if (actuallyRead < frameBytes) break
                            val framesInBuf = actuallyRead / frameBytes
                            bytesRemaining -= actuallyRead.toLong()

                            for (f in 0 until framesInBuf) {
                                if (frameCounter % stride == 0L && outIdx < outCount) {
                                    val base = f * frameBytes
                                    var sum = 0f
                                    for (ch in 0 until numChannels) {
                                        val off = base + ch * bytesPerSample
                                        val s = when {
                                            audioFormat == 1 && bitsPerSample == 16 -> {
                                                val lo = ioBuf[off].toInt() and 0xFF
                                                val hi = ioBuf[off + 1].toInt()
                                                ((hi shl 8) or lo).toShort().toFloat()
                                            }
                                            audioFormat == 1 && bitsPerSample == 8 -> {
                                                ((ioBuf[off].toInt() and 0xFF) - 128) * 256f
                                            }
                                            audioFormat == 1 && bitsPerSample == 24 -> {
                                                val b0 = ioBuf[off].toInt() and 0xFF
                                                val b1 = ioBuf[off + 1].toInt() and 0xFF
                                                val b2 = ioBuf[off + 2].toInt()
                                                val v24 = (b2 shl 16) or (b1 shl 8) or b0
                                                (v24 shr 8).toFloat()
                                            }
                                            audioFormat == 3 && bitsPerSample == 32 -> {
                                                val bits = readLeInt(ioBuf, off)
                                                (Float.fromBits(bits).coerceIn(-1f, 1f)) * 32767f
                                            }
                                            else -> 0f
                                        }
                                        sum += s
                                    }
                                    out[outIdx++] = (sum / numChannels.toFloat())
                                        .toInt()
                                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                        .toShort()
                                }
                                frameCounter++
                            }
                        }

                        val finalSamples = if (outIdx == out.size) out else out.copyOf(outIdx)
                        val effectiveRate = (sampleRate / stride).coerceAtLeast(8000)
                        return@runCatching if (finalSamples.isNotEmpty()) {
                            DecodedPcm(finalSamples, effectiveRate)
                        } else {
                            null
                        }
                    } else {
                        val toSkip = chunkSize + (chunkSize and 1L)
                        if (toSkip > 0L && !skipFully(ins, toSkip)) break
                    }
                }
                null
            }
        }.getOrNull()

        /**
         * Decodes compressed audio (MP3, M4A/AAC, OGG, FLAC) to mono PCM-16 via Android's
         * offline [MediaExtractor] + [MediaCodec] pipeline.
         */
        private fun decodeCompressedPcm16Mono(file: File): DecodedPcm? {
            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            var codecStarted = false
            return try {
                extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
                var audioTrackIdx = -1
                var trackFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIdx = i
                        trackFormat = fmt
                        break
                    }
                }
                if (audioTrackIdx < 0 || trackFormat == null) return null
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
                extractor.selectTrack(audioTrackIdx)

                var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                } else {
                    44100
                }
                var channelCount = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                } else {
                    1
                }

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(trackFormat, null, null, 0)
                codec.start()
                codecStarted = true

                val bufferInfo = MediaCodec.BufferInfo()
                val chunks = ArrayList<ShortArray>(64)
                var totalMonoSamples = 0
                var inputDone = false
                var outputDone = false
                var iterations = 0

                while (!outputDone && iterations < MAX_CODEC_ITERATIONS && totalMonoSamples < MAX_DECODED_MONO_SAMPLES) {
                    iterations++
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val pts = extractor.sampleTime.coerceAtLeast(0L)
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                val dup = outBuf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                dup.position(bufferInfo.offset)
                                dup.limit(bufferInfo.offset + bufferInfo.size)
                                val shortCount = bufferInfo.size / 2
                                val frameCount = shortCount / channelCount
                                val remainingCap = MAX_DECODED_MONO_SAMPLES - totalMonoSamples
                                val takeFrames = minOf(frameCount, remainingCap)
                                if (takeFrames > 0) {
                                    val mono = ShortArray(takeFrames)
                                    if (channelCount == 1) {
                                        for (i in 0 until takeFrames) {
                                            mono[i] = dup.short
                                        }
                                    } else {
                                        for (i in 0 until takeFrames) {
                                            var acc = 0
                                            for (ch in 0 until channelCount) {
                                                acc += dup.short.toInt()
                                            }
                                            mono[i] = (acc / channelCount).toShort()
                                        }
                                    }
                                    chunks.add(mono)
                                    totalMonoSamples += takeFrames
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 192000)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                            }
                        }
                    }
                }

                if (totalMonoSamples <= 0) return null
                val merged = ShortArray(totalMonoSamples)
                var offset = 0
                for (chunk in chunks) {
                    chunk.copyInto(merged, destinationOffset = offset)
                    offset += chunk.size
                }
                DecodedPcm(merged, sampleRate)
            } catch (_: Throwable) {
                null
            } finally {
                if (codecStarted) runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor?.release() }
            }
        }

        private fun readFully(ins: FileInputStream, dst: ByteArray, count: Int): Int {
            var total = 0
            while (total < count) {
                val n = ins.read(dst, total, count - total)
                if (n <= 0) break
                total += n
            }
            return total
        }

        private fun skipFully(ins: FileInputStream, bytes: Long): Boolean {
            var remaining = bytes
            while (remaining > 0L) {
                val skipped = ins.skip(remaining)
                if (skipped <= 0L) {
                    if (ins.read() < 0) return false
                    remaining--
                } else {
                    remaining -= skipped
                }
            }
            return true
        }

        private fun readLeUShort(buf: ByteArray, offset: Int): Int {
            return (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)
        }

        private fun readLeInt(buf: ByteArray, offset: Int): Int {
            return (buf[offset].toInt() and 0xFF) or
                ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                ((buf[offset + 3].toInt() and 0xFF) shl 24)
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
            val originalAudioFile = File(audioTrack.localCachePath)
            if (!originalAudioFile.exists()) return false

            var vExt: MediaExtractor? = null
            var aExt: MediaExtractor? = null
            var muxer: MediaMuxer? = null
            var tempAacFile: File? = null
            var muxerStarted = false
            var muxerStopped = false
            return try {
                vExt = MediaExtractor().apply { setDataSource(videoOnlyMp4.absolutePath) }
                var audioSourceFile = originalAudioFile
                var aTrackIdx = findAacTrackIndex(audioSourceFile)
                if (aTrackIdx < 0) {
                    // Offline PCM -> AAC encoding fallback so WAV/MP3/OGG/FLAC tracks mux cleanly into MP4
                    val decoded = decodePcm16Mono(originalAudioFile) ?: return false
                    val tmpFile = File.createTempFile("draftrig_aac_", ".m4a", outputMp4.parentFile ?: originalAudioFile.parentFile)
                    tempAacFile = tmpFile
                    val encodedOk = encodePcm16ToAacM4a(
                        pcm = decoded,
                        outputM4a = tmpFile,
                        maxDurationUs = maxDurationUs,
                        volume = audioTrack.volume.coerceIn(0f, 1f)
                    )
                    if (!encodedOk) return false
                    audioSourceFile = tmpFile
                    aTrackIdx = findAacTrackIndex(audioSourceFile)
                }
                if (aTrackIdx < 0) return false

                aExt = MediaExtractor().apply { setDataSource(audioSourceFile.absolutePath) }

                var vTrackIdx = -1
                for (i in 0 until vExt.trackCount) {
                    val mime = vExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        vTrackIdx = i; break
                    }
                }
                if (vTrackIdx < 0) return false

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
                runCatching { tempAacFile?.delete() }
            }
        }

        private fun findAacTrackIndex(file: File): Int {
            var ext: MediaExtractor? = null
            return try {
                ext = MediaExtractor().apply { setDataSource(file.absolutePath) }
                for (i in 0 until ext.trackCount) {
                    val mime = ext.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/mp4a") || mime.equals("audio/aac", ignoreCase = true)) {
                        return i
                    }
                }
                -1
            } catch (_: Throwable) {
                -1
            } finally {
                runCatching { ext?.release() }
            }
        }

        /**
         * Encodes a mono PCM-16 buffer offline into an AAC (`audio/mp4a-latm`) `.m4a` file bounded
         * strictly by [maxDurationUs] (supporting up to 5-minute / 18,000-frame exports).
         */
        private fun encodePcm16ToAacM4a(
            pcm: DecodedPcm,
            outputM4a: File,
            maxDurationUs: Long,
            volume: Float
        ): Boolean {
            if (pcm.samples.isEmpty() || pcm.sampleRateHz <= 0) return false
            val targetSr = pcm.sampleRateHz.coerceIn(16000, 48000)
            val maxSamples = ((maxDurationUs.coerceAtLeast(100_000L) / 1_000_000.0) * targetSr)
                .toLong().coerceIn(1L, pcm.samples.size.toLong()).toInt()
            var encoder: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var encoderStarted = false
            var muxerStarted = false
            var muxerStopped = false
            return try {
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, targetSr, 1).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                    setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                }
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                encoderStarted = true

                muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var trackIdx = -1
                val bufInfo = MediaCodec.BufferInfo()
                var samplePos = 0
                var inputDone = false
                var outputDone = false
                var iterations = 0

                while (!outputDone && iterations < MAX_CODEC_ITERATIONS) {
                    iterations++
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                inBuf.clear()
                                inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                val remaining = maxSamples - samplePos
                                if (remaining <= 0) {
                                    encoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val chunkSamples = minOf(remaining, inBuf.capacity() / 2)
                                    val ptsUs = (samplePos.toLong() * 1_000_000L) / targetSr.toLong()
                                    for (i in 0 until chunkSamples) {
                                        val scaled = (pcm.samples[samplePos + i] * volume)
                                            .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                        inBuf.putShort(scaled)
                                    }
                                    samplePos += chunkSamples
                                    encoder.queueInputBuffer(inIdx, 0, chunkSamples * 2, ptsUs, 0)
                                }
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(bufInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIdx = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && bufInfo.size > 0 && muxerStarted &&
                                (bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                outBuf.position(bufInfo.offset)
                                outBuf.limit(bufInfo.offset + bufInfo.size)
                                muxer.writeSampleData(trackIdx, outBuf, bufInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                if (muxerStarted) {
                    muxer.stop()
                    muxerStopped = true
                }
                outputM4a.exists() && outputM4a.length() > 0L
            } catch (_: Throwable) {
                false
            } finally {
                if (encoderStarted) runCatching { encoder?.stop() }
                runCatching { encoder?.release() }
                if (muxerStarted && !muxerStopped) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
            }
        }
    }
}
