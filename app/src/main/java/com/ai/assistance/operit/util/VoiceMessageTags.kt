package com.ai.assistance.operit.util

/**
 * 语音消息标签。
 *
 * - 用户语音：`<voice_message duration="秒">转写文本</voice_message>`，落库在用户消息里，
 *   界面据此画语音气泡；发给模型前由 [toModelText] 还原成纯转写文本，模型只看到转写内容。
 * - AI 语音：`<voice>要用语音说的内容</voice>`，由 VoiceMessagePlugin 作为 XML 渲染插件
 *   渲染成可点击播放（现有 TTS）的语音气泡。必须是成对标签（流式 XML 解析不认自闭合）。
 */
object VoiceMessageTags {
    const val USER_TAG_NAME = "voice_message"
    const val AI_TAG_NAME = "voice"

    data class UserVoice(
        val transcript: String,
        val durationSeconds: Int,
    )

    private val USER_VOICE_REGEX =
        Regex(
            """<voice_message\b([^>]*)>(.*?)</voice_message>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
    private val DURATION_ATTR_REGEX =
        Regex("""\bduration\s*=\s*(["'])(\d+)\1""", RegexOption.IGNORE_CASE)
    private val AI_VOICE_REGEX =
        Regex(
            """<voice\b[^>]*>(.*?)</voice>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
    private val ANY_TAG_REGEX = Regex("""<[^>]+>""")

    fun buildUserVoice(transcript: String, durationSeconds: Int): String {
        val safeDuration = durationSeconds.coerceAtLeast(1)
        return "<voice_message duration=\"$safeDuration\">${escape(transcript.trim())}</voice_message>"
    }

    /** 整条（已去掉 reply/memory 等标记的）用户文本恰好是一条语音消息时返回其内容。 */
    fun parseUserVoice(content: String): UserVoice? {
        val match = USER_VOICE_REGEX.matchEntire(content.trim()) ?: return null
        val duration = DURATION_ATTR_REGEX.find(match.groupValues[1])?.groupValues?.get(2)?.toIntOrNull() ?: 1
        return UserVoice(
            transcript = unescape(match.groupValues[2]).trim(),
            durationSeconds = duration.coerceAtLeast(1),
        )
    }

    fun containsUserVoice(content: String): Boolean = USER_VOICE_REGEX.containsMatchIn(content)

    /** 发给模型前：把用户语音标签替换成其中的转写文本。 */
    fun toModelText(content: String): String {
        if (!content.contains("<voice_message", ignoreCase = true)) return content
        return USER_VOICE_REGEX.replace(content) { match -> unescape(match.groupValues[2]).trim() }
    }

    /** AI `<voice>` 标签里的可朗读文字（去掉内部的其它标签）。 */
    fun extractAiVoiceText(xml: String): String {
        val inner = AI_VOICE_REGEX.find(xml.trim())?.groupValues?.get(1)
            ?: xml.trim()
                .replaceFirst(Regex("""^<voice\b[^>]*>""", RegexOption.IGNORE_CASE), "")
                .replaceFirst(Regex("""</voice>\s*$""", RegexOption.IGNORE_CASE), "")
        return unescape(ANY_TAG_REGEX.replace(inner, "")).trim()
    }

    /** 按字数估算 AI 语音时长（约每秒 4 个字），仅用于气泡显示。 */
    fun estimateDurationSeconds(text: String): Int =
        (text.trim().length / 4).coerceIn(1, 60)

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun unescape(value: String): String =
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")
}
