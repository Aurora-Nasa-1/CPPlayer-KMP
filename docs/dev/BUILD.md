# 构建与验证

> 环境、常用任务、验证判据、并行会话隔离。适用读者：贡献者、维护者。

## 1. 环境

| 依赖 | 版本 / 说明 |
|---|---|
| JDK（Windows 主构建与打包） | **25.0.5**（`E:\java`，由 `C:\Users\VOS-User\.gradle\gradle.properties` 的 `org.gradle.java.home` 固定）；打包内置运行时为 **JBR 21**（`.jbr/windows-x64`） |
| JDK（Linux 发行版内置运行时） | **Semeru OpenJ9 25**（`.openj9/linux-x64`，由 CI 下载并校验，或 `-Pcp.openj9Download=true` 本地下载）。与编译用的 Zulu 25 / Windows 的 JBR 21 是三件不同的事；gitignored，不进版本库 |
| JDK（WSL2 正式编译与 Linux 构建） | **25.0.5**（`/usr/lib/jvm/java-25-openjdk`，含 `jlink` / `jpackage`），由 `~/.gradle/gradle.properties` 固定 |
| WSL2（正式编译、测试与 Linux 打包环境） | CachyOS + 内核 `7.3.6-locietta-WSL2-xanmod1`；工程镜像 `/home/vos/workspace/CPPlayer-KMP`，默认 `jemalloc` 分配器，见 §7 |
| Android SDK | API 35+（Windows 侧由 `local.properties` 指向 `E:/project/Android/Sdk`；WSL2 暂未配置） |
| Node.js | 22+（Windows 本机 v24+），仅契约生成与 JS 测试需要 |
| PowerShell | **7+**（本机 `pwsh` 7.7+），统一使用 `pwsh` 跑脚本与命令，不用旧版 `powershell.exe` |
| Rust | 仅重建 FlickEngine 原生库时需要，见 [FLICK_ENGINE](FLICK_ENGINE.md) |

## 2. 常用任务

桌面端代码与 JVM 单测全部可在 **WSL2**（`pwsh -File scripts/wsl-gradle.ps1 ...`）完成，编译通过后自动将字节码与资源镜像回 Windows；Windows 侧**无需启动 Gradle 或 Kotlin 编译器**，可直接用快捷方式秒开运行：

| 任务 | 命令 |
|---|---|
| 编译前后端 + 桌面资源（WSL2 推荐） | `pwsh -File scripts/wsl-gradle.ps1`（默认 `:app:compileKotlinDesktop :app:desktopProcessResources :core:compileKotlinDesktop`） |
| 秒开最新 WSL2 编译结果（Windows） | 双击桌面快捷方式 `CPPlayer (最新编译)` 或 `pwsh -File scripts/launch-desktop-last-build.ps1`（软件 stdout/stderr 默认实时回显在窗口并写入 `logs/desktop-last-build.log`；`-Console` 走 java.exe 原生控制台，`-NoLog` 完全静默） |
| 单元测试（WSL2 推荐） | `pwsh -File scripts/wsl-gradle.ps1 :core:desktopTest --tests "..."` |
| 切换 pure glibc 单次验证（WSL2） | `pwsh -File scripts/wsl-gradle.ps1 -Glibc :core:compileKotlinDesktop` |
| Linux 安装包（WSL2） | `pwsh -File scripts/wsl-gradle.ps1 :app:packageLinuxTarGz` |
| 编译前后端（Windows 本地备用） | `.\gradlew.bat :app:compileKotlinDesktop :core:compileKotlinDesktop` |
| 桌面运行（Windows Gradle） | `.\gradlew.bat :app:run` |
| 编译后端（Android，Windows） | `.\gradlew.bat :core:compileAndroidMain` |
| 编译 Web / wasm（WSL2 或 Windows 均可） | `pwsh -File scripts/wsl-gradle.ps1 :core:compileKotlinWasmJs :app:compileKotlinWasmJs`；产物由 `:app:wasmJsBrowserDevelopmentRun` 起本地页面 |
| 单元测试（Windows 原生） | `.\gradlew.bat :core:desktopTest`、`:app:desktopTest`（涉 Windows DLL / 桌面 UI 时用） |
| 定向链路回归（Windows） | `pwsh -File scripts/verify-provider-chain.ps1` |
| 契约生成 / 一致性 | `node provider-contract/generate.mjs` / `node provider-contract/generate.mjs --check` |
| Windows 安装包 | `.\gradlew.bat :app:packageWindowsVelopack` |
| Android 包（Windows） | `.\gradlew.bat :app-android:assembleDebug` |

