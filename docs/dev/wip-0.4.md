# עבודה פתוחה על 0.4

עודכן: 2026-12-18

מסמך זמני של הענף `claude/awesome-hamilton-tkzpkd`: מה כבר נכנס, מה נשאר ואיך ממשיכים, כך שכל סשן (או אדם) יכול
להמשיך מכאן גם בלי השיחה שבה העבודה התחילה. כשנפתח ה-PR, התוכן עובר לבלוק **מצב** של 0.4 ב-[מפת הדרכים](../roadmap.md),
והקובץ נמחק.

## כללי הענף

- **לא פותחים PR עד ש-0.3 יוצא.** כרגע יש רק את התג `v0.3.0-alpha.1`. כשיוצאת גרסת 0.3: ממזגים את `main` לענף, מוסיפים
  ל-0.4 במפת הדרכים בלוק **מצב** עם מספר ה-PR, מוחקים את הקובץ הזה ופותחים PR.
- כל צעד נכנס ל-commit ונדחף לענף מיד, גם צעד חלקי, כדי ששום דבר לא יישאר רק במכונה.
- את `280a407` (ביטול תזכורת והבהירות מעבירים ערך ריק לפרמטר שלא נאמר) אפשר להעביר ב-cherry-pick גם ל-0.3.
- הענף מסתנכרן עם `claude/finish-0.3` (שכולל את `main`): כל מה שנכנס שם ממוזג לכאן, והבדיקות וה-bench רצים על העץ
  הממוזג. מסד הנתונים: גרסה 3 היא של 0.3 (`history.understood`, `history.score`), והאוטומציות הן גרסה 4.
- **לשאול את בעל הפרויקט:** במפת הדרכים, סעיף 8 של 0.3 (תנאי מיידי, "אם…") מחכה לכלי התנאים של הענף הזה. כאן זה כבר
  עובד ("אם זה שבת תשתיקו את הטלפון"). אפשר להוציא את החלק הזה ל-PR נפרד ל-0.3, או להשאיר אותו ל-0.4.

## מה כבר נכנס

| נושא | commits |
|---|---|
| ליבה: טריגרי זמן וזמני היום, תנאים טהורים, מתי אוטומציה רצה (`repeat`, `cooldown`, השהיה) | `f8aa36f`, `cd49d59`, `72cdb11`, `40d9f3a`, `7cd0862` |
| הבנה: חבילת `core.automation`, טריגר בלי מילת "כש", תנאי בשלילה, "כל ערב שבת" | `c233d67`, `a8bd72f`, `65643ca`, `4081f62`, `bef5d5b`, `8360d6e`, `3b9559e` |
| המנוע: "לשמור אוטומציה?" עם מתי היא תפעל, טריגר ותנאי לא רצים כבקשה, פרמטר שלא נאמר | `171b7f9`, `a3e0219`, `60e5105`, `280a407`, `4c71e7e` |
| אנדרואיד: שמירה ב-Room, חימוש בהתראה מדויקת, הרצה ב-WorkManager, שחזור אחרי אתחול, שינוי עיר | `f570c59`, `87c225d`, `2b16e9a` |
| טריגרים של המכשיר בליבה: `NextFire.Event`, סוללה, טעינה, אוזניות, בלוטות' ווויפי, בקשת הרשאה לפני השמירה | `093beff`, `9b406b4`, `ea589cd`, `80c450f` |
| סנכרון עם ענף 0.3 ו-`main` | `d8ea4b2`, `9a230b7` |

נבדק באמולטור (אנדרואיד 9): אוטומציה לפי שעה רצה כשהאפליקציה סגורה, נרשמת בהיסטוריה ומתחמשת שוב, וחוזרת אחרי אתחול
ואחרי שינוי אזור זמן.

## מה נשאר

### 9. טריגרים ותנאים של המכשיר (בעבודה)

ההחלטות:

- טריגר של מכשיר הוא builtin טהור ב-`core/builtins` (`DeviceTriggers.kt`). בהרצת ניסיון הוא עונה `watch` (מה להאזין
  לו), את הפרמטרים אחרי נרמול, `text` ("כשמחברים אוזניות"), ו-`permissions` כשצריך הרשאה.
