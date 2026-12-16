> **Research note (planning phase, 2026-12-16).** Written in English by a research agent; claims are tagged as verified/unverified inside. Summarized in Hebrew in the planning docs. Do not treat as final decisions; see `docs/adr/`.

# M3 / M3 Expressive design research: Hebrew offline assistant (Android)

Checked 2026-12-16. `[n]` = Sources. "unverified" = not confirmed in a primary source.

## 0. Versions
- Compose material3: **1.5.0** stable (2026-11-18); 1.6.0-alpha03 hit Maven 2026-12-16 (release notes stop at alpha02, 2026-12-02); expressive experimental set unchanged in androidx-main API [1][2][3].
- Glance: **1.2.0** (2026-08-26, minSdk 23); 1.3.0-alpha02 [2][23].
- MDC-Android: 1.14.0 (May 2026) [2].
- Remote Compose: 1.0.0-alpha26 (Maven 2026-12-16) [2][25].

## 1. Material 3 Expressive
**Announcement and research**
- Announced 13 May 2025 (Android Show: I/O Edition); shipped on Pixel with Android 16 QPR1 (Sep 2025).
- An evolution of M3, not "M4".
- Research: 46 studies, more than 18k participants. Key UI elements were found up to 4× faster; preference reached 87% among 18–24-year-olds.
- Caveat from the research: removing labels or breaking list patterns hurt usability [4][5].

**Components (15)**
- New: button groups, FAB menu, loading indicator, split button, toolbars (docked/floating).
- Updated: app bars, carousel, buttons, extended FAB, FAB, icon buttons, nav bar, nav rail, progress indicators.
- Nov 2025: menus ("with gap", vibrant) and sliders [4][7].

**Deprecated** [6]
- Small FAB and surface-color FABs.
- Bottom app bar → docked toolbar.
- Navigation drawer → expanded nav rail.
- Nav bar 80→64dp.

**Compose 1.5.0, stable** [1][3]
- Theme: `MaterialExpressiveTheme`; `expressiveLightColorScheme()` (only change: on*Container tone 10→30; no dark variant); `MotionScheme.expressive()/standard()`.
- Buttons and FABs: `ButtonGroup`, `SplitButton`, `ToggleButton`, `FloatingActionButtonMenu`/`ToggleFloatingActionButton`, `Medium/LargeFloatingActionButton`.
- Toolbars and navigation: `Horizontal/VerticalFloatingToolbar`, `FlexibleBottomAppBar` (docked toolbar), `ShortNavigationBar`, `WideNavigationRail`, `Medium/LargeFlexibleTopAppBar`.
- Other: `LinearWavyProgressIndicator`/`CircularWavyProgressIndicator`, `SegmentedListItem`, carousels, expressive menus/chips, `TextFieldDefaults.roundedShape/tonalColors()`, `*Emphasized` type.

**Still `@ExperimentalMaterial3ExpressiveApi` (Dec 2026)**
- `LoadingIndicator`, `ContainedLoadingIndicator`, `MaterialShapes`, `toShape()/toPath()`.
- Also experimental: `AppBarWithSearch` and standalone `BottomSheet` [3].
- 1.4.0 (Sep 2025) had stripped all expressive APIs; they existed only in 1.5.0 alphas until Nov 2026 [1].

**Shapes**
- `MaterialShapes` = 35 polygons: Circle, Square, Slanted, Arch, Fan, Arrow, SemiCircle, Oval, Pill, Triangle, Diamond, ClamShell, Pentagon, Gem, Sunny, VerySunny, Cookie4/6/7/9/12Sided, Ghostish, Clover4/8Leaf, Burst, SoftBurst, Boom, SoftBoom, Flower, Puffy, PuffyDiamond, PixelCircle, PixelTriangle, Bun, Heart [3].
- Morph between shapes: `androidx.graphics.shapes.Morph` + `Morph.toPath(progress)`.
- The loading indicator cycles SoftBurst→Cookie9Sided→Pentagon→Pill→Sunny→Cookie4Sided→Oval (38dp shape in a 48dp container) [24].

**Motion physics** (tokens [24]; MDC `?attr/motionSpring*` [6])
- Speeds: fast = small components; default = partial-screen (sheets); slow = full-screen.
- Types: spatial = position/size/shape; effects = color/opacity.

