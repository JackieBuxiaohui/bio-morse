package biomorse.core.morse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseTelegraphEncoderTest {

    private val table = TelegraphTable.default
    private val encoder = ChineseTelegraphEncoder(table)

    @Test
    fun tableLoadsExpectedSizeAndKnownCodes() {
        assertEquals(7077, table.size)
        assertEquals("0132", table.codeOf('你'))
        assertEquals("1170", table.codeOf('好'))
        assertEquals("0022", table.codeOf('中'))
        assertEquals("0948", table.codeOf('国'))
        assertEquals("2053", table.codeOf('我'))
        assertEquals("0001", table.codeOf('一'))
        assertEquals('你', table.charOf("0132"))
        assertEquals('好', table.charOf("1170"))
    }

    @Test
    fun encodesChineseToFourDigitsPerChar() {
        assertEquals(
            listOf("0", "1", "3", "2", "1", "1", "7", "0"),
            encoder.encode("你好")
        )
        assertEquals(
            listOf("0", "0", "2", "2", "0", "9", "4", "8"),
            encoder.encode("中国")
        )
    }

    @Test
    fun decodesDigitsBackToChinese() {
        assertEquals("你好", encoder.decode(listOf("0", "1", "3", "2", "1", "1", "7", "0")))
        assertEquals("中国", encoder.decode(listOf("0", "0", "2", "2", "0", "9", "4", "8")))
        assertEquals("世界", encoder.decode(encoder.encode("世界")))
    }

    @Test
    fun roundTripsChinesePhrase() {
        val phrase = "你好中国"
        assertEquals(phrase, encoder.decode(encoder.encode(phrase)))
    }

    @Test
    fun ignoresWhitespaceOnEncode() {
        val withSpace = encoder.encode("你好 中国")
        val withoutSpace = encoder.encode("你好中国")
        assertEquals(withoutSpace, withSpace)
    }

    @Test
    fun placeholderForUnsupportedCharacters() {
        // "A" 不在中文电码表中，按占位符处理；"喵" 也不在表内
        assertEquals(listOf("?"), encoder.encode("A"))
        assertEquals(listOf("?"), encoder.encode("喵"))
        assertEquals("?", encoder.decode(listOf("?")))
    }

    @Test
    fun completeGroupsDecodeAroundPlaceholder() {
        // 你好 + 占位符 + 中国
        val symbols = encoder.encode("你好") + "?" + encoder.encode("中国")
        assertEquals("你好?中国", encoder.decode(symbols))
    }

    @Test
    fun incompleteGroupBecomesQuestionMark() {
        // 只剩 2 位数字，不足一组，记一个 "?"
        assertEquals("?", encoder.decode(listOf("0", "1")))
        // 完整的「你」后跟 2 位残缺数字：你 + ?
        assertEquals("你?", encoder.decode(listOf("0", "1", "3", "2", "1", "1")))
    }

    @Test
    fun unknownFourDigitCodeBecomesQuestionMark() {
        assertEquals("?", encoder.decode(listOf("9", "9", "9", "9")))
    }

    @Test
    fun morseRoundTripThroughMorseCodec() {
        val phrase = "你好中国"
        val codes = encoder.encodeToMorse(phrase)
        // 12 个汉字电码数字，每个数字 5 个点划符号：你好中国 = 4 汉字 = 16 数字
        assertEquals(16, codes.size)
        assertEquals(phrase, encoder.decodeFromMorse(codes))
    }

    @Test
    fun placeholderRoundTripsThroughMorseLayer() {
        val codes = encoder.encodeToMorse("A")
        assertEquals(listOf("..--.."), codes)
        assertEquals("?", encoder.decodeFromMorse(codes))
    }

    @Test
    fun enforcesFifteenCharMessageLimit() {
        val ok = "一二三四五六七八九十你好了吗的"
        assertEquals(15, ok.length)
        assertTrue(ChineseTelegraphEncoder.isWithinLimit(ok))
        assertFalse(ChineseTelegraphEncoder.isWithinLimit(ok + "好"))
        // 空白不计入
        assertTrue(ChineseTelegraphEncoder.isWithinLimit("一 二 三 四 五"))
    }
}