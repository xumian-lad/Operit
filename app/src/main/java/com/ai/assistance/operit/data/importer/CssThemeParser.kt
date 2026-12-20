package com.ai.assistance.operit.data.importer

import kotlin.math.roundToInt

/**
 * 把 .css 文件里受支持的一小部分规则解析成主题设置值（不依赖 Android，便于单测）。
 *
 * 支持的子集（与 HARK_CHANGES.md / 主题设置里的帮助文字一致）：
 * - CSS 变量（任意选择器内，通常写在 :root）：
 *   --background-color/--bg-color/--bg、--background-image/--bg-image、--background-opacity、
 *   --primary-color/--primary/--theme-color、--accent-color/--secondary-color/--accent、
 *   --user-bubble-color/--user-bubble-bg/--user-bg、--user-text-color/--user-color、
 *   --ai-bubble-color/--ai-bubble-bg/--ai-bg、--ai-text-color/--ai-color（ai 也可写 assistant/bot/char）、
 *   --bubble-radius/--border-radius/--radius、--font-size、--blur/--glass-blur/--backdrop-blur
 * - 普通属性：
 *   页面选择器（html、body、:root、#app、.app、#chat、.chat、#sheld）里的
 *   background-color、background、background-image、font-size、opacity、filter: blur()、backdrop-filter: blur()；
 *   用户气泡选择器（含 user / is_user="true"）与 AI 气泡选择器（含 ai/assistant/bot/char、is_user="false"）里的
 *   background(-color)、color、border-radius、backdrop-filter；
 *   通用气泡选择器（.mes、.message、.bubble、.mes_block）里的 border-radius、backdrop-filter。
 * - 值：颜色 #rgb/#rgba/#rrggbb/#rrggbbaa、rgb()/rgba()、hsl()/hsla()、常用颜色名；var(--x) 引用；
 *   url("https://…") 或 url("data:image/…;base64,…")；长度 px/rem/em/%。
 * 其余规则（@media、@import、动画、选择器不认识或属性不支持的声明）一律忽略并计数。
 */
object CssThemeParser {

    data class Result(
        val backgroundColor: Int? = null,
        /** https:// 链接或 data: URI */
        val backgroundImage: String? = null,
        val backgroundOpacity: Float? = null,
        val backgroundBlur: Float? = null,
        val primaryColor: Int? = null,
        val accentColor: Int? = null,
        val userBubbleColor: Int? = null,
        val userTextColor: Int? = null,
        val aiBubbleColor: Int? = null,
        val aiTextColor: Int? = null,
        val bubbleRounded: Boolean? = null,
        val fontScale: Float? = null,
        val frostedBlur: Float? = null,
        val appliedCount: Int = 0,
        val ignoredCount: Int = 0,
        val ignoredAtRuleCount: Int = 0,
    ) {
        val isEmpty: Boolean get() = appliedCount == 0
    }

    private enum class Scope { PAGE, USER, AI, BUBBLE, OTHER }

    private data class Declaration(val scopes: Set<Scope>, val property: String, val value: String)

