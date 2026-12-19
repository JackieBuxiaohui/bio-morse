package biomorse.core.scheduler

import biomorse.core.morse.CharEncoder
import biomorse.core.morse.MorseCodec

/**
 * 时间轴上的一个摩斯元素（点或划）。
 *
 * @property startMs 元素开始时间（含开头 leadIn）
 * @property endMs 元素结束时间；划包含内部两声之间的间隔
 * @property bursts 1 = 点（单声），2 = 划（连续两声）
 * @property burstGapMs 划内部两声的间隔
 * @property code 该元素所属的完整摩斯码（例如 "-----"）
 * @property elementIndex 元素在 code 中的下标，用于 UI 高亮
 * @property symbol 该摩斯码对应的符号（数字 / 字母 / "?"）
 * @property element '.' 或 '-'
 */
data class ScheduledElement(
    val startMs: Long,
    val endMs: Long,
    val bursts: Int,
    val burstGapMs: Long,
    val code: String,
    val elementIndex: Int,
    val symbol: String,
    val element: Char,
)

/**
 * 一次完整发送的时间轴。
 */
data class TransmissionPlan(
    val elements: List<ScheduledElement>,
    /** 最后一个元素结束的时间（不含 FINISHING 的 tail）。 */
    val soundEndMs: Long,
    val timing: MorseTiming,
) {
    /** 给定时时刻正在或最近开始播放的元素；还没开始时返回 null。 */
    fun elementAt(timeMs: Long): ScheduledElement? =
        elements.lastOrNull { it.startMs <= timeMs }

    /** 给定时刻是否处在某一声短叫的发声区间内（用于音量条可视化）。 */
    fun isBurstingAt(timeMs: Long): Boolean {
        val el = elementAt(timeMs) ?: return false
        if (timeMs >= el.endMs) return false
        val offset = timeMs - el.startMs
        val period = timing.burstMs + el.burstGapMs
        for (b in 0 until el.bursts) {
            val s = b * period
            if (offset in s until (s + timing.burstMs)) return true
        }
        return false
    }
}

/**
 * 把「字符分组后的符号流」编排成发送时间轴。
 *
 * 分组约定：外层每个元素是一个字符（汉字 4 位数字，或未知字符 ["?"]）。
 */
object TransmissionPlanner {

    fun plan(
        groups: List<List<String>>,
        timing: MorseTiming = MorseTiming.DEFAULT,
    ): TransmissionPlan {
        val elements = ArrayList<ScheduledElement>()
        var cursor = timing.leadInMs
        val nonEmptyGroups = groups.filter { it.isNotEmpty() }

        for ((groupIndex, group) in nonEmptyGroups.withIndex()) {
            for ((symbolIndex, symbol) in group.withIndex()) {
                val code = morseCodeFor(symbol)
                for ((elementIndex, element) in code.withIndex()) {
                    val bursts = if (element == '-') 2 else 1
                    val duration = bursts * timing.burstMs +
                        (bursts - 1) * timing.dashBurstGapMs
                    val start = cursor
                    val end = start + duration
                    elements += ScheduledElement(
                        startMs = start,
                        endMs = end,
                        bursts = bursts,
                        burstGapMs = timing.dashBurstGapMs,
                        code = code,
                        elementIndex = elementIndex,
                        symbol = symbol,
                        element = element,
                    )
                    cursor = end
                    if (elementIndex < code.lastIndex) {
                        cursor += timing.elementGapMs
                    }
                }
                if (symbolIndex < group.lastIndex) {
                    cursor += timing.symbolGapMs
                }
            }
            if (groupIndex < nonEmptyGroups.lastIndex) {
                cursor += timing.charGapMs
            }
        }

        val endMs = elements.lastOrNull()?.endMs ?: timing.leadInMs
        return TransmissionPlan(elements = elements, soundEndMs = endMs, timing = timing)
    }

    /**
     * 试听方案：一声「点」+ 间隔 + 两声「划」。
     */
    fun previewPlan(timing: MorseTiming = MorseTiming.DEFAULT): TransmissionPlan {
        val dotDuration = timing.burstMs
        val dashDuration = timing.burstMs * 2 + timing.dashBurstGapMs
        val dotStart = timing.leadInMs
        val dashStart = dotStart + dotDuration + timing.symbolGapMs
        val dot = ScheduledElement(
            startMs = dotStart,
            endMs = dotStart + dotDuration,
            bursts = 1,
            burstGapMs = timing.dashBurstGapMs,
            code = ".",
            elementIndex = 0,
            symbol = ".",
            element = '.',
        )
        val dash = ScheduledElement(
            startMs = dashStart,
            endMs = dashStart + dashDuration,
            bursts = 2,
            burstGapMs = timing.dashBurstGapMs,
            code = "-",
            elementIndex = 0,
            symbol = "-",
            element = '-',
        )
        return TransmissionPlan(
            elements = listOf(dot, dash),
            soundEndMs = dash.endMs,
            timing = timing,
        )
    }

    private fun morseCodeFor(symbol: String): String =
        runCatching { MorseCodec.encodeSymbol(symbol) }
            .getOrElse { MorseCodec.encodeSymbol(CharEncoder.PLACEHOLDER) }
}