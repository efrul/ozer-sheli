# תיעוד

> נקודת הכניסה לכל המסמכים. מפת הקוד והתיקיות: [PROJECT_MAP.md](PROJECT_MAP.md).

## להתחיל כאן

1. [חזון, עקרונות והיקף](vision.md)
2. [ארכיטקטורה](architecture.md)
3. [מפת דרכים](roadmap.md)
4. [מילון מונחים](glossary.md)

## מוצר ועיצוב

| מסמך | על מה |
|---|---|
| [שפת העיצוב](design/README.md) | צבע, טיפוגרפיה, צורה, תנועה, סגנונות מוכנים, נגישות |
| [מסכים](design/screens.md) | לוח הבית, חלון העוזר, פתקים, תזכורות, רשימות, אוטומציות, הגדרות |
| [ווידג'טים](design/widgets.md) | קטלוג, גדלים, סגנונות, הגדרה |
| [סקירת עיצוב, דצמבר 2026](design/review-2026-12.md) | 41 הבדלים בין האפליקציה לסקיצות, וההחלטה על כל אחד |
| [סקירת שימוש, דצמבר 2026](design/review-2026-12-use.md) | מה עלה בשימוש ב-0.4 בטלפון: תיקונים לפני 0.4.0, והתוספות של 0.5 |
| [סקיצות HTML](../design/README.md) | גלריה חיה עם החלפת סגנונות, וצילומי מסך |

## הבנת שפה

| מסמך | על מה |
|---|---|
| [סקירה](nlu/README.md) | שלושת השלבים, הקשר ודיאלוג |
| [שלב 1: כללים](nlu/stage1-rules.md) | נרמול, תבניות, התאמה עמומה, משבצות, בקשות מורכבות |
| [שלב 2: מודל](nlu/stage2-model.md) | מקודד, kNN, ייבוא `.ozmodel`, מתכנן |
| [מבחן ההבנה](nlu/evaluation.md) | מבנה, רעש, מדדים, יעדים |

## כישורים

| מסמך | על מה |
|---|---|
| [מערכת הכישורים](skills-system/README.md) | מושגים, קטגוריות ותגיות, מחזור חיים, הפצה |
| [פורמט החבילה](skills-system/pack-format.md) | `ozer-pack/1` במלואו |
| [Plan IR](skills-system/plan-ir.md) | תוכניות, תנאים, משתנים, אוטומציות |
| [builtins](skills-system/builtins.md) | כל היכולות המובנות |
| [Intents ואפליקציות](skills-system/android-intents.md) | אינדקס אפליקציות, קישורי עומק, פרמטרים |
| [חיבור לאפליקציות אחרות](skills-system/integrations.md) | הצעה: דרכים, פעולות מובנות חדשות, חוזה שאילתות, סדר עבודה |
| [חוזה השאילתות בין אפליקציות](skills-system/app-query.md) | `ozer-app-query/1`: איך אפליקציה עונה לעוזר בנתונים, ו-`app.query` |
| [אבטחה](skills-system/security.md) | מודל איום, חתימות, פרטיות |
| [הוספת יכולת](skills-system/authoring.md) | המדריך המעשי (גם לכלי AI) |

## פלטפורמה

| מסמך | על מה |
|---|---|
| [עוזר ברירת מחדל](platform/assistant.md) | VIS, חלון העוזר, הרשאות, היכרות |
| [דיבור](platform/speech.md) | מנועי זיהוי, Klomos, n-best, TTS |
| [אוטומציות](platform/automation.md) | טריגרים, תנאים, מי מריץ, מגבלות |
| [עדכונים וייבוא](platform/updates.md) | אפליקציה, חבילות, מודלים, ערוצים |

## פיתוח

| מסמך | על מה |
|---|---|
| [סביבת פיתוח](dev/setup.md) | דרישות, פקודות, `ozer` |
| [בדיקות](dev/testing.md) | שכבות, כללים, צילומי מסך, APK-Runner |
| [שחרור גרסאות](dev/release.md) | SemVer, versionCode, תהליך, חתימה |
| [חובת תיעוד](dev/documentation.md) | מה מתעדים ואיפה, שפה, אכיפה |
| [GitHub](dev/github.md) | ענפים, commits, PRs, תוויות, מה GitHub נותן |
| [סשנים של Claude](dev/agent-sessions.md) | הרגלים שחוסכים זמן, סשן בענן, סשנים במקביל, והעברה מסשן לסשן |
| [החלטות (ADR)](adr/README.md) | כל ההחלטות הארכיטקטוניות |

## מחקר (רקע, רובו באנגלית)

[עיצוב M3](research/design-m3.md) · [כללי הבנה בעברית](research/hebrew-nlu-rules.md) · [מודלים](research/nlu-models.md) · [פלטפורמת אנדרואיד](research/android-platform.md) · [חיבור לאפליקציות בטלפון](research/app-integrations.md) (בדיקה במכשיר, בעברית) · [לקראת 0.5: סביבה](research/environment.md) (בעברית: גודלי מסך, פעולות ישירות, יומן עברי, ספריית זמנים, עצירה בכוח)
