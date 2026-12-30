# Manifest 与分发

> 安装包结构、`manifest.json` 字段、安装更新事务、商店仓库规范。
> 契约版本 `kmp-sdk-v1` · 更新 2026-12-30 · 事实源 `ModuleManifest`、`ProviderFactory`、`ModuleManager`、`verifyRepositoryPackage`、`PluginReleaseSelector`

独立歌词插件不使用此 schema，见 [歌词源插件](../lyrics/LYRICS_PLUGIN.md)。

## 1. 最小清单

ZIP 根目录必须包含 UTF-8 的 `manifest.json`。

```json
{
  "id": "my-provider",
  "name": "My Provider",
  "version": "1.0.0",
  "type": "js",
  "contract": "kmp-sdk-v1",
  "entryPoint": "index.js",
  "capabilities": ["search", "playback"],
  "sdkOrigins": ["https://api.example.com"],
  "settingsSchema": [
    { "key": "origin", "label": "API origin", "type": "string", "default": "https://api.example.com" }
  ]
}
```

## 2. 生效字段

| 字段 | 语义 |
|---|---|
| `id` | 稳定身份；匹配 `[a-z0-9][a-z0-9._-]{0,127}`，不能含 `..` 或等于 `local` |
| `name` | 显示名称，不是更新或账号迁移的身份键 |
| `version` | 插件版本；仓库更新使用严格 SemVer |
| `type` | `js` / `script`，或原生适配器 `native`；`jni` 仅为历史别名 |
| `contract` | 必须精确为 `kmp-sdk-v1`；缺省、旧契约、未知主版本均拒绝 |
| `contractRevision` | 可选正整数，缺省 = 1；声明本包编译所依据的契约修订号。高于宿主 `PROVIDER_SDK_CONTRACT_REVISION` 时拒绝并提示升级应用 |
| `entryPoint` | 包内相对路径；不能是绝对路径，不能含反斜杠、冒号、空段、`.` 或 `..` 段 |
| `nativeFactoryClass` | 可选自定义 JAR 适配器类；直接安装 DLL / SO / dylib 时不需要 |
| `supportedAbis` | 原生包可选 ABI 列表；声明时必须包含当前平台 ABI |
| `sdkOrigins` | runtime HTTP origin 白名单；省略等于禁止 HTTP，不是任意域名。只对 JS 与 JAR 适配器生效，原生包不受它约束（[NATIVE 第 5 节](NATIVE.md#5-manifest-的-type)） |
| `capabilities` | 安装展示标签，按下节规则映射；不能替代运行期方法能力 |
| `settingsSchema` | 声明式设置；会话拿到已保存值与默认值组成的只读快照 |
| `defaultCountryCode` | 音源固定区号；声明后宿主隐藏区号输入并强制用于手机登录/发码；1..4 位数字，例如网易云 `"86"` |
| `loginMethods` | 可选登录通道声明列表（如 `["qr", "phone", "email", "webview"]`）；宿主自动附带 `cookie` 粘贴登录 |
| `webviewLogin` | 可选声明式 WebView 登录与授权规则（完整字段表与示例见 [2.2 WebView 登录规则](#22-webview-登录规则webviewlogin)）；零改动 `kmp-sdk-v1` wire 协议，含修订 5 新增的 `qrAuthorizeUrlPrefixes` |
| `qualityOptions` | 业务音质 key 与应用档位的映射 |
| `updateUrl` | 可选更新描述地址 |
| `supportUrl` | 可选音源反馈页，仅允许 `https://`；诊断页「打开音源反馈页」使用 |
| `icon` | 可选音源图标；可为包内相对图片路径（如 `"icon.svg"` / `"assets/icon.png"`，支持 `svg` ≤ 256 KiB 及 `png`/`webp`/`jpg`/`jpeg`/`gif`/`bmp` ≤ 2 MiB）或 `https://` URL；空串等价于未声明 |
| `apiVersion` / `minHostApiVersion` | 既有仓库元数据，缺省 1；正整数；`minHostApiVersion` 不能高于当前宿主值 3 |
| `minAppVersion` | 音源可选最低 CPPlayer 版本，严格 SemVer；与宿主 API 版本独立 |

`apiVersion` 数字不决定协议。写成 1 或 3 都不能开启旧加载路径；`contract` 才是版本闸门。

### 2.1 图标设计规范与边界

| 维度 | 规范 / 边界 | 说明 |
|---|---|---|
| 格式 | 推荐 `svg` / `png` / `webp` | 支持 `svg`、`png`、`webp`、`jpg`、`jpeg`、`gif`、`bmp`；SVG 优先用于纯几何品牌标志 |
| 体积上限 | SVG ≤ 256 KiB（推荐 ≤ 32 KiB）；光栅 ≤ 2 MiB（推荐 ≤ 256 KiB） | 打包脚本与仓库校验硬拦截超限文件 |
| 比例与分辨率 | `1:1` 正方形；光栅推荐 `256×256` px（最小 `64×64` px） | 非正方形图片会被居中裁剪；宿主渲染槽位为 `40–56 dp` |
| 安全区与形态 | 主体置于中心 **70%–75%** 区域，四周留 `12%–15%` 边距 | 静止态为圆角方形（25% 圆角）；下载/安装态会缩放到 `62%` 并变为正圆，避免主体被圆角或正圆裁切 |
| 主题对比度 | 适配浅/深色卡片背景 | 透明底图标落在浅/深自适应内衬底色上，避免使用无衬底的纯黑或纯白细线条 |
| SVG 主题取色 | `currentColor` 或 `var(--cp-*)` 自动跟随软件取色；固定色保持不变 | 单色图标写 `fill="currentColor"` / `stroke="currentColor"` 即跟随主题主色（选中态随高亮前景色）；多色自适配可用 `var(--cp-primary)`、`var(--cp-on-primary)`、`var(--cp-primary-container)`、`var(--cp-on-primary-container)`、`var(--cp-secondary)`、`var(--cp-surface)`、`var(--cp-on-surface)`（支持 CSS 回退写法如 `var(--cp-primary, #E60026)`）；写死 `#RRGGBB` 的品牌图标原样保留 |
| 禁止内嵌元素 | 不自绘进度环、版本角标、`NEW` 标签或小字 | 选中态、更新角标与下载进度圆环均由宿主统一绘制 |
| SVG 安全边界 | 严格 UTF-8、必须声明 `viewBox`、纯静态自包含 | 禁止 `<script>`、`<foreignObject>`、`<!DOCTYPE>`/`<!ENTITY>`、内联 `on*=` 事件、`javascript:` 与外链 `http(s)://` 资源 |
| 失败与目录边界 | 目录 `icon` 仅认 `https://`；缺失图标不阻塞播放 | 商店索引因未解包不接受包内相对路径；运行时图标缺失或解码失败静默回退默认图标，不影响安装与播放 |

### 2.2 WebView 登录规则（`webviewLogin`）

`webviewLogin` 允许音源在不改动 `kmp-sdk-v1` wire 协议的前提下，接入宿主受控隔离的 WebView / WebView2 独立可见窗口，并按声明自动读取目标域的 Cookie（含 `HttpOnly`）及可选 `localStorage` / 自定义脚本提取结果。运行时工作流、动态下发与「扫别人授权」见 [WORKFLOWS 第 10 节](WORKFLOWS.md#webview-登录与-cookie--localstorage-采集)。

```json
{
  "webviewLogin": {
    "loginUrl": "https://music.example.com/login",
    "cookieUrls": ["https://music.example.com", "https://api.example.com"],
    "cookieKeys": ["MUSIC_U", "__csrf"],
    "requiredCookieKeys": ["MUSIC_U"],
    "completionUrlPrefixes": ["https://music.example.com/home"],
    "qrAuthorizeUrlPrefixes": ["https://music.example.com/qr/confirm"],
    "localStorageKeys": ["authToken"],
    "cookieScript": "localStorage.getItem('authToken')",
    "mode": "cookie"
  }
}
```

| 字段 | 类型 / 缺省 | 约束与语义 |
|---|---|---|
| `loginUrl` | 必填 `string` | 登录页入口，仅允许 `https://`（不含 `user`/`password`），长度 ≤ 2048 |
| `cookieUrls` | `string[]` / `[]` | 采集 Cookie 与限定 JS 提取 origin 的目标 URL（最多 20 项，仅 `https://`）；留空默认取 `loginUrl` 的 origin |
| `cookieKeys` | `string[]` / `[]` | 仅保留指定键名的 Cookie（最多 64 项，须符合 HTTP header token）；留空保留 `cookieUrls` 下的全部 Cookie |
| `requiredCookieKeys` | `string[]` / `[]` | 自动判定登录完成必须同时存在的非空键名（同时检查 Cookie 与 `localStorage`，最多 64 项） |
| `completionUrlPrefixes` | `string[]` / `[]` | 页面跳转到这些 `https://` 前缀之一时立即触发一次抓取并判定完成（最多 20 项） |
| `qrAuthorizeUrlPrefixes` | `string[]` / `[]` | 修订 5：仅用于「扫别人授权登录」，允许向受控 WebView 注入当前已登录会话 Cookie 的 `https://` 前缀白名单（最多 20 项）；留空默认禁止注入 |
| `localStorageKeys` | `string[]` / `[]` | 宿主生成只读 JS 从目标 origin 的 `window.localStorage` 读取的键名白名单（最多 64 项，单项非空白且 ≤ 256 字符、禁换行） |
| `cookieScript` | `string?` / `null` | 可选音源 JS 凭证提取表达式或函数体（长度 ≤ 8192）；仅在页面当前 origin 命中 `cookieUrls` 时执行，UI 会显式告知用户 |
| `userAgent` | `string?` / `null` | 可选自定义 User-Agent（单行，长度 ≤ 512） |
| `mode` | `string` / `"cookie"` | `"cookie"`（直取）、`"action"`（`webview.url` + `webview.check`）、`"hybrid"`（打开 `webview.url` 并经 `challengeCookie` 回传捕获结果） |

> 声明了 `webviewLogin` 或 `loginMethods` 含 `"webview"` 时，账号页会自动显示「网页登录」通道，且 `ProviderCapability.WEBVIEW_LOGIN` 标签生效。任意 `http://`、`file://`、`javascript:`、`data:` 或超限配置会在 `loadabilityError` 阶段直接拒载。

## 3. 能力与音质

manifest 标签以 `ProviderCapability.sdkLabels` 为准。

| UI 标签 | 映射条件 |
|---|---|
| `search` | 标签本身，或 tracks / playlists / albums / artists 的 search 能力之一 |
| `playback` | 标签本身，或 `tracks.resolve` |
| `drmPlayback` | 标签本身，或同时声明 `tracks.resolveDrm` 与 `tracks.exchangeLicense` |
| `webviewLogin` | 标签本身，或声明 `manifest.webviewLogin`，或 `loginMethods` 含 `"webview"` |
| `lyricsSearch` | 标签本身，或 `lyrics.get` |
| `userPlaylists` | 标签本身，或 `playlists.user` |
| `artistExplorer` | 标签本身，或同时声明 `artists.get`、`artists.tracks`、`artists.albums` |
| `albumExplorer` | 标签本身，或 `albums.get` |
| `socialFeed` | 标签本身，或 `social.events` / `social.userEvents` 任一 |
| `messages` | 标签本身，或 `messages.unread` / `messages.contacts` / `messages.conversations` / `messages.history` 任一 |
| `webviewLogin` | 标签本身，或声明了 `webviewLogin` 规则 / `loginMethods` 含 `"webview"` |

| 规则 | 说明 |
|---|---|
| 运行期权威 | `MusicProvider.capabilities()` / JS `provider.capabilities` |
| UI 门控 | 已安装音源的「消息」「动态」等入口按 manifest 标签显示 / 隐藏；标签漏写时即使运行期能力存在，宿主也会显示「不支持」 |
| 缺方法能力 | 请求明确返回 `Unsupported` |
| 未知标签 | 忽略，不导致解码失败 |
| 旧标签 | `comments`、`qrLogin` 等不能启用对应功能，须改用 SDK 能力名 |

```json
{
  "qualityOptions": [
    { "key": "drm-standard", "label": "AAC (DRM)", "targetQuality": "standard" },
    { "key": "drm-lossless", "label": "ALAC Lossless (DRM)", "targetQuality": "lossless" },
    { "key": "preview", "label": "Preview (clear AAC)", "targetQuality": "standard" }
  ]
}
```

宿主把请求档位映射为业务 key，返回时按实际 `actualQuality` 还原标签。不要在未知情况下把请求档位当作实际音质。

`drmPlayback` 只是安装页/插件页的展示标签，不能替代运行期能力声明；真正的加密播放要求 Provider 同时实现 `resolveDrm` 与 `exchangeLicense`。DRM 档位与实际明文 preview 档位应使用不同的业务 key，避免用户选择「无损」时被静默换成试听。

## 4. 安装与更新纪律

| 规则 | 内容 |
|---|---|
| 入口存在性 | 必须在包内，规范化路径不能越过模块根目录 |
| 大小上限 | 脚本 1 MiB，原生入口 64 MiB |
| 编码 | 严格 UTF-8 |
| 事务 | 手动导入、显式更新、仓库安装共用；结构验证通过后才备份 / 替换旧目录 |
| 身份 | 按精确 ID 更新；目标 ID 不同或已装同名不同 ID 时拒绝，不自动删除或迁移 |
| 中断恢复 | 启动时恢复中断安装的备份；失败包不破坏旧安装 |
| 仓库下载 | 解压前校验可选外部 SHA-256、ID / 版本 / runtime / API / 最低 App 版本与安全归档路径；下载体积和 ZIP 展开体积始终受宿主硬上限约束 |
| 清单自校验 | 不做「清单内自身 ZIP sha256」校验，它不可能自洽 |
| 活跃音源更新 | 可暂存至重启，避免在途调用持有旧描述符；不为 DLL 锁实现换 ID 删除链 |
| 路径接口 | `getModuleDir`、删除、导出也验证 ID，禁止路径穿越 |

### 4.1 更新清单与最低可用版本

`manifest.json` 的 `updateUrl` 指向标准 JSON 更新清单。清单可声明
`minUsableVersion`：**低于该版本的音源已经无法使用**，而不是仍可降级运行。

```json
{
  "version": "1.4.0",
  "downloadUrl": "https://example.com/provider-1.4.0.zip",
  "changelog": "上游接口已升级，旧版解析与登录流程失效",
  "minUsableVersion": "1.2.0",
  "sha256": "…",
  "publishedAt": "2026-11-15T10:00:00Z"
}
```

| 字段 / 规则 | 内容 |
|---|---|
| `minUsableVersion` | 可选 SemVer；等于该版本仍可用，严格低于视为停用。支持 `v1.2.0` 写法；无 `v` 前缀写入清单亦可 |
| 缺省 / 空串 | 未声明停用线；宿主按普通版本更新处理，不弹强提醒 |
| 清单自洽 | `minUsableVersion` 不高于 `version`；下载目标本身也需达到该版本 |
| 版本比较 | 宿主按常规版本规则比较；`1.2` 与 `1.2.0` 等价，预发布后缀按版本规则处理 |
| 非法值 | 非合法 SemVer 按未声明处理 |
| 自定义更新源 | 用户覆盖的更新源同样适用；停用线由该源返回的清单决定 |
| GitHub Releases API | 该 API 无自定义字段；需声明停用线时建议使用标准 JSON 清单 |

命中停用线时（当前安装版本 < `minUsableVersion`），宿主行为：

| 场景 | 行为 |
|---|---|
| 自动 / 手动检查完成 | 进入 `UpdateRequired` 状态并弹出强提醒；需选择「立即更新」或「仍要继续使用」 |
| 音源列表 | 显示「必须更新」角标，点击打开更新详情 |
| 插件中心「更新」页 | 列入更新项并标注最低可用版本说明 |
| 检查结果汇总 | 计入可更新数量 |

强提醒不会自动删除模块、登录态或本地配置，也不会在未确认时下载安装包。声明停用线时，下载目标版本需不低于该版本。

### 4.2 最低 CPPlayer 版本

音源可在 `manifest.json` 与仓库 `index.json` 对应插件条目中声明 `minAppVersion`。
它表示**安装或运行该音源所需的最低 CPPlayer 版本**，不是 SDK 大版本，也不是插件
最低可用版本。仅当音源确实依赖某个 App 版本新增的宿主功能、运行时修复或平台行为时设置。

```json
{
  "id": "my-provider",
  "version": "1.3.0",
  "minAppVersion": "1.10.0"
}
```

| 规则 | 内容 |
|---|---|
| 格式与比较 | 严格 SemVer，按 CPPlayer `versionName` 比较；预发布版本按 SemVer 优先级处理 |
| 缺省 | 旧插件和未声明的音源不增加 App 版本门槛 |
| 范围 | 仅 provider 音源支持；歌词插件不得声明此字段 |
| 与 API 字段关系 | `minHostApiVersion` 表达稳定宿主 API 契约；`minAppVersion` 表达无法由 API 版本覆盖的 App 级依赖。二者不可互相替代 |
| 重复声明 | 包内 `manifest.json` 与仓库条目必须完全一致；不一致的包拒绝安装 |
| 当前 App 较旧 | 插件中心显示所需版本与当前版本并禁用安装/更新；保留已安装文件，不静默卸载。用户需自行更新 App |
| 手动导入 / 启动加载 | 版本门槛同样校验；不满足时拒绝加载并说明最低版本 |
| 旧客户端 | 旧客户端可能忽略未知字段。发布者仍须遵守旧客户端的 API/协议门槛，不能假设此字段会让旧客户端拦截 |

只有确实需要新 App 行为的音源版本才提高 `minAppVersion`。如果新能力是可选的，应做能力检测
或保留旧宿主降级路径，不要仅因使用了较新的 SDK 工具链就提高此门槛。

## 5. 原生 SDK 包

桌面 Windows x64 示例。

```text
my-provider.zip
├── manifest.json
└── my_provider.dll
```

```json
{
  "id": "my-native-provider",
  "name": "My Native Provider",
  "version": "1.0.0",
  "type": "native",
  "contract": "kmp-sdk-v1",
  "entryPoint": "my_provider.dll",
  "supportedAbis": ["x86_64"]
}
```

`entryPoint` 直接指向包内动态库，也可写成 `lib/arm64-v8a/libmy_provider.so`。无需 `nativeFactoryClass` 或附带 JVM JAR。

新发布的原生包应写 `type: "native"`。1.8.7 及更早的宿主只认 `http` / `jni` / `binary`，
且忽略 `contract`：若新包仍写 `jni`，它们会把 SDK 包当成旧 JNI Provider，用旧 JSON 协议
调用 `nativeCallApi`。写 `native` 会让这些宿主在类型阶段明确拒绝。1.8.8 起两种写法都
识别，但索引与包内 manifest 应一致使用 `native`。

| 符号前缀 `Java_cp_player_sdk_jni_NativeSession_` | 参数（省略 `JNIEnv*` 与接收者） | 返回 |
|---|---|---|
| `createNative` | `providerId, accountId, credential, settingsJson`（`jstring`，凭证可空） | 非零 `jlong` 句柄 |
| `invokeNative` | `jlong handle, jint operation, jbyteArray request` | `jbyteArray` |
| `cancelNative` | `jlong handle` | `void`；线程安全、立即返回，不释放句柄 |
| `closeNative` | `jlong handle` | `void`；排空后释放一次 |

请求是 SDK DTO 的 Wire 字节；响应首字节 `0` 成功、`1` 失败接 `Failure`。字节定义、操作码与解码后校验见 [NATIVE](NATIVE.md) —— 只看本节写不出可用库。

| 规则 | 说明 |
|---|---|
| 绑定隔离 | 每包 JNI 绑定独立，不能复用其他音源的句柄或全局账号状态 |
| 加载方式 | 宿主复制独立快照后加载，目录替换不锁已安装文件 |
| 旧会话 | 排空后释放适配器 |
| 权限 | 以应用权限运行，无额外信任名单、签名或授权开关 |
| 发布 | 桌面与 Android 各发对应平台库；仓库 artifact 的 `runtime` 与 `type` 一致 |

JNI 只在 JVM 可用。GraalVM Native Image 构建（Windows 安装包）要求库额外导出 C ABI v1：`cpp_abi_version` / `cpp_create` / `cpp_invoke` / `cpp_cancel` / `cpp_close`。JNI 符号保留，JVM 路径不变；只导出 JNI 的老包在原生构建里会明确报错并提示升级。原因与规范见 [NATIVE](NATIVE.md#4-c-abi-v1)。

需要自定义 JVM 桥接时，可把 `entryPoint` 设为适配器 JAR，并声明 `nativeFactoryClass` 为实现 `cp.player.sdk.jni.NativeProviderFactory` 的类（公开无参构造器），`open(context)` 返回独立的 `JniProviderSession`。桌面用 JVM JAR，Android 用含 `classes.dex` 的 DEX JAR；`System.loadLibrary` 加载的库放 `lib/<ABI>/` 或包根目录。

## 6. 商店仓库分发

新客户端读取 v2 目录；v1 目录继续留在原 URL，只服务已发行客户端。

### 6.1 v2 目录

地址：

```text
https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins-KMP/main/v2/index.json
```

v2 一个仓库可以同时放多个发布者、多个插件、多个版本。目录不手写，由发布脚本从
`manifest.json` 和 release 元数据生成。

```json
{
  "schemaVersion": 2,
  "repository": {
    "id": "io.github.aurora-nasa-1.cp-player",
    "name": "CPPlayer Official Plugins"
  },
  "plugins": [
    {
      "id": "netease-cloudmusic-rs",
      "publisher": "aurora-nasa-1",
      "kind": "provider",
      "name": "NeteaseCloudMusicApi-RS",
      "description": "KMP SDK v1 网易云原生音源。",
      "homepage": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti",
      "releases": [
        {
          "version": "1.3.7",
          "channel": "stable",
          "status": "active",
          "publishedAt": "2026-11-15T10:00:00Z",
          "changelog": "修复每日推荐、私人 FM 与心动模式。",
          "requires": {
            "contract": "kmp-sdk-v1",
            "hostApi": { "min": 1, "max": 3 },
            "apiVersion": 1,
            "app": { "min": "1.9.0", "max": null },
            "features": []
          },
          "artifacts": [
            {
              "target": { "platform": "windows", "arch": "x64" },
              "runtime": "native",
              "nativeExports": ["jni", "c-abi-v1"],
              "priority": 100,
              "url": "https://github.com/.../ncm-api-rs-windows-1.3.7.zip"
            }
          ]
        }
      ],
      "revocation": {
        "below": "1.3.0",
        "reason": "旧版登录协议已失效"
      }
    }
  ]
}
```

| 字段 | 语义 |
|---|---|
| `repository.id` | 稳定仓库身份；URL 可换，ID 不变 |
| `plugins[].publisher` | 稳定发布者命名空间 |
| `plugins[].kind` | `provider` / `lyrics`；未知值跳过该插件 |
| `plugins[].icon` | 可选插件图标 `https://` URL，供发现/更新列表与详情弹窗展示 |
| `plugins[].status` | `active` / `retired`；退役可带 `replacement` |
| `plugins[].revocation.below` | 低于该版本全部视为 `revoked`，覆盖目录里没列出的旧安装 |
| `releases[].version` | 严格 SemVer；歌词同时要求正整数 `versionCode` |
| `releases[].channel` | `stable` / `beta` / `nightly` |
| `releases[].status` | `active` / `deprecated` / `yanked` / `revoked` |
| `releases[].requires.contract` | `kmp-sdk-v1`（音源）或 `lyrico-js-v1`（歌词） |
| `releases[].requires.hostApi` | 宿主 API 区间，`max` 缺省表示不设上限 |
| `releases[].requires.apiVersion` | 旧 manifest 的投影，只用于下载后核对，不参与选版 |
| `releases[].requires.app` | CPPlayer 版本区间；仅音源 |
| `releases[].requires.features` | 宿主特性，如 `drm.widevine`；缺一即不兼容 |
| `artifacts[].target` | `platform` + `arch`，`any` 表示通用 |
| `artifacts[].runtime` | `js` / `script` / `native` / `jni`；歌词 `rhino-js` |
| `artifacts[].nativeExports` | 原生包导出的 ABI：`jni` / `c-abi-v1`，原生包必填 |
| `artifacts[].priority` | 同目标多包时的优先级，高者优先 |
| `artifacts[].sha256` | 可选；官方 HTTPS 源不强制，镜像/离线分发时建议填写 |

`size` 和 `manifestSha256` 不属于 v2 必填字段；下载进度用 `Content-Length`。

平台支持由宿主能力决定，不在目录里写平台布尔值：

| 平台 | arch | runtimes | nativeExports | 可安装 |
|---|---|---|---|---|
| Windows / Linux / macOS | x64 / arm64 | js / script / native | JVM：jni + c-abi-v1；GraalVM 原生镜像：c-abi-v1 | 是 |
| Android | arm64 / armv7 / x64 / x86 | js / script / native | jni | 是 |

选择顺序：

```text
release 状态/通道 → requires（contract/hostApi/app/features）
→ artifact 平台/架构/运行时/nativeExports
→ 目标匹配分 → priority → 版本号
```

`nativeExports` 与宿主集合有交集即可。JNI-only 包在 GraalVM 原生镜像里会在下载前被排除。

发布：

```powershell
pwsh -File scripts/publish-plugin.ps1 -Config <插件目录>/publish.json -Publish
```

`publish.json` 最小示例（路径相对配置文件）：

```json
{
  "plugin": ".",
  "catalog": "E:/project/CPPlayer-Plugins-KMP",
  "publisher": "aurora-nasa-1",
  "repositoryId": "io.github.aurora-nasa-1.cp-player",
  "repositoryName": "CPPlayer Official Plugins",
  "releaseRepo": "Aurora-Nasa-1/kugouMusic-api-cpplayer",
  "tag": "v{version}",
  "artifacts": [
    {
      "platform": "windows",
      "arch": "x64",
      "runtime": "native",
      "path": "dist/kugou-music-rs-windows-x86_64.zip"
    },
    {
      "platform": "android",
      "arch": "arm64",
      "runtime": "native",
      "path": "dist/kugou-music-rs-android.zip"
    }
  ]
}
```

脚本会打包、更新 `v2/index.json` 与 v1 投影、可选创建 GitHub Release 并推送目录。
详细参数见 `node scripts/publish-plugin.mjs --help`。

### 6.2 v1 目录（旧客户端）

> 新客户端的官方源迁移到 `v2/index.json`；本节只描述旧 v1 客户端继续使用原 URL 的规则。

两套仓库物理隔离，保证旧客户端仍能下载 v1/v3 插件，新客户端只拿 `kmp-sdk-v1` 插件。

```text
老版本客户端（已发行，URL 固化）
  └─ https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins/main/index.json
       └─ Legacy v1/v3（runtime: jni / http / binary）

新版本客户端（KMP SDK）
  └─ https://raw.githubusercontent.com/Aurora-Nasa-1/CPPlayer-Plugins-KMP/main/index.json
       └─ kmp-sdk-v1（runtime: js / script / native）
```

客户端无感迁移（`PluginRepositoryService`）：

| 情形 | 行为 |
|---|---|
| 本地保存旧官方源 URL | 自动换成新官方源并持久化回写 |
| 用户自建第三方源 | 不受影响 |
| 新安装用户 | 直接用新仓库默认源 |

仓库组织：`CPPlayer-Plugins-KMP` 只托管 `kmp-sdk-v1` 插件。目录中的 `version`、`apiVersion`、`minHostApiVersion`、`minAppVersion`、`runtime` 必须与包内 `manifest.json` 逐项一致；其中 API 版本缺省按 1 处理，`minAppVersion` 缺省表示无 App 版本门槛。旧仓库 `CPPlayer-Plugins` 保持网易云 1.1.1，不随新版本升级。

```text
CPPlayer-Plugins-KMP/
├── .github/workflows/validate.yml   # 校验目录，push 时核对已发布 ZIP
├── scripts/validate_catalog.py
├── LICENSE
├── index.json                       # 商店目录清单
└── README.md
```

`index.json` 实例（网易云 1.2.2，已验证）：

```json
{
  "schemaVersion": 1,
  "name": "CPPlayer Official Plugins (KMP)",
  "plugins": [
    {
      "id": "netease-cloudmusic-rs",
      "kind": "provider",
      "name": "NeteaseCloudMusicApi-RS",
      "version": "1.2.2",
      "description": "基于 KMP SDK v1 重构的网易云原生音源，支持 176 项业务操作、动态音质与 Native 会话。",
      "author": "Aurora-Nasa-1",
      "homepage": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti",
      "changelog": "v1.2.2: 修复 SDK v1 下每日推荐、私人 FM 与心动模式不可用的问题，补全推荐能力声明并严格限制返回数量。",
      "minAppVersion": "1.9.0",
      "apiVersion": 1,
      "minHostApiVersion": 1,
      "artifacts": [
        {
          "platform": "windows",
          "arch": "x64",
          "runtime": "jni",
          "url": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti/releases/download/v1.2.2/ncm-api-rs-windows-1.2.2.zip",
          "sha256": "9b3c58b9ea15b52a85eb37f3c63043d0f2db2015b4cf4add5a54802a26a9868e",
          "bytes": 9296667
        },
        {
          "platform": "linux",
          "arch": "x64",
          "runtime": "jni",
          "url": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti/releases/download/v1.2.2/ncm-api-rs-linux-1.2.2.zip",
          "sha256": "080595b6cd20654ed3ccd49116421ddf2f7a54ada92b2e568037ca02399ea00c",
          "bytes": 10040572
        },
        {
          "platform": "android",
          "arch": "arm64",
          "runtime": "jni",
          "url": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti/releases/download/v1.2.2/ncm-api-rs-android-1.2.2.zip",
          "sha256": "02663e4700253f956fffa1a8a391c83faff5da29469b0e86126e08ea66215139",
          "bytes": 16771121
        },
        {
          "platform": "android",
          "arch": "armv7",
          "runtime": "jni",
          "url": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti/releases/download/v1.2.2/ncm-api-rs-android-1.2.2.zip",
          "sha256": "02663e4700253f956fffa1a8a391c83faff5da29469b0e86126e08ea66215139",
          "bytes": 16771121
        },
        {
          "platform": "android",
          "arch": "x64",
          "runtime": "jni",
          "url": "https://github.com/Aurora-Nasa-1/3rd-CPPlayer-netcloudMusic-Muti/releases/download/v1.2.2/ncm-api-rs-android-1.2.2.zip",
          "sha256": "02663e4700253f956fffa1a8a391c83faff5da29469b0e86126e08ea66215139",
          "bytes": 16771121
        }
      ]
    }
  ]
}
```

| 字段 | 约束 |
|---|---|
| `runtime` | JS 用 `js` / `script`；原生用 `native`（历史包兼容 `jni`），且与 manifest 的 `type` 一致 |
| `platform` / `arch` | JS 可写 `any`；原生必须写确切平台与架构 |
| `sha256` | 可选 ZIP 摘要；提供时必须为 64 位小写十六进制并与下载包匹配。省略时不做摘要比对 |
| `bytes` | 可选 ZIP 实际字节数，仅作预计大小 / 进度信息；不作为精确下载长度校验或下载上限 |
| `changelog` | 新发布版本必须填写简明用户侧更新说明；旧目录缺省按空说明兼容 |
| `minAppVersion` | provider 可选最低 CPPlayer SemVer；与 ZIP 根 `manifest.json` 一致，缺省不设 App 门槛 |
| `minHostApiVersion` | 与包内 manifest 一致；未声明时填 1，不按宿主上限补成 3 |
| `supportUrl` | provider 可选反馈页；仅允许 `https://`，与 ZIP 根 `manifest.json` 的 `supportUrl` 一致 |
| `icon` | 可选插件图标；仅允许 `https://` URL |

插件 ZIP 结构：

```text
netease-1.0.0.zip
├── manifest.json    # contract: "kmp-sdk-v1"、type、sdkOrigins
└── index.js         # JS 包；原生包此处为 entryPoint 指向的库
```

原生包的库放根目录或 `lib/<abi>/`。

打包脚本（在插件仓库内）：

```javascript
// scripts/pack.mjs
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import archiver from 'archiver';

// 1. 读取 manifest.json，校验 contract === 'kmp-sdk-v1'
// 2. 打包生成 dist/<id>-<version>.zip
// 3. 可选：计算 sha256 与 bytes 并输出到 index.json
// 4. 更新或输出 index.json 条目（每次发布填写 changelog；核对 minAppVersion）
```

仓库校验应验证 `minAppVersion` 格式及其与包内 manifest 的一致性。旧条目允许缺少
`sha256`、`bytes`、`changelog` 和 `minAppVersion`。客户端无论这些元数据是否提供，均会限制
下载最大体积、校验 ZIP 路径/展开大小，并核对插件身份、版本、runtime 与 API；这些检查不是可选项。

## 7. 不再生效的旧字段与类型

| 项 | 现状 |
|---|---|
| HTTP / Binary / JNI / FFM 旧包 | 不再安装 |
| 旧脚本协议 | 不再加载 |
| `apiMap`、`loginMethods`、`targetAppPackage` | 可能仍能解码，但不恢复旧服务、登录流程或按 ABI 猜入口 |
| 换 `contract` 值的旧包 | 拒绝；必须迁移方法与数据类型 |
| 已有用户包文件 | 不自动删除；退役包给出可解释的拒绝原因 |

## 相关

- 契约与边界：[GUIDE](GUIDE.md)
- 原生库符号与字节格式：[NATIVE](NATIVE.md)
- 最短路：[QUICKSTART](QUICKSTART.md)
