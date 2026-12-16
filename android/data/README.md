# android:data

הנתונים של העוזר במכשיר: Room לפתקים, לתזכורות, לרשימות ולהיסטוריה, ו-DataStore להגדרות. בלי רשת.

## מה יש כאן

| קובץ | מה |
|---|---|
| `model/Entities.kt` | `Note`, `Reminder` (עם `ReminderRepeat`), `TaskList`, `ListItem`, `HistoryEntry`, ותצוגות כמו `ListSummary` |
| `db/Daos.kt`, `db/OzerDatabase.kt` | ה-DAO-ים ומסד הנתונים. `OzerDatabase.create(context)` לאפליקציה, `inMemory(context)` לבדיקות |
| `repo/Repositories.kt` | `NotesRepository`, `RemindersRepository`, `ListsRepository`, `HistoryRepository`: מה שהמסכים וה-builtins משתמשים בו |
| `repo/HebrewText.kt` | נרמול עברית לחיפוש ולהתאמה: בלי ניקוד ופיסוק, ו-"רשימת הקניות" → "קניות" |
| `prefs/SettingsRepository.kt` | מראה (סגנון, צורות, מצב כהה), עוזר (מנוע דיבור, האזנה אוטומטית, היסטוריה) והגדרות העדכונים (אוטומטי / לשאול / כבוי, ערוץ, הורדה רק ב-Wi-Fi, מקור). המצב של הבודק עצמו (ETag, הבדיקה האחרונה) נשמר באפליקציה |

הסכמה של Room נשמרת ב-[schemas/](schemas/) (‏`exportSchema`), כדי שכל שינוי יגיע עם migration ובדיקה.

## בדיקות

```bash
./gradlew :android:data:testDebugUnitTest
```

Robolectric עם מסד בזיכרון: פתקים (יצירה, הוספה, חיפוש ושחזור), רשימות (מציאה לפי שם, הוספה, סימון וניקוי), תזכורות
חוזרות ונודניק (ימי חול: א׳–ה׳), היסטוריה והגדרות.
