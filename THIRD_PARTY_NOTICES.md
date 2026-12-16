# רכיבי צד שלישי

> עודכן: 2026-12-16. כל תלות חדשה נכנסת ל-`gradle/libs.versions.toml` ונרשמת כאן, עם הרישיון שלה (AGENTS.md, כלל 10).

## בתוך האפליקציה (מופץ ב-APK)

| רכיב | גרסה | רישיון | הערות |
|---|---|---|---|
| AndroidX: Compose (UI, Material 3, Material Icons), Activity, Core, Core Splashscreen, Lifecycle, Navigation, Room, WorkManager, DataStore, Glance, Graphics Shapes | לפי `gradle/libs.versions.toml` | Apache-2.0 | Google / AOSP |
| Material Components for Android | 1.14.0 | Apache-2.0 | ערכת הנושא של חלונות שאינם Compose |
| Kotlin Standard Library, kotlinx.coroutines, kotlinx.serialization | 2.5.0 / 1.11.0 / 1.13.0 | Apache-2.0 | JetBrains |
| kaml | 0.104.0 | Apache-2.0 | קריאת YAML של חבילות כישורים |
| KosherJava Zmanim | 3.1.0 | **LGPL-2.1** | לוח עברי וזמני היום. משמש כספרייה בלי שינויים. קוד המקור: github.com/KosherJava/zmanim |
| Heebo (גופן) | – | SIL OFL 1.1 | מוטמע באפליקציה ובסקיצות |
| Material Icons | לפי ה-BOM | Apache-2.0 | |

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
| MASSIVE (Amazon), חלק he-IL | CC BY 4.0 | מחקר ומבחן ההבנה (`massive-mapped.jsonl`, מתוכנן). לא מופץ באפליקציה |
| multilingual-e5-small | MIT | מועמד למודל שלב 2. יופץ כקובץ נפרד, עם הרישיון בתוך המודל |

מודל או חבילת כישורים שמיובאים מקובץ נושאים את הרישיון שלהם בשדה `license` של המניפסט.

