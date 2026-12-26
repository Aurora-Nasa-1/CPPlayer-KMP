# M3E A2UI 生成式界面

> 范围：自研 M3 Expressive A2UI 编排引擎、跨平台运行时、组件目录与多场景扩展契约。
> 事实源：`app/src/commonMain/kotlin/cp/player/app/ui/a2ui/`
> 读者：要改私人 DJ 台、扩展 A2UI 场景或接入新界面的贡献者。

## 1. 架构升级：全自研 M3E A2UI（去 `material3-a2ui`）

CPPlayer 已移除第三方 `ai.littlepress.a2ui` / `material3-a2ui` 依赖，在 `commonMain` 构建自研 M3E A2UI 框架，实现：

1. **全平台统一运行**：Android 与 Desktop（JVM）共用同一套协议解析器、运行时状态机与 Compose M3E 渲染器。
2. **原生 M3 Expressive 视觉与动效**：直接复用 `CpShapes`、`MaterialShapes`（`CpMorphShape`、`CpShapeBadge`）、`CpExpTitle`、`CpTypography.timecode`、`CpSplitButton`、`CpToggleChip`、`CpActionButtonGroup`、`CpWavyProgress`、`CpChunkySlider`、`rememberSegmentShape` 与 `CpMotion` 弹性动效。
3. **大模型容错适配**：流式分帧自动剥离 `<think>...</think>` 推理文本与 Markdown 代码围栏，同时兼容标准 A2UI `v0.9` 信封、`cp-m3e-a2ui/1.0` 扩展信封、扁平邻接表与嵌套组件树，并建立真实 `mediaId` 校验索引防止模型幻觉。

## 2. 模块文件分工

| 文件 | 职责 |
|---|---|
| `ui/a2ui/A2uiModel.kt` | 协议常量、`A2uiScene`、`A2uiNode` 全量 M3E 组件节点与 `A2uiSurfaceState` |
| `ui/a2ui/A2uiParser.kt` | 流式 JSON 分帧（`A2uiJsonFramer`）与多形态协议解析/归一化（`A2uiEnvelopeParser`） |
| `ui/a2ui/A2uiRuntime.kt` | 跨平台 `A2uiRuntime`、数据模型绑定、真实曲目校验与 `A2uiActionHandler` |
| `ui/a2ui/A2uiRenderer.kt` | M3E Compose 渲染器（`A2uiSurfaceHost`、`CpShimmerBox` 流式骨架、全部 M3E 节点） |
| `ui/a2ui/A2uiAgent.kt` | 多场景系统提示词、`djMessages` 首屏编排与离线真实数据编排 |
| `ui/a2ui/A2uiFeature.kt` | `FeatureFlag.A2UI_ENTRY` 入口门控 |
| `ui/component/LivingDjDeskSheet.kt` | 私人 DJ 台（手机底部弹层 / 桌面右侧抽屉；极简顶栏 + A2UI 舞台 + 单行意图栏 + 固定底部输入栏） |

## 3. 内置 M3E 组件目录（`cpplayer://a2ui/m3e/v1`）

| 类别 | 组件 | 说明 |
|---|---|---|
| 容器与排版 | `Column`、`Row`、`Flow`、`Grid`、`Card`、`Section`、`Divider`、`Spacer` | 支持嵌套/扁平引用、可折叠分区与 Bento 多列栅格 |
| M3E 展示 | `HeroBanner`、`Callout`、`Text`、`StatMetric`、`ProgressBar`、`Badge`、`Image` | 支持 `MaterialShapes` 有机裁剪、`CpWavyProgress` 与等宽数字 |
| M3E 交互 | `SplitButton`、`Button`、`ButtonGroup`、`SliderControl`、`SwitchControl` | 支持本地响应式 `dataModel` 绑定（`${/path}`）与按压弹性缩放 |
| 音乐领域 | `TrackItem`、`TrackList`、`EqPresetCard`、`QuickPromptRow` | 5 段 EQ 迷你频谱卡、分段列表圆角、`mediaId` 防幻觉回退搜索 |

## 4. 动作契约

| 事件 | context | 真实动作 |
|---|---|---|
| `play_track` | `mediaId` | `playback.playQueue`（未命中校验曲目时降级搜索） |
| `play_tracks` | `mediaIds[]` | `playback.playQueue` |
| `enqueue_track` | `mediaId` | `playback.addToQueue` |
| `enqueue_all` | `mediaIds[]` | 逐首 `addToQueue` |
| `search_similar` | `query` | 打开搜索页（缺省用当前曲目名 + 歌手） |
| `set_eq_preset` | `preset` / 可选 `gains[]` | 写入 5 段 EQ 并同步 `/eq/preset` |
| `apply_custom_eq` | `gains[]`、`label` | 直接应用 AI 生成的自定义 5 段 EQ 曲线 |
| `send_prompt` | `prompt`、可选 `scene` | 切换场景并重新生成 Surface |
| `open_route` | `route`、可选 `query` | 跳转安全应用内路由（搜索、音效、洞察、私人 FM 等） |
| `update_data` | `path`、`value` | 客户端本地即时更新数据模型，不重新请求模型 |

## 5. 可接入的界面与场景（`A2uiScene`）

| 界面位置 | 对应 `A2uiScene` | 用途 |
|---|---|---|
| 播放页「更多」面板 / 桌面播放页 FAB 菜单（`LivingDjDeskSheet`） | `DJ_DESK` | 总览：紧凑曲目 Hero、与真实 EQ 同步的单行快速声场、接下来 4 首；AI 结果态切歌不清空，需「返回总览」 |
| 音效设置页（`AudioEffectSettingsScreen`） | `AUDIO_TUNING` | 根据曲风/耳机/听音场景生成并一键应用 5 段 EQ 曲线（`EqPresetCard`） |
| 曲库搜索页（`LibrarySearchScreen`） | `SEARCH_COPILOT` | 将自然语言找歌意图编排为分主题可播放卡片流与跟进提示词 |
| 首页 / 每日推荐 / 歌单生成（`HomeScreen`、`HomeGeneratedPlaylistScreen`） | `CURATE_PLAYLIST` | 情景歌单编排（通勤/深夜/专注），带 `SplitButton` 一键全播/入队 |
| 听歌报告 / 洞察页（`InsightsScreen`） | `LISTENING_INSIGHTS` | 用 `StatMetric` + `ProgressBar` + `Callout` 生成交互式听歌总结卡片 |
| 私人 FM / 迷你播放器长按快捷台 | `DJ_DESK` / `CURATE_PLAYLIST` | 随时切换氛围频道与调音预设 |

## 6. 验证

- `A2uiRuntimeTest`：分帧剥离 `<think>` 与代码围栏、扁平与嵌套组件解析、数据模型绑定、`update_data`、流式渲染与防幻觉校验。
- `A2uiActionHandlerTest`：事件参数提取、EQ 预设与自定义 5 段增益归一化、DJ 台上下文动作校验。
- `DjDeskPreviewTest`：手机（390×844）与桌面（900×1100）M3E A2UI 离屏渲染验收。
