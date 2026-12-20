package com.ai.assistance.operit.data.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * 世界书解析。
 *
 * Operit 里世界书以一个提示词标签（TagType.FUNCTION）的形式挂在角色卡上，内容格式与
 * CharacterCardManager.createCharacterCardFromTavernJson 导入酒馆角色卡内嵌 character_book 时一致：
 * 每个条目 `[标题]\n内容`，条目之间空一行。
 *
 * 支持的输入：
 * - JSON
 *   - SillyTavern 独立世界书：`{"entries": {"0": {"key": [...], "comment": "...", "content": "...", "disable": false}, ...}}`
 *   - 角色卡内嵌世界书 / V2 character_book：`{"entries": [{"keys": [...], "name": "...", "content": "...", "enabled": true}]}`，
 *     或整张酒馆角色卡 `{"data": {"character_book": {...}}}`
 *   - Operit 提示词标签导出：`{"format": "operit_prompt_tags", "tags": [{"name", "promptContent"}]}`
 * - 纯文本（txt / docx 提取的文本）
 *   - 有行首 `【标题】` 时按标题切分，标题即关键词；
 *   - 否则按空行切分，多行块的首行作为标题，单行块用「条目 N」。
 */
object WorldBookImporter {

    data class Entry(val title: String, val content: String)

    data class ParsedBook(val name: String?, val entries: List<Entry>)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val HEADING_REGEX = Regex("^\\s*【([^】\\n]+)】\\s*(.*)$")
    private const val MAX_FIRST_LINE_TITLE = 40

    fun parseJson(content: String, untitledEntryLabel: (Int) -> String): ParsedBook {
        val root = json.parseToJsonElement(content)
        val obj = root as? JsonObject
            ?: throw IllegalArgumentException("world book json must be an object")

        if (obj.string("format") == "operit_prompt_tags") {
            val tags = obj["tags"] as? JsonArray ?: JsonArray(emptyList())
            val entries = tags.mapIndexedNotNull { index, element ->
                val tag = element as? JsonObject ?: return@mapIndexedNotNull null
                val body = tag.string("promptContent").orEmpty().trim()
                if (body.isEmpty()) return@mapIndexedNotNull null
                Entry(tag.string("name")?.takeIf { it.isNotBlank() } ?: untitledEntryLabel(index + 1), body)
            }
            return ParsedBook(null, entries)
        }

        val data = obj["data"] as? JsonObject
        val book = (data?.get("character_book") as? JsonObject)
            ?: (obj["character_book"] as? JsonObject)
            ?: obj
        val bookName = book.string("name")?.takeIf { it.isNotBlank() }
            ?: data?.string("name")?.takeIf { it.isNotBlank() }

        val rawEntries: List<JsonElement> = when (val entries = book["entries"]) {
            is JsonArray -> entries.toList()
            is JsonObject -> entries.values.toList()
            else -> throw IllegalArgumentException("world book json has no entries")
        }

        val parsed = rawEntries.mapIndexedNotNull { index, element ->
            val entry = element as? JsonObject ?: return@mapIndexedNotNull null
            if (entry.bool("disable") == true || entry.bool("enabled") == false) return@mapIndexedNotNull null
            val body = entry.string("content").orEmpty().trim()
            if (body.isEmpty()) return@mapIndexedNotNull null
            val keys = entry.stringList("keys").ifEmpty { entry.stringList("key") }
            val label = entry.string("comment")?.takeIf { it.isNotBlank() }
                ?: entry.string("name")?.takeIf { it.isNotBlank() }
            val title = when {
                label != null && keys.isNotEmpty() -> "$label (${keys.joinToString(", ")})"
                label != null -> label
                keys.isNotEmpty() -> keys.joinToString(", ")
                else -> untitledEntryLabel(index + 1)
            }
            Entry(title, body)
        }
        return ParsedBook(bookName, parsed)
    }

    fun parseText(content: String, untitledEntryLabel: (Int) -> String): ParsedBook {
        val lines = content.replace("\r\n", "\n").lines()
        val hasHeadings = lines.any { HEADING_REGEX.matches(it) }
        val entries = if (hasHeadings) splitByHeadings(lines, untitledEntryLabel) else splitByBlankLines(lines, untitledEntryLabel)
        return ParsedBook(null, entries)
    }

    private fun splitByHeadings(lines: List<String>, untitledEntryLabel: (Int) -> String): List<Entry> {
        val result = mutableListOf<Entry>()
        var currentTitle: String? = null
        val body = StringBuilder()
        fun flush() {
            val text = body.toString().trim()
            if (text.isEmpty()) return
            // 第一个【标题】之前的内容（前言）单独成一条，避免丢失
            result.add(Entry(currentTitle ?: untitledEntryLabel(result.size + 1), text))
        }
        lines.forEach { line ->
            val match = HEADING_REGEX.find(line)
            if (match != null) {
                flush()
                currentTitle = match.groupValues[1].trim()
                body.clear()
                val rest = match.groupValues[2].trim()
                if (rest.isNotEmpty()) body.append(rest).append('\n')
            } else {
                body.append(line).append('\n')
            }
        }
        flush()
        return result
    }

    private fun splitByBlankLines(lines: List<String>, untitledEntryLabel: (Int) -> String): List<Entry> {
        val blocks = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        lines.forEach { line ->
            if (line.isBlank()) {
                if (current.isNotEmpty()) blocks.add(current)
                current = mutableListOf()
            } else {
                current.add(line.trimEnd())
            }
        }
        if (current.isNotEmpty()) blocks.add(current)

        return blocks.mapIndexed { index, block ->
            val first = block.first().trim()
            if (block.size > 1 && first.length <= MAX_FIRST_LINE_TITLE) {
                Entry(first.trimEnd(':', '：'), block.drop(1).joinToString("\n").trim())
            } else {
                Entry(untitledEntryLabel(index + 1), block.joinToString("\n").trim())
            }
        }
    }

    /** 拼成挂到角色卡上的提示词标签内容（与酒馆角色卡导入的世界书格式一致）。 */
    fun toPromptContent(entries: List<Entry>): String {
        return entries.joinToString("\n\n") { "[${it.title}]\n${it.content}" }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.stringList(key: String): List<String> {
        return when (val value = this[key]) {
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
            is JsonPrimitive -> value.contentOrNull
                ?.split(',', '，')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            else -> emptyList()
        }
    }
}
