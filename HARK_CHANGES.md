# Hark 二改变更说明（Phase 1）

分支：`hark-mod`（基于 `main` @ a3613c8）。未在本地编译（沙箱无 JDK/Android SDK），需由 `.github/workflows/android-build.yml` 验证。

> 注：仓库 `docs/doc-src/dev-core/CONTRIBUTING.md` 要求贡献分支用 `feat/` 等前缀；此处按需求方指定使用 `hark-mod`。若要向上游提 PR，请改名为如 `feat/manual-reply-drawer-waifu-thinking`。

---

## 1. 手动回复模式 + 「让他回复」按钮

**行为**
- 新偏好 `manual_reply_mode_enabled`（`UserPreferencesManager`，DataStore，默认关闭）。
- 开关位置：
  - 聊天输入框设置菜单 → 「行为」分组（经典样式 `ClassicChatSettingsBar` 与 Agent 样式 `AgentBehaviorSettingsGroupItem` 都有）；
  - 设置 → 全局显示设置（`GlobalDisplaySettingsScreen`，紧挨「回车发送」）。
- 开启后点「发送」（含回车发送）：只调用现有的 `ChatViewModel.addVisibleUserMessageToCurrentChat()` 把文本追加为用户消息，不请求 AI，可连续发多条。
  - 带附件或「引用回复」的草稿不会追加，而是提示「…请点击「让他回复」发送」（追加路径只支持纯文本）。
- 发送按钮左侧出现「让他回复」按钮（模式开启且 AI 未在处理中时显示）：
  - 草稿非空/有附件 → 草稿走正常发送流程（`submitDraft(forceAiReply = true)`），AI 回复；
  - 草稿为空 → 取对话最后一条用户消息，`removeLastVisibleUserMessageFromCurrentChat()` 后用 `sendTextMessage()` 重新走正常发送管线。之前追加的用户消息已在历史中，AI 会一并看到并回复。此做法与仓库已有的 Waifu「合并发送」完全同构。
  - 最后一条不是用户消息时提示「没有待回复的消息」。

**涉及文件**
- `app/src/main/java/com/ai/assistance/operit/data/preferences/UserPreferencesManager.kt`：新增 key、`manualReplyModeEnabled` Flow、`saveManualReplyModeEnabled()`。
- `app/src/main/java/com/ai/assistance/operit/ui/features/chat/screens/AIChatScreen.kt`：原 `sendMessage` lambda 改为本地函数 `submitDraft(forceAiReply)`，新增手动模式分支与 `triggerManualReply`，并传给两种输入框。
- `.../chat/components/style/input/common/ManualReplyTriggerButton.kt`（新增）：「让他回复」按钮。
- `.../chat/components/style/input/classic/ClassicChatInputSection.kt`、`.../agent/AgentChatInputSection.kt`：新增参数 `isManualReplyMode`、`onTriggerManualReply`（有默认值），在发送按钮前插入按钮（Agent 样式两种布局都加了）；Agent 设置弹窗「行为」分组加开关。
- `.../chat/components/style/input/classic/ClassicChatSettingsBar.kt`：「行为」分组加开关。
- `.../ui/features/settings/screens/GlobalDisplaySettingsScreen.kt`：加开关。
- `app/src/main/res/values/strings.xml`（默认=中文）、`values-en/strings.xml`：`manual_reply_mode`、`manual_reply_mode_desc`、`manual_reply_trigger`、`manual_reply_no_pending`、`manual_reply_attachment_hint`。

**已知限制**
- 只作用于主聊天界面 `AIChatScreen` 的输入框；悬浮窗、语音、Web Chat、外部 HTTP 接口仍直接触发 AI。
- AI 处理中时发送按钮仍是原有「加入队列」，队列自动出队会正常触发 AI（未改动）。
- 追加的中间消息不经过输入处理钩子（`buildUserMessageContent`），只有最后一条在「让他回复」时经过；与 Waifu 合并发送一致。
- 新对话第一条追加消息会照现有逻辑用 AI 生成标题（`addVisibleUserMessageToCurrentChat` 内的行为）。
- 空草稿触发时，若最后一条用户消息是经正常发送构建过的（含附件标签等），会把它的原始内容再走一遍构建。

