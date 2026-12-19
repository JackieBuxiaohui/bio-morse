package biomorse.core.scheduler

import biomorse.core.morse.ChineseTelegraphEncoder
import biomorse.core.morse.MorseCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransmissionPlannerTest {

    private val timing = MorseTiming.DEFAULT

    @Test
    fun plansOneDigitAsFiveElementsWithExpectedTiming() {
        val plan = TransmissionPlanner.plan(listOf(listOf("0")), timing)

        // 数字 0 = "-----" = 5 个划
        assertEquals(5, plan.elements.size)
        assertTrue(plan.elements.all { it.element == '-' && it.bursts == 2 })
        assertTrue(plan.elements.all { it.code == "-----" })

        val first = plan.elements.first()
        assertEquals(timing.leadInMs, first.startMs)
        // 划 = 两声 + 内部间隔
        assertEquals(2 * timing.burstMs + timing.dashBurstGapMs, first.endMs - first.startMs)
        // 元素间隔 200ms
        assertEquals(
            first.endMs + timing.elementGapMs,
            plan.elements[1].startMs,
        )
        // 最后一个元素结束 = soundEndMs
        assertEquals(plan.elements.last().endMs, plan.soundEndMs)
    }

    @Test
    fun dotIsSingleBurstAndDashIsDoubleBurst() {
        // 数字 1 = ".----"
        val plan = TransmissionPlanner.plan(listOf(listOf("1")), timing)
        assertEquals(5, plan.elements.size)
        assertEquals('.', plan.elements[0].element)
        assertEquals(1, plan.elements[0].bursts)
        assertEquals(timing.burstMs, plan.elements[0].endMs - plan.elements[0].startMs)
        assertTrue(plan.elements.drop(1).all { it.element == '-' && it.bursts == 2 })
    }

    @Test
    fun symbolAndCharGapsAreInserted() {
        val encoder = ChineseTelegraphEncoder()
        val groups = encoder.encodeGroups("你好")
        assertEquals(2, groups.size)
        assertEquals(4, groups[0].size)

        val plan = TransmissionPlanner.plan(groups, timing)

        // 2 个汉字 × 4 个数字 × 5 个点划 = 40 个元素
        assertEquals(40, plan.elements.size)

        // 第一个汉字 4 位数字：找第 4 位数字的最后一个元素与第 5 位（「好」第一位）之间应插入 charGap
        val lastOfFirstChar = plan.elements[19]
        val firstOfSecondChar = plan.elements[20]
        assertEquals(lastOfFirstChar.endMs + timing.charGapMs, firstOfSecondChar.startMs)

        // 同一汉字内数字之间应插入 symbolGap
        val lastOfFirstDigit = plan.elements[4]
        val firstOfSecondDigit = plan.elements[5]
        assertEquals(lastOfFirstDigit.endMs + timing.symbolGapMs, firstOfSecondDigit.startMs)
    }

    @Test
    fun placeholderUsesQuestionMarkMorseCode() {
        val plan = TransmissionPlanner.plan(listOf(listOf("?")), timing)
        val expected = MorseCodec.encodeSymbol("?")
        assertEquals(expected.length, plan.elements.size)
        assertTrue(plan.elements.all { it.code == expected })
    }

    @Test
    fun unknownSymbolFallsBackToPlaceholderWithoutCrash() {
        val plan = TransmissionPlanner.plan(listOf(listOf("喵")), timing)
        assertEquals(MorseCodec.encodeSymbol("?").length, plan.elements.size)
    }

    @Test
    fun elementAtFindsCurrentOrLastElement() {
        val plan = TransmissionPlanner.plan(listOf(listOf("0")), timing)
        val first = plan.elements.first()
        assertEquals(first, plan.elementAt(first.startMs))
        assertEquals(first, plan.elementAt(first.endMs + 10))
        assertEquals(plan.elements.last(), plan.elementAt(plan.soundEndMs + 500))
    }

    @Test
    fun isBurstingAtDistinguishesBurstsFromGaps() {
        val plan = TransmissionPlanner.plan(listOf(listOf("0")), timing)
        val dash = plan.elements.first()
        assertTrue(plan.isBurstingAt(dash.startMs + 10))
        // 划内部第一声与第二声之间的静音
        val secondBurstStart = dash.startMs + timing.burstMs + timing.dashBurstGapMs
        assertFalse(plan.isBurstingAt(dash.startMs + timing.burstMs + 10))
        assertTrue(plan.isBurstingAt(secondBurstStart + 10))
        // 元素间隔
        assertFalse(plan.isBurstingAt(dash.endMs + 10))
    }

    @Test
    fun previewPlanHasOneDotThenOneDash() {
        val plan = TransmissionPlanner.previewPlan(timing)
        assertEquals(2, plan.elements.size)
        assertEquals('.', plan.elements[0].element)
        assertEquals(1, plan.elements[0].bursts)
        assertEquals('-', plan.elements[1].element)
        assertEquals(2, plan.elements[1].bursts)
    }

    @Test
    fun emptyGroupsProduceEmptyPlan() {
        val plan = TransmissionPlanner.plan(emptyList(), timing)
        assertTrue(plan.elements.isEmpty())
        assertEquals(timing.leadInMs, plan.soundEndMs)
        assertEquals(null, plan.elementAt(0))
    }
}