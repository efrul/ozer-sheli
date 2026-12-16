# android:widgets

הווידג'טים, ב-Jetpack Glance, לפי [widgets.md](../../docs/design/widgets.md) (שם גם "מה קיים עכשיו" והחריגות).

| קובץ | מה |
|---|---|
| `commandbar/CommandBarWidget` | סרגל פקודה (4×1, 5×1): הקלדה, "+" ללכידה מהירה ומיקרופון |
| `list/ListWidget` | רשימה (2×2 עד 4×4): סימון פריטים מהמסך הראשי, "+" פותח את הרשימה להוספה |
| `config/WidgetSettings` | ההגדרות של מופע: סגנון, שקיפות, צורה ותוכן. נשמרות במצב של Glance לכל `appWidgetId` |
| `config/WidgetKind` | הקטלוג: ה-receiver, השם, הצורה והגודל של התצוגה המקדימה של כל ווידג'ט |
| `config/WidgetConfigActivity` | מסך ההגדרה המשותף, על הטפט, עם תצוגה מקדימה חיה (`WidgetConfigScreen`) |
| `style/WidgetPalette` | ששת הסגנונות כצבעים (`WidgetTheme`), סף הניגודיות של "שקוף" (`Contrast`) ומידע על הטפט |
| `style/WidgetParts` | חלקים משותפים: `WidgetFrame` (רקע וצורה), `ItemSurface`, `ShapedIcon`, `AccentButton` |
| `WidgetPreviews` | תצוגות מקדימות שנוצרות לבוחר הווידג'טים (אנדרואיד 15 ומעלה), פעם אחת לכל גרסה |
| `WidgetUpdater` | רענון אחרי שינוי בנתונים או בסגנון האפליקציה, עם debounce של 500ms |

- **נתונים:** המודול לא יוצר מסד משלו. האפליקציה מממשת את `WidgetDependenciesProvider`, ו-`AppGraph` מממש את
  `WidgetDependencies` (רשימות והגדרות). כך המודול לא תלוי ב-`:android:app`.
- **פתיחת האפליקציה:** `WidgetIntents` בונה intents מפורשים (`OPEN_ASSISTANT` עם `open`, `listen`, `type` או `create`,
  ו-`OPEN_LIST`), שהאפליקציה מטפלת בהם.
- **רקעים וצורות:** drawables לבנים ב-`res/drawable/widget_*` שנצבעים בצבע הסגנון. הצורות (Cookie, Arch, Sunny,
  Clover) נוצרו מ-`MaterialShapes` של M3 Expressive.
- **בדיקות:** `WidgetSettingsTest` ו-`ContrastTest` כאן. צילומי המסך של הווידג'טים ושל מסך ההגדרה נמצאים
  ב-`:android:app` (`WidgetScreenshotTest`), כי שם Roborazzi.
