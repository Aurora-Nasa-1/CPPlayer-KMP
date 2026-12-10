# Shapes — 实现规格（M3E 形状体系与形变）

> 基线 **2026-12-04** / `material3` 1.5.0 + Compose 1.13
> 官方出处：
> - `developer.android.com/reference/kotlin/androidx/compose/material3/MaterialShapes`（API 参考）
> - `developer.android.com/develop/ui/compose/graphics/draw/shapes`（graphics-shapes 指南）
> - Compose November '26 release blog（`PolygonShape` / `MorphPolygonShape` 进入 foundation）
> - 签名核对：`m3e-api-signatures.md` § 形状

## 0. 三个层级（不要混用）

| 层级 | 类型 | 包 | 用途 |
| --- | --- | --- | --- |
| 主题 shape scale | `Shapes`（8 档） | `androidx.compose.material3` | 全局圆角体系，经 `MaterialTheme.shapes.*` 消费 |
| 预设形状 | `MaterialShapes`（35 个 `RoundedPolygon`） | `androidx.compose.material3` | 表现性形状（高亮时刻、装饰容器） |
| 多边形与形变 | `PolygonShape` / `MorphPolygonShape` | **`androidx.compose.foundation.shape`**（注意不在 material3） | 动态绘制、状态形变动画 |

8 档 `Shapes` 签名见 `m3e-api-signatures.md`；各档 token 数值见 `design-tokens.md`，本文件不复制。

## 1. MaterialShapes 预设全集

35 个预设（每个都是归一化的 `RoundedPolygon`，可原样使用或作为 Morph 端点）：

`Circle`、`Square`、`Slanted`、`Arch`、`Fan`、`Arrow`、`SemiCircle`、`Oval`、`Pill`、`Triangle`、
`Diamond`、`ClamShell`、`Pentagon`、`Gem`、`Sunny`、`VerySunny`、`Cookie4Sided`、`Cookie6Sided`、
`Cookie7Sided`、`Cookie9Sided`、`Cookie12Sided`、`Ghostish`、`Clover4Leaf`、`Clover8Leaf`、
`Burst`、`SoftBurst`、`Boom`、`SoftBoom`、`Flower`、`Puffy`、`PuffyDiamond`、`PixelCircle`、
`PixelTriangle`、`Bun`、`Heart`

```kotlin
// API 参考示例用法：toShape() 后即可给任何 shape 参数
Icon(
    imageVector = ...,
    contentDescription = null,
    modifier = Modifier.background(MaterialShapes.Cookie9Sided.toShape(), color = ...),
)

// RoundedPolygon 扩展（material3 提供）
public fun RoundedPolygon.toShape(startAngle: Int = 0): Shape
public fun RoundedPolygon.toPath(startAngle: Int = 0): Path
```

状态：`MaterialShapes` 在 API 参考中标注 `@ExperimentalMaterial3ExpressiveApi`（1.5.0 线仍需
opt-in；version-baseline § 6 记录 stable 线上仅剩少数 API 带该注解）。

## 2. PolygonShape 与就地变换

```kotlin
public sealed class PolygonShape : Shape {
    public fun transform(block: PolygonShapeTransformScope.() -> Unit)  // 就地修改，可动画
    public fun copy(): PolygonShape                                     // 需保留基础形状时先 copy
}
```

- **包名陷阱**：`androidx.compose.foundation.shape.PolygonShape`，不是 `material3`。
- `transform` 的 block 在 **outline 解析时**执行（不在 composition 中），因此动画中读取状态
  不会触发 recomposition——这是它适合动画的原因（1.5.0-beta01 起的就地变换 API；
  `transformed()` / `scaledToFit()` 已移除）。
- Compose 1.13 起 foundation 提供工厂：`PolygonShape.circle()`、`PolygonShape.star(...)` 等。

## 3. MorphPolygonShape（官方示例，Compose 1.13）

在 draw 阶段按 progress lambda 形变，**无 recomposition**：

```kotlin
var recording by remember { mutableStateOf(false) }
val progress by animateFloatAsState(if (recording) 1f else 0f)
val shape = remember {
    MorphPolygonShape(
        start = PolygonShape.circle(),
        end = PolygonShape.star(
            numPoints = 9,
            innerRadiusRatio = 0.8f,
            outerRounding = CornerRounding.fraction(0.5f),
        ),
        progress = { progress },
    )
}
Box(
    Modifier
        .size(96.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.primary)
        .clickable { recording = !recording },
)
```

规则（graphics-shapes 官方指南）：

- **morph 只在相似多边形结构之间可靠**；任意形状互变是设计期问题，挑结构接近的端点。
- `CornerRounding` 两参数：`radius` + `smoothing`（1.5.0-beta01 起有 `dp()` / `fraction()` 工厂）。
- progress 的动画 spec 从主题取（`MaterialTheme.motionScheme.fastSpatialSpec()`），
  形变与组件动效同节奏——见 `m3e/motion-physics.md` § 6.2。
- foundation 已传递依赖 graphics-shapes；只有离开 Compose UI 或要原始几何时才单独声明。

## 4. 何时用形状表达（Do / Don't）

| ✅ Do | ❌ Don't |
| --- | --- |
| 给 1-2 个"高亮时刻"用表现性形状（`SKILL.md` 设计原则 7） | 给普通容器/卡片套奇形——shape scale 仍是全局语言 |
| 用 morph 表达**状态翻转**（录制↔停止、收藏↔取消） | 用 morph 纯装饰（无状态含义的循环形变） |
| 选中态形变同时保留颜色/图标变化 | 只靠形状区分选中态——TalkBack 读不到形状 |
| 形状容器配 `*Container` 色角色 | 表现性形状上叠 competing 色彩 |

## 5. 陷阱

1. **`MaterialShapes` ≠ `Shapes`**：前者是表现性预设（35 个），后者是主题 8 档圆角体系；
   把 `MaterialShapes.Cookie9Sided` 塞进 `MaterialTheme(shapes = ...)` 是类型错误。
2. **`toShape()` 只认归一化几何**：预设已归一化；自建 `RoundedPolygon` 时注意坐标基准。
3. **morph 端点结构差异过大**会得到视觉破碎的中间帧——官方明确 morph 靠"相似结构"工作。
4. **不要绕过主题自建形状体系**：组件级自定义走 `*Defaults.shape` / 组件参数
   （`m3e/color-typography-shape.md`），改全局 `MaterialTheme.shapes` 影响所有组件。
