# Provider SDK GA 冻结清单

> GA 前必须逐条给出「决定」的清单，以及决定之后不再允许做的事。
> 契约版本 `kmp-sdk-v1` · 更新 2026-12-09 · 事实源 `provider-contract/`、`provider-sdk-kmp/src/`
> 相关：[GUIDE](GUIDE.md) · [MANIFEST](MANIFEST.md) · [NATIVE](NATIVE.md) · [JS](JS.md) · [契约维护](../../../provider-contract/README.md)

## 0. 为什么分三层

同一个契约有三个交付面，**每个面冻结的东西不一样、能承受的破坏强度也不一样**。一刀切会逼出一个过严的规则（把可信编译的 Kotlin 面也锁死）或一个假承诺（对 C ABI 只承诺源码兼容）。

| 层 | 语言 / 载体 | 三方如何交付 | 宿主如何加载 | 冻结强度 | 破坏的代价 |
|---|---|---|---|---|---|
| **L1** | JavaScript，单脚本 | `type: js` + `entryPoint` | QuickJS 沙箱 | **最紧**：无依赖解析，能力面 = 宿主暴露面 | 已装包直接失效 |
| **L2** | Kotlin/JVM（+Android） | `entryPoint` 指向适配器 JAR、`nativeFactoryClass` | 宿主 `ClassLoader` 反射 | **中**：只能加方法/加默认值，不能改已有签名 | 适配器 JAR 启动即 `NoSuchMethodError` |
| **L3** | Rust / C，动态库 | `entryPoint` 指向 DLL / SO / dylib | JNI 符号 或 C ABI 直调 | **中偏紧**：符号名 + 字节布局 + 内存所有权 | 进程级崩溃，栈里看不出归属 |

`provider-sdk-kmp` 的编译目标只有 `android` 与 `jvm("desktop")`（`build.gradle.kts:22`、`:32`），**没有 Kotlin/Native**。L3 的 SDK 由 `provider-contract/rust.mjs` 生成 Rust crate 与 `provider.h`，作者可用 C/C++ 直接实现。

三层共用一个**内核**（§1），内核破坏等于三层同时破坏。

## 1. 共享内核（三层同时生效，GA 后完全冻死）

| 编号 | 冻结面 | 现状 | 证据 |
|---|---|---|---|
| K1 | Wire 字节布局：小端、定长、无字段名、**位置式** | 已冻结 | `NATIVE.md §3.1` |
| K2 | 操作 tag 表：`1` = CAPABILITIES，`2..169` 业务（排除 `6..9`），已用到 `176` | 已冻结；tag 显式分配，插入新操作不漂移 | `schema.mjs:199+` |
| K3 | 能力名集合：`Capability` 56 个核心名 + `ExtendedCapability` 全部 172 个（修订 2 起为全集，含前 56 个） | 已冻结；新增只能追加 | `MusicProvider.kt`、`ExtendedOperations.generated.kt` |
| K4 | 失败词表：8 个 category、11 个 `FailureReason`、6 个 `RecoveryAction` | 已冻结；**唯一真源是 `schema.mjs` 的 `failures`**，生成 `Failures.generated.kt`，字段文档自动附允许值 | `Failures.generated.kt`、`documentation.mjs` |
| K5 | 限额常量：报文 4 MiB、任何 List 500 项、能力 256 项、单账号会话 8 并发、宿主截止 15 秒 | 已冻结 | `Wire.kt:64-65`、`MusicProvider.kt:5`、`JniMusicProvider.kt:220`、`GUIDE.md §7` |
| K6 | 响应封套：`0` 成功 / `1` 旧 `Failure` / `2` `Problem` | 已冻结；新库仅在 `Problem` 至少带一个可选字段时发 `2` | `NATIVE.md §3.2` |
| K7 | `Bytes` 无参哨兵的**逐面编码**：wire = `i32 0`；JS = `{ value: {} }` | 已冻结，但三个面各自不同、无统一说法 | `NATIVE.md §3.3`、`JS.md §1` |

