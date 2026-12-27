# רכיבי צד שלישי

> עודכן: 2026-12-27. כל תלות חדשה נכנסת ל-`gradle/libs.versions.toml` ונרשמת כאן, עם הרישיון שלה (AGENTS.md, כלל 10).

## בתוך האפליקציה (מופץ ב-APK)

הרשימה הזו מוצגת גם באפליקציה, עם הנוסח המלא של כל רישיון: הגדרות, "אודות ועדכונים", "רישיונות קוד פתוח"
([`ui/about/Components.kt`](android/app/src/main/kotlin/io/github/efrul/ozersheli/ui/about/Components.kt)). שורה חדשה
כאן צריכה גם רכיב שם, באותו שם, ו-`LicensesTest` משווה ביניהן. קובצי הרישיונות נמצאים ב-`assets/licenses/` של
`:android:app` ושל `:android:designsystem`.

| רכיב | גרסה | רישיון | הערות |
|---|---|---|---|
| AndroidX, Jetpack Compose, Material 3 | לפי `gradle/libs.versions.toml` | Apache-2.0 | Google / AOSP: Compose (UI, Material 3), Activity, Core, Lifecycle, Navigation, Room, DataStore, Glance, Graphics Shapes, WorkManager |
| Kotlin, kotlinx.coroutines, kotlinx.serialization, AtomicFU | לפי `gradle/libs.versions.toml` | Apache-2.0 | JetBrains |
| kaml | 0.104.0 | Apache-2.0 | קריאת YAML של חבילות כישורים |
| SnakeYAML Engine KMP | דרך kaml | Apache-2.0 | github.com/krzema12/snakeyaml-engine-kmp |
| Okio | דרך kaml ו-DataStore | Apache-2.0 | Square |
| UrlEncoder | דרך kaml | Apache-2.0 | github.com/ethauvin/urlencoder |
| Guava ListenableFuture, JSpecify, JetBrains Annotations, Poko Annotations | דרך הספריות האחרות | Apache-2.0 | ממשק אחד, ותוויות לקומפיילר |
| KosherJava Zmanim | 3.1.0 | **LGPL-2.1** | לוח עברי וזמני היום (`core:builtins`), ותאריך עברי במשבצת התאריך (`core:nlu`). משמש כספרייה בלי שינויים. קוד המקור: github.com/KosherJava/zmanim |
| zstd-jni | 1.6.0-3 | BSD-2-Clause | פריסת zstd בקובצי ZIM של ויקיפדיה (`core:zim`, [ADR-0023](docs/adr/0023-own-zim-reader.md)). Copyright (c) 2015-present, Luben Karavelov |
| Zstandard | בתוך zstd-jni | BSD-3-Clause | הספרייה שהוא עוטף. Copyright (c) Meta Platforms, Inc. and affiliates |
| XZ for Java | 1.13 | 0BSD | פריסת xz בקובצי ZIM ישנים (`core:zim`) |
| MaterialKolor | 6.1.0 | MIT | ערכות צבע מזרע ומהטפט, מהמודול `material-color-utilities` |
| Material Color Utilities | בתוך MaterialKolor | Apache-2.0 | Google, החישוב של הצבעים |
| Heebo | – | SIL OFL 1.1 | גופן, ב-`android/designsystem/src/main/res/font/`, עם [הרישיון](android/designsystem/src/main/assets/licenses/) |
| Rubik | – | SIL OFL 1.1 | כנ״ל |
| Assistant | – | SIL OFL 1.1 | כנ״ל |
| Material Symbols | – | Apache-2.0 | כ-100 אייקונים כ-vector drawables ב-`android/designsystem`, והרישיון באותה תיקייה |
| GeoNames | הורדה מ-2026-12-25 | **CC BY 4.0** | רשימת היישובים: השמות העבריים, הקואורדינטות והגבהים של היישובים, ל"איפה אני" ולזמני היום, ב-`core/builtins/src/main/resources/…/localities.tsv`. "Contains data from GeoNames (https://www.geonames.org), licensed under CC BY 4.0". נבנה ב-`tools/places/build_localities.py`. מאותה רשימה באים השמות של היישובים הקטנים ב-`nlu-data/he/places.yaml` |
| MASSIVE | 1.1, חלק he-IL | **CC BY 4.0** | מאגר בקשות של Amazon, ובתוכו טקסט מ-SLURP: חלק מהבקשות מחלק האימון, בתוויות שמופו לכלים שלנו, ב-`assets/nlu/learned/lines.tsv`; גם הקבצים שלידו, `net.bin` ו-`values.bin`, נלמדו מהן ([learned-layer.md](docs/nlu/learned-layer.md#3-ממה-ואיך-היא-לומדת)). "MASSIVE" by Amazon, from https://github.com/alexa/massive, licensed under CC BY 4.0; localized from SLURP (https://github.com/pswietojanski/slurp), CC BY 4.0 |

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
| MASSIVE 1.1 (Amazon), חלק he-IL, ובתוכו טקסט מ-SLURP | CC BY 4.0 | ארבעה קבצים, בתוויות שמופו לכלים שלנו: 2,566 בקשות מחלק המבחן הן מבחן נפרד של ההבנה, ב-`nlu-data/benchmark/massive/`, ‏60 על רכבות ודרכים מחלקי המבחן והפיתוח הן ב-`nlu-data/benchmark/transit/people.jsonl`, ‏1,728 לכישורים שמתווספים הן ב-`nlu-data/benchmark/added/asked.jsonl`, ו-9,798 מחלק האימון הן מחומר הלימוד של השכבה הלומדת, ב-`nlu-data/phrasings/massive.tsv`, והמילים המסומנות ב-1,101 מהן ב-`massive-values.tsv` (ה-README של כל תיקייה מפרט את המקור ואת השינויים). "MASSIVE" by Amazon, from https://github.com/alexa/massive, licensed under CC BY 4.0; localized from SLURP (https://github.com/pswietojanski/slurp), CC BY 4.0 |
| multilingual-e5-small | MIT | מועמד למודל שלב 2. יופץ כקובץ נפרד, עם הרישיון בתוך המודל |

מודל או חבילת כישורים שמיובאים מקובץ נושאים את הרישיון שלהם בשדה `license` של המניפסט.

