package biomorse.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 用 AudioTrack 流式播放 PCM；所有回调都切回主线程。
 */
class PcmTransmitter(private val sampleRate: Int) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    private var track: AudioTrack? = null
    private var token: Any? = null

    fun play(
        pcm: ShortArray,
        onProgress: (Float) -> Unit,
        onFinished: () -> Unit,
        onError: (Throwable) -> Unit,
    ) {
        stop()
        val myToken = Any()
        token = myToken
        val total = pcm.size
        if (total == 0) {
            mainHandler.post { if (token === myToken) onFinished() }
            return
        }

        val thread = Thread {
            var localTrack: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf <= 0) throw IllegalStateException("设备不支持 ${sampleRate}Hz 播放")

                val t = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf * 2, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                localTrack = t
                track = t
                if (t.state != AudioTrack.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioTrack 初始化失败")
                }

                t.play()
                var offset = 0
                val chunkSize = 1024
                while (offset < total && token === myToken) {
                    val n = minOf(chunkSize, total - offset)
                    val written = t.write(pcm, offset, n, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) throw IllegalStateException("AudioTrack 写入失败: $written")
                    if (written == 0) continue
                    offset += written
                    val progress = offset.toFloat() / total
                    mainHandler.post { if (token === myToken) onProgress(progress) }
                }

                if (token === myToken) {
                    val totalFrames = total.toLong()
                    val startWall = SystemClock.elapsedRealtime()
                    val maxWaitMs = total * 1000L / sampleRate + 800L
                    while (token === myToken) {
                        val head = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        if (head >= totalFrames) break
                        if (SystemClock.elapsedRealtime() - startWall > maxWaitMs) break
                        try {
                            Thread.sleep(15)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }

                if (token === myToken) {
                    mainHandler.post { if (token === myToken) onFinished() }
                }
            } catch (t: Throwable) {
                if (token === myToken) {
                    mainHandler.post { if (token === myToken) onError(t) }
                }
            } finally {
                try {
                    localTrack?.stop()
                } catch (_: Throwable) {
                }
                try {
                    localTrack?.release()
                } catch (_: Throwable) {
                }
                if (track === localTrack) track = null
            }
        }
        worker = thread
        thread.name = "bio-morse-tx"
        thread.start()
    }

    /** 停止当前播放（会取消回调）。 */
    fun stop() {
        token = null
        val t = track
        track = null
        try {
            t?.pause()
        } catch (_: Throwable) {
        }
        try {
            t?.flush()
        } catch (_: Throwable) {
        }
        try {
            t?.stop()
        } catch (_: Throwable) {
        }
        worker?.interrupt()
        worker = null
    }
}