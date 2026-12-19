package biomorse.app.audio

import android.content.Context
import androidx.annotation.RawRes

data class PcmClip(
    val sampleRate: Int,
    val samples: ShortArray,
) {
    val durationMs: Long get() = if (sampleRate <= 0) 0L else samples.size * 1000L / sampleRate
}

/**
 * 极简 WAV（PCM16 单声道）解析器，用于读取 res/raw 下的短叫声素材。
 */
object WavReader {

    fun read(context: Context, @RawRes resId: Int): PcmClip {
        val bytes = context.resources.openRawResource(resId).use { it.readBytes() }
        return parse(bytes)
    }

    fun parse(bytes: ByteArray): PcmClip {
        require(bytes.size >= 44) { "WAV 文件过短" }
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "不是 RIFF/WAV 文件" }
        require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "不是 WAVE 文件" }

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = littleEndianInt(bytes, pos + 4)
            val body = pos + 8
            when (chunkId) {
                "fmt " -> {
                    audioFormat = littleEndianShort(bytes, body)
                    channels = littleEndianShort(bytes, body + 2)
                    sampleRate = littleEndianInt(bytes, body + 4)
                    bitsPerSample = littleEndianShort(bytes, body + 14)
                }
                "data" -> {
                    dataOffset = body
                    dataSize = minOf(chunkSize, bytes.size - body)
                    break
                }
            }
            pos = body + chunkSize + (chunkSize and 1)
        }

        require(audioFormat == 1) { "只支持未压缩 PCM WAV，实际 format=$audioFormat" }
        require(channels == 1) { "只支持单声道，实际 channels=$channels" }
        require(bitsPerSample == 16) { "只支持 16bit PCM，实际 bits=$bitsPerSample" }
        require(dataOffset >= 0 && dataSize >= 2) { "WAV 缺少 data 块" }

        val sampleCount = dataSize / 2
        val samples = ShortArray(sampleCount) { i ->
            val lo = bytes[dataOffset + i * 2].toInt() and 0xFF
            val hi = bytes[dataOffset + i * 2 + 1].toInt() shl 8
            (hi or lo).toShort()
        }
        return PcmClip(sampleRate = sampleRate, samples = samples)
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun littleEndianShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}