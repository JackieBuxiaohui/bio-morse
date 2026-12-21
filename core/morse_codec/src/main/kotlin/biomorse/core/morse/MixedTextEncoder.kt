package biomorse.core.morse

/**
 * 中文 + 英文字母混合编码器（v0.2，3 字母中文码）：
 * - 汉字 -> 先把 4 位标准中文电码当成 0–9999 的整数，再转成 3 位 A–Z（26 进制）字母；
 *   26³ = 17576 足以无损覆盖全部 4 位电码，一个汉字的摩斯元素从 20 个降到约 7–9 个；
 * - 英文字母 A–Z（不区分大小写）-> 单个国际摩斯字母；
 * - 空白 -> 单个 [WORD_SEPARATOR]（摩斯 `/`，即 `-..-.`），接收侧还原成一个空格；
 * - 汉字串前后用模式标记 [MODE_MARKER]（摩斯 `-...-`，即 `=` / 业余无线电 BT 分隔符）包裹，
 *   接收侧只有看到起始标记后才按「每 3 个字母 = 1 个汉字」解析，因此可以和英文正文共存；
 * - 兼容旧版 4 位数字中文电码的解码；
 * - 其他表外字符（标点、emoji 等）-> [CharEncoder.PLACEHOLDER]（摩斯 `..--..`）。
 */
