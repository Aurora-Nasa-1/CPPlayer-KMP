# revision 2 迁移计划（未执行）

> 需要一次性打破已装包的改动，集中在一个修订号里做完，而不是零散地分几次打。
> 当前修订号仍是 **1**，本文只是待批计划；执行前必须满足 §3 的四个前置条件。
> 相关：[契约修订记录](CONTRACT_REVISIONS.md) · [GA 冻结清单](GA_FREEZE_CHECKLIST.md)

## 1. 为什么单独攒一个窗口

revision 1 内不许动 DTO 形状（`records-baseline.json` 会拦）。下面三项都属于「必须动形状」，分散做会让每个作者被连续打断三次；攒成一次，作者只重建一次包。

| 编号 | 内容 | 破坏面 | 迁移工作量 |
|---|---|---|---|
| R2-1 | `Track.albumId`（可空） | L2 适配器构造器/`copy` 全变 | 作者重建 JAR |
| R2-2 | `Problem` 去掉重复的 `category`/`message` | L2 + L3 位置式布局全变 | 作者重建 + 原生包重发 |
| R2-3 | `Capability` 与 `ExtendedCapability` 合并成一个生成对象 | 源码层（import） | 改 import，不改行为 |

## 2. 每一项的做法

### R2-1 `Track.albumId`

- 追加到 `Track` 末尾，`string?`，默认 null。
- 同时给 `Track` 的构造器加 `@JvmOverloads`，让旧的 6 参调用仍能解析（`copy` 无法兼容，作者若用了 `copy` 必须重编）。
- 宿主侧接上：`UnifiedMusicSource` 把 SDK `Track.albumId` 映射进播放态的专辑入口，否则这个字段是死的。

### R2-2 `Problem` 去重

- 目标形状：`Problem(reason, userMessage, upstreamCode, retryable, retryAfterMs, recoveryAction)`，`category`/`message` 只留在 `Failure`。
- 信封 tag `2` 的载荷同步缩短；宿主需**同时**接受旧 8 字段与新 6 字段（按 tag 后的长度判断，或给信封加一个子版本字节）。
- 这是唯一需要宿主写双读分支的一项，也是最容易做错的一项：先写兼容读，再改生成器。

### R2-3 能力对象合并

- 生成的单个 `Capability` 含全部 168 个名字；旧 `ExtendedCapability` 保留为 `@Deprecated` 别名对象，指向同一批常量。
- 不改任何字符串值，不改 wire。

## 3. 执行前置条件（缺一不可）

1. `scripts/verify-sdk-binary-compat.ps1` 有上一版 GA JAR 做基线，且当前差集已清零。
2. 三个官方/参考 Provider（含 `reference/netease-module-rust`）都在新修订上重建成功并通过 conformance。
3. `CONTRACT_REVISIONS.md` 的修订表与 `records-baseline.json` 的 `sinceRevision` 同步更新。
4. 发布说明里明确写「本版要求重建所有 Provider 包；旧包继续可用但不会获得新字段」。

## 4. 不建议做的事

- **不要**为了「让旧包也能用新字段」而在同一个记录里塞 `legacy`/`v2` 双份字段：位置式布局会让读取端必须知道对方版本，复杂度远超收益。
- **不要**在没有双读分支的情况下直接改信封 `2` 的载荷。
- **不要**把 R2-3 和能力名删除混在一起：名字一旦发布就不能删，只能标注 deprecated。
