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

---

# Phase 3

同样未本地编译（沙箱无 JDK/Android SDK），需由 `.github/workflows/android-build.yml` 验证。每个功能单独提交（作者 Hark），未改动 `.github/workflows`。

## 审计：已有能力

| 方向 | 已有实现（文件） | 结论 |
| --- | --- | --- |
| 语音识别 STT | `api/speech/SpeechService` 接口 + `SpeechServiceFactory`（Sherpa-ncnn 本地、OpenAI STT、Deepgram，按「语音服务」配置选择）；`ui/floating/voice/SpeechInteractionManager`（悬浮窗/全屏语音助手）；工具箱「语音识别」 | 有。主聊天输入框的麦克风按钮（空草稿时）只是**打开全屏语音助手**，没有「语音消息」 |
| 语音合成 TTS | `api/voice/VoiceService` + `VoiceServiceFactory`（系统/无障碍、OpenAI、SiliconFlow、MiniMax、豆包、Mimo、VITS、HTTP…）；`ChatViewModel.speakMessage`（朗读 + 自动朗读）；`TtsCleaner`/`TtsSegmenter` | 有。没有「AI 发语音气泡」 |
| 发图片 | `AttachmentSelector`：相册（`GetMultipleContents("image/*")`）+ 拍照（`TakePicture` + 相机权限）；`AttachmentDelegate` 复制到本地；输入框附件条 `AttachmentChip` 用 Coil 显示缩略图；开「直接图片处理」时 `<link type="image">` 进图片池，气泡显示 120dp 缩略图 | 基本都有。缺口：未开直接图片处理时（或池图片过期）气泡上只剩「图片」小标签 |
| 联网搜索 | 内置工具 `visit_web`（`StandardWebVisitTool`，可访问任意 URL/搜索页）；内置 JS 包 `various_search`（必应/百度/搜狗/夸克，默认启用）、`duckduckgo`、`google_search`、`tavily`、`zhipu_search` | 有，但全部受全局「工具」开关（`ApiPreferences.enable_tools`）控制，关掉工具的陪伴聊天里无法单独联网 |
| 无障碍/屏幕自动化 | `accessibility.apk` 提供者；工具 `tap`/`click_element`/`swipe`/`press_key`/`get_page_info`/`capture_screenshot`（`ToolRegistration`）；`AccessibilityVoiceProvider` | 已有，本次不涉及 |
| 主题模糊 | 背景图模糊（`use_background_blur` + 半径，`Modifier.blur`）；逐组件「液态玻璃」（kyant backdrop，`LiquidGlass.kt`，API 33+）与「水玻璃」（`WaterGlass.kt`）：侧边栏、输入栏、用户/AI 气泡各有开关 | 有逐项玻璃效果，没有一键全局磨砂和统一强度；顶栏/对话框没有 |
| 头像 | 用户/AI 头像（主题 `custom_user_avatar_uri`/`custom_ai_avatar_uri`、角色卡头像、形状/圆角）；`AvatarRepository`（Live2D/DragonBones 等虚拟形象） | 已有，本次不涉及 |
| CSS 主题 | 无 | 新增 |

## 1. 语音消息 + 「他发语音」

**用户语音消息**
- 输入框（经典 + Agent 两种布局，共 3 处）在**草稿为空且 AI 未在处理**时，发送按钮左侧多一个「语音消息」按钮（`VoiceMessageRecordButton`，与原麦克风=全屏语音助手是两个功能）。
- 点击打开 `VoiceMessageRecorderDialog`：申请 `RECORD_AUDIO`，像 `SpeechInteractionManager` 一样请求麦克风前台 + 唤醒词让出麦克风，用 `SpeechServiceFactory.getInstance()`（当前 STT 配置）连续识别，实时显示转写与音量/时长；「发送」停止识别并最多等 3 秒最终结果，「取消」丢弃。**不保存录音文件**，只保留转写文本。
- 发送内容为 `<voice_message duration="秒">转写</voice_message>`（`util/VoiceMessageTags`，转义 `& < >`），走 `ChatViewModel.sendTextMessage`；手动回复模式下照文字消息一样只追加。
- 显示：气泡/光标两种样式的用户消息正文改用 `UserMessageBodyText`，内容是语音消息时画语音条（图标 + 时长 + 波形条），下方「转文字」点击展开/收起。
- 模型侧：`AIMessageManager.sendMessage` 的当前消息与 `processUserMessage` 的历史消息都先 `VoiceMessageTags.toModelText()`，**模型只收到转写文本**；首条消息的兜底标题也用转写文本。

