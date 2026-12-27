# android:widgets

הווידג'טים, ב-Jetpack Glance, לפי [widgets.md](../../docs/design/widgets.md) (שם גם "מה קיים עכשיו" והחריגות).

| קובץ | מה |
|---|---|
| `commandbar/CommandBarWidget` | סרגל פקודה (3×1 ומעלה): הקלדה, "+" ללכידה מהירה ומיקרופון |
| `list/ListWidget` | רשימה (2×2 ומעלה): סימון פריטים מהמסך הראשי, "+" פותח את הרשימה להוספה |
| `capture/QuickCaptureWidget` | לכידה מהירה (1×1 ומעלה): פתק, תזכורת, לרשימה ודיבור; ב-1×1 כפתור אחד בצורה |
| `note/NoteWidgets` | פתק (2×1 ומעלה) ופתקים (2×2 ומעלה), בצבעי הפתקים מהאפליקציה |
| `nextup/NextUpWidget` | הבא בתור (2×1 ומעלה): תזכורות והשעון המעורר הבא, "בוצע" דרך `CompleteReminderAction` |
| `hebrewdate/HebrewDateWidget` | תאריך עברי (2×1 ומעלה): שורות, או דף של לוח בצורה (`PageFit`); `HebrewDayInfo` עם פרשה, חג, נרות וזמן כשהם ידועים |
| `suggest/SuggestionsWidget` | פעולות מומלצות (2×1 ומעלה, `SuggestionFit`): הדירוג של לוח הבית; הקשה שולחת לעוזר רק את מזהה הפעולה |
| `actions/MyActionsWidget` | הפעולות שלי (1×1 ומעלה): הפעולות שנבחרו מ-`ActionCatalog`; מתג מתחלף במקום דרך `RunActionCallback`, וכל השאר נשלח לעוזר לפי המזהה |
| `listen/ListenWidgets` | הכתבה (1×1), חיוג (1×1, סרגל, ומ-2×2 עם אנשי קשר) ושיר (3×1 ומעלה): פותחים את העוזר מקשיב לכלי אחד, דרך הפעולה `Listen` שלהם בקטלוג |
| `zmanim/ZmanimWidget` | זמני היום (2×1 ומעלה, `ZmanimPlan`): עשרה מהזמנים של היום (`dayZmanim`, מ-`DayZmanim.day` של מסך זמני היום), הבא מודגש; נגיעה פותחת את המסך; מצויר מחדש כשהבא עובר |
| `minyan/MinyanimWidget` | מניינים (2×1 ומעלה): התפילות הקרובות (`comingMinyanim`), מצוירות ב-`TimesContent` של זמני היום; נגיעה פותחת את מסך המניינים; מצויר מחדש כשהבא עובר (`TimesWidgetReceiver`) |
| `month/MonthWidget` | חודש (4×3 ומעלה): החודש של הלוח (`month`, מ-`markedMonth` ו-`forWidget` של `ui/calendar`), עם התאריכים שהוא מציג, המילויים והקווים; החיצים משנים את החודש של המופע (`ShownMonth`, `MoveMonthAction`), ונגיעה ביום פותחת אותו (`openCalendar`) |
| `month/MonthGrid` | הימים של "חודש", כתצוגות משלנו (`layout/widget_month_grid`, `layout/widget_month_day`) ולא של Glance, כדי שהעדכון יהיה קטן מספיק גם באנדרואיד ישן; הצבעים לפי יום ולילה, כמו בשאר הווידג'ט |
| `WidgetDates` | שעות וימים בעברית: "היום", "מחר", "יום רביעי", "16.12" |
| `config/WidgetSettings` | ההגדרות של מופע: סגנון, שקיפות, צורה ותוכן. נשמרות במצב של Glance לכל `appWidgetId` |
| `config/WidgetKind` | הקטלוג: ה-receiver, השם, הצורה והגודל של התצוגה המקדימה של כל ווידג'ט |
| `config/WidgetConfigActivity` | מסך ההגדרה המשותף, על הטפט, עם תצוגה מקדימה חיה (`WidgetConfigScreen`) |
| `style/WidgetPalette` | ששת הסגנונות כצבעים (`WidgetTheme`), סף הניגודיות של "שקוף" (`Contrast`) ומידע על הטפט |
| `style/Fit` | מה נכנס בגודל שניתן: `TextRoom` מודד טקסט כמו הטלפון, `CellGrid` בוחר עמודות ושורות, `largestText` את גודל הטקסט |
| `style/Tiles` | אריחים של אייקון ושם (`TileFit`), אותו דבר בכל ווידג'ט של פעולות |
| `style/WidgetParts` | חלקים משותפים: `WidgetFrame` (רקע וצורה), `ItemSurface`, `RoundIcon`, `AddButton`, `AccentButton`, `WidgetHeader`, `EmptyState` |
| `WidgetPreviews` | תצוגות מקדימות שנוצרות לבוחר הווידג'טים (אנדרואיד 15 ומעלה), פעם אחת לכל גרסה |
| `WidgetUpdater` | רענון אחרי שינוי ברשימות, בפתקים, בתזכורות, בדירוג ההצעות או בסגנון האפליקציה, עם debounce של 500ms |

