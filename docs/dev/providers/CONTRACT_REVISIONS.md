# 契约修订记录

> `kmp-sdk-v1` 的修订号（`contractRevision`）逐条变更、作者该声明什么、宿主怎么处理。
> 契约主版本 `kmp-sdk-v1` · 事实源 `provider-contract/schema.mjs` 的 `contractRevision`、`provider-contract/records-baseline.json`
> 相关：[GA 冻结清单](GA_FREEZE_CHECKLIST.md) · [MANIFEST](MANIFEST.md) · [契约维护](../../../provider-contract/README.md)

## 1. 三个版本号别混

| 字段 | 含义 | 谁进位 |
|---|---|---|
| `contract` | 契约主版本，只有 `kmp-sdk-v1` 可安装 | 只有换整套协议时 |
| `contractRevision` | 同一主版本内的修订号 | **每次字段/语义变化** |
| `version` / `minAppVersion` | 音源自己的版本与宿主版本门槛 | 作者按需 |

修订号只增不减。宿主接受 `contractRevision <= PROVIDER_SDK_CONTRACT_REVISION` 的包，更高则拒绝并提示升级应用。

## 2. 修订表

| 修订 | 内容 | 作者要做什么 |
|---|---|---|
| **1** | GA 基线（当前累计 176 个业务操作、182 个 DTO）：56 核心 + 116 扩展能力名、8 / 11 / 6 个失败词表项；`records-baseline.json` 的冻结字段集（后续仅追加曲风标签、场景化不感兴趣反馈、播放状态接力、歌单播放量上报、听歌统计与不感兴趣列表） | 无需声明（缺省即 1） |
| **2** | `Track` 追加 `albumId`（可空，宿主映射到 `TrackSummary.albumResourceId`）；默认 `getMany` 改为有界并发（`parallelGetMany`，4 路）；`ExtendedCapability` 补齐为全部 168 个能力名（`Capability` 保留为 56 个核心名的便捷子集） | 声明 `"contractRevision": 2`；若用 `albumId`，同时声明相应 `minAppVersion`。**必须重建 JAR 适配器**：`Track` 构造器是 7 参（旧 6 参由次级构造器保留），但 `copy()` 已变。**原生包也必须重编**：`Track` 嵌在 `TrackPage.items` 等列表里，没有根级容忍窗口，6 字段的旧包会得到 `Truncated wire value`。`get` 覆写必须能承受并发调用 |
| **3** | 新增扩展操作 `dislikeRecommendation`（Tag 177，能力名 `recommendations.dislike`）与 DTO `DislikeFeedbackRequest` / `DislikeFeedbackResult`，支持按场景（`daily` / `personal_fm` / `general`）上报「不感兴趣」并接收上游返回的替代推荐曲目 | 可选声明 `"contractRevision": 3` 与能力 `recommendations.dislike`；未声明时宿主自动回退旧 `dislikeSong`（`library.dislike`），不破坏既有包兼容 |
| **4** | `Track` 追加 `mvId`（可空 `long?`，宿主映射到 `TrackSummary.mvId`，恢复歌曲列表 MV 徽标与「播放 MV」入口） | 声明 `"contractRevision": 4`；返回 `mvId` 的包同时声明相应 `minAppVersion`。**必须重建 JAR 适配器**：`Track` 构造器与 `copy()` 已变。**原生包也必须重编**：`Track` 嵌在 `TrackPage.items` 等列表里，没有根级容忍窗口，7 字段的旧包会得到 `Truncated wire value` |

## 3. 什么时候必须进位

| 变化 | 进位 | 原因 |
|---|---|---|
| 记录追加字段 | **必须** | L2 适配器在对象层构造 DTO，旧 JAR 会 `NoSuchMethodError` |
| 记录改序 / 改类型 / 删字段 | 不允许，直接改主版本 | 位置式布局 |
| 新增业务操作 / 能力名 | 必须 | 旧宿主要知道「这个包可能用到新操作」 |
| 收紧已有校验或语义 | 必须 | 旧实现按旧语义写，静默错比报错更糟 |
| 纯文档措辞、注释、生成器内部重构 | 不用 | 行为不变 |

**L1（JS）与 L3（Native）对「追加带默认值字段」本身是兼容的**（JSON 按名读 / 字节层 `trailing`），但为了让 L2 也能安全加载，追加字段仍算修订号进位。

## 4. 进位流程

1. 改 `provider-contract/schema.mjs` 的 `contractRevision`（+1）。
2. `node provider-contract/generate.mjs --write-baseline`：基线给新字段盖上 `sinceRevision`。冻结后**不要**加 `--pre-ga`。
3. 同上表补一行修订说明。
4. `node provider-contract/generate.mjs --check` + `node provider-contract/rust.mjs --check` + 三份 node 测试全绿。
5. 用 `scripts/verify-sdk-binary-compat.ps1 -Previous <上一 GA JAR> -Current <本次 JAR>` 确认没有意外删除。
6. 同步 `ModuleManifest.kt` 的 `PROVIDER_SDK_CONTRACT_REVISION` 与 `pack.mjs` 的 `CONTRACT_REVISION`（两处是宿主/打包器的镜像常量）。
7. 通知作者：用上新字段的包必须声明 `minAppVersion`，否则旧宿主会以 `Trailing wire data` 拒绝响应。

## 5. 已用修订号的字段

`records-baseline.json` 里每个字段都带 `sinceRevision`。作者想知道「这个字段从哪一版开始有」，查那张表即可；不要凭 `SDK_TYPES.md` 的字段顺序推断。