**AI 发语音**
- 新偏好 `ai_voice_reply_enabled`（`UserPreferencesManager`，默认关），开关「他发语音」在聊天设置·行为（经典/Agent）与 Waifu 模式设置。
- 开启后 `ConversationService` 在系统提示词追加 `FunctionalPrompts.aiVoiceReplyRule`：把要说出口的话写进成对标签 `<voice>…</voice>`（通常整条回复放进一个）。
- `plugins/voice/VoiceMessagePlugin`（注册在 `PluginRegistry.initializeBuiltins`）把 `<voice>` 作为 XML 渲染插件渲染成语音气泡：按字数估算时长，点击播放/再点停止（`AiVoicePlayback`：`VoiceServiceFactory.getInstance` + 当前 TTS 配置的清洗正则 + `TtsSegmenter` 分段），文字默认折叠。注册为渲染插件后 Waifu 分句链路（`supportsTag`）会保留该标签。`<voice>` 标签**无论开关**都会渲染（保证历史一致），开关只控制提示词。

## 2. 发图片（只补缺口）
- `BubbleUserMessageComposable`：图片附件（`type=image/*`）且本地文件存在（`/…`、`file://`、`content://`）时，在气泡上方显示 120dp 缩略图（Coil），点击打开原有附件查看器；池图片过期但本地文件还在时用本地文件代替「图片已过期」标签；已显示为缩略图的图片附件不再重复显示为小标签（直接图片处理模式下原来是缩略图 + 标签两份）。
- 光标（Prompt）样式保持标签式显示，未改。

## 3. 全局磨砂
- 主题值 `global_frosted_glass`（默认关）、`global_frosted_glass_blur`（默认 20，滑块 2–40），加入 `UserPreferencesManager` 主题键列表（随角色卡/群组主题复制、重置）与 `ThemePreferenceSnapshot`。
- 主题设置 → 背景 新增「全局磨砂」卡片（`ThemeSettingsGlobalFrostedCard`），开关 + 强度滑块。
- `ui/theme/FrostedGlass.kt`：`Modifier.frostedGlass()` 复用液态玻璃的 kyant backdrop（`LocalLiquidGlassBackdrop`，只模糊、不折射），API 33+（与现有 `isLiquidGlassSupported` 一致）；更低版本只画半透明表面 + 细边框（需求方要求的半透明降级）。
- 作用范围：顶栏（`AppContent` 的 `TopAppBar`）、手机侧边栏（`PhoneLayout`）与平板侧边栏（`TabletLayout`）、经典/Agent 输入栏、气泡样式的用户/AI 气泡。已单独开液态玻璃/水玻璃、或使用图片气泡的部分保持原样。
- 对话框：Material3 `AlertDialog` 默认容器色 `surfaceContainerHigh` 在开启时 alpha 0.86（`Theme.kt`）。对话框是独立窗口，拿不到主界面的 backdrop 层，所以**只半透明、不模糊**。

## 4. 导入 CSS 主题
- 主题设置 → 基础 顶部「导入 CSS 主题」卡片（`ThemeSettingsCssImportCard`），选择 .css 后由 `data/importer/CssThemeParser` 解析，写入当前主题编辑会话（和手动修改一样，**点保存生效**）；Toast「已导入 N 项，忽略 M 条不支持的规则」。卡片内「支持哪些写法」展开即为下列子集说明（`theme_css_import_help`）。

**支持的子集**
- CSS 变量（任意选择器内，通常 `:root`）：
  - `--background-color` / `--bg-color` / `--bg` → 纯色背景
  - `--background-image` / `--bg-image` → 背景图；`--background-opacity` → 背景透明度
  - `--primary-color` / `--primary` / `--theme-color` / `--main-color` → 自定义主色（同时开启自定义颜色）
  - `--accent-color` / `--secondary-color` / `--accent` / `--secondary` → 自定义次色
  - `--user-bubble-color` / `--user-bubble-bg` / `--user-bg`、`--user-text-color` / `--user-color`
  - `--ai-bubble-color` / `--ai-bubble-bg` / `--ai-bg`、`--ai-text-color` / `--ai-color`（`ai` 可换成 `assistant`/`bot`/`char`）
  - `--bubble-radius` / `--border-radius` / `--radius`、`--font-size`、`--blur` / `--glass-blur` / `--backdrop-blur`
