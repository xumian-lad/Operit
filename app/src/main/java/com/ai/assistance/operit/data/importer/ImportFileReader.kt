package com.ai.assistance.operit.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.apache.poi.xwpf.extractor.XWPFWordExtractor
import org.apache.poi.xwpf.usermodel.XWPFDocument

/**
 * 读取用户选择的导入文件（.txt / .json / .jsonl / .docx）。
 *
 * 类型按文件名后缀判断；docx 用仓库已有依赖 Apache POI（XWPF）解析。
 */
object ImportFileReader {

    enum class FileKind { TEXT, JSON, DOCX }

    fun displayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) {
                        val name = cursor.getString(index)
                        if (!name.isNullOrBlank()) return name
                    }
                }
        }
        return uri.lastPathSegment.orEmpty().substringAfterLast('/')
    }

    fun baseName(fileName: String): String = fileName.substringBeforeLast('.', fileName)

    fun kindOf(fileName: String): FileKind {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "docx" -> FileKind.DOCX
            "json", "jsonl" -> FileKind.JSON
            else -> FileKind.TEXT
        }
    }

    /** 读取为纯文本。docx 提取段落文本。 */
    fun readText(context: Context, uri: Uri, kind: FileKind): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("cannot open $uri")
        return input.use { stream ->
            when (kind) {
                FileKind.DOCX -> XWPFDocument(stream).use { doc ->
                    XWPFWordExtractor(doc).use { extractor -> extractor.text }
                }
                FileKind.JSON, FileKind.TEXT ->
                    stream.bufferedReader(Charsets.UTF_8).readText().removePrefix("\uFEFF")
            }
        }
    }
}
