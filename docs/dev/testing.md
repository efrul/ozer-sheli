# בדיקות

> עודכן: 2026-12-16

## 1. השכבות

| שכבה | מה בודקים | כלי | איפה | זמן |
|---|---|---|---|---|
| ליבה | נרמול, תבניות, משבצות, ציון, תוכניות, builtins | JUnit 5 | `core/*/src/test` | שניות |
| חבילות | כל `examples` ו-`negatives` של כל כלי, ו-`tests.yaml` | `ozer test` | `skills/*` | שניות |
| מבחן ההבנה | דיוק מול `nlu-data/benchmark/he/` | `ozer bench` | CI | עשרות שניות |
| אנדרואיד (לוגיקה) | Room ומיגרציות שלו (`MigrationTest`), מבצעים, חימוש התראות | Robolectric | `android/*/src/test` | דקה |
| צילומי מסך | מסכים, חלון העוזר, ווידג'טים, בסגנונות שונים | Roborazzi | `android/*/src/test` | דקות |
| הרצה אמיתית | התקנה, פתיחה, הגדרה כעוזר, לחיצות | APK-Runner / אמולטור | GitHub Actions | 10–20 דקות |

## 2. כללים

- **תיקון באג = בדיקה** שנכשלת לפני התיקון ועוברת אחריו.
- **כלי חדש = דוגמאות:** לפחות 10 `examples` ו-3 `negatives`. פחות מ-3 דוגמאות היא שגיאה תמיד; פחות מ-10 דוגמאות
  או מ-3 שליליות היא אזהרה, וה-CI מריץ `ozer validate --strict` שהופך אזהרות לשגיאות. כלי פנימי (בלי `sentences`) פטור.
- **שינוי בהבנה = מבחן:** ירידה של יותר מנקודת אחוז בכוונה כלשהי במבחן חוסמת את ה-PR. שיפור מעדכן את קובץ הבסיס
  (`nlu-data/benchmark/baseline.json`) באותו PR.
- **שינוי עיצוב = צילומים:** מריצים `recordRoborazzi`, ומצרפים לפני/אחרי לתיאור ה-PR.
- בדיקות לא תלויות בשעון אמיתי, באזור זמן או ברשת: `Clock` מוזרק, אזור הזמן קבוע (`Asia/Jerusalem`).

## 3. צילומי מסך (Roborazzi)

- **מכשירים:** טלפון (411×891dp), טלפון קטן (360×640dp), טאבלט (840×1200dp) למסכים שתומכים.
- **שפה:** עברית, RTL. **ערכות:** בהיר, כהה. **סגנונות:** דינמי (צבע מקור קבוע), אקספרסיבי, ניגודיות גבוהה.
- **גודל גופן:** 100% ו-130%.
- קבצי הייחוס נשמרים ב-`android/<module>/src/test/screenshots/`. ב-CI מורץ `verify`, ודוח ההשוואה עולה כ-artifact.

## 4. הרצה אמיתית: APK-Runner

[APK-Runner](https://github.com/nochem-fm/APK-Runner-tool) מריץ APK ב-Robolectric או באמולטור אמיתי ב-GitHub Actions,
ומחזיר צילומי מסך ווידאו. אנחנו משתמשים ב-workflow הרב-פעמי שלו:

```yaml
jobs:
  apk-test:
    uses: nochem-fm/APK-Runner-tool/.github/workflows/apk-test.yml@main
    with:
      apk-artifact: apk-under-test # ה-artifact שה-job הקודם העלה
      apk: app-debug.apk           # הנתיב של ה-APK בתוך ה-artifact
      backend: emulator            # auto / robolectric / emulator / both
      locale: he-IL
      emulator-api: 36
      video: true
```

- רץ ידנית (`workflow_dispatch`), על PR עם התווית `run:emulator`, ולפני כל Release.
- צילומי המסך מודפסים ביומן העבודה (base64) ונשמרים כ-artifact.
- התרחישים: התקנה → פתיחה → היכרות → הגדרה כעוזר → פתיחת חלון העוזר → בקשה בהקלדה → תוצאה.

## 5. מבחן ההבנה

```bash
ozer bench                               # כל המבחן, מול baseline.json
ozer bench --pack notes --noise          # חבילה אחת, עם רעש
ozer bench --report build/bench.md       # דוח Markdown (ה-CI מצרף אותו לסיכום העבודה)
```

הפורמט, המדדים והיעדים: [nlu/evaluation.md](../nlu/evaluation.md).

## 6. ב-CI

| Workflow | מתי | מה |
|---|---|---|
| `ci.yml` | כל PR ודחיפה ל-`main` | תיעוד (קישורים, מפת פרויקט), ליבה, חבילות, מבחן, אנדרואיד, צילומי מסך, APK כ-artifact |
| `apk-test.yml` | ידני / תווית / לפני Release | APK-Runner באמולטור |
| `release.yml` | תגית `v*` | בנייה חתומה, `update.json`, `catalog.json`, חבילות, Release |

תוצאות JUnit מוצגות בסיכום העבודה (Job Summary), ודוחות Roborazzi ומבחן ההבנה עולים כ-artifacts.
