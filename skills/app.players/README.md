# נגן לפי שם (`app.players`)

נגינה, עצירה, השיר הבא והקודם בנגן שאומרים את שמו, גם כשנגן אחר ניגן אחרון. בלי שם של נגן, הבקשה נשארת של
`media.control` ב-[`core.device`](../core.device/README.md), שמגיע לנגן שניגן אחרון. שיר לפי שם הוא של
[`core.music`](../core.music/README.md).

| | |
|---|---|
| גרסה | 0.1.0 |
| מנוע | `>=0.3.0` (`media.session` נוסף ב-0.3) |
| קטגוריה | `media` |
| הרשאות | אין. לכל הנגנים חוץ מ-Samsung Music צריך גישה להתראות, שמפעילים במסך ההרשאות של העוזר |
| אפליקציות | Samsung Music, מוזיקולט, Spotify, YouTube Music, YouTube, VLC, רדיו FM, Pocket Casts, AntennaPod. כולן רשות |

## כלים

### `player.control`: שליטה בנגן לפי שם

- סוג: פעולה
- פרמטרים: `command` (לנגן, לעצור, הבא, הקודם; חובה), `player` (חובה)
- ביצוע: צעדים. `player.samsung` ל-Samsung Music, ו-`media.session` לכל נגן אחר
- דוגמאות: "תעצור את ספוטיפיי" · "השיר הבא בסמסונג מיוזיק" · "תמשיכי במוזיקולט" · "תכבה את הרדיו"

### `player.now`: מה מתנגן בנגן מסוים

- סוג: שאילתה
- פרמטרים: `player` (חובה)
- ביצוע: יכולת מובנית `media.session`
- דוגמאות: "מה מתנגן בספוטיפיי" · "איזה שיר מנגנים ברדיו" · "מי שר בספוטיפיי"

### כלים פנימיים

- `player.samsung`: מתרגם את הפקודה לשם שלה ב-Samsung Music.
- `player.samsung_send`: שולח את השידור `com.sec.android.app.music.musicservicecommand.…`.

## הערות

- **הנגן צריך להיות פתוח.** `media.session` שולט רק בנגן שכבר ניגן ועדיין פעיל. אם הוא סגור, התשובה מסבירה את זה.
- **מה נבדק בטלפון:** השידורים ל-Samsung Music נבדקו ב-2026-12-18
  ([מחקר §4](../../docs/research/app-integrations.md#4-מוזיקה-ומדיה)). השליטה בנגנים האחרים דרך `media.session` עוד לא
  נבדקה בטלפון.
- **jetAudio** לא ברשימה: היא לא מאפשרת לאפליקציות אחרות לשלוט בה.
- נגן שחסר מוסיפים לרשימה `player`. המזהה הוא שם החבילה שלו.

## בדיקה

```bash
ozer validate --strict skills/app.players && ozer test skills/app.players
```
