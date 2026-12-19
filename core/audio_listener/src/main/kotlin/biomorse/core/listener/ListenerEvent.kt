package biomorse.core.listener

/**
 * 接收解码器输出的事件，供 Channel 状态机与 UI 消费。
 */
sealed interface ListenerEvent {

    /** 检测到一段有效信号，当前消息开始。 */
    data class SignalDetected(val timestampMs: Long) : ListenerEvent

    /**
     * 检测到一次连续有声（一声短叫）。
     *
     * @property ignored 是否被当作噪声丢弃
     * @property reason 丢弃原因（过短 / 过长）
     */
    data class BurstDetected(
        val startMs: Long,
        val endMs: Long,
        val peakRms: Double,
        val ignored: Boolean,
        val reason: String? = null,
    ) : ListenerEvent

    /** 识别出一个点或划；[code] 是当前正在累积的摩斯码。 */
    data class ElementEmitted(val element: Char, val code: String) : ListenerEvent

    /** 一个完整摩斯码完成，例如 "-----" -> "0"；未知码 [symbol] 为 null。 */
    data class CodeCompleted(val code: String, val symbol: String?) : ListenerEvent

    /** 静音超时，整句定稿；[symbols] 是按顺序解出的数字 / 字母 / "?"。 */
    data class MessageFinalized(val symbols: List<String>) : ListenerEvent
}