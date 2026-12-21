# Provider 开发

> 契约版本 `kmp-sdk-v1` · 修订 `contractRevision = 4` · 事实源 `provider-sdk-kmp/`、`provider-contract/schema.mjs`

CPPlayer 不内置在线曲库，所有在线内容由 Provider 提供。Provider 实现强类型业务方法，宿主负责会话隔离、取消、超时与能力校验。

## 1. 调用链路

```text
页面 / 播控 / 下载 / 集成
  └─ Repository / UnifiedMusicSource
      └─ ProviderHost（账号会话、取消、超时、校验）
          └─ SDK MusicProvider
              └─ Kotlin / JavaScript / JNI·C ABI 适配器
                  └─ 音源上游服务
```

| 层 | 负责 | 不负责 |
|---|---|---|
| Provider | 实现业务方法、解析上游、返回 DTO | 端口分配、本地服务、宿主 JSON 封套、账号存储 |
| 宿主 | 会话隔离、取消、超时、能力校验、安装事务 | 代替 Provider 校验上游状态 |
| 统一层 | 本地数据优先、按账号会话路由 | 跨音源兜底、按标题猜音源 |

## 2. 阅读路径

| 目标 | 顺序 |
|---|---|
| 第一次写 Provider | [QUICKSTART](QUICKSTART.md) → [GUIDE](GUIDE.md) → [MANIFEST](MANIFEST.md) |
| 写 JS / TS | [QUICKSTART](QUICKSTART.md) → [JS](JS.md) → [WORKFLOWS](WORKFLOWS.md) |
| 本地不装 App 调试 | [QUICKSTART 2.2 本地跑一遍](QUICKSTART.md#22-本地跑一遍不装-app) |
| 写原生库 | [QUICKSTART](QUICKSTART.md) → [NATIVE](NATIVE.md) → [MANIFEST](MANIFEST.md) |
| 查方法签名与字段 | [SDK_OPERATIONS](SDK_OPERATIONS.md)、[SDK_TYPES](SDK_TYPES.md) |
| 可选省流、缓存与多档封面 | [OPTIONAL_CACHE_AND_IMAGES](OPTIONAL_CACHE_AND_IMAGES.md) |
| DRM 真机验收 | [DRM_VERIFICATION](DRM_VERIFICATION.md) |
| 兼容边界与修订号 | [GA_FREEZE_CHECKLIST](GA_FREEZE_CHECKLIST.md) · [CONTRACT_REVISIONS](CONTRACT_REVISIONS.md) |
| 改 SDK / 契约生成器 | [provider-contract/README](../../../provider-contract/README.md) |

## 3. 文档清单

| 文档 | 内容 |
|---|---|
| [QUICKSTART](QUICKSTART.md) | 跑通示例、脚手架、本地调试、打包与一致性检查 |
| [GUIDE](GUIDE.md) | 方法清单、数据纪律、会话生命周期、宿主边界、迁移 |
| [MANIFEST](MANIFEST.md) | `manifest.json` 字段、安装更新事务、原生包布局、商店分发 |
| [JS](JS.md) | `globalThis.provider`、`context` 能力、TS 类型与打包 |
| [NATIVE](NATIVE.md) | JNI 符号、Wire 字节格式、C ABI |
| [WORKFLOWS](WORKFLOWS.md) | 搜索、播放、评论、一起听、MV/DJ、上传、登录 |
| [OPTIONAL_CACHE_AND_IMAGES](OPTIONAL_CACHE_AND_IMAGES.md) | 宿主运行态同步、`imageResize` 声明、透明缓存机制 |
| [DRM_VERIFICATION](DRM_VERIFICATION.md) | Widevine / FairPlay 解密链路验收与平台差异 |
| [SDK_OPERATIONS](SDK_OPERATIONS.md) | 176 个业务操作的 tag、能力名、请求/响应 |
| [SDK_TYPES](SDK_TYPES.md) | 182 个 DTO 的字段、类型、默认值 |
| [GA_FREEZE_CHECKLIST](GA_FREEZE_CHECKLIST.md) | 三层兼容边界、冻结面、变更禁令与验收门 |
| [CONTRACT_REVISIONS](CONTRACT_REVISIONS.md) | `contractRevision` 修订记录与进位流程 |

`SDK_OPERATIONS.md` 与 `SDK_TYPES.md` 由 `provider-contract/generate.mjs` 生成，修改请改源头 `schema.mjs` / `documentation.mjs` 后重新生成。

## 4. 独立体系

| 体系 | 文档 | 说明 |
|---|---|---|
| 歌词源插件（Lyrico 兼容） | [LYRICS_PLUGIN](../lyrics/LYRICS_PLUGIN.md) | 独立 manifest 与 JS API，与 Provider 无关 |
| 对外集成 API v1 | [INTEGRATION_API](../INTEGRATION_API.md) | 第三方控制播放器的 HTTP 契约，与 Provider 无关 |

## 相关

- 架构与源集：[ARCHITECTURE](../ARCHITECTURE.md)
- 缓存与图片管线：[IMAGE_AND_CACHE_PIPELINE](../IMAGE_AND_CACHE_PIPELINE.md)
- 契约生成与校验：[provider-contract/README](../../../provider-contract/README.md)
- SDK 源码说明：[provider-sdk-kmp/README](../../../provider-sdk-kmp/README.md)
