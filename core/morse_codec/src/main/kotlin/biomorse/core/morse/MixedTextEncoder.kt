package biomorse.core.morse

/**
 * 中文 + 英文字母混合编码器：
 * - 汉字 -> 4 位标准中文电码数字（交给 [MorseCodec] 转摩斯）；
 * - 英文字母 A–Z（不区分大小写）-> 单个国际摩斯字母；
 * - 数字仍按 4 位一组解析为中文电码（因此英文数字暂不支持，避免与中文电码冲突）；
 * - 其他表外字符（标点、emoji 等）-> [CharEncoder.PLACEHOLDER]（摩斯 `..--..`）。
 */
class MixedTextEncoder(
    private val table: TelegraphTable = TelegraphTable.default
) : CharEncoder {

    override fun encode(plain: String): List<String> = encodeGroups(plain).flatten()

    /**
     * 明文 -> 按「字符」分组的符号流。
     *
     * 汉字固定 4 位数字一组，英文字母 1 个符号一组；音频调度层据此插入字符间隔。
     */
    fun encodeGroups(plain: String): List<List<String>> {
        val groups = ArrayList<List<String>>()
        for (raw in plain) {
            if (raw.isWhitespace()) continue
            val upper = raw.uppercaseChar()
            if (upper in 'A'..'Z') {
                groups += listOf(upper.toString())
                continue
            }
            val code = table.codeOf(raw)
            if (code != null) {
                groups += code.map { it.toString() }
            } else {
                groups += listOf(CharEncoder.PLACEHOLDER)
            }
        }
        return groups
    }

    /**
     * 符号流 -> 明文：
     * - 连续数字每 4 位一组反查中文电码表，不足 4 位记 "?"；
     * - 字母 A–Z 直接输出；
     * - 其他符号记 "?"。
     */
    override fun decode(symbols: List<String>): String {
        val result = StringBuilder()
        val digits = StringBuilder()

        fun flushDigits() {
            if (digits.isEmpty()) return
            var i = 0
            while (i + CODE_LENGTH <= digits.length) {
                val code = digits.substring(i, i + CODE_LENGTH)
                result.append(table.charOf(code) ?: '?')
                i += CODE_LENGTH
            }
            if (i < digits.length) {
                result.append('?')
            }
            digits.setLength(0)
        }

        for (symbol in symbols) {
            val ch = symbol.singleOrNull()
            when {
                ch != null && ch in '0'..'9' -> digits.append(ch)
                ch != null && ch in 'A'..'Z' -> {
                    flushDigits()
                    result.append(ch)
                }
                ch != null && ch in 'a'..'z' -> {
                    flushDigits()
                    result.append(ch.uppercaseChar())
                }
                else -> {
                    flushDigits()
                    result.append('?')
                }
            }
        }
        flushDigits()
        return result.toString()
    }

    /** 明文 -> 每字符的国际摩斯码串列表。 */
    fun encodeToMorse(plain: String): List<String> =
        MorseCodec.encodeSymbols(encode(plain))

    /** 国际摩斯码串列表 -> 明文。 */
    fun decodeFromMorse(codes: List<String>): String =
        decode(codes.map { MorseCodec.decodeCode(it) ?: CharEncoder.PLACEHOLDER })

    companion object {
        /** 每个汉字电码固定长度。 */
        const val CODE_LENGTH: Int = 4

        /** 单条消息上限（字符数，空白不计）。 */
        const val MAX_MESSAGE_CHARS: Int = 15

        /** 消息是否在字符上限内，空白不计入。 */
        fun isWithinLimit(plain: String): Boolean =
            plain.count { !it.isWhitespace() } <= MAX_MESSAGE_CHARS
    }
}
