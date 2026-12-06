# Feature Flag 开关规范

> 统一特性实验开关、灰度与熔断机制的命名、分级、读取、调试覆写与下线清理规范。
> 事实源：`core/src/commonMain/kotlin/cp/player/core/flags/` 与 `app/src/commonMain/kotlin/cp/player/app/ui/screen/FeatureFlagsSettingsScreen.kt`
> 读者：应用与后端开发者、AI Agent

## 1. 先区分三类「开关」

本仓库只允许三类语义明确的控制机制，严禁混用：

| 类别 | 适用场景 | 事实源 | 生命周期 |
|---|---|---|---|
| **① 构建/渠道环境能力** | 区分构建渠道与运行形态（如排查向设置入口是否展示） | `AppVersion.isDebugBuild` / `AppVersion.isDesktopRunOrDebug` | 永久 |
| **② 用户持久化设置项** | 用户可长期自主配置的偏好（音质、EQ、语言、外观） | 各域 `*Settings.kt` + `SettingsStorage` | 永久（随功能存在） |
| **③ Feature Flag** | 未完全稳定、需分阶段放量、A/B 验证或需可应急关闭的功能开关 | `cp.player.core.flags.FeatureFlag` | **有限周期（有目标摘除版本）** |

> 准则：不要把长期用户设置塞进 `FeatureFlag`；也不要在业务文件里散落 `internal const val XXX_ENABLED` 或直接写死 `if (AppVersion.isDebugBuild)` 来做半成品开关。

## 2. 注册表元数据要求

所有 Feature Flag 必须集中声明在 `cp.player.core.flags.FeatureFlag` 枚举中，每项必须完整填写以下字段：

| 字段 | 规范 | 示例 |
|---|---|---|
| `key` | 全小写蛇形，固定 `ff.<域>.<名称>`；**退役后禁止复用** | `"ff.a2ui.entry"` |
| `stage` | 所处阶段：`DEV_ONLY` / `BETA` / `ROLLOUT` / `RETIRED` | `FlagStage.DEV_ONLY` |
| `owner` | 负责模块或维护者 | `"ui/a2ui"` |
| `expiresInVersion` | 计划摘除开关的目标版本（SemVer） | `"1.21.0"` |
| `mutableAtRuntime` | 是否允许调试面板热切换（涉及初始化/原生库加载的设为 `false`） | `true` |
| `summary` | 开关作用与关闭时的降级行为 | `"控制私人 DJ 台与 AI 设置入口；关闭时物理移除入口"` |

## 3. 四层解析优先级（高 → 低）

`FeatureFlags.isEnabled(flag)` 按以下优先级求值：

1. **构建期硬禁用（Kill Switch / 退役）**：`stage == FlagStage.RETIRED` 一律返回 `false`（或由平台兼容守卫短路）。
2. **本地调试覆写（仅 Debug / 本地运行生效）**：当 `isDebugOrLocalRun == true` 时，读取独立命名空间 `cp_feature_flags_override` 中的用户覆写值；**`stable` 正式发布包完全忽略本地覆写**，防止测试残留配置影响正式用户。
3. **远端/动态配置层（预留）**：后续如需接入在线配置下发，在此层按 `key` 覆写默认策略。
4. **阶段默认策略（`stage` × `releaseChannel`）**：

| `FlagStage` | `stable` 渠道 | 非 `stable`（`debug` / `beta`）或本地运行 |
|---|---|---|
| `DEV_ONLY` | `false` | `true` |
| `BETA` | `false` | `true` |
| `ROLLOUT` | `true` | `true` |
| `RETIRED` | `false` | `false` |

## 4. 消费与实现准则

1. **唯一读取入口**：业务统一调用 `FeatureFlags.isEnabled(FeatureFlag.XXX)` 或响应式的 `FeatureFlags.observe(FeatureFlag.XXX)`（`StateFlow<Boolean>`），禁止绕过 `FeatureFlags` 直接读写 `cp_feature_flags_override`。
2. **单点分支（Fail-Closed）**：分支应尽量收敛在路由入口、页面容器或工厂层，不要将同一个 Flag 散落在十几个子组件里。开关关闭时，关联的后台预取、轮询或界面入口必须**物理不挂载 / 短路**，不能仅在 UI 隐藏按钮而继续发请求。
3. **初始化时机**：宿主入口（桌面 `Main`、Android `MainActivity`、Wasm `Main.wasmJs` 及 `App.kt` 启动初始化阶段）通过 `FeatureFlags.configure(releaseChannel = ..., isLocalRun = ..., overrideStorage = ...)` 注入运行上下文。
4. **调试面板**：在 `SettingsRegistry` 的「其他」分组（`debugOnly = true`）提供「Feature Flags 调试开关」页，展示全部活跃开关的当前生效值、阶段、责任域、过期版本，支持单项覆写与一键恢复默认。

## 5. 生命周期与清理（防僵尸开关）

1. **存活上限**：常规特性 Flag 从引入到彻底移除不应超过 **3 个 minor 版本**；超过 `expiresInVersion` 的开关应在版本收口时清理。
2. **摘除流程**（独立提交 `chore(flags): retire <key>`）：
   - 删除旧路径分支，保留新路径；
   - 移除业务处对 `FeatureFlags.isEnabled(...)` 的判断；
   - 从 `FeatureFlag` 枚举移除该项，并将 `key` 登记到历史退役注释/清单中以防冲突复用。

## 相关

- [代码风格与注释规范](CODING_STYLE.md)
- [贡献指南](../../CONTRIBUTING.md)
- [架构与模块职责](ARCHITECTURE.md)
