# OneAEmu style (One UI components)

Added 2026-12-24. The OneAEmu choice in Settings › Appearance › Style (next to
Material 3 Expressive and Honeycomb) uses the real One UI components from
[OneAEmu](https://github.com/chemusqui1/AEmulator) by chemusqui1 (GPL-3.0; see
NOTICE.md and the README Credits), not a look-alike.

## Analysis: what OneAEmu's interface is made of

OneAEmu's screens are built from three layers:

1. **SESL8 libraries** (tribalfs forks of the Jetpack / Material modules:
   `sesl.androidx.*`, `sesl.com.google.android.material:material`, plus the
   `io.github.tribalfs:oneui-design` library and One UI icons). They carry the
   same classes as the official modules and replace them app-wide in OneAEmu;
   its activities are `AppCompatActivity` under `OneUITheme`, and its settings
   screen is a SESL preference list inside a `ToolbarLayout`.
2. **OneAEmu's own Compose pieces** (`ui/OneUiCompose.kt`): `SeslGroup`,
   `SeslSwitch` (the real SESL `SwitchCompat` in an `AndroidView`),
   `SeslDialog` / `SeslMultiChoiceDialog` (the real SESL `AlertDialog`),
   `SeslPopup` (the real SESL `PopupMenu`), `SeslFullScreen` (the expanded
   One UI app bar page), `SettingText`, `SeslSubPage`, gated by
   `LocalSeslHost`.
3. **OneAEmu's own Compose widget replacements** (`ui/sesl/SeslWidgets.kt`):
   drop-in `OutlinedTextField`, `Slider`, `DropdownMenu`, `DropdownMenuItem`,
   `ListItem` and `AlertDialog` with the same names/parameters as Material 3;
   outside the One UI screens they are exactly the Material 3 widgets, inside
   them they take the One UI form. Screens import these instead of the
   Material 3 ones.

## What was taken into Neo, and the conflicts

Taken, as the OneAEmu style only (`LocalSeslHost` is true exactly when the
style is OneAEmu, provided by `AemuTheme` in `ui/Theme.kt`):

- `ui/OneUiCompose.kt` and `ui/sesl/SeslWidgets.kt`, copied from OneAEmu.
  Neo changes, noted in the file headers: the VM-settings embed holder is
  dropped (Neo has no such screen), and SESL widgets are inflated from a
  `OneUITheme`-wrapped context (`seslThemed`) because Neo activities are
  `ComponentActivity`, not `AppCompatActivity` — switching every activity to
  AppCompat would change the Material 3 and Honeycomb styles too. Added in
  the same `AndroidView` pattern: `SeslButton`, `SeslCheckBox`,
  `SeslRadioButton` (the real SESL `AppCompatButton` / `AppCompatCheckBox` /
  `AppCompatRadioButton`) and the `StyleSwitch` / `StyleCheckBox` /
  `StyleRadioButton` choosers.
- The SESL modules the widgets need, on the SESL7 (One UI 7) line — the
  SESL8 modules OneAEmu uses require compileSdk 37 / AGP 9, while Neo builds
  with compileSdk 36 / AGP 8.13.2, so every `sesl.*` module (direct and
  transitive) is pinned to its SESL7 version in `app/build.gradle.kts`: `sesl.androidx.core:core` and
  `core-ktx`, `sesl.androidx.appcompat:appcompat`,
  `sesl.com.google.android.material:material`, with the official
  `androidx.core:core(-ktx)`, `androidx.appcompat:appcompat` and
  `com.google.android.material:material` excluded (same classes). This is
  the one app-wide part: the SESL core fork replaces the official core
  library for every style, but it is the same API and draws nothing by
  itself; every visible SESL widget is only inflated in the OneAEmu style.
- `Theme.OneAEmu` (parent `OneUITheme`) in `res/values/themes.xml`, as in
  OneAEmu. Light/dark follows the app theme setting through the existing
  `AppPrefs.wrap` night bit; the accent/dynamic primary still sits on the
  SESL neutrals in Compose (the SESL widgets themselves keep Samsung's blue).
- Screens import the `ui.sesl` widgets instead of the Material 3 ones
  (dialogs, list items, text fields, sliders, drop-down menus across the
  library, settings, device settings, Neo 3D library, benchmark, artifacts,
  games host and VM screens), switches/check boxes/radio buttons go through
  the `Style*` choosers, and the app-settings sections become `SeslGroup`s
  in this style. The colour picker's gradient slider keeps Material 3 (its
  transparent track over a gradient is the point of that control).

Not taken, and why:

- The rest of the SESL module set and `oneui-design` (`ToolbarLayout`,
  preference screens, pickers, One UI icons): they rebuild whole screens as
  AppCompat/preference screens and cannot be limited to one style without
  replacing Neo's screens for every style. Neo's screens stay Compose; in
  the OneAEmu style their components, cards, dialogs, menus and fields are
  OneAEmu's. The collapsing One UI app bar is available as `SeslFullScreen`.
- OneAEmu's own screens (its settings list, catalog, About): Neo's settings
  and library have their own content and features.

## Building

The SESL libraries are published only on GitHub Packages, which needs a token
with `read:packages` even for public packages (same as OneAEmu itself).
`settings.gradle.kts` reads `gpr.user` / `gpr.key` from
`~/.gradle/gradle.properties`, or `GITHUB_ACTOR` / `GITHUB_TOKEN` from the
environment. In GitHub Actions the workflow needs:

```yaml
permissions:
  contents: read
  packages: read
```

and on the build step:

```yaml
env:
  GITHUB_ACTOR: ${{ github.actor }}
  GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
```

Without that, dependency resolution for the `sesl.*` modules fails with 401.