| damping / stiffness | Standard | Expressive |
|---|---|---|
| Fast spatial | 0.9/1400 | 0.6/800 |
| Default spatial | 0.9/700 | 0.8/380 |
| Slow spatial | 0.9/300 | 0.8/200 |
| Effects fast/default/slow | 1.0/3800, 1600, 800 | same |

- API: `MaterialTheme.motionScheme.defaultSpatialSpec<T>()`, `fastEffectsSpec<T>()` and siblings.

**Type and color**
- 15 `*Emphasized` styles: same size, one weight step up (400→500, 500→700) [24].
- 1.5.0 adds `Typography(defaultFontFamily=…)` [1].
- Color: "expanded range"; material-color-utilities has spec versions 2021/2025/2026 [4][29].

## 2. Core M3 specs (Compose tokens [24])
**Color roles (49)**
- primary / onPrimary / primaryContainer / onPrimaryContainer / inversePrimary (likewise secondary, tertiary, error).
- primaryFixed / FixedDim / onFixed / onFixedVariant (×3).
- surface, onSurface, surfaceVariant, onSurfaceVariant, surfaceTint, surfaceDim, surfaceBright, surfaceContainerLowest / Low / – / High / Highest.
- inverseSurface / inverseOnSurface, outline / outlineVariant, background, scrim.

**Baseline tones**

| Role | Light | Dark |
|---|---|---|
| primary | P40 | P80 |
| onPrimary | P100 | P20 |
| primaryContainer | P90 | P30 |
| surface | N98 | N6 |
| surfaceDim / surfaceBright | N87 / N98 | N6 / N24 |
| surfaceContainer Lowest→Highest | N100, 96, 94, 92, 90 | N4, 10, 12, 17, 22 |
| outline / outlineVariant | NV50 / NV80 | NV60 / NV30 |

**Dynamic color and contrast**
- `dynamicLight/DarkColorScheme(ctx)` (API 31+).
- Contrast: `UiModeManager.getContrast()` (API 34) returns −1…1; `addContrastChangeListener`.
- MDC: `ColorContrast.applyToActivitiesIfAvailable` [6][28].

**Type scale** (sp size/line height)

| Role | Large | Medium | Small | Weight |
|---|---|---|---|---|
| Display | 57/64 | 45/52 | 36/44 | 400 |
| Headline | 32/40 | 28/36 | 24/32 | 400 |
| Title | 22/28 | 16/24 | 14/20 | 400 / 500 / 500 |
| Body | 16/24 | 14/20 | 12/16 | 400 |
| Label | 14/20 | 12/16 | 11/16 | 500 |

**Shape, elevation, state layers**
- Shape (verified): none 0, XS 4, S 8, M 12, L 16, L-increased 20, XL 28, XL-increased 32, XXL 48dp, full 50% [24][6].
- Elevation: 0/1/3/6/8/12dp.
- State layers: hover 8%, focus/pressed 10% (2021 spec: 12%), dragged 16%; disabled 38% content / 12% container.

**Window size classes** [8]
- Width (dp): compact <600, medium 600–839, expanded 840–1199, large 1200–1599, XL ≥1600.
- Height (dp): <480 / 480–899 / ≥900.
- API: `currentWindowAdaptiveInfo(supportLargeAndXLargeWidth=true)`.
- Pane spacer 24dp. Margins 16dp compact / 24dp larger (unverified).
- Touch target: 48dp.

**Component sizes (dp)**

| Component | Size |
|---|---|
| Top app bar | 64; medium 112 (flexible 112, 136 with subtitle); large 152 (flexible 120/152) |
| Nav bar | 80 → `ShortNavigationBar` 64; indicator 56×32 |
| FAB | 56 (corner 16) / medium 80 (20) / large 96 (28) |
| Buttons | XS 32, S 40, M 56, L 96, XL 136 |
| Chip | 32 high, corner 8 |
| Search bar | 56, pill |
| Card | corner 12 |
| Bottom sheet | top corners 28; handle 32×4; max width 640 |
| List items | 56/72/88; segmented: 2 gap, corners 16 outer / 4 inner |
| Floating toolbar | 64, pill, elevation level 3, 16 from edge |

