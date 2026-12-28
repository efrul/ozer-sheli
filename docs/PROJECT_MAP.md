# מפת הפרויקט

> מה נמצא איפה. **חובה לעדכן** כשמוסיפים, מעבירים או מוחקים תיקייה או מודול ([חובת תיעוד](dev/documentation.md)).
> ה-CI בודק שכל תיקייה ברמה העליונה וכל מודול Gradle מופיעים כאן. עודכן: 2026-12-23

## מבט על

```mermaid
flowchart TB
  subgraph data [נתונים, לא קוד]
    SK[skills/<br/>חבילות כישורים]
    NL[nlu-data/<br/>לקסיקון ומבחן]
    SC[schemas/<br/>סכמות JSON]
  end
  subgraph core [core: Kotlin טהור]
    NLU[core:nlu] --> SKL[core:skills] --> ENG[core:engine] --> BI[core:builtins]
    ZIM[core:zim]
  end
  subgraph android [android: אפליקציה]
    DS[android:designsystem]
    DA[android:data]
    WG[android:widgets]
    APP[android:app]
  end
  CLI[tools:cli<br/>ozer]
  SK --> SKL
  NL --> NLU
  SC --> SKL
  core --> CLI
  core --> APP
  DS --> WG --> APP
  DA --> WG
  DA --> APP
  DS --> APP
```

## התיקיות

