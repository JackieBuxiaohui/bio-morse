package biomorse.core.morse

/**
 * 中文标准电码表（《标准电码本》大陆版，4 位数字）。
 *
 * 默认内置 7077 个常用汉字（BMP 范围内，已剔除 1 个非 BMP 扩展生僻字），来源于 Unicode Unihan 的 kMainlandTelegraph 字段，
 * 打包在本地资源 `telegraph_cn.tsv` 中，运行时不联网。
 */
class TelegraphTable(charToCode: Map<Char, String>) {

    private val charToCode: Map<Char, String> = charToCode
    private val codeToChar: Map<String, Char> =
        charToCode.entries.associate { (char, code) -> code to char }

    /** 收录的汉字数量。 */
    val size: Int get() = charToCode.size

    /** 汉字 -> 4 位电码；表外字符返回 null。 */
    fun codeOf(char: Char): String? = charToCode[char]

    /** 4 位电码 -> 汉字；表外电码返回 null。 */
    fun charOf(code: String): Char? = codeToChar[code]

    companion object {
        const val DEFAULT_RESOURCE: String = "/telegraph_cn.tsv"

        /** 懒加载的默认表。 */
        val default: TelegraphTable by lazy { loadFromResource(DEFAULT_RESOURCE) }

        /**
         * 从 classpath 资源加载电码表。
         *
         * 资源格式为每行 `<汉字>\t<4 位电码>`，`#` 开头为注释，空行忽略。
         */
        fun loadFromResource(resourcePath: String): TelegraphTable {
            val stream = TelegraphTable::class.java.getResourceAsStream(resourcePath)
                ?: throw IllegalStateException("Telegraph table resource not found: $resourcePath")
            return stream.bufferedReader(Charsets.UTF_8).use { reader ->
                parse(reader.lineSequence())
            }
        }

        /** 解析文本行流。 */
        fun parse(lines: Sequence<String>): TelegraphTable {
            val map = LinkedHashMap<Char, String>()
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split('\t')
                if (parts.size != 2) continue
                val char = parts[0].singleOrNull() ?: continue
                val code = parts[1].trim()
                if (code.length != 4 || code.any { it !in '0'..'9' }) continue
                map[char] = code
            }
            return TelegraphTable(map)
        }
    }
}