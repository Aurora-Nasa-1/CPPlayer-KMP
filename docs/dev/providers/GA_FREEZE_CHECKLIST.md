# 兼容性与冻结规则

> 契约主版本 `kmp-sdk-v1` · 当前修订 `contractRevision = 4`
> 事实源：`provider-contract/schema.mjs`、`provider-contract/records-baseline.json`
> 相关：[CONTRACT_REVISIONS](CONTRACT_REVISIONS.md) · [GUIDE](GUIDE.md) · [MANIFEST](MANIFEST.md) · [NATIVE](NATIVE.md) · [JS](JS.md)

## 1. 三层交付面

同一份契约有三个交付面，破坏边界不同：

| 层 | 载体 | 加载方式 | 对「末尾追加带默认值字段」的兼容性 |
|---|---|---|---|
| **L1** JS | 单脚本（`type: js`） | QuickJS 沙箱 | **兼容**：按字段名读 JSON，缺失取默认值 |
| **L2** JVM | 适配器 JAR（`nativeFactoryClass`） | `ClassLoader` 反射 | **破坏**：`data class` 构造器 / `copy()` 签名变更，旧 JAR 报 `NoSuchMethodError` |
| **L3** Native | 动态库（DLL / SO / dylib） | JNI 或 C ABI 直调 | **分情况**：根记录末尾有 `trailing` 窗口；嵌套在列表元素内的记录（如 `Track`）不兼容，需重编 |

`provider-sdk-kmp` 只编译 `android` 与 `jvm("desktop")` 目标，无 Kotlin/Native 目标。L3 由 `provider-contract/rust.mjs` 生成 Rust crate 与 `provider.h`。

## 2. 共享内核（主版本内冻结）

| 面 | 当前基线 |
|---|---|
| Wire 字节布局 | 小端、定长、无字段名、位置式（`NATIVE.md`） |
| 操作 tag 表 | `1` = CAPABILITIES，`6..9` 运行时操作，`2..181` 业务操作（176 项），tag 只增不复用 |
| 能力名集合 | `Capability`（56 核心）+ `ExtendedCapability`（全集），只增不删 |
| 失败词表 | 8 个 category、11 个 `FailureReason`、6 个 `RecoveryAction`，真源在 `schema.mjs` |
| 限额常量 | 报文 4 MiB、List 500 项、能力 256 项、单账号会话 8 并发、宿主截止 15 秒 |
| 响应封套 | `0` 成功 / `1` 旧 `Failure` / `2` `Problem` |

## 3. 各层冻结面

- **L1（JS）**：`globalThis.provider` 签名、各操作 JSON 字段、`context` 成员（`http` / `utf8` / `text` / `read` / `write` / `sha256` / `log` / `hostState` / `reportProblem` / `crypto.*`）、QuickJS 预算（32 MiB 内存、512 KiB 栈、250 ms 单次执行）。
- **L2（JVM）**：`NativeProviderFactory.open(context)`、`JniProviderSession`（`invoke` / `cancel` / `close`）、所有 DTO 二进制形状、`ProviderContext` 与 `ProviderRuntime`（只追加带默认实现的方法）、`ProviderException`。
- **L3（Native）**：5 个 C ABI 符号（`cpp_abi_version` / `cpp_create` / `cpp_invoke` / `cpp_cancel` / `cpp_close`）、`CPP_LAYER_PROVIDER_ABI_VERSION == 1`、句柄与内存所有权语义、4 个 `Java_cp_player_sdk_jni_NativeSession_*` JNI 符号。

### 3.1 安全边界差异

tag `6..9`（`http` / `sha256` / `storageGet` / `storageSet`）不派发给 L3 原生包。因此 `GUIDE.md` 中的 `sdkOrigins` 白名单、不自动注入 Cookie、4 MiB 与 15 秒截止仅由宿主对 **L1 / L2** 强制；L3 原生包自行管理 HTTP 客户端，依赖商店审核与代码审查。

## 4. 变更禁止项

| 禁止 | 允许的替代 |
|---|---|
| 改任一记录的字段顺序或类型 | 末尾追加带默认值的字段，并进位 `contractRevision` |
| 复用已退役的 operation tag | 追加新 tag |
| 删除或重命名能力名 / 失败词表常量 | 保留常量并标注 deprecated，返回 `Unsupported` |
| 删改 `JniProviderSession` / `NativeProviderFactory` 成员 | 添加带默认实现的方法 |
| 改 `cpp_*` 签名或跨 DLL 释放内存 | 进位 `CPP_LAYER_PROVIDER_ABI_VERSION` 并保留双栈 |
| 移除 L1 `context` 成员 | 只增不减 |

## 5. 发布前验收门

```powershell
node provider-contract/generate.mjs --check
node provider-contract/rust.mjs --check
node --test provider-contract/documentation.test.mjs
npm ci --prefix provider-sdk-kmp/js --ignore-scripts
npm run --prefix provider-sdk-kmp/js check:types
pwsh -File scripts/verify-sdk-binary-compat.ps1 -Previous <上一版 JAR> -Current <本次 JAR>
```

打包与链路冒烟见 [QUICKSTART](QUICKSTART.md#6-验证)。
