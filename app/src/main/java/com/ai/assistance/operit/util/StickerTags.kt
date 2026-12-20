package com.ai.assistance.operit.util

/**
 * 表情包标签：`<sticker name="名称"></sticker>`。
 *
 * 必须使用成对标签：消息流的 XML 解析（streamnative StreamXmlPlugin）会把自闭合标签
 * `<x/>` 当成普通文本，只有成对标签才会成为可渲染的 XML 块。
 * 整条消息只有一个表情包时（含 AI 误写的自闭合形式），气泡层直接按图片显示、不画气泡。
 */
object StickerTags {
    const val TAG_NAME = "sticker"

    private val PAIRED_REGEX =
        Regex("""<sticker\b([^>]*)>(.*?)</sticker>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SELF_CLOSING_REGEX =
        Regex("""<sticker\b([^>]*?)/>""", RegexOption.IGNORE_CASE)
    private val NAME_ATTR_REGEX =
        Regex("""\bname\s*=\s*(["'])(.*?)\1""", RegexOption.IGNORE_CASE)

    /** 从一个 sticker 标签里取名称：优先 name 属性，其次标签内文字。 */
    fun extractName(xml: String): String? {
        val trimmed = xml.trim()
        PAIRED_REGEX.find(trimmed)?.let { match ->
            return nameFrom(match.groupValues[1], match.groupValues[2])
        }
        SELF_CLOSING_REGEX.find(trimmed)?.let { match ->
            return nameFrom(match.groupValues[1], "")
        }
        return null
    }

    /** 整条内容恰好是一个 sticker 标签时返回其名称。 */
    fun singleStickerName(content: String): String? {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        PAIRED_REGEX.matchEntire(trimmed)?.let { match ->
            return nameFrom(match.groupValues[1], match.groupValues[2])
        }
        SELF_CLOSING_REGEX.matchEntire(trimmed)?.let { match ->
            return nameFrom(match.groupValues[1], "")
        }
        return null
    }

    fun build(name: String): String {
        val escaped = name.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        return "<sticker name=\"$escaped\"></sticker>"
    }

    private fun nameFrom(attrs: String, inner: String): String? {
        val attrName = NAME_ATTR_REGEX.find(attrs)?.groupValues?.get(2)?.let { unescape(it) }?.trim()
        if (!attrName.isNullOrEmpty()) return attrName
        val innerName = unescape(inner).trim()
        return innerName.ifEmpty { null }
    }

    private fun unescape(value: String): String =
        value.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
