package biomorse.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import biomorse.core.listener.RmsMeter

/**
 * AudioRecord 录音循环：每 20ms 产出一帧 (timestampMs, 归一化 RMS)，回调在主线程。
 */
class MicListener(
    private val sampleRate: Int = 16000,
    private val onFrame: (timestampMs: Long, rms: Double) -> Unit,
    private val onError: (Throwable) -> Unit,
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    private var token: Any? = null

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        val myToken = Any()
        token = myToken

        val thread = Thread {
            var record: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf <= 0) throw IllegalStateException("设备不支持 ${sampleRate}Hz 录音")

                // 优先 VOICE_RECOGNITION：多数机型关闭 AGC/降噪，短促提示音电平更稳定；
                // 不支持时回退普通 MIC。
                val bufBytes = maxOf(minBuf * 2, sampleRate / 5 * 2)
                var rec: AudioRecord? = null
                for (source in intArrayOf(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.MIC,
                )) {
                    val candidate = AudioRecord(
                        source,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufBytes,
                    )
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        rec = candidate
                        break
                    }
                    candidate.release()
                }
                if (rec == null) throw IllegalStateException("麦克风初始化失败")
                record = rec
                rec.startRecording()
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("麦克风启动失败")
                }

                val chunkSize = sampleRate / 50 // 20ms
                val buffer = ShortArray(chunkSize)
                val meter = RmsMeter()
                var totalSamples = 0L

                while (token === myToken) {
                    val read = rec.read(buffer, 0, buffer.size)
                    if (read < 0) throw IllegalStateException("麦克风读取失败: $read")
                    if (read == 0) continue
                    val rms = meter.rms(buffer, read)
                    val ts = totalSamples * 1000L / sampleRate
                    totalSamples += read
                    mainHandler.post { if (token === myToken) onFrame(ts, rms) }
                }
            } catch (t: Throwable) {
                if (token === myToken) {
                    mainHandler.post { if (token === myToken) onError(t) }
                }
            } finally {
                try {
                    record?.stop()
                } catch (_: Throwable) {
                }
                try {
                    record?.release()
                } catch (_: Throwable) {
                }
            }
        }
        worker = thread
        thread.name = "bio-morse-rx"
        thread.start()
    }

    fun stop() {
        token = null
        worker?.interrupt()
        worker = null
    }
}