## 2. 思考过程折叠 + Waifu 模式显示思考链

**现状核对**
- `CustomXmlRenderer.renderThinkContent` 已是可折叠块，标题「思考过程」（`R.string.thinking_process`），完成后默认折叠、点击展开；流式中跟随本地记忆的展开偏好（默认 false＝折叠）。气泡（`BubbleAiMessageComposable`）和光标（`AiMessageComposable`）样式都用同一个渲染器，`ThinkToolsXmlNodeGrouper` 的思考+工具分组同样可折叠。因此这部分无需改动。
- Waifu 模式的分段消息经 `WaifuMessageProcessor.cleanContentForWaifu()`（内部调用 `ChatUtils.removeThinkingContent`）去掉了 `<think>`，而且原始 AI 消息在 Waifu 模式下不落库 → 思考链完全丢失。

**改动**
- `WaifuPreferences`：新增 `waifu_show_thinking`（默认 **开启**）、`waifuShowThinkingFlow`、`saveWaifuShowThinking()`，并加入角色卡/群组的 Waifu 设置复制列表。
- `MessageProcessingDelegate.sendUserMessage`：Waifu 模式下读取该开关；在 `syncWaifuMessageMetrics()`（回复收尾时调用）中，用 `ChatUtils.extractThinkingContent(最终内容)` 取出思考链，以 `<think>…</think>` 前缀挂到第一条分段消息上并 `addMessageToChat` 更新。重复调用时先 `removeThinkingContent` 再拼，避免叠加。界面会照常渲染为折叠的「思考过程」块；仍受全局「显示思考过程」开关控制。
- `WaifuModeSettingsScreen`：新增「waifu 模式显示思考链」开关卡片。
- 字符串：`waifu_show_thinking`、`waifu_show_thinking_desc`（中文默认 + 英文）。

**已知限制**
- 思考链在回复**完成后**才出现在第一条分段上，流式过程中不显示。
- 只覆盖主发送管线；`StandardChatManagerTool`、`AIForegroundService`、`ChatViewModel` 中其它 Waifu 分段路径未改。
- 带思考前缀的分段消息再次作为历史发给模型时，各 Provider 原本就会 `removeThinkingContent`，与普通模式一致。

## 3. 侧边栏精简

- `DrawerContent.kt`：顶层只显示 AI 对话、助手配置、记忆库、设置（按此顺序，过滤 `navItems` 中存在的项）。其余全部收进可折叠的「更多」（`R.string.more`，已存在）：插件/权限/工作流快捷卡片（含计数徽章）、工具箱等剩余导航项、插件入口、帮助、关于。原底部「关于/帮助/设置」三格栏移除（设置已置顶，帮助/关于进「更多」），删除了不再使用的私有组件 `DrawerBottomShortcutRow` / `BottomShortcutDrawerItem`。当前页面在「更多」内时默认展开；展开状态用 `rememberSaveable`。
- `NavigationComponents.kt`：新增 `DrawerCollapsibleSectionHeader`（带旋转箭头的分组标题）。
- 平板收起态 `CollapsedDrawerContent`（图标栏）未改动。
- 未删除任何功能入口。`nav_group_ai_features` 字符串不再被侧边栏使用（保留）。

---

## 可能编译不过 / 需要关注的点
1. `ManualReplyTriggerButton` 使用 `Surface(onClick = …)`（Material3 BOM 2026.02 中为稳定 API，仓库其它地方也在用）。
2. `AIChatScreen` 中把 `sendMessage` 改成了 Composable 内的本地 `fun submitDraft(...)`，内部 `return@launch` 与原逻辑一致；同文件已有本地 `fun` 先例。
3. `DrawerContent` 中 `AnimatedVisibility` 在非 `ColumnScope` 的私有 Composable 内调用，解析到顶层重载；`Icons.Default.MoreHoriz`、`Icons.Outlined.Tune` 来自 material-icons-extended（仓库已依赖）。
4. `AgentBehaviorSettingsGroupItem` 新增了必填参数 `onManualReplyInfoClick`，唯一调用点已同步。
5. 其它语言（es/id/ja/ko/ms/pt-BR/ro）未补翻译，运行时回落到默认中文；若 PR 检查 `ci/script/check_localizations.py` 对新增 key 有要求，可能报缺失翻译（只影响 PR 检查，不影响 Android 构建）。

