# M2 → M3 Migration (Compose)

> Baseline **2026-12-04** / `material3` 1.5.0
> Sources: official migration guide `developer.android.com/develop/ui/compose/designsystems/material2-material3`;
> `m3.material.io/blog/compose-material-3-is-stable` (2026-11-18) — **Compose Material 2 is
> deprecated and no longer actively maintained; every core M2 component has a stable M3 equivalent**.

## 0. Why now

- Compose Material 2 (`androidx.compose.material`) is deprecated as of the 1.5.0 stable release —
  no further bug fixes.
- M3 1.5.0 graduated almost every Expressive component to stable (experimental annotations cut
  from 120 to 58), so migrating no longer forces large opt-in surfaces.
- Views-based Material Components is in maintenance mode too; the official guidance is the same
  screen-by-screen migration regardless of starting stack.

## 1. Strategy (official)

Do **not** ship with M2 and M3 mixed long-term. Recommended phased approach:

1. Add the M3 dependency alongside M2.
2. Add an M3 version of the app theme alongside the M2 theme.
3. Migrate module-by-module / screen-by-screen, retiring M2 as you go.
4. Remove the M2 theme, then remove the M2 dependency.

If the design system itself (e.g. Figma) is still M2, migrate the design system first —
otherwise code and design drift apart.

## 2. Dependencies

```kotlin
// M2
implementation("androidx.compose.material:material:$m2Version")
// M3
implementation("androidx.compose.material3:material3:$m3Version")
```

Other Material dependencies are unaffected and may be used with M3 as-is:

| Library | Package |
| --- | --- |
| Compose Material icons | `androidx.compose.material:material-icons-*` |
| Compose Material ripple | `androidx.compose.material:material-ripple` |

Note: from `material3` 1.4.0+ the icons artifact is no longer transitive — see
`recipes/icons.md`. Prefer Material Symbols vectors.

## 3. Theme

M3 `MaterialTheme` keeps `colorScheme` / `typography` / `shapes` but the scheme type is
`ColorScheme` (M2 used `Colors`). Prefer `MaterialExpressiveTheme` + `expressiveLightColorScheme()`
on the 1.5.0 line — see the standard scaffold in `SKILL.md`.

### 3.1 Colors

M3 replaces the M2 palette with a tonal system:

- `primaryVariant` / `secondaryVariant` are gone; M3 instead has the `*Container` /
  `on*Container` role families plus a new **tertiary** role.
- Dynamic color on Android 12+ via `dynamicLightColorScheme` / `dynamicDarkColorScheme` —
  **always keep a custom fallback scheme** (the API is 31+ only).
- When migrating component colors, the source of truth is the `tokens` directory in the
  Compose Material 3 source, not the M2 mapping — M3 components map to different theme values.

### 3.2 Typography

```kotlin
import androidx.compose.material.Typography   // M2
import androidx.compose.material3.Typography  // M3
```

Recommended starting mapping:

| M2 | M3 |
| --- | --- |
| `h1` | `displayLarge` |
| `h2` | `displayMedium` |
| `h3` | `displaySmall` |
| — | `headlineLarge` |
| `h4` | `headlineMedium` |
| `h5` | `headlineSmall` |
| `h6` | `titleLarge` |
| `subtitle1` | `titleMedium` |
| `subtitle2` | `titleSmall` |
| `body1` | `bodyLarge` |
| `body2` | `bodyMedium` |
| `caption` | `bodySmall` |
| `button` | `labelLarge` |
| — | `labelMedium` |
| `overline` | `labelSmall` |

**Trap:** M3 `Typography` has **no `defaultFontFamily`** parameter — set `fontFamily` on each
`TextStyle` individually (also noted in `m3e/color-typography-shape.md`).

### 3.3 Shapes

M3 `Shapes` has more slots and maps differently to components. Starting mapping:

| M2 | M3 |
| --- | --- |
| — | `extraSmall` |
| `small` | `small` |
| `medium` | `medium` |
| `large` | `large` |
| — | `extraLarge` |

`none` / `full` are not part of the `Shapes` class — use `RectangleShape` / `CircleShape`.
On the M3E 8-size scale (`largeIncreased` … `extraExtraLarge`), M2 shapes land on the classic 5
slots; see `m3e-api-signatures.md` for the full 8-slot signature.

## 4. Components

Missing / replaced / renamed (official tables):

| Category | M2 | M3 |
| --- | --- | --- |
| Missing | `androidx.compose.material.swipeable` | Not available |
| Replaced | `BackdropScaffold` | No M3 equivalent — migrate to `Scaffold` or `BottomSheetScaffold` |
| Replaced | `BottomDrawer` | No M3 equivalent — migrate to `ModalBottomSheet` |
| Renamed | `BottomNavigation` / `BottomNavigationItem` | `NavigationBar` / `NavigationBarItem` |
| Renamed | `Chip` | `AssistChip` or `SuggestionChip` |
| Renamed | `ModalBottomSheetLayout` | `ModalBottomSheet` |
| Renamed | `ModalDrawer` | `ModalNavigationDrawer` |

Most other APIs keep their name with the `material3` import (`AlertDialog`, `Badge`,
`BadgedBox`, `BottomAppBar`, `Button`, `Card`, `Checkbox`, `CircularProgressIndicator`,
`DropdownMenu(Item)`, `ExposedDropdownMenuBox`, `ExtendedFloatingActionButton`, `FilterChip`,
`FloatingActionButton`, `Icon(Button)`, `IconToggleButton`, `LeadingIconTab`,
`LinearProgressIndicator`, `ListItem`, `NavigationRail(Item)`, `OutlinedButton`,
`OutlinedTextField`, `RadioButton`, `RangeSlider`, `Scaffold`, `ScrollableTabRow`, `Slider`,
`Snackbar`, `Switch`, `Tab`, `TabRow`, `Text`, `TextButton`, `TextField`, …) — but their default
colors/typography/shapes resolve through the M3 token system.

### 4.1 Scaffold is the biggest behavioral break

- All `drawer*` parameters were **removed** from M3 `Scaffold` — use `ModalNavigationDrawer`
  wrapping the scaffold.
- Snackbar flow moved to a dedicated slot: `snackbarHost = { SnackbarHost(snackbarHostState) }`
  instead of M2's `scaffoldState.snackbarHostState.showSnackbar(...)`.
- For Expressive targets also prefer the M3E replacements before writing M3-name components
  that the design system retired — see the retirement table in `SKILL.md`
  (`NavigationBar` → `ShortNavigationBar`, `BottomAppBar` → docked `HorizontalFloatingToolbar`, …).

## 5. Experimental opt-in

Some M3 APIs require `@OptIn(ExperimentalMaterial3Api::class)` at function or file level.
On the 1.5.0 stable line most Expressive APIs graduated; only a few
(`LoadingIndicator` / `ContainedLoadingIndicator`) still carry
`@ExperimentalMaterial3ExpressiveApi` — add opt-ins only where the compiler asks (see
`version-baseline.md` § 6).

## 6. Verification

- Run previews dark **and** light — color mappings differ per theme.
- Screenshot-test before/after migration to catch visual regressions
  (official flow: `developer.android.com/studio/preview/compose-screenshot-testing`, pattern in
  `compose-patterns.md`).
- Grep for leftover `androidx.compose.material.` (non-`.material3.`) imports; any hit means the
  migration is incomplete.
