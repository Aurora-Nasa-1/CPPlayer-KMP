# M3E 动效物理系统（Motion Physics）

核对日期：**2026-12-04**

| 内容 | 来源 | 可信度 |
| --- | --- | --- |
| `MotionScheme` 存在、`MaterialTheme.motionScheme`、组件动画改用 `MotionScheme` | Compose Material 3 官方版本说明（2026-09-09） | ✅ |
| `MotionScheme.standard()` / `MotionScheme.expressive()` 命名 | 同上（1.4.0-alpha02 由 `standardMotionScheme`/`expressiveMotionScheme` 重命名） | ✅ |
| 动效物理系统概念与**六 token 体系**（spatial/effects × fast/default/slow）、组件映射 | `m3.material.io/styles/motion/overview`（正文已核） | ✅ |
| 六个 spec 函数（`default/fast/slowSpatialSpec` × `EffectsSpec`） | `MotionScheme` 官方 API 参考 + androidx 源码 `MotionScheme.kt` | ✅ |
| **具体 spring 数值**（stiffness / dampingRatio） | 常量在 `StandardMotionTokens` / `ExpressiveMotionTokens`（源码），本文件不抄数值 | — |

> 使用原则：**不要**把本文件里的任何数值抄进代码。
> 需要精确参数时，读代码里的 `MaterialTheme.motionScheme` API，或人工在
> `m3.material.io/styles/motion` 与 `MotionTokens` 源码中确认。

---

## 一、范式转变：从「时长 + 曲线」到「弹簧物理」

| 维度 | 传统模型 | M3E 物理模型 |
| --- | --- | --- |
| 驱动方式 | `durationMillis` + `easing` 曲线 | 弹簧模拟（`stiffness` + `dampingRatio`） |
| 结束条件 | 固定时长到点即停 | 由物理量衰减到静止，系统自动"结算" |
| 中断处理 | 需要手动算速度 | 天然携带速度，可无缝续接（速度继承） |
| 表现力 | 曲线决定观感 | 阻尼比决定是否有回弹 |

**推论**：弹簧动画**不能用时长去"卡"**。写 `tween(300)` 再套弹簧是没有意义的组合。

---

## 二、动效分类（已核，m3.material.io/styles/motion/overview）

| 分类 | 涵盖的属性 | 阻尼取向 |
| --- | --- | --- |
| **Spatial（空间）** | 位置、尺寸、旋转、圆角等**位移类**变化 | expressive 档**允许过冲回弹**，standard 档收敛 |
| **Effects（效果）** | 透明度、颜色等**原地**变化 | 无回弹（过冲会变成视觉噪点） |

**速度分级**：fast / default / slow 三档。多数动效用 default；小组件用 fast；
大面积 / 整屏转场用 slow。

**token 命名模式**（设计规范层）：`md.sys.motion.spring.<speed>.<kind>`，例如
`md.sys.motion.spring.fast.spatial`。注意 token 本身**不含方案名**——expressive/standard
在产品层选定后套用到全部 token，换方案不用改 token 指派。

> 代码层以 `MotionScheme` 暴露的六个具名 API 为准：
> `defaultSpatialSpec` / `fastSpatialSpec` / `slowSpatialSpec` +
> `defaultEffectsSpec` / `fastEffectsSpec` / `slowEffectsSpec`。

---

## 三、Compose 侧用法

### 取用方式

```kotlin
// 主题中的动效方案（1.5.0-alpha27 起 LocalMotionScheme 已移除，只能用这个）
val scheme = MaterialTheme.motionScheme

// 典型形态：按"分类 + 速度档"取 spec，再交给动画 API
val spec = scheme.defaultSpatialSpec<Float>()      // 位移类默认档
val effects = scheme.fastEffectsSpec<Color>()      // 效果类快档

animateFloatAsState(targetValue = x, animationSpec = spec)
```

### 两套方案

| 方案 | 定位 |
| --- | --- |
| `MotionScheme.expressive()` | 更有表现力（默认取向） |
| `MotionScheme.standard()` | 更克制，接近传统观感 |

### 主题接入

