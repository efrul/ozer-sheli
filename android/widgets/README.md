# android:widgets

הווידג'טים, ב-Jetpack Glance, לפי [widgets.md](../../docs/design/widgets.md).

| ווידג'ט | גודל | מה |
|---|---|---|
| `commandbar/CommandBarWidget` | 4×1 | שורת פקודה: הקשה פותחת את העוזר להקלדה, המיקרופון פותח אותו להאזנה |
| `list/ListWidget` | 4×2 | רשימה (קניות כברירת מחדל): סימון פריטים מהמסך הראשי, ופתיחה להוספה |
| `list/ListWidgetConfigActivity` | – | בחירת הרשימה כשמוסיפים את הווידג'ט |

- **נתונים:** המודול לא יוצר מסד משלו. האפליקציה מממשת את `WidgetDependenciesProvider` ומעבירה את `ListsRepository`.
  `WidgetUpdater` מרענן את הווידג'טים כשהרשימות משתנות.
- **פתיחת האפליקציה:** `WidgetIntents` בונה intents מפורשים (`OPEN_ASSISTANT` עם `listen` או `type`, ו-`OPEN_LIST`),
  שהאפליקציה מטפלת בהם. כך המודול לא תלוי ב-`:android:app`.
- **צבעים:** צבעי המערכת (dynamic color) דרך `WidgetTheme`, ולא הסגנון שנבחר באפליקציה.
