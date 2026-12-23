# עבודה עם סשנים של Claude

> מסמך עבודה. נכתב: 2026-12-19 · קשור: [`AGENTS.md`](../../AGENTS.md) · [שחרור גרסאות](release.md) · [בדיקות](testing.md) · [GitHub](github.md)

איך סשן של כלי AI עובד במאגר בלי לחזור על מה שכבר נלמד, ומה מצב העבודה כשסשן אחד מעביר לבא אחריו. הכללים עצמם
ב-[`AGENTS.md`](../../AGENTS.md) ובסקיל [`ozer-dev`](../../.claude/skills/ozer-dev/SKILL.md); כאן ההרגלים שחוסכים זמן.

## 1. סדר העבודה

- **לפני שמתחילים:** הרשימה ב-[`AGENTS.md`](../../AGENTS.md#before-you-start): מפת הדרכים, האפיון, הסקיצה והמחקר של מה
  שמשנים. בהודעה הראשונה כותבים מה נקרא ומה הוחלט שם.
- **PR לכל סעיף** במפת הדרכים, או לכל מסך בסקירת העיצוב. PR גדול מדי (עשרות קומיטים ומאות קבצים) קשה לסקירה,
  ומתנגש יותר עם סשנים אחרים.
- **פותחים את ה-PR מוקדם**, גם כטיוטה, ואז מספר ה-PR ידוע לשורות "מצב" במפת הדרכים ו"מה כבר נכנס" בסקירה.
- **מיזוג:** squash, כשה-CI ירוק, עם ה-sha של הראש (`-f sha=…`), כדי שדחיפה מאוחרת לא תתמזג בלי בדיקה.
- **אישורים:** בעל המאגר אישר מראש פתיחת PR ומיזוג כשהבדיקות ירוקות. הוצאת גרסה, ושינוי ב-CI או בשערי השחרור, רק
  אחרי אישור בשיחה.
- **לפני PR:** מריצים את מה שהשתנה: הבדיקות של המודול, `ozer validate --strict`, `ozer test` ו-`ozer bench` כשנגעו
  בחבילות או בהבנה, וצילומים כשמשנים ממשק. ה-CI מריץ את כל השאר, ואין צורך לחזור עליו מקומית.
- **Roborazzi:** לא מריצים `recordRoborazziDebug` באותה הרצת Gradle עם `verifyRoborazziDebug` או `check`.

## 2. סשן בענן

| מה | איך |
|---|---|
| GitHub | רק `gh api` (REST). `gh pr`, `gh issue` ו-`gh workflow` לא עובדים שם |
| פתיחת PR | `gh api repos/efrul/ozer-sheli/pulls --input pr.json` (כותרת, ענף, בסיס וגוף ב-JSON) |
| מיזוג | `gh api -X PUT repos/efrul/ozer-sheli/pulls/N/merge -f merge_method=squash -f sha=<sha>` |
| הוצאת גרסה | אי אפשר לדחוף תגיות מהענן. מפעילים את `release.yml` עם גרסה ([release.md §3](release.md#3-התהליך)), ועם `dry_run` כדי רק לבדוק |
| שגיאה 429 מ-Maven Central | עומס בצד שלהם. הרצה חוזרת אחת של העבודות שנכשלו: `gh api -X POST repos/efrul/ozer-sheli/actions/runs/<id>/rerun-failed-jobs` |
| סקיצות העיצוב | `npm ci` בתיקייה `design/tools`, ו-Playwright שמותקן במערכת: `NODE_PATH=$(npm root -g) node screenshots.cjs` |
| המחשב של בעל המאגר | מחובר לפעמים לסשן. כל פקודה בו מחכה לאישור, והוא מתנתק כשהסשן מופעל מחדש. לשחרור הוא כבר לא נחוץ |
| הרצת האפליקציה | `tools/apk-run/run.sh` (סקיל `ozer-run-app`): APK-Runner בהדמיה, בלי מחשב, טלפון או אמולטור |
| מה שקורה ברקע | alarms, שידורים, שירותים ואתחול לא רצים ב-APK-Runner. לזה יש אמולטור אנדרואיד 9 במכולה (למטה) |
| Robolectric במכולה | כש-Maven Central עונה 429 על הקבצים הגדולים של Robolectric, סקריפט init מקומי (לא במאגר) מוריד את הקבוצה `org.robolectric` מהמראה `https://maven-central.storage-download.googleapis.com/maven2/` |

**אמולטור אנדרואיד 9:** AVD בשם `api28`, מתמונת AOSP ‏x86 ‏`default`, כדי ש-`adb root` יעבוד. אין האצת חומרה, ולכן
האתחול לוקח כשלוש דקות, בניית המנוע כארבע, והפריים הראשון אחרי התקנה עד דקה.

```bash
sdkmanager "emulator" "system-images;android-28;default;x86"
avdmanager create avd -n api28 -k "system-images;android-28;default;x86" -d pixel
ANDROID_I_WANT_MY_TCG=yes nohup emulator -avd api28 -no-window -no-audio -no-boot-anim -accel off \
  -gpu swiftshader_indirect -no-snapshot -cores 2 -memory 2048 > emulator.log 2>&1 &
adb wait-for-device && adb root
adb shell service call alarm 3 s16 Asia/Jerusalem   # אחרי כל אתחול האזור חוזר ל-UTC
# בקשה מוקלדת; אחריה הקשה על כפתור השליחה (או על "אישור" בשאלת השמירה)
adb shell am start -n io.github.efrul.ozersheli/.assist.AssistActivity \
  -a io.github.efrul.ozersheli.action.OPEN_ASSISTANT --es io.github.efrul.ozersheli.extra.MODE type \
  --es io.github.efrul.ozersheli.extra.PREFILL "'כל יום ב-09:05 תרשום פתק לשתות מים'"
```

- עוצרים את האפליקציה ב-`am kill`, ולא ב-`am force-stop`, שמבטל את ה-alarms ואת התראות הקרבה.
- מסד הנתונים: `adb shell sqlite3 /data/data/io.github.efrul.ozersheli/databases/ozer.db`. אחרי שהשעון זז אחורה ממיינים
  לפי `rowid`, ולא לפי זמן.
- אירועים: `dumpsys battery set level 15` / `set ac 1` / `set status 5`, `svc wifi disable` / `enable`, ובלוטות'
  ב-`am broadcast -a android.bluetooth.device.action.ACL_CONNECTED -f 0x01000000`. הגעה ויציאה:
  [automation.md §7](../platform/automation.md#7-בדיקות).
- `uiautomator dump` לא עובד שם. בודקים בצילום מסך (`adb exec-out screencap -p`), ומקישים לפי קואורדינטות.

## 3. סשנים במקביל

- **מה כל סשן מחזיק:** מי שמתחיל סעיף כותב אותו כאן, עם הענף והקבצים העיקריים, ומוחק כשהוא מתמזג.
- **ענף של סשן אחר:** ממזגים אותו (`merge`), לא עושים לו rebase, ולא דוחפים אליו.
- **קבצים משותפים** (מפצל הבקשות, מסד הנתונים, מספר הגרסה של המסד): רק סשן אחד משנה אותם בכל פעם.

**המסלולים של 0.5** מוגדרים ב[מפת הדרכים](../roadmap.md#05-סביבה): בסיס אחד, ושבעה מסלולים (ו אחרי א ו-ב, ו-ז לתיקונים מהשימוש), שכל אחד מהם הוא סשן. ההוראות לכל סשן
ב[המסלולים של 0.5](tracks-0.5.md). מי שלוקח מסלול נרשם כאן.

| סשן | ענף | מה | קבצים |
|---|---|---|---|
| מתאם (ענן) | `claude/keen-cannon-l8xsrg` | המיזוגים והגרסאות של 0.5, באישור של בעל המאגר ([לכולם](tracks-0.5.md#לכולם)), הטבלה הזאת ו[המסלולים](tracks-0.5.md). 0.4.0-beta.2 (#85), ‏`VERSION` 0.5.0, ‏0.5.0-alpha.1 (#94), ‏0.5.0-alpha.2 (#126), בדיקת ה-CHANGELOG ב-`docs-check` (#98), התיקונים מהשימוש (#102), המבחן העיוור ו-lint ב-CI (#122), מטמון Gradle לעבודת האנדרואיד (#124), ‏[תור המיזוגים](#תור-המיזוגים) עם PR מאוחד אחד לכל מסלול, ושתי בדיקות חדשות ב-`docs-check`: התנגשות שנשארה, וגרסת החבילה ב-README (#137). ששת ה-PR האחרונים יחד (#147), ו-0.5.0-beta.1 | `docs/dev/agent-sessions.md` §3, ‏`docs/dev/tracks-0.5.md` |
| מסלול א (ענן) | `fix/toggle-state` (#74, מוזג), ‏`feat/action-model` (#78, מוזג), ‏`feat/home-stats` (#84, מוזג), ‏`feat/home-now` (#87, מוזג), ‏`feat/action-editor` (#91, מוזג), ‏`feat/action-when` (#96, מוזג), ‏`fix/toggle-more` (#108, מוזג), ‏`feat/automation-end` (#140, נכנס ב-#147, המאוחד: ‏#125, ‏#128, ‏#129, ‏#133, ‏#135 ו-#136 בתוכו) | U8, ‏U16, ואחריהם U20, ‏U19, ‏U17, ‏U45, ‏U18, ‏U43 ו-U44, והשורה "בסיום" של U42 בעורך. מהשימוש: U56 ו-U57 | `ui/home`, ‏`ui/automations`, ‏`data/suggest` |
| מסלול ב (ענן) | `feat/date-slot` (#79, מוזג), ‏`fix/partial-understanding` (#109, מוזג), ‏`fix/dates-times` (#114, מוזג), ‏`feat/zmanim-screen` (#130, מוזג), ‏`feat/calendar` (#132, מוזג), ‏`fix/activate` (#143, נכנס ב-#147, המאוחד: ‏#141 בתוכו) | U24, ‏U12, ‏U13 ו-U23, ואחריהם U21 ו-U22. מהשימוש: U47 עד U49, ‏U76, ו-U59 ו-U64 ממסלול ז | `core/nlu`, ‏`nlu-data/`, ‏`ui/calendar`, ‏`ui/zmanim` |
| מסלול ג (ענן) | `ci/android-module-tests` (#72, מוזג), ‏`feat/db-v7` (#75, מוזג), ‏`feat/u25-stopwatch` (#80, מוזג), ‏`feat/notes-editor` (#90, מוזג), ‏`feat/reminders-editor` (#99, מוזג), ‏`fix/skills-track-c-requests` (#106, מוזג), ‏`feat/automation-auto-end` (#138, מוזג, המאוחד: ‏#131 ו-#134 בתוכו) | הבדיקות של `android/data`, ‏`widgets` ו-`designsystem` ב-CI, מסד 7, ‏U25, ועורכי הפתקים והתזכורות. אחריהם הצד של ההרצה ב-U42 ("בסיום", #138). מהשימוש: U58, ‏U67 ו-U68. ענפי הגיבוי `fix/track-c-wip-notes-editor` ו-`fix/track-c-wip-reminders-editor` כבר ב-`main`, ובעל המאגר יכול למחוק אותם | `ci.yml`, ‏`OzerDatabase.kt` והישויות, ‏`ui/notes`, ‏`ui/reminders`, ‏`stopwatch`, ‏`automation/` |
| מסלול ד (ענן) | `feat/skills-screen` (#73, מוזג), ‏`fix/use-skills-online` (#113, מוזג), ‏`feat/onboarding-fits` (#81, מוזג), ‏`feat/settings-topics` (#104, מוזג), ‏`feat/voice-replies-devices` (#116, מוזג), ‏`feat/default-apps` (#118, מוזג), ‏`feat/default-apps-2` (#120, מוזג), ‏`feat/skills-tune-and-hints` (#142, נכנס ב-#147, המאוחד: ‏#139, השורות של U28 ב"ברירות מחדל", בתוכו) | U26 ו-U46, ואחריהם U30, ‏U27, ‏U28 ו-U29. מהשימוש: U71 ו-U74 | `ui/skills`, ‏`ui/onboarding`, ‏`ui/settings`, ‏`schemas/` |
| מסלול ה (ענן) | `feat/calls-questions` (#76, מוזג), ‏`feat/transit-rows` (#82, מוזג), ‏`feat/transit-answers` (#86, מוזג), ‏`fix/transit-usage` (#107, מוזג), ‏`feat/which-contact` (#93, מוזג), ‏`feat/screen-actions` (#95, מוזג), ‏`fix/contacts-usage` (#111, מוזג), ‏`feat/screenshot` (#112, מוזג), ‏`feat/transit-sheet` (#144, נכנס ב-#147) | U32 ו-U7, ואחריהם U31, "לאיזה?" ו-U33. מהשימוש: U51, ‏U53, ‏U55, ‏U61, ‏U63, ‏U65, ‏U70 ו-U75 | `assist/`, ‏`skills/core.calls`, ‏`skills/app.moovidos`, ‏`ContactsDirectory.kt` |
| מסלול ו (ענן) | `feat/widgets-actions` (#92, מוזג), ‏`feat/widgets-listen` (#97, מוזג), ‏`feat/widgets-dial-contacts` (#100, מוזג), ‏`feat/widgets-zmanim` (#101, מוזג), ‏`feat/widgets-my-quick` (#127, מוזג), ‏`feat/widgets-month` (#145, נכנס ב-#147) | U35 ("הפעולות שלי", "הכתבה", "חיוג"; "שיר" מחכה ל-U28), ואחריו U34 ("זמני היום", "חודש") | `android/widgets` |
| מסלול ז (ענן) | `fix/use-undo` (#103, מוזג), ‏`fix/use-pick` (#105, מוזג), ‏`fix/use-speech-hints` (#110, מוזג), ‏`fix/use-packs-steps-radio` (#115, מוזג), ‏`fix/use-charging` (#117, מוזג), ‏`fix/use-music` (#119, מוזג), ‏`fix/use-sources` (#121, מוזג), ‏`fix/use-greetings` (#123, מוזג), ‏`fix/use-retry-action` (#146, נכנס ב-#147) | התיקונים מהשימוש שלא שייכים לאף מסלול: U50, ‏U54 ו-U77, ואחרי #73 ‏U52, ‏U60, ‏U62, ‏U66, ‏U69, ‏U72 ו-U73. ‏U59 ו-U64 עברו למסלול ב | `core/engine`, ‏`assist/`, ‏`stt/`, וחבילות |
| 0.6, מודל (ענן) | `claude/awesome-mendel-6fz3af` | [השכבה הלומדת](../nlu/learned-layer.md) בתוך האפליקציה, ולפניה הבדיקות של [stage2-model.md §2.2](../nlu/stage2-model.md#22-לפני-הבנייה-מה-המודל-מוסיף-לכללים) ו-[§2.3](../nlu/stage2-model.md#23-ניסוחים-דיקטה-וכישור-שמתווסף). אחריה תוקנו הבקשות לנסיעה ולניווט, בכללים ובחבילות, עם [מבחן](../../nlu-data/benchmark/transit/README.md) משלהן. `claude/ui-refresh` ממוזג לתוכו, והוא ממוזג בחזרה ל-`claude/ui-refresh` (2026-12-22, פעמיים). הבא: מדידה בטלפון, ולמדוד שוב מה מודל מוסיף | `core/nlu` (‏`nlu.learned`, ומהכללים `HebrewFuzzy`, ‏`EnumMatcher` ומפצל הבקשות), ‏`Decisions.kt` ב-`core/engine`, ‏`assist/LearnedLayer.kt`, ‏`nlu-data/`, ‏`tools/cli`, ‏`tools/nlu-eval/`, ומהחבילות בעיקר `app.moovidos`, ‏`app.maps`, ‏`core.navigation` ו-`core.calendar` |
| עיצוב מחדש (ענן) | `claude/ui-refresh` | כל המסכים בסגנון אחד: גיליון תשובה, הגדרות, "מה אפשר לבקש", חבילות, יומן, זמני היום, רשימות, פתקים, אוטומציות ותשובות של אוטובוסים, ואחריהם התיקונים מהניסיון בטלפון. הענפים של המודל ושל המהירות (שתי השורות שלידו) כבר ממוזגים לתוכו. בעל המאגר מנסה אותו ב-APK שמותקן ליד הרגיל ([release.md §7](release.md#7-גרסת-ניסיון-ליד-הרגילה)), ורק אז מחליטים על PR. נשאר לפני PR: צילומי Roborazzi מחדש, `./gradlew check`, והשורות ב"מצב" וב"מה כבר נכנס" | `ui/*`, ‏`assist`, ‏`designsystem`, ‏`core/engine`, ‏`skills/app.moovidos` |
| מהירות (ענן) | `claude/perf-startup`, יוצא מ-`claude/ui-refresh`. שני החלקים הראשונים ממוזגים לתוכו (2026-12-22 ו-2026-12-23), והשלישי (2026-12-23) עוד לא | פתיחת האפליקציה והבקשה הראשונה, בלי שינוי במראה ובהתנהגות: החבילות והלקסיקון מוכנים כבר בבנייה ([ADR-0022](../adr/0022-packs-prepared-at-build-time.md)), מנוע שנבנה מהר יותר ותופס פחות זיכרון, פרופיל בסיס ([release.md §3](release.md#פרופיל-הבסיס)), ותיקונים קטנים של ציור חוזר ושל שאריות במסכים החדשים. בחלק השני: לוח הבית נשאר בנוי מתחת למסכים ([architecture.md §6](../architecture.md#6-תהליכים-שירותים-וזמן-ריצה)), וגם השבועות של חודש מקופל; הפרופיל מכסה את כל Compose; וכל ערך בבקשה נקרא פעם אחת ([stage1-rules.md §7](../nlu/stage1-rules.md#7-ביצועים)). בחלק השלישי: ההגדרות, "עדכונים" והתאמת הווידג'טים נפתחות כמו שנקבעו, בלי ברירות מחדל לפניהן ([screens.md §12](../design/screens.md#12-הגדרות)), וחלון העוזר מקשיב בעצמו רק כשזה נקבע | `core/nlu`, ‏`core/skills`, ‏`tools/cli`, ‏`EngineFactory.kt`, ‏`android/app/build.gradle.kts`, ‏`baseline-prof.txt`, ומעט ב-`ui/*`, ב-`assist` וב-`designsystem`. בחלק השני: `ui/navigation`, ‏`ui/calendar`, ‏`ui/zmanim`, ‏`HomeViewModel.kt` ו-`core/nlu`. בחלק השלישי: `ui/settings`, ‏`ui/updates`, ‏`AssistantSession.kt` ו-`WidgetConfigActivity.kt` |

### תור המיזוגים

בעל המאגר החליט ב-2026-12-21 לאחד: כל מסלול מגיש את מה שנשאר לו ב-PR אחד, וה-PR-ים שנכנסו לתוכו נסגרים עם קישור אליו.
ה-CI המלא, קריאת הקוד והבדיקה של `main` אחרי כל מיזוג נשארו כמו קודם; רק מספר הסבבים קטן. המתאם ממזג PR אחד בכל פעם,
ב-squash, וממזג את הבא רק כש-`main` ירוק.

כבר נכנסו: של ה (‏#93, ‏#95, ‏#111, ‏#112), של ו (‏#100, ‏#101, ‏#127) ושל ז (‏#115, ‏#117, ‏#119, ‏#121, ‏#123). הסדר מכאן
(2026-12-21): ‏#137 של המתאם ו-#138 של ג. כדי לחסוך עוד ריצות CI, ששת האחרים (‏#140, ‏#143, ‏#142, ‏#144, ‏#145, ‏#146) נכנסו
יחד ב-#147: כל מסלול דחף פעם אחת את מה שבדק מקומית, והמתאם מיזג את השישה ופתר את ההתנגשויות. אחריו יצאה 0.5.0-beta.1. איך
מכינים PR לתור, ומה עושים אחרי squash: [לכולם](tracks-0.5.md#לכולם).

## 4. העברה אחרי 0.4 (2026-12-20)

**נכנס:** כל סעיפי 0.4, ב-#56. הפירוט בבלוק "מצב" של 0.4 ב[מפת הדרכים](../roadmap.md). לפי בעל המאגר, 0.4 יצאה כגרסת
ניסיון מיד אחרי 0.3.0-beta.1, בלי לחכות ל-0.3.0: 0.4.0-beta.1 שוחררה ב-2026-12-20, ו-0.4.0-beta.2, עם רוב התיקונים
מהשימוש בטלפון, ב-2026-12-21.

**הוחלט (2026-12-20):** המניין משלנו עבר ל-0.5. ווידג'ט ואריח שמריצים אוטומציה אחת עברו ל-0.8–0.9, כי קיצור דרך במסך
הבית עושה את זה בהקשה אחת. את שלב 2.2 בונים על multilingual-e5-small
([stage2-model.md §2.1](../nlu/stage2-model.md#21-השוואת-שלושת-המקודדים)).

**הוחלט אחרי שימוש בטלפון (2026-12-20):** [סקירת השימוש](../design/review-2026-12-use.md) אוספת את כל מה שעלה. קודם 15
תיקונים לפני 0.4.0, והראשון מהם הוא תזכורות שנמחקות. אחריהם 0.5 היא "סביבה", והמודל, ויקיפדיה והמניין עברו ל-0.6.

**בטלפון של בעל המאגר** לא מריצים `am force-stop` על האפליקציה: עד שתותקן בו 0.4.0-beta.2, הגרסה הראשונה עם U1
(#66), זה מוחק את כל התזכורות שקבועות בו, וגם אחריה הן לא מצלצלות עד שהאפליקציה פועלת שוב.

**פתוח:**
- **בדיקת האמולטור ב-GitHub הוסרה:** היא נכשלה בכל גרסה, כי `uiautomator` לא קיבל את לוח הבית במנוחה. במקומה,
  לפני כל גרסה רצה גרסת השחרור בסשן: `tools/apk-run/run.sh --release`.
- **לא נבדק בטלפון:** מובידוס, ההתראות והנגנים, פעולות הרוט, המיקום, ובאוטומציות הגעה ויציאה לפי מיקום אמיתי ורכב
  בבלוטות'.
- **`log-0085`** ("כל יום שלישי להשקות את העציצים") עדיין נכשל, ונקרא כזמני היום. בקשה בלי "תזכיר" שמתחילה ב"כל…"
  נאמרת גם כאוטומציה, ותבנית של תזכורת שתפסה אותה קיבלה 0.95 גם על "כל ערב בתשע תדליק את הפנס".
- **עוד לא באוטומציות:** [automation.md §8](../platform/automation.md#8-מה-מומש) ("עוד לא"), והמגבלות שבחבילות
  [`core.automation.device`](../../skills/core.automation.device/README.md) ו-[`core.automation`](../../skills/core.automation/README.md).

**כלים שנשארו מחוץ למאגר:** הסקריפטים ב-`tools/nlu-eval/` שבונים את המבחן העיוור צריכים את חומרי הידע של בעל
המאגר, שלא נמצאים במאגר. הקבצים שנבנו מהם (`nlu-data/benchmark/blind/`) כבר בו.

## 5. העברה אחרי 0.5.0-beta.1 (2026-12-21)

**נכנס:** כל המסלולים של 0.5, עד #147, ו-0.5.0-beta.1. הפירוט בבלוק "מצב" של 0.5 ב[מפת הדרכים](../roadmap.md).

**פתוח:**
- בדיקה בטלפון: "בסיום" באוטומציה עם אוזניות, ווידג'ט החודש, האריחים בהגדרות המהירות, ומה שכתוב בכל PR תחת "לא נבדק".
- "מי ראש ממשלת רוסיה" ושאר שאלות "מי…" על אנשים מפורסמים לא מבוצעות: העוזר שואל "התכוונתם לזה: איש קשר", כי "מי זה אלון"
  הוא איש קשר (U55). ב-MASSIVE ‏`web.search` הוא 26.3, ולפני #111 היה 29.3. הפתרון ב-`core/nlu`: שמות אנשי הקשר כשמות
  שהמכשיר מכיר, כמו "תפעילו את…" ב-#143, או כלל במתאם.
- תחנות הרדיו ברמזים לזיהוי הדיבור (מסלול ז).
- U61 ו-U36 בסקירה של השימוש.
- פתיחת ספרים בפרדס לפי השם (#149) נבדקה באמולטור ובמחשב. בטלפון צריך את [פרדס 0.10.5](https://github.com/efrul/Pardes/releases)
  ואת הגרסה של העוזר אחרי 0.5.0-beta.1, ולבדוק שם גם כמה זמן לוקח לפתוח ספר עם הספרייה המלאה.
- ענפי הגיבוי של מסלול ג (`fix/track-c-wip-*`): המחיקה מסשן בענן נחסמת, ובעל המאגר יכול למחוק אותם בממשק של GitHub.

**למתאם הבא:** מסלול אחד או שניים במקביל, ו-PR אחד לכל מסלול מההתחלה. כל ריצה של CI לוקחת כ-11 דקות, וכל הודעה מעירה
סשן שקורא מחדש את כל השיחה שלו, ולכן פחות PR ופחות הודעות חוסכים גם זמן וגם מכסה.

## 6. מספרים

המספרים של מבחן ההבנה נמצאים ב-`baseline.json` של כל תיקייה, ו-`ozer bench` מדפיס אותם. מסמך שמביא מספר כותב אותו
כפי שהיה בזמן השינוי, ולא מעדכנים אותו אחר כך ([חובת התיעוד](documentation.md#מספרים)).
