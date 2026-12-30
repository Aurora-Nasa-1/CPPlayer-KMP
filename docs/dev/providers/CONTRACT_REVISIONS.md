# 契约修订记录

> 契约主版本 `kmp-sdk-v1` · 当前修订 `contractRevision = 5`
> 事实源：`provider-contract/schema.mjs`、`provider-contract/records-baseline.json`
> 相关：[兼容性与冻结规则](GA_FREEZE_CHECKLIST.md) · [MANIFEST](MANIFEST.md) · [契约维护](../../../provider-contract/README.md)

## 1. 版本号分工

| 字段 | 含义 | 何时进位 |
|---|---|---|
| `contract` | 契约主版本（目前仅 `kmp-sdk-v1`） | 更换整套协议时 |
| `contractRevision` | 主版本内的修订号 | 每次字段或语义变化 |
| `version` / `minAppVersion` | 音源自身版本与最低宿主版本 | 作者按需 |

修订号只增不减。宿主接受 `contractRevision <= PROVIDER_SDK_CONTRACT_REVISION` 的包，更高则拒绝并提示升级应用。

## 2. 修订表

| 修订 | 内容 | 作者操作 |
|---|---|---|
| **1** | GA 基线（截至 tag `176`，182 个 DTO 冻结基线与失败词表） | 无需声明（缺省即 1） |
| **2** | `Track` 追加 `albumId`（可空，映射到 `TrackSummary.albumResourceId`）；默认 `getMany` 改为 4 路并发（`parallelGetMany`）；`ExtendedCapability` 补齐为全集 | 声明 `"contractRevision": 2` 并重建 JAR / 原生包；`get` 需支持并发调用 |
| **3** | 新增 `dislikeRecommendation`（tag 177，`recommendations.dislike`）与 `DislikeFeedbackRequest` / `DislikeFeedbackResult` | 可选声明 `"contractRevision": 3`；未声明时宿主回退 `dislikeSong` |
| **4** | `Track` 追加 `mvId`（可空 `long?`，映射到 `TrackSummary.mvId`） | 声明 `"contractRevision": 4` 并重建 JAR / 原生包（嵌套在 `TrackPage.items` 内，旧原生包会报 `Truncated wire value`） |
| **5** | `AuthAction` 新增 `qr.scan` / `qr.confirm` / `qr.cancel`（复用既有 `AuthActionRequest` / `AuthActionResult` 线布局），支持软件内「扫别人二维码并授权登录 / 进入网页等待」；`ProviderWebViewLoginRule` 新增可选 `qrAuthorizeUrlPrefixes` 声明受信任的 Cookie 注入确认页前缀 | 无需改 DTO 布局；如需支持扫别人授权登录，声明 `"contractRevision": 5` 并按需实现 `qr.scan` / `qr.confirm` / `qr.cancel` 或配置 `webviewLogin.qrAuthorizeUrlPrefixes` |

当前 `schema.mjs` 共定义 181 个操作（含 176 个业务操作与 5 个协议/运行时操作 `capabilities`、`http`、`sha256`、`storageGet`、`storageSet`）以及 182 个 DTO。

## 3. 进位条件

| 变化 | 是否进位 | 说明 |
|---|---|---|
| 记录追加字段 | **必须** | L2 对象层构造器与 `copy()` 签名变化；L3 嵌套记录也会失配 |
| 记录改序 / 改类型 / 删字段 | 禁止 | 位置式布局，须升主版本 |
| 新增业务操作 / 能力名 | 必须 | 让旧宿主识别新能力依赖 |
| 收紧已有校验或语义 | 必须 | 避免旧包静默出错 |
| 纯文档或生成器内部重构 | 不需要 | 行为不变 |

## 4. 进位流程

1. 将 `provider-contract/schema.mjs` 的 `contractRevision` 加 1。
2. 运行 `node provider-contract/generate.mjs --write-baseline` 写入新字段 `sinceRevision`（不要加 `--pre-ga`）。
3. 在上表追加修订说明。
4. 运行校验：`node provider-contract/generate.mjs --check`、`node provider-contract/rust.mjs --check` 与文档测试。
5. 运行 `scripts/verify-sdk-binary-compat.ps1 -Previous <上一版 JAR> -Current <本次 JAR>` 确认无意外删除。
6. 同步 `ModuleManifest.kt` 的 `PROVIDER_SDK_CONTRACT_REVISION` 与 `provider-contract/pack.mjs` 的 `CONTRACT_REVISION`。
7. 提示作者：使用新字段的包需声明对应 `minAppVersion`。

每个字段的引入修订号以 `provider-contract/records-baseline.json` 中的 `sinceRevision` 为准。
