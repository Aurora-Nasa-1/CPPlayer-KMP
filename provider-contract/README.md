# 契约维护

> 跨语言契约与其参考文档的生成源头。适用读者：改 SDK 的人。
> Provider 作者入口见 [GUIDE](../docs/dev/providers/GUIDE.md)。

## 1. 文件职责

| 文件 | 责任 |
|---|---|
| `schema.mjs` | 契约版本、记录字段顺序、默认值、操作 tag、分组、能力名（含 DRM tag 168/169） |
| `documentation.mjs` | 每个业务操作、每条记录、公共字段含义与逐记录覆盖 |
| `generate.mjs` | Kotlin / TS 声明、编解码、派发、宿主与统一层转发、夹具、参考页 |
| `rust.mjs` | Rust DTO / 编解码 / 派发 / `provider.h` / 跨语言 Wire 向量 |
| `pack.mjs` | 零依赖 Provider ZIP 打包器；镜像宿主安装期校验 |
| `../scripts/new-provider.mjs` | 按所选 operation 生成 JS / Rust 最小 Provider |
| `documentation.test.mjs` | 跨语言签名与文档覆盖、宿主选择器一致性、文档链接 |
| `pack.test.mjs` | 打包器的清单、UTF-8、原生魔数、路径与确定性测试 |

## 2. 改动流程

```powershell
node provider-contract/generate.mjs
node provider-contract/generate.mjs --check
node provider-contract/rust.mjs --check
node --test provider-contract/documentation.test.mjs provider-sdk-kmp/js/test.mjs
node --test provider-contract/pack.test.mjs scripts/new-provider.test.mjs scripts/publish-plugin.test.mjs
npm ci --prefix provider-sdk-kmp/js --ignore-scripts
npm run --prefix provider-sdk-kmp/js check:types
```

| 命令 | 判据 |
|---|---|
| `generate.mjs` | 重写全部生成物 |
| `--check` | 文档元数据缺失 / 过期或生成物漂移即失败 |
| `rust.mjs --check` | Rust DTO、`provider.h`、Wire 向量或 Kotlin 向量测试漂移即失败 |
| `documentation.test.mjs` | 全部 168 个业务方法与 162 个 DTO 都有文档 |

生成器维护 `MusicProvider.kt` / `CatalogProvider.kt` 的方法 KDoc，但保留手写的实现与默认方法体。运行期与生命周期声明仍是手写。

## 3. 兼容规则

| 规则 | 内容 |
|---|---|
| 既有布局 | 不改字段顺序、类型与操作 tag；记录的二进制序列化是位置式 |
| 新增方法 | 必须保留 `Unsupported` 默认实现 |
| 新增字段 | 只能追加到记录末尾，且必须带默认值；`records-baseline.json` 在生成期强制这条规则 |
| 改线格式 | 需要显式的兼容 / 版本决策，并进位 `contractRevision` |
| 描述边界 | 描述 Provider 责任与宿主校验要分开写 |

### 3.1 冻结基线与尾部可选

`provider-contract/records-baseline.json` 是 GA 冻结快照（`generate.mjs --write-baseline` 只在冻结时执行一次，此后直到下一个契约主版本都不再更新）。每次生成都会校验：既有记录不得删除、既有字段不得改序或改类型、追加字段必须带默认值。违反直接失败。

读端由生成器按「容忍窗口」生成：一条记录从末尾往前连续带默认值的字段可以用 `trailing(...)` 读，遇到第一个必填字段即封顶，之后一律 `required { }`。因此旧 Provider 发来的短消息能被新宿主正常解码，而截断到必填字段处仍然报 `Truncated wire value`。

`AccountSession.accountType` 与 `AccountSession.expiresAtEpochMs` 是这条机制的首个实例：TS / JS / Kotlin / Rust 按 6 字段契约编解码，宿主 `NativeWireCodec` 也走同一套 `trailing` 读法，不再有单独的手写兼容分支。用上新字段的包必须声明相应的 `minAppVersion`，因为旧宿主的 `finish()` 会把多余字节判为 `Trailing wire data`。

DRM 的 `DrmDescriptor` 只承载信令（key system、scheme、init data、key URI、可选 license URL），不承载 content key 或 license。`resolveDrm`（168）与 `exchangeLicense`（169）的字段顺序、Wire 向量与 Rust/Kotlin 编解码必须同步生成；challenge / license 字节不得进入夹具日志或文档示例。

`AuthActionRequest.countryCode` 在 Kotlin / TS DTO 中存在，但不追加到 Native v1 的位置式请求字节里：native 编解码器把显式值镜像进既有的 auth-only `extraJson` 字段，缺省时该字段不变，Provider 保持原有默认（含适用时的 `86`）。

`AccountSession.accountType` 与 `AccountSession.expiresAtEpochMs` 就是 §3.1 机制的首个实例，行为与其它记录完全一致，不再单独描述。

## 4. 生成产物

| 产物 | 位置 |
|---|---|
| 操作参考 | [docs/dev/providers/SDK_OPERATIONS.md](../docs/dev/providers/SDK_OPERATIONS.md) |
| 字段参考 | [docs/dev/providers/SDK_TYPES.md](../docs/dev/providers/SDK_TYPES.md) |
| 分域实现 | [docs/dev/providers/WORKFLOWS.md](../docs/dev/providers/WORKFLOWS.md) |
| Rust SDK | `provider-sdk-kmp/rust/`（`src/models.rs`、`src/operations.rs`、`src/vectors.rs`、`provider.h`） |
| Wire 向量 | `provider-contract/vectors/wire-vectors.json` |

新约束要先对照 `ProviderHost` / `ExtendedOperationValidation` 与 runtime 实现，确认真的被强制，再写成文档。

声明改动后要跑仓库要求的桌面编译。两个 PowerShell 验证脚本仅 Windows 可用（调用 `gradlew.bat`），它们包含文档测试并保留 JUnit XML；文档测试不替代上游 / Provider 集成测试。

## 相关

- 构建与验证：[BUILD](../docs/dev/BUILD.md)
- Provider 契约：[GUIDE](../docs/dev/providers/GUIDE.md)
- SDK 源码说明：[provider-sdk-kmp/README](../provider-sdk-kmp/README.md)