> K1 是全部冻结风险的总开关：它是位置式且**读完必须刚好到末尾**，所以「加一个字段」在字节层就是破坏。细则见 P0-1。

## 2. L1：JavaScript 层（最紧）

载体是单个脚本，没有模块解析、没有 `node_modules`、没有 `require`。作者能用的一切 = 宿主注入的 `context`。

| 编号 | 冻结面 | 现状 |
|---|---|---|
| J1 | `globalThis.provider` 的成员名与函数签名 | 冻结 |
| J2 | 每个操作的 JSON 形状（`values()` / `fromValues()` 路径，按字段名解析） | 冻结；**这是唯一对加字段天然宽容的面** |
| J3 | `context` 成员：`http` / `utf8` / `text` / `read` / `write` / `sha256` / `log` / `hostState` / `reportProblem` / `crypto.{randomBytes,hmacSha256,md5,aesCbcEncrypt,aesCbcDecrypt,rsaSign,rsaVerify}` | 冻结，且是**硬天花板**（P0-3 已补 AES/RSA，P0-8 已补 `log`） |
| J4 | 错误对象字段：`category` + 可选 `reason` / `userMessage` / `upstreamCode` / `retryable` / `retryAfterMs` / `recoveryAction` | 冻结；裸 `throw Object.assign(Error(), {category})` 会静默丢掉后六个字段 |
| J5 | QuickJS 预算：单会话单线程、32 MiB 内存、512 KiB 栈、250 ms 执行预算 | 冻结 |

**L1 的特殊约束**：任何宿主没暴露的算法/协议，作者**不可能**自己补。所以 J3 的集合在 GA 时就是永久上限，补不进去的东西只能等 `kmp-sdk-v2`。

## 3. L2：JVM / JAR 适配器层

这不是纯内部 API —— `nativeFactoryClass` + `NativeProviderFactory` 是三方可安装路径（`MANIFEST.md:38`、`MANIFEST.md:233`）。

| 编号 | 冻结面 | 现状 |
|---|---|---|
| M1 | `NativeProviderFactory.open(context): JniProviderSession`，公开无参构造器 | 冻结 |
| M2 | `JniProviderSession.invoke(operation: Int, request: Any): Any` / `cancel()` / `close()` | 冻结；`request`/返回值是 **SDK DTO 对象**，不是字节 |
| M3 | `operation` 的 int 值 = K2 的 tag 表 | 冻结 |
| M4 | 全部 DTO 的**二进制形状**：data class 构造器签名、属性、`copy`、`componentN` | 冻结（加带默认值的尾参 = 源码兼容、二进制不兼容） |
| M5 | `ProviderContext`（5 个属性）与 `ProviderRuntime` 接口 | 冻结；只能追加带默认实现的方法 |
| M6 | `ProviderException(Failure, Problem?)` | 冻结 |
| M7 | 会话池语义：同一 `ProviderContext` 可开最多 8 个会话，**每个 handle 严格单线程串行** | 冻结；作者实现必须允许多实例 |

**M4 是最容易踩的**：宿主与作者各自编译，`data class` 加一个字段不会让作者代码编译失败，但会让旧 JAR 在 `Class.forName` 之后 `NoSuchMethodError`。必须靠 §6 的字节码基线门禁住。

**结论先行：L2 的 DTO 字段追加也是破坏性变更。** 三层对「加字段」的判定不同，别混用：

| 层 | 加一个带默认值的字段 | 原因 |
|---|---|---|
| L1 JS | 兼容 | 按字段名读 JSON，缺失即默认值 |
| L2 JVM/JAR | **破坏** | 适配器在对象层构造/拷贝 DTO，旧的构造器与 `copy()` 直接消失 |
| L3 Native | **分情况** | 追加在**响应根记录**上兼容（`trailing` 只在根生效）；追加在**列表元素**上（如 `Track`）不兼容，包必须重编 |

所以「wire 能在末尾追加」不等于「契约能在末尾追加」。要在 L2 上加字段，必须进位 `contractRevision` 并要求适配器重编；L3 上加到嵌套记录同理——这条是本清单里最反直觉、也最容易误判的一条。`Track.albumId` 就是实例：它嵌在 `TrackPage.items` 里，因此旧包不会「自动兼容」，只会得到 `Truncated wire value`（严格失败，而不是错位读出垃圾）。

