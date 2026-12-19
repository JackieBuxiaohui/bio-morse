package biomorse.core.morse

/**
 * 摩斯符号层编解码：负责「单个符号 <-> 点划串」的互转。
 *
 * 符号约定为长度为 1 的字符串，方便上层 Encoder 统一产出 `List<String>`。
 */
object MorseCodec {

    /**
     * 把单个符号编码成点划串，例如 "A" -> ".-"、1 -> ".----"。
     *
     * @throws IllegalArgumentException 符号不在摩斯字母表中
     */
    fun encodeSymbol(symbol: String): String {
        val ch = symbol.singleOrNull()
            ?: throw IllegalArgumentException("Morse symbol must be a single char, got: $symbol")
        return MorseAlphabet.codeFor(ch)
            ?: throw IllegalArgumentException("Unsupported Morse symbol: $symbol")
    }

    /**
     * 把点划串解码成单个符号；未知点划返回 null。
     */
    fun decodeCode(morse: String): String? = MorseAlphabet.symbolFor(morse)?.toString()

    /** 批量编码符号流。 */
    fun encodeSymbols(symbols: List<String>): List<String> = symbols.map(::encodeSymbol)

    /** 批量解码点划流；未知码保留为 null，由上层决定如何占位。 */
    fun decodeCodes(codes: List<String>): List<String?> = codes.map(::decodeCode)

    /**
     * 把符号流渲染成便于界面展示的摩斯文本，例如 ["S","O","S"] -> "... --- ..."。
     */
    fun format(symbols: List<String>): String = symbols.joinToString(" ") { encodeSymbol(it) }
}