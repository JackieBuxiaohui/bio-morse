package biomorse.core.scheduler

/**
 * 声学摩斯协议的时序参数（毫秒）。
 *
 * 设计目标：让「点 / 划 / 数字间隔 / 汉字间隔 / 整句结束」在时间上拉开足够差距，
 * 手机扬声器 + 麦克风在 0.5–2 m 的室内环境能稳定区分。
 *
 * 划 = 连续两声短叫：第一声 + [dashBurstGapMs] + 第二声。
 */
data class MorseTiming(
    /** 开头留白，避免播放起始被截断。 */
    val leadInMs: Long = 160L,
    /** 单声短叫的时长（与 WAV burst 长度一致）。 */
    val burstMs: Long = 120L,
    /** 划内部两声之间的静音。 */
    val dashBurstGapMs: Long = 100L,
    /** 同一个数字摩斯码内，点划之间的静音。 */
    val elementGapMs: Long = 200L,
    /** 同一汉字电码内，数字与数字之间的静音。 */
    val symbolGapMs: Long = 460L,
    /** 两个汉字（四码组）之间的静音。 */
    val charGapMs: Long = 1000L,
    /** 发送完成后保持静默、等待回声消散的时长（FINISHING 状态）。 */
    val tailMs: Long = 2150L,
    /** 接收侧判定整句定稿所需的连续静音时长。 */
    val finalizeSilenceMs: Long = 2000L,
) {
    companion object {
        val DEFAULT: MorseTiming = MorseTiming()
    }
}