- אוטומציה שמחכה לאירוע נשמרת כחוזרת גם בלי "בכל פעם". "רק פעם אחת" / "בפעם הבאה ש…" עוד לא מובנים (צריך סמן חדש ב-NLU).
- אוטומציה כזו נשמרת עם `nextAt` ריק, ו-`nextText`/`nextData` מתארים את האירוע (`Arming.at` הופך ל-nullable).
- `askToSave` במנוע בודק את `permissions` של הטריגר מול ה-`CapabilityChecker`, ונכשל ב-`missing permissions: X` כדי
  שכרטיס התוצאה יציע את כפתור ההרשאה (#42). ב-`CapabilityChecker`: ‏`BLUETOOTH_CONNECT` מובן מאליו מתחת ל-API 31,
  ו-`ACCESS_BACKGROUND_LOCATION` מתחת ל-29.
- סיכום השמירה: טקסט שמתחיל ב"כש" ונשנה הופך ל"בכל פעם ש…".

| `watch` | הכלי | פרמטרים | טקסט |
|---|---|---|---|
| `battery_low` | `trigger.battery.below` | `percent` ‏1–99, ברירת מחדל 15 | "כשהסוללה יורדת ל-20%" (רק במעבר מלמעלה) |
| `power` | `trigger.charging` | `state`: ‏`connected` (ברירת מחדל), `disconnected`, `full` | "כשמחברים את הטלפון לטעינה" / "כשמנתקים…" / "כשהסוללה מתמלאת" |
| `headphones` | `trigger.headphones` | `state` | "כשמחברים אוזניות" / "כשמנתקים אוזניות" |
| `bluetooth` | `trigger.bluetooth` | `state`, `kind` (רכב, רמקול, שעון, אוזניות), `device` | "כשהטלפון מתחבר לרכב בבלוטות'"; הרשאה `BLUETOOTH_CONNECT` |
| `wifi` | `trigger.wifi` | `state`, `network` | "כשהטלפון מתחבר לוויפי" / "…לרשת X"; עם רשת: מיקום מדויק ומיקום ברקע |

תנאים של הפלטפורמה (builtins לא טהורים באפליקציה, עם spec בקטלוג): `condition.battery.below`, `condition.charging`,
`condition.headphones`, `condition.bluetooth`, `condition.wifi`, `condition.ringer`. כל אחד עונה `value` ו-`text`
("כשהסוללה ב-30% או פחות", "בזמן טעינה"), ו-`not(...)` עובד עליהם כמו על התנאים הטהורים.

הצעדים:

1. ~~**9.1 ליבה**~~ (נכנס): ה-builtins של הטריגרים, ה-specs בקטלוג, בדיקת ההרשאות בשמירה, "בכל פעם ש", בדיקות ותיעוד.
   ה-specs של התנאים נכנסים עם המימוש שלהם באפליקציה (9.3).
2. **9.2 חבילה `core.automation.device`:** משפטים, רשימות, לפחות 10 דוגמאות ו-3 שליליות לכל כלי, README, CHANGELOG,
   ‏`PROJECT_MAP`, ‏`ozer validate --strict`, ‏`ozer test`, ‏`ozer bench`.
3. **9.3 תנאים באנדרואיד:** ה-builtins ובדיקות Robolectric.
4. **9.4 האזנה באנדרואיד:** `AutomationManager.event(watch, data)` מוצא אוטומציות פעילות שמתאימות ושולח
   `queue.fire(id, null, data)` (התור וה-worker צריכים לשאת את נתוני האירוע). receiver במניפסט לבלוטות' (ACL);
   receivers דינמיים בתהליך לסוללה, לטעינה ולאוזניות; ‏`registerNetworkCallback` עם `PendingIntent` לוויפי; זיהוי
   מעבר של רמת סוללה; רישום מחדש אחרי אתחול. בדיקות, ובאמולטור `dumpsys battery set level N`.
5. **9.5 שירות חזית** (specialUse, בהסכמה) כשהאפליקציה אינה העוזר של המערכת, והרשאות ב-`assistant.md` §4.
6. **9.6 מיקום:** מקומות שמורים והתראות קרבה (`addProximityAlert`).

### 10. ממשק

כרטיס אוטומציה, מסך אוטומציות ועריכה, קטע בלוח, "השהה הכל", היסטוריית הרצות. `docs/design` וצילומי Roborazzi. גם
הטריגר הידני של [automation.md §3](../platform/automation.md#3-טריגרים): קיצור דרך, ווידג'ט, אריח, "תפעיל את…".

### 11. מניין משלנו

"מתי המניין הקרוב" מרשימת בתי כנסת וזמני תפילות שמוסיפים, וזמנים יחסיים לזמני היום ("מנחה עשרים דקות לפני השקיעה").

### 12. השוואת מקודדים (2.1) במכולה

### 13. קבלה

10 אוטומציות ייחוס באמולטור, כולל חימוש מחדש אחרי אתחול; טריגר כניסת שבת נכון לירושלים, תל אביב וניו יורק, כולל
מעבר שעון; בלוק **מצב** במפת הדרכים, תיעוד ובדיקות מלאות.

## סביבת העבודה

- **ה-CLI:** `./gradlew :tools:cli:installDist`, ואז `tools/cli/build/install/ozer/bin/ozer` עם `TZ=Asia/Jerusalem`
  ובלי `JAVA_TOOL_OPTIONS`/`_JAVA_OPTIONS`.
- **Robolectric:** כש-Maven Central עונה 429 על קבצי Robolectric גדולים, אפשר להוריד אותם מהמראה של Google בסקריפט
  init מקומי (לא בריפו), `~/.gradle/init.d/robolectric-mirror.gradle.kts`:

  ```kotlin
  beforeSettings {
      val mirror = "https://maven-central.storage-download.googleapis.com/maven2/"
      dependencyResolutionManagement.repositories {
          maven(mirror) { content { includeGroup("org.robolectric") } }
      }
  }
  ```

- **אמולטור אנדרואיד 9:** ‏AVD בשם `api28` (תמונת AOSP ‏x86 ‏default, כך ש-`adb root` עובד). בלי האצת חומרה:

  ```bash
  ANDROID_I_WANT_MY_TCG=yes nohup emulator -avd api28 -no-window -no-audio -no-boot-anim -accel off \
    -gpu swiftshader_indirect -no-snapshot -cores 2 -memory 2048 > emulator.log 2>&1 &
  adb wait-for-device && adb root
  adb shell service call alarm 3 s16 Asia/Jerusalem   # אחרי כל אתחול האזור חוזר ל-UTC
  ```

  בניית המנוע באמולטור כזה לוקחת כדקה. לעצור את האפליקציה עם `am kill` ולא `am force-stop`, שמבטל את ההתראות.
  מסד הנתונים: `/data/data/io.github.efrul.ozersheli/databases/ozer.db`.
