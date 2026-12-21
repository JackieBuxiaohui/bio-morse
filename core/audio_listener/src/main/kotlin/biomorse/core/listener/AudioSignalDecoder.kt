package biomorse.core.listener

import biomorse.core.morse.CharEncoder
import biomorse.core.morse.MorseCodec

/**
 * 逐帧喂入 (timestampMs, rms)，输出点划 / 摩斯码 / 整句事件。
 *
 * 纯 Kotlin、无 Android 依赖，便于单元测试；Android 侧由 MicListener 每 20ms 调一次 [onFrame]。
 *
 * 时序规则：
 * - 短促一声 = 点；两声间隔 <= dashGapMaxMs = 划；
 * - 点划之间静音 <= symbolGapMaxMs 视为同一摩斯码，超过则完成一个码；
 * - 完成后连续静音 >= finalizeSilenceMs 视为整句定稿。
 */
class AudioSignalDecoder(
    private val config: ListenerConfig = ListenerConfig(),
) {
    private var active = false
    private var burstStartMs = -1L
    private var lastAboveMs = -1L
    private var peakRms = 0.0

    /** 已结束、但还在等「第二声」来确认是划的单声。 */
    private var pendingSingleEndMs = -1L

    private val code = StringBuilder()
    private val symbols = ArrayList<String>()

    /** 最近一次有效发声结束时间，用于静音超时判断。 */
    private var lastBurstEndMs = -1L
    private var messageActive = false

    fun reset() {
        active = false
        burstStartMs = -1L
        lastAboveMs = -1L
        peakRms = 0.0
        pendingSingleEndMs = -1L
        code.setLength(0)
        symbols.clear()
        lastBurstEndMs = -1L
        messageActive = false
    }

    /** 当前是否正在接收一条消息（已检测到信号但尚未定稿）。 */
    val isDecoding: Boolean get() = messageActive || pendingSingleEndMs >= 0 || code.isNotEmpty()

    fun onFrame(timestampMs: Long, rms: Double): List<ListenerEvent> {
        val out = ArrayList<ListenerEvent>()

        // 迟滞门限：尚未触发时用固定 threshold；触发后要求 rms 维持在 peak * releaseRatio 以上，
        // 这样两声之间被混响/AGC 抬起来的间隔也能被判为断开，而不是粘成一整段。
        val onThreshold = if (active) {
            maxOf(config.threshold, peakRms * config.releaseRatio)
        } else {
            config.threshold
        }

        if (rms >= onThreshold) {
            if (!active) {
                active = true
                burstStartMs = timestampMs
                lastAboveMs = timestampMs
                peakRms = rms
            } else {
                lastAboveMs = timestampMs
                if (rms > peakRms) peakRms = rms
            }
        } else if (active && timestampMs - lastAboveMs >= config.releaseHangoverMs) {
            val endMs = lastAboveMs + config.frameMs
            active = false
            handleBurst(burstStartMs, endMs, peakRms, out)
        }

        if (!active) {
            // 单声静默超过 dashGapMaxMs 仍没有第二声 -> 是点
            if (pendingSingleEndMs >= 0 && timestampMs - pendingSingleEndMs >= config.dashGapMaxMs) {
                val dotEnd = pendingSingleEndMs
                pendingSingleEndMs = -1L
                appendElement('.', dotEnd, out)
            }

            // 点划之后静默超过 symbolGapMaxMs -> 完成一个摩斯码
            // （正在等第二声确认的单声可能属于下一个符号，不能这时收尾）
            if (pendingSingleEndMs < 0 &&
                code.isNotEmpty() &&
                lastBurstEndMs >= 0 &&
                timestampMs - lastBurstEndMs >= config.symbolGapMaxMs
            ) {
                completeCode(out)
            }

            // 整句静默超过 finalizeSilenceMs -> 定稿
            if (symbols.isNotEmpty() &&
                code.isEmpty() &&
                pendingSingleEndMs < 0 &&
                lastBurstEndMs >= 0 &&
                timestampMs - lastBurstEndMs >= config.finalizeSilenceMs
            ) {
                out += ListenerEvent.MessageFinalized(symbols.toList())
                symbols.clear()
                messageActive = false
                lastBurstEndMs = -1L
            }
        }

        return out
    }

    private fun handleBurst(
        startMs: Long,
        endMs: Long,
        peak: Double,
        out: MutableList<ListenerEvent>,
    ) {
        val duration = endMs - startMs
        if (duration < config.minBurstMs) {
            out += ListenerEvent.BurstDetected(
                startMs = startMs,
                endMs = endMs,
                peakRms = peak,
                ignored = true,
                reason = "too short (${duration}ms)",
            )
            return
        }
        if (duration > config.maxBurstMs) {
            out += ListenerEvent.BurstDetected(
                startMs = startMs,
                endMs = endMs,
                peakRms = peak,
                ignored = true,
                reason = "too long (${duration}ms)",
            )
            return
        }

        out += ListenerEvent.BurstDetected(
            startMs = startMs,
            endMs = endMs,
            peakRms = peak,
            ignored = false,
        )

        if (!messageActive) {
            messageActive = true
            out += ListenerEvent.SignalDetected(startMs)
        }

        // 先处理上一声：若间隔 <= dashGapMaxMs，这一声是划的第二声
        if (pendingSingleEndMs >= 0) {
            val gap = startMs - pendingSingleEndMs
            if (gap <= config.dashGapMaxMs) {
                pendingSingleEndMs = -1L
                appendElement('-', endMs, out)
                return
            }
            // 否则上一声是「点」
            val dotEnd = pendingSingleEndMs
            pendingSingleEndMs = -1L
            appendElement('.', dotEnd, out)
            if (gap > config.symbolGapMaxMs) {
                completeCode(out)
            }
        } else if (code.isNotEmpty() &&
            lastBurstEndMs >= 0 &&
            startMs - lastBurstEndMs > config.symbolGapMaxMs
        ) {
            // 上一声是划，且这一声距离它已经超过 symbolGap：先收掉旧码
            completeCode(out)
        }

        // 两声被混响粘成一段较长的声音，直接当划
        if (duration >= config.longBurstDashMinMs) {
            appendElement('-', endMs, out)
            return
        }

        // 暂存为单声，等下一声或静音超时决定是点还是划
        pendingSingleEndMs = endMs
    }

    private fun appendElement(element: Char, endMs: Long, out: MutableList<ListenerEvent>) {
        code.append(element)
        if (endMs > lastBurstEndMs) lastBurstEndMs = endMs
        out += ListenerEvent.ElementEmitted(element, code.toString())
    }

    private fun completeCode(out: MutableList<ListenerEvent>) {
        if (code.isEmpty()) return
        val codeStr = code.toString()
        val symbol = MorseCodec.decodeCode(codeStr)
        symbols += symbol ?: CharEncoder.PLACEHOLDER
        out += ListenerEvent.CodeCompleted(codeStr, symbol)
        code.setLength(0)
    }
}