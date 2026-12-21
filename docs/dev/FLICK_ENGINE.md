# FlickEngine 接入与平台说明

事实源：`CPPlayer-KMP-engine/src/**` → `jni_api.rs` → `DesktopHiResEngine` / `RustEngine` → `DesktopHiResPlatformPlayer` / `PlaybackController`。

## 1. 播放链路

桌面端（Windows / Linux / macOS）只有一条播放链路：`PlatformPlayer.desktop.kt` 通过 `DesktopEngineManager.createPlayer()` 创建 `DesktopHiResPlatformPlayer`，标准与共享/独占仅由配置参数区分。

- 旧 `AudioPlayerImpl`（rodio）已移除。
- 原生库为硬依赖。缺失时退回 `NoopDesktopPlatformPlayer`，桌面端无法出声（state = `Error`）。
- Android 端使用 `RustEngine`（需 VIP 或启用 Flick 模式，否则回退 Media3 ExoPlayer），共享同一套 `HttpMediaSource` 与大部分 JNI 接口。

### 1.1 API 等级握手

宿主在 `initEngine` 成功后调用 `nativeGetEngineApiLevel()` 获取当前原生库等级（`DesktopHiResEngine.apiLevel` / `RustEngine.apiLevel`），并据此打开对应能力位；失败时按 `1` 降级，避免靠试探性调用下发真实配置。

| apiLevel | 能力变化 |
|---|---|
| 1 | 旧库：仅本地文件路径播放；HTTP 流走整首落盘再播 |
| 2 | HTTP(S) 直连流、倍速、无缝队列（gapless）、双源交叉淡化、动态响度与防爆音 |
| 3 | `nativeSetEqualizerV3`：每段独立滤波器类型与显式 Q |
| 4 | `nativeSetPreampGain`：链首前级增益（DSP 前） |
| 5 | `nativeSetConvolver` / `nativeGetConvolverInfo`（分区 FFT 卷积）与 `nativeSetSpatial`（360° 环绕 / 全景声 / 耳机互馈） |
| 6 | `nativeSetUpmixer`（Eary's Spatial Expander STFT 上混器） |

核对 DLL / SO 导出符号：

```bash
grep -ao "Java_cp_player_[A-Za-z_]*" app/native/rust_lib_flick_player.dll | sort -u
```

## 2. 能力矩阵（apiLevel 6）

| 能力 | Rust | JNI | Kotlin 宿主 | 状态 / 备注 |
|---|---|---|---|---|
| 播本地文件 | `audio_play` | `nativePlay` | 已接 | 可用 |
| HTTP(S) 直连 + Range seek | `audio_play_url` | `nativePlayUrl` | `ResolvedSource.Stream` | apiLevel ≥ 2，失败回退整首落盘 |
| 暂停 / 继续 / 停止 / 音量 | `audio_pause/resume/stop/set_volume` | 有 | 已接 | 可用 |
| seek | `audio_seek(f64)` | `nativeSeek` | + `PendingSeekTracker` | 时长未知时不夹上界，见 4.1 |
| PEQ | `audio_set_equalizer` | `nativeSetEqualizer` / `V3` | `FlickPeqMapper` | apiLevel ≥ 3 支持滤波器类型 |
| 前级增益 | `audio_set_preamp_gain` | `nativeSetPreampGain` | `FlickPeqMapper.preampPlan` | apiLevel ≥ 4，`0 dB` 直通 |
| 声道平衡 / 立体声宽度 | `audio_set_fx` | `nativeSetFx` | 已接 | 关闭混响时需把 `mix/feedback/damp` 置 0 |
| 分区 FFT 卷积（IR） | `audio_set_convolver` | `nativeSetConvolver` / `GetConvolverInfo` | `ConvolverConfig` | apiLevel ≥ 5，支持单/双/4 声道 IR |
| 空间声场增强 | `audio_set_spatial` | `nativeSetSpatial` | 已接 | apiLevel ≥ 5：环绕 / 全景 / 耳机互馈 |
| STFT 上混器 | `audio_set_upmixer` | `nativeSetUpmixer` | 已接 | apiLevel ≥ 6：`layout` / `quality` 为 0..3 |
| 响度均衡 / 防爆音 | `audio_set_compressor` + `limiter` | `nativeSetCompressor/Limiter` | `dynamicsPlan` | apiLevel ≥ 2 |
| 播放速度 | `audio_set_playback_speed` | `nativeSetPlaybackSpeed/Get...` | 设置页 | 引擎 0.25~4.0，UI 开放 0.5~2.0 |
| 无缝队列 | `audio_queue_next(_url)` / `skip_to_next` | `nativeQueueNext/Url/SkipToNext` | `queueNext()` | 见第 5 节 |
| 双源交叉淡化 | `audio_set_crossfade(_curve)` | `nativeSetCrossfade/Curve` | `setNativeCrossfade` | 与 `FadeRunner` 互斥 |
| DSD 输出模式 | `audio_set_dsd_output_mode` | `nativeSetDsdOutputMode` | 引擎设置页 | 0 PCM / 1 DoP / 2 Native / 3 Auto |
| 硬件独占 | `CP_WASAPI_EXCLUSIVE` | `nativeSetExclusiveMode` | `setExclusiveMode` | 仅 Windows + VIP，见 4.3 |
| 状态与进度 | `audio_get_state` / `get_progress` | `nativeGetState/GetProgress` | 100 ms 轮询 | 进度唯一来源，见 4.5 |