任务名注意：是 `:core:compileKotlinDesktop`（不是 `compileDesktopKotlin`）、`:core:compileAndroidMain`（不是 `compileKotlinAndroid`，后者不存在）。根项目名是 `CPPlayer`，不是目录名。向 `pwsh -File` 传含 `.` 的 `-P...` 参数时须加引号（如 `'-Pcp.verifyFlag=ok'`），防止 PowerShell 按 `.` 拆词。

## 3. 验证判据

| 项 | 判据 |
|---|---|
| 编译 | `:app:compileKotlinDesktop` 与 `:core:compileKotlinDesktop` 均通过 |
| 测试 | 只认 `**/test-results/**/TEST-*.xml`；`skipped="0"` 才算跑过 |
| 跳过 | 端到端测试用 `assumeTrue` 跳过时同样 BUILD SUCCESSFUL |
| 版式 | 编译与单测量不到宽度与对齐，必须离屏渲染出图核对 |
| 模块结论 | 「某模块编译不过」要落到具体文件与行号，不从日志尾部猜 |

`commonMain` 是整个源集一起编译：一个文件坏了，源集内所有文件一起报错。看第一个报错的文件，不要「谁报错谁错」。

不要用 `| head` 截断 Gradle 输出判断测试结果。定向回归不等于全仓测试通过；契约测试不等于上游联调。

## 4. 并行会话隔离

本仓库常有多个会话同时改同一工作区，Gradle 锁会被抢占。

| 问题 | 做法 |
|---|---|
| `.gradle/<version>/fileHashes/fileHashes.lock` 被占用 | 加 `--project-cache-dir=<会话专属>` |
| 仅换 project-cache 不够 | 再用 **Groovy** init script 把 `layout.buildDirectory` 换到 `build-verify-<后缀>/<module>` |
| init script 语言 | 必须 Groovy；`.kts` 里 `allprojects { p -> … }` 会挑错重载 |
| 共享 verify 目录 | 本身也会被占；每个会话用自己的后缀 |
| 排除在途破损测试 | 必须写在 `afterEvaluate` / `projectsEvaluated`；挂 `plugins.withId(...multiplatform)` 时源集还没创建，静默不生效 |
| init script 求值阶段 | `gradle.rootProject` 不可用，用 `allprojects { p -> p.rootProject }` |
| 用完清理 | 删掉 `build-verify*/`、`.gradle-verify*/`、init script；留着会永久跳过被 exclude 的测试 |

## 5. 构建竞态

使用 `scripts/launch-desktop-last-build.ps1`（或桌面快捷方式）时，脚本会自动将字节码与原生库快照复制到 `%TEMP%` 后再拉起 JVM，不会触发构建竞态。仅当手动运行 `.\gradlew.bat :app:desktopRun` 时，不要同时对 `app` / `core` 跑标准编译：

| 项 | 内容 |
|---|---|
| 原因 | `desktopRun` 直接把 `app/build/classes/kotlin/desktop/main`、`core/build/classes/...` 挂在运行时 classpath |
| 后果 | 编译重写这些目录；运行中的 JVM 懒加载尚未用到的类时报 `NoClassDefFoundError`，Compose 崩，窗口 dispose 再连锁报 `layout state is not idle` |
| 判据 | 类在源码与产物里都在 + 崩溃栈行号超出当前源文件行数 + 类文件时间戳吻合 ⇒ 构建竞态，重启应用；不要改代码。verify 构建重定向了 buildDirectory，不受影响 |

不要 `rm -rf` 构建目录：会撞安全删除闸（>50 文件被拦），命令静默失败。强制重编译用 `./gradlew <task> --rerun`。

## 6. 网络与代理

| 现象 | 处理 |
|---|---|
| 本地探针 502 | 沙箱设了 `http_proxy=127.0.0.1:64222`，原生 HTTP（rodio / reqwest）也走它；用 `env -u http_proxy -u https_proxy …`；`scripts/wsl-gradle.ps1` 已自动清理代理 |
| 测试 JVM 访问本地服务失败 | 设 `no_proxy=127.0.0.1,localhost`（`scripts/wsl-gradle.ps1` 已自动注入） |
| 后台 HTTP server 一启动就消失 | server 与客户端放进同一条命令，父 shell 退出会带走子进程 |

## 7. Vibe-AI 测试 / 编译 / 运行全流程（WSL2 + Windows 双端分工）