---

# Phase 2

同样未本地编译，需由 `.github/workflows/android-build.yml` 验证。每个功能单独提交（作者 Hark）。

## 4. 导入聊天记录：SillyTavern .jsonl + 「角色名：内容」纯文本

**现状核对**：设置 → 聊天备份 已有导入（`ChatHistoryManager.importChatHistoriesFromUri` + 格式选择弹窗 `ImportFormatDialog`），支持 Operit JSON（本应用导出格式，流式导入）、ChatGPT、ChatBox、Markdown、通用 JSON。本次只在其上扩展，不另起入口。

**改动**
- `ChatFormat` 新增 `SILLYTAVERN`；原有但未实现的 `PLAIN_TEXT` 用作「角色名：内容」格式。
- `data/converter/SillyTavernConverter.kt`（新增）：逐行解析 JSON；带 `mes` 的行成为消息，`is_user` 决定发送方，`name` 写入 AI 消息的 `roleName`，`is_system` 旁白行跳过，元数据行的 `character_name` 用作标题。某行不是合法 JSON 时报「第 N 行」错误。
- `data/converter/RoleTextConverter.kt`（新增）：每行 `角色名：内容`/`角色名:内容`（冒号前 ≤24 字）；角色名属于 `用户/我/user/you/human/主人` 或全局用户名（`DisplayPreferencesManager.globalUserName`）时为用户消息，其余为 AI 消息（roleName=角色名）；无冒号的行并入上一条。
- `ChatHistoryManager`：`SILLYTAVERN` 分支；`PLAIN_TEXT` 在挂起函数里读全局用户名后调用 `convertRoleTextToOperitFormat`。
- `BackupDialogs.ImportFormatDialog` 增加两个选项；`ChatBackupSettingsScreen` 结果提示的格式名 + 文件选择器 MIME 增加 `application/jsonl`、`application/x-ndjson`、`application/octet-stream`（.jsonl 常无专门 MIME）。
- 导入结果都是新对话（新 UUID），分组「导入的聊天记录」，不绑定角色卡。

## 2. 世界书导入（txt / docx / json）

**现状核对**：Operit 的世界书 = 一个 `TagType.FUNCTION` 的提示词标签，挂在角色卡 `attachedTagIds` 上（见 `CharacterCardManager.createCharacterCardFromTavernJson` 对 `character_book` 的处理，内容格式 `[标题]\n内容`）。没有关键词触发机制，标签内容始终注入。本次沿用该表示。

**改动**
- `data/importer/ImportFileReader.kt`（新增，表情包导入也用）：取文件名、按后缀判断类型、读文本；docx 用仓库已有依赖 Apache POI（`XWPFDocument` + `XWPFWordExtractor`）。
- `data/importer/WorldBookImporter.kt`（新增）：
  - JSON：SillyTavern 独立世界书（`entries` 为 `{uid: {key, keysecondary, comment, content, disable}}` 对象）、V2 `character_book`（`entries` 数组，`keys/name/content/enabled`）、整张酒馆角色卡 `{data:{character_book}}`、Operit 提示词标签导出 `{"format":"operit_prompt_tags","tags":[...]}`。禁用条目跳过；标题 = comment/name（附关键词），没有时用关键词。
  - 文本（txt / docx 文本）：有行首 `【标题】` 时按标题切分（标题即关键词，首个标题前的前言单独成条）；否则按空行切分，多行块首行（≤40 字）为标题，单行块为「条目 N」。
- `data/importer/WorldBookImportService.kt`（新增）：解析并 `PromptTagManager.createPromptTag(... TagType.FUNCTION)`，标签名沿用 `CharacterCardBilingualData.getWorldBookTagName`（「世界书: 名称」）。
- `CharacterCardDialog`：「标签」标题右侧加「导入世界书」按钮（`OpenDocument`），导入后新标签自动勾选到当前编辑的角色卡，**点保存后生效**；新建角色卡时同样可用。

