package biomorse.core.listener

import biomorse.core.scheduler.MorseTiming

/**
 * 接收侧识别参数（毫秒 / 归一化 RMS 阈值）。
 *
 * 默认值与 [MorseTiming.DEFAULT] 对齐：点划间隔 200ms、数字间隔 460ms，
 * 取中点 330ms 作为「同一个摩斯码」与「换下一个摩斯码」的分界。
 */
data class ListenerConfig(
    /**
     * 归一化 RMS 超过该值视为有声。
     * 安静室内收音底噪约 0.000–0.002，手机音量 70–80%、相距 60cm 时 700Hz 提示音约 0.015–0.025，
     * 因此取 0.008（约比 60cm 信号低 6–10dB），既覆盖 60cm 又不至于被底噪误触发。
     */
    val threshold: Double = 0.008,
    /** 短于该时长的脉冲视为噪声丢弃。 */
    val minBurstMs: Long = 40L,
    /** 长于该时长的连续有声视为环境噪声丢弃。 */
    val maxBurstMs: Long = 500L,
    /** 单次连续有声超过该时长时，直接判为划（两声被混响粘连成一段时兜底）。 */
    val longBurstDashMinMs: Long = 200L,
    /**
     * 发声期间的回落门限系数：rms 低于 peakRms * 该系数（且不低于 threshold）就视为声音开始回落。
     * 用来把「划」内部被混响/AGC 抬高的 100ms 间隔重新切开，默认 0.30。
     */
    val releaseRatio: Double = 0.30,
    /** 帧步长（与 Android 侧 20ms 一帧的采样块对应）。 */
    val frameMs: Long = 20L,
    /** 低于阈值后需要持续这么久才判定一声结束（防抖）。 */
    val releaseHangoverMs: Long = 40L,
    /** 两声间隔不超过该值 = 同一划；超过 = 上一声是点。 */
    val dashGapMaxMs: Long = 170L,
    /** 点划间隔超过该值 = 当前摩斯码结束。 */
    val symbolGapMaxMs: Long = 330L,
    /** 连续静音超过该值 = 整句定稿。 */
    val finalizeSilenceMs: Long = 2000L,
) {
    companion object {
        fun fromTiming(timing: MorseTiming = MorseTiming.DEFAULT): ListenerConfig = ListenerConfig(
            dashGapMaxMs = timing.dashBurstGapMs + 70L,
            symbolGapMaxMs = (timing.elementGapMs + timing.symbolGapMs) / 2L,
            finalizeSilenceMs = timing.finalizeSilenceMs,
        )
    }
}