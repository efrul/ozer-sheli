# tools/github: כלים ל-GitHub

> כלי פיתוח. עודכן: 2026-12-16 · קשור: [עבודה ב-GitHub](../../docs/dev/github.md) · [בדיקות ב-CI](../../docs/dev/testing.md#6-ב-ci) ·
> רץ ב-[`ci.yml`](../../.github/workflows/ci.yml)

| קובץ | מה עושה |
|---|---|
| `bootstrap.sh` | יוצר או מעדכן את התוויות ואת אבני הדרך (Milestones) של המאגר. בעלי המאגר מריצים אותו ידנית |
| `junit_summary.py` | מסכם את תוצאות JUnit של Gradle כטבלה בסיכום העבודה (Job Summary) של ה-CI |

```bash
python3 -m unittest discover -s tools/github    # בדיקות היחידה: gh מדומה, בלי שום קריאה ל-GitHub
```

## `bootstrap.sh`

```bash
tools/github/bootstrap.sh efrul/ozer-sheli --dry-run   # מה ייווצר, בלי לפנות ל-GitHub
tools/github/bootstrap.sh efrul/ozer-sheli             # בלי ארגומנט: המאגר מ-$GITHUB_REPOSITORY
```

- דורש `gh` מחובר (`gh auth login`) עם הרשאת כתיבה ל-issues של המאגר. רק קריאות REST דרך `gh api`. ה-CI לא מריץ אותו.
- **תוויות:** כל התוויות שב-[github.md §3](../../docs/dev/github.md#3-תוויות), עם צבע ותיאור בעברית.
- **אבני דרך:** `v0.1` עד `v1.0`, עם שורת התיאור מתוך [מפת הדרכים](../../docs/roadmap.md).
- אפשר להריץ שוב בכל עת. מה שקיים מתעדכן (צבע ותיאור; תווית שנבדלת רק באותיות גדולות וקטנות מקבלת את השם הנכון),
  מה שחסר נוצר, ושום דבר לא נמחק.
- **תווית חדשה:** מוסיפים אותה גם לטבלה ב-github.md §3 וגם לרשימה `LABELS` בסקריפט, באותו PR. בדיקת יחידה משווה ביניהן.

## `junit_summary.py`

```bash
python3 tools/github/junit_summary.py --title "Core and CLI tests"
python3 tools/github/junit_summary.py --title "Android" 'android/*/build/test-results/**/*.xml'
```

- קורא את קובצי ה-XML ש-Gradle כותב ב-`<מודול>/build/test-results/<משימה>/`, ומקבץ אותם לפי מודול ומשימה.
- טבלה עם מספר הבדיקות, עברו, נכשלו, דולגו וזמן, ומתחתיה הבדיקות שנכשלו עם השורה הראשונה של ההודעה.
- כותב ל-`$GITHUB_STEP_SUMMARY` כשהוא מוגדר, ואחרת לפלט הרגיל. קוד היציאה תמיד `0`: את העבודה מכשיל שלב ה-Gradle.