### 2.1 宿主开关

能力位同时受 `FlickEngineSettings` → `FlickEngineToggles` 控制：

| 开关 | 键 | 默认 | 关闭后行为 |
|---|---|---|---|
| 直连网络音频流 | `flick_engine_direct_stream` | 开 | `supportsSeekableRemoteStreams = false`，整首落盘再播 |
| 无缝队列 | `flick_engine_gapless_queue` | 开 | 不调 `queueNext`，播完 `Ended → playCurrent()` |
| 原生交叉淡化 | `flick_engine_native_crossfade` | 开 | 交回 `PlaybackFadeController` 音量斜坡（依赖无缝队列） |
| 动态响度 | `flick_engine_dynamics` | 开 | `supportsLeveling = false`，隐藏响度均衡并摘除压缩/限幅器 |
| DSD 输出模式 | `flick_engine_dsd_mode` | `3` (Auto) | `0` PCM 抽取 / `1` DoP / `2` Native |

约定：快照默认值与磁盘默认一致（未加载时不降级音质）；`DesktopEngineManager.createPlayer` 先执行 `applyFrom(storage)`；DSD 模式通过 `registerDsdApplier` 注入，在 `initEngine` 后补发。

## 3. HTTP 流接入

```text
DesktopHiResPlatformPlayer.load(url, headers)
  ├─ 缓存命中        → ResolvedSource.Local  → nativePlay(本地路径)
  ├─ apiLevel ≥ 2   → ResolvedSource.Stream → nativePlayUrl(url, headers)
  │                     └─ 失败 → 整首落盘 → nativePlay(本地路径)
  └─ apiLevel == 1  → 整首落盘 → nativePlay(本地路径)
```

Rust 侧 `HttpMediaSource` 实现 Symphonia `MediaSource`（`Read + Seek + Send + Sync`）：

- **总长探测**：使用 `Range: bytes=0-0` 的 GET 请求读取 `Content-Range` 或 `Content-Length`，避免部分 CDN `HEAD` 与 `GET` 不一致。
- **分窗读取**：按 256 KiB 拉取窗口；seek 时作废窗口按新位置重发 Range。
- **忽略 Range 的服务端**：若返回 `200`，从头丢弃前缀读到目标偏移，保证仍可拖动。
- **请求头传递**：Kotlin 以扁平 `Array<String>`（`[k1, v1, k2, v2, ...]`）传入，不走 JSON，避免值内引号转义问题；奇数长度在 Rust 侧直接报错。
- **scheme 一致性**：Kotlin 与 Rust 均对 `http://` / `https://` 做大小写归一判定，`is_https_url()` 决定代理环境变量（`https_proxy` / `http_proxy`）。

## 4. 关键坑点

### 4.1 seek：时长未知时不夹上界
曲目元信息无时长或首条进度未到时 `duration` 为 `0`，`coerceIn(0, 0)` 会把所有拖动夹回开头。只在 `duration > 0` 时夹上界。

### 4.2 `set_fx(enabled = true)` 默认带混响
`SpatialFx.enabled` 同时控制延迟线混响与立体声加宽。只调声道平衡或宽度时，必须将 `mix`、`feedback`、`damp` 显式设为 `0`（`FlickPeqMapper.CLEAN_FX_*`）。