## 3. 跨窗口记忆「新窗口读取上一个窗口记录」

**行为**
- `UserPreferencesManager`：`cross_window_memory_enabled`（默认关）、`cross_window_memory_message_count`（100–500，默认 100，读写都 `coerceIn`）。
- 设置 → 全局显示设置：开关 + 开启后显示滑块（步长 50，松手保存）。
- `ConversationService.prepareConversationHistory` 构建系统提示词时调用 `buildPreviousWindowHistoryText(chatId)`：
  - `ChatHistoryManager.findPreviousChatForSameCharacter(chatId)`：同一角色卡（`characterCardName`，且非群组）/同一角色群组（`characterGroupId`）/同为未绑定的对话里，**创建时间早于当前对话且有消息**的最近一个（新增 3 个 `ChatDao` 查询，只是 `@Query`，不改表结构）。
  - 取它最后 N 条（`loadChatMessagesDesc`），去掉思考链和 `<tool>/<tool_result>/<status>` 标记，每条截断到 300 字，按 `说话人: 内容` 拼成 `<previous_window_history title=… messages=…>` 块，附一句「当作你们之前的经历延续、不要复述」的说明，追加到系统提示词。不会写入当前对话、界面不可见。
- 因为是按「本对话之前创建的那个对话」取，块内容对同一对话稳定（每轮相同），旧对话开启后也会读到它之前的那个对话。

## 1. 表情包

**现状核对**：已有「自定义表情」系统（`CustomEmojiRepository` / `CustomEmojiPreferences` / `CustomEmojiManagementScreen`，按角色卡/角色群组隔离，分组＝情绪类别，内置 9 组），仅在 Waifu 模式通过 `<emotion>分组</emotion>` 随机发一张。本次在它之上扩展，不新建第二套库。

**改动**
- 数据：`CustomEmoji` 新增 `name`（默认空串，旧 JSON 兼容）；内置表情的名称取素材文件名（如 `happy_1`），从相册添加时取文件名。`CustomEmojiPreferences` 新增每个目标的 `ai_allowed_categories`（默认空＝AI 不可用）、`renameCategory`、`updateEmojiName`；删除分组/目标/重置时同步清理；`cloneEmojiSet` 复制允许列表。
- 分组名规则放宽为 `^[\p{L}\p{N}_-]{1,32}$`（可用中文），改了 `category_name_hint` / `invalid_category_name` 文案（中/英）。
- 仓库 `CustomEmojiRepository`：`renameCategory`（目录 `renameTo` + 元数据）、`renameEmoji`、`setCategoryAiAllowed`、`getAiStickerNames`（允许分组里有名称的表情，去重，最多 300 个）、`findStickerFile(ForActiveTarget)`、`addEmojiFromBytes`、`importStickersFromUri`（OkHttp 下载链接，扩展名取 Content-Type 其次链接后缀）。
- 导入解析 `data/importer/StickerImportParser.kt`（新增）：txt 每行 `名称:链接`/`名称：链接`；json 支持 `[{name,url,group}]`、`["名称:链接"]`、`{"stickers":[...]}`、`{"名称":"链接"}`、`{"分组":[...]}`（`src/link`、`category` 同义）；docx 解析段落文字中的链接 + 内嵌图片（POI `run.embeddedPictures`），图片名取所在段落文字或上一段短文字，否则「文件名_序号」。未指定分组的放进当前选中分组。
- 管理界面 `CustomEmojiManagementScreen`：新增「重命名分组」「导入表情包」按钮、当前分组的「允许 AI 使用」开关、表情卡片显示名称、长按改为「编辑表情包」（改名 / 删除）；新建/重命名共用 `CategoryNameDialog`。设置页新增入口「表情包库」（`SettingsScreen.navigateToStickerLibrary`，默认值 `{}`，`OperitScreens` 已传入），Waifu 设置里原入口保留。
- AI 发送：`FunctionalPrompts.stickerRule` + `ConversationService.buildStickerRulesText`，当前激活目标（与表情库/Waifu 一致，用 `ActivePromptManager`）有允许分组时，在系统提示词里列出名称并要求单独一行写 **成对标签** `<sticker name="名称"></sticker>`。与 Waifu 模式无关，普通模式也生效。
- 渲染：`plugins/sticker/StickerPlugin.kt` 注册 `XmlRenderPlugin`（`PluginRegistry.initializeBuiltins`），把 `sticker` 标签渲染为图片（找不到时显示「[表情包：名称]」）。因为注册为渲染插件，Waifu 分句链路（`XmlRenderPluginRegistry.supportsTag`）会保留该标签。`BubbleAiMessageComposable`：整条消息只有一个 sticker 标签时（含自闭合写法）像图片消息一样**不画气泡**直接显示。`util/StickerTags.kt` 负责解析/生成标签。
- 用户发送：附件面板（`AttachmentSelectorPanel` 与 `AttachmentSelectorPopupPanel`）新增「表情包」，弹出 `StickerPickerDialog`（按分组浏览当前角色的表情），选中后复制为 `cache/sticker_send/<名称>.<扩展名>` 并走现有 `onAttachImage` 图片附件流程，用户再点发送；AI 能看到图片和带名称的文件名。

