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
    fun encodesChineseAndEnglishTogether() {
        assertEquals(
            listOf("H", "I", "0", "1", "3", "2"),
            encoder.encode("Hi你"),
        )
    }

    @Test
    fun decodesMixedChineseAndEnglish() {
        assertEquals("HI你", encoder.decode(listOf("H", "I", "0", "1", "3", "2")))
        assertEquals("SOS你好", encoder.decode(encoder.encode("SOS你好")))
    }

    @Test
    fun englishRoundTripsThroughMorseLayer() {
        val codes = encoder.encodeToMorse("SOS")
        assertEquals(listOf("...", "---", "..."), codes)
        assertEquals("SOS", encoder.decodeFromMorse(codes))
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