### 4.3 Windows 独占模式决策链
实际开流模式由 vendored `cpal`（`wasapi/device.rs`）读取 `CP_WASAPI_EXCLUSIVE` 决定，默认 `false`（共享）。

- Kotlin 通过 FFM 写环境变量时必须用 `invokeWithArguments`，不要用 `invokeExact`（Kotlin 会把丢弃返回值的调用编译为 `Object` 描述符，触发 `WrongMethodTypeException`）。
- `nativeSetExclusiveMode` 不能被 `isInitialized` 门控：冷启动时它在 `initEngine()` 之前调用，Rust 侧 `std::env::set_var` 不要求引擎已初始化。
- 输出模式变更在下一次创建输出流时生效，判断真实模式以 cpal 日志（`Initialized in SHARED mode.` / `EXCLUSIVE`）为准。

### 4.4 两套淡入淡出互斥
当原生交叉淡化可用且就绪（`nativeCrossfadeReady`）时，`PlaybackFadeController` 让位（`startFadeIn` / `maybeStartFadeOut` 为 no-op），否则退回宿主单播放器音量斜坡。

### 4.5 进度只通过轮询获取
引擎不会通过 `nativePollEvent` 推送 `AudioEvent::Progress`。进度唯一来源是 `nativeGetProgress()`（`DesktopHiResEngine.startProgressPolling` 每 100 ms 拉取并合成为 `DesktopAudioEvent.Progress`）。

### 4.6 播完 `Ended` 不被 `Stopped/Idle` 覆盖
无 gapless 队列时引擎先发 `TrackEnded` 再发 `StateChanged(Stopped)`。宿主状态机规定：`Ended` 只能被 `Playing` / `Buffering` 覆写，`Idle` / `Paused` 不能覆盖它（`stop()` / `release()` 显式赋值除外）。

### 4.7 原生库搜索顺序与混淆
- `tryLoadLibrary()` 工作区 / 安装目录优先，`~/.cpplayer/native/` 放最后，避免旧版本残留库遮蔽新符号。
- `app/desktop-proguard-rules.pro` 必须保留 `cp.player.core.playback.DesktopHiResEngine` 类名及所有 `native*` 方法名。

### 4.8 HTTP 源 seek 重建解码器
`SourceInfo.http_meta` 保存远端元信息与请求头。`handle_seek` 检测到 `http_meta` 时必须走 `probe_http` 重建解码器，不能对 URL 调 `probe_file`。

## 5. 无缝队列与交叉淡化契约

`PlaybackMediaLoader.triggerPreloadNext` 在 `supportsGaplessQueue` 为真时调用 `queueNext` / `queueNextUrl` 把下一首预取进引擎（不提前改 UI 队列）。

- **切歌事件**：开交叉淡化发 `CrossfadeStarted(toPath)`，否则发 `NextTrackReady(path)`。宿主通过 `nativeTrackTransitions`（`StateFlow`，避免同帧订阅丢失）上报控制器，控制器只更新队列索引、元数据、歌词和预取下一首，不再次 `load()`。
- **旧源结束去重**：已预取旧源的 `TrackEnded` 直接消费，不触发二次切歌；新曲自然结束时正常上报 `Ended`。
- **复用输出流**：`queue_next_url` 只做 `probe_http()`。当前引擎已初始化时沿用其采样率与声道数（解码侧重采样），严禁调 `prepare_stream()` 触发重开流导致静音。
- **淡化触发条件**：`crossfader.is_enabled()`、`sources.has_next()`、非位完美/非 DoP 直通、`0 < remaining_secs() <= duration_secs()`。总长未知的流在解码器 EOF 后用 ring buffer 剩余量估算 `remaining_secs()`。
- 诊断日志关注 `[crossfade] TRIGGERING!` 与 `[crossfade] DONE`。

## 6. 验证

| 改动范围 | 验证方式 |
|---|---|
| `FlickPeqMapper`（纯函数） | `:core:desktopTest --tests "*FlickPeqMapperTest"` |
| `HttpMediaSource` / `jni_api` | `cargo test --lib http_source`、`cargo test --lib jni_api::tests` |
| 桌面编译 | `pwsh -File scripts/wsl-gradle.ps1` 或 `:core:compileKotlinDesktop :app:compileKotlinDesktop` |
| 导出符号 | 第 1.1 节的 `grep -ao` |
| 听感与独占/交叉淡化 | 编译无法替代，需真机放音核对 |

