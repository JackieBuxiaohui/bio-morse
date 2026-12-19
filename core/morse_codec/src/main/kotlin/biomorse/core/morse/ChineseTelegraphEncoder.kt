package biomorse.core.morse

/**
 * 中文编码器：汉字 <-> 4 位数字电码（标准电码本），再交给 [MorseCodec] 转成点划。
 *
 * v0.1 只支持中文：每个汉字固定 4 位数字；表外字符（生僻字、标点、字母等）以 [CharEncoder.PLACEHOLDER] 占位。
 */
class ChineseTelegraphEncoder(
    private val table: TelegraphTable = TelegraphTable.default
) : CharEncoder {

    /** 汉字 -> 4 位数字符号流；未知字符 -> "?"。 */
    override fun encode(plain: String): List<String> = encodeGroups(plain).flatten()

    /**
     * 明文 -> 按「字符」分组的符号流。
     *
     * 每个汉字固定一组 4 位数字；空白忽略；表外字符单独一组 ["?"]。
     * 音频调度层用分组来插入较长的汉字间隔。
     */
    fun encodeGroups(plain: String): List<List<String>> {
        val groups = ArrayList<List<String>>()
        for (ch in plain) {
            if (ch.isWhitespace()) continue
            val code = table.codeOf(ch)
            if (code != null) {
                groups += code.map { it.toString() }
            } else {
                groups += listOf(CharEncoder.PLACEHOLDER)
            }
        }
        return groups
    }

    /**
     * 数字符号流 -> 汉字。每 4 位数字一组反查电码表。
     *
     * - 连续数字不足 4 位（尾部残缺）记一个 "?"；
     * - 表外电码记一个 "?"；
     * - 非数字且非占位符的符号记 "?"。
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
                // 不足 4 位的残缺电码，按无法还原处理
                result.append('?')
            }
            digits.setLength(0)
        }

        for (symbol in symbols) {
            val ch = symbol.singleOrNull()
            when {
                ch != null && ch in '0'..'9' -> digits.append(ch)
                else -> {
                    flushDigits()
                    result.append('?')
                }
            }
        }
        flushDigits()
        return result.toString()
    }

    /**
     * 便捷方法：明文 -> 点划串列表（每字符的摩斯码）。
     */
    fun encodeToMorse(plain: String): List<String> =
        MorseCodec.encodeSymbols(encode(plain))

    /**
     * 便捷方法：点划串列表 -> 明文。
     */
    fun decodeFromMorse(codes: List<String>): String =
        decode(codes.map { MorseCodec.decodeCode(it) ?: CharEncoder.PLACEHOLDER })

    companion object {
        /** 每个汉字电码固定长度。 */
        const val CODE_LENGTH: Int = 4

        /** 中文单条消息上限（个汉字），见 docs/interaction-design.md。 */
        const val MAX_CHINESE_MESSAGE_CHARS: Int = 15

        /**
         * 消息是否在中文条数上限内。空白不计入。
         */
        fun isWithinLimit(plain: String): Boolean =
            plain.count { !it.isWhitespace() } <= MAX_CHINESE_MESSAGE_CHARS
    }
}