- **נתונים:** המודול לא יוצר מסד משלו. האפליקציה מממשת את `WidgetDependenciesProvider`, ו-`AppGraph` מממש את
  `WidgetDependencies`: רשימות, פתקים, תזכורות, הגדרות, הפעולות המומלצות (`SuggestionFeed`), שעון, התאריך העברי של
  יום (`hebrewDay`), השעון המעורר הבא, האירועים הקרובים ביומן (`upcomingEvents`, ריק בלי גישה ליומן), סימון תזכורת
  כבוצעה, הפעולות שאפשר לבחור (`actions`), המצב של המתגים (`switchStates`), החלפה של מתג בלי חלון (`runInPlace`), וזמני
  היום והמקום שלהם (`dayZmanim`, ‏`zmanimPlaceName`). כך המודול לא תלוי ב-`:android:app`.
- **פתיחת האפליקציה:** `WidgetIntents` בונה intents מפורשים (`OPEN_ASSISTANT` עם `open`, `listen`, `type`, `create`
  `run` או `action`, `OPEN_LIST`, `OPEN_NOTE`, `OPEN_NOTES` ו-`OPEN_REMINDERS`), שהאפליקציה מטפלת בהם, ואירוע ביומן
  (`openCalendarEvent`), שנפתח באפליקציית היומן. `run` נושא רק את מזהה
  הפעולה המומלצת (`EXTRA_SUGGESTION_ID`), ו-`action` רק את מזהה הפעולה של "הפעולות שלי" (`EXTRA_ACTION_ID`), אף פעם לא
  טקסט של בקשה.
- **זמן:** "הבא בתור", "תאריך עברי" ו"פעולות מומלצות" מתעדכנים כל חצי שעה. ה-receivers של שני הראשונים מרעננים
  כשהשעון המעורר הבא, השעה או אזור הזמן משתנים. "תאריך עברי" מצטייר מחדש גם כשהזמן שהוא מציג עובר ובשקיעה, שבה מתחלף
  התאריך העברי (`HebrewDayInfo.evening`, `turnsAt`).
- **רקעים וצורות:** drawables לבנים ב-`res/drawable/widget_*` שנצבעים בצבע הסגנון. הצורות (Cookie, Arch)
  נוצרו מ-`MaterialShapes` של M3 Expressive.
- **בדיקות:** `WidgetFitTest` ו-`ZmanimPlanTest` (מה נכנס בכל גודל), `WidgetSettingsTest`, `ContrastTest`, `MonthWidgetTest` (החיצים, גודל המספרים), `WidgetContentTest` (סדר "הבא בתור", בחירת הפתקים, הפעולות
  המומלצות, ימים ושעות) ו-`WidgetIntentsTest` (פעולה מומלצת נשלחת רק לפי מזהה) כאן. צילומי המסך של הווידג'טים ושל
  מסך ההגדרה (`WidgetScreenshotTest`, ובכל הגדלים `WidgetSizesScreenshotTest`) והבדיקה שכל עדכון קטן מספיק (`WidgetWeightTest`) נמצאים ב-`:android:app`, כי שם
  Roborazzi והנתונים.
