package com.ai.assistance.operit.ui.features.chat.components.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.util.VoiceMessageTags

/**
 * 用户气泡正文：内容是一条语音消息（`<voice_message>`）时画语音条，否则照常显示文字。
 * 用在气泡/光标两种样式的用户消息里，替换原来的 `Text(text = textContent, ...)`。
 */
@Composable
fun UserMessageBodyText(
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val voice = remember(text) { VoiceMessageTags.parseUserVoice(text) }
    if (voice == null) {
        Text(text = text, color = color, style = style, modifier = modifier)
    } else {
        VoiceMessageBubbleContent(
            transcript = voice.transcript,
            durationSeconds = voice.durationSeconds,
            contentColor = color,
            isPlaying = false,
            onPlayClick = null,
            modifier = modifier,
        )
    }
}

/**
 * 语音气泡内容：图标 + 波形 + 时长，下方「转文字」可折叠显示文本。
 * onPlayClick 为 null 时（用户语音，没有保存录音）只提供展开/收起转写文本。
 */
@Composable
fun VoiceMessageBubbleContent(
    transcript: String,
    durationSeconds: Int,
    contentColor: Color,
    isPlaying: Boolean,
    onPlayClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(transcript) { mutableStateOf(false) }
    val barWidth = (56 + durationSeconds.coerceIn(1, 60) * 3).dp

    Column(modifier = modifier.widthIn(min = 96.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable {
                if (onPlayClick != null) onPlayClick() else expanded = !expanded
            },
        ) {
            if (onPlayClick != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .background(contentColor.copy(alpha = 0.14f), RoundedCornerShape(14.dp)),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription =
                            stringResource(if (isPlaying) R.string.voice_message_stop else R.string.voice_message_play),
                        tint = contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = contentColor.copy(alpha = if (isPlaying) 1f else 0.8f),
                modifier = Modifier.size(20.dp),
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .width(barWidth.coerceAtMost(200.dp))
                    .height(2.dp)
                    .background(contentColor.copy(alpha = 0.25f), RoundedCornerShape(1.dp)),
            )
            Text(
                text = stringResource(R.string.voice_message_duration, durationSeconds),
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
            )
        }

        if (transcript.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { expanded = !expanded },
            ) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.voice_message_hide_text else R.string.voice_message_show_text
                    ),
                    color = contentColor.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall,
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = contentColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(14.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = transcript,
                    color = contentColor,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
