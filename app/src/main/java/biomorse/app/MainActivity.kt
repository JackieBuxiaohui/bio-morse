package biomorse.app

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import biomorse.core.morse.CharEncoder
import biomorse.core.morse.ChineseTelegraphEncoder
import biomorse.core.morse.MorseCodec

/**
 * v0.1 壳工程：只做中文电码 / 摩斯码的编码预览。
 * 后续按 docs/interaction-design.md 接入录音、播放与状态机。
 */
class MainActivity : AppCompatActivity() {

    private val encoder = ChineseTelegraphEncoder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val inputEdit = findViewById<EditText>(R.id.inputEdit)
        val counterText = findViewById<TextView>(R.id.counterText)
        val previewButton = findViewById<Button>(R.id.previewButton)
        val resultText = findViewById<TextView>(R.id.resultText)

        inputEdit.filters = arrayOf(
            InputFilter.LengthFilter(ChineseTelegraphEncoder.MAX_CHINESE_MESSAGE_CHARS)
        )

        fun updateCounter() {
            counterText.text = getString(
                R.string.counter_format,
                inputEdit.text.toString().count { !it.isWhitespace() }
            )
        }
        inputEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateCounter()
        })
        updateCounter()

        previewButton.setOnClickListener {
            val text = inputEdit.text.toString().trim()
            if (text.isEmpty()) {
                resultText.text = getString(R.string.preview_placeholder)
                return@setOnClickListener
            }
            resultText.text = buildPreview(text)
        }
    }

    private fun buildPreview(text: String): String {
        val symbols = encoder.encode(text)
        val groups = mutableListOf<List<String>>()
        var i = 0
        while (i < symbols.size) {
            if (symbols[i] == CharEncoder.PLACEHOLDER) {
                groups += listOf(symbols[i])
                i += 1
            } else {
                val end = minOf(i + ChineseTelegraphEncoder.CODE_LENGTH, symbols.size)
                groups += symbols.subList(i, end)
                i = end
            }
        }
        val telegraph = groups.joinToString(" ") { it.joinToString("") }
        val morse = groups.joinToString(" / ") { MorseCodec.format(it) }
        val unsupported = symbols.count { it == CharEncoder.PLACEHOLDER }

        return buildString {
            append("中文电码：\n").append(telegraph).append("\n\n")
            append("摩斯码：\n").append(morse)
            if (unsupported > 0) {
                append("\n\n有 ").append(unsupported)
                    .append(" 个字符不在电码表内，已用 ? 占位。")
            }
        }
    }
}