> **双端协作分工**：
> - **Windows（`E:\project\CPPlayer-KMP`）**：桌面端最终运行、Windows 安装包（Velopack）、Android 构建与 Windows 原生测试环境；
> - **WSL2（`cachyos`，`/home/vos/workspace/CPPlayer-KMP`）**：桌面代码编译、JVM 单测与 Linux 打包主力环境，**无需在 Windows 启动 Gradle 或 Kotlin 编译器即可驱动桌面运行**；两边均可独立由 AI/开发者编辑，切换工作端前使用 `scripts/wsl-sync.ps1`（Windows）或 `scripts/wsl-sync.sh`（WSL2）做双向同步。

### 完整端到端流程（3 步闭环）

1. **步骤一：Windows 侧修改代码 / 资源 / 依赖**
   - 正常在 `E:\project\CPPlayer-KMP` 编辑源码、资源或 `libs.versions.toml`；所有脚本命令统一使用 `pwsh`。
2. **步骤二：WSL2 编译 & 单测 + 自动回传桌面产物**
   - 执行 `pwsh -File scripts/wsl-gradle.ps1 ...`（兼容别名 `scripts/test-wsl.ps1`）：
     ```powershell
     # 默认编译前后端与桌面资源，成功后自动同步回 Windows：
     pwsh -File scripts/wsl-gradle.ps1

     # 单测（自动校验 TEST-*.xml 中 failures=0, errors=0, skipped=0）：
     pwsh -File scripts/wsl-gradle.ps1 :core:desktopTest --tests "cp.player.core.cache.*"

     # Linux 发行包：
     pwsh -File scripts/wsl-gradle.ps1 :app:packageLinuxTarGz --no-configuration-cache

     # 常用控制开关：
     pwsh -File scripts/wsl-gradle.ps1 -SyncOnly
     pwsh -File scripts/wsl-gradle.ps1 -SkipSync :core:desktopTest --tests "..."
     pwsh -File scripts/wsl-gradle.ps1 -Glibc -StopDaemon :core:compileKotlinDesktop
     pwsh -File scripts/wsl-gradle.ps1 -NoPullArtifacts :app:compileKotlinDesktop :core:compileKotlinDesktop

     # 双向同步（Windows 侧 / WSL2 侧）：
     pwsh -File scripts/wsl-sync.ps1 status   # 查看双端差异与同步基线
     pwsh -File scripts/wsl-sync.ps1 auto     # 自动判别单向新改动并同步（冲突时中止）
     pwsh -File scripts/wsl-sync.ps1 pull     # 把 WSL2 的提交/改动/.workbuddy/AGENTS.md 拉回 Windows
     pwsh -File scripts/wsl-sync.ps1 migrate  # 全量迁移（含分支/tag/stash/native 源码/reference）
     # 在 WSL2 内执行：bash scripts/wsl-sync.sh status | auto | push | pull
     ```
   - `scripts/wsl-gradle.ps1` 内部完成的 5 件事：
     1. **零 9P 单向推送**：不读 `/mnt/e`。若 `HEAD` 领先则通过 `stdin` 传增量 `git bundle`；再通过 `stdin` 传 PAX `tar` 流同步所有已跟踪脏文件与 `-uall` 未跟踪文件（`sha256sum` 比对内容保增量 `mtime`，清理 WSL2 侧过期脏/未跟踪文件，不碰 `build/`、`.gradle/`、`.kotlin/`）。
     2. **分配器与 daemon 一致性保障**：默认注入 **`jemalloc`**（`LD_PRELOAD=/usr/lib/libjemalloc.so.2`、`MALLOC_CONF="background_thread:true,dirty_decay_ms:1000,muzzy_decay_ms:1000,metadata_thp:disabled,retain:true"`、`MALLOC_ARENA_MAX=2`）；传 **`-Glibc`** 可切换回纯 `glibc + MALLOC_ARENA_MAX=2`。运行前检查现有 `GradleDaemon` / `KotlinCompileDaemon` 的 `/proc/<pid>/maps`，若与当前分配器模式不一致会自动停止旧 daemon，避免静默复用。
     3. **防断线与代理隔离**：在原生 XFS 上用 `setsid` 启动 `./gradlew --console=plain` 并流式回传日志（超过 45 秒静默打印心跳），清理代理并注入 `no_proxy=127.0.0.1,localhost`。
     4. **日志与 XML 校验**：日志归档于 `artifacts/wsl-gradle/<tag>/gradle.log`；测试任务通过 `stdout` 拉回 `TEST-*.xml` 并严格检查 `failures == 0 && errors == 0 && skipped == 0`。
     5. **桌面产物回传 Windows（零 Windows Gradle）**：桌面编译任务通过后，自动把 WSL2 侧 `app/build/classes/kotlin/desktop/main`、`app/build/processedResources/desktop/main`（按 manifest sha256 去重，未变化不重传）、`core` / `provider-sdk-kmp` 的 `classes` / `processedResources` / `libs/*.jar`，以及由 WSL2 `app/build/desktop-runtime-classpath.txt` 映射为 Windows 路径的 `desktop-runtime-classpath.txt` 镜像回 Windows（若 WSL2 新增了 Windows `.gradle` 缓存尚未下载的第三方 JAR，自动补拉进 `app/build/wsl-deps/`）。注意：`desktopRuntimeClasspath` 使用全平台 `skiko-awt-runtime-all` 及双平台通知库，WSL2 产出的字节码与资源可直接在 Windows JVM 上运行；回传时本地 `app/native/*.dll` 保持不动。
