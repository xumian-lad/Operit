package com.ai.assistance.operit.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CustomEmoji
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.preferences.CustomEmojiPreferences
import com.ai.assistance.operit.data.importer.ImportFileReader
import com.ai.assistance.operit.data.importer.StickerImportParser
import com.ai.assistance.operit.util.AppLogger
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 自定义表情 Repository
 *
 * 管理按角色卡/角色组隔离的表情文件和数据持久化。
 * - 文件存储在 filesDir/custom_emoji/<target_scope>/{category}/{uuid}.{ext}
 * - 元数据通过 CustomEmojiPreferences 按 target 独立存储在 DataStore
 */
class CustomEmojiRepository private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: CustomEmojiRepository? = null

        fun getInstance(context: Context): CustomEmojiRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CustomEmojiRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }

        private const val TAG = "CustomEmojiRepository"
        private const val EMOJI_DIR = "custom_emoji"
        private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp")
        // 分组名会作为目录名和 <emotion> 取值：允许各语言字母、数字、下划线、短横线
        private val CATEGORY_NAME_REGEX = Regex("^[\\p{L}\\p{N}_-]{1,32}$")
        private val INVALID_CATEGORY_CHARS = Regex("[^\\p{L}\\p{N}_-]")
        private val MIME_EXTENSIONS = mapOf(
            "image/jpeg" to "jpg",
            "image/jpg" to "jpg",
            "image/png" to "png",
            "image/gif" to "gif",
            "image/webp" to "webp"
        )
        /** 系统提示词里最多列出的表情包名称数量，避免提示词过长 */
        const val MAX_AI_STICKER_NAMES = 300
    }

    data class StickerImportResult(val successCount: Int, val failCount: Int)

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val preferences = CustomEmojiPreferences.getInstance(context)
    private val activePromptManager by lazy { ActivePromptManager.getInstance(context) }
    @Volatile
    private var legacyStoragePurged = false

    suspend fun initializeBuiltinEmojis() = withContext(Dispatchers.IO) {
        initializeBuiltinEmojis(activePromptManager.getActivePrompt())
    }

    suspend fun initializeBuiltinEmojis(target: ActivePrompt) = withContext(Dispatchers.IO) {
        purgeLegacyGlobalStorage()
        if (preferences.isBuiltinEmojisInitialized(target).first()) {
            return@withContext
        }

        copyBuiltinEmojisFromAssets(target)
        preferences.setBuiltinEmojisInitialized(target, true)
        AppLogger.d(TAG, "Built-in emojis initialized successfully for target: $target")
    }

    suspend fun resetToDefault() = withContext(Dispatchers.IO) {
        resetToDefault(activePromptManager.getActivePrompt())
    }

    /**
     * 重置指定目标的表情库为默认表情（重新从 assets 复制）
     */
    suspend fun resetToDefault(target: ActivePrompt) = withContext(Dispatchers.IO) {
        try {
            preferences.clearAllEmojis(target)
            getTargetBaseDir(target).deleteRecursively()

            copyBuiltinEmojisFromAssets(target)
            preferences.setBuiltinEmojisInitialized(target, true)

            AppLogger.d(TAG, "Reset emojis to default successfully for target: $target")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error resetting emojis for target: $target", e)
            throw e
        }
    }

    suspend fun addCustomEmoji(category: String, sourceUri: Uri): Result<CustomEmoji> = withContext(Dispatchers.IO) {
        addCustomEmoji(activePromptManager.getActivePrompt(), category, sourceUri)
    }

    /**
     * 为指定目标添加自定义表情
     */
    suspend fun addCustomEmoji(
        target: ActivePrompt,
        category: String,
        sourceUri: Uri,
        name: String = ""
    ): Result<CustomEmoji> = withContext(Dispatchers.IO) {
        try {
            initializeBuiltinEmojis(target)

            val extension = getFileExtension(sourceUri) ?: return@withContext Result.failure(
                IllegalArgumentException(context.getString(R.string.emoji_cannot_determine_extension))
            )

            if (extension.lowercase() !in SUPPORTED_EXTENSIONS) {
                return@withContext Result.failure(
                    IllegalArgumentException(context.getString(R.string.emoji_unsupported_image_format, extension))
                )
            }

            val fileName = "${UUID.randomUUID()}.$extension"
            val categoryDir = getCategoryDir(target, category)
            if (!categoryDir.exists()) {
                categoryDir.mkdirs()
            }

            val targetFile = File(categoryDir, fileName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(
                IllegalStateException(context.getString(R.string.emoji_cannot_read_source))
            )

            val emoji = CustomEmoji(
                emotionCategory = category,
                fileName = fileName,
                isBuiltInCategory = category in CustomEmojiPreferences.BUILTIN_EMOTIONS,
                name = name.ifBlank { getFileNameFromUri(sourceUri)?.substringBeforeLast('.').orEmpty() }
            )

            preferences.addCategory(target, category)
            preferences.addCustomEmoji(target, emoji)

            AppLogger.d(TAG, "Successfully added emoji: $fileName to target: $target category: $category")
            Result.success(emoji)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error adding custom emoji for target: $target", e)
            Result.failure(e)
        }
    }

    suspend fun deleteCustomEmoji(emojiId: String): Result<Unit> = withContext(Dispatchers.IO) {
        deleteCustomEmoji(activePromptManager.getActivePrompt(), emojiId)
    }

    suspend fun deleteCustomEmoji(target: ActivePrompt, emojiId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val emoji = preferences.getCustomEmojisFlow(target).first()
                .find { it.id == emojiId }
                ?: return@withContext Result.failure(
                    IllegalArgumentException(context.getString(R.string.emoji_not_exist, emojiId))
                )

            val file = getEmojiFile(target, emoji)
            if (file.exists()) {
                file.delete()
                AppLogger.d(TAG, "Deleted file: ${file.absolutePath}")
            }

            preferences.deleteCustomEmoji(target, emojiId)

            AppLogger.d(TAG, "Successfully deleted emoji: $emojiId from target: $target")
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting custom emoji for target: $target", e)
            Result.failure(e)
        }
    }

    suspend fun deleteCategory(category: String): Result<Unit> = withContext(Dispatchers.IO) {
        deleteCategory(activePromptManager.getActivePrompt(), category)
    }

    suspend fun deleteCategory(target: ActivePrompt, category: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val emojis = preferences.getEmojisForCategory(target, category).first()
            emojis.forEach { emoji ->
                val file = getEmojiFile(target, emoji)
                if (file.exists()) {
                    file.delete()
                }
            }

            val categoryDir = getCategoryDir(target, category)
            if (categoryDir.exists()) {
                categoryDir.deleteRecursively()
            }

            preferences.deleteCategory(target, category)

            AppLogger.d(TAG, "Successfully deleted category: $category from target: $target")
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting category for target: $target", e)
            Result.failure(e)
        }
    }

    fun getEmojiFile(target: ActivePrompt, emoji: CustomEmoji): File {
        return File(getCategoryDir(target, emoji.emotionCategory), emoji.fileName)
    }

    fun getEmojiUri(target: ActivePrompt, emoji: CustomEmoji): Uri {
        return Uri.fromFile(getEmojiFile(target, emoji))
    }

    fun getEmojisForCategory(target: ActivePrompt, category: String): Flow<List<CustomEmoji>> {
        return preferences.getEmojisForCategory(target, category)
    }

    fun getAllCategories(target: ActivePrompt): Flow<List<String>> {
        return preferences.getAllCategories(target)
    }

    fun getAllEmojis(target: ActivePrompt): Flow<List<CustomEmoji>> {
        return preferences.getCustomEmojisFlow(target)
    }

    suspend fun addCategory(target: ActivePrompt, categoryName: String) {
        initializeBuiltinEmojis(target)
        preferences.addCategory(target, categoryName)
    }

    suspend fun categoryExists(target: ActivePrompt, categoryName: String): Boolean {
        initializeBuiltinEmojis(target)
        return getAllCategories(target).first().contains(categoryName)
    }

    suspend fun cloneEmojiSet(source: ActivePrompt, target: ActivePrompt) = withContext(Dispatchers.IO) {
        if (source == target) {
            initializeBuiltinEmojis(target)
            return@withContext
        }

        initializeBuiltinEmojis(source)
        deleteTarget(target)

        val categories = preferences.getAllCategories(source).first()
        preferences.setAllCategories(target, categories.toSet())

        val emojis = preferences.getCustomEmojisFlow(source).first()
        val copiedEmojis = mutableListOf<CustomEmoji>()
        emojis.forEach { emoji ->
            val sourceFile = getEmojiFile(source, emoji)
            if (!sourceFile.exists()) return@forEach

            val targetDir = getCategoryDir(target, emoji.emotionCategory)
            if (!targetDir.exists()) {
                targetDir.mkdirs()
            }

            val targetFile = File(targetDir, emoji.fileName)
            sourceFile.copyTo(targetFile, overwrite = true)
            copiedEmojis.add(emoji)
        }

        preferences.setCustomEmojis(target, copiedEmojis)
        preferences.setAiAllowedCategories(target, preferences.getAiAllowedCategories(source).first())
        preferences.setBuiltinEmojisInitialized(target, true)
    }

    suspend fun deleteTarget(target: ActivePrompt) = withContext(Dispatchers.IO) {
        preferences.deleteTarget(target)
        getTargetBaseDir(target).deleteRecursively()
    }

    suspend fun cloneEmojisBetweenCharacterCards(sourceCharacterCardId: String, targetCharacterCardId: String) {
        cloneEmojiSet(
            ActivePrompt.CharacterCard(sourceCharacterCardId),
            ActivePrompt.CharacterCard(targetCharacterCardId)
        )
    }

    suspend fun deleteCharacterCardEmojis(characterCardId: String) {
        deleteTarget(ActivePrompt.CharacterCard(characterCardId))
    }

    suspend fun cloneEmojisBetweenCharacterGroups(sourceGroupId: String, targetGroupId: String) {
        cloneEmojiSet(
            ActivePrompt.CharacterGroup(sourceGroupId),
            ActivePrompt.CharacterGroup(targetGroupId)
        )
    }

    suspend fun deleteCharacterGroupEmojis(characterGroupId: String) {
        deleteTarget(ActivePrompt.CharacterGroup(characterGroupId))
    }

    fun isValidCategoryName(categoryName: String): Boolean {
        return categoryName.matches(CATEGORY_NAME_REGEX)
    }

    /** 把导入文件里的分组名整理成合法分组名（非法字符替换为下划线，截断到 32 字符）。 */
    fun sanitizeCategoryName(raw: String): String {
        return raw.trim().replace(INVALID_CATEGORY_CHARS, "_").take(32)
    }

    suspend fun renameCategory(target: ActivePrompt, oldName: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                if (!isValidCategoryName(newName)) {
                    return@withContext Result.failure(
                        IllegalArgumentException(context.getString(R.string.invalid_category_name))
                    )
                }
                if (oldName == newName) return@withContext Result.success(Unit)
                if (categoryExists(target, newName)) {
                    return@withContext Result.failure(
                        IllegalArgumentException(context.getString(R.string.category_already_exists))
                    )
                }
                val oldDir = getCategoryDir(target, oldName)
                val newDir = getCategoryDir(target, newName)
                if (oldDir.exists() && !oldDir.renameTo(newDir)) {
                    return@withContext Result.failure(
                        IllegalStateException(context.getString(R.string.sticker_group_rename_failed))
                    )
                }
                preferences.renameCategory(target, oldName, newName)
                Result.success(Unit)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error renaming category $oldName -> $newName for target: $target", e)
                Result.failure(e)
            }
        }

    suspend fun renameEmoji(target: ActivePrompt, emojiId: String, name: String) {
        preferences.updateEmojiName(target, emojiId, name.trim())
    }

    fun getAiAllowedCategories(target: ActivePrompt): Flow<Set<String>> =
        preferences.getAiAllowedCategories(target)

    suspend fun setCategoryAiAllowed(target: ActivePrompt, category: String, allowed: Boolean) {
        preferences.setCategoryAiAllowed(target, category, allowed)
    }

    /** AI 可用的表情包名称（只取允许分组里有名称的表情，去重，最多 [MAX_AI_STICKER_NAMES] 个）。 */
    suspend fun getAiStickerNames(target: ActivePrompt): List<String> {
        initializeBuiltinEmojis(target)
        val allowed = preferences.getAiAllowedCategories(target).first()
        if (allowed.isEmpty()) return emptyList()
        return preferences.getCustomEmojisFlow(target).first()
            .filter { it.emotionCategory in allowed && it.name.isNotBlank() }
            .map { it.name.trim() }
            .distinct()
            .take(MAX_AI_STICKER_NAMES)
    }

    /**
     * 按名称查找当前角色目标的表情包文件。AI 发送时只匹配允许分组（[onlyAiAllowed]），
     * 渲染时匹配全部分组（用户可能手动输入了标签）。
     */
    suspend fun findStickerFile(target: ActivePrompt, name: String, onlyAiAllowed: Boolean): File? =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@withContext null
            val allowed = if (onlyAiAllowed) preferences.getAiAllowedCategories(target).first() else null
            val emoji = preferences.getCustomEmojisFlow(target).first().firstOrNull { emoji ->
                emoji.name.trim() == trimmed && (allowed == null || emoji.emotionCategory in allowed)
            } ?: return@withContext null
            getEmojiFile(target, emoji).takeIf { it.exists() }
        }

    suspend fun findStickerFileForActiveTarget(name: String): File? {
        return findStickerFile(activePromptManager.getActivePrompt(), name, onlyAiAllowed = false)
    }

    suspend fun getActiveTarget(): ActivePrompt = activePromptManager.getActivePrompt()

    /** 从字节写入一个表情（docx 内嵌图片、网络下载）。 */
    suspend fun addEmojiFromBytes(
        target: ActivePrompt,
        category: String,
        name: String,
        bytes: ByteArray,
        extension: String
    ): Result<CustomEmoji> = withContext(Dispatchers.IO) {
        try {
            val ext = extension.lowercase().let { if (it == "jpeg") "jpg" else it }
            if (ext !in SUPPORTED_EXTENSIONS) {
                return@withContext Result.failure(
                    IllegalArgumentException(context.getString(R.string.emoji_unsupported_image_format, extension))
                )
            }
            val categoryDir = getCategoryDir(target, category)
            if (!categoryDir.exists()) categoryDir.mkdirs()
            val fileName = "${UUID.randomUUID()}.$ext"
            File(categoryDir, fileName).writeBytes(bytes)
            val emoji = CustomEmoji(
                emotionCategory = category,
                fileName = fileName,
                isBuiltInCategory = category in CustomEmojiPreferences.BUILTIN_EMOTIONS,
                name = name.trim()
            )
            preferences.addCategory(target, category)
            preferences.addCustomEmoji(target, emoji)
            Result.success(emoji)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error adding emoji from bytes for target: $target", e)
            Result.failure(e)
        }
    }

    /**
     * 从 .txt / .json / .docx 导入表情包。条目未指定分组时放进 [defaultCategory]。
     * 链接条目逐个下载；docx 内嵌图片直接写入。
     */
    suspend fun importStickersFromUri(
        target: ActivePrompt,
        uri: Uri,
        defaultCategory: String
    ): StickerImportResult = withContext(Dispatchers.IO) {
        initializeBuiltinEmojis(target)
        val fileName = ImportFileReader.displayName(context, uri)
        val kind = ImportFileReader.kindOf(fileName)
        var success = 0
        var fail = 0

        val (urlEntries, images) = when (kind) {
            ImportFileReader.FileKind.DOCX -> {
                val docx = context.contentResolver.openInputStream(uri)?.use { input ->
                    StickerImportParser.parseDocx(input, ImportFileReader.baseName(fileName))
                } ?: throw IllegalStateException(context.getString(R.string.emoji_cannot_read_source))
                Pair(docx.urlEntries, docx.images)
            }
            ImportFileReader.FileKind.JSON -> Pair(
                StickerImportParser.parseJson(ImportFileReader.readText(context, uri, kind)),
                emptyList<StickerImportParser.ImageEntry>()
            )
            ImportFileReader.FileKind.TEXT -> Pair(
                StickerImportParser.parseText(ImportFileReader.readText(context, uri, kind)),
                emptyList<StickerImportParser.ImageEntry>()
            )
        }

        images.forEach { image ->
            if (addEmojiFromBytes(target, defaultCategory, image.name, image.bytes, image.extension).isSuccess) {
                success++
            } else {
                fail++
            }
        }

        urlEntries.forEach { entry ->
            val category = entry.group?.let { sanitizeCategoryName(it) }?.takeIf { isValidCategoryName(it) }
                ?: defaultCategory
            val downloaded = downloadImage(entry.url)
            if (downloaded == null) {
                fail++
                return@forEach
            }
            if (addEmojiFromBytes(target, category, entry.name, downloaded.first, downloaded.second).isSuccess) {
                success++
            } else {
                fail++
            }
        }

        AppLogger.d(TAG, "Sticker import from $fileName: success=$success fail=$fail target=$target")
        StickerImportResult(success, fail)
    }

    /** 下载图片，返回（字节, 扩展名）；扩展名取响应 Content-Type，其次取链接路径后缀。 */
    private fun downloadImage(url: String): Pair<ByteArray, String>? {
        return try {
            val request = Request.Builder().url(url).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    AppLogger.w(TAG, "Sticker download failed: HTTP ${response.code} $url")
                    return null
                }
                val body = response.body ?: return null
                val mime = body.contentType()?.let { "${it.type}/${it.subtype}" }?.lowercase()
                val ext = MIME_EXTENSIONS[mime]
                    ?: url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
                Pair(body.bytes(), ext)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Sticker download error: $url", e)
            null
        }
    }

    private suspend fun copyBuiltinEmojisFromAssets(target: ActivePrompt) {
        try {
            val emojiAssetsDir = "emoji"
            val categories = context.assets.list(emojiAssetsDir)

            if (categories.isNullOrEmpty()) {
                AppLogger.w(TAG, "No built-in emoji categories found in assets.")
                return
            }

            preferences.addCategories(target, categories.toList())

            categories.forEach { category ->
                val files = context.assets.list("$emojiAssetsDir/$category")
                files?.forEach { fileName ->
                    val extension = fileName.substringAfterLast('.', "")
                    if (extension.lowercase() !in SUPPORTED_EXTENSIONS) {
                        return@forEach
                    }

                    val targetDir = getCategoryDir(target, category)
                    if (!targetDir.exists()) {
                        targetDir.mkdirs()
                    }

                    val targetFileName = "${UUID.randomUUID()}.$extension"
                    val targetFile = File(targetDir, targetFileName)

                    context.assets.open("$emojiAssetsDir/$category/$fileName").use { input ->
                        FileOutputStream(targetFile).use { output ->
                            input.copyTo(output)
                        }
                    }

                    val emoji = CustomEmoji(
                        emotionCategory = category,
                        fileName = targetFileName,
                        isBuiltInCategory = true,
                        name = fileName.substringBeforeLast('.')
                    )
                    preferences.addCustomEmoji(target, emoji)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error copying built-in emojis for target: $target", e)
            throw e
        }
    }

    private fun getTargetScopeDirName(target: ActivePrompt): String {
        return when (target) {
            is ActivePrompt.CharacterCard -> "character_card_${target.id}"
            is ActivePrompt.CharacterGroup -> "character_group_${target.id}"
        }
    }

    private suspend fun purgeLegacyGlobalStorage() {
        if (legacyStoragePurged) return

        preferences.clearLegacyGlobalStorage()

        val emojiRootDir = File(context.filesDir, EMOJI_DIR)
        emojiRootDir.listFiles()?.forEach { child ->
            val isCurrentScopeDir = child.isDirectory &&
                (child.name.startsWith("character_card_") || child.name.startsWith("character_group_"))
            if (!isCurrentScopeDir) {
                child.deleteRecursively()
            }
        }

        legacyStoragePurged = true
    }

    private fun getTargetBaseDir(target: ActivePrompt): File {
        return File(context.filesDir, "$EMOJI_DIR/${getTargetScopeDirName(target)}")
    }

    private fun getCategoryDir(target: ActivePrompt, category: String): File {
        return File(getTargetBaseDir(target), category)
    }

    private fun getFileExtension(uri: Uri): String? {
        return try {
            val extensionFromMimeType =
                if ("content" == uri.scheme) {
                    val mimeType = context.contentResolver.getType(uri)
                    MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                } else {
                    null
                }

            extensionFromMimeType
                ?.takeIf { it.isNotBlank() }
                ?.lowercase()
                ?: getFileNameFromUri(uri)
                    ?.substringAfterLast('.', "")
                    ?.takeIf { it.isNotEmpty() }
                    ?.lowercase()
                ?: uri.path
                    ?.substringAfterLast('.', "")
                    ?.takeIf { it.isNotEmpty() }
                    ?.lowercase()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error getting file extension", e)
            null
        }
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        if ("content" != uri.scheme) {
            return uri.lastPathSegment
        }

        return context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val columnIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (columnIndex >= 0 && cursor.moveToFirst()) {
                cursor.getString(columnIndex)
            } else {
                null
            }
        }
    }
}
