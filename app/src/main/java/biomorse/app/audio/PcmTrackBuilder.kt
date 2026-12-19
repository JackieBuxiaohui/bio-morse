package biomorse.app.audio

import biomorse.core.scheduler.MorseTiming
import biomorse.core.scheduler.TransmissionPlan

/**
 * 把发送时间轴 + 单声素材合成为一整段 PCM，保证每个点划落在精确的采样位置上。
 */
class PcmTrackBuilder(private val sampleRate: Int) {

    fun build(plan: TransmissionPlan, clip: PcmClip, timing: MorseTiming): ShortArray {
        require(clip.sampleRate == sampleRate) {
            "音效采样率 ${clip.sampleRate}Hz 与播放采样率 ${sampleRate}Hz 不一致"
        }
        val totalSamples = maxOf(
            1,
            ((plan.soundEndMs * sampleRate) / 1000L).toInt(),
        )
        val out = ShortArray(totalSamples)
        val burstPeriodMs = timing.burstMs + timing.dashBurstGapMs

        for (element in plan.elements) {
            for (b in 0 until element.bursts) {
                val burstStartMs = element.startMs + b * burstPeriodMs
                val offset = ((burstStartMs * sampleRate) / 1000L).toInt()
                if (offset >= totalSamples) continue
                val count = minOf(clip.samples.size, totalSamples - offset)
                System.arraycopy(clip.samples, 0, out, offset, count)
            }
        }
        return out
    }
}