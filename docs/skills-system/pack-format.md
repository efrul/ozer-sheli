# פורמט חבילת כישורים: `ozer-pack/1`

> מפרט. עודכן: 2026-12-17 · מימוש: `core/skills` · סכמה: [`schemas/ozer-pack.schema.json`](../../schemas/ozer-pack.schema.json)
> קשור: [מערכת הכישורים](README.md) · [תחביר משפטים](../nlu/stage1-rules.md#2-תחביר-התבניות-ozer-sentences1) · [Plan IR](plan-ir.md) · [יכולות מובנות](builtins.md)

המפרט נכתב בעברית, והשדות באנגלית. כל שדה שלא מופיע כאן אסור (הסכמה סגורה), חוץ מ-`x-*` להרחבות ניסיוניות.

## 1. מבנה

**מקור (בגיט):**

```text
skills/<pack-id>/
├── pack.yaml        # חובה: מניפסט, לקסיקון, רשימות, כלים
├── README.md        # חובה: תיאור לבני אדם, דוגמאות, הרשאות
├── tests.yaml       # אופציונלי: בדיקות נוספות (בקשות מורכבות, הקשר)
└── icons/           # אופציונלי: אייקונים (SVG)
```

**אריזה:** `<pack-id>-<version>.ozpack` הוא קובץ zip של התיקייה, ובתוספת:
- `pack.json`: אותו תוכן ב-JSON קנוני, לטעינה מהירה במכשיר.
- `SIGNATURE`: חתימת ed25519 על `pack.json` (חבילות רשמיות).

**ייבוא:** האפליקציה מקבלת `.ozpack`, וגם `pack.yaml` או `pack.json` בודדים.

## 2. מניפסט

```yaml
format: ozer-pack/1            # חובה
id: core.time.alarms           # חובה: [a-z0-9]+(\.[a-z0-9_-]+)+ , ייחודי
version: 0.1.0                 # חובה: SemVer
engine: ">=0.1.0"              # חובה: טווח גרסאות מנוע תואם
name: { he: "שעונים מעוררים וטיימרים", en: "Alarms & timers" }   # חובה (he חובה)
description: { he: "כיוון שעון מעורר, טיימר ומעבר לשעונים." }
category: time/alarms          # ברירת מחדל לכלים בחבילה; חייבת להופיע ב-skills/categories.yaml
tags: [alarm, timer]
author: "ozer-sheli"
license: Apache-2.0
homepage: https://github.com/efrul/ozer-sheli
permissions:                   # כל הרשאת Android ש-builtin או intent של החבילה צריכים
  - com.android.alarm.permission.SET_ALARM
overrides: []                  # מזהי כלים מחבילות אחרות שהחבילה מחליפה במכוון
lexicon: { ... }               # סעיף 3
lists: { ... }                 # סעיף 4
tools: [ ... ]                 # סעיף 5, חובה, לפחות כלי אחד
```

**מזהים שמורים:** מזהים שמתחילים ב-`core.` שייכים לחבילות של הפרויקט (`skills/` במאגר). `ozer validate` ו-`ozer pack`
דוחים אותם בכל חבילה אחרת. בטלפון חבילה עם מזהה כזה מותקנת רק כשהיא חתומה במפתח הפרויקט, כי זה עדכון של חבילה מובנית
([updates.md §10](../platform/updates.md#10-מה-מומש)). חבילות של אפליקציות משתמשות ב-`app.<שם>`, וחבילות אישיות או של
הקהילה בכל קידומת אחרת (`my.`, `community.`).

## 3. לקסיקון

הרחבות שפה לתבניות של החבילה עצמה. הלקסיקון של חבילה נפרש מעל הלקסיקון הגלובלי (`nlu-data/he/`) רק כשמתאימים את הכלים
שלה, וחבילות אחרות לא רואות אותו. לכן שתי חבילות יכולות להגדיר כלל באותו שם בלי להתנגש.

- ערך באותו שם כמו ערך גלובלי מרחיב אותו בתוך החבילה: צורות הפועל מתווספות, וכלל הופך לחלופה נוספת. שום דבר גלובלי לא
  נמחק ולא מוחלף.
- מילות מילוי של חבילה מדלגות רק בכלים שלה.
- כדי שיהיה ברור מה מוגדר איפה, תנו לפעלים ולכללים של חבילה שמות ספציפיים (`order_taxi`, `moovit`).

```yaml
lexicon:
  he:
    verbs:                       # ~set_alarm
      set_alarm:
        fut: [תכוון, תכווני, תכוונו, תקבע, תקבעי]
        imp: [כוון, כווני, קבע, קבעי]
        inf: [לכוון, לקבוע]
    rules:                       # <alarm_word>
      alarm_word: "(שעון [מעורר]|השכמה|אזעקה)"
    fillers: [דחוף]              # מילים שאפשר לדלג עליהן בכלים של החבילה הזו
```

## 4. רשימות (enum)

ערכים קבועים עם מילים נרדפות. משבצת מסוג `enum` מפנה לרשימה.

```yaml
lists:
  setting:
    - id: wifi
      he: [וויפי, ווי פיי, וויי פיי, wifi, אינטרנט אלחוטי, רשת אלחוטית]
    - id: bluetooth
      he: [בלוטוס, בלוטות׳, bluetooth]
    - id: flashlight
      he: [פנס, הפנס, אור]
```

## 5. כלי

```yaml
tools:
  - id: alarm.set                    # חובה, ייחודי בכל המערכת
    kind: action                     # action (ברירת מחדל) | query | trigger | condition
    name: { he: "כיוון שעון מעורר" }  # חובה
    description: { he: "מכוון שעון מעורר בשעה מסוימת, אופציונלית עם תווית." }   # למתכנן ולממשק
    category: time/alarms            # ברירת מחדל: של החבילה
    tags: [alarm, wake]
    params: { ... }                  # 5.1
    returns: { ... }                 # 5.2, אופציונלי
    run: { ... }                     # 5.3, חובה
    confirm: never                   # 5.4
    say: { he: "כיוונתי שעון ל-{time}" }      # 5.5
    requires: { ... }                # 5.6
    fallback: [alarm.set.builtin]    # כלים חלופיים אם אי אפשר להריץ
    sentences: { he: [ ... ] }       # 5.7, חובה לכלים שנקראים בקול
    examples: [ ... ]                # 5.8, חובה: לפחות 3 (מומלץ 10+)
    negatives: [ ... ]               # 5.8, מומלץ: לפחות 3
```

### 5.1 פרמטרים

```yaml
params:
  time:
    type: time                 # ראו טבלת הסוגים
    required: true
    prefer: morning            # מדיניות זמן: future | morning | daytime (שם גם "בערב" לבדו הוא 19:00)
    ask: { he: "לאיזו שעה?" }  # שאלה כשחסר
    suggest: ["07:00", "08:00"] # שבבים מוכנים לתשובה
  label:
    type: text
    required: false
    default: ""
  setting:
    type: enum
    list: setting              # שם רשימה מסעיף 4
```

| סוג | ערך שמתקבל ב-run | הערות |
|---|---|---|
| `text` | מחרוזת | טקסט חופשי (wildcard) |
| `number` / `integer` / `percent` | מספר | |
| `duration` | מספר שניות | `{d.minutes}`, `{d.seconds}`, `{d.human}` |
| `time` | `HH:mm` | `{t.hour}`, `{t.minute}` |
| `date` | `yyyy-MM-dd` | `{d.weekday}`, `{d.hebrew}` |
| `datetime` | ISO-8601 | `{w.epochMillis}`, `{w.time}`, `{w.date}` |
| `weekdays` | רשימת ימים 1–7 | ראשון = 1. ימים שחוזרים: "כל יום ראשון", "בימי חול", "כל"; יום אחד לבדו ("ביום חמישי") הוא תאריך |
| `boolean` | `true` / `false` | |
| `enum` | `id` מהרשימה | |
| `contact` | אובייקט איש קשר | `{c.query}` (כפי שנאמר); אחרי `contacts.find`: `{c.name}`, `{c.phone}`, `{c.phoneDigits}`, `{c.intl}` |
| `app` | אובייקט אפליקציה | `{a.query}`, `{a.package}`, `{a.label}` |
| `place` | אובייקט מקום | `{p.query}`, `{p.lat}`, `{p.lon}`, `{p.saved}` |
| `list` | רשימת משתמש | `{l.query}`, `{l.id}`, `{l.name}` |
| `phone`, `url` | מחרוזת | |
| `expression` | מחרוזת | ביטוי חשבוני: מספרים ופעולות ("15 כפול 4", "שורש של 81"). מתמלא רק בחשבון, ולכן יכול לעמוד לבד בתבנית ([stage1-rules.md §4](../nlu/stage1-rules.md#4-משבצות-סוגים-ומנתחים)) |

משבצות של ישויות (`contact`, `app`, `place`, `list`) נלכדות כטקסט שנאמר, ומזוהות רק בזמן הביצוע. מציין מקום בלי
שדה (`{contact}`) מוחלף בטקסט הזה; לשדות אחרים צריך שדה מפורש (`{destination.query|url}`).

**תשובה לשאלה.** כשפרמטר חובה חסר, העוזר שואל את `ask` ומציג את `suggest` כשבבים. התשובה מובנת קודם יחד עם הבקשה ("תזכיר
לי לקנות חלב", ואז "מחר בשמונה"). כשזה לא נותן ערך, היא נקראת לבדה כערך מסוג הפרמטר, באותם מנתחים של המשבצות
([stage1-rules.md §4](../nlu/stage1-rules.md#4-משבצות-סוגים-ומנתחים)): "בעשר" היא שעה לפי `prefer`, "ב-10" או "בעשירי"
הם מספר שלם, ו"רבע שעה" היא משך. מילים שחוזרות על השאלה לא מפריעות ("באיזה יום בחודש?", ואז "בעשירי לחודש"). תשובה שהיא
בקשה אחרת וברורה מתבצעת כבקשה חדשה, ו"עזוב" מבטל את השאלה. בודקים שיחה כזו עם `ozer run "<בקשה>" --reply "<תשובה>"`.

### 5.2 ערכי החזרה

כלים מסוג `query` (ולפעמים `action`) מחזירים נתונים, לתגובה (`say`) ולצעדים הבאים בשרשרת:

```yaml
returns:
  percent: { type: integer }
  charging: { type: boolean }
```

### 5.3 ביצוע (`run`)

בדיוק אחד מ: `builtin`, `intent`, `steps`.

**builtin:**

```yaml
run:
  builtin: notes.create            # מזהה מ-builtins.md
  args: { title: "{title}", body: "{body}" }   # אופציונלי; ברירת מחדל: הפרמטרים כמו שהם
```

**intent:**

```yaml
run:
  intent:
    action: android.intent.action.VIEW
    data: "https://waze.com/ul?q={destination.query|url}&navigate=yes"
    package: com.waze                  # אופציונלי
    type: null                         # MIME
    categories: []
    extras:
      android.intent.extra.alarm.HOUR: { int: "{time.hour}" }
      android.intent.extra.alarm.MESSAGE: "{label}"          # מחרוזת היא ברירת המחדל
      android.intent.extra.alarm.SKIP_UI: { bool: "true" }
    flags: [NEW_TASK]
    target: activity                   # activity | broadcast | service
```

טיפוסי `extras`: `string` (ברירת מחדל), `int`, `long`, `bool`, `double`, `stringList`, `intList`.
אם האפליקציה לא מותקנת, או ש-`resolveActivity` לא מוצא מטפל, עוברים ל-`fallback`.

**steps:**

```yaml
run:
  steps:
    - call: contacts.find
      args: { query: "{who}" }
      as: c                              # שם לתוצאה
    - call: phone.dial
      args: { number: "{c.phone}" }
      if: "c.found"                      # ביטוי תנאי (ראו plan-ir.md)
```

הצעדים רצים לפי הסדר. התוצאה של צעד זמינה לצעדים הבאים ול-`say` בשם שלו (`as` או `id`), עם השדות `ok` ו-`error`,
ו-`{result.…}` הוא התוצאה של הצעד האחרון שהצליח. צעד שנכשל עוצר את הכלי, אלא אם כתוב בו `onError: continue`. אם
הצעדים האחרונים כולם מותנים ואף אחד מהם לא רץ, הכלי נכשל ונאמר `he.fail`, כדי ש"אם/אחרת" בלי ענף מתאים לא ייראה
כהצלחה.

### 5.4 אישור (`confirm`)

| ערך | התנהגות |
|---|---|
| `never` | מבצע מיד (פעולות הפיכות: פנס, טיימר, פתק) |
| `ambiguous` | מבקש אישור רק כשהציון בינוני או שיש כמה התאמות |
| `always` | תמיד תצוגה מקדימה ואישור (שליחת הודעה, מחיקה) |

ברירת המחדל: `never` ל-`query`, ו-`ambiguous` ל-`action`. המשתמש יכול להחמיר בהגדרות.

### 5.5 תגובה (`say`)

```yaml
say:
  he: "כיוונתי שעון ל-{time}"
  he.variants: ["השעון מכוון ל-{time}", "סגור, {time}"]   # אופציונלי: גיוון
  he.fail: "לא הצלחתי לכוון שעון. אולי אין אפליקציית שעון?"
```

**מצייני מקום:** `{param}`, `{param.field}`, `{result.field}`, ומסננים: `|url`, `|digits`, `|upper`, `|lower`,
`|hm` (שעה 08:00), `|date` (16 בדצמבר), `|relative` (מחר ב-08:00, ביום שישי), `|hebdate` (ו׳ בטבת), `|days` (ערך
`weekdays` כמו שאומרים אותו: "כל יום ראשון", "בימי חול", "בימי שני ורביעי"), `|default:טקסט`.

**אות שימוש לפני ערך:** כותבים אותה עם מקף, `ל-{duration}`. בתשובה המקף נשאר רק לפני ספרות וטקסט לא עברי, כמו שכותבים
בעברית: "ל-10 דקות", אבל "לרבע שעה".

### 5.6 דרישות

```yaml
requires:
  apps: [com.waze]                 # כל האפליקציות חייבות להיות מותקנות
  anyApp: [com.google.android.apps.maps, com.waze]
  permissions: [android.permission.CALL_PHONE]
  minSdk: 29
  builtins: [torch.set]            # builtins שגרסת האפליקציה חייבת לספק
```

כלי שהדרישות שלו לא מתקיימות לא נכנס לתוצאות ההבנה. בממשק הוא מוצג עם "צריך…" וכפתור תיקון.

### 5.7 משפטים

```yaml
sentences:
  he:
    - "~set_alarm <alarm_word> [ל|ב]{time}"
    - "(תעיר|תעירי|הער|העירי) אותי [מחר] [ב]{time}"
    - "<alarm_word> [ל|ב]{time}"
```

התחביר המלא: [stage1-rules.md](../nlu/stage1-rules.md#2-תחביר-התבניות-ozer-sentences1).
כלים מסוג `trigger` ו-`condition` נכתבים **בלי** סמן התנאי: "אני מגיע הביתה", ולא "כשאני מגיע הביתה".

### 5.8 דוגמאות ושליליות

```yaml
examples:
  - "תעיר אותי בשש וחצי"                            # קיצור: חייב להתאים לכלי הזה
  - text: "תכווני שעון מעורר לרבע לשבע"
    params: { time: "06:45" }                      # ערכים צפויים (חלקי מותר)
  - text: "תעיר אותי מחר בשבע"
    now: "2026-12-16T22:00"                        # זמן ייחוס לבדיקה
    params: { time: "07:00" }
negatives:
  - "מה השעה"                                       # אסור שיתאים לכלי הזה
  - "תבטל את השעון המעורר"
```

הדוגמאות הן **גם** בדיקות (`ozer test`) **וגם** חומר למודל ההבנה בשלב 2. לכן כדאי לגוון: זכר/נקבה, ציווי/עתיד/מקור,
עם ובלי מילות נימוס, וניסוחים יומיומיים.

## 6. tests.yaml

בדיקות שלא שייכות לכלי אחד:

```yaml
tests:
  - text: "תכוון שעון לשבע ואז תדליק את הפנס"
    plan: { steps: [alarm.set, torch.set] }
  - context: { lastTool: lists.add }
    text: "ותוסיף גם לחם"
    tool: lists.add
    params: { item: "לחם" }
```

## 7. גרסאות ותאימות

- `version` לפי SemVer: שינוי שובר בפרמטרים או במזהים = major.
- `engine` מצהיר על טווח גרסאות המנוע: `>=0.1.0`, `>=0.2.0 <1.0.0`. האפליקציה מסרבת לחבילה שדורשת מנוע חדש יותר.
  הטווח מתחיל בגרסה שיש בה כל builtin שהחבילה מפעילה (העמודה "גרסה" ב-[builtins.md](builtins.md#גרסאות)), חוץ
  מ-builtin שהכלי רושם ב-`requires.builtins` (§5.6). כך בודק העדכונים לא מציע את החבילה לאפליקציה שלא יכולה להריץ אותה.
- `format: ozer-pack/1` משתנה רק בשינוי שובר בפורמט. האפליקציה יודעת לקרוא את כל הגרסאות שנתמכות.
- תוספת שאינה שוברת (סוג פרמטר, שדה רשות) נכנסת ל-`ozer-pack/1`, וחבילה שמשתמשת בה מצהירה ב-`engine` על המנוע הראשון
  שמכיר אותה. הסוג `expression` נוסף במנוע 0.1.0, לפני השחרור הראשון, ולכן אין חבילות להעביר.

## 8. כללי איכות (נבדקים ב-`ozer validate`)

| כלל | חומרה |
|---|---|
| הסכמה תקינה, מזהים ייחודיים, קטגוריה קיימת | שגיאה |
| כל `{param}` במשפטים מוגדר ב-`params`, וכל פרמטר חובה מופיע בלפחות משפט אחד או שיש לו `ask` | שגיאה |
| כל `~verb` ו-`<rule>` מוגדרים | שגיאה |
| `run` מפנה ל-builtin קיים, ו-intent מכיל `action` | שגיאה |
| `engine` מתחיל בגרסה שיש בה כל builtin שהחבילה מפעילה (`engine-builtin`) | שגיאה |
| הרשאה שה-builtin צריך אבל לא הוצהרה ב-`permissions` | שגיאה |
| לפחות 3 דוגמאות לכל כלי שיש לו `sentences` | שגיאה |
| לפחות 10 דוגמאות ו-3 שליליות לכל כלי שיש לו `sentences` | אזהרה |
| כל הדוגמאות מתאימות, וכל השליליות לא מתאימות (`ozer test`) | שגיאה |
| `README.md` קיים ומזכיר כל כלי | אזהרה |

`ozer validate --strict` (כך רץ ה-CI) הופך כל אזהרה לשגיאה. כלי בלי `sentences` הוא כלי פנימי: הוא נקרא רק מכלים
אחרים (`steps`, `fallback`), ולכן פטור מדוגמאות.
