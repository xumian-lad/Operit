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
