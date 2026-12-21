package biomorse.core.listener

import biomorse.core.morse.ChineseTelegraphEncoder
import biomorse.core.scheduler.MorseTiming
import biomorse.core.scheduler.TransmissionPlan
import biomorse.core.scheduler.TransmissionPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSignalDecoderTest {

    private val timing = MorseTiming.DEFAULT
    private val config = ListenerConfig.fromTiming(timing)
    private val encoder = ChineseTelegraphEncoder()

    /**
     * 把发送时间轴改写成 20ms 一帧的 RMS 序列，模拟对方手机发出的声音被麦克风拾取。
     */
    private fun simulate(
        plan: TransmissionPlan,
        trailingSilenceMs: Long = timing.finalizeSilenceMs + 300,
        amplitude: Double = 0.35,
    ): List<ListenerEvent> {
        val decoder = AudioSignalDecoder(config)
        val voicedRanges = ArrayList<LongRange>()
        for (el in plan.elements) {
            for (b in 0 until el.bursts) {
                val start = el.startMs + b * (timing.burstMs + el.burstGapMs)
                voicedRanges += start until (start + timing.burstMs)
            }
        }
        val events = ArrayList<ListenerEvent>()
        val step = config.frameMs
        val maxT = plan.soundEndMs + trailingSilenceMs
        var t = 0L
        while (t <= maxT) {
            val center = t + step / 2
            val voiced = voicedRanges.any { center in it }
            val rms = if (voiced) amplitude else 0.001
            events += decoder.onFrame(t, rms)
            t += step
        }
        return events
    }

    @Test
    fun decodesSingleZeroDigit() {
        val plan = TransmissionPlanner.plan(listOf(listOf("0")), timing)
        val events = simulate(plan)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(5, elements.size)
        assertTrue(elements.all { it.element == '-' })
        assertEquals("-----", elements.last().code)

        val codes = events.filterIsInstance<ListenerEvent.CodeCompleted>()
        assertEquals(1, codes.size)
        assertEquals("-----", codes[0].code)
        assertEquals("0", codes[0].symbol)

        val messages = events.filterIsInstance<ListenerEvent.MessageFinalized>()
        assertEquals(1, messages.size)
        assertEquals(listOf("0"), messages[0].symbols)
        assertEquals(1, events.filterIsInstance<ListenerEvent.SignalDetected>().size)
    }

    @Test
    fun decodesLowLevelSignalAround60Cm() {
        // 60cm、70–80% 音量时实测峰值约 0.015–0.025，默认门限 0.008 应能完整解出
        val plan = TransmissionPlanner.plan(listOf(listOf("H", "A")), timing)
        val events = simulate(plan, amplitude = 0.018)
        val message = events.filterIsInstance<ListenerEvent.MessageFinalized>().single()
        assertEquals(listOf("H", "A"), message.symbols)
    }

    @Test
    fun decodesDigitsOneThroughFour() {
        // 01234：覆盖 1 个点 + 4 个划、2 点 3 划、3 点 2 划、4 点 1 划、全点
        val plan = TransmissionPlanner.plan(listOf(listOf("0", "1", "2", "3", "4")), timing)
        val events = simulate(plan)
        val message = events.filterIsInstance<ListenerEvent.MessageFinalized>().single()
        assertEquals(listOf("0", "1", "2", "3", "4"), message.symbols)
    }

    @Test
    fun roundTripsChineseWordThroughAirProtocol() {
        // 你 = 0132，好 = 1170
        val plan = TransmissionPlanner.plan(encoder.encodeGroups("你好"), timing)
        val events = simulate(plan)
        val message = events.filterIsInstance<ListenerEvent.MessageFinalized>().single()
        assertEquals(listOf("0", "1", "3", "2", "1", "1", "7", "0"), message.symbols)
        assertEquals("你好", encoder.decode(message.symbols))
    }

    @Test
    fun roundTripsSentenceWithPlaceholder() {
        val plan = TransmissionPlanner.plan(encoder.encodeGroups("你好喵"), timing)
        val events = simulate(plan)
        val message = events.filterIsInstance<ListenerEvent.MessageFinalized>().single()
        assertEquals("你好?", encoder.decode(message.symbols))
    }

    @Test
    fun ignoresTooShortClickNoise() {
        val decoder = AudioSignalDecoder(config)
        // 只响 20ms 的咔嗒声
        val events = ArrayList<ListenerEvent>()
        events += decoder.onFrame(0, 0.4)
        for (t in 20L..600L step 20L) events += decoder.onFrame(t, 0.001)

        val bursts = events.filterIsInstance<ListenerEvent.BurstDetected>()
        assertEquals(1, bursts.size)
        assertTrue(bursts[0].ignored)
        assertEquals("too short (20ms)", bursts[0].reason)
        assertTrue(events.filterIsInstance<ListenerEvent.CodeCompleted>().isEmpty())
        assertTrue(events.filterIsInstance<ListenerEvent.MessageFinalized>().isEmpty())
    }

    @Test
    fun ignoresLongContinuousNoise() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        // 连续 800ms 的噪声
        for (t in 0L..800L step 20L) events += decoder.onFrame(t, 0.2)
        for (t in 820L..2500L step 20L) events += decoder.onFrame(t, 0.001)

        val bursts = events.filterIsInstance<ListenerEvent.BurstDetected>()
        assertEquals(1, bursts.size)
        assertTrue(bursts[0].ignored)
        assertTrue(bursts[0].reason!!.startsWith("too long"))
        assertTrue(events.filterIsInstance<ListenerEvent.SignalDetected>().isEmpty())
    }

    @Test
    fun twoBurstsWithShortGapBecomeDash() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        fun feed(fromMs: Long, toMs: Long, rms: Double) {
            var t = fromMs
            while (t < toMs) {
                events += decoder.onFrame(t, rms)
                t += 20L
            }
        }
        // 0-120ms 第一声，220-340ms 第二声（间隔 100ms），之后静音
        feed(0, 120, 0.4)
        feed(120, 220, 0.001)
        feed(220, 340, 0.4)
        feed(340, 2500, 0.001)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(1, elements.size)
        assertEquals('-', elements[0].element)
        assertEquals("-", elements[0].code)
    }

    @Test
    fun singleBurstBecomesDotAfterGapTimeout() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        fun feed(fromMs: Long, toMs: Long, rms: Double) {
            var t = fromMs
            while (t < toMs) {
                events += decoder.onFrame(t, rms)
                t += 20L
            }
        }
        feed(0, 120, 0.4)
        feed(120, 600, 0.001)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(1, elements.size)
        assertEquals('.', elements[0].element)
    }

    @Test
    fun mergedDashAround240msIsStillDash() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        for (t in 0L until 240L step 20L) events += decoder.onFrame(t, 0.3)
        for (t in 240L..2500L step 20L) events += decoder.onFrame(t, 0.001)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(1, elements.size)
        assertEquals('-', elements[0].element)
    }

    @Test
    fun singleBurstAround160msIsStillDot() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        for (t in 0L until 160L step 20L) events += decoder.onFrame(t, 0.3)
        for (t in 160L..2500L step 20L) events += decoder.onFrame(t, 0.001)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(1, elements.size)
        assertEquals('.', elements[0].element)
    }

    @Test
    fun echoRaisedGapIsSplitByReleaseRatio() {
        val decoder = AudioSignalDecoder(config)
        val events = ArrayList<ListenerEvent>()
        fun feed(range: LongRange, rms: Double) {
            var t = range.first
            while (t <= range.last) {
                events += decoder.onFrame(t, rms)
                t += 20L
            }
        }
        // 第一声 0-100ms 峰值 0.4；间隔 120-200ms 被混响抬到 0.08（高于绝对门限 0.03 但低于 0.4*0.30=0.12）；第二声 220-320ms
        feed(0L..80L, 0.4)
        feed(100L..200L, 0.08)
        feed(220L..300L, 0.4)
        feed(320L..2500L, 0.001)

        val elements = events.filterIsInstance<ListenerEvent.ElementEmitted>()
        assertEquals(1, elements.size)
        assertEquals('-', elements[0].element)
    }

    @Test
    fun resetClearsPartialState() {
        val decoder = AudioSignalDecoder(config)
        decoder.onFrame(0, 0.4)
        decoder.reset()
        assertFalse(decoder.isDecoding)
        val events = ArrayList<ListenerEvent>()
        for (t in 20L..2500L step 20L) events += decoder.onFrame(t, 0.001)
        assertTrue(events.isEmpty())
    }
}