```text
ozer-sheli/
├── README.md                 הצגת הפרויקט (עברית)
├── AGENTS.md                 הוראות לכלי AI שעובדים במאגר (אנגלית)
├── CLAUDE.md                 נקודת כניסה ל-Claude Code (מפנה ל-AGENTS.md)
├── CONTRIBUTING.md           איך תורמים: ענפים, commits, PRs, בדיקות, תיעוד
├── CHANGELOG.md              יומן שינויים (Keep a Changelog)
├── VERSION                   הגרסה שבפיתוח, בלי סיומת (0.3.0)
├── THIRD_PARTY_NOTICES.md    רישיונות של תלויות, גופנים ומודלים
│
├── docs/                     כל התיעוד. אינדקס: docs/README.md
│   ├── vision.md · architecture.md · roadmap.md · glossary.md · PROJECT_MAP.md
│   ├── design/               שפת העיצוב, מסכים, ווידג'טים
│   ├── nlu/                  הבנת שפה: כללים, מודל, מבחן
│   ├── skills-system/        פורמט החבילות, Plan IR, builtins, Intents, חיבור לאפליקציות, אבטחה, מדריך כתיבה
│   ├── platform/             עוזר ברירת מחדל, דיבור, אוטומציות, עדכונים, גיבוי
│   ├── dev/                  סביבה, בדיקות, שחרור, חובת תיעוד, GitHub
│   ├── adr/                  החלטות ארכיטקטורה
│   └── research/             דוחות המחקר (רובם באנגלית), כולל בדיקת האפליקציות במכשיר
│
├── core/                     ליבה ב-Kotlin/JVM, בלי Android (ADR-0003)
│   ├── nlu/                  :core:nlu       נרמול עברית, תבניות, התאמה עמומה, משבצות, פיצול בקשות
│   ├── skills/               :core:skills    מודל החבילה, טעינה, אימות, רישום כלים
│   ├── engine/               :core:engine    Plan IR, PlanRunner, תבניות טקסט, ביטויים בטוחים
│   ├── builtins/             :core:builtins  מחשבון, אחוזים, תאריכים, לוח עברי (KosherJava), רשימת היישובים
│   └── zim/                  :core:zim       קורא קובצי ZIM (ויקיפדיה בלי רשת): חיפוש ערך לפי שם, וטקסט בלי HTML (ADR-0023)
│
├── android/                  האפליקציה
│   ├── designsystem/         :android:designsystem  ערכת נושא M3 Expressive, סגנונות מוכנים, גופנים, רכיבים
│   ├── data/                 :android:data          Room ו-DataStore: פתקים, תזכורות, רשימות, היסטוריה, ומודל הפעולה (data/action)
│   ├── widgets/              :android:widgets       ווידג'טים ב-Glance, סגנון לכל מופע ומסך הגדרה משותף
│   └── app/                  :android:app           מסכים, חלון העוזר (VIS), דיבור, מבצעים, חבילות, עדכונים
│       ├── src/main/kotlin/…/actions/   הפעולות (ADR-0019): הרצה אחת מכל משטח, תוכניות של מתגים ומצב חי
│       ├── src/main/kotlin/…/calls/     מציאת הטלפון: שיחות חוזרות מאותו מספר מצלצלות חזק גם בשקט
│       ├── src/main/kotlin/…/alerts/    ההתראות של תזכורות ואירועים: בשקט, בצליל, בצלצול או במסך מלא
│       ├── src/main/kotlin/…/events/    אירועי היומן של העוזר (ADR-0020): ה-alarm של ההתראה הבאה, ואירועי יום משני היומנים
│       ├── src/main/kotlin/…/updates/   בודק העדכונים: update.json, catalog.json, הורדה, אימות, PackageInstaller, ומה חדש אחרי עדכון
│       ├── src/main/assets/licenses/    נוסחי הרישיונות של הספריות ושל GeoNames (אלה של הגופנים והאייקונים: אותה תיקייה ב-designsystem)
│       ├── src/main/kotlin/…/ui/about/  "מה חדש" (CHANGELOG.md, ארוז באפליקציה) ו"רישיונות קוד פתוח": רשימת הרכיבים והנוסח של כל רישיון
│       ├── src/main/kotlin/…/ui/understanding/  "בדיקת ההבנה": מה היה קורה עם בקשה, והמבחן המובנה (assets/nlu/check.tsv)
│       ├── src/main/kotlin/…/ui/common/ חלקים שכל המסכים משתמשים בהם: גיליון, תפריט, שורת הוספה, בחירת שעה, בקשת הרשאה
│       ├── src/beside/res/              השם וקיצורי הדרך של גרסת הניסיון שמותקנת ליד הרגילה (release.md §6)
│       ├── src/main/kotlin/…/wiki/      ויקיפדיה מקובץ בטלפון (ADR-0023): הקובץ שנבחר, מה המצב שלו, והקריאה ממנו
│       └── src/main/kotlin/…/stopwatch/ הסטופר והטיימרים של העוזר: המצב שנשמר (השהיות, הקפות), ה-alarm של כל טיימר, וההתראות עם הפעולות
│
├── skills/                   חבילות הכישורים (נתונים). categories.yaml = עץ הקטגוריות
│   └── <pack-id>/            pack.yaml · README.md · CHANGELOG.md · tests.yaml
├── schemas/                  סכמות JSON: ozer-pack, ozer-plan, ozer-model, ozer-update, ozer-catalog, ozer-log, ozer-app-query, ozer-backup
├── nlu-data/
│   ├── he/                   פעלים, מילות מילוי, מחברים, שמות אפליקציות, שמות מקומות, בלבולי זיהוי, מלכודות
│   ├── phrasings/            חומר הלימוד של השכבה הלומדת (0.6): 17,249 בקשות כתובות לכל הכלים, ו-9,798 של אנשים
│   └── benchmark/            מבחן ההבנה: he/*.jsonl, baseline.json, results/, ומבחנים נפרדים ב-blind/, ב-massive/, ב-transit/ וב-added/
│
├── tools/
│   ├── cli/                  :tools:cli  הכלי ozer: validate, test, run, pack, bench, learn
│   ├── nlu-eval/             סקריפטי Python להערכת מודלים, להכנת המודל של 0.6 ולבניית מבחנים
│   ├── docs-check/           בדיקת התיעוד ב-CI (קישורים, עוגנים, מפת פרויקט, CHANGELOG)
│   ├── icons/                מצייר את האייקונים של מסך הבית (drawn_icons.py) מ-Material Symbols למשאבים של android/designsystem
│   ├── places/               בונה את רשימת היישובים של "איפה אני" מ-GeoNames (CC BY 4.0) לקובץ ב-core/builtins
│   ├── release/              גרסה ו-versionCode, הערות שחרור, update.json ו-catalog.json, יצירת מפתחות
│   ├── apk-run/              הרצת ה-APK בסשן ב-APK-Runner (Robolectric): run.sh, והבקשות המוקלדות שהוא בודק
│   └── github/               bootstrap.sh (תוויות ו-Milestones), junit_summary.py (סיכום בדיקות ב-CI)
│
├── design/                   סקיצות HTML: index.html (מה שקיים), next.html (מה שמתוכנן), צילומי מסך, כלי בנייה
│
├── gradle/                   libs.versions.toml (כל הגרסאות) ו-Gradle wrapper
├── build.gradle.kts · settings.gradle.kts · gradle.properties · gradlew
│
├── .github/                  workflows (ci, release), תבניות issue ו-PR, dependabot, CODEOWNERS
│   ├── actions/setup-build/  צעד משותף: JDK 21, Gradle עם מטמון, Android SDK 36
│   └── release.yml           קטגוריות הערות השחרור לפי תוויות ה-PR
└── .claude/skills/           סקילים לכלי AI
    ├── ozer-dev/             כללי הפיתוח של המאגר (תיעוד, commits, PRs, בדיקות, שחרור)
    └── ozer-pack-author/     איך כותבים חבילת כישורים (נייד, לכל כלי AI)
```

