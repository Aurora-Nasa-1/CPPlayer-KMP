# 代码导航与按需定位指南

> 定位 UI、功能或排查跨层 Bug 时，**先跑一次索引命令拿精准 `文件:起止行号`，再用局部读取**；不要整仓递归搜索（会撞入 `build/`、`native/`、`reference/`、`artifacts/` 等上万个非生产文件），也不要盲读 1,000+ 行大文件。

## 1. 常用定位命令

```powershell
# 1) 综合检索：路由 + 中文 UI 文案反向定位到 UI 行号 + 符号/KDoc
node scripts/find-code.mjs 歌词投放
node scripts/find-code.mjs 播放页 进度条

# 2) 查看巨型文件内部结构（先看 Lstart-Lend，再局部 read_file）
node scripts/find-code.mjs --outline AppModel.kt
node scripts/find-code.mjs --outline HomeScreen.kt

# 3) 路由反查（AppRoute -> Screen 文件与行号）
node scripts/find-code.mjs --route 下载

# 4) 按分层列出符号引用（core / app-state / ui / platform / sdk）
node scripts/find-code.mjs --refs setWasapiExclusive

# 5) 查看所有 >= 1000 行大文件清单（加 --tests 可搜测试）
node scripts/find-code.mjs --map
```

## 2. 跨层调用主链

```text
ui/screen/*Screen.kt ──▶ presentation/* 或 AppModel.kt
                              │
                              ▼
                        repository/* ──▶ core/MusicBackend.kt
                                              │
                                              ▼
                                    UnifiedMusicSource / Playback / Lyrics / Download
                                              │
                                              ▼
                                    provider-sdk-kmp (MusicProvider)
```

## 3. 真值入口与全局外壳（不在 `AppRoute` 里的 UI）

| 角色 | 位置 | 说明 |
|---|---|---|
| 路由契约与映射 | [AppRoute.kt](../../app/src/commonMain/kotlin/cp/player/app/presentation/navigation/AppRoute.kt) · [AppNavigation.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/navigation/AppNavigation.kt) | 49 条路由 → `*Screen` 的唯一真值 |
| 设置项注册树 | [SettingsRegistry.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/screen/SettingsRegistry.kt) | 全部设置入口、分组与关键词索引 |
| 应用壳 / 导航栏 | [MainScreen.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/screen/MainScreen.kt) · [DesktopSidebar.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/screen/DesktopSidebar.kt) | 顶栏、底栏、导航轨与桌面双栏宿主 |
| 迷你 / 全屏播放器 | [MiniPlayer.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/component/MiniPlayer.kt) · [PlayerScreen.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/screen/PlayerScreen.kt) | 底部播控条及桌面/平板/手机播放页分派 |
| 通用设计组件库 | [ExpressiveKit.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/component/ExpressiveKit.kt) · [SettingsKit.kt](../../app/src/commonMain/kotlin/cp/player/app/ui/component/SettingsKit.kt) | M3E 进度条/开关/加载态与设置行容器 |
| 顶层状态门面 | [AppModel.kt](../../app/src/commonMain/kotlin/cp/player/app/AppModel.kt) | 应用级设置、播放动作、取色与偏好门面 |
| 中文文案 | [CpStrings.kt](../../app/src/commonMain/kotlin/cp/player/app/i18n/CpStrings.kt) · [CpStringsZh.kt](../../app/src/commonMain/kotlin/cp/player/app/i18n/CpStringsZh.kt) | 另含同包 `LyricPushStrings.kt` 等独立分组 |
| 后端总入口 | [MusicBackend.kt](../../core/src/commonMain/kotlin/cp/player/core/MusicBackend.kt) | UI 与 `core` 的唯一后端契约门面 |
