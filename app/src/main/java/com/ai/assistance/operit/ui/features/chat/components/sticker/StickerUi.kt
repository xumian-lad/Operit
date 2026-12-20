package com.ai.assistance.operit.ui.features.chat.components.sticker

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CustomEmoji
import com.ai.assistance.operit.data.repository.CustomEmojiRepository
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 在当前角色目标的表情库里按名称查找表情包文件；找不到时为 null。 */
@Composable
fun rememberStickerFile(name: String?): File? {
    val context = LocalContext.current
    val file by produceState<File?>(initialValue = null, name) {
        value = if (name.isNullOrBlank()) {
            null
        } else {
            CustomEmojiRepository.getInstance(context).findStickerFileForActiveTarget(name)
        }
    }
    return file
}

/**
 * 聊天输入里的表情包选择器：按分组浏览当前角色的表情库，点击后把表情复制成
 * 「名称.扩展名」的临时文件交给 [onStickerPicked]（走现有图片附件流程，AI 能看到文件名和图片）。
 */
@Composable
fun StickerPickerDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onStickerPicked: (String) -> Unit
) {
    if (!visible) return
    val context = LocalContext.current
    val repository = remember { CustomEmojiRepository.getInstance(context) }
    val scope = rememberCoroutineScope()

    val target by produceState<ActivePrompt?>(initialValue = null) {
        val activeTarget = repository.getActiveTarget()
        repository.initializeBuiltinEmojis(activeTarget)
        value = activeTarget
    }
    val categoriesFlow = remember(target) { target?.let { repository.getAllCategories(it) } ?: emptyFlow() }
    val emojisFlow = remember(target) { target?.let { repository.getAllEmojis(it) } ?: emptyFlow() }
    val categories by categoriesFlow.collectAsState(initial = emptyList())
    val emojis by emojisFlow.collectAsState(initial = emptyList())
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val currentCategory = selectedCategory?.takeIf { it in categories } ?: categories.firstOrNull()
    val visibleEmojis = emojis.filter { it.emotionCategory == currentCategory }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sticker_picker_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { category ->
                        FilterChip(
                            selected = category == currentCategory,
                            onClick = { selectedCategory = category },
                            label = { Text(category, fontSize = 12.sp) }
                        )
                    }
                }
                if (visibleEmojis.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sticker_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp)
                    )
                } else {
                    val activeTarget = target
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(visibleEmojis, key = { it.id }) { emoji ->
                            if (activeTarget != null) {
                                StickerCell(
                                    file = repository.getEmojiFile(activeTarget, emoji),
                                    emoji = emoji,
                                    onClick = {
                                        scope.launch {
                                            val path = prepareStickerForSending(
                                                context,
                                                repository.getEmojiFile(activeTarget, emoji),
                                                emoji
                                            )
                                            if (path != null) {
                                                onStickerPicked(path)
                                            }
                                            onDismiss()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun StickerCell(file: File, emoji: CustomEmoji, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            AsyncImage(
                model = file,
                contentDescription = emoji.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
            )
        }
        if (emoji.name.isNotBlank()) {
            Text(
                text = emoji.name,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(14.dp)
            )
        }
    }
}

/** 复制为 cacheDir/sticker_send/<名称>.<扩展名>，让附件文件名带上表情包名称。 */
private suspend fun prepareStickerForSending(context: Context, source: File, emoji: CustomEmoji): String? =
    withContext(Dispatchers.IO) {
        try {
            if (!source.exists()) return@withContext null
            val dir = File(context.cacheDir, "sticker_send").apply { mkdirs() }
            val ext = source.extension
            val safeName = emoji.name.ifBlank { emoji.emotionCategory }
                .replace(Regex("[\\\\/:*?\"<>|\\s]"), "_")
                .take(40)
            val target = File(dir, "$safeName.$ext")
            source.copyTo(target, overwrite = true)
            target.absolutePath
        } catch (e: Exception) {
            AppLogger.e("StickerPicker", "准备表情包附件失败", e)
            null
        }
    }