## 7. 构建与跨平台

引擎源码维护在私有仓库 `Aurora-Nasa-1/CPPlayer-KMP-engine`。主仓库只保留 Kotlin 集成层与本地开发使用的 Windows DLL；发布流从私有 Release（`FLICK_NATIVE_RELEASE_TAG`）下载各平台资产并校验结构、导出符号与内嵌 `FLICK_VIP_PUBLIC_KEY`。

### 7.1 Windows

- 输出后端：WASAPI（cpal），支持 VIP 独占直通与 MMCSS `Pro Audio`。
- PCM 管线：解码 → 按需重采样（独立线程与有界队列）→ 混音与音效 → 固定容量输出队列。排查欠载关注 `WASAPI reservoir` 日志。
- 本地开发若需临时测试自编 DLL，可通过 `JAVA_TOOL_OPTIONS="-Djava.library.path=<target/release>"` 运行，无需覆盖 `app/native/`。
- 编译产物 `rust_lib_flick_player.dll` 同步到 `app/native/`（打包）与 `native/`（开发态）。MSVC 不在默认路径时先加载对应 `cl.exe` / `link.exe` 及 `LIB` / `INCLUDE`（如 `source rust-msvc-env.sh`）。

### 7.2 Android

- 输出后端：Oboe / USB Direct（UAC2，VIP） / Native DSD。`AndroidAudioLifecycleManager` 负责 USB 权限申请、接口 claim/release 与 fd 传递。
- 构建脚本：`build_android.sh`（使用 `cargo ndk -t arm64-v8a --platform 24 -o app-android/src/main/jniLibs build --release`），Release 资产名 `librust_lib_flick_player.so`。
- 与桌面端共用 `ureq` + `HttpMediaSource` + `nativePlayUrl` / 预取 / 淡化链路。

### 7.3 Linux

- 输出后端：ALSA（cpal），无硬件独占（`supportsExclusiveAudio` 恒为 `false`）。
- 原生库名：`librust_lib_flick_player.so`（Release 资产名 `librust_lib_flick_player-linux-x64.so`，避免与 Android arm64 冲突；下载后重命名并校验 ELF 头、`e_machine=0x3e`、JNI 导出及公钥）。
- 打包通过 `prepareDesktopAppResources` → jpackage `--app-content` 进入 `<install>/lib/app/`，deb 与 tar.gz 共用。
- 运行时依赖：`libasound.so.2`（`libasound2` / `alsa-lib`）。
- 无 Linux 机器时可用 `zig cc -target x86_64-linux-gnu` + 解包的 `libasound2-dev` 交叉编译，加 `--no-default-features --features native_audio` 去掉 `uac2`（libusb）。注意 `AR` 需使用原生 `.exe` 包装器避免 `.bat` 超出 8191 字符命令行限制，且过滤 cc-rs 追加的 `--target=<triple>`。

### 7.4 macOS

- 输出后端：CoreAudio（cpal，共享输出），`supportsExclusiveAudio` 恒为 `false`。
- 原生库名：`librust_lib_flick_player.dylib`（Release 资产名 `librust_lib_flick_player-macos-arm64.dylib`）。
- 仅按需通过 `flick-engine-macos.yml` 在 `macos-26`（Apple Silicon）构建并上传；日常 `desktop-release.yml` 只下载并校验 Mach-O 架构、JNI 符号、公钥及 `otool -L` 无 Homebrew 依赖。
- 本地构建：

```bash
export FLICK_VIP_PUBLIC_KEY="$(gh variable get FLICK_VIP_PUBLIC_KEY)"
cargo build --release --lib --no-default-features --features native_audio --target aarch64-apple-darwin
codesign --force --sign - target/aarch64-apple-darwin/release/librust_lib_flick_player.dylib
```

分发包需与主程序一同进行 Developer ID 签名与公证；`.app` 内 `DesktopHiResEngine.tryLoadLibrary` 会扫描 `Contents/app/`、`Contents/app/resources/`、`Contents/Resources/`、`Contents/Frameworks/`、`Contents/MacOS/`。

## 相关

- 架构与源集：[ARCHITECTURE](ARCHITECTURE.md)
- 构建与验证：[BUILD](BUILD.md)
- VIP 与发版资产：[FLICK_VIP_RELEASE](FLICK_VIP_RELEASE.md)
