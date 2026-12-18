# 代码风格、格式、习惯与注释规范

> 统一 Kotlin / KMP、Compose、后端持久化及源码注释的写法；不含构建环境细节。
> 事实源：根 [.editorconfig](../../.editorconfig)、[gradle.properties](../../gradle.properties) 与 [CONTRIBUTING](../../CONTRIBUTING.md)
> 读者：人类贡献者、AI Agent

## 1. 文档体系职责边界（防漂移）

| 层级 | 位置 | 写什么 | 不写什么 |
|---|---|---|---|
| **L1 · AI 硬约定** | [AGENTS](../../AGENTS.md) | 不可违反的命令、编译判据、并行会话锁、平台构建红线 | 长篇设计、业务细节、流水账 |
| **L2 · 工程规范** | [CONTRIBUTING](../../CONTRIBUTING.md)、本文、`FEATURE_FLAGS` | 代码风格、UI/后端准则、开关治理、提交评审标准 | 本地 JDK/WSL2 环境步骤 |
| **L3 · 子系统事实源** | `docs/dev/*.md` | 当前生产链路的架构、契约、数据流、配置键表 | 已退役方案的兼容说明（归入 `docs/history/`） |
| **L4 · 临时决策日志** | `.workbuddy/memory/YYYY-MM-DD.md` | 当天排障记录、在途背景（不进 Git） | 长期有效规范——出现 ≥ 2 次应提炼回写 L1–L3 |

### 文档格式要求

1. `docs/dev/*.md` 顶部用三行 blockquote 标注「范围 / 事实源 / 读者」。
2. 标题编号保持 `## 1. 标题`（编号后加空格），以兼容 GitHub 与 VitePress 锚点规则。
3. 改过路径、标题或目录时，必须同步跑 `npm --prefix docs run build` 与 `node scripts/check-docs-links.mjs`。

## 2. 统一格式（由 `.editorconfig` 约束）

| 项 | 规则 |
|---|---|
| 编码 | 全仓强制 UTF-8（无 BOM）；绝不用会改编码的工具批量转写 `.kt` |
| 行尾 | 默认 LF（`*.bat` / `*.cmd` 为 CRLF，与 [.gitattributes](../../.gitattributes) 一致） |
| 缩进 | Kotlin / Gradle / Java / XML 用 4 空格；YAML / JSON / MJS / TS / Markdown 用 2 空格 |
| 行宽 | Kotlin 单行建议不超过 **120** 列；长参数列表优先垂直分行，尾逗号保留 |
| 末尾空行 | 所有文本文件保留末尾换行（`insert_final_newline = true`） |
| 导入 | 禁用 `*` 通配符导入；禁止保留未使用或重复的 `import` |

## 3. Kotlin / KMP 编码习惯

1. **包与文件命名**：
   - `expect` / `actual` 平台实现文件统一按 `<Name>.<platform>.kt` 命名（如 `PlatformActions.android.kt`、`PlatformActions.desktop.kt`）。
   - 单文件只放一个主类或其强内聚的 DTO/扩展家族；避免出现千行「工具大杂烩」。
2. **OptIn 收口**：
   - `@file:OptIn(...)` 仅允许用于集中封装底层实验 API 的适配层（如 `ExpressiveKit.kt`）。
   - 业务调用点优先局部 `@OptIn(...)`，并在相邻注释简述原因。
3. **可见性与 API 演进**：
   - 仅本模块使用的声明标 `internal`，不要无故暴露 `public`。
   - 给 `core` 公共接口新增成员必须带默认实现；禁止在属性 getter 中每次新建 `MutableSharedFlow()`。
   - 已有函数加参数时，主 lambda 参数留在最后；新参数尽量放尾随 lambda 之前并提供默认值。
