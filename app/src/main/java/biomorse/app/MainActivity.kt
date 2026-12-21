package biomorse.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import biomorse.app.audio.MicListener
import biomorse.app.audio.PcmClip
import biomorse.app.audio.PcmTrackBuilder
import biomorse.app.audio.PcmTransmitter
import biomorse.app.audio.WavReader
import biomorse.app.profile.SoundProfile
import biomorse.app.profile.SoundProfileCatalog
import biomorse.core.channel.ChannelState
import biomorse.core.channel.ChannelStateMachine
import biomorse.core.listener.AudioSignalDecoder
import biomorse.core.listener.ListenerConfig
import biomorse.core.listener.ListenerEvent
import biomorse.core.morse.CharEncoder
import biomorse.core.morse.MixedTextEncoder
import biomorse.core.scheduler.MorseTiming
import biomorse.core.scheduler.TransmissionPlan
import biomorse.core.scheduler.TransmissionPlanner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * bio-morse 主界面：
 * - 监听 / 解码 / 发送 / 收尾 全流程（对应 docs/interaction-design.md）
 * - 长按状态条切换调试抽屉（正式版保留）
 * - 单条上限 15 个汉字，接收定稿全程静默
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "BioMorse"
        private const val SAMPLE_RATE = 16000
        /** 监听强度条满量程 RMS（0.20 已覆盖 0.5–2m 正常叫声；超过按满格显示）。 */
        private const val SIGNAL_FULL_SCALE_RMS = 0.12
    }

    private val encoder = MixedTextEncoder()
    private val timing = MorseTiming.DEFAULT
    private val listenerConfig = ListenerConfig.fromTiming(timing)
    private val decoder = AudioSignalDecoder(listenerConfig)
    private val channel = ChannelStateMachine()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val trackBuilder = PcmTrackBuilder(SAMPLE_RATE)
    private val transmitter = PcmTransmitter(SAMPLE_RATE)

    private lateinit var micListener: MicListener

    // Views
    private lateinit var statusBar: View
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var environmentText: TextView
    private lateinit var actionButton: Button
    private lateinit var soundChipGroup: LinearLayout
    private lateinit var messageScroll: ScrollView
    private lateinit var messageContainer: LinearLayout
    private lateinit var signalLabel: TextView
    private lateinit var levelBarContainer: FrameLayout
    private lateinit var levelBar: ProgressBar
    private lateinit var thresholdMarker: View
    private lateinit var morseText: TextView
    private lateinit var inputEdit: EditText
    private lateinit var sendButton: Button
    private lateinit var counterText: TextView
    private lateinit var debugPanel: LinearLayout
    private lateinit var debugScroll: ScrollView
    private lateinit var debugText: TextView

    private var placeholderView: TextView? = null
    private val chips = mutableListOf<TextView>()
    private var profiles: List<SoundProfile> = emptyList()
    private var currentProfileIndex = 0
    private val clipCache = mutableMapOf<String, PcmClip>()

    private var micRunning = false
    private var lastMicRms = 0.0
    private var previewing = false
    private var isForeground = false
    private var firstResume = true
    private var tailRunnable: Runnable? = null

    // 发送中
    private var sendingBubble: BubbleRefs? = null
    private var lastSendElementKey: String? = null
    private var lastSendPercent = -1

    // 接收中
    private var receivingBubble: BubbleRefs? = null
    private val receivedSymbols = ArrayList<String>()
    private val receivedCodes = ArrayList<String>()

    // 调试日志
    private val debugLines = ArrayList<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            log("麦克风权限已授予")
            startSessionWithPermission()
        } else {
            log("麦克风权限被拒绝")
            channel.onPermissionDenied("需要麦克风权限")
            applyState()
        }
    }

    private class BubbleRefs(
        val row: LinearLayout,
        val bubble: LinearLayout,
        val main: TextView,
        val meta: TextView,
        val resend: TextView? = null,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 一条消息要几十秒，保持屏幕常亮，避免息屏触发 onPause 停掉收音
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // targetSdk 36 在 Android 15+ 强制 edge-to-edge，统一关闭系统默认适配并自行处理 insets
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        setupSystemBars()

        bindViews()
        setupSignalPanel()
        setupProfileChips()
        setupPlaceholder()
        setupInput()
        setupStatusAndDebug()

        micListener = MicListener(
            sampleRate = SAMPLE_RATE,
            onFrame = { ts, rms -> onMicFrame(ts, rms) },
            onError = { t -> onMicError(t) },
        )

        channel.addListener { old, new, error ->
            log("状态 $old -> $new" + (error?.let { " ($it)" } ?: ""))
            applyState()
        }

        applyState()

        if (hasMicPermission()) {
            startSessionWithPermission()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /**
     * 处理状态栏 / 挖孔屏 / 底部导航栏 / 软键盘区域的避让：
     * 根布局 padding 在原有基础值上叠加 systemBars + displayCutout + ime insets，
     * 并让状态栏、导航栏图标颜色跟随日/夜间主题。
     */
    private fun setupSystemBars() {
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        } else {
            // API 24-25 不支持深色导航栏图标，保留深色底避免图标看不清
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.parseColor("#1A1F24")
        }

        val root = findViewById<View>(R.id.root)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom,
            )
            WindowInsetsCompat.CONSUMED
        }

        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val lightIcons = nightMode != Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, root)
        controller.isAppearanceLightStatusBars = lightIcons
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            controller.isAppearanceLightNavigationBars = lightIcons
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun bindViews() {
        statusBar = findViewById(R.id.statusBar)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        environmentText = findViewById(R.id.environmentText)
        actionButton = findViewById(R.id.actionButton)
        soundChipGroup = findViewById(R.id.soundChipGroup)
        messageScroll = findViewById(R.id.messageScroll)
        messageContainer = findViewById(R.id.messageContainer)
        signalLabel = findViewById(R.id.signalLabel)
        levelBarContainer = findViewById(R.id.levelBarContainer)
        levelBar = findViewById(R.id.levelBar)
        thresholdMarker = findViewById(R.id.thresholdMarker)
        morseText = findViewById(R.id.morseText)
        inputEdit = findViewById(R.id.inputEdit)
        sendButton = findViewById(R.id.sendButton)
        counterText = findViewById(R.id.counterText)
        debugPanel = findViewById(R.id.debugPanel)
        debugScroll = findViewById(R.id.debugScroll)
        debugText = findViewById(R.id.debugText)
    }

    private fun setupSignalPanel() {
        resetMicSignalUi()
        levelBarContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            positionThresholdMarker()
        }
        levelBarContainer.post { positionThresholdMarker() }
    }

    /** 把黄色刻度线放到解码器门限对应的位置（门限 / 满量程）。 */
    private fun positionThresholdMarker() {
        val width = levelBarContainer.width
        if (width <= 0) return
        val markerWidth = thresholdMarker.width.takeIf { it > 0 } ?: dp(2)
        val fraction = (listenerConfig.threshold / SIGNAL_FULL_SCALE_RMS)
            .toFloat().coerceIn(0f, 1f)
        thresholdMarker.translationX = (width - markerWidth) * fraction
    }

    private fun signalToProgress(rms: Double): Int =
        ((rms / SIGNAL_FULL_SCALE_RMS) * 100.0).roundToInt().coerceIn(0, 100)

    /** 监听中：刷新强度条、数值、是否达到解码门限。 */
    private fun updateMicSignalUi(rms: Double) {
        lastMicRms = rms
        val decodable = rms >= listenerConfig.threshold
        levelBar.progress = signalToProgress(rms)
        levelBar.progressTintList = ColorStateList.valueOf(
            color(if (decodable) R.color.status_listening else R.color.status_idle)
        )
        thresholdMarker.visibility = View.VISIBLE
        signalLabel.setTextColor(color(if (decodable) R.color.status_listening else R.color.text_secondary))
        signalLabel.text = getString(
            R.string.signal_reading,
            rms,
            listenerConfig.threshold,
            getString(if (decodable) R.string.signal_ok else R.string.signal_low),
        )
    }

    /** 未在收音/不在监听状态时的强度条复位。 */
    private fun resetMicSignalUi() {
        lastMicRms = 0.0
        levelBarContainer.visibility = View.VISIBLE
        levelBar.progress = 0
        levelBar.progressTintList = ColorStateList.valueOf(color(R.color.accent))
        thresholdMarker.visibility = View.VISIBLE
        signalLabel.setTextColor(color(R.color.text_secondary))
        signalLabel.text = getString(
            if (micRunning) R.string.signal_idle else R.string.signal_no_mic,
            listenerConfig.threshold,
        )
    }

    /**
     * 发送/试听时麦克风关闭，强度条没有接收信号可显示；
     * 进度已经在消息气泡/摩斯高亮里，所以这里直接收起强度条，避免重复。
     */
    private fun showMicMuted(label: String) {
        levelBarContainer.visibility = View.GONE
        signalLabel.setTextColor(color(R.color.text_secondary))
        signalLabel.text = label
    }

    private fun setupProfileChips() {
        profiles = SoundProfileCatalog.all
        chips.clear()
        soundChipGroup.removeAllViews()
        profiles.forEachIndexed { index, profile ->
            val chip = TextView(this).apply {
                text = profile.chipLabel
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(8) }
                setOnClickListener { selectProfile(index) }
                setOnLongClickListener {
                    previewProfile(index)
                    true
                }
            }
            chips += chip
            soundChipGroup.addView(chip)
        }
        updateChipStyles()
    }

    private fun updateChipStyles() {
        chips.forEachIndexed { index, chip ->
            val selected = index == currentProfileIndex
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(color(if (selected) R.color.accent_soft else R.color.surface))
                setStroke(dp(1), color(if (selected) R.color.accent else R.color.divider))
            }
            chip.background = bg
            chip.setTextColor(color(if (selected) R.color.accent else R.color.text_secondary))
            chip.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun setupPlaceholder() {
        placeholderView = TextView(this).apply {
            text = getString(R.string.message_placeholder)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(24), dp(36), dp(24), dp(36))
        }
        messageContainer.addView(placeholderView)
    }

    private fun setupInput() {
        inputEdit.filters = arrayOf(
            InputFilter.LengthFilter(MixedTextEncoder.MAX_MESSAGE_CHARS)
        )
        inputEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateCounter()
                if (channel.state == ChannelState.LISTENING && !previewing) {
                    val text = inputEdit.text.toString().trim()
                    sendButton.isEnabled = text.isNotEmpty() &&
                        MixedTextEncoder.isWithinLimit(text)
                }
            }
        })
        inputEdit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                startSend()
                true
            } else {
                false
            }
        }
        sendButton.setOnClickListener { startSend() }
        updateCounter()
    }

    private fun setupStatusAndDebug() {
        statusBar.setOnLongClickListener {
            debugPanel.visibility =
                if (debugPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (debugPanel.visibility == View.VISIBLE) {
                debugText.text = if (debugLines.isEmpty()) {
                    getString(R.string.debug_empty)
                } else {
                    debugLines.joinToString("\n")
                }
                debugScroll.post { debugScroll.fullScroll(View.FOCUS_DOWN) }
            }
            true
        }
        actionButton.setOnClickListener { onActionClicked() }
    }

    private fun updateCounter() {
        counterText.text = getString(
            R.string.counter_format,
            inputEdit.text.toString().count { !it.isWhitespace() },
        )
    }

    private fun applyState() {
        val state = channel.state
        val canInteract = state == ChannelState.LISTENING && !previewing

        inputEdit.isEnabled = canInteract
        val text = inputEdit.text.toString().trim()
        sendButton.isEnabled = canInteract && text.isNotEmpty() &&
            MixedTextEncoder.isWithinLimit(text)
        chips.forEach {
            it.isEnabled = canInteract
            it.isClickable = canInteract
            it.isLongClickable = canInteract
        }
        soundChipGroup.alpha = if (canInteract) 1f else 0.45f

        actionButton.visibility = if (state == ChannelState.ERROR) View.VISIBLE else View.GONE
        if (state == ChannelState.ERROR) {
            val granted = hasMicPermission()
            actionButton.text = when {
                granted -> getString(R.string.retry)
                shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) ->
                    getString(R.string.grant_permission)
                else -> getString(R.string.open_settings)
            }
        }

        val dotRes: Int
        val label: String
        val env: String
        when (state) {
            ChannelState.BOOT -> {
                dotRes = R.color.status_idle
                label = getString(R.string.status_boot)
                env = getString(R.string.env_hint)
            }
            ChannelState.LISTENING -> {
                dotRes = R.color.status_listening
                label = if (previewing) getString(R.string.status_previewing) else getString(R.string.status_listening)
                env = getString(R.string.env_hint)
            }
            ChannelState.DECODING -> {
                dotRes = R.color.status_decoding
                label = getString(R.string.status_decoding)
                env = getString(R.string.env_hint)
            }
            ChannelState.SENDING -> {
                dotRes = R.color.status_sending
                label = getString(R.string.status_sending)
                env = getString(R.string.env_hint)
            }
            ChannelState.FINISHING -> {
                dotRes = R.color.status_sending
                label = getString(R.string.status_finishing)
                env = getString(R.string.env_hint)
            }
            ChannelState.ERROR -> {
                dotRes = R.color.status_idle
                label = channel.errorMessage ?: getString(R.string.status_error)
                env = if (hasMicPermission()) {
                    getString(R.string.env_hint_error)
                } else {
                    getString(R.string.env_hint_permission)
                }
            }
        }

        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color(dotRes))
        }
        statusText.text = label
        environmentText.text = env

        if (!previewing) {
            when (state) {
                ChannelState.BOOT, ChannelState.ERROR,
                ChannelState.LISTENING, ChannelState.DECODING -> {
                    if (!micRunning) resetMicSignalUi()
                }
                ChannelState.SENDING, ChannelState.FINISHING -> Unit
            }
        }
    }

    // ---------------- 权限与生命周期 ----------------

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun startSessionWithPermission() {
        if (!hasMicPermission()) return
        when (channel.state) {
            ChannelState.BOOT -> channel.onPermissionGranted()
            ChannelState.ERROR -> channel.onRetry()
            else -> Unit
        }
        decoder.reset()
        startMicIfNeeded()
        applyState()
    }

    private fun onActionClicked() {
        if (hasMicPermission()) {
            log("点击重试")
            removeTailCallback()
            transmitter.stop()
            previewing = false
            stopMicIfRunning()
            resetReceiveBuffer()
            receivingBubble = null
            sendingBubble = null
            when (channel.state) {
                ChannelState.ERROR -> channel.onRetry()
                ChannelState.BOOT -> channel.onPermissionGranted()
                else -> Unit
            }
            applyState()
            if (channel.state == ChannelState.LISTENING) {
                startMicIfNeeded()
            }
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            openAppSettings()
        }
    }

    private fun openAppSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            startActivity(intent)
        } catch (t: Throwable) {
            log("打开系统设置失败: ${t.message}")
        }
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
        if (!firstResume && hasMicPermission() &&
            (channel.state == ChannelState.BOOT || channel.state == ChannelState.ERROR)
        ) {
            startSessionWithPermission()
        }
        if (hasMicPermission() &&
            channel.state == ChannelState.LISTENING &&
            !micRunning &&
            !previewing
        ) {
            startMicIfNeeded()
        }
        applyState()
        firstResume = false
    }

    override fun onPause() {
        super.onPause()
        isForeground = false
        if (previewing) {
            previewing = false
            transmitter.stop()
            resetMicSignalUi()
            morseText.text = getString(R.string.morse_idle)
        }
        when (channel.state) {
            ChannelState.LISTENING -> stopMicIfRunning()
            ChannelState.DECODING -> {
                stopMicIfRunning()
                receivingBubble?.meta?.text = "接收被中断"
                receivingBubble = null
                resetReceiveBuffer()
                channel.onError("接收被中断")
            }
            else -> Unit
        }
        applyState()
    }

    override fun onDestroy() {
        super.onDestroy()
        removeTailCallback()
        mainHandler.removeCallbacksAndMessages(null)
        transmitter.stop()
        micListener.stop()
    }

    // ---------------- 音频输入 ----------------

    private fun startMicIfNeeded() {
        if (!isForeground) return
        if (!hasMicPermission()) return
        if (channel.state != ChannelState.LISTENING && channel.state != ChannelState.DECODING) return
        if (micRunning) return
        micRunning = true
        decoder.reset()
        resetMicSignalUi()
        log("开始收音 (${SAMPLE_RATE}Hz)")
        micListener.start()
    }

    private fun stopMicIfRunning() {
        if (micRunning) {
            micRunning = false
            micListener.stop()
            log("停止收音")
        }
        decoder.reset()
        resetMicSignalUi()
    }

    private fun onMicFrame(timestampMs: Long, rms: Double) {
        if (channel.state != ChannelState.LISTENING && channel.state != ChannelState.DECODING) return
        updateMicSignalUi(rms)
        val events = decoder.onFrame(timestampMs, rms)
        if (events.isNotEmpty()) {
            handleDecoderEvents(events)
        }
    }

    private fun onMicError(t: Throwable) {
        micRunning = false
        log("麦克风异常: ${t.message}")
        channel.onError(getString(R.string.errcode_mic, t.message ?: "未知错误"))
        applyState()
    }

    private fun handleDecoderEvents(events: List<ListenerEvent>) {
        for (event in events) {
            when (event) {
                is ListenerEvent.SignalDetected -> {
                    log("检测到信号 @${event.timestampMs}ms")
                    val changed = channel.onSignalDetected()
                    if (changed || receivingBubble == null) {
                        resetReceiveBuffer()
                        receivingBubble = addBubble(
                            outgoing = false,
                            mainText = getString(R.string.receiving_placeholder),
                            metaText = "接收中",
                        )
                        morseText.text = "收 …"
                    }
                    applyState()
                }
                is ListenerEvent.BurstDetected -> {
                    if (event.ignored) {
                        log("Burst ${event.startMs}-${event.endMs} (${event.endMs - event.startMs}ms) 忽略: ${event.reason}")
                    } else {
                        log("Burst ${event.startMs}-${event.endMs} (${event.endMs - event.startMs}ms) peak=${formatRms(event.peakRms)}")
                    }
                }
                is ListenerEvent.ElementEmitted -> {
                    log("元素 ${event.element} -> ${event.code}")
                    renderHighlightedCode("收", event.code, event.code.length - 1)
                    receivingBubble?.meta?.text = "接收中 · ${event.code}"
                }
                is ListenerEvent.CodeCompleted -> {
                    val symbol = event.symbol ?: CharEncoder.PLACEHOLDER
                    receivedCodes += event.code
                    receivedSymbols += symbol
                    log("码 ${event.code} -> ${event.symbol ?: "?"}")
                    updateReceivingPartial()
                }
                is ListenerEvent.MessageFinalized -> {
                    val plain = encoder.decode(event.symbols)
                    log("定稿 ${event.symbols.joinToString("")} -> $plain")
                    finishReceiving(event.symbols, plain)
                }
            }
        }
    }

    private fun resetReceiveBuffer() {
        receivedSymbols.clear()
        receivedCodes.clear()
    }

    private fun partialDecodedText(): String = encoder.decodePartial(receivedSymbols)

    private fun updateReceivingPartial() {
        val refs = receivingBubble ?: return
        val partial = partialDecodedText()
        refs.main.text = if (partial.isEmpty()) {
            getString(R.string.receiving_placeholder)
        } else {
            "$partial…"
        }
        val tail = receivedSymbols.takeLast(16).joinToString("")
        refs.meta.text = "接收中 · 电码 ${if (receivedSymbols.size > 16) "…" else ""}$tail"
    }

    private fun finishReceiving(symbols: List<String>, plain: String) {
        val refs = receivingBubble
        if (refs != null) {
            refs.main.text = plain.ifEmpty { "(空消息)" }
            refs.main.setTextColor(color(R.color.bubble_incoming_text))
            refs.meta.text = "${getString(R.string.received_status)} · 电码 ${formatTelegraph(symbols)}"
            refs.meta.setTextColor(
                color(if (plain.contains('?')) R.color.warn else R.color.text_secondary)
            )
            refs.meta.alpha = 0.9f
            scrollMessagesToBottom()
        }
        receivingBubble = null
        resetReceiveBuffer()
        morseText.text = getString(R.string.morse_idle)
        resetMicSignalUi()
        channel.onMessageFinalized()
        applyState()
    }

    // ---------------- 发送 ----------------

    private fun selectProfile(index: Int) {
        if (channel.state != ChannelState.LISTENING || previewing) return
        if (index !in profiles.indices || index == currentProfileIndex) return
        currentProfileIndex = index
        updateChipStyles()
        log("切换音效 -> ${profiles[index].id}")
    }

    private fun previewProfile(index: Int) {
        if (channel.state != ChannelState.LISTENING || previewing) return
        if (index !in profiles.indices) return
        if (index != currentProfileIndex) {
            currentProfileIndex = index
            updateChipStyles()
        }
        val profile = profiles[currentProfileIndex]
        previewing = true
        removeTailCallback()
        stopMicIfRunning()
        applyState()

        val clip = clipFor(profile)
        val plan = TransmissionPlanner.previewPlan(timing)
        val pcm = trackBuilder.build(plan, clip, timing)
        showMicMuted(getString(R.string.signal_preview_muted))
        log("试听 ${profile.id}")
        morseText.text = "试听 ${profile.chipLabel}：.  -"
        transmitter.play(
            pcm = pcm,
            onProgress = { },
            onFinished = {
                if (previewing) {
                    previewing = false
                    resetMicSignalUi()
                    morseText.text = getString(R.string.morse_idle)
                    if (channel.state == ChannelState.LISTENING) startMicIfNeeded()
                    applyState()
                }
            },
            onError = { t ->
                if (previewing) {
                    previewing = false
                    resetMicSignalUi()
                    log("试听失败: ${t.message}")
                    if (channel.state == ChannelState.LISTENING) startMicIfNeeded()
                    applyState()
                }
            },
        )
    }

    private fun clipFor(profile: SoundProfile): PcmClip =
        clipCache.getOrPut(profile.id) { WavReader.read(this, profile.burstResId) }

    private fun resendMessage(text: String) {
        if (channel.state != ChannelState.LISTENING || previewing) {
            Toast.makeText(this, R.string.resend_busy, Toast.LENGTH_SHORT).show()
            return
        }
        startSend(textOverride = text)
    }

    /**
     * 发送一条消息。textOverride 为空时取输入框内容并清空输入框；
     * 旧气泡的“重发”会传入历史文本，不改动当前输入框。
     */
    private fun startSend(textOverride: String? = null) {
        if (channel.state != ChannelState.LISTENING || previewing) return
        val text = (textOverride ?: inputEdit.text.toString()).trim()
        if (text.isEmpty()) return
        if (!MixedTextEncoder.isWithinLimit(text)) {
            Toast.makeText(this, R.string.limit_exceeded, Toast.LENGTH_SHORT).show()
            return
        }
        val groups = encoder.encodeGroups(text)
        if (groups.isEmpty()) return

        val profile = profiles[currentProfileIndex]
        val clip = clipFor(profile)
        val plan = TransmissionPlanner.plan(groups, timing)
        val pcm = trackBuilder.build(plan, clip, timing)

        removeTailCallback()
        transmitter.stop()
        stopMicIfRunning()
        previewing = false

        if (!channel.requestSend()) {
            startMicIfNeeded()
            applyState()
            return
        }

        val unknownCount = groups.count { it.size == 1 && it[0] == CharEncoder.PLACEHOLDER }
        val telegraph = formatTelegraph(groups.flatten())
        val initialMeta = buildString {
            append(getString(R.string.sending_status, 0))
            append(" · 电码 ").append(telegraph)
            if (unknownCount > 0) append(" · 含 ").append(unknownCount).append(" 个 ?")
        }
        sendingBubble = addBubble(
            outgoing = true,
            mainText = text,
            metaText = initialMeta,
        )
        if (textOverride == null) {
            inputEdit.text.clear()
        }
        lastSendElementKey = null
        lastSendPercent = -1
        showMicMuted(getString(R.string.signal_sending_muted))

        log("开始发送 [${profile.id}] \"$text\" 电码=$telegraph 时长=${plan.soundEndMs}ms")
        applyState()

        transmitter.play(
            pcm = pcm,
            onProgress = { fraction ->
                handleSendProgress(plan, fraction, telegraph)
            },
            onFinished = {
                handleSendFinished(telegraph)
            },
            onError = { t ->
                handleSendError(t)
            },
        )
    }

    private fun handleSendProgress(plan: TransmissionPlan, fraction: Float, telegraph: String) {
        if (channel.state != ChannelState.SENDING) return
        val elapsed = (plan.soundEndMs * fraction).toLong()
        val percent = (fraction * 100).toInt().coerceIn(0, 100)

        val element = plan.elementAt(elapsed)
        val key = element?.let { "${it.startMs}:${it.elementIndex}" }
        if (key != lastSendElementKey || percent != lastSendPercent) {
            lastSendElementKey = key
            lastSendPercent = percent
            if (element != null) {
                renderHighlightedCode("发", element.code, element.elementIndex)
            }
            sendingBubble?.meta?.text = buildString {
                append(getString(R.string.sending_status, percent))
                append(" · 电码 ").append(telegraph)
            }
        }
    }

    private fun handleSendFinished(telegraph: String) {
        if (channel.state != ChannelState.SENDING) return
        showMicMuted(getString(R.string.signal_finishing))
        sendingBubble?.meta?.text =
            "${getString(R.string.sent_status)} · 电码 $telegraph"
        sendingBubble?.resend?.visibility = View.VISIBLE
        channel.onPlaybackFinished()
        log("声音播放完毕，收尾静音 ${timing.tailMs}ms")
        applyState()

        removeTailCallback()
        val runnable = Runnable {
            tailRunnable = null
            if (channel.state == ChannelState.FINISHING) {
                channel.onTailFinished()
                sendingBubble = null
                morseText.text = getString(R.string.morse_idle)
                startMicIfNeeded()
                applyState()
                log("收尾结束，恢复监听")
            }
        }
        tailRunnable = runnable
        mainHandler.postDelayed(runnable, timing.tailMs)
    }

    private fun handleSendError(t: Throwable) {
        log("播放失败: ${t.message}")
        resetMicSignalUi()
        transmitter.stop()
        sendingBubble?.let { refs ->
            refs.bubble.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(color(R.color.error))
            }
            refs.meta.text = getString(R.string.errcode_playback, t.message ?: "未知错误")
            refs.meta.setTextColor(color(R.color.bubble_outgoing_text))
            refs.resend?.visibility = View.VISIBLE
        }
        sendingBubble = null
        channel.onError(getString(R.string.errcode_playback, t.message ?: "未知错误"))
        applyState()
    }

    private fun removeTailCallback() {
        tailRunnable?.let { mainHandler.removeCallbacks(it) }
        tailRunnable = null
    }

    // ---------------- 消息气泡与可视化 ----------------

    private fun addBubble(
        outgoing: Boolean,
        mainText: String,
        metaText: String,
    ): BubbleRefs {
        placeholderView?.let {
            messageContainer.removeView(it)
            placeholderView = null
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (outgoing) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(3)
                bottomMargin = dp(3)
            }
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(color(if (outgoing) R.color.bubble_outgoing else R.color.bubble_incoming))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val mainColor = color(
            if (outgoing) R.color.bubble_outgoing_text else R.color.bubble_incoming_text
        )
        val main = TextView(this).apply {
            text = mainText
            textSize = 15f
            setTextColor(mainColor)
            maxWidth = dp(250)
            // 必须显式 WRAP_CONTENT：vertical LinearLayout 默认子 View 宽度是 MATCH_PARENT，
            // 在宽高都是 WRAP_CONTENT 的气泡里会导致测量异常（重发按钮出现后气泡缩窄、文字被裁掉）。
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val meta = TextView(this).apply {
            text = metaText
            textSize = 10f
            setLineSpacing(0f, 1.15f)
            setTextColor(
                if (outgoing) mainColor else color(R.color.text_secondary)
            )
            alpha = if (outgoing) 0.85f else 0.95f
            maxWidth = dp(250)
            setPadding(0, dp(2), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        bubble.addView(main)
        bubble.addView(meta)

        val resend = if (outgoing) {
            TextView(this).apply {
                text = getString(R.string.resend)
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(mainColor)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), Color.argb(150, 255, 255, 255))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(5)
                    gravity = Gravity.END
                }
                visibility = View.GONE
                setOnClickListener { resendMessage(mainText) }
            }.also { bubble.addView(it) }
        } else {
            null
        }

        row.addView(bubble)
        messageContainer.addView(row)
        scrollMessagesToBottom()
        return BubbleRefs(row, bubble, main, meta, resend)
    }

    private fun scrollMessagesToBottom() {
        messageScroll.post { messageScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun renderHighlightedCode(prefix: String, code: String, highlightIndex: Int) {
        val sb = SpannableStringBuilder()
        sb.append(prefix).append(" ")
        val baseStart = sb.length
        sb.append(code)
        if (highlightIndex in code.indices) {
            val start = baseStart + highlightIndex
            val end = start + 1
            sb.setSpan(
                BackgroundColorSpan(color(R.color.accent_soft)),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            sb.setSpan(
                ForegroundColorSpan(color(R.color.accent)),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            sb.setSpan(
                StyleSpan(Typeface.BOLD),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        morseText.text = sb
    }

    private fun formatTelegraph(symbols: List<String>): String {
        val parts = ArrayList<String>()
        val digits = StringBuilder()
        val letters = StringBuilder()
        var chineseMode = false

        fun flushDigits() {
            if (digits.isNotEmpty()) {
                parts += digits.toString()
                digits.setLength(0)
            }
        }

        fun flushLetters() {
            if (letters.isEmpty()) return
            var i = 0
            while (i < letters.length) {
                val end = minOf(i + MixedTextEncoder.CHINESE_CODE_LETTERS, letters.length)
                parts += letters.substring(i, end)
                i = end
            }
            letters.setLength(0)
        }

        for (s in symbols) {
            if (s == MixedTextEncoder.MODE_MARKER) {
                if (chineseMode) {
                    flushLetters()
                    chineseMode = false
                } else {
                    flushDigits()
                    chineseMode = true
                    letters.setLength(0)
                }
                parts += s
                continue
            }
            if (chineseMode) {
                if (s.length == 1 && s[0] in 'A'..'Z') {
                    letters.append(s[0])
                } else {
                    flushLetters()
                    parts += s
                }
                continue
            }
            if (s.length == 1 && s[0] in '0'..'9') {
                digits.append(s[0])
                if (digits.length == 4) flushDigits()
            } else {
                flushDigits()
                parts += s
            }
        }
        flushDigits()
        flushLetters()
        return parts.joinToString(" ")
    }

    private fun formatRms(rms: Double): String = String.format(Locale.US, "%.3f", rms)

    // ---------------- 工具 ----------------

    private fun log(message: String) {
        val line = "${timeFormat.format(Date())}  $message"
        debugLines += line
        while (debugLines.size > 200) debugLines.removeAt(0)
        debugText.text = debugLines.joinToString("\n")
        if (debugPanel.visibility == View.VISIBLE) {
            debugScroll.post { debugScroll.fullScroll(View.FOCUS_DOWN) }
        }
        Log.d(TAG, message)
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}