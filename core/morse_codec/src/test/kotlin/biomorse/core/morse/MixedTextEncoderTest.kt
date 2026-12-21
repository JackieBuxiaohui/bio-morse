package biomorse.core.morse

import org.junit.Assert.assertEquals
import org.junit.Test

class MixedTextEncoderTest {

    private val encoder = MixedTextEncoder()

    @Test
    fun encodesEnglishLettersAsSingleMorseGroups() {
        assertEquals(listOf("S", "O", "S"), encoder.encode("SOS"))
        assertEquals(listOf("H", "I"), encoder.encode("hi"))
        assertEquals(listOf("A"), encoder.encode("a"))
    }

    @Test
    fun encodesChineseAsThreeLetterCodesWithModeMarker() {
        // 你 = 0132 -> 132 = 0*676 + 5*26 + 2 -> A F C
        // 好 = 1170 -> 1170 = 1*676 + 19*26 + 0 -> B T A
        assertEquals(
            listOf(listOf("=", "A", "F", "C"), listOf("B", "T", "A")),
            encoder.encodeGroups("你好"),
        )
        assertEquals(
            listOf("=", "A", "F", "C", "B", "T", "A"),
            encoder.encode("你好"),
        )
    }

    @Test
    fun encodesChineseAndEnglishTogetherWithModeBoundaries() {
        assertEquals(
            listOf(
                listOf("H"),
                listOf("I"),
                listOf("=", "A", "F", "C", "="),
                listOf("S"),
                listOf("O"),
                listOf("S"),
            ),
            encoder.encodeGroups("Hi你SOS"),
        )
    }

    @Test
    fun decodesChineseAndEnglishRoundTrip() {
        assertEquals("你好", encoder.decode(encoder.encode("你好")))
        assertEquals("HI你SOS", encoder.decode(encoder.encode("Hi你SOS")))
        assertEquals("SOS你好", encoder.decode(encoder.encode("SOS你好")))
        assertEquals("你好SOS", encoder.decode(encoder.encode("你好SOS")))
    }

    @Test
    fun preservesSpacesAsWordSeparator() {
        assertEquals(
            listOf("E", "A", "T", "/", "S", "H", "I", "T", "/", "=", "L", "W", "C"),
            encoder.encode("eat shit 么"),
        )
        assertEquals("EAT SHIT 么", encoder.decode(encoder.encode("eat shit 么")))
        assertEquals("A  B", encoder.decode(encoder.encode("a  b")))
        assertEquals("你 好", encoder.decode(encoder.encode("你 好")))
        assertEquals("EAT SHIT", encoder.decodePartial(encoder.encode("eat shit")))
    }

    @Test
    fun decodesLegacyFourDigitTelegraphStream() {
        assertEquals("你", encoder.decode(listOf("0", "1", "3", "2")))
        assertEquals("你好", encoder.decode(listOf("0", "1", "3", "2", "1", "1", "7", "0")))
    }

    @Test
    fun partialDecodeOmitsIncompleteTrailingChineseCode() {
        assertEquals("你", encoder.decodePartial(listOf("=", "A", "F", "C", "B", "T")))
        assertEquals("你?", encoder.decode(listOf("=", "A", "F", "C", "B", "T")))
        assertEquals("HI你", encoder.decodePartial(listOf("H", "I", "=", "A", "F", "C", "=")))
    }

    @Test
    fun boundaryTelegraphCodesRoundTrip() {
        val small = MixedTextEncoder(TelegraphTable(mapOf('甲' to "0000", '乙' to "9999")))
        assertEquals(listOf("=", "A", "A", "A", "O", "U", "P"), small.encode("甲乙"))
        assertEquals("甲乙", small.decode(small.encode("甲乙")))
    }

    @Test
    fun englishRoundTripsThroughMorseLayer() {
        val codes = encoder.encodeToMorse("SOS")
        assertEquals(listOf("...", "---", "..."), codes)
        assertEquals("SOS", encoder.decodeFromMorse(codes))
    }

    @Test
    fun chineseRoundTripsThroughMorseLayer() {
        val codes = encoder.encodeToMorse("你好")
        assertEquals(listOf("-...-", ".-", "..-.", "-.-.", "-...", "-", ".-"), codes)
        assertEquals("你好", encoder.decodeFromMorse(codes))
    }

    @Test
    fun unsupportedCharactersStillBecomePlaceholder() {
        assertEquals(listOf("?"), encoder.encode("，"))
        assertEquals("?", encoder.decode(listOf("?")))
    }

    @Test
    fun enforcesFifteenCharLimit() {
        assertEquals(true, MixedTextEncoder.isWithinLimit("HelloWorld12345"))
        assertEquals(false, MixedTextEncoder.isWithinLimit("HelloWorld123456"))
    }
}