## 3. Google apps (2025–2026)
**Shared M3E vocabulary** [11]
- "Search app bar": thick pill field with hamburger and avatar outside it.
- Shorter bottom bars; rounded-square FAB at bottom-end.
- Lists and cards grouped in tinted containers.
- FAB menus, button groups, sheets instead of inline controls.

**Per app**
- **Keep:** search app bar with single/multi-column toggle; editor buttons in containers (squares, circles, pill overflow) [12]. Staggered colored-note grid (unverified for 2026).
  - Quick-capture widget: fills all 4 grid edges; vertical-pill "+" plus rounded-rectangle shortcuts [12].
- **Tasks:** task details in one container; "Mark completed" pill. 2026 widget: pill "+" at top-right, Dynamic Color in dark mode [14].
- **Clock 8.1:** outline icons until selected; active alarms on bright containers; edits happen in sheets; giant stopwatch buttons; square FAB [13].
- **Calendar:** time slots in rounded containers; FAB menu (Event, Task, Out of office, Birthday); widget pill button [11].
- **Gmail/Chat:** list and message in containers; pill swipe animation [11].
- **Settings (16 QPR1):** subsections in rounded containers; circular pastel icons [15].
- **Phone:** Home/Keypad/Voicemail tabs; containers; swipe-or-tap answer option with larger targets [11].
- **Google Home:** buttons morph as you switch tabs; "Ask Home" field; launch glow [11].
- **Pixel Weather:** large city cards; native widgets (M3E container, full-width 5-day forecast, 2026 refresh button) [17].
- **Launcher:** At a Glance shrank (16 QPR1); QPR2 icon shapes: circle, square, 4/7-sided cookie, arch [16][30].
- **Gemini app** ("Neural Expressive", May 2026): pill prompt; "+" sheet with upload carousel; answers lead with key info in bold, inline visuals [19].

## 4. Gemini overlay
**Invocation:** "Hey Google", long-press power, or diagonal swipe from a bottom corner [20].

**Anatomy (late 2026)**
- A bottom floating pill, matching the Circle to Search and Pixel Launcher pills [21].
  - **Start:** "+" opens a sheet with a carousel of large rounded squares (Photos, Camera, Screen content, Files, Drive, Notebooks), then a tools list [21].
  - **Center:** "Ask Gemini". Tap to type: the pill morphs into a two-line rounded rectangle, up to 4 lines [20][21].
  - **End:** outline mic, then Live.
  - **Drag handle:** drag up to open the app.
- **Chips above the pill** (start-aligned pills): "Ask about screen/PDF/video", "Share screen with Live"; none on the home screen [20][21].
- "Add this screen" label is unverified (the shipped label is "Screen content").

**Answers and dismissal**
- Answers appear in a sheet above the pill.
- "Minimize" collapses it to a spark bubble ("Tap to expand. Drag to move or dismiss."), which snaps to 6 positions.
- Tap outside returns to the bubble; Back closes; drag dismisses (rollout ~Sep 2026; date unverified) [22].

**Glow and motion history**
- Jan 2025: blue-purple panel glow, ring around the mic.
- Jul–Aug 2025: four-color glow that settles to blue.
- Aug 2025: launches as a circle that "gooey"-expands into the pill.
- Mar 2026: screen-edge glow, mostly blue, red/green/yellow at the bottom, fades after seconds.
- Jun 2026: Dynamic Color tint on field, chips and sheet.
- Oct 2026: "sparkle" animation (unverified; Android Authority report not fetched) [20][21].

**Gemini Live**
- A floating mini UI (waveform, screen share, keyboard, captions) that shrinks to a circle while you multitask [21].
- In-app Live is now type-and-talk; the overlay keeps its pill with two buttons on each side [22].

**Old Google Assistant, for contrast** (partly unverified: snippet-level sources)
- Bottom card with a greeting and four animated dots.
- Pixel 4: light bar from the screen edges; answer sheets took ~⅓ of the screen for simple answers, ½ for music, ⅔ for weather [22].

**Our hook**
- `RoleManager.ROLE_ASSISTANT` + `VoiceInteractionService`/`VoiceInteractionSession`: `onCreateContentView()`, `onHandleAssist(AssistState)`, `onHandleScreenshot(Bitmap)` [27].
- Unverified: whether OEM gestures reach a third-party assistant.