- `MaterialExpressiveTheme`（1.5.0 线，自 alpha18 起）可一次性把 M3E 的颜色方案与动效方案接上 ⚠️。
- 组件动画在 **M3 1.4.0 起已改用 `MotionScheme` 定义** ✅ —— 因此自定义组件应与主题方案保持一致，
  不要自己写死时长，否则同屏动效节奏会打架。

---

## 四、迁移与使用规则

| 规则 | 说明 |
| --- | --- |
| **禁止用时长卡弹簧** | 不要 `tween(300)` 包弹簧；也不要为弹簧补 `delay` |
| **统一从主题取 spec** | 用 `MaterialTheme.motionScheme.xxxSpec<T>()`，不在各处 new spec |
| **分类要对** | 位移/尺寸/旋转归 spatial；透明度/颜色归 effects |
| **速度档要一致** | 同屏同类交互用同一档，避免"有的快有的慢" |
| **可中断** | 手势驱动的动画应支持中途接管（Compose 1.12 的 `DeferredAnimatedContent` / `DeferredAnimatedVisibility` 正是为此设计，支持速度传递与无缝交接）✅ |
| **降级** | 系统"移除动画"无障碍设置开启时，动画应退化为瞬时切换 |
| **测试** | 动画测试用 `runWithoutImplicitWait` + 手动推进时钟；只判断有无待处理工作用 `hasPendingWork` ✅ |

---

## 五、传统令牌体系（作为回退）

M3E 并未删除旧的"时长 + 缓动"令牌，它们在弹簧不适用处（如需要精确编排的多段动画）仍在使用：

- **时长档**：short / medium / long / extra-long 各 4 级（约 50ms 起，extra-long 到约 1000ms）
- **缓动族**：emphasized、emphasized decelerate、emphasized accelerate，以及 standard /
  decelerate / accelerate 与 legacy 系列

> ⚠️ 以上档位与曲线的**具体数值**未逐项核对。需要确切数值时读 Compose 里的
> `MotionTokens` 源码，或对照 Material 3 Design Kit。

---

## 六、组件动效映射与补充（已核）

### 6.1 官方推荐的分类 × 速度档映射（m3.material.io/styles/motion/overview）

| 场景 | 档位 |
| --- | --- |
| Bottom sheet 展开（部分遮屏的次要内容） | **default spatial** |
| Navigation rail 展开为 expanded（次要内容展示） | **default spatial** |
| Navigation rail 内容透明度 | **default effects** |
| Switch 手柄位移、Button 按压位移（小组件） | **fast spatial** |
| Switch 颜色变化 | **fast effects** |
| 整屏动画 / 全屏内容刷新 | **slow**（spatial 或 effects 按属性归类） |

原则：**多数动效留 default**；fast 只给小组件的即时反馈，slow 只给全屏叙事。

### 6.2 形状形变与动效的配合（Compose 1.13 起，官方博客已核）

Compose 1.13 在 `androidx.compose.foundation` 新增 `PolygonShape`（普通 `Shape`，可直接给
`Modifier.clip` 或组件 shape 参数，自动适配布局尺寸）和 `MorphPolygonShape(start, end, progress)`
——在 draw 阶段按 progress lambda 读进度做形变，**不触发 recomposition**：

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

- progress 的动画 spec 从主题取（`MaterialTheme.motionScheme.fastSpatialSpec()`），与组件动效同节奏
- `MaterialShapes` 的 35 个预设 `RoundedPolygon` 也可作为 Morph 的端点
- 直接用 `androidx.graphics:graphics-shapes` 只限 Compose UI 之外或需要原始几何的场景；
  foundation 已传递依赖，无需单独声明

### 6.3 无障碍"移除动画"降级

官方**手机端没有**专门的 Compose 指南；可核对的官方材料：

- Wear Compose 提供 `LocalReduceMotion`（Wear 专属）
- 手机端通行做法：检测 `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`（系统"移除动画"
  开关置零各动画缩放），命中后 spatial 动画退化为 `snap()` 或短 `tween`，effects（颜色/透明度）
  可保留——来源层级为平台设置语义，非 M3E 规范，见 `recipes/foundations.md` 无障碍节
