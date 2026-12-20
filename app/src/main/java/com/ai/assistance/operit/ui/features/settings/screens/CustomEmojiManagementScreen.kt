package com.ai.assistance.operit.ui.features.settings.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CustomEmoji
import com.ai.assistance.operit.data.preferences.CustomEmojiPreferences
import com.ai.assistance.operit.ui.features.settings.viewmodels.CustomEmojiViewModel
import kotlinx.coroutines.launch

/**
 * 自定义表情管理页面
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomEmojiManagementScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val viewModel = remember { CustomEmojiViewModel(context) }
    val scope = rememberCoroutineScope()

    val categories by viewModel.categories.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val emojis by viewModel.emojisInCategory.collectAsState()
    val activeTargetName by viewModel.activeTargetName.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val successMessage by viewModel.successMessage.collectAsState()
    val aiAllowedCategories by viewModel.aiAllowedCategories.collectAsState()

    var showCreateCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteEmojiDialog by remember { mutableStateOf<CustomEmoji?>(null) }
    var showImagePreview by remember { mutableStateOf<Uri?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showRenameCategoryDialog by remember { mutableStateOf(false) }
    var editingEmoji by remember { mutableStateOf<CustomEmoji?>(null) }

    // 表情包导入：.txt / .json（名称:链接 或 {name,url,group}），.docx（文字链接 + 内嵌图片）
    val stickerImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importStickers(uri)
        }
    }

    // 图片选择器
    // ACTION_OPEN_DOCUMENT with EXTRA_ALLOW_MULTIPLE keeps the per-URI grant of
    // ACTION_GET_CONTENT while routing to the system document picker, whose browse view lists
    // user-created album folders that some OEM photo pickers hide. See issue #1054.
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.addEmojis(selectedCategory, uris)
        }
    }

    // 显示消息
    LaunchedEffect(successMessage) {
        successMessage?.let {
            // 显示成功提示
            viewModel.clearSuccessMessage()
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { imagePickerLauncher.launch(arrayOf("image/*")) }
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_emoji))
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // 类别选择器
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.custom_emoji_bound_to_target),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                        Text(
                            text = activeTargetName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            CategorySelector(
                categories = categories,
                selectedCategory = selectedCategory,
                onCategorySelected = { viewModel.selectCategory(it) },
                modifier = Modifier.padding(16.dp)
            )
            
            // 分组管理和重置按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧：分组管理按钮
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 创建分组按钮
                    OutlinedButton(
                        onClick = { showCreateCategoryDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.create_group),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.create_group), fontSize = 12.sp)
                    }

                    // 删除分组按钮
                    OutlinedButton(
                        onClick = { showDeleteCategoryDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete_group),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.delete_group), fontSize = 12.sp)
                    }
                }

                // 右侧：重置按钮
                OutlinedButton(
                    onClick = { showResetDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = stringResource(R.string.reset_to_default),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.reset_to_default), fontSize = 12.sp)
                }
            }

            // 重命名分组 / 导入表情包
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showRenameCategoryDialog = true },
                    enabled = selectedCategory.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.sticker_rename_group), fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        stickerImportLauncher.launch(
                            arrayOf(
                                "text/plain",
                                "application/json",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/octet-stream"
                            )
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.sticker_import), fontSize = 12.sp)
                }
            }

            // 允许 AI 使用当前分组
            if (selectedCategory.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.sticker_ai_allowed_title, selectedCategory),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = stringResource(R.string.sticker_ai_allowed_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = selectedCategory in aiAllowedCategories,
                        onCheckedChange = { viewModel.setCategoryAiAllowed(selectedCategory, it) }
                    )
                }
            }

            // 提示信息
            if (emojis.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.tap_button_add_emoji),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // 表情网格
                EmojiGrid(
                    emojis = emojis,
                    onEmojiClick = { emoji ->
                        showImagePreview = viewModel.getEmojiUri(emoji)
                    },
                    onEmojiLongClick = { emoji ->
                        editingEmoji = emoji
                    },
                    getEmojiUri = { viewModel.getEmojiUri(it) },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 加载指示器
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // 新建类别对话框
    if (showCreateCategoryDialog) {
        CategoryNameDialog(
            title = stringResource(R.string.create_category),
            initialName = "",
            confirmText = stringResource(R.string.create),
            onDismiss = { showCreateCategoryDialog = false },
            onConfirm = { categoryName ->
                scope.launch {
                    if (viewModel.createCategory(categoryName)) {
                        showCreateCategoryDialog = false
                    }
                }
            }
        )
    }

    // 重命名分组对话框
    if (showRenameCategoryDialog) {
        CategoryNameDialog(
            title = stringResource(R.string.sticker_rename_group),
            initialName = selectedCategory,
            confirmText = stringResource(R.string.sticker_rename_confirm),
            onDismiss = { showRenameCategoryDialog = false },
            onConfirm = { newName ->
                scope.launch {
                    if (viewModel.renameCategory(selectedCategory, newName)) {
                        showRenameCategoryDialog = false
                    }
                }
            }
        )
    }

    // 表情包编辑（改名 / 删除）对话框
    editingEmoji?.let { emoji ->
        var nameInput by remember(emoji.id) { mutableStateOf(emoji.name) }
        AlertDialog(
            onDismissRequest = { editingEmoji = null },
            title = { Text(stringResource(R.string.sticker_edit_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text(stringResource(R.string.sticker_name_label)) },
                        supportingText = { Text(stringResource(R.string.sticker_name_hint)) },
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            showDeleteEmojiDialog = emoji
                            editingEmoji = null
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.delete_emoji))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameEmoji(emoji.id, nameInput)
                        editingEmoji = null
                    }
                ) {
                    Text(stringResource(R.string.sticker_rename_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingEmoji = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // 删除类别确认对话框
    if (showDeleteCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteCategoryDialog = false },
            title = { Text(stringResource(R.string.delete_category)) },
            text = { Text(stringResource(R.string.confirm_delete_category, selectedCategory)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCategory(selectedCategory)
                        showDeleteCategoryDialog = false
                    }
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCategoryDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // 删除表情确认对话框
    showDeleteEmojiDialog?.let { emoji ->
        AlertDialog(
            onDismissRequest = { showDeleteEmojiDialog = null },
            title = { Text(stringResource(R.string.delete_emoji)) },
            text = { Text(stringResource(R.string.confirm_delete_emoji)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteEmoji(emoji.id)
                        showDeleteEmojiDialog = null
                    }
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteEmojiDialog = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // 重置确认对话框
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.reset_to_default_emoji)) },
            text = { Text(stringResource(R.string.reset_emoji_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetToDefault()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.confirm_reset_emoji))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // 图片预览对话框
    showImagePreview?.let { uri ->
        Dialog(onDismissRequest = { showImagePreview = null }) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                AsyncImage(
                    model = uri,
                    contentDescription = stringResource(R.string.emoji_preview),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }

    // 显示错误和成功消息
    errorMessage?.let {
        Snackbar(
            modifier = Modifier.padding(16.dp),
            action = {
                TextButton(onClick = { viewModel.clearErrorMessage() }) {
                    Text(stringResource(R.string.close))
                }
            }
        ) {
            Text(it)
        }
    }

    successMessage?.let {
        Snackbar(
            modifier = Modifier.padding(16.dp),
            action = {
                TextButton(onClick = { viewModel.clearSuccessMessage() }) {
                    Text(stringResource(R.string.close))
                }
            }
        ) {
            Text(it)
        }
    }
}

/**
 * 类别选择器
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySelector(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedCategory,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.select_category)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(category)
                            if (category !in CustomEmojiPreferences.BUILTIN_EMOTIONS) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = stringResource(R.string.custom),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    },
                    onClick = {
                        onCategorySelected(category)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * 表情网格
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiGrid(
    emojis: List<CustomEmoji>,
    onEmojiClick: (CustomEmoji) -> Unit,
    onEmojiLongClick: (CustomEmoji) -> Unit,
    getEmojiUri: (CustomEmoji) -> Uri,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        items(emojis, key = { it.id }) { emoji ->
            EmojiCard(
                emoji = emoji,
                onClick = { onEmojiClick(emoji) },
                onLongClick = { onEmojiLongClick(emoji) },
                uri = getEmojiUri(emoji),
                showDeleteIcon = true
            )
        }
    }
}

/**
 * 表情卡片
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiCard(
    emoji: CustomEmoji,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    uri: Uri,
    showDeleteIcon: Boolean
) {
    Card(
        modifier = Modifier
            .aspectRatio(1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = uri,
                contentDescription = emoji.name.ifBlank { emoji.emotionCategory },
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            if (emoji.name.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    Text(
                        text = emoji.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }

            if (showDeleteIcon) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.delete),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * 分组名称对话框（新建 / 重命名共用）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryNameDialog(
    title: String,
    initialName: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val nameRegex = remember { Regex("^[\\p{L}\\p{N}_-]{0,32}$") }
    var categoryName by remember { mutableStateOf(initialName) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(stringResource(R.string.category_name_hint))
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = categoryName,
                    onValueChange = {
                        categoryName = it.trim()
                        isError = !categoryName.matches(nameRegex)
                    },
                    label = { Text(stringResource(R.string.category_name)) },
                    isError = isError,
                    supportingText = {
                        if (isError) {
                            Text(stringResource(R.string.invalid_category_name))
                        }
                    },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(categoryName) },
                enabled = categoryName.isNotBlank() && !isError
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