## 4. L3：Native / C ABI 层

| 编号 | 冻结面 | 现状 |
|---|---|---|
| N1 | 5 个导出符号：`cpp_abi_version` / `cpp_create` / `cpp_invoke` / `cpp_cancel` / `cpp_close`，缺一即视为不提供 C ABI | 冻结 |
| N2 | `CPP_LAYER_PROVIDER_ABI_VERSION == 1` | 冻结；语义变更必须进位到 `2` 并双栈 |
| N3 | 句柄语义：`int64` 不透明、`0` 无效、`cpp_cancel` 线程安全立即返回、`cpp_close` 排空后幂等 | 冻结 |
| N4 | 内存所有权：没有任何内存跨 DLL 边界释放；扩容靠返回 `1` + `outLen` 重试 | 冻结 |
| N5 | JNI 符号名：`Java_cp_player_sdk_jni_NativeSession_*` 四个，名字必须精确 | 冻结 |
| N6 | tag `6..9`（http / sha256 / storage）**不派发**给原生包 | 冻结，但造成安全边界缺口（见 P0-2） |

## 5. GA 前必须决断（P0 全部关掉才能发 GA）

每条给：问题 / 证据 / 需要你选的选项 / 通过判据。**P0 是「过期作废」项**——GA 后再做就是破坏性变更。

### 5.0 当前状态（2026-12-09）

| 编号 | 主题 | 状态 | 落点 |
|---|---|---|---|
| P0-1 | 位置式 wire 与加字段 | **已关闭** | 生成器级 `required`/`trailing` 读法；`records-baseline.json` 冻结门；`AccountSession` 特例已删除 |
| P0-2 | Native 无宿主 runtime | **已决策（走 B）** | `NATIVE.md §3.3` 明确不派发；边界写入文档，公开代发留待 v2 |
| P0-3 | L1 crypto 天花板 | **已关闭** | `context.crypto` 增 `aesCbcEncrypt`/`aesCbcDecrypt`/`rsaSign`/`rsaVerify` |
| P0-4 | 失败词表两套 | **已关闭** | 词表进 `schema.mjs`，生成 `Failures.generated.kt`；字段文档自动附允许值 |
| P0-5 | 无契约修订号 | **已关闭** | `manifest.contractRevision` + `PROVIDER_SDK_CONTRACT_REVISION` + `pack.mjs` 镜像校验 |
| P0-6 | 无可承接的发布坐标 | **已配置** | `-PproviderSdkRepositoryUrl` 走真实仓库；npm 包解除 `private` |
| P0-7 | 变更操作无幂等 | **延后（非过期项）** | 需要生成器把 key 串到每个 mutation 调用点；可后加，不影响已装包 |
| P0-8 | 观测只有 WARNING 通道 | **部分关闭** | `context.log` + `console` 已落地（JS 走宿主日志流，桌面 stdout / logcat）；`traceId` 延后 |

延后的两条都是**纯追加**改动，GA 之后仍可安全落地；真正会「过期作废」的只有 P0-1 的字段表与 P0-5 的修订号语义，两者已关闭。

### 5.1 后续优化落地（2026-12-09 第二批）

