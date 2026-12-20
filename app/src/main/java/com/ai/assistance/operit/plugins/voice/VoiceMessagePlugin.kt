package com.ai.assistance.operit.plugins.voice

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.voice.VoiceServiceFactory
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.plugins.OperitPlugin
import com.ai.assistance.operit.ui.common.markdown.XmlRenderPlugin
import com.ai.assistance.operit.ui.common.markdown.XmlRenderPluginRegistry
import com.ai.assistance.operit.ui.common.markdown.XmlRenderResult
import com.ai.assistance.operit.ui.features.chat.components.voice.VoiceMessageBubbleContent
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.util.TtsCleaner
import com.ai.assistance.operit.util.TtsSegmenter
import com.ai.assistance.operit.util.VoiceMessageTags
import com.ai.assistance.operit.util.stream.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * AI 语音消息：`<voice>文本</voice>` 渲染为语音气泡，点击用现有 TTS（VoiceServiceFactory 当前配置）播放，
 * 文字默认折叠。注册为 XML 渲染插件后，Waifu 分句链路（XmlRenderPluginRegistry.supportsTag）也会保留该标签。
 */
object VoiceMessagePlugin : OperitPlugin {
    override val id: String = "builtin.voice_message"

    override fun register() {
        XmlRenderPluginRegistry.register(VoiceXmlRenderPlugin)
    }
}

private object VoiceXmlRenderPlugin : XmlRenderPlugin {
    override val id: String = "builtin.voice_message.xml-render"

    override fun supports(tagName: String): Boolean {
        return tagName.trim().equals(VoiceMessageTags.AI_TAG_NAME, ignoreCase = true)
    }

    override suspend fun resolve(
        context: Context,
        xmlContent: String,
        tagName: String,
        textColor: Color,
        xmlStream: Stream<String>?
    ): XmlRenderResult? {
        val spokenText = VoiceMessageTags.extractAiVoiceText(xmlContent)
        val duration = VoiceMessageTags.estimateDurationSeconds(spokenText)
        return XmlRenderResult.ComposableRender { modifier, color, _ ->
            val appContext = LocalContext.current.applicationContext
            val playingText by AiVoicePlayback.playingText.collectAsState()
            val isPlaying = playingText == spokenText
            VoiceMessageBubbleContent(
                transcript = spokenText,
                durationSeconds = duration,
                contentColor = color,
                isPlaying = isPlaying,
                onPlayClick = {
                    if (isPlaying) {
                        AiVoicePlayback.stop(appContext)
                    } else {
                        AiVoicePlayback.play(appContext, spokenText)
                    }
                },
                modifier = modifier.padding(vertical = 2.dp),
            )
        }
    }
}

/** 语音气泡的播放状态：同一时间只播放一条，再次点击停止。 */
internal object AiVoicePlayback {
    private const val TAG = "AiVoicePlayback"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var playJob: Job? = null
    private val playingTextMutable = MutableStateFlow<String?>(null)
    val playingText: StateFlow<String?> = playingTextMutable.asStateFlow()

    fun play(context: Context, text: String) {
        if (text.isBlank()) return
        playJob?.cancel()
        playingTextMutable.value = text
        playJob = scope.launch {
            try {
                val service = VoiceServiceFactory.getInstance(context)
                if (!service.isInitialized && !service.initialize()) {
                    Toast.makeText(context, context.getString(R.string.chat_voice_service_init_failed), Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val cleanerRegexs = SpeechServiceProfilesPreferences(context).getCurrentTtsProfile().cleanerRegexs
                val cleaned = TtsCleaner.cleanForSpeech(text, cleanerRegexs)
                var first = true
                for (segment in TtsSegmenter.split(cleaned)) {
                    val ok = service.speak(text = segment, interrupt = first)
                    first = false
                    if (!ok) {
                        Toast.makeText(context, context.getString(R.string.chat_speak_failed), Toast.LENGTH_SHORT).show()
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "播放语音消息失败", e)
                Toast.makeText(
                    context,
                    context.getString(R.string.chat_speak_message_failed, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                if (playingTextMutable.value == text) {
                    playingTextMutable.value = null
                }
            }
        }
    }

    fun stop(context: Context) {
        playJob?.cancel()
        playJob = null
        playingTextMutable.value = null
        scope.launch {
            VoiceServiceFactory.getInstance(context).stop()
        }
    }
}
