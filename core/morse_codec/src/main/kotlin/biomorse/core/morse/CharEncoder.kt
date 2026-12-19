package biomorse.core.morse

/**
 * 字符编码层接口：把明文与「摩斯符号流」互转。
 *
 * - 中文由 [ChineseTelegraphEncoder] 实现：汉字 -> 4 位数字电码。
 * - 未来英文由 LatinEncoder 实现：字母直接映射摩斯符号。
 *
 * 符号流中的每个元素是长度为 1 的字符串（如 "0"、"A"）；无法编码的字符统一用 [PLACEHOLDER] 占位。
 */
interface CharEncoder {

    /**
     * 明文 -> 符号流。
     *
     * 全部在本地字典中完成，不做任何联网请求；表中没有的字符以 [PLACEHOLDER] 占位。
     */
    fun encode(plain: String): List<String>

    /**
     * 符号流 -> 明文。无法还原的位置以 [PLACEHOLDER] 占位，不抛出异常。
     */
    fun decode(symbols: List<String>): String

    companion object {
        /** 未知 / 无法还原字符的占位符。 */
        const val PLACEHOLDER: String = "?"
    }
}