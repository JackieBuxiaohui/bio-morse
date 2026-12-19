package biomorse.app.profile

import androidx.annotation.RawRes
import biomorse.app.R

/**
 * 可插拔的动物音效配置：每种动物只需要提供一个「单声短叫」WAV。
 *
 * 协议固定：单声 = 点，连续两声 = 划；节奏与阈值在 core 层统一，不随物种变化。
 */
data class SoundProfile(
    val id: String,
    /** 选择器上显示的名字，例如「狗」。 */
    val displayName: String,
    /** 拟声词，例如「汪」。 */
    val callName: String,
    @RawRes val burstResId: Int,
) {
    val chipLabel: String get() = "$displayName $callName"
}

object SoundProfileCatalog {
    val all: List<SoundProfile> = listOf(
        SoundProfile(id = "tone", displayName = "测试音", callName = "哔", burstResId = R.raw.tone_test),
        SoundProfile(id = "dog", displayName = "狗", callName = "汪", burstResId = R.raw.bark_dog),
        SoundProfile(id = "cat", displayName = "猫", callName = "喵", burstResId = R.raw.meow_cat),
        SoundProfile(id = "duck", displayName = "鸭", callName = "嘎", burstResId = R.raw.quack_duck),
    )
}