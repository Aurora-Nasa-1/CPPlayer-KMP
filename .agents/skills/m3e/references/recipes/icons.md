# Icons — 实现规格

> 基线 **2026-12-04** / `material3` 1.5.0
> 官方出处：
> - `developer.android.com/develop/ui/compose/graphics/images/material`（Icon composable 规范）
> - `developer.android.com/reference/kotlin/androidx/compose/material/icons/package-summary`（官方弃用声明与迁移指引）
> - `fonts.google.com/icons`（Material Symbols 下载源）

## 0. 三条路径（官方立场）

| # | 路径 | 状态 | 何时用 |
| --- | --- | --- | --- |
| A | **Material Symbols 矢量图**（从 Google Fonts 的 Android 标签下载 Vector Drawable XML） | ✅ 官方推荐 | 新代码一律优先 |
| B | `androidx.compose.material:material-icons-core`（显式声明） | ⚠️ 官方原文："no longer recommended for displaying Material Icons in Compose... stopped publishing updates" | 只为尚未迁移的存量代码保留 |
| C | `material-icons-extended`（全量图标库） | ⚠️ 体积巨大 | 仅配 R8/ProGuard 裁剪使用 |

> 官方 API 文档原话（package-summary）："Material Symbols are the new way forward... Instead, we
> recommend downloading Vector Drawable XML files from the 'Android' tab on Google Fonts to get
> the latest Material Symbols."

## 1. 依赖声明（1.4.0 起的硬约束）

`material3` 1.4.0 起**不再传递** `material-icons-core`，需要时必须显式声明：

```kotlin
implementation("androidx.compose.material:material-icons-core:1.7.8") // frozen in BOM
// 仅在确需全量图标时（必须配 R8 裁剪）：
// implementation("androidx.compose.material:material-icons-extended:1.7.8")
```

## 2. Icon composable 基础（官方规范）

```kotlin
// 来源：官方 Icons 页与图标页示例
Icon(
    painter = painterResource(R.drawable.ic_material_symbol),   // 路径 A：Symbols 矢量
    contentDescription = stringResource(R.string.cd_save),
)

// 临时用 material-icons 时
Icon(
    imageVector = Icons.AutoMirrored.Rounded.Menu,              // 路径 B
    contentDescription = "Localized description",
)
```

官方行为约定：

| 行为 | 值 | 说明 |
| --- | --- | --- |
| 默认尺寸 | `24.dp` | 官方原文："by default... size is 24.dp"；小图标元素用 `Icon`，更复杂场景用 `Image` |
| 默认 tint | `LocalContentColor.current` | 未传 `tint` 时继承内容色；可用 `tint` 参数覆盖 |
| 主题化 | 组件默认尺寸/颜色仍走各自 token | 按组件变体的 `IconSize` token 取值——见 `recipes/buttons.md` 尺寸矩阵、`recipes/icon-buttons.md`，本文件不复制数值以免漂移 |

## 3. AutoMirrored（RTL 必须）

方向性图标（返回箭头、列表缩进等）一律用 `Icons.AutoMirrored.*`，RTL 下自动镜像；
手写 `ImageVector` 时通过 `materialIcon(name, autoMirror = true)` 声明。RTL 通用规则见
`recipes/foundations.md`。

## 4. Material Symbols 矢量图接入

1. 从 `fonts.google.com/icons` 的 **Android** 标签页下载 Vector Drawable XML（官方推荐路径）。
2. 放入 `res/drawable/`，用 `Icon(painter = painterResource(...))` 使用；或经 Android Studio
   "Import vector asset" 转为 `ImageVector` 复用。
3. 四个可变轴（weight / fill / grade / optical size）的语义见 `design-tokens.md`；
   下载时在 Google Fonts 上选好轴值，运行时不再调。
4. 官方 sample 常用 `material-icons-extended`，生产实现按路径 A 替换（`official-samples.md`
   已注明同样规则）。

## 5. 颜色与无障碍

| 规则 | 说明 |
| --- | --- |
| tint 只用主题角色 | `MaterialTheme.colorScheme.*` / `LocalContentColor.current`；不写 `Color(0xFF...)` 字面量 |
| 图标即按钮的 label | icon-only 的 `IconButton` 必须 `contentDescription` 非空（描述动作，不是"图标"二字） |
| 装饰性图标 | 父元素已带语义时传 `contentDescription = null`，交给父级朗读 |
| 选中/未选中导航图标 | 用 Filled/Outlined 两种变体表达选中态（`recipes/navigation.md`） |

## 6. 陷阱

1. **M3E 淘汰的容器不要配旧图标习惯**：M3E 面板/导航用轮廓图标表达未选中（官方 Navigation
   Bar 指引），照抄 M2 的"永远 Filled"会丢选中语义。
2. **不要为单个图标引入 `material-icons-extended`**：编译期看着省事，运行期包体爆炸；
   R8 裁剪是使用它的前提条件，不是可选项。
3. **`Icons.Rounded.*` 等 five-theme 命名是 PascalCase**（`add_alarm` → `AddAlarm`），数字开头
   加 `_` 前缀（`_360`）——搜索不到多半是命名问题。
4. **矢量缓存的收益靠复用 `ImageVector`**：Compose 1.13 起 `VectorPainter` 按"同一 ImageVector
   + 同尺寸同配置"共享光栅缓存，组合里反复 new `ImageVector` 会绕开缓存
   （Compose November '26 release blog）。
