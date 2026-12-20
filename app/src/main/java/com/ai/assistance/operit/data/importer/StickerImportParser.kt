package com.ai.assistance.operit.data.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.InputStream

/**
 * 表情包导入文件解析。
 *
 * - txt：每行 `名称:链接` 或 `名称：链接`（链接需以 http:// 或 https:// 开头），空行和 `#` 开头的行忽略。
 * - json：
 *   - 数组：元素为 `{"name": "...", "url": "...", "group": "..."}` 或字符串 `"名称:链接"`；
 *   - 对象：`{"stickers": [...]}`（可带 `"group"`）、单个 `{"name", "url"}`、
 *     `{"名称": "链接"}` 映射，或 `{"分组名": [...]}` 按分组的映射。
 *   - `url` 也接受 `src` / `link`，`group` 也接受 `category`。
 * - docx：段落文本按 txt 规则解析；内嵌图片按出现顺序导出，名称取图片所在段落的文字，
 *   没有文字时取上一段短文字（≤ [MAX_DOCX_LABEL_LENGTH] 字），否则为「文件名_序号」。
 */
object StickerImportParser {

    data class UrlEntry(val name: String, val url: String, val group: String?)

    data class ImageEntry(val name: String, val bytes: ByteArray, val extension: String)

    data class DocxContent(val urlEntries: List<UrlEntry>, val images: List<ImageEntry>)

    private const val MAX_DOCX_LABEL_LENGTH = 20

    private val LINE_REGEX = Regex("^\\s*(.+?)\\s*[:：]\\s*(https?://\\S+)\\s*$", RegexOption.IGNORE_CASE)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseText(content: String): List<UrlEntry> {
        return content.replace("\r\n", "\n").lines().mapNotNull { parseLine(it, null) }
    }

    private fun parseLine(line: String, group: String?): UrlEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
        val match = LINE_REGEX.find(trimmed) ?: return null
        val name = match.groupValues[1].trim()
        if (name.isEmpty()) return null
        return UrlEntry(name = name, url = match.groupValues[2], group = group)
    }

    fun parseJson(content: String): List<UrlEntry> {
        return parseElement(json.parseToJsonElement(content), null)
    }

    private fun parseElement(element: JsonElement, group: String?): List<UrlEntry> {
        return when (element) {
            is JsonArray -> element.flatMap { item ->
                when (item) {
                    is JsonPrimitive -> listOfNotNull(item.contentOrNull?.let { parseLine(it, group) })
                    else -> parseElement(item, group)
                }
            }
            is JsonObject -> parseObject(element, group)
            is JsonPrimitive -> listOfNotNull(element.contentOrNull?.let { parseLine(it, group) })
        }
    }

    private fun parseObject(obj: JsonObject, group: String?): List<UrlEntry> {
        val objGroup = obj.string("group") ?: obj.string("category") ?: group
        val listKey = listOf("stickers", "items", "emojis", "list").firstOrNull { obj[it] is JsonArray }
        if (listKey != null) {
            return parseElement(obj.getValue(listKey), objGroup)
        }
        val url = obj.string("url") ?: obj.string("src") ?: obj.string("link")
        val name = obj.string("name")
        if (url != null) {
            if (name.isNullOrBlank()) return emptyList()
            return listOf(UrlEntry(name = name.trim(), url = url.trim(), group = objGroup))
        }
        // 映射：{"名称": "链接"} 或 {"分组": [...]}
        return obj.entries.flatMap { (key, value) ->
            when (value) {
                is JsonPrimitive -> {
                    val link = value.contentOrNull?.trim().orEmpty()
                    if (link.startsWith("http://", ignoreCase = true) || link.startsWith("https://", ignoreCase = true)) {
                        listOf(UrlEntry(name = key.trim(), url = link, group = group))
                    } else {
                        emptyList()
                    }
                }
                is JsonArray, is JsonObject -> parseElement(value, key.trim())
            }
        }
    }

    fun parseDocx(input: InputStream, baseName: String): DocxContent {
        XWPFDocument(input).use { doc ->
            val urlEntries = mutableListOf<UrlEntry>()
            val images = mutableListOf<ImageEntry>()
            var lastShortText: String? = null
            doc.paragraphs.forEach { paragraph ->
                val text = paragraph.text.orEmpty().trim()
                if (text.isNotEmpty()) {
                    urlEntries.addAll(text.lines().mapNotNull { parseLine(it, null) })
                }
                val pictures = paragraph.runs.flatMap { run -> run.embeddedPictures }
                if (pictures.isEmpty()) {
                    lastShortText = text.takeIf { it.isNotEmpty() && it.length <= MAX_DOCX_LABEL_LENGTH }
                } else {
                    val label = text.takeIf { it.isNotEmpty() && it.length <= MAX_DOCX_LABEL_LENGTH } ?: lastShortText
                    pictures.forEachIndexed { index, picture ->
                        val data = picture.pictureData ?: return@forEachIndexed
                        val name = when {
                            label != null && pictures.size == 1 -> label
                            label != null -> "${label}_${index + 1}"
                            else -> "${baseName}_${images.size + 1}"
                        }
                        images.add(
                            ImageEntry(
                                name = name,
                                bytes = data.data,
                                extension = data.suggestFileExtension().orEmpty().lowercase()
                            )
                        )
                    }
                    lastShortText = null
                }
            }
            return DocxContent(urlEntries, images)
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
}