## "איפה…?"

| רוצים… | הולכים ל… |
|---|---|
| להוסיף משפט או מילה נרדפת לפקודה קיימת | `skills/<pack>/pack.yaml` → `sentences` / `lexicon` |
| להוסיף פקודה שמפעילה אפליקציה | `skills/<pack>/pack.yaml` → כלי עם `run.intent` ([מדריך](skills-system/authoring.md)) |
| לדעת מה אפשר לשלוח לאפליקציה מסוימת או לקבל ממנה | [מחקר: בדיקה במכשיר](research/app-integrations.md) + [חיבור לאפליקציות אחרות](skills-system/integrations.md) |
| לשנות את המקומות השמורים (הבית, העבודה ומקומות שנוספו) | `android/app/.../ui/places` (הגיליון) + `assist/PlaceNames.kt` (השמות והיעדים) + `SavedPlaces.kt` ב-`android/data/.../prefs` + [pack-format.md §4](skills-system/pack-format.md#4-רשימות-enum) |
| להוסיף יכולת Android חדשה | builtin ב-`android/app/.../executors` + [builtins.md](skills-system/builtins.md) |
| לשפר את ההבנה העברית | `core/nlu` + `nlu-data/he` + מבחן ב-`nlu-data/benchmark` |
| לשפר את מה שמוצע כשהכללים לא מבינים | בקשות ב-`nlu-data/phrasings`; הקוד ב-`core/nlu/.../learned`, ההחלטה ב-`Decisions` ב-`core/engine`, והלמידה בטלפון ב-`android/app/.../assist/LearnedLayer.kt` + [learned-layer.md](nlu/learned-layer.md) |
| לשנות מה נמצא בוויקיפדיה בלי רשת, ואיך ערך הופך לטקסט | `core/zim`: ‏`Encyclopedia` (החיפוש), `ArticleText` (הטקסט), `ZimFile` (הקובץ) + [ADR-0023](adr/0023-own-zim-reader.md) |
| לשנות צבע, צורה או גופן | `android/designsystem` + [שפת העיצוב](design/README.md) |
| להוסיף אייקון של 1×1 למסך הבית של הטלפון, או לבחירה של פעולה ואוטומציה | `tools/icons/drawn_icons.py` + `ShortcutIcon.kt` ב-`android/designsystem` + `android/app/.../surfaces/PhoneIcon.kt` ו-`ui/icons` + [assistant.md §6.2](platform/assistant.md#62-אייקונים-וקיצורי-דרך) |
| לשנות מסך | `android/app/.../ui/<screen>` + [screens.md](design/screens.md) + צילומי הייחוס ב-`android/app/src/test/screenshots/` |
| להוסיף פעולה לאריחים, לשבבים ולווידג'ט, או לשנות מה נגיעה עושה | `android/data/.../data/action` (`Action`, ‏`ActionCatalog`, ‏`PersonalActions`) + `android/app/.../actions` + העורך ב-`android/app/.../ui/actions` + [ADR-0019](adr/0019-one-action-model.md) |
| להוסיף ווידג'ט | `android/widgets` + [widgets.md](design/widgets.md) |
| לשנות את התשובה הקולית | `android/app/.../tts` + [speech.md §8](platform/speech.md#8-תגובה-קולית-tts) |
| לשנות את הצליל והרטט של ההקשבה | `android/app/.../stt/ListeningCue.kt` + [speech.md §4.1](platform/speech.md#41-סימן-להקשבה) |
| לשנות מה קורה בלחיצה על כפתור האוזניות | `android/app/.../assist/AssistActivity.kt`, ומי עונה: `platform/HeadsetButton.kt` + [assistant.md §3.1](platform/assistant.md#31-אוזניות-מסך-כבוי-וטלפון-נעול) |
| לשנות מה עובד בטלפון נעול | `android/app/.../platform/LockedPhone.kt` + [assistant.md §3.1](platform/assistant.md#31-אוזניות-מסך-כבוי-וטלפון-נעול) |
| לשנות איך אוטומציות נשמרות, מחומשות ורצות | `android/app/.../automations` + [automation.md](platform/automation.md) |
| לשנות איך תזכורות נקבעות ומצלצלות, ומה חוזר אחרי עצירה בכוח | `android/app/.../reminders` + [automation.md §2](platform/automation.md#2-מי-מריץ-את-המנוע) |
| לשנות איך התראה נראית ונשמעת (בשקט, בצליל, בצלצול, במסך מלא) | `android/app/.../alerts` + [screens.md §5](design/screens.md#5-תזכורות) |
| לשנות את אירועי היומן של העוזר ואת ההתראות שלהם | `android/app/.../events` + `ui/calendar` (המסכים) + `executors/EventsAdd.kt` + [ADR-0020](adr/0020-own-calendar-events.md) |
| לשנות את היומן ואת מסך האירוע | `android/app/.../ui/calendar` + `EventsRepository` ב-`android/data/.../repo` + `EventDates` ב-`core/builtins/.../EventDates.kt` + [screens.md §14](design/screens.md#14-יומן-מתוכנן) |
| לשנות את מסך זמני היום | `android/app/.../ui/zmanim` + `DayZmanim.day` ב-`core/builtins/.../Zmanim.kt` + [screens.md §15](design/screens.md#15-זמני-היום-מתוכנן) |
| לשנות את המניינים: המסך, החישוב או התזכורות | `android/app/.../ui/minyan` (המסכים) + `Minyanim.kt` ב-`core/builtins` (מתי המניין הבא) + `android/app/.../minyan` (התזכורות) + `executors/MinyanimAdd.kt` + [ADR-0024](adr/0024-own-minyanim.md) + [screens.md §19](design/screens.md#19-מניינים) |
| לשנות את הסטופר או את הטיימרים | `android/app/.../stopwatch` + `ui/stopwatch` (המסך) + `executors/StopwatchBuiltins.kt` + [builtins.md](skills-system/builtins.md#מכשיר-פלטפורמה) + [screens.md §16](design/screens.md#16-סטופר-וטיימרים-מתוכנן) |
| לעדכן את רשימת היישובים של "איפה אני" | `python3 tools/places/build_localities.py` → `core/builtins/src/main/resources/…/localities.tsv` + [builtins.md](skills-system/builtins.md#מכשיר-פלטפורמה) |
| לשנות את מסך הכישורים: מה מוצג, אילו משפטים, ומה יקרה מתחת להם | `android/app/.../ui/skills` + [screens.md §8](design/screens.md#8-כישורים-ניהול-חבילות) |
| לשנות את הגיבוי והשחזור | `data/backup` ב-`android/data` + `android/app/.../ui/backup` + [backup.md](platform/backup.md) |
| לשנות את בודק העדכונים | `android/app/.../updates` + המסך ב-`android/app/.../ui/updates` + [updates.md](platform/updates.md) |
| לשנות תהליך שחרור | `.github/workflows/release.yml` + `tools/release` + [release.md](dev/release.md) |
| לשנות את בדיקות ה-CI | `.github/workflows/ci.yml` + `tools/docs-check` + [testing.md](dev/testing.md) |
| להריץ את האפליקציה בסשן, או לשנות את הבקשות המוקלדות | `tools/apk-run/` (`run.sh`, `typed-requests.json`, `emulator-only.json`) + [testing.md §4](dev/testing.md#4-הרצת-האפליקציה-apk-runner) |
| להבין למה משהו בנוי ככה | [ADRs](adr/README.md) |
