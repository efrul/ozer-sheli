# MacroDroid (`app.macrodroid`)

הפעלת מאקרו לפי השם שלו. כך אפשר לבקש מהעוזר כל מה שמאקרו של MacroDroid יודע לעשות.

| | |
|---|---|
| גרסה | 0.1.1 |
| מנוע | `>=0.5.0` (בגלל `summary`) |
| קטגוריה | `automation` |
| הרשאות | אין |
| אפליקציות | MacroDroid (`com.arlosoft.macrodroid`), חובה |

## כלים

### `macro.run`: הפעלת מאקרו

- סוג: פעולה
- פרמטרים: `macro` (שם המאקרו, חובה)
- ביצוע: Intent. `VIEW macrodroid://googleassistactions?macro=…` לחבילה של MacroDroid
- דוגמאות: "תפעיל את המאקרו שינה" · "תריצי מאקרו בוקר" · "תפעיל במאקרודרויד את מצב לימוד"

## הערות

- **השם צריך להיות כמו ב-MacroDroid.** כשאין מאקרו בשם הזה, MacroDroid נסגרת בלי הודעה, והעוזר לא יודע על זה. לכן הוא
  אומר "ביקשתי מ-MacroDroid להפעיל…", ולא שהמאקרו רץ.
- מילה כמו "טוב" או "תודה" בסוף השם נשמטת כרגע ("לילה טוב" מגיע כ"לילה"), ולכן כדאי לתת למאקרו שם בלעדיהן.
- **מה נבדק:** ב-2026-12-18 MacroDroid קיבלה בקשה כזו בטלפון, עם שם שלא קיים
  ([מחקר §8](../../docs/research/app-integrations.md#8-אוטומציה-ומכשיר)). מאקרו אמיתי עוד לא הורץ.

## בדיקה

```bash
ozer validate --strict skills/app.macrodroid && ozer test skills/app.macrodroid
```
