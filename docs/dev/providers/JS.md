# JavaScript / TypeScript Provider

> 与 Kotlin 的差异：入口全局、受控 `context`、单脚本打包。适用读者：JS / TS 作者。
> 契约版本 `kmp-sdk-v1` · 更新 2026-11-21 · 事实源 `provider-sdk-kmp/js/`

当前入口是 `globalThis.provider`，不是旧 `CPPlayer` 全局、默认导出探测或 Standard JS v1。

## 1. 业务面

```javascript
globalThis.provider = {
  capabilities: ["tracks.get", "tracks.resolve"],
  async get(request, context) {
    return { id: request.id, title: "Track", artists: [], durationMs: 9500 };
  },
  async resolve(request, context) {
    return {
      url: "https://audio.example.com/track.wav",
      actualQuality: "lossless",
      headers: [{ name: "X-Stream-Token", value: "stream-scoped-token" }],
      format: "WAV"
    };
  }
};
```

上例只说明数据形状，不是可用的外部音乐服务。可运行版本见 [`examples/js/index.js`](../../../provider-sdk-kmp/examples/js/index.js) 与 [QUICKSTART](QUICKSTART.md)。

| 方法 | 输入 | 输出 |
|---|---|---|
| `search(request, context)` | `{keyword, limit, offset}` | `{items: Track[], total?, hasMore?}` |
| `get(request, context)` | `{id}` | `Track` |
| `getMany(request, context)` | `{ids: string[]}` | `{items: [{id, track?, failure?}]}` |
| `resolve(request, context)` | `{id, quality}` | `MediaResource` |

| 规则 | 说明 |
|---|---|
| `getMany` | 可省略，宿主适配器会调 `get`；只有真批量接口才声明 `tracks.getMany` |
| 序列化 | 结果直接跨 QuickJS 传对象 / 数组，不需要 stringify / parse |
| 上游 JSON | 可以自己解析；这不等于恢复旧宿主 JSON 协议 |
| 跨桥二进制 | `Int8Array` 或 `Uint8Array`，不用普通数组、路径或 base64 |
| 无参操作 | `Bytes` 请求到达时是 `{ value: {} }`；不要判断 `request.value.byteLength` |

### 1.1 两份能力列表