| 项 | 状态 | 落点 |
|---|---|---|
| 字段变更强制进位修订号 | 完成 | `records-baseline.json` 每字段带 `sinceRevision`；`--write-baseline` 遇新字段未进位即失败（`--pre-ga` 仅冻结前可用） |
| 修订记录与版本口径 | 完成 | [CONTRACT_REVISIONS](CONTRACT_REVISIONS.md)；SDK 版本 `1.0.0`；`GUIDE`/README 改 GA 口径 |
| JVM（JAR 适配器）脚手架 | 完成 | `scripts/new-provider.mjs --kind jvm`，产出 `NativeProviderFactory` + `JniProviderSession`（`runBlocking` 桥接）+ `build.gradle.kts` |
| 可签名封面解析 | 完成 | 新增 `suspend fun resolveCoverUrlAsync`，默认委托同步版，纯追加 |
| 批量并发 | 完成（可选） | 新增 `parallelGetMany(request, concurrency = 4)`；**默认 `getMany` 仍串行**，避免把有状态 Provider 静默改成并发 |
| native 生成器覆盖手写文件 | 完成 | `generate_provider_dispatch.mjs` 改为写 `mod.rs.generated`，不再覆盖含 `cancel_notify` 的 `mod.rs` |
| revision 2（`Track.albumId`、`Problem` 去重、能力合并） | **部分执行（修订 2）** | 已落地：`Track.albumId` + 宿主映射、`ExtendedCapability` 补齐 168 名、默认 `getMany` 改有界并发。**未做**：`Problem` 去重——它要改信封载荷并新增子版本标签，对原生包零功能收益，见 [REVISION_2_PLAN](REVISION_2_PLAN.md) |


### P0-1 · 位置式 wire 与「能否加字段」

- **问题**：`NATIVE.md §3.1` 写「只能在末尾追加」，`NATIVE.md §3.4` 又写「多一字节即 `Trailing wire data`」。两条互斥；代码站在后者（`Wire.kt:61`、`NativeWireCodec.generated.kt:411`）。目前唯一的容忍是**手写特例**：tag `59` 的 `AccountSession` 在 `avatarUrl` 后结束则补 `null`（`NativeWireCodec.generated.kt:416-426`）。
- **后果**：GA 后 **162 个 DTO 的字段集合永久冻结**。身处其中的 `Track` 只有 6 个字段，没有 `albumId`、没有 `providerId`、没有每曲可用音质。
- **选项**：
  - **A（推荐）**：给记录加 `i32` 长度前缀，读取端跳过未知尾部，写入端可选省略尾部 `null`。一次改动，之后加字段双向安全。
  - **B**：保留位置式，把「尾部可选字段 + 宿主容忍读」写进 `NATIVE.md` 成为成文机制，并要求每个新增字段同步补一条兼容读与一个 wire 向量。
  - **C**：只承认 `contract` 主版本升级，等于放弃「不破坏」。
- **附加决定（无论选哪个）**：`Track` / `MediaResource` / `AlbumDetails` 的字段表**现在一次定完**。至少补齐 `Track.albumId`、`Track.providerId`、`Track.availableQualities`。
- **判据**：`Wire.kt` 的 `finish()` 语义与 `NATIVE.md §3.1/§3.4` 一致；新增字段有反向兼容读的单测与向量；`generate.mjs` 能检测「加字段却没加兼容读」。

### P0-2 · Native 包没有宿主 runtime，白名单不生效

- **问题**：`rust.mjs:315-320` 对 tag `6..9` 直接返回 `Unsupported("perform upstream requests in the provider")`。所以 `GUIDE.md §7` 的「HTTP 必须命中 `sdkOrigins` 白名单 / 不注入 Cookie / 4 MiB / 15 秒截止」对原生包**全部不成立**。
- **后果**：安全边界随 `type` 变化，文档却是普适口吻；原生包可以访问任意域名、绕过对账、绕过体积与截止限制。
- **选项**：
  - **A**：native 补宿主代发的 HTTP（C ABI 加回调或返回「需要宿主取数」的间接结果），成本高但边界统一。
  - **B**：明确写「`sdkOrigins` 只对 L1/L2 生效；L3 需商店审核」并把审核判据写进 `MANIFEST.md`。
- **判据**：`GUIDE.md §7`、`NATIVE.md §3.3`、`MANIFEST.md` 三处说法一致，无「普适规则 + 例外不提」的表述。

### P0-3 · L1 的 crypto 天花板

