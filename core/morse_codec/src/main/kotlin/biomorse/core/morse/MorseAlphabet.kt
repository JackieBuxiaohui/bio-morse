package biomorse.core.morse

/**
 * 国际摩斯码字母表：单字符符号（A-Z / 0-9 / 常用标点）与点划串的互转表。
 *
 * 这是「摩斯符号层」最底层的对照表，不感知中文或任何自然语言。
 */
object MorseAlphabet {

    /** 符号 -> 点划串，例如 'A' -> ".-"，'0' -> "-----"。 */
    val symbolToMorse: Map<Char, String> = mapOf(
        // 字母
        'A' to ".-",
        'B' to "-...",
        'C' to "-.-.",
        'D' to "-..",
        'E' to ".",
        'F' to "..-.",
        'G' to "--.",
        'H' to "....",
        'I' to "..",
        'J' to ".---",
        'K' to "-.-",
        'L' to ".-..",
        'M' to "--",
        'N' to "-.",
        'O' to "---",
        'P' to ".--.",
        'Q' to "--.-",
        'R' to ".-.",
        'S' to "...",
        'T' to "-",
        'U' to "..-",
        'V' to "...-",
        'W' to ".--",
        'X' to "-..-",
        'Y' to "-.--",
        'Z' to "--..",

        // 数字
        '0' to "-----",
        '1' to ".----",
        '2' to "..---",
        '3' to "...--",
        '4' to "....-",
        '5' to ".....",
        '6' to "-....",
        '7' to "--...",
        '8' to "---..",
        '9' to "----.",

        // 常用标点
        '.' to ".-.-.-",
        ',' to "--..--",
        '?' to "..--..",
        '\'' to ".----.",
        '!' to "-.-.--",
        '/' to "-..-.",
        '(' to "-.--.",
        ')' to "-.--.-",
        '&' to ".-...",
        ':' to "---...",
        ';' to "-.-.-.",
        '=' to "-...-",
        '+' to ".-.-.",
        '-' to "-....-",
        '_' to "..--.-",
        '"' to ".-..-.",
        '$' to "...-..-",
        '@' to ".--.-."
    )

    /** 点划串 -> 符号（反向索引）。 */
    val morseToSymbol: Map<String, Char> =
        symbolToMorse.entries.associate { (symbol, morse) -> morse to symbol }

    /**
     * 取符号对应的点划串。小写字母自动转大写；不支持的符号返回 null。
     */
    fun codeFor(symbol: Char): String? = symbolToMorse[symbol.uppercaseChar()]

    /**
     * 取点划串对应的符号；空串或未知点划返回 null。
     */
    fun symbolFor(morse: String): Char? = morseToSymbol[morse]
}