- 页面选择器 `html`、`body`、`:root`、`#app`、`.app`、`#chat`、`.chat`、`#sheld`、`*`：`background-color`、`background`（取其中的 url 与颜色）、`background-image`、`font-size`、`opacity`（→ 背景透明度）、`filter: blur()`（→ 背景模糊）。
- 用户气泡选择器（含 `user` 词或 `is_user="true"`）与 AI 气泡选择器（含 `ai`/`assistant`/`bot`/`char` 或 `is_user="false"`）：`background(-color)`、`color`、`border-radius`；通用 `.mes`/`.message`/`.bubble`/`.mes_block`/`.mes_text`/`.chat-message`：`border-radius`。
- 任意位置 `backdrop-filter` / `-webkit-backdrop-filter: blur(Npx)` → 开启全局磨砂，强度 N（限制 2–40）。
- 值：`#rgb/#rgba/#rrggbb/#rrggbbaa`、`rgb()/rgba()`（逗号或空格、百分比）、`hsl()/hsla()`、约 40 个常用颜色名；`var(--x[, 默认])` 最多 5 层；长度 px/rem/em(×16)/pt/%；`!important` 忽略；`@media`/`@supports`/`@layer` 内规则照常展开。
- 背景图：`url("https://…")`（OkHttp 下载）或 `url("data:image/…;base64,…")`；只有背景色时生成 32×32 纯色 PNG 作为背景图并设透明度 1。都复制到内部存储（与手动选背景同一 `FileUtils.copyFileToInternalStorage`，注册为编辑会话暂存资源，未保存会被清理）。
- 映射限制：`border-radius` 只决定气泡圆角开/关（0 = 直角；仓库没有圆角半径值）；`font-size` 换算成字体缩放（16px = 1.0，限制 0.8–1.5，与设置滑块一致）；导入任何气泡颜色会把聊天风格切到「气泡」（这些颜色只作用于气泡样式）；只给次色不给主色时次色不生效（主题只在有主色时套用次色）。
- 其它一切（`@import`/`@font-face`/`@keyframes`、相对路径 url、动画、阴影、选择器不认识或属性不支持的声明）忽略并计入 Toast 的「忽略」数。

## 5. 允许联网搜索
- 新偏好 `allow_web_search`（默认关），开关「允许联网搜索」在聊天设置·行为（经典/Agent）与 Waifu 模式设置。
- 只在**全局工具关闭**时起作用（全局工具开启时 AI 本来就有 `visit_web` 和各搜索包）：
  - Tool Call 模式：`EnhancedAIService` 工具列表只保留 `visit_web`（不加 `package_proxy`）；CLI 工具模式下不提供。
  - 提示词：`ConversationService` 追加 `FunctionalPrompts.webSearchOnlyRule`，说明用 `https://www.bing.com/search?q=…` / DuckDuckGo HTML 结果页搜索、闲聊不搜；非 Tool Call 模式附 `<tool name="visit_web">` XML 调用格式。
- 没有新写搜索工具，复用现有 `visit_web`。

## Phase 3 涉及文件
- 新增：`util/VoiceMessageTags.kt`、`plugins/voice/VoiceMessagePlugin.kt`、`ui/features/chat/components/voice/VoiceMessageBubble.kt`、`ui/features/chat/components/voice/VoiceMessageRecorderDialog.kt`、`ui/features/chat/components/style/input/common/VoiceMessageRecordButton.kt`、`ui/theme/FrostedGlass.kt`、`ui/features/settings/screens/theme/ThemeSettingsGlobalFrostedCard.kt`、`ui/features/settings/screens/theme/ThemeSettingsCssImportCard.kt`、`data/importer/CssThemeParser.kt`
- 修改：`UserPreferencesManager`、`ThemePreferenceSnapshot`、`FunctionalPrompts`、`ConversationService`、`EnhancedAIService`、`AIMessageManager`、`MessageProcessingDelegate`、`PluginRegistry`、`AIChatScreen`、`ClassicChatInputSection`、`ClassicChatSettingsBar`、`AgentChatInputSection`、`BubbleUserMessageComposable`、`BubbleAiMessageComposable`、`cursor/UserMessageComposable`、`AppContent`、`PhoneLayout`、`TabletLayout`、`Theme.kt`、`ThemeSettingsBackgroundTab`、`ThemeSettingsBasicTab`、`WaifuModeSettingsScreen`、`values/strings.xml`、`values-en/strings.xml`

