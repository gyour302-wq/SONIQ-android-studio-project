package com.soniq.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.nio.ByteOrder

/** Decodes any Android-supported audio file to 16-bit interleaved stereo PCM using MediaCodec. */
object Decoder {
    data class Meta(val title: String, val durationSec: Double)

    class Format(val sampleRate: Int, val channels: Int, val estFrames: Long)

    fun meta(ctx: Context, uri: Uri): Meta {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"
            Meta(title, dur)
        } catch (e: Exception) { Meta(uri.lastPathSegment ?: "Audio", 0.0) } finally { r.release() }
    }

    /**
     * Blocking decode. [onFormat] is called once with the stream format and returns false to abort.
     * [onChunk] receives stereo interleaved PCM16 (array, frames) and returns false to abort.
     * Mono is duplicated to stereo; sources with more than 2 channels use their first two channels.
     */
    fun decode(ctx: Context, uri: Uri, onFormat: (Format) -> Boolean, onChunk: (ShortArray, Int) -> Boolean) {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) { ex.release(); throw IllegalArgumentException("No audio track in file") }
        ex.selectTrack(track)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        var announced = false
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var out = ShortArray(8192)
        var aborted = false

        try {
            while (!outputDone && !aborted) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = codec.outputFormat
                        rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    oi >= 0 -> {
                        if (info.size > 0) {
                            if (!announced) {
                                val cap = if (durUs > 0) (durUs * rate / 1_000_000L) + rate else 10L * 60 * rate
                                announced = true
                                if (!onFormat(Format(rate, ch, minOf(cap, 40L * 60 * rate)))) aborted = true
                            }
                            if (!aborted) {
                                // getOutputBuffer() already positions the buffer at info.offset with limit at offset+size
                                val sb = codec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                                val total = sb.remaining()
                                val frames = total / ch
                                if (out.size < frames * 2) out = ShortArray(frames * 2)
                                val tmp = ShortArray(total)
                                sb.get(tmp, 0, total)
                                for (f in 0 until frames) {
                                    val l = tmp[f * ch]
                                    out[2 * f] = l
                                    out[2 * f + 1] = if (ch > 1) tmp[f * ch + 1] else l
                                }
                                if (!onChunk(out, frames)) aborted = true
                            }
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            ex.release()
        }
    }
}