- **问题**：JS 单脚本无依赖解析，`context` 只给 `sha256` / `hmacSha256` / `md5` / `randomBytes`（`JS.md §2`）。L2 作者可加任意 Maven 依赖、L3 作者可加任意 crate，只有 L1 被锁死。
- **后果**：上游一旦改用 AES-CBC / RSA-PKCS1 / XXTEA 签名，JS 包无解，而 JS 是装机量最大的一面。
- **决定**：GA 前把宿主侧 crypto 一次开够（至少 `aesCbc` 加解密、`rsaSign`/`rsaVerify`（PKCS1 v1.5）、`base64Encode/Decode` 含 URL-safe 无填充变体）。
- **判据**：`JS.md §2` 的 crypto 表覆盖上列算法；每项有 QuickJS 内运行的向量测试。

### P0-4 · 失败词表有两套且互相矛盾

- **问题**：修复前 `Problem` 的 KDoc 枚举写的是 `credentialExpired / httpStatus / geoBlocked / signatureFailed / captchaRequired / vipRequired` 与 `none / retry / reauth / checkNetwork / updateProvider / switchQuality / contactSupport`，而真实常量是 `auth.login_required / auth.session_expired / resource.geo_blocked …` 与 `relogin / open_settings / switch_quality / update_provider / retry_later / none`。同时 `Failure.category` 与 `Problem.category` 重复，二者可以不相等。
- **决定**：以常量对象为唯一真源，KDoc 由 `documentation.mjs` 生成；`Problem.category` 要么删除、要么声明「必须等于 `Failure.category` 且由编解码强制」。
- **判据**：`documentation.test.mjs` 能检测「KDoc 里出现词表外的值」；`generate.mjs --check` 不再产出两套枚举名。

### P0-5 · 没有契约修订号，也没有兼容政策

- **问题**：manifest 只有 `contract: "kmp-sdk-v1"`（`MANIFEST.md:36`），没有 revision / minor。语义收紧（如「空队列 ≠ 尚无队列」）无法表达「本包按新语义编译」。
- **决定**：manifest 增加 `contractRevision`（整数，宿主只增不降地接受）；同时补一份兼容政策：什么算 breaking、能力能否退役、tag 能否复用、废弃预告期。
- **判据**：新增字段能被 `pack.mjs` 与 `ModuleManifest` 解析；政策文档进入 `docs/dev/providers/index.md` 的导航。

### P0-6 · 没有可承接承诺的发布坐标

- **问题**：Kotlin 侧 `0.1.0` 只发到 `artifacts/provider-sdk/maven` 文件仓库；JS 包 `@cpplayer/provider-kmp-sdk` 是 `"private": true`（`provider-sdk-kmp/js/package.json`）。三方作者拿不到可依赖坐标。
- **决定**：至少做到语义化版本的预览坐标（Maven + npm）可拉取，且 `contractRevision` 与之联动。
- **判据**：`scripts/verify-provider-sdk.ps1` 能在一个干净目录里只用公开坐标编译出一个最小 JAR / npm 包。

### P0-7 · 变更类操作没有幂等约定

- **问题**：宿主截止 15 秒（`GUIDE.md §7`），`postComment` / `sendMessage` / `addTracksToPlaylist` 超时后重试会重复生效，`MutationResult` 无处放 dedupe 键。
- **决定**：给变更类请求 DTO 增加可选 `idempotencyKey`（尾部可选字段，受 P0-1 的机制约束），并规定宿主在同一 session 内对同一 key 不重放。
- **判据**：至少一条变更操作有「超时后重试不重复」的宿主级测试。

### P0-8 · 可观测性只有一条 WARNING 通道

- **问题**：`ProviderRuntime` 只有 `reportProblem`（WARNING 诊断），没有 `log(level, …)`，也没有把宿主 trace id 透给 Provider 的路径。
- **已做**：`context.log(level, message)` 与注入的 `console` 共用一条通道，写宿主日志流（桌面 stdout、Android logcat），不进诊断页、不缓存；未捕获 JS 错误的 `message` 追加 `stack`（≤4096），否则作者只能拿到一句匿名报错。
- **仍延后**：`context.traceId` 与按 trace 串联诊断页。
- **判据**：诊断页能按 trace id 串起一次宿主请求与 Provider 自报日志。

## 6. 验收门（GA 前每次候选构建都要全绿）