4. **并发、存储与异常**：
   - 禁用裸 `catch (e: Exception) {}` 静默吞异常；协程场景优先保护 `CancellationException` 不被误吞，失败分支必须有日志或明确的回退状态。
   - `SettingsStorage` 按 `(数据目录, namespace)` 共享单例（见 [CONTRIBUTING](../../CONTRIBUTING.md#4-后端--桌面)），禁止在同一模块对同一 `namespace` 到处重复调用 `defaultSettingsStorage(...)`。
   - 禁止在 `commonMain` 直接依赖 `java.time` 或 `kotlinx.datetime.Instant` 做运行时时间换算，统一用 `cp.player.core.util.localDateTimeOf(ms)`。

## 4. Compose / UI 习惯

1. **命名**：
   - 无返回值组件 `@Composable fun PlaylistCard(...)` 用 `PascalCase`（名词或名词短语）。
   - 有返回值 `@Composable` 辅助函数（如 `rememberConfirmState`、`cpStrings`）用 `camelCase`。
2. **参数顺序（固定模板）**：
   1. 必填业务参数（数据 / 状态）
   2. 必填事件回调（`onClick`、`onCheckedChange` 等，单主动作可置末）
   3. `modifier: Modifier = Modifier`
   4. 可选配置参数（带默认值）
   5. 尾随内容槽位 `content: @Composable () -> Unit`（或唯一主 lambda）
3. **样式与文案红线**：
   - 间距、圆角、动效、容器色、骨架屏规则以 [CONTRIBUTING](../../CONTRIBUTING.md#3-compose--ui) 为唯一事实源。
   - 所有界面可见文案统一走 `cpStrings()` / `CpStrings`（见 [I18N](I18N.md)），不在 UI 调用点硬编码中文或英文展示文案。
   - 搜索关键词列表（`SettingsRegistry` 的 `keywords`）除外：同一列表必须同时保留中英文同义词，确保切换语言后依然可搜。

## 5. 注释与 KDoc 规范

### 5.1 核心原则：写「Why」，不写「What」

- **反例（禁止）**：`// 将 enabled 设为 true`、`/** 获取用户名 */`
- **正例（推荐）**：`// ⚠️ 必须先失效旧会话再取消在途调用，否则切换瞬间旧回调会把旧账号数据写回当前态`

### 5.2 语言与格式

1. 注释与 KDoc 统一使用**简体中文**；类名、方法名、参数名、API 路径与系统错误原文保留英文并用反引号或 KDoc 链接 `[Symbol]` 标注。
2. KDoc 内禁止出现 `xxx/*`（会被 Kotlin 词法解析为嵌套块注释导致文件末尾报错）；路径写 `/api/v1/...`。
3. 以下位置**必须**写 KDoc：
   - `core` 与 `provider-sdk-kmp` 中所有跨模块 `public` 接口、契约对象与状态模型字段；
   - 所有 `SettingsStorage` 持久化键与默认值（说明为什么默认开或默认关）；
   - 所有 [FeatureFlag](FEATURE_FLAGS.md) 枚举项的用途、影响范围与关闭回退行为；
   - 平台差异、线程约束、R8/ProGuard/GraalVM 构建期初始化原因。

### 5.3 结构化标注前缀

| 标记 | 语义 | 示例 |
|---|---|---|
| `// ⚠️` | 高危红线 / 静默失效陷阱 | `// ⚠️ Gradle 属性不会自动变成 JVM 系统属性` |
| `// 历史：` | 解释看似反直觉的写法由来，防止后续被「顺手改坏」 | `// 历史：v1.9.0 因默认值像真实版本号导致断链静默` |
| `// TODO(域/人, 版本或日期):` | 必须附责任域与退出条件，禁止裸 `TODO` | `// TODO(flags, 1.21.0): 稳定后移除旧路径` |

## 相关

- [贡献指南](../../CONTRIBUTING.md)
- [Feature Flag 开关规范](FEATURE_FLAGS.md)
- [架构与模块职责](ARCHITECTURE.md)
- [国际化（i18n）](I18N.md)
