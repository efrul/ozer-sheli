# רכיבי צד שלישי

> עודכן: 2026-12-22. כל תלות חדשה נכנסת ל-`gradle/libs.versions.toml` ונרשמת כאן, עם הרישיון שלה (AGENTS.md, כלל 10).

## בתוך האפליקציה (מופץ ב-APK)

| רכיב | גרסה | רישיון | הערות |
|---|---|---|---|
| AndroidX: Compose (UI, Material 3), Activity, Core, Lifecycle, Navigation, Room, DataStore, Glance, Graphics Shapes, WorkManager | לפי `gradle/libs.versions.toml` | Apache-2.0 | Google / AOSP |
| Kotlin Standard Library, kotlinx.coroutines, kotlinx.serialization | 2.5.0 / 1.11.0 / 1.13.0 | Apache-2.0 | JetBrains |
| kaml | 0.104.0 | Apache-2.0 | קריאת YAML של חבילות כישורים |
| KosherJava Zmanim | 3.1.0 | **LGPL-2.1** | לוח עברי וזמני היום (`core:builtins`), ותאריך עברי במשבצת התאריך (`core:nlu`). משמש כספרייה בלי שינויים. קוד המקור: github.com/KosherJava/zmanim |
| MaterialKolor (`material-color-utilities`) | 6.1.0 | MIT, וחלקים מ-Material Color Utilities של Google ב-Apache-2.0 | ערכות צבע מזרע ומהטפט |
| Heebo, Rubik, Assistant (גופנים) | – | SIL OFL 1.1 | `android/designsystem/src/main/res/font/`, והרישיונות ב-[`android/designsystem/licenses/`](android/designsystem/licenses/) |
| Material Symbols (אייקונים) | – | Apache-2.0 | כ-100 אייקונים כ-vector drawables ב-`android/designsystem`, והרישיון באותה תיקייה |
| GeoNames (רשימת היישובים) | הורדה מ-2026-12-18 | **CC BY 4.0** | השמות העבריים והקואורדינטות של היישובים ל"איפה אני", ב-`core/builtins/src/main/resources/…/localities.tsv`. "Contains data from GeoNames (https://www.geonames.org), licensed under CC BY 4.0". נבנה ב-`tools/places/build_localities.py` |
| MASSIVE 1.1 (Amazon), חלק he-IL, ובתוכו טקסט מ-SLURP | – | **CC BY 4.0** | חלק מהבקשות מחלק האימון, בתוויות שמופו לכלים שלנו, ב-`assets/nlu/learned/lines.tsv`; גם הרשת שלידו, `net.bin`, למדה מהן ([learned-layer.md](docs/nlu/learned-layer.md#3-ממה-ואיך-היא-לומדת)). "MASSIVE" by Amazon, from https://github.com/alexa/massive, licensed under CC BY 4.0; localized from SLURP (https://github.com/pswietojanski/slurp), CC BY 4.0 |

**LGPL-2.1:** הספרייה נכללת כמו שהיא, בלי שינויים, והקוד שלנו רק קורא לה. מי שרוצה להחליף אותה בגרסה אחרת יכול לבנות
את האפליקציה מהמקור עם הגרסה שלו (`gradle/libs.versions.toml`). אם נשנה את הספרייה עצמה, השינוי יפורסם באותו רישיון.

## סקיצות העיצוב (`design/`)

| רכיב | רישיון | הערות |
|---|---|---|
| Heebo, Assistant, Rubik, Noto Sans Hebrew (גופנים) | SIL OFL 1.1 | `design/sketches/assets/fonts/`, עם קובצי הרישיון |
| Material Symbols (אייקונים) | Apache-2.0 | |
| material-color-utilities | Apache-2.0 | ארוז בתוך `design/sketches/assets/theme-engine.js` |

## בבנייה ובבדיקות בלבד (לא מופץ)

| רכיב | רישיון |
|---|---|
| Android Gradle Plugin, Gradle | Apache-2.0 |
| KSP | Apache-2.0 |
| JUnit 5 (Jupiter, Platform), JUnit 4 | EPL-2.0 |
| Robolectric | MIT |
| Roborazzi | Apache-2.0 |
| AndroidX Test, Espresso | Apache-2.0 |
| ktlint, ktlint-gradle | MIT |

## נתונים ומודלים

| רכיב | רישיון | שימוש |
|---|---|---|
| MASSIVE 1.1 (Amazon), חלק he-IL, ובתוכו טקסט מ-SLURP | CC BY 4.0 | שני קבצים, בתוויות שמופו לכלים שלנו: 2,566 בקשות מחלק המבחן הן מבחן נפרד של ההבנה, ב-`nlu-data/benchmark/massive/`, ו-9,516 מחלק האימון הן מחומר הלימוד של השכבה הלומדת, ב-`nlu-data/phrasings/massive.tsv` (ה-README של כל תיקייה מפרט את המקור ואת השינויים). "MASSIVE" by Amazon, from https://github.com/alexa/massive, licensed under CC BY 4.0; localized from SLURP (https://github.com/pswietojanski/slurp), CC BY 4.0 |
| multilingual-e5-small | MIT | מועמד למודל שלב 2. יופץ כקובץ נפרד, עם הרישיון בתוך המודל |

מודל או חבילת כישורים שמיובאים מקובץ נושאים את הרישיון שלהם בשדה `license` של המניפסט.