    private val COMMENT_REGEX = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)
    private val VAR_REGEX = Regex("""var\(\s*(--[\w-]+)\s*(?:,\s*([^)]*))?\)""")
    private val URL_REGEX = Regex("""url\(\s*(['"]?)(.*?)\1\s*\)""", RegexOption.DOT_MATCHES_ALL)
    private val BLUR_REGEX = Regex("""blur\(\s*([\d.]+)\s*(px|rem|em)?\s*\)""", RegexOption.IGNORE_CASE)
    private val LENGTH_REGEX = Regex("""^(-?[\d.]+)\s*(px|rem|em|%|pt)?""", RegexOption.IGNORE_CASE)

    fun parse(css: String): Result {
        val (declarations, atRuleCount) = collectDeclarations(COMMENT_REGEX.replace(css, ""))
        val variables = mutableMapOf<String, String>()
        declarations.filter { it.property.startsWith("--") }.forEach { variables[it.property] = it.value }

        var result = Result(ignoredAtRuleCount = atRuleCount)
        var applied = 0
        var ignored = 0

        for (decl in declarations) {
            val value = resolveVars(decl.value, variables).trim()
            val updated =
                if (decl.property.startsWith("--")) {
                    applyVariable(result, decl.property, value)
                } else {
                    applyProperty(result, decl.scopes, decl.property, value)
                }
            if (updated != null) {
                result = updated
                applied++
            } else {
                ignored++
            }
        }
        return result.copy(appliedCount = applied, ignoredCount = ignored)
    }

    private fun applyVariable(r: Result, name: String, value: String): Result? {
        val n = name.removePrefix("--").lowercase()
        val aiWords = listOf("ai", "assistant", "bot", "char")
        fun isAi(prefixes: List<String>) = aiWords.any { w -> prefixes.any { p -> n == "$w-$p" } }
        return when {
            n in setOf("background-color", "bg-color", "bg", "background") && !value.contains("url(") ->
                parseColor(value)?.let { r.copy(backgroundColor = it) }
            n in setOf("background-image", "bg-image", "background") ->
                parseImage(value)?.let { r.copy(backgroundImage = it) }
            n in setOf("background-opacity", "bg-opacity") ->
                parseFraction(value)?.let { r.copy(backgroundOpacity = it) }
            n in setOf("primary-color", "primary", "theme-color", "main-color") ->
                parseColor(value)?.let { r.copy(primaryColor = it) }
            n in setOf("accent-color", "secondary-color", "accent", "secondary") ->
                parseColor(value)?.let { r.copy(accentColor = it) }
            n in setOf("user-bubble-color", "user-bubble-bg", "user-bg", "user-bubble-background") ->
                parseColor(value)?.let { r.copy(userBubbleColor = it) }
            n in setOf("user-text-color", "user-color", "user-bubble-text") ->
                parseColor(value)?.let { r.copy(userTextColor = it) }
            isAi(listOf("bubble-color", "bubble-bg", "bg", "bubble-background")) ->
                parseColor(value)?.let { r.copy(aiBubbleColor = it) }
            isAi(listOf("text-color", "color", "bubble-text")) ->
                parseColor(value)?.let { r.copy(aiTextColor = it) }
            n in setOf("bubble-radius", "border-radius", "radius") ->
                parseLengthPx(value)?.let { r.copy(bubbleRounded = it > 0f) }
            n == "font-size" ->
                parseFontScale(value)?.let { r.copy(fontScale = it) }
            n in setOf("blur", "glass-blur", "backdrop-blur", "frosted-blur") ->
                (parseBlur(value) ?: parseLengthPx(value))?.let { r.copy(frostedBlur = it) }
            else -> null
        }
    }

    private fun applyProperty(r: Result, scopes: Set<Scope>, rawProperty: String, value: String): Result? {
        val property = rawProperty.lowercase().removePrefix("-webkit-")
        if (property == "backdrop-filter") {
            return parseBlur(value)?.let { r.copy(frostedBlur = it) }
        }
        return when {
            Scope.USER in scopes -> applyBubbleProperty(r, property, value, isUser = true)
            Scope.AI in scopes -> applyBubbleProperty(r, property, value, isUser = false)
            Scope.BUBBLE in scopes ->
                if (property == "border-radius") {
                    parseLengthPx(value)?.let { r.copy(bubbleRounded = it > 0f) }
                } else {
                    null
                }
            Scope.PAGE in scopes -> applyPageProperty(r, property, value)
            else -> null
        }
    }

    private fun applyPageProperty(r: Result, property: String, value: String): Result? {
        return when (property) {
            "background-color" -> parseColor(value)?.let { r.copy(backgroundColor = it) }
            "background-image" -> parseImage(value)?.let { r.copy(backgroundImage = it) }
            "background" -> {
                val image = parseImage(value)
                val color = parseColorInShorthand(value)
                if (image == null && color == null) {
                    null
                } else {
                    r.copy(
                        backgroundImage = image ?: r.backgroundImage,
                        backgroundColor = color ?: r.backgroundColor,
                    )
                }
            }
            "font-size" -> parseFontScale(value)?.let { r.copy(fontScale = it) }
            "opacity" -> parseFraction(value)?.let { r.copy(backgroundOpacity = it) }
            "filter" -> parseBlur(value)?.let { r.copy(backgroundBlur = it) }
            else -> null
        }
    }

    private fun applyBubbleProperty(r: Result, property: String, value: String, isUser: Boolean): Result? {
        return when (property) {
            "background-color", "background" -> {
                val color = if (property == "background") parseColorInShorthand(value) else parseColor(value)
                color?.let { if (isUser) r.copy(userBubbleColor = it) else r.copy(aiBubbleColor = it) }
            }
            "color" -> parseColor(value)?.let { if (isUser) r.copy(userTextColor = it) else r.copy(aiTextColor = it) }
            "border-radius" -> parseLengthPx(value)?.let { r.copy(bubbleRounded = it > 0f) }
            else -> null
        }
    }

    // ---------- 结构解析 ----------

    /** 把 CSS 拆成 (选择器, 声明块)；@media/@supports 里的规则照常展开，其余 @ 规则计数后跳过。 */
    private fun collectDeclarations(css: String): Pair<List<Declaration>, Int> {
        val result = mutableListOf<Declaration>()
        var atRules = 0
        var i = 0
        val selector = StringBuilder()
        while (i < css.length) {
            val c = css[i]
            when (c) {
                '{' -> {
                    val sel = selector.toString().trim()
                    selector.clear()
                    val end = findBlockEnd(css, i)
                    val body = css.substring(i + 1, end)
                    if (sel.startsWith("@")) {
                        val lower = sel.lowercase()
                        if (lower.startsWith("@media") || lower.startsWith("@supports") || lower.startsWith("@layer")) {
                            val (nested, nestedAt) = collectDeclarations(body)
                            result += nested
                            atRules += nestedAt
                        } else {
                            atRules++
                        }
                    } else {
                        val scopes = classifySelector(sel)
                        parseDeclarationBlock(body).forEach { (prop, value) ->
                            result += Declaration(scopes, prop, value)
                        }
                    }
                    i = end + 1
                    continue
                }
                ';' -> {
                    // 顶层的 @import/@charset 之类
                    if (selector.trim().startsWith("@")) atRules++
                    selector.clear()
                }
                else -> selector.append(c)
            }
            i++
        }
        return result to atRules
    }

    private fun findBlockEnd(css: String, openIndex: Int): Int {
        var depth = 0
        var quote: Char? = null
        var i = openIndex
        while (i < css.length) {
            val c = css[i]
            if (quote != null) {
                if (c == quote && css[i - 1] != '\\') quote = null
            } else {
                when (c) {
                    '"', '\'' -> quote = c
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return css.length - 1
    }

    private fun parseDeclarationBlock(body: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val current = StringBuilder()
        var quote: Char? = null
        var parens = 0
        fun flush() {
            val text = current.toString().trim()
            current.clear()
            if (text.isEmpty() || text.contains('{')) return
            val colon = text.indexOf(':')
            if (colon <= 0) return
            val prop = text.substring(0, colon).trim()
            val value = text.substring(colon + 1).replace(Regex("""!important\s*$""", RegexOption.IGNORE_CASE), "").trim()
            if (prop.isNotEmpty() && value.isNotEmpty()) out += prop to value
        }
        for (c in body) {
            if (quote != null) {
                current.append(c)
                if (c == quote) quote = null
                continue
            }
            when (c) {
                '"', '\'' -> { quote = c; current.append(c) }
                '(' -> { parens++; current.append(c) }
                ')' -> { parens--; current.append(c) }
                ';' -> if (parens > 0) current.append(c) else flush()
                else -> current.append(c)
            }
        }
        flush()
        return out
    }

    private fun classifySelector(selectorList: String): Set<Scope> {
        val scopes = mutableSetOf<Scope>()
        selectorList.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { sel ->
            val userLike = sel.contains("is_user=\"true\"") || sel.contains("is_user='true'") ||
                Regex("""(^|[\s.#\[_-])user([\s._-]|$|\b)""").containsMatchIn(sel)
            val aiLike = sel.contains("is_user=\"false\"") || sel.contains("is_user='false'") ||
                Regex("""(^|[\s.#\[_-])(ai|assistant|bot|char)([\s._-]|$|\b)""").containsMatchIn(sel)
            val bubbleLike = Regex("""(^|[\s.#])(mes|message|bubble|mes_block|mes_text|chat-message)([\s._:-]|$)""").containsMatchIn(sel)
            val pageLike = Regex("""^(html|body|:root|#app|\.app|#chat|\.chat|#sheld|\*)$""").matches(sel)
            when {
                userLike && !aiLike -> scopes += Scope.USER
                aiLike && !userLike -> scopes += Scope.AI
                bubbleLike -> scopes += Scope.BUBBLE
                pageLike -> scopes += Scope.PAGE
                else -> scopes += Scope.OTHER
            }
        }
        return scopes
    }

    private fun resolveVars(value: String, variables: Map<String, String>, depth: Int = 0): String {
        if (depth > 5 || !value.contains("var(")) return value
        val replaced = VAR_REGEX.replace(value) { m ->
            variables[m.groupValues[1]] ?: m.groupValues[2]
        }
        return resolveVars(replaced, variables, depth + 1)
    }

    // ---------- 值解析 ----------

    private fun parseImage(value: String): String? {
        val raw = URL_REGEX.find(value)?.groupValues?.get(2)?.trim() ?: return null
        return when {
            raw.startsWith("data:image/", ignoreCase = true) && raw.contains(";base64,") -> raw
            raw.startsWith("https://", ignoreCase = true) || raw.startsWith("http://", ignoreCase = true) -> raw
            else -> null
        }
    }

    private fun parseColorInShorthand(value: String): Int? {
        val withoutUrl = URL_REGEX.replace(value, " ")
        parseColor(withoutUrl.trim())?.let { return it }
        // 简写里按空格拆开逐个试（函数颜色里的空格先保护起来）
        val tokens = Regex("""(rgba?|hsla?)\([^)]*\)|#[0-9a-fA-F]{3,8}|[a-zA-Z]+""").findAll(withoutUrl).map { it.value }
        return tokens.mapNotNull { parseColor(it) }.firstOrNull()
    }

    fun parseColor(raw: String): Int? {
        val v = raw.trim().lowercase()
        if (v.isEmpty()) return null
        if (v.startsWith("#")) return parseHex(v.substring(1))
        Regex("""^rgba?\((.*)\)$""").find(v)?.let { m -> return parseRgb(m.groupValues[1]) }
        Regex("""^hsla?\((.*)\)$""").find(v)?.let { m -> return parseHsl(m.groupValues[1]) }
        return NAMED_COLORS[v]
    }

    private fun parseHex(hex: String): Int? {
        if (!hex.all { it.isDigit() || it in 'a'..'f' }) return null
        val full = when (hex.length) {
            3 -> "ff" + hex.map { "$it$it" }.joinToString("")
            4 -> hex.substring(3).let { "$it$it" } + hex.substring(0, 3).map { "$it$it" }.joinToString("")
            6 -> "ff$hex"
            8 -> hex.substring(6) + hex.substring(0, 6)
            else -> return null
        }
        return full.toLong(16).toInt()
    }

    private fun splitColorArgs(args: String): List<String> =
        args.replace("/", " ").split(Regex("""[\s,]+""")).filter { it.isNotBlank() }

    private fun parseRgb(args: String): Int? {
        val parts = splitColorArgs(args)
        if (parts.size < 3) return null
        fun channel(s: String): Int? =
            if (s.endsWith("%")) s.removeSuffix("%").toFloatOrNull()?.let { (it * 2.55f).roundToInt() }
            else s.toFloatOrNull()?.roundToInt()
        val r = channel(parts[0]) ?: return null
        val g = channel(parts[1]) ?: return null
        val b = channel(parts[2]) ?: return null
        val a = parts.getOrNull(3)?.let { parseFraction(it) } ?: 1f
        return argb(a, r, g, b)
    }

    private fun parseHsl(args: String): Int? {
        val parts = splitColorArgs(args)
        if (parts.size < 3) return null
        val h = parts[0].removeSuffix("deg").toFloatOrNull() ?: return null
        val s = parts[1].removeSuffix("%").toFloatOrNull()?.div(100f) ?: return null
        val l = parts[2].removeSuffix("%").toFloatOrNull()?.div(100f) ?: return null
        val a = parts.getOrNull(3)?.let { parseFraction(it) } ?: 1f
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val hp = ((h % 360f) + 360f) % 360f / 60f
        val x = c * (1f - kotlin.math.abs(hp % 2f - 1f))
        val (r1, g1, b1) = when {
            hp < 1 -> Triple(c, x, 0f)
            hp < 2 -> Triple(x, c, 0f)
            hp < 3 -> Triple(0f, c, x)
            hp < 4 -> Triple(0f, x, c)
            hp < 5 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = l - c / 2f
        return argb(a, ((r1 + m) * 255).roundToInt(), ((g1 + m) * 255).roundToInt(), ((b1 + m) * 255).roundToInt())
    }

    private fun argb(alpha: Float, r: Int, g: Int, b: Int): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        return (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    /** 0..1 的小数或百分比。 */
    private fun parseFraction(raw: String): Float? {
        val v = raw.trim()
        return if (v.endsWith("%")) v.removeSuffix("%").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
        else v.toFloatOrNull()?.coerceIn(0f, 1f)
    }

    private fun parseLengthPx(raw: String): Float? {
        val m = LENGTH_REGEX.find(raw.trim()) ?: return null
        val number = m.groupValues[1].toFloatOrNull() ?: return null
        return when (m.groupValues[2].lowercase()) {
            "rem", "em" -> number * 16f
            "pt" -> number * 4f / 3f
            else -> number
        }
    }

    private fun parseFontScale(raw: String): Float? {
        val m = LENGTH_REGEX.find(raw.trim()) ?: return null
        val number = m.groupValues[1].toFloatOrNull() ?: return null
        val scale = when (m.groupValues[2].lowercase()) {
            "rem", "em" -> number
            "%" -> number / 100f
            "pt" -> number * 4f / 3f / 16f
            else -> number / 16f
        }
        return scale.coerceIn(0.8f, 1.5f)
    }

    private fun parseBlur(raw: String): Float? {
        val m = BLUR_REGEX.find(raw) ?: return null
        val number = m.groupValues[1].toFloatOrNull() ?: return null
        return when (m.groupValues[2].lowercase()) {
            "rem", "em" -> number * 16f
            else -> number
        }
    }

    private val NAMED_COLORS: Map<String, Int> = mapOf(
        "transparent" to 0x00000000,
        "black" to 0xFF000000.toInt(),
        "white" to 0xFFFFFFFF.toInt(),
        "red" to 0xFFFF0000.toInt(),
        "green" to 0xFF008000.toInt(),
        "blue" to 0xFF0000FF.toInt(),
        "yellow" to 0xFFFFFF00.toInt(),
        "orange" to 0xFFFFA500.toInt(),
        "purple" to 0xFF800080.toInt(),
        "pink" to 0xFFFFC0CB.toInt(),
        "gray" to 0xFF808080.toInt(),
        "grey" to 0xFF808080.toInt(),
        "silver" to 0xFFC0C0C0.toInt(),
        "navy" to 0xFF000080.toInt(),
        "teal" to 0xFF008080.toInt(),
        "aqua" to 0xFF00FFFF.toInt(),
        "cyan" to 0xFF00FFFF.toInt(),
        "lime" to 0xFF00FF00.toInt(),
        "maroon" to 0xFF800000.toInt(),
        "olive" to 0xFF808000.toInt(),
        "fuchsia" to 0xFFFF00FF.toInt(),
        "magenta" to 0xFFFF00FF.toInt(),
        "brown" to 0xFFA52A2A.toInt(),
        "gold" to 0xFFFFD700.toInt(),
        "beige" to 0xFFF5F5DC.toInt(),
        "ivory" to 0xFFFFFFF0.toInt(),
        "lavender" to 0xFFE6E6FA.toInt(),
        "salmon" to 0xFFFA8072.toInt(),
        "coral" to 0xFFFF7F50.toInt(),
        "skyblue" to 0xFF87CEEB.toInt(),
        "lightblue" to 0xFFADD8E6.toInt(),
        "lightpink" to 0xFFFFB6C1.toInt(),
        "hotpink" to 0xFFFF69B4.toInt(),
        "violet" to 0xFFEE82EE.toInt(),
        "indigo" to 0xFF4B0082.toInt(),
        "whitesmoke" to 0xFFF5F5F5.toInt(),
        "lightgray" to 0xFFD3D3D3.toInt(),
        "lightgrey" to 0xFFD3D3D3.toInt(),
        "darkgray" to 0xFFA9A9A9.toInt(),
        "darkgrey" to 0xFFA9A9A9.toInt(),
    )
}
