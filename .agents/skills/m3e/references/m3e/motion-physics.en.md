# M3E Motion Physics System

Verified: **2026-12-04**

| Content | Source | Confidence |
| --- | --- | --- |
| `MotionScheme` exists, `MaterialTheme.motionScheme`, component animations moved to `MotionScheme` | Compose Material 3 official release notes (2026-09-09) | ✅ |
| `MotionScheme.standard()` / `MotionScheme.expressive()` naming | Same (renamed from `standardMotionScheme`/`expressiveMotionScheme` in 1.4.0-alpha02) | ✅ |
| Motion physics concepts and the **six-token system** (spatial/effects × fast/default/slow), component mapping | `m3.material.io/styles/motion/overview` (body verified) | ✅ |
| Six spec functions (`default/fast/slowSpatialSpec` × `EffectsSpec`) | `MotionScheme` official API reference + androidx source `MotionScheme.kt` | ✅ |
| **Concrete spring values** (stiffness / dampingRatio) | Constants live in `StandardMotionTokens` / `ExpressiveMotionTokens` (source); this file does not copy values | — |

> Usage rule: **do not** copy any number from this file into code.
> For exact parameters, read `MaterialTheme.motionScheme` API in code, or manually confirm on
> `m3.material.io/styles/motion` and the `MotionTokens` sources.

---

## 1. Paradigm shift: from "duration + easing" to spring physics

| Dimension | Traditional model | M3E physics model |
| --- | --- | --- |
| Driver | `durationMillis` + `easing` curve | Spring simulation (`stiffness` + `dampingRatio`) |
| End condition | Stops when fixed duration elapses | Settles when physics decays to rest — system "settles" automatically |
| Interruption | Manual velocity handling | Naturally carries velocity — seamless continuation (velocity handoff) |
| Expressiveness | Curve determines feel | Damping ratio determines bounce |

**Corollary**: spring animations **cannot be clamped with duration**. Wrapping `tween(300)`
around a spring is meaningless.

---

## 2. Motion taxonomy (verified, m3.material.io/styles/motion/overview)

| Category | Properties covered | Damping bias |
| --- | --- | --- |
| **Spatial** | Position, size, rotation, rounded corners and other **displacement** changes | expressive overshoots/bounces; standard settles |
| **Effects** | Opacity, color and other **in-place** changes | No overshoot (overshoot reads as visual noise) |

**Speed tiers**: fast / default / slow. Most motion uses default; small components use fast;
full-screen / large-surface transitions use slow.

**Token naming pattern** (design-spec level): `md.sys.motion.spring.<speed>.<kind>`, e.g.
`md.sys.motion.spring.fast.spatial`. Note the token itself **does not carry the scheme name** —
expressive/standard is chosen at the product level and applied to all tokens, so swapping schemes
never requires re-assigning tokens.

> At the code level, follow the six named `MotionScheme` APIs:
> `defaultSpatialSpec` / `fastSpatialSpec` / `slowSpatialSpec` +
> `defaultEffectsSpec` / `fastEffectsSpec` / `slowEffectsSpec`.

---

## 3. Compose usage

### Obtaining specs

```kotlin
// Motion scheme from the theme (LocalMotionScheme removed in 1.5.0-alpha27 — this is the only way)
val scheme = MaterialTheme.motionScheme

// Typical shape: take a spec by "category + speed tier", then feed animation APIs
val spec = scheme.defaultSpatialSpec<Float>()      // spatial, default tier
val effects = scheme.fastEffectsSpec<Color>()      // effects, fast tier

animateFloatAsState(targetValue = x, animationSpec = spec)
```

### Two schemes

| Scheme | Positioning |
| --- | --- |
| `MotionScheme.expressive()` | More expressive (default direction) |
| `MotionScheme.standard()` | More restrained, closer to traditional feel |

### Theme wiring

- `MaterialExpressiveTheme` (1.5.0 line, since alpha18) can wire M3E color + motion schemes in one call ⚠️.
- Component animations **have used `MotionScheme` since M3 1.4.0** ✅ — custom components should
  match the theme's scheme; hard-coded durations will fight on-screen rhythm.

---

## 4. Migration and usage rules

| Rule | Notes |
| --- | --- |
| **Never clamp springs with duration** | Do not wrap springs in `tween(300)`; do not add `delay` for springs |
| **Always take specs from the theme** | `MaterialTheme.motionScheme.xxxSpec<T>()`; no local spec creation |
| **Correct category** | Displacement/size/rotation → spatial; opacity/color → effects |
| **Consistent speed tier** | Same-tier for same-kind interactions on one screen |
| **Interruptible** | Gesture-driven animations should support mid-flight takeover (Compose 1.12 `DeferredAnimatedContent` / `DeferredAnimatedVisibility` are designed for this — velocity handoff, seamless takeover) ✅ |
| **Degradation** | When the system "remove animations" accessibility setting is on, fall back to instant switches |
| **Testing** | Animation tests use `runWithoutImplicitWait` + manual clock; `hasPendingWork` only checks pending work ✅ |

---

## 5. Legacy token system (fallback)

M3E did not delete the old "duration + easing" tokens; they remain where springs do not fit
(e.g. precisely choreographed multi-step animations):

- **Duration tiers**: short / medium / long / extra-long × 4 steps (from ~50ms; extra-long up to ~1000ms)
- **Easing families**: emphasized, emphasized decelerate, emphasized accelerate, plus standard /
  decelerate / accelerate and legacy series

> ⚠️ Concrete **values** of these tiers/curves are not item-by-item verified. For exact values
> read the Compose `MotionTokens` source, or compare with the Material 3 Design Kit.

---

## 6. Component motion mapping and supplements (verified)

### 6.1 Official category × speed mapping (m3.material.io/styles/motion/overview)

| Scenario | Tier |
| --- | --- |
| Bottom sheet expansion (partially covering secondary content) | **default spatial** |
| Expanded navigation rail (revealing secondary content) | **default spatial** |
| Navigation rail content opacity | **default effects** |
| Switch handle movement, button press movement (small components) | **fast spatial** |
| Switch color change | **fast effects** |
| Full-screen animations / content refresh | **slow** (spatial or effects by property) |

Principle: **keep most motion at default**; fast is only for small-component instant feedback,
slow only for full-screen narrative.

### 6.2 Shape morphing combined with motion (Compose 1.13+, official blog verified)

Compose 1.13 adds `PolygonShape` (a regular `Shape`, usable directly with `Modifier.clip` or any
component shape parameter, resolving to layout size automatically) and
`MorphPolygonShape(start, end, progress)` — reads the progress lambda at draw time, **without
recomposition**:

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

- Take the progress animation spec from the theme (`MaterialTheme.motionScheme.fastSpatialSpec()`)
  so morphing shares the component motion rhythm
- The 35 preset `RoundedPolygon`s in `MaterialShapes` can also be Morph endpoints
- Use `androidx.graphics:graphics-shapes` directly only outside Compose UI or for raw geometry;
  foundation already depends on it transitively — no extra declaration needed

### 6.3 Accessibility "remove animations" degradation

There is **no** official phone-side Compose guide; verifiable official material:

- Wear Compose provides `LocalReduceMotion` (Wear-only)
- Common phone-side practice: detect `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (the system
  "remove animations" toggle zeroes animation scales); when set, degrade spatial animations to
  `snap()` or a short `tween`, keep effects (color/opacity) — source level is platform settings
  semantics, not an M3E spec; see the accessibility section in `recipes/foundations.md`