## 5. Widgets
**Sizing**
- Declare `targetCellWidth/Height` (12+), `minResize*`/`maxResize*`.
- Available size ≈ (73n−16)×(118m−16)dp portrait; (142n−15)×(66m−15)dp landscape [9].
- Responsive: `RemoteViews(Map<SizeF,…>)` or Glance `SizeMode.Single|Exact|Responsive` + `LocalSize` [23].

**Corners**
- `@android:dimen/system_app_widget_background_radius`, plus `…inner_radius` for content inset 8dp.
- AOSP: 28/20dp, or 24/16dp behind flag `use_smaller_app_widget_system_radius`; OEMs/launchers may override [10].

**Color**
- Views: `Theme.Material3.DynamicColors.DayNight` [26].
- Glance: `GlanceTheme`, `ColorProviders(light, dark)` (glance-material3), `widgetBackground` role [23].

**Quality tiers** [12]
- Tier 2: touch 2 opposing grid edges; min size shows a use case with 48dp targets; accurate preview; manual refresh.
- Tier 1:
  - Rectangles fill all 4 edges.
  - Resizable to 2×1 + two of 1×1/2×2/4×2/4×4.
  - Header: icon, plus title if it fits.
  - Light/dark and theming.
  - System radius.
  - On-widget loading/error states.
  - `widgetFeatures="reconfigurable|configuration_optional"`.
  - Launch transition via `@android:id/background`.

**Glance** [23]
- Components: Box/Row/Column/Spacer, Text, Image, Button, FilledButton, OutlineButton, Circle/SquareIconButton, CheckBox, Switch, RadioButton, progress indicators, LazyColumn, LazyVerticalGrid, Scaffold, TitleBar, AndroidRemoteViews.
- Limits: compiles to RemoteViews; `cornerRadius` API 31+; system fonts only (`FontFamily(String)`); no free animation.
- `VerticalScrollMode.SnapScrollMatchHeight` (1.3-alpha).

**Canonical layouts** [12]
- Text (text-only, text+image).
- Toolbar and search toolbar (an "Expressive toolbar" sample uses a cookie shape).
- Lists (text+image, checklist, action list, full-bleed image on 17+).
- Grids (image, image+text).
- Code in `android/platform-samples`.
- Style guide: rectangles use the system radius; minimal-data widgets may be a whole expressive shape.

**Previews and next steps**
- Generated previews (15+): `providePreview` + `GlanceAppWidgetManager.setWidgetPreviews`, about 2 calls/hour; keep a static `previewImage` fallback [23].
- Remote Compose (I/O 2026) powers Glance on 16+: morphing shapes, snap scroll, particle effects, resize morph, "Streak" layout; static fallback on 15 and below [25].

**Search bar widget:** pill; System/Light/Dark/Device/Custom themes + transparency slider; shape/logo options removed 2024 [18].

## 6. RTL and Hebrew
**Mirroring** (Material bidi page; the M1 version was fetched because the M3 page renders only in JS) [13]
- Mirror: layout, nav order, back/forward arrows, linear time (progress fills RTL, calendar RTL, "next" on the left), volume/slider and paragraph icons.
- Don't mirror: LTR text, numbers (clock, phone), circular time (clock, refresh, history), keyboard, search magnifier, "off" slashes, media controls and media progress.

**Implementation**
- `supportsRtl`, start/end everywhere.
- `autoMirror`/`android:autoMirrored` only on directional icons.
- `TextDirection.Content`/`BidiFormatter` for mixed Hebrew-English text.

**Fonts** (Google Fonts metadata [14])

| Family | Hebrew | Axes | Note |
|---|---|---|---|
| Google Sans | yes, OFL | wght 400–700 | Google's UI face |
| Google Sans Flex | **no** | wght 1–1000, wdth, ROND | Latin only |
| Roboto / Roboto Flex | **no** | – | – |
| Heebo | yes | 100–900 | Roboto Latin + Hebrew: closest to the M3 baseline |
| Rubik | yes | 300–900 | Softly rounded, suits Expressive |
| Assistant | yes | 200–800 | Pairs with Source Sans |
| Noto Sans Hebrew | yes | wght 100–900, wdth | System fallback |
| Open Sans | yes | 300–800 | Neutral |
| Fredoka / Varela Round | yes | 300–700 / static | Playful |