`provider.capabilities` 是运行期开关；`manifest.json` 的 `capabilities` 是**安装页标签**，它不启用任何请求，但会门控 UI 入口——标签漏写时，即使运行期能力存在，宿主也会把「消息」「动态」「歌词搜索」等入口显示成不支持。详见 [MANIFEST 第 3 节](MANIFEST.md#3-能力与音质)。

| 情况 | 结果 |
|---|---|
| 只在 `provider.capabilities` 声明 | 请求可用，但对应 UI 入口可能不显示 |
| 只在 manifest 标签声明 | 请求被拒（运行期没有该方法） |
| 两边都写 | 正常 |

## 2. 上下文

每个方法收到只读 `context`：`providerId`、`accountId`、`settings`、`credential`。

```javascript
const response = await context.http({
  url: context.settings.origin + "/catalog.json",
  method: "GET",
  headers: [{ name: "Authorization", value: "Bearer " + context.credential }]
});
if (response.status !== 200) {
  throw Object.assign(Error("Catalog request failed"), { category: "Network" });
}
const catalog = JSON.parse(context.text(response.body));
```

| 成员 | 语义 |
|---|---|
| `http(req)` | 返回 `{status, headers, body}`；`body` 是字节数组，不是浏览器 Response |
| `utf8(text)` / `text(bytes)` | UTF-8 转换，解码严格校验 |
| `read(key)` / `write(key, bytesOrNull)` | 当前会话临时存储，隔离且有界 |
| `log(level, message)` | 写一行宿主日志（`debug` / `info` / `warn` / `error`，≤4096 字符） |
| `hostState` | 实时宿主提示；每次访问重新读取，不要在实例上缓存 |
| `reportProblem(issue)` | 非致命诊断，进诊断页；不改变本次结果 |

### 2.1 调试与日志

引擎里**没有** `console` 之外的调试设施，也没有断点和文件系统。宿主注入 `console`，`console.log/info/warn/error/debug` 与 `context.log` 等价，都写进宿主日志流：

| 端 | 日志落到哪里 |
|---|---|
| 桌面 | 标准输出；用 `pwsh -File scripts/launch-desktop-last-build.ps1 -Console` 启动才能看到 |
| Android | logcat（`System.out`），`adb logcat | grep provider:` |

```javascript
console.log("search", request.keyword, { limit: request.limit });
context.log("warn", "lossless unavailable, serving 128k");
```

| 规则 | 说明 |
|---|---|
| 参数 | 字符串原样，对象走 `JSON.stringify`，单参最长 512 字符，整行 ≤4096 |
| 凭证 | 日志不会脱敏，不要把 `context.credential` 写进去 |
| 抛错 | 未捕获错误的 `message` 会带上 `stack`（总长 ≤4096），所以报错能看到脚本行号 |
| 生产 | 日志不进诊断页；要留证据用 `reportProblem` |

不装 App 就能跑：`node provider-sdk-kmp/js/dev.mjs <音源目录>` 用 Node 跑同一份脚本，mock 出 `context`，并把下面这张限额表原样执行（详见 [QUICKSTART 2.2](QUICKSTART.md#22-本地跑一遍不装-app)）。

### 2.2 宿主强制限额

这些值不是建议，超了就是失败；报错文本与下面的条目一一对应。

| 限制 | 值 | 越界表现 |
|---|---|---|
| 单次结果结构 | 20000 个节点、深度 16、单对象 500 键 | `InvalidResponse: Result structure limit` |
| 单次结果字符串总量 | 4 MiB（按 UTF-8 三倍估算） | `InvalidResponse: Result string limit` |
| HTTP 响应体 | 4 MiB | `Runtime: HTTP body limit` |
| HTTP 请求超时 | 10 秒（连接 5 秒） | 上游超时错误 |
| 宿主请求截止 | 15 秒 | `Timeout` |
| 单会话并发 | 8 个 SDK 调用 | 排队 |
| 执行预算 | 每次调用 250 ms JS 执行时间 | `Timeout: JS execution budget exceeded` |
| 存储 | 单键 ≤1 MiB、总计 ≤1 MiB、键 ≤256 字符 | 抛错 |
| 入口脚本 | ≤1 MiB，UTF-8 严格校验 | 安装/打包拒绝 |

两条实践推论：

- **大目录要分页取**。一次 `JSON.parse` 一个几万条的列表，很容易同时撞上 250 ms 预算和 20000 节点上限；按 `limit`/`offset` 取、或只映射列表页需要的字段。
- **JS 的批量是串行的**。`getMany` 的默认实现会并发调 `get`，但 JS 侧每次调用都过同一个引擎与互斥锁，实际顺序执行；50 个 ID × 每请求 300 ms 就接近 15 秒截止。真批量接口优先声明 `tracks.getMany`。

### 2.3 宿主透明缓存

对经 `context.http` 发出的可缓存 `GET`，宿主会自动做条件请求与合并，作者不需要写缓存代码，但要理解它的表现：

| 行为 | 细节 |
|---|---|
| 内存缓存 | 每账号会话最多 24 条，键包含 URL 与 `Authorization` / `Cookie` 摘要 |
| 磁盘缓存 | 桌面端最多 256 条 / 32 MB；带凭证头的响应不落盘 |
| 条件请求 | 持有 `ETag` / `Last-Modified` 时自动带 `If-None-Match` / `If-Modified-Since` |
| 合并 | 同一键的并发请求只发一次 |
| 离线 | 离线模式直接返回缓存条目 |
| 有效期 | 取 `Cache-Control: max-age`，上限 1 小时；没有该头时不按时间命中，但带 `ETag` / `Last-Modified` 仍会存下来做条件请求 |

"改了上游但界面没变"先怀疑这层缓存：请求头加 `Cache-Control: no-cache` 可绕过，或换一个 URL 参数。细节见 [OPTIONAL_CACHE_AND_IMAGES](OPTIONAL_CACHE_AND_IMAGES.md)。

### 密码学与 Base64URL {#crypto}

| 成员 | 语义 |
|---|---|
| `sha256(bytes)` | 返回 32 字节的 SHA-256 摘要，输入最多 4 MiB |
| `crypto.randomBytes(length)` | 使用宿主的安全随机源，长度为 0 至 65,536 的整数 |
| `crypto.hmacSha256(key, message)` | 返回 32 字节的消息认证码，密钥 1 至 4,096 字节，消息最多 4 MiB |
| `crypto.md5(bytes)` | 返回 16 字节的 MD5 摘要，输入最多 4 MiB。仅用于兼容上游旧协议 |
| `crypto.aesCbcEncrypt(key, iv, data)` | AES-CBC + PKCS#7 填充；key 为 16 / 24 / 32 字节，iv 恰好 16 字节，data 最多 4 MiB |
| `crypto.aesCbcDecrypt(key, iv, data)` | 同上，解密并去除填充；填充不合法时抛错 |
| `crypto.rsaSign(key, data, digest)` | PKCS#1 v1.5 签名；key 为 PKCS#8 私钥（最多 64 KiB），digest 取 `SHA-256` / `SHA-1` / `MD5` |
| `crypto.rsaVerify(key, data, signature, digest)` | 用 X.509 公钥验签，返回布尔；签名不匹配返回 `false`，不抛错 |

密码学方法返回 Promise。二进制参数与结果均使用 `Int8Array` 或 `Uint8Array`。签名的字符串编码按上游协议选择。下面以无填充 Base64URL 为例：

```javascript
import { encodeBase64Url } from "@cpplayer/provider-kmp-sdk";

// 在 Provider 方法中使用 context，signingKeyBytes 为上游协议定义的密钥字节。
const nonce = encodeBase64Url(await context.crypto.randomBytes(32));
const tag = await context.crypto.hmacSha256(signingKeyBytes, context.utf8(nonce));
const signature = encodeBase64Url(tag);
```

`encodeBase64Url` 和 `decodeBase64Url` 随 SDK 打包进音源脚本。解码返回 `Uint8Array`，遇到填充或非规范编码会抛出 `TypeError`。需要兼容旧宿主的脚本可先检查 `context.crypto` 是否可用。

### 登录与凭证

按统一的 [登录与账号](WORKFLOWS.md#10-登录与账号) 契约实现。创建实例时读取 `context.credential`；由 `getCurrentAccount` 确认登录状态和 Provider 内部用户 ID。`getUserPlaylists(request)` 的 `request.id` 是被查询用户的 Provider 内部 ID，应按该 ID 查询。

| 不存在 | 说明 |
|---|---|
| 全局 `fetch` | 用 `context.http` |
| 旧 `env.settings` | 用 `context.settings` |
| 宿主文件系统 / 数据库 | 只有会话临时存储 |
| 自动凭证 | HTTP 不自动带凭证、不自动跟随重定向 |
| 自动 Cookie 泛发 | 需要认证时按服务显式设置 Header，不能把 API Cookie 发到媒体域名 |

## 3. 类型与打包

| 资源 | 位置 |
|---|---|
| 手写声明 | [`js/index.d.mts`](../../../provider-sdk-kmp/js/index.d.mts) |
| 生成声明 | [`js/types.generated.ts`](../../../provider-sdk-kmp/js/types.generated.ts) |
| 作者侧 helper | [`js/index.mjs`](../../../provider-sdk-kmp/js/index.mjs) 导出 `defineProvider` |
| 编译期示例 | [`js/contract.test.mts`](../../../provider-sdk-kmp/js/contract.test.mts) |

所有业务方法与 DTO 字段都有生成注释。`KnownCapability` 提供已知能力名补全，未知字符串仍可用于向前兼容。`defineProvider` 只做作者侧「声明的已知能力有对应函数」检查；宿主仍独立校验输入、输出会话。

| 打包规则 | 内容 |
|---|---|
| 单脚本 | 运行时只加载 manifest 指向的单个脚本，不扫描 `libs`、不猜入口 |
| 入口大小 | ≤ 1 MiB |
| 编码 | 脚本、标识符、元数据均 UTF-8 |
| 依赖 | 先 bundle 作者侧 import；不把 Node 或 `node_modules` 打进包；运行时无 Node 模块加载器 |
| 安装包内容 | 入口脚本与元数据，不带平台 DLL |
| `close` | 运行时不调用 JS `provider.close`；引擎与存储由宿主释放 |

字段级规则（optional / null、空数组默认值、safe integer）见 [SDK_TYPES](SDK_TYPES.md)。

## 4. 错误与安全

推荐从 SDK 入口导入并抛出结构化失败：

```js
import { fail, FailureReason, RecoveryAction } from "@cpplayer/provider-kmp-sdk";

fail("RateLimit", "Too many requests", {
  reason: FailureReason.RATE_LIMITED,
  userMessage: "请求过于频繁，请稍后再试",
  upstreamCode: "429",
  retryable: true,
  retryAfterMs: 5000,
  recoveryAction: RecoveryAction.RETRY_LATER,
});
```

也可以 `throw new ProviderError(message, options)`；直接 `throw new Error(...)` 仍兼容，但只有 `category`/`message`，宿主按 `Runtime` 处理。类别与 Kotlin 相同：`Unsupported`、`NotFound`、`Authentication`、`Network`、`RateLimit`、`Timeout`、`InvalidResponse`、`Runtime`。

| 字段 | 约束 | 语义 |
|---|---|---|
| `category` | ≤128，必须是上表 8 类之一 | 失败大类；未知值规范化为 `Runtime` |
| `message` | ≤4096 | 面向排查的简述 |
| `reason` | ≤128，见 `FailureReason` | 细分原因（未登录 / 会员不足 / 地区受限等） |
| `userMessage` | ≤512 | 面向终端用户的提示 |
| `upstreamCode` | ≤64 | 上游 HTTP/业务码 |
| `retryable` | bool | 是否可安全重试；写操作超时应为 `false`/省略 |
| `retryAfterMs` | 0..86_400_000 | 限流退避建议 |
| `recoveryAction` | ≤128，见 `RecoveryAction` | 宿主引导动作 |

非致命问题用 `context.reportProblem(issue)` 上报（只写、不改变本次结果）：

```js
context.reportProblem?.({
  id: "quality-downgraded",
  severity: "warning",
  category: "Network",
  reason: FailureReason.RATE_LIMITED,
  message: "Lossless stream unavailable; served 128k",
  affectedCapabilities: ["tracks.resolve"],
});
```

| 规则 | 内容 |
|---|---|
| 批量结果 | 每个结果对应原输入同位置；失败不能靠删掉该位置表示 |
| 凭证 | 不进错误文本 |
| 业务失败 | 不伪装成空列表成功 |
| 引擎 | QuickJS 线程、超时、并发、释放由宿主会话负责；不需要自己实现进程管理、HTTP 桥或重试瀑布 |

作者侧验证：

```powershell
npm ci --prefix provider-sdk-kmp/js --ignore-scripts
npm run --prefix provider-sdk-kmp/js check:types
node --test provider-sdk-kmp/js/test.mjs provider-contract/documentation.test.mjs
```

这是本仓库的验证路径，版本由 `package-lock.json` 固定。独立 TS 项目可直接用自己的 `tsc` 与包导出的类型。

## 相关

- 契约与宿主边界：[GUIDE](GUIDE.md)
- 分域做法：[WORKFLOWS](WORKFLOWS.md)
- 字段参考：[SDK_TYPES](SDK_TYPES.md)
