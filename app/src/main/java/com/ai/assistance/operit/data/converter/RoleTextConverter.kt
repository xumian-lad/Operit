package com.ai.assistance.operit.data.converter

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import java.time.LocalDateTime
import java.util.UUID

/**
 * 纯文本聊天记录转换器，格式为每行 `角色名：内容`（全角或半角冒号）。
 *
 * - 角色名属于 [userSpeakerNames]（忽略大小写）时记为用户消息，其余记为 AI 消息，roleName 为该角色名。
 * - 不含冒号、或冒号前超过 [MAX_SPEAKER_LENGTH] 个字符的行，视为上一条消息的续行（多行内容）。
 * - 空行保留为续行中的换行。
 */
class RoleTextConverter(
    private val userSpeakerNames: Set<String>
) : ChatFormatConverter {

    companion object {
        private const val MAX_SPEAKER_LENGTH = 24
        private val LINE_REGEX = Regex("^\\s*([^:：\\n]{1,$MAX_SPEAKER_LENGTH})\\s*[:：]\\s?(.*)$")

        val DEFAULT_USER_SPEAKER_NAMES = setOf("用户", "我", "user", "you", "human", "主人")
    }

    private data class PendingMessage(val speaker: String, val content: StringBuilder)

    override fun convert(content: String): List<ChatHistory> {
        val normalizedUserNames = userSpeakerNames.map { it.trim().lowercase() }.toSet()
        val pending = mutableListOf<PendingMessage>()

        content.replace("\r\n", "\n").lines().forEach { rawLine ->
            val match = LINE_REGEX.find(rawLine)
            if (match != null) {
                pending.add(
                    PendingMessage(
                        speaker = match.groupValues[1].trim(),
                        content = StringBuilder(match.groupValues[2])
                    )
                )
            } else {
                pending.lastOrNull()?.content?.append('\n')?.append(rawLine)
            }
        }

        val baseTimestamp = System.currentTimeMillis()
        val messages = pending.mapIndexedNotNull { index, item ->
            val text = item.content.toString().trim()
            if (text.isEmpty()) return@mapIndexedNotNull null
            val isUser = item.speaker.lowercase() in normalizedUserNames
            ChatMessage(
                sender = if (isUser) "user" else "ai",
                content = text,
                timestamp = baseTimestamp + index * 100L,
                roleName = if (isUser) "" else item.speaker,
                provider = "imported",
                modelName = "text"
            )
        }

        if (messages.isEmpty()) {
            throw ConversionException(OperitApplication.instance.getString(R.string.role_text_no_messages))
        }

        val aiName = messages.firstOrNull { it.sender == "ai" }?.roleName
        val title = if (!aiName.isNullOrBlank()) {
            OperitApplication.instance.getString(R.string.role_text_import_title, aiName)
        } else {
            OperitApplication.instance.getString(R.string.role_text_import_title_plain)
        }

        return listOf(
            ChatHistory(
                id = UUID.randomUUID().toString(),
                title = title,
                messages = messages,
                createdAt = LocalDateTime.now(),
                updatedAt = LocalDateTime.now(),
                group = OperitApplication.instance.getString(R.string.chat_import_group_name)
            )
        )
    }

    override fun getSupportedFormat(): ChatFormat = ChatFormat.PLAIN_TEXT
}