- AOSP `fonts.xml` maps Hebrew only to static Noto Sans Hebrew 400/700 [15].
- So M3's 500-weight roles have no true Medium in Hebrew unless the app bundles a variable font.
- Widgets can't use bundled fonts.

## 7. Personalization
- Material Theme Builder exports light/dark × standard/medium/high schemes. Google's Reply sample maps `UiModeManager.contrast` bands 0–0.33 / 0.34–0.66 / 0.67–1 to them [28].
- material-color-utilities variants: MONOCHROME, NEUTRAL, TONAL_SPOT (default), VIBRANT, EXPRESSIVE, FIDELITY, CONTENT, RAINBOW, FRUIT_SALAD; `contrastLevel` −1…1 [29].
- MDC `DynamicColorsOptions.setContentBasedSource()` derives a scheme from an image or color [6].
- Precedents:
  - Search widget themes + transparency slider [18].
  - Pixel icon shapes [30].
  - Gemini overlay Dynamic Color [21].
  - Pixel "Color contrast" default/medium/high setting (reported; labels unverified).

## Design recommendations for our app
1. **Stack:** material3 1.5.0 + `MaterialExpressiveTheme(motionScheme = MotionScheme.expressive())`; Glance 1.2.0. Isolate the experimental `LoadingIndicator`/`MaterialShapes` in one module.
2. **Dashboard home**, top to bottom:
   - Emphasized date/greeting.
   - `SegmentedListItem` groups for Today.
   - Keep-style staggered note grid in `*Container` tints.
   - Data cards.
   - A bottom 56dp input pill ("+", field, mic) with 32dp chips above.
   - The overlay reuses this anatomy.
