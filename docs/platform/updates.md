# עדכונים וייבוא: אפליקציה, כישורים ומודלים

> מסמך תכנון. עודכן: 2026-12-16
> קשור: [ADR-0007: הפצה דרך GitHub Releases](../adr/0007-distribution-via-github-releases.md) · [שחרור גרסאות](../dev/release.md) ·
> [מחקר §7](../research/android-platform.md#7-self-update-from-github-releases)

## 1. מה מתעדכן, ואיך

| מה | פורמט | מקור עדכון | ייבוא מקובץ |
|---|---|---|---|
| האפליקציה | `.apk` חתום | GitHub Releases | התקנה רגילה של APK |
| חבילות כישורים | `.ozpack` | `catalog.json` ב-Release | כן: `.ozpack`, `pack.yaml`, `pack.json` |
| חבילת השפה (פעלים, מילים נרדפות, שמות אפליקציות) | `.ozpack` מיוחד (`he-lexicon`), בלי כלים | כמו חבילות | כן |
| מודל הבנה (שלב 2) | `.ozmodel` | `update.json` (קישור ל-Release או ל-Hugging Face) | כן |

**העיקרון:** אפשר לעדכן כישורים, שפה ומודל בלי לעדכן את האפליקציה, ולהפך.

## 2. ערוצים

| ערוץ | תגיות | מקור |
|---|---|---|
| יציב | `v0.2.0` | `https://github.com/efrul/ozer-sheli/releases/latest/download/update.json` |
| בטא | `v0.2.0-beta.1`, `-rc.1`, `-alpha.N` | Release מתגלגל בשם `channel-beta`, שה-CI מעדכן עם כל pre-release |

כתובת המקור ניתנת לשינוי בהגדרות (למשל למראה או למזלג).

> **חשוב:** כל עוד המאגר פרטי, האפליקציה לא יכולה להוריד קבצים מה-Releases בלי התחברות. האפשרויות: להפוך את המאגר לציבורי,
> לשכפל את ה-Releases למאגר ציבורי נפרד, או לפרסם ב-GitHub Pages. עד אז: התקנה ידנית מדף ה-Releases, וייבוא חבילות ומודלים מקובץ.

## 3. `update.json`

```json
{
  "format": "ozer-update/1",
  "channel": "stable",
  "published": "2027-01-10T12:00:00Z",
  "app": {
    "version": "0.2.0", "versionCode": 20099, "minSdk": 26,
    "url": "https://github.com/efrul/ozer-sheli/releases/download/v0.2.0/ozer-sheli-0.2.0.apk",
    "sha256": "…", "size": 14567890,
    "signer": "sha256 של תעודת החתימה",
    "notes": "https://github.com/efrul/ozer-sheli/releases/tag/v0.2.0"
  },
  "packs": { "url": "https://…/v0.2.0/catalog.json", "sha256": "…" },
  "models": [
    { "id": "he-intent-e5s", "version": "1.0.0", "url": "https://…/he-intent-e5s-1.0.0.ozmodel",
      "sha256": "…", "size": 121000000, "engine": ">=0.3.0" }
  ]
}
```

`catalog.json` מפרט לכל חבילה: `id`, `version`, `engine` (טווח גרסאות מנוע), `title`, `category`, `url`, `sha256`, `size`, `signed`.
הסכמות: `schemas/ozer-update.schema.json` ו-`schemas/ozer-catalog.schema.json`.

## 4. בדיקה

- `WorkManager` פעם ביום (ובכל פתיחה של מסך "עדכונים"). עם `If-None-Match`, כך שבדיקה בלי שינוי לא מורידה כלום.
- לא משתמשים ב-`api.github.com` (מגבלה של 60 בקשות בשעה). הקובץ נמשך ישירות מכתובת ההורדה של ה-Release.
- הבקשה לא כוללת שום מזהה: רק `User-Agent: OzerSheli/<version>`. אין טלמטריה.
- אפשר לכבות את הבודק לגמרי. אז האפליקציה לא פונה לרשת בכלל.

## 5. התקנת האפליקציה

```mermaid
flowchart TD
  A[update.json חדש] --> B{versionCode גבוה יותר?}
  B -- לא --> Z[סוף]
  B -- כן --> C[הורדה ל-noBackupFilesDir<br/>רק ב-Wi-Fi כברירת מחדל]
  C --> D{sha256 תואם?<br/>אותה תעודת חתימה?}
  D -- לא --> E[מחיקה + התראה]
  D -- כן --> F[PackageInstaller session]
  F --> G{עדכון שקט אפשרי?}
  G -- כן --> H[מותקן; MY_PACKAGE_REPLACED מחמש מחדש]
  G -- לא --> I[התראה: הקישו להתקנה]
```

**עדכון שקט** (בלי שאלה) אפשרי רק כש: אנדרואיד 12+, הוצהר `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, "התקנת אפליקציות לא ידועות"
מאושרת לנו, אנחנו המתקינים של עצמנו (ולא Obtainium או חנות), וה-targetSdk עומד ברף של מערכת ההפעלה. אחרת המשתמש מאשר בלחיצה.
ההגדרה "עדכונים": אוטומטי / לשאול / כבוי.

**Obtainium:** אם Obtainium הוא המתקין, הבודק הפנימי מציג "העדכונים מנוהלים ב-Obtainium" ולא מתקין בעצמו.

## 6. התקנת חבילות

1. הורדה, בדיקת sha256 וחתימת ed25519 ([security.md](../skills-system/security.md)).
2. אימות מלא: סכמה, גרסת מנוע, התנגשויות והרשאות.
3. אם אין הרשאה או דריסה חדשה, וההגדרה היא "אוטומטי": התקנה. אחרת: מסך סקירה.
4. ההתקנה אטומית: `packs/<id>/<version>/`, ואז החלפת המצביע. הגרסה הקודמת נשמרת לשחזור ("חזרה לגרסה קודמת").
5. ההבנה טוענת מחדש את התבניות ברקע. אם היה מודל, embeddings של הדוגמאות החדשות מחושבים מחדש.

## 7. התקנת מודלים

- גדולים (100–200MB): ההורדה רק ב-Wi-Fi כברירת מחדל, עם המשך מנקודת עצירה (`Range`).
- בדיקת sha256 לכל קובץ ב-`manifest.json` ([stage2-model §5](../nlu/stage2-model.md#5-חבילת-מודל-ozmodel)).
- בדיקה עצמית אחרי ההתקנה: הרצה על 20 משפטי ביקורת מהמניפסט. מודל שנכשל לא מופעל.

## 8. ייבוא מקובץ

- **מתוך האפליקציה:** כישורים → ייבוא, או הבנה → מודלים → ייבוא. בורר הקבצים של המערכת (`ACTION_OPEN_DOCUMENT`).
- **"פתח באמצעות":** מסנני Intent ל-`application/zip` ול-`application/octet-stream`. הזיהוי נעשה לפי תוכן הקובץ
  (`pack.json` / `manifest.json`), לא לפי הסיומת, כי ב-`content://` הסיומת לא תמיד קיימת.
- **שיתוף:** `ACTION_SEND` של קובץ לעוזר.
- הייבוא עובר את אותו אימות ואותו מסך סקירה כמו עדכון.

## 9. אימות מפתחים (מינואר 2027)

גוגל מתחילה לדרוש רישום מפתחים גם להתקנות מחוץ לחנות, בהדרגה החל מינואר 2027. לכן:
- רושמים את שם החבילה ואת מפתח החתימה מוקדם ככל האפשר.
- מפתח החתימה לא משתנה לעולם (גיבוי מוצפן, ראו [release.md](../dev/release.md)).
- מתעדים למשתמשים את "הזרימה המתקדמת" להתקנת אפליקציות לא מאומתות, למקרה הצורך.
