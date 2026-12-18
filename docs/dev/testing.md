# בדיקות

> עודכן: 2026-12-18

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
      apk: app-release.apk         # הנתיב של ה-APK בתוך ה-artifact
      backend: emulator            # auto / robolectric / emulator / both
      locale: he-IL
      emulator-api: 36
      video: true
```

- רץ ידנית (`workflow_dispatch`), על PR עם התווית `run:emulator`, ולפני כל Release.
- ה-APK שנבדק הוא גרסת השחרור, אחרי R8, כמו שמשתמשים מקבלים אותה, וחתום במפתח זמני שנוצר להרצה. כך מחלקה ש-R8 הסיר
  בטעות מתגלה כאן ([ADR-0013](../adr/0013-r8-without-obfuscation.md)).
- צילומי המסך מודפסים ביומן העבודה (base64) ונשמרים כ-artifact.
- מה רץ: התקנה, פתיחה, סיור אוטומטי בשמונה רכיבים, וידאו של המסך, והתרחישים שב-
  [`.github/apk-test/typed-requests.json`](../../.github/apk-test/typed-requests.json): חמש בקשות שמוקלדות בסרגל הפקודה
  (רשימה, תזכורת, פתק, חישוב ושעון מעורר), וכל אחת נבדקת לפי התשובה. בבקשה לרשימה נבדק גם שהרשימה החדשה מופיעה בלוח
  הבית ("0 מתוך 2"). כל תרחיש מתחיל כשהאפליקציה סגורה.
- הרצה מקומית ב-Robolectric, בלי אמולטור, מהתיקייה `apk-runner` שבעותק של APK-Runner-tool:

  ```bash
  python3 apkrun run path/to/app-release.apk path/to/ozer-sheli/.github/apk-test/typed-requests.json --screens
  ```

  מגבלות הסימולציה: אין בה אפליקציית שעון, ולכן תרחיש השעון המעורר נכשל בה ועובר רק באמולטור. לוח הבית מתעדכן בה רק
  בתרחיש הראשון של כל הרצה, ורק אחרי צילום מסך, ולכן תרחיש הרשימה ראשון בקובץ ומצלם לפני שהוא בודק את הלוח. האנימציות
  בה פועלות, ולכן אנימציה שלא נגמרת תוקעת אותה: כך התגלה שהגל בכרטיס הרשימה נע בלי סוף.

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
| `ci.yml` | כל PR ודחיפה ל-`main` | תיעוד (קישורים, מפת פרויקט), ליבה, חבילות, מבחן, אנדרואיד, צילומי מסך, APK כ-artifact, ובניית גרסת השחרור (R8) |
| `apk-test.yml` | ידני / תווית / לפני Release | APK-Runner באמולטור על גרסת השחרור: סיור, ובקשות בהקלדה עם בדיקת התשובות |
| `release.yml` | תגית `v*` | בנייה חתומה, `update.json`, `catalog.json`, חבילות, Release |

תוצאות JUnit מוצגות בסיכום העבודה (Job Summary), ודוחות Roborazzi ומבחן ההבנה עולים כ-artifacts.

**הורדות מ-Maven Central:** כשהרבה ריצות מורידות בבת אחת, Maven Central עונה 429 (Too Many Requests). Gradle מנסה שוב
אחרי 429, אבל כברירת מחדל שלוש פעמים בתוך כשלוש שניות, ואז העבודה נכשלת. ב-CI הפעולה `.github/actions/setup-build`
מגדירה שישה ניסיונות, עם המתנה של 5, 10, 20, 40 ו-80 שניות (`org.gradle.internal.repository.max.tentatives`
ו-`initial.backoff`). בנייה מקומית נשארת עם ברירות המחדל של Gradle.
