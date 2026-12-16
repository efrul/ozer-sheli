# android:widgets

הווידג'טים, ב-Jetpack Glance, לפי [widgets.md](../../docs/design/widgets.md) (שם גם "מה קיים עכשיו" והחריגות).

| קובץ | מה |
|---|---|
| `commandbar/CommandBarWidget` | סרגל פקודה (4×1, 5×1): הקלדה, "+" ללכידה מהירה ומיקרופון |
| `list/ListWidget` | רשימה (2×2 עד 4×4): סימון פריטים מהמסך הראשי, "+" פותח את הרשימה להוספה |
| `capture/QuickCaptureWidget` | לכידה מהירה (1×1 עד 2×3): פתק, תזכורת, לרשימה ודיבור; ב-1×1 כפתור אחד בצורה |
| `note/NoteWidgets` | פתק (2×1, 2×2, 4×2) ופתקים (4×2 עד 4×4), בצבעי הפתקים מהאפליקציה |
| `nextup/NextUpWidget` | הבא בתור (2×1, 4×1, 4×2): תזכורות והשעון המעורר הבא, "בוצע" דרך `CompleteReminderAction` |
| `hebrewdate/HebrewDateWidget` | תאריך עברי (2×1, 4×1, 2×2 בצורה); `HebrewDayInfo` עם פרשה, חג, נרות וזמן כשהם ידועים |
| `WidgetDates` | שעות וימים בעברית: "היום", "מחר", "יום רביעי", "16.12" |
| `config/WidgetSettings` | ההגדרות של מופע: סגנון, שקיפות, צורה ותוכן. נשמרות במצב של Glance לכל `appWidgetId` |
| `config/WidgetKind` | הקטלוג: ה-receiver, השם, הצורה והגודל של התצוגה המקדימה של כל ווידג'ט |
| `config/WidgetConfigActivity` | מסך ההגדרה המשותף, על הטפט, עם תצוגה מקדימה חיה (`WidgetConfigScreen`) |
| `style/WidgetPalette` | ששת הסגנונות כצבעים (`WidgetTheme`), סף הניגודיות של "שקוף" (`Contrast`) ומידע על הטפט |
| `style/WidgetParts` | חלקים משותפים: `WidgetFrame` (רקע וצורה), `ItemSurface`, `ShapedIcon`, `AccentButton`, `WidgetHeader`, `EmptyState` |
| `WidgetPreviews` | תצוגות מקדימות שנוצרות לבוחר הווידג'טים (אנדרואיד 15 ומעלה), פעם אחת לכל גרסה |
| `WidgetUpdater` | רענון אחרי שינוי ברשימות, בפתקים, בתזכורות או בסגנון האפליקציה, עם debounce של 500ms |

- **נתונים:** המודול לא יוצר מסד משלו. האפליקציה מממשת את `WidgetDependenciesProvider`, ו-`AppGraph` מממש את
  `WidgetDependencies`: רשימות, פתקים, תזכורות, הגדרות, שעון, התאריך העברי של יום (`hebrewDay`), השעון המעורר הבא
  וסימון תזכורת כבוצעה. כך המודול לא תלוי ב-`:android:app`.
- **פתיחת האפליקציה:** `WidgetIntents` בונה intents מפורשים (`OPEN_ASSISTANT` עם `open`, `listen`, `type` או `create`,
  `OPEN_LIST`, `OPEN_NOTE`, `OPEN_NOTES` ו-`OPEN_REMINDERS`), שהאפליקציה מטפלת בהם.
- **זמן:** "הבא בתור" ו"תאריך עברי" מתעדכנים כל חצי שעה, וה-receivers שלהם מרעננים כשהשעון המעורר הבא, השעה או אזור
  הזמן משתנים.
- **רקעים וצורות:** drawables לבנים ב-`res/drawable/widget_*` שנצבעים בצבע הסגנון. הצורות (Cookie, Arch, Sunny,
  Clover) נוצרו מ-`MaterialShapes` של M3 Expressive.
- **בדיקות:** `WidgetSettingsTest`, `ContrastTest` ו-`WidgetContentTest` (סדר "הבא בתור", בחירת הפתקים, ימים ושעות)
  כאן. צילומי המסך של הווידג'טים ושל מסך ההגדרה נמצאים ב-`:android:app` (`WidgetScreenshotTest`), כי שם Roborazzi.