## Phase 2 可能编译不过 / 需要关注的点
1. **自闭合标签**：仓库的流式 XML 解析（`app/src/main/cpp/streamnative/plugins/StreamXmlPlugin.cpp`）把 `<x/>` 当普通文本，所以提示词教 AI 写成对标签 `<sticker name="…"></sticker>`。AI 若仍写 `<sticker name="…"/>`：整条消息只有它时能显示（气泡层单独识别），夹在文字中间时会显示为原文。
2. `XmlRenderResult.ComposableRender { modifier, _, _ -> AsyncImage(...) }` 依赖 Compose 编译器把 lambda 推断为 `@Composable`（期望类型即 composable 函数类型，`ToolPkg` 插件同类用法）。
3. POI API：`XWPFParagraph.runs`、`XWPFRun.embeddedPictures`、`XWPFPicture.pictureData`、`XWPFPictureData.data/suggestFileExtension()`（POI 5.2.3）；`XWPFWordExtractor.use {}` 依赖其实现 `Closeable`（POI 5 的 `POITextExtractor` 继承 `Closeable`）。
4. OkHttp 4.12：`response.code`、`response.body`、`MediaType.type/subtype` 为属性写法。
5. 新增 `ChatDao` 的 3 个 `@Query` 引用 `messages` 子查询，Room 在编译期校验 SQL；列名按 `ChatEntity`/`MessageEntity` 现有字段写的。
6. `ChatFormat` 新增枚举值 `SILLYTAVERN`：仓库里对 `ChatFormat` 的 `when` 都带 `else`，`ChatBackupSettingsScreen` 已补分支。
7. `CustomEmojiViewModel.aiAllowedCategories` 用了 `flatMapLatest`（与同文件已有写法一致，实验 API 仅警告）。
8. `CharacterCardDialog` 新增 `rememberLauncherForActivityResult(OpenDocument())`、`Icons.Default.UploadFile`（material-icons-extended，`MemoryScreen` 已在用）。
9. 其它语言（es/id/ja/ko/ms/pt-BR/ro）未补翻译，回落到默认中文；这些语言里旧的 `category_name_hint` / `invalid_category_name` 仍写着「仅小写字母/数字/下划线」，与新规则不一致。

## Phase 2 已知限制
- 表情包/AI 可用分组按「当前激活的角色卡/群组」读取（与原自定义表情一致），切换角色后渲染旧对话里的 sticker 会按新角色的库查名称，同名才显示图片。
- 表情包名称允许重复，按名称取第一张匹配的；AI 列表去重。
- 用户从选择器发表情包是两步：选中后进入附件栏，再点发送（与相册图片附件一致）。
- 链接导入逐个同步下载，无并发、无重试；失败计入「失败 N 个」。
- 跨窗口记忆是截断的原文摘录，不调用模型做总结；500 条×300 字上限约 15 万字，长对话会显著增加提示词长度和费用。
- 世界书仍是常驻提示词标签，没有按关键词触发；txt/docx 的切分是启发式的。
- 「角色名：内容」导入只能识别预设的用户称呼和全局用户名，其余都算 AI。