3. **步骤三：Windows 零 Gradle 秒开运行**
   - 直接双击桌面快捷方式 `CPPlayer (最新编译)`（指向 `pwsh.exe`），或运行：
     ```powershell
     # 默认：javaw 无控制台跑 GUI，但脚本接管 stdout/stderr —— 软件日志实时回显在本窗口，
     # 同时落盘到 logs/desktop-last-build.log（.gitignore 已忽略 *.log）
     pwsh -File scripts/launch-desktop-last-build.ps1
     # -Console 走 java.exe 原生控制台（不接管日志）；-NoLog 只跑界面、不回显日志
     pwsh -File scripts/launch-desktop-last-build.ps1 -Console
     ```
   - 脚本直接复用 Windows JVM（优先 `.jbr\windows-x64`，回退 `E:\java`），把 WSL2 回传的最新字节码、资源、JAR 与 `app/native/*.dll` 快照复制到 `%TEMP%\cpplayer-live-*` 后拉起界面（`< 0.3s`，**完全不启动 Windows Gradle 或 Kotlin 编译器**），关窗即退出进程并销毁临时快照，且与后台 WSL2/Windows 重编译彻底隔离。

### 仍须留在 Windows 侧 Gradle 执行的三类任务

1. **Windows 安装包与 Gradle 原生运行**：`:app:packageWindowsVelopack`（依赖 `vpk` 与 Windows JBR）、`:app:run`。
2. **Android 构建**：`:core:compileAndroidMain`、`:app-android:assembleDebug`（`local.properties` 指向 `E:/project/Android/Sdk`，WSL2 侧暂未配置 Linux Android SDK）。
3. **Windows 原生环境测试**：涉及 Windows DLL / 注册表 / 真实窗口渲染与 [verify-provider-chain.ps1](../../scripts/verify-provider-chain.ps1) / [verify-provider-sdk.ps1](../../scripts/verify-provider-sdk.ps1)。

### 关键构建参数（项目根 `gradle.properties`）

| 参数 | 位置 | 说明 |
|---|---|---|
| `org.gradle.configuration-cache` | 项目根 `gradle.properties` | 已开；CC 复用实测 6 s → 0.8 s（打包任务已用 `notCompatibleWithConfigurationCache` 自动跳过） |
| `org.gradle.workers.max=4` | 项目根 | 本机 6C/12T，再高会和并行会话抢内存 |
| `org.gradle.jvmargs` | 项目根 | `-Xms64m -Xmx4096m` + `G1PeriodicGCInterval=30000` / `MinHeapFreeRatio=10` / `MaxHeapFreeRatio=25`，构建后闲置 30 秒主动 uncommit 堆 |
| `kotlin.daemon.jvmargs` | 项目根 | `-Xmx3072m -XX:MaxMetaspaceSize=768m` + 相同 G1 闲置缩堆参数 |
| `org.gradle.daemon.idletimeout` | 项目根 / 用户全局 | `900000`（15 分钟，取代默认 3 小时），避免闲置长期占住数 GB 内存 |

> **开关说明**：`-XX:+UseCompactObjectHeaders` 默认关闭（实测 +10% CPU/wall 时间）。WSL2 内存分配器默认使用 **`jemalloc`**（`retain:true` + `metadata_thp:disabled` + `dirty_decay_ms:1000`），可用 `wsl-gradle.ps1 -Glibc` 或 WSL2 `fish` 内 `gwg` 函数单次切换纯 glibc + `MALLOC_ARENA_MAX=2` 做对照。

### WSL2 环境事实（XFS 编译工作区）

