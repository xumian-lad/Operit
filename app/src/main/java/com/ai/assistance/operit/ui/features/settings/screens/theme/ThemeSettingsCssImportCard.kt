package com.ai.assistance.operit.ui.features.settings.screens.theme

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.importer.CssThemeParser
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.util.FileUtils
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private const val TAG = "ThemeCssImport"

/**
 * 主题设置 → 基础：「导入 CSS 主题」。解析 .css 中受支持的子集（见 CssThemeParser 与帮助文字），
 * 写入当前主题编辑会话（和手动修改一样，点保存后生效），不支持的规则忽略并用 Toast 报告数量。
 */
@Composable
internal fun ThemeSettingsCssImportCard(
    shared: ThemeSettingsShared,
    cardColors: CardColors,
) {
    val context = shared.context
    var showHelp by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            importing = true
            shared.scope.launch {
                try {
                    val css = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }
                    if (css == null) {
                        Toast.makeText(context, context.getString(R.string.theme_css_import_failed, ""), Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val parsed = CssThemeParser.parse(css)
                    if (parsed.isEmpty) {
                        Toast.makeText(
                            context,
                            context.getString(
                                R.string.theme_css_import_nothing,
                                parsed.ignoredCount + parsed.ignoredAtRuleCount,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                        return@launch
                    }
                    val backgroundUri = withContext(Dispatchers.IO) { prepareBackgroundImage(context, parsed) }
                    val imageFailed = parsed.backgroundImage != null && backgroundUri == null
                    applyCssTheme(shared.editorSession, parsed, backgroundUri)
                    val applied = parsed.appliedCount - if (imageFailed) 1 else 0
                    val ignored = parsed.ignoredCount + parsed.ignoredAtRuleCount + if (imageFailed) 1 else 0
                    Toast.makeText(
                        context,
                        context.getString(R.string.theme_css_import_result, applied, ignored),
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "导入 CSS 主题失败", e)
                    Toast.makeText(
                        context,
                        context.getString(R.string.theme_css_import_failed, e.message ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                } finally {
                    importing = false
                }
            }
        }

    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp), colors = cardColors) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.theme_css_import_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.theme_css_import_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { launcher.launch(arrayOf("text/css", "text/plain", "application/octet-stream", "*/*")) },
                    enabled = !importing,
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Text(
                        text = stringResource(R.string.theme_css_import_button),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                TextButton(onClick = { showHelp = !showHelp }) {
                    Text(stringResource(if (showHelp) R.string.theme_css_import_help_hide else R.string.theme_css_import_help_show))
                }
            }
            AnimatedVisibility(visible = showHelp) {
                Text(
                    text = stringResource(R.string.theme_css_import_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** 背景：data: 解码 / 链接下载 / 只有背景色时生成纯色图，最后复制到内部存储（与手动选背景一致）。 */
private suspend fun prepareBackgroundImage(context: Context, parsed: CssThemeParser.Result): Uri? {
    val image = parsed.backgroundImage
    val tempFile: File =
        when {
            image != null && image.startsWith("data:", ignoreCase = true) -> {
                val header = image.substringBefore(',')
                val ext = header.substringAfter("data:image/").substringBefore(';').substringBefore('+')
                    .ifBlank { "png" }.let { if (it == "jpeg") "jpg" else it }
                val bytes = Base64.decode(image.substringAfter(','), Base64.DEFAULT)
                File(context.cacheDir, "css_theme_bg.$ext").apply { writeBytes(bytes) }
            }
            image != null -> {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build()
                val request = Request.Builder().url(image).get().build()
                val downloaded = try {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            AppLogger.w(TAG, "下载 CSS 背景图失败: HTTP ${response.code} $image")
                            null
                        } else {
                            val body = response.body ?: return@use null
                            val subtype = body.contentType()?.subtype?.lowercase()
                            val ext = when {
                                subtype == "jpeg" -> "jpg"
                                subtype != null && subtype.length <= 5 -> subtype
                                else -> image.substringAfterLast('.', "png").substringBefore('?').take(5)
                            }
                            File(context.cacheDir, "css_theme_bg.$ext").apply { writeBytes(body.bytes()) }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w(TAG, "下载 CSS 背景图失败: $image", e)
                    null
                }
                downloaded ?: return null
            }
            parsed.backgroundColor != null -> {
                val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(parsed.backgroundColor)
                File(context.cacheDir, "css_theme_bg.png").apply {
                    outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            else -> return null
        }
    val internal = FileUtils.copyFileToInternalStorage(context, Uri.fromFile(tempFile), "background")
    tempFile.delete()
    return internal
}

private fun applyCssTheme(
    session: ThemeEditorSession,
    parsed: CssThemeParser.Result,
    backgroundUri: Uri?,
) {
    parsed.primaryColor?.let {
        session.setInt("custom_primary_color", it)
        session.setBoolean("use_custom_colors", true)
    }
    parsed.accentColor?.let { session.setInt("custom_secondary_color", it) }

    val hasBubbleColors =
        parsed.userBubbleColor != null || parsed.userTextColor != null ||
            parsed.aiBubbleColor != null || parsed.aiTextColor != null
    parsed.userBubbleColor?.let { session.setInt("bubble_user_bubble_color", it) }
    parsed.userTextColor?.let { session.setInt("bubble_user_text_color", it) }
    parsed.aiBubbleColor?.let { session.setInt("bubble_ai_bubble_color", it) }
    parsed.aiTextColor?.let { session.setInt("bubble_ai_text_color", it) }
    if (hasBubbleColors) {
        // 气泡颜色只作用于气泡样式，导入时切换到气泡样式
        session.setString("chat_style", UserPreferencesManager.CHAT_STYLE_BUBBLE)
    }
    parsed.bubbleRounded?.let {
        session.setBoolean("bubble_rounded_corners_enabled", it)
        session.setBoolean("bubble_ai_rounded_corners_enabled", it)
    }
    parsed.fontScale?.let { session.setFloat("font_scale", it) }

    if (backgroundUri != null) {
        val uriString = backgroundUri.toString()
        session.registerStagedAsset(uriString)
        session.setBoolean("use_background_image", true)
        session.setOptionalString("background_image_uri", uriString)
        session.setString("background_media_type", UserPreferencesManager.MEDIA_TYPE_IMAGE)
        if (parsed.backgroundOpacity == null && parsed.backgroundImage == null) {
            // 纯色背景：不透明显示
            session.setFloat("background_image_opacity", 1f)
        }
    }
    parsed.backgroundOpacity?.let { session.setFloat("background_image_opacity", it) }
    parsed.backgroundBlur?.let {
        session.setBoolean("use_background_blur", true)
        session.setFloat("background_blur_radius", it.coerceIn(1f, 30f))
    }
    parsed.frostedBlur?.let {
        session.setBoolean("global_frosted_glass", true)
        session.setFloat("global_frosted_glass_blur", it.coerceIn(2f, 40f))
    }
}
