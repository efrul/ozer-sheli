# ניווט (`core.navigation`)

ניווט ליעד ב-Waze, ואם אינו מותקן ב-Google Maps או באפליקציית מפות אחרת.

| | |
|---|---|
| גרסה | 0.1.0 |
| מנוע | `>=0.1.0` |
| קטגוריה | `navigation` |
| הרשאות | אין |
| אפליקציות | `com.google.android.apps.maps`, `com.waze` (לפחות אחת, לפי הכלי) |

## כלים

### `navigate.to`: ניווט ליעד

מתחיל ניווט ליעד (כתובת, מקום, 'הביתה', 'לעבודה').

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.waze`
- גיבוי: `navigate.maps`, `navigate.geo`
- דוגמאות: "נווט לקניון עזריאלי" · "תנווטי אותי לדיזנגוף סנטר" · "תנווט לבית של סבתא" · "ניווט לנמל התעופה"

### `navigate.home`: ניווט הביתה או לעבודה

ניווט לכתובת הבית או העבודה ששמורה ב-Waze.

- סוג: פעולה
- פרמטרים: `place` (בחירה מרשימה, רשימה `saved_place`, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.waze`
- דוגמאות: "תנווט הביתה" · "נווט לעבודה" · "תנווטי אותי הביתה" · "ניווט הביתה"

### `navigate.maps`: ניווט ב-Google Maps

מתחיל ניווט ב-Google Maps. משמש גם כגיבוי כש-Waze אינו מותקן.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.google.android.apps.maps`
- גיבוי: `navigate.geo`
- דוגמאות: "תנווט לעבודה בגוגל מפות" · "תנווטי אותי לחיפה עם גוגל מאפס" · "גוגל מפות לתל אביב" · "נווט הביתה בגוגל מפות"

### `navigate.geo`: פתיחה במפות

כלי פנימי: פותח את היעד בכל אפליקציית מפות שמותקנת.

- סוג: פעולה · כלי פנימי
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW`

## הערות

- סדר הניסיון: Waze, אחריו Google Maps, ואחריו כל אפליקציית מפות (`geo:`).
- "הביתה" ו"לעבודה" (`navigate.home`) משתמשים בכתובות ששמורות ב-Waze. בלי Waze אפשר לומר את הכתובת עצמה.

## בדיקה

```bash
ozer validate --strict skills/core.navigation
ozer test skills/core.navigation
```

איך לכתוב ולשנות חבילה: [מדריך הכתיבה](../../docs/skills-system/authoring.md) · [פורמט החבילה](../../docs/skills-system/pack-format.md).