| 项 | 值 |
|---|---|
| 工程路径（WSL） | `/home/vos/workspace/CPPlayer-KMP` |
| Windows 入口 | 符号链接 `C:\Users\VOS-User\WSL-workspace\CPPlayer-KMP`；盘符 `W:\home\vos\workspace\CPPlayer-KMP` |
| 发行版 | CachyOS `2026.11.22.7`，vhdx 位于 `F:\WSL\cachyos\ext4.vhdx` |
| 内核 | `7.3.6-locietta-WSL2-xanmod1`（zen3 + ThinLTO + dxgkrnl），zswap zstd 开 |
| 资源限额 | 10 GB 内存 / 8 vCPU（宿主机 6C/12T）/ 8 GB swap（`.wslconfig`） |
| 闲置降耗配置 | `.wslconfig` 设 `guiApplications=false`、`autoMemoryReclaim=gradual`、`sparseVhd=true`；停用 `ananicy-cpp` / `systemd-homed` / `systemd-nsresourced` / `ksm`；`journald` 上限 64M/16M；sysctl 设 `vm.anon_min_ratio=0`、`vm.clean_min_ratio=0`、`vm.vfs_cache_pressure=100` |
| 内存分配器 | 默认 **`jemalloc`**（`~/.config/fish/config.fish` 与 `scripts/wsl-gradle.ps1`：`LD_PRELOAD=/usr/lib/libjemalloc.so.2`、`MALLOC_CONF="background_thread:true,dirty_decay_ms:1000,muzzy_decay_ms:1000,metadata_thp:disabled,retain:true"`、`MALLOC_ARENA_MAX=2`）。`retain:true` 不可改 `retain:false`（与 `-XX:HeapBaseMinAddress=2G` 冲突会 `SIGSEGV`），`metadata_thp` 须写 `disabled`。可随时通过 `-Glibc` 或 `fish` 内 `gwg` 切回纯 glibc + `MALLOC_ARENA_MAX=2`（`/etc/environment` 与 `~/.config/environment.d/10-malloc.conf` 保留 `MALLOC_ARENA_MAX=2`）。 |

**为什么不能在 `/mnt/e` 或 `W:\` 下跑 Linux Gradle**：9P 协议下每个小文件的 `stat` 都要过一次 VM 边界（本仓库有 12.9 万个文件）；`W:` 盘与符号链接只用于编辑器或文件浏览。

### 工作区文件系统与多版本 worktree（WSL2 XFS）

WSL2 工作区位于 **XFS** 卷（`/var/lib/cpxfs/work.xfs`，挂载点 `/home/vos/workspace`），用于支持 **reflink**（写时复制）：

```bash
# 基于当前 HEAD（或指定分支/提交）创建 worktree 并 reflink 克隆 build/ 与 .kotlin/
scripts/worktree-clone.sh CPPlayer-KMP-v2 [分支]
```

⚠️ `reflink` 只在同一 XFS 内有效；**不要把 worktree 建到 `/mnt/*` 或 `/tmp`**（跨文件系统会静默退化为全量复制）。

### 两个把 WSL2 构建挂死的坑

1. **`.wslconfig` 不要写 `networkingMode=Mirrored`。** 镜像网络模式下，连接本地已关闭端口**不会返回 RST**，而 Kotlin/Gradle daemon 全靠本地 TCP 握手；一旦端口失效，构建会无限挂起（线程栈停在 `LoopbackNetworkInterface.socketCreate`）。默认 NAT 模式下 5 ms 内报 `Connection refused`。
2. `wsl.exe` 客户端约 2 分钟无输出即断，断开时 Gradle 会取消构建。WSL2 内手动长构建须用 `setsid nohup ./gradlew <tasks> > /tmp/build.log 2>&1 < /dev/null &`，或直接使用已内置该机制的 `pwsh -File scripts/wsl-gradle.ps1`。用完建议 `./gradlew --stop`（或 `-StopDaemon`）或 `wsl --shutdown`。

### 打包平台分工

`:app:packageWindowsVelopack` 依赖 `vpk` 与 Windows JBR，必须在 Windows 侧跑；`packageLinuxTarGz`（以及安装 `dpkg-deb`/`fakeroot` 后的 `packageDeb`）在 WSL2 Linux 侧跑，产物内置最小 Semeru OpenJ9 25 运行时（`.openj9/linux-x64`）。两者都会读 `createDistributable` 的**当前宿主平台**产物，跨平台调用会直接被 `doFirst` 拦截。

`.openj9/` 是 gitignored 的下载目录，`scripts/wsl-gradle.ps1` 只同步 git 可见文件：在 Windows 侧下载对它无效，必须在 WSL2 原生盘里下载，或让 CI 在 gradlew 之前下载好并传 `-Pcp.openj9Home=<dir>`。

## 相关

- 架构与源集：[ARCHITECTURE](ARCHITECTURE.md)
- 发布流程：[RELEASE](RELEASE.md)
- 代码与 UI 规范：[CONTRIBUTING](../../CONTRIBUTING.md)
