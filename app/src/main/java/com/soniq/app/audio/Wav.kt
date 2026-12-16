package com.soniq.app.audio

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal 16-bit PCM WAV writer (stereo interleaved input). */
object Wav {
    fun write(out: OutputStream, pcm: ShortArray, frames: Int, rate: Int) {
        val dataBytes = frames.toLong() * 4
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
        h.put("data".toByteArray()).putInt(dataBytes.toInt())
        out.write(h.array())
        val chunk = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        val total = frames * 2
        while (i < total) {
            chunk.clear()
            val n = minOf(total - i, chunk.capacity() / 2)
            for (k in 0 until n) chunk.putShort(pcm[i + k])
            out.write(chunk.array(), 0, n * 2)
            i += n
        }
        out.flush()
    }
}