## Phase 3 可能编译不过 / 需要关注的点
1. `Modifier.frostedGlass` 调 `drawBackdrop(backdrop, shape = { shape }, effects = { blur(..) }, highlight = { Highlight(..) }, shadow = { Shadow(..) }, onDrawSurface = { .. })`，参数与 `LiquidGlass.kt` 的调用一一对应；`shape` 参数类型按现有用法用 `CornerBasedShape`（无法核对 backdrop 1.0.6 源码）。
2. `VoiceMessagePlugin` 的 `XmlRenderResult.ComposableRender { modifier, color, _ -> … }` 内用了 `LocalContext.current`、`collectAsState`，与 Phase 2 `StickerPlugin` 同样依赖 lambda 被推断为 `@Composable`。
3. `Icons.Default.GraphicEq/Stop/KeyboardArrowUp/Down`、`Icons.Outlined.KeyboardVoice/RecordVoiceOver/TravelExplore`、`Icons.Default.UploadFile` 来自 material-icons-extended（仓库已依赖）。
4. `VoiceMessageRecorderDialog`：`LinearProgressIndicator(progress = { … })` 为 lambda 重载（仓库 `ExportDialogs` 同用法）；`mutableIntStateOf`/`mutableFloatStateOf` 需 Compose runtime 1.5+（仓库已在用）。
5. `AgentBehaviorSettingsGroupItem` 新增必填参数 `onAiVoiceReplyInfoClick`、`onAllowWebSearchInfoClick`，唯一调用点已同步。
6. `ClassicChatInputSection`/`AgentChatInputSection` 新增 `onRecordVoiceMessage: (() -> Unit)? = null`，在 `onClick` lambda 内对参数做智能转换（参数是 `val`，可以转换）。
7. `CssThemeParser` 为纯 Kotlin（正则 + 手写扫描），`Result.backgroundColor` 在 `ThemeSettingsCssImportCard` 里靠智能转换传给 `Bitmap.eraseColor`；OkHttp 4 属性写法 `response.code/body`、`MediaType.subtype`。
8. 其它语言（es/id/ja/ko/ms/pt-BR/ro）未补翻译，回落到默认中文。

## Phase 3 已知限制
- 用户语音消息不保存录音，气泡不能回放原声，只能看转写；转写质量取决于当前 STT 配置（本地 Sherpa 需先下载模型）。语音消息不参与 Waifu「合并发送」缓冲，直接发送。
- 录音对话框与悬浮窗语音共用 `SpeechServiceFactory` 单例；同时开着全屏语音助手时两者会抢同一个识别会话。
- `AiVoicePlayback` 的「正在播放」状态在 `speak()` 返回后清除；若某个 TTS 提供者的 `speak()` 只是排队就返回，图标会比实际播放先变回播放键。它与 `ChatViewModel` 的朗读会话（暂停/继续控制条）互不知晓，同时用会互相打断。
- AI 是否真的用 `<voice>` 取决于模型遵循提示词；普通（非 `<voice>`）回复仍是文字气泡。`<voice>` 在悬浮窗/Web Chat 等其它渲染端不一定支持。
- 用户消息的复制/编辑仍是原始 `<voice_message>` 文本；聊天记录导出也是原始标签。
- 全局磨砂：模糊只在 API 33+；API 31–32 也只有半透明（现有 backdrop 库门槛是 33，没有另写 RenderEffect 路径）。聊天页自己的 `ChatScreenHeader`、光标样式消息、底部弹窗/菜单/卡片未改；对话框只半透明不模糊。
- 联网搜索只开放 `visit_web`，搜索质量取决于必应/DuckDuckGo 结果页能否被抓取；若角色卡的工具权限禁止内置工具 `visit_web`，执行时仍会被拒绝。