| 门 | 命令 | 判据 |
|---|---|---|
| 契约漂移 | `node provider-contract/generate.mjs --check` | 生成物与 `schema.mjs` / `documentation.mjs` 一致 |
| Rust / 头文件 | `node provider-contract/rust.mjs --check` | DTO、`provider.h`、wire 向量一致 |
| 跨面签名 | `node --test provider-contract/documentation.test.mjs` | 172 个方法 + 178 个 DTO 全覆盖，且 L1/L2/L3 签名一致 |
| JS 类型 | `npm ci --prefix provider-sdk-kmp/js --ignore-scripts; npm run --prefix provider-sdk-kmp/js check:types` | `tsc --strict` 通过 |
| 打包 | `node provider-contract/pack.mjs <音源目录> -o dist/x.zip` | 清单、UTF-8、体积、原生魔数全过 |
| 链路冒烟 | `.\gradlew.bat :core:providerConformance -PproviderPackage=dist/x.zip -PproviderArgs="--json"` | 失败 / 错误 / 跳过全为 0 |
| 独立构建 | `pwsh -File scripts/verify-provider-chain.ps1`（或 `verify-provider-sdk.ps1`） | 在独立构建目录复跑且全绿 |
| **L2 字节码基线** | `pwsh -File scripts/verify-sdk-binary-compat.ps1 -Previous <上一 GA 版 JAR> -Current <本次 JAR>` | 已有类与成员签名零删除，新增放行 |

L2 那条是 M4 的唯一自动化防线：Kotlin 源码层面「加一个带默认值的字段」在字节码里就是构造器换签名，`javap` 比对才拦得住。

## 7. 冻结后不得做的事

| 禁止 | 理由 | 允许的替代 |
|---|---|---|
| 改任一记录的字段顺序 / 类型 | K1 位置式 | 尾部追加（受 P0-1 机制约束） |
| 复用已退役的 operation tag | K2 | 新 tag 追加，编号只增 |
| 删除或重命名能力名 | K3 | 保留常量，实现返回 `Unsupported` 并标记 deprecated |
| 修改 `FailureReason` / `RecoveryAction` 已有常量值 | K4 | 新增常量；旧值保留解析 |
| 收紧任一已公布的限额 | K5 | 放宽可以，收紧要走 `contractRevision` |
| 删改 `JniProviderSession` / `NativeProviderFactory` 已有成员 | M1/M2 | 加带默认实现的方法 |
| 改 `cpp_*` 签名或内存所有权 | N1/N4 | `CPP_LAYER_PROVIDER_ABI_VERSION` 进位并双栈 |
| 在 L1 移除 `context` 成员 | J3 | 只增不减 |

## 8. 决策记录

| 项 | 决定 | 理由 |
|---|---|---|
| P0-1 | **不引入长度前缀**，改为「生成器级容忍窗口 + 冻结基线」 | 字节格式不动 = 不破坏已编译的原生包，也不必改手写 Rust 编解码（本仓库无法本地验证）；旧 Provider → 新宿主由 `trailing` 覆盖，新 Provider → 旧宿主由 `minAppVersion` 闸住 |
| `Track` 字段 | **不追加任何字段**；DTO 形状在 revision 1 内完全冻结 | 追加一个可空字段在 L2 上是破坏性的：`JniProviderSession` 传的是 DTO 对象，旧 JAR 适配器用旧的 6 参构造器或 `copy()` 会直接 `NoSuchMethodError`。wire 层的「尾随可选」只对 L3 字节有效 |
| P0-2 | 走文档边界（B），不补宿主代发 | 宿主代发要给 C ABI 加回调、改句柄语义并重发全部原生包，成本远高于收益；v2 仍可补 |
| P0-3 | 开到 AES-CBC + RSA PKCS#1 v1.5 + SHA-1/MD5 摘要 | 覆盖主流上游签名；ECB 一类不安全模式不提供 |
| P0-5 | 修订号按「字段或语义变化」进位，不按单个字段 | 过细会逼作者频繁改 manifest，过粗则失去意义 |

剩余开放项：P0-7（幂等）与 P0-8（观测）都是纯追加改动，GA 后落地不产生破坏；其余无待决。

