package com.ai.assistance.operit.data.converter

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDateTime
import java.util.UUID

/**
 * SillyTavern 聊天记录（.jsonl）转换器。
 *
 * 格式：每行一个 JSON 对象。
 * - 首行通常是元数据：{"user_name": "...", "character_name": "...", "create_date": "...", "chat_metadata": {...}}
 * - 其余每行是一条消息：{"name": "...", "is_user": true/false, "is_system": false, "send_date": "...", "mes": "..."}
 * 没有 `mes` 字段的行（元数据行）不产生消息。`is_system` 为 true 的旁白行跳过。
 */
class SillyTavernConverter : ChatFormatConverter {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override fun convert(content: String): List<ChatHistory> {
        var characterName: String? = null
        val baseTimestamp = System.currentTimeMillis()
        val messages = mutableListOf<ChatMessage>()

        content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEachIndexed { index, line ->
                val obj = try {
                    json.parseToJsonElement(line) as? JsonObject
                } catch (e: Exception) {
                    throw ConversionException(
                        OperitApplication.instance.getString(R.string.sillytavern_parse_line_failed, index + 1),
                        e
                    )
                } ?: return@forEachIndexed

                obj["character_name"]?.jsonPrimitive?.contentOrNull?.let { characterName = it }

                val mes = obj["mes"]?.jsonPrimitive?.contentOrNull ?: return@forEachIndexed
                if (mes.isBlank()) return@forEachIndexed
                if (obj["is_system"]?.jsonPrimitive?.booleanOrNull == true) return@forEachIndexed

                val isUser = obj["is_user"]?.jsonPrimitive?.booleanOrNull == true
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                messages.add(
                    ChatMessage(
                        sender = if (isUser) "user" else "ai",
                        content = mes,
                        timestamp = baseTimestamp + index * 100L,
                        roleName = if (isUser) "" else name,
                        provider = "imported",
                        modelName = "sillytavern"
                    )
                )
            }

        if (messages.isEmpty()) {
            return emptyList()
        }

        val titleName = characterName?.takeIf { it.isNotBlank() }
        val title = if (titleName != null) {
            OperitApplication.instance.getString(R.string.sillytavern_import_title, titleName)
        } else {
            OperitApplication.instance.getString(R.string.sillytavern_import_title_plain)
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

    override fun getSupportedFormat(): ChatFormat = ChatFormat.SILLYTAVERN
}
