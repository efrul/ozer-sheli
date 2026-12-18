# Plan IR: תוכנית ביצוע לבקשות פשוטות ומורכבות

> מפרט. עודכן: 2026-12-18 · מימוש: `core/engine` · סכמה: [`schemas/ozer-plan.schema.json`](../../schemas/ozer-plan.schema.json)
> קשור: [מערכת הכישורים](README.md) · [בקשות מורכבות בהבנה](../nlu/stage1-rules.md#5-בקשות-מורכבות) · [אוטומציות](../platform/automation.md)

## 1. למה צריך שכבת ביניים

ההבנה (כללים, מודל או מתכנן) לא מפעילה דבר בעצמה. היא מייצרת **תוכנית**, אובייקט JSON שאפשר:
- להציג למשתמש לאישור ("כאשר… אז…"),
- לשמור כאוטומציה ולהריץ שוב,
- לבדוק מול הסכמות של הכלים, כדי שגם מתכנן AI לא יוכל להפעיל משהו לא מוגדר,
- לבדוק בבדיקות אוטומטיות בלי מכשיר.

## 2. המבנה

```json
{
  "ir": "ozer-plan/1",
  "kind": "immediate",
  "trigger": null,
  "conditions": null,
  "steps": [
    { "id": "s1", "call": "contacts.find", "args": { "query": "אמא" } },
    { "id": "s2", "call": "whatsapp.send",
      "args": { "phone": "{s1.intl}", "text": "אני בדרך" },
      "if": "s1.found" }
  ],
  "options": { "confirm": "auto", "repeat": "once" },
  "source": { "utterance": "תשלח לאמא בווטסאפ שאני בדרך", "engine": "rules@0.1.0", "score": 0.91 }
}
```

| שדה | משמעות |
|---|---|
| `ir` | גרסת הפורמט |
| `kind` | `immediate` (מבוצע עכשיו) או `automation` (נשמר ומחכה לטריגר) |
| `trigger` | צעד אחד מסוג `trigger`. חובה ב-`automation` |
| `conditions` | עץ תנאים (`all` / `any` / `not` / צעד מסוג `condition`). נבדק בכל הפעלה, לפני הצעדים |
| `steps` | צעדים לפי הסדר. `id` ייחודי, `call` = מזהה כלי, `args` = ערכים או תבניות, `if` = תנאי, `as` = שם חלופי לתוצאה |
| `options.confirm` | `auto` (לפי הכלים), `always`, `never` (רק לאוטומציות שהמשתמש אישר) |
| `options.repeat` | `once` (פעם אחת ואז כבוי), `always`, או `{ "times": 3 }`. נספרת רק הפעלה שהתנאים שלה התקיימו |
| `options.cooldown` | זמן מינימלי בין הפעלות, למשל `PT10M`, כדי למנוע ריצה כפולה. בלי: דקה ([automation.md §6](../platform/automation.md#6-בטיחות)) |
| `source` | מאיפה הגיעה התוכנית: לשקיפות, לדיבוג ולשיפור ההבנה |

## 3. משתנים ותבניות

- `{s1.phone}`: שדה מתוצאת צעד קודם.
- `{trigger.text}`: נתונים מהטריגר (למשל תוכן ההודעה שהתקבלה).
- `{now.time}`, `{now.date}`, `{now.hebdate}`: זמן הביצוע.
- מסננים כמו בפורמט החבילה: `{s1.name|default:איש קשר}`.

ערך שהוא תבנית מלאה אחת (`"{s1.count}"`) שומר על הטיפוס שלו (מספר נשאר מספר). תבנית בתוך טקסט הופכת למחרוזת.

## 4. תנאים

שפת ביטויים קטנה ובטוחה. אין גישה לקוד, רק להשוואות ולוגיקה:

```text
s1.found
s1.percent < 20
trigger.app == "com.whatsapp" && now.hour >= 22
not(s2.ok)
```

אופרטורים: `== != < <= > >= && || !`, `not()`, `in [..]`, מחרוזות במרכאות, מספרים ו-`true`/`false`.
ביטוי לא תקין נדחה בשלב האימות, לא בזמן הריצה.

ב-`if` של צעד אפשר לפנות לתוצאות של צעדים קודמים (לפי `as` או `id`) ולפרמטרים של הכלי, למשל `!destination.saved`.
כך כותבים "אם/אחרת": שני צעדים עם תנאים הפוכים.

תנאים מורכבים ב-`conditions` נכתבים כעץ:

```json
{ "all": [
    { "call": "condition.time.between", "args": { "from": "22:00", "to": "06:00" } },
    { "not": { "call": "condition.charging" } }
] }
```

## 5. דוגמאות

**רצף:** "תכוון טיימר לעשר דקות ואז תדליק את הפנס"

```json
{ "ir": "ozer-plan/1", "kind": "immediate",
  "steps": [
    { "id": "s1", "call": "timer.set", "args": { "duration": 600 } },
    { "id": "s2", "call": "torch.set", "args": { "on": true } } ] }
```

**תנאי עכשיו:** "אם הסוללה מתחת ל-20 אחוז תפעיל חיסכון בסוללה"

```json
{ "ir": "ozer-plan/1", "kind": "immediate",
  "conditions": { "call": "condition.battery.below", "args": { "percent": 20 } },
  "steps": [ { "id": "s1", "call": "settings.open", "args": { "panel": "battery_saver" } } ] }
```

**אוטומציה:** "כשאני מגיע הביתה תדליק וויפי ותזכיר לי לקחת כביסה"

```json
{ "ir": "ozer-plan/1", "kind": "automation",
  "trigger": { "call": "trigger.location.arrive", "args": { "place": "home" } },
  "steps": [
    { "id": "s1", "call": "settings.open", "args": { "panel": "wifi" } },
    { "id": "s2", "call": "reminder.notify", "args": { "text": "לקחת כביסה" } } ],
  "options": { "repeat": "always", "cooldown": "PT30M" } }
```

הערה: אנדרואיד לא מאפשר לאפליקציה רגילה להדליק וויפי ישירות. לכן "תדליק וויפי" פותח את לוח הוויפי, ובאוטומציה הוא
שולח התראה שהקשה עליה פותחת את הלוח. כל מגבלה כזו מוצגת בכרטיס התוכנית. ראו [builtins.md](builtins.md).

**כניסת שבת:** "בכל כניסת שבת תעביר את הטלפון למצב שקט"

```json
{ "ir": "ozer-plan/1", "kind": "automation",
  "trigger": { "call": "trigger.zmanim", "args": { "event": "candle_lighting", "offset": "-PT5M" } },
  "steps": [ { "id": "s1", "call": "dnd.set", "args": { "mode": "silent" } } ],
  "options": { "repeat": "always" } }
```

## 6. ביצוע (`PlanRunner`)

1. **אימות:** כל `call` קיים ומותקן, `args` תואמים לסכמת הפרמטרים, הביטויים תקינים, ואין הפניה לצעד שעוד לא רץ.
2. **פתרון ישויות:** איש קשר, אפליקציה, מקום. בדו-משמעות הריצה עוצרת וממתינה לבחירה. (במימוש הנוכחי `EntityResolver`
   מחזיר התאמה אחת או כלום; הבחירה בין כמה התאמות עוד לא ממומשת.)
3. **אישור:** לפי `options.confirm` ומדיניות כל כלי. אוטומציה חדשה תמיד מוצגת לאישור לפני השמירה.
4. **ריצה:** הצעדים רצים לפי הסדר. צעד שנכשל עוצר את הריצה, אלא אם הוגדר לו `"onError": "continue"`.
5. **דוח:** `RunReport` מכיל לכל צעד את המצב, התוצאה, הזמן וה-undo, ואת טקסט התגובה המשולב.

בגרסה 1 אין לולאות ואין צעדים מקבילים. זה מכוון: התוכניות צריכות להיות קצרות, מובנות וניתנות להצגה.