class MixedTextEncoder(
    private val table: TelegraphTable = TelegraphTable.default
) : CharEncoder {

    override fun encode(plain: String): List<String> = encodeGroups(plain).flatten()

    /**
     * 明文 -> 按「字符」分组的符号流。
     *
     * 英文每个字符一组；连续汉字每个汉字一组（3 个字母），模式起始标记挂在首个汉字组前面，
     * 如果后面还有英文/占位符，则在最后一个汉字组末尾追加模式结束标记。
     * 音频调度层按组插入字符间隔，因此 3 个字母之间用较短的码间隔、汉字之间用较长间隔。
     */
    fun encodeGroups(plain: String): List<List<String>> {
        val groups = ArrayList<List<String>>()
        val chars = plain
        var i = 0
        while (i < chars.length) {
            val ch = chars[i]
            if (ch.isWhitespace()) {
                groups += listOf(WORD_SEPARATOR)
                i++
                continue
            }
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                groups += listOf(upper.toString())
                i++
                continue
            }
            val code = table.codeOf(ch)
            if (code == null) {
                groups += listOf(CharEncoder.PLACEHOLDER)
                i++
                continue
            }
            // 收集连续的一段汉字，整段只加一次模式起止标记
            var runEnd = i
            while (runEnd < chars.length && table.codeOf(chars[runEnd]) != null) {
                runEnd++
            }
            for (k in i until runEnd) {
                val letters = encodeChineseCode(table.codeOf(chars[k])!!)
                val group = ArrayList<String>(letters.size + 2)
                if (k == i) group += MODE_MARKER
                group += letters
                if (k == runEnd - 1 && runEnd < chars.length) group += MODE_MARKER
                groups += group
            }
            i = runEnd
        }
        return groups
    }

    /**
     * 符号流 -> 明文（完整消息）。
     *
     * - 处于中文模式时，每 3 个字母还原成一个汉字，不足 3 个字母记 "?"；
     * - 中文模式外，字母 A–Z 直接输出；
     * - [WORD_SEPARATOR]（`/`）还原成空格；
     * - 兼容旧版：中文模式外，连续数字每 4 位一组反查中文电码；
     * - 其他符号记 "?"。
     */
    override fun decode(symbols: List<String>): String = decodeInternal(symbols, partial = false)

    /**
     * 符号流 -> 已完成的明文前缀，供接收过程中「边收边出字」。
     *
     * 与 [decode] 规则相同，但尾部尚未凑齐的 3 字母汉字码 / 4 位数字不输出 "?"。
     */
    fun decodePartial(symbols: List<String>): String = decodeInternal(symbols, partial = true)

    private fun decodeInternal(symbols: List<String>, partial: Boolean): String {
        val result = StringBuilder()
        val digits = StringBuilder()
        val letters = StringBuilder()
        var chineseMode = false

        fun flushDigits() {
            if (digits.isEmpty()) return
            var i = 0
            while (i + CODE_LENGTH <= digits.length) {
                val code = digits.substring(i, i + CODE_LENGTH)
                result.append(table.charOf(code) ?: '?')
                i += CODE_LENGTH
            }
            if (i < digits.length && !partial) {
                result.append('?')
            }
            digits.setLength(0)
        }

        fun flushLetters() {
            if (letters.isEmpty()) return
            var i = 0
            while (i + CHINESE_CODE_LETTERS <= letters.length) {
                result.append(decodeChineseLetters(letters.substring(i, i + CHINESE_CODE_LETTERS)))
                i += CHINESE_CODE_LETTERS
            }
            if (i < letters.length && !partial) {
                result.append('?')
            }
            letters.setLength(0)
        }

        for (symbol in symbols) {
            val ch = symbol.singleOrNull()
            if (symbol == MODE_MARKER) {
                if (chineseMode) {
                    flushLetters()
                    chineseMode = false
                } else {
                    flushDigits()
                    chineseMode = true
                    letters.setLength(0)
                }
                continue
            }
            if (symbol == WORD_SEPARATOR) {
                if (chineseMode) {
                    flushLetters()
                    chineseMode = false
                } else {
                    flushDigits()
                }
                result.append(' ')
                continue
            }
            if (chineseMode) {
                when {
                    ch != null && ch in 'A'..'Z' -> letters.append(ch)
                    ch != null && ch in 'a'..'z' -> letters.append(ch.uppercaseChar())
                    else -> {
                        flushLetters()
                        result.append('?')
                    }
                }
                continue
            }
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

        if (chineseMode) {
            flushLetters()
        }
        flushDigits()
        return result.toString()
    }

    /** 4 位中文电码 -> 3 个 A–Z 字母（数值按 26 进制，A=0）。 */
    private fun encodeChineseCode(code: String): List<String> {
        val value = code.toIntOrNull()
            ?: throw IllegalArgumentException("Invalid Chinese telegraph code: $code")
        require(value in 0..MAX_TELEGRAPH_CODE) { "Telegraph code out of range: $code" }
        var v = value
        val out = arrayOf('A', 'A', 'A')
        for (pos in CHINESE_CODE_LETTERS - 1 downTo 0) {
            out[pos] = 'A' + (v % 26)
            v /= 26
        }
        return out.map { it.toString() }
    }

    /** 3 个 A–Z 字母 -> 汉字；数值超过 9999 或电码表未收录时返回 "?"。 */
    private fun decodeChineseLetters(triple: String): Char {
        var value = 0
        for (c in triple) {
            val digit = c.uppercaseChar() - 'A'
            if (digit !in 0..25) return '?'
            value = value * 26 + digit
        }
        if (value > MAX_TELEGRAPH_CODE) return '?'
        val code = value.toString().padStart(CODE_LENGTH, '0')
        return table.charOf(code) ?: '?'
    }

    /** 明文 -> 每字符的国际摩斯码串列表。 */
    fun encodeToMorse(plain: String): List<String> =
        MorseCodec.encodeSymbols(encode(plain))

    /** 国际摩斯码串列表 -> 明文。 */
    fun decodeFromMorse(codes: List<String>): String =
        decode(codes.map { MorseCodec.decodeCode(it) ?: CharEncoder.PLACEHOLDER })

    companion object {
        /** 旧版十进制中文电码固定长度（仅用于兼容解码）。 */
        const val CODE_LENGTH: Int = 4

        /** 每个汉字对应的 3 字母中文码长度。 */
        const val CHINESE_CODE_LETTERS: Int = 3

        /** 4 位中文电码最大值（0000–9999）。 */
        const val MAX_TELEGRAPH_CODE: Int = 9999

        /** 中文模式起止标记；摩斯码为 `-...-`（国际标点 `=`，业余无线电常作 BT 分隔符）。 */
        const val MODE_MARKER: String = "="

        /** 空白分隔符；摩斯码为 `-..-.`（国际标点 `/`，摩斯文本里常用来分隔单词）。 */
        const val WORD_SEPARATOR: String = "/"

        /** 单条消息上限（字符数，空白不计）。 */
        const val MAX_MESSAGE_CHARS: Int = 15

        /** 消息是否在字符上限内，空白不计入。 */
        fun isWithinLimit(plain: String): Boolean =
            plain.count { !it.isWhitespace() } <= MAX_MESSAGE_CHARS
    }
}