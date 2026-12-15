# 客户端完整性校验与自定义更新源

> 适用读者：维护者、分支开发者。相关代码：`app/src/commonMain/kotlin/cp/player/app/update/ClientIntegrity.kt`、`AppUpdateSource.kt`、`app/src/commonMain/kotlin/cp/player/app/version/AppUpstream.kt`。

## 1. 行为总览

| 场景 | 本地 SHA-256 与云端不一致时 | 界面提示 |
|---|---|---|
| 官方稳定版（默认上游） | 立即关闭自动检查更新并持久化锁存，重启/改设置都不能绕过 | 打开「设置 → 关于」弹窗提示「可能下载了不完整版或非官方版」 |
| 用户自定义仓库 | 清单存在且哈希不一致 → 同样关闭自动更新并锁存 | 同上弹窗；清单尚未发布 → 视为未校验，允许自动更新，只显示「非官方版本 · 自定义更新源」小字 |
| 分支开发者改 `AppUpstream` | 清单存在且不一致 → 关闭自动更新，但**不弹窗** | 只显示「非官方版本」小字 |
| 本地 `desktopRun` / debug 渠道 | 不联网校验、不锁存 | 只显示「非官方版本」小字 |

## 2. 云端清单 `app-integrity.json`

位于仓库根目录，通过当前更新源的原始文件地址拉取（GitHub 默认 `raw.githubusercontent.com/<owner>/<repo>/main/app-integrity.json`）：

```json
{
  "schemaVersion": 1,
  "entries": [
    {
      "version": "2.2.0",
      "platform": "windows",
      "channel": "stable",
      "sha256": "<64 位小写 hex>",
      "size": 123456
    }
  ]
}
```

- 匹配键为 `version + platform + channel`（`channel` 缺省表示通配，精确渠道优先）。
- 清单限制 512 KiB / 5000 条；非法哈希、未知平台/渠道、重复匹配键会让整份清单被拒绝。
- 清单已有当前版本的其他平台条目、却缺少当前平台条目时，官方构建按篡改处理。

### 2.1 各平台 `sha256` 的来源

| 平台 | 值 |
|---|---|
| Windows（Velopack 原生镜像） | 打包后的 `CPPlayer.exe` 运行 `--print-client-sha256` 输出（运行时对 exe 所在目录全部文件做整体摘要） |
| Linux / macOS（jpackage JVM） | 应用镜像内 `CPPlayer/bin/CPPlayer --print-client-sha256` 输出（对 `app/` 目录全部文件做整体摘要） |
| Android | 发布 APK 文件本身的 SHA-256（运行时对 `applicationInfo.sourceDir` 计算） |
| Wasm | 不参与校验 |

桌面端可执行文件都支持无界面参数 `--print-client-sha256`（在任何 UI/预热之前计算并退出），
发布后可用它回填清单：

```bash
node scripts/record-client-integrity.mjs --version 2.2.0 --platform windows \
  --sha256 "$(./CPPlayer.exe --print-client-sha256)"
node scripts/record-client-integrity.mjs --version 2.2.0 --platform android \
  --file CPPlayer-2.2.0-android.apk
```

## 3. 用户自定义更新源

「设置 → 关于 → 更新源」可填写仓库链接：

- 支持 `https://github.com/owner/repo`、`owner/repo` 简写，以及 Gitea/Forgejo 风格的 `https://host/owner/repo`（按 `/api/v1` 与 `/raw/branch/main/` 推导端点）。
- 只接受 HTTPS；拒绝 userinfo、query/fragment、localhost、私网 IP、IPv6 字面量与单标签主机名；owner/repo 严格白名单字符。
- 保存后立即启用自动更新、解除旧的完整性锁存，并清空旧仓库的发布缓存（缓存键按仓库隔离）。
- 恢复默认更新源会清掉自定义链接；重新校验通过后才按原偏好决定是否恢复自动更新。

## 4. 分支开发者接口

只改 `AppUpstream.kt` 里的「分支开发者只改这一段」6 个常量即可把更新检查、更新日志、完整性清单全部指向自有上游：

```kotlin
const val OWNER = "my-fork"
const val REPO = "CPPlayer-KMP"
const val WEB_BASE = "https://github.com"
const val API_BASE = "https://api.github.com"
const val RAW_BASE = "https://raw.githubusercontent.com"
const val BRANCH = "main"
```

- `AppUpstream.isOfficialBuild` 变为 false → 界面显示「非官方版本」小字，且不弹篡改警告（不需要为每次 fork 发版维护清单；发布匹配清单时仍会校验通过并解除自动更新锁存）。
- 这些常量是编译期信任锚，运行期自定义仓库无法把它们改回官方身份。

## 5. 对抗与边界

已覆盖：
- 下载截断 / 文件缺失 / 资源或原生库被替换 → 本地目录整体摘要变化；
- 二次打包 APK / 替换 dex → APK 摘要变化；
- 伪造版本号冒充官方版 → 清单无对应版本时仅「未校验」，但清单存在该版本其他平台条目时按篡改处理；
- 断网清除篡改状态 → 锁存持久化，断网时保留上次 MISMATCH 结论并继续弹窗/禁用自动更新；
- 篡改设置文件打开 `auto_update_enabled` → 锁存键优先级更高，仍不允许自动检查；
- 恶意自定义链接（http、凭据、内网地址、路径穿越）→ 保存前拒绝；
- 清单歧义/超大/重复条目 → 整份拒绝。

已知局限：
- 客户端完整性校验是**发现型**防线，无法防御重新编译并移除校验逻辑的攻击者；正式分发仍需依赖代码签名、Release 资产 SHA-256 与 HTTPS 信任链。
- 自定义仓库的 `app-integrity.json` 与更新源同源，仓库所有者可发布任意内容；这是用户显式选择该源的信任后果。
