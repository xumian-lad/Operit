package com.ai.assistance.operit.data.importer

import android.content.Context
import android.net.Uri
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.TagType
import com.ai.assistance.operit.data.preferences.CharacterCardBilingualData
import com.ai.assistance.operit.data.preferences.PromptTagManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 从 .txt / .docx / .json 文件导入世界书，生成一个功能型提示词标签（TagType.FUNCTION）。
 * 调用方把返回的标签 id 挂到角色卡的 attachedTagIds 上即生效。
 */
class WorldBookImportService(private val context: Context) {

    data class Result(val tagId: String, val tagName: String, val entryCount: Int)

    private val tagManager = PromptTagManager.getInstance(context)

    suspend fun importFromUri(uri: Uri): Result = withContext(Dispatchers.IO) {
        val fileName = ImportFileReader.displayName(context, uri)
        val kind = ImportFileReader.kindOf(fileName)
        val text = ImportFileReader.readText(context, uri, kind)
        if (text.isBlank()) {
            throw IllegalArgumentException(context.getString(R.string.worldbook_import_empty))
        }

        val untitled: (Int) -> String = { index -> context.getString(R.string.worldbook_import_untitled_entry, index) }
        val parsed = when (kind) {
            ImportFileReader.FileKind.JSON -> WorldBookImporter.parseJson(text, untitled)
            ImportFileReader.FileKind.TEXT, ImportFileReader.FileKind.DOCX -> WorldBookImporter.parseText(text, untitled)
        }
        if (parsed.entries.isEmpty()) {
            throw IllegalArgumentException(context.getString(R.string.worldbook_import_no_entries))
        }

        val bookName = parsed.name ?: ImportFileReader.baseName(fileName).ifBlank {
            context.getString(R.string.worldbook_import_default_name)
        }
        val tagName = CharacterCardBilingualData.getWorldBookTagName(context, bookName)
        val tagId = tagManager.createPromptTag(
            name = tagName,
            description = context.getString(R.string.worldbook_import_tag_description, fileName, parsed.entries.size),
            promptContent = WorldBookImporter.toPromptContent(parsed.entries),
            tagType = TagType.FUNCTION
        )
        Result(tagId = tagId, tagName = tagName, entryCount = parsed.entries.size)
    }
}