3. **Hierarchy through surface tiers**, not shadows (`surface` → `surfaceContainerLow` → `…High/Highest`). Use elevation level 3 only for the FAB and floating toolbar.
4. **`FloatingActionButtonMenu`** (note/reminder/list) on a rounded-square medium FAB at bottom-end. In Hebrew, "end" is automatically bottom-left.
5. **Overlay:**
   - 56dp pill, 16dp margins, chips above.
   - Answers in a sheet: 28dp corners, at most 640dp wide, about ⅓ screen for simple answers.
   - Minimize-to-bubble; tap-outside/Back/drag to dismiss.
   - Spatial springs for the pill→field and pill→sheet morphs; effects-spring edge glow in dynamic primary/tertiary while listening.
   - Align the pill with the home-screen input widget (Gemini's pill covers the Pixel search bar).
6. **Offline states:** `ContainedLoadingIndicator` for "thinking"; `LinearWavyProgressIndicator` with a percentage while the model loads.
7. **Type:** bundle variable Heebo via `Typography(defaultFontFamily=…)`; presets offer Rubik/Assistant/Google Sans. Set Hebrew letter spacing to 0 (heuristic). Use `*Emphasized` for numbers. Test at 200% font scale.
8. **Locale:** numbers and times stay LTR; ICU for dates and ₪; Sunday week start; optional `android.icu.util.HebrewCalendar` holidays.
9. **Widgets (canonical layouts):**
   - Quick-capture toolbar at 1×1, 2×1 and 4×1.
   - Input toolbar at 4×1 that opens the overlay.
   - Checklist at 2×2–4×4.
   - "Next up" glance at 2×1–4×2.
   - Data card at 2×2.
   - All of them: fill bounds, system radius, header, 48dp targets, light/dark, generated previews.
10. **Per-instance widget styles** (reconfigurable): System (dynamic), Tonal, Vibrant (container colors; cookie/arch shapes at 1×1/2×2), Minimal (transparency slider). Contrast ≥4.5:1.
11. **Store style presets as data:** source (dynamic or seed), MCU variant, font, shape set, motion scheme, density. Generate all six schemes offline.
12. **Contrast:** follow `UiModeManager.getContrast()` with the Reply bands, plus an in-app override.
13. **Adaptive:** at ≥600dp use two panes with a 24dp spacer and a nav rail; center the overlay sheet at ≤640dp.
14. **Usability:** keep labels on key actions, don't replace lists with novel layouts, provide Hebrew TalkBack strings, honor reduced motion.

## Sources
1. https://developer.android.com/jetpack/androidx/releases/compose-material3
2. https://dl.google.com/android/maven2/androidx/compose/material3/material3/maven-metadata.xml (also …/androidx/glance/glance-appwidget/…, …/androidx/compose/remote/remote-core/…, …/com/google/android/material/material/…)
3. https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/api/current.txt
4. https://9to5google.com/2025/05/13/android-16-material-3-expressive-redesign/
5. https://design.google/library/expressive-material-design-google-research
6. https://raw.githubusercontent.com/material-components/material-components-android/master/docs/ (Motion, Shape, FloatingActionButton, DockedToolbar, NavigationDrawer, BottomNavigation, Color .md)
7. https://9to5google.com/2025/11/22/material-3-expressive-menus/
8. https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes + androidx PaneScaffoldDirective.kt
9. https://developer.android.com/develop/ui/views/appwidgets/layouts
10. https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/res/res/values/dimens.xml
11. https://9to5google.com/2025/09/27/google-material-3-expressive-redesign/
12. https://9to5google.com/2025/07/24/google-keep-material-3-expressive/, https://9to5google.com/2025/04/07/google-keep-widget-redesign/, https://developer.android.com/docs/quality-guidelines/widget-quality, https://developer.android.com/design/ui/mobile/guides/widgets/layouts, …/widgets/style
13. https://9to5google.com/2025/08/27/google-clock-material-3-expressive-redesign/, https://m1.material.io/usability/bidirectionality.html
14. https://9to5google.com/2025/08/19/google-tasks-m3-expressive/, https://9to5google.com/2026/06/04/google-tasks-expressive-widget/, https://fonts.google.com/metadata/fonts, https://raw.githubusercontent.com/google/fonts/main/ofl/googlesans/METADATA.pb (+googlesansflex, robotoflex, heebo)
15. https://9to5google.com/2025/05/20/android-16-settings-redesign/, https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/data/fonts/fonts.xml
16. https://9to5google.com/2025/05/20/google-pixel-at-a-glance-android-16-shrinks/
17. https://9to5google.com/2025/08/22/pixel-weather-native-widgets/
18. https://9to5google.com/2024/08/15/google-search-widget-redesign/
19. https://9to5google.com/2026/05/19/gemini-app-google-io-2026/
20. https://9to5google.com/2025/01/24/gemini-overlay-redesign-rolling-out/, https://9to5google.com/?p=657884, https://tech.yahoo.com/general/articles/google-geminis-compact-ui-160724854.html, https://9to5google.com/2025/08/06/new-gemini-overlay-glow-colors/, https://9to5google.com/2026/03/31/gemini-app-new-glow/
21. https://9to5google.com/2025/08/25/gemini-overlay-pill/, https://9to5google.com/2026/02/26/gemini-overlay-tools-redesign/, https://9to5google.com/2026/04/07/gemini-live-redesign-android/, https://9to5google.com/2026/06/06/gemini-overlay-dynamic-color/
22. https://9to5google.com/?p=729442, https://www.tomsguide.com/ai/gemini-just-got-a-floating-bubble-multitasking-upgrade-thats-a-game-changer-on-android-phones-heres-how-to-use-it, https://9to5google.com/2026/12/12/gemini-live-redesign-type-talk/, https://9to5google.com/2019/10/25/pixel-4-new-assistant-review/
23. https://developer.android.com/develop/ui/compose/glance/build-ui (/theme, /generated-previews), https://developer.android.com/jetpack/androidx/releases/glance, https://raw.githubusercontent.com/androidx/androidx/androidx-main/glance/glance-appwidget/api/current.txt
24. https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ (+AppBar.kt, SheetDefaults.kt, LoadingIndicator.kt, ColorScheme.kt)
25. https://developer.android.com/develop/ui/compose/system/remote-compose, https://www.androidauthority.com/android-widgets-overhaul-remote-compose-3670122/
26. https://developer.android.com/develop/ui/views/appwidgets/enhance
27. https://developer.android.com/reference/android/service/voice/VoiceInteractionSession
28. https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/UiModeManager.java, https://raw.githubusercontent.com/android/compose-samples/main/Reply/app/src/main/java/com/example/reply/ui/theme/Theme.kt
29. https://raw.githubusercontent.com/material-foundation/material-color-utilities/main/typescript/dynamiccolor/variant.ts
30. https://9to5google.com/2025/08/20/android-16-qpr2-beta-1-rebrands-themed-icons-adds-custom-option/ (snippet)
