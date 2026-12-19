package biomorse.core.channel

/**
 * 半双工收发状态（对应 docs/interaction-design.md 第 3 节）。
 */
enum class ChannelState {
    /** 启动、权限检查、初始化。 */
    BOOT,
    /** 监听中，等待对方信号。 */
    LISTENING,
    /** 正在接收并累积字符（LISTENING 的子状态）。 */
    DECODING,
    /** 正在播放叫声序列，收音关闭。 */
    SENDING,
    /** 播放结束后的收尾静音，收音仍关闭。 */
    FINISHING,
    /** 权限拒绝 / 麦克风或播放通道异常。 */
    ERROR,
}

/**
 * 半双工状态机：只负责状态流转与守卫条件，不碰任何 Android / 音频 API。
 *
 * 关键规则：
 * - 只有 LISTENING 能发起发送（DECODING 期间禁止抢发）；
 * - 发送完成后经 FINISHING 回到 LISTENING；
 * - ERROR 通过 [onRetry] 或重新授权回到 LISTENING。
 */
class ChannelStateMachine(initialState: ChannelState = ChannelState.BOOT) {

    var state: ChannelState = initialState
        private set

    var errorMessage: String? = null
        private set

    private val listeners = mutableListOf<(old: ChannelState, new: ChannelState, error: String?) -> Unit>()

    fun addListener(listener: (old: ChannelState, new: ChannelState, error: String?) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (old: ChannelState, new: ChannelState, error: String?) -> Unit) {
        listeners -= listener
    }

    val isInputEnabled: Boolean get() = state == ChannelState.LISTENING
    val isMicRequired: Boolean get() = state == ChannelState.LISTENING || state == ChannelState.DECODING
    val isSending: Boolean get() = state == ChannelState.SENDING || state == ChannelState.FINISHING

    fun canSend(): Boolean = state == ChannelState.LISTENING

    fun onPermissionGranted(): Boolean = when (state) {
        ChannelState.BOOT, ChannelState.ERROR -> transition(ChannelState.LISTENING)
        else -> false
    }

    fun onPermissionDenied(message: String = "需要麦克风权限"): Boolean = onError(message)

    /** 收到首个有效信号：LISTENING -> DECODING。 */
    fun onSignalDetected(): Boolean =
        if (state == ChannelState.LISTENING) transition(ChannelState.DECODING) else false

    /** 整句定稿：DECODING -> LISTENING。 */
    fun onMessageFinalized(): Boolean =
        if (state == ChannelState.DECODING) transition(ChannelState.LISTENING) else false

    /** 请求发送：仅 LISTENING 允许，进入 SENDING。 */
    fun requestSend(): Boolean =
        if (state == ChannelState.LISTENING) transition(ChannelState.SENDING) else false

    /** 声音序列播放结束：SENDING -> FINISHING。 */
    fun onPlaybackFinished(): Boolean =
        if (state == ChannelState.SENDING) transition(ChannelState.FINISHING) else false

    /** 收尾静音结束：FINISHING -> LISTENING。 */
    fun onTailFinished(): Boolean =
        if (state == ChannelState.FINISHING) transition(ChannelState.LISTENING) else false

    /** 任意运行态异常 -> ERROR。 */
    fun onError(message: String): Boolean {
        if (state == ChannelState.ERROR) {
            // 更新错误文案但不重复通知同状态迁移
            errorMessage = message
            return false
        }
        return transition(ChannelState.ERROR, message)
    }

    /** ERROR -> LISTENING（权限恢复 / 点击重试）。 */
    fun onRetry(): Boolean =
        if (state == ChannelState.ERROR) transition(ChannelState.LISTENING) else false

    /** 回到 BOOT（测试 / 重新初始化用）。 */
    fun resetToBoot(): Boolean = transition(ChannelState.BOOT)

    private fun transition(target: ChannelState, error: String? = null): Boolean {
        val old = state
        if (old == target) return false
        state = target
        errorMessage = if (target == ChannelState.ERROR) error else null
        listeners.toList().forEach { it(old, target, errorMessage) }
        return true
    }
}