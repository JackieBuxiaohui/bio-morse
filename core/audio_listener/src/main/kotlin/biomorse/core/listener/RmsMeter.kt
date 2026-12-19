package biomorse.core.listener

import kotlin.math.sqrt

/**
 * 一阶高通滤波器，去掉直流和低频环境嗡声，降低误触发。
 */
class HighPassFilter(private val alpha: Double = 0.97) {
    private var prevInput = 0.0
    private var prevOutput = 0.0

    fun process(sample: Short): Double {
        val x = sample / 32768.0
        val y = alpha * (prevOutput + x - prevInput)
        prevInput = x
        prevOutput = y
        return y
    }

    fun reset() {
        prevInput = 0.0
        prevOutput = 0.0
    }
}

/**
 * 把 PCM16 块换算成 0..1 的归一化 RMS，带高通滤波状态。
 */
class RmsMeter(private val filter: HighPassFilter = HighPassFilter()) {
    fun rms(samples: ShortArray, length: Int = samples.size): Double {
        if (length <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until length) {
            val y = filter.process(samples[i])
            sum += y * y
        }
        return sqrt(sum / length)
    }

    fun reset() = filter.reset()
}