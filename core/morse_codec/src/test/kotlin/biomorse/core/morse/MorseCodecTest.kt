package biomorse.core.morse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MorseCodecTest {

    @Test
    fun encodesLetters() {
        assertEquals(".-", MorseCodec.encodeSymbol("A"))
        assertEquals("---", MorseCodec.encodeSymbol("O"))
        assertEquals("...", MorseCodec.encodeSymbol("S"))
        assertEquals("....", MorseCodec.encodeSymbol("H"))
        assertEquals("..", MorseCodec.encodeSymbol("I"))
    }

    @Test
    fun encodesLowercaseAsUppercase() {
        assertEquals(".-", MorseCodec.encodeSymbol("a"))
        assertEquals("....", MorseCodec.encodeSymbol("h"))
    }

    @Test
    fun encodesDigits() {
        assertEquals("-----", MorseCodec.encodeSymbol("0"))
        assertEquals(".----", MorseCodec.encodeSymbol("1"))
        assertEquals("....-", MorseCodec.encodeSymbol("4"))
        assertEquals(".....", MorseCodec.encodeSymbol("5"))
        assertEquals("----.", MorseCodec.encodeSymbol("9"))
    }

    @Test
    fun encodesSos() {
        val symbols = listOf("S", "O", "S")
        val morse = MorseCodec.encodeSymbols(symbols)
        assertEquals(listOf("...", "---", "..."), morse)
        assertEquals("... --- ...", MorseCodec.format(symbols))
    }

    @Test
    fun decodesCodes() {
        assertEquals("A", MorseCodec.decodeCode(".-"))
        assertEquals("S", MorseCodec.decodeCode("..."))
        assertEquals("0", MorseCodec.decodeCode("-----"))
        assertNull(MorseCodec.decodeCode(".....-"))
        assertNull(MorseCodec.decodeCode(""))
    }

    @Test
    fun roundTripsEverySymbolInAlphabet() {
        for (symbol in MorseAlphabet.symbolToMorse.keys) {
            val code = MorseCodec.encodeSymbol(symbol.toString())
            assertEquals("round-trip failed for $symbol", symbol.toString(), MorseCodec.decodeCode(code))
        }
    }

    @Test
    fun throwsForUnknownSymbol() {
        assertThrows(IllegalArgumentException::class.java) {
            MorseCodec.encodeSymbol("中")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MorseCodec.encodeSymbol("AB")
        }
    }

    @Test
    fun decodeCodesKeepsUnknownAsNull() {
        assertEquals(listOf("A", null, "S"), MorseCodec.decodeCodes(listOf(".-", ".....-", "...")))
    }
}