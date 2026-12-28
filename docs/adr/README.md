# החלטות ארכיטקטורה (ADR)

כל החלטה משמעותית נכתבת כאן. איך ומתי: [ADR-0001](0001-record-architecture-decisions.md) · [תבנית](0000-template.md).

| # | החלטה | סטטוס |
|---|---|---|
| [0001](0001-record-architecture-decisions.md) | מתעדים החלטות ארכיטקטורה ב-ADR | התקבלה |
| [0002](0002-kotlin-compose-material3-expressive.md) | Kotlin, Jetpack Compose ו-Material 3 Expressive | התקבלה |
| [0003](0003-pure-kotlin-core.md) | ליבה ב-Kotlin טהור, בלי Android | התקבלה |
| [0004](0004-skills-as-data-packs.md) | כישורים הם חבילות נתונים, לא קוד | התקבלה |
| [0005](0005-staged-nlu-rules-first.md) | הבנה בשלבים: קודם כללים, אחר כך מודל מיובא | התקבלה |
| [0006](0006-plan-ir.md) | כל הבנה מייצרת תוכנית (Plan IR) לפני ביצוע | התקבלה |
| [0007](0007-distribution-via-github-releases.md) | הפצה דרך GitHub Releases, עם עדכון מתוך האפליקציה | התקבלה |
| [0008](0008-manual-di-first.md) | הרכבת תלויות ידנית (AppGraph) בשלב הראשון | התקבלה |
| [0009](0009-system-speech-recognition.md) | זיהוי דיבור דרך מנוע המערכת (ו-Klomos) | התקבלה |
| [0010](0010-dashboard-not-chat.md) | לוח פעולות ונתונים במקום מסך צ'אט | התקבלה |
| [0011](0011-language-policy.md) | מדיניות שפה: עברית למסמכים, אנגלית לקוד | התקבלה |
| [0012](0012-versioning.md) | גרסאות: SemVer, תגיות, ו-versionCode נגזר | התקבלה |
| [0013](0013-r8-without-obfuscation.md) | R8 בגרסת השחרור, בלי ערבול שמות | התקבלה |
| [0014](0014-inter-app-query-contract.md) | חוזה שאילתות בין אפליקציות (`ozer-app-query/1`) ו-`app.query` | התקבלה |
| [0015](0015-reading-content-providers.md) | קריאה מספקי תוכן של אפליקציות אחרות (`content.query`) | התקבלה |
| [0016](0016-notification-listener.md) | מאזין התראות: קריאת התראות, תשובה ונגנים | התקבלה |
| [0017](0017-root-and-secure-settings.md) | פעולות רוט והגדרות מאובטחות, מרשימה סגורה | התקבלה |
| [0018](0018-how-automations-run-on-android.md) | אוטומציה רצה ב-WorkManager, וכל טריגר נשמע במנגנון הזול ביותר שמעיר את האפליקציה | התקבלה |
| [0019](0019-one-action-model.md) | פעולה היא דבר אחד, שכל המשטחים מפעילים | התקבלה |
| [0020](0020-own-calendar-events.md) | אירועי היומן של העוזר נשמרים אצלו, ויומן המכשיר מוצג לצידם | מוצעת |
| [0021](0021-learned-layer-from-letters.md) | שכבה לומדת קטנה בתוך האפליקציה, שמציעה ולא מבצעת | התקבלה |
| [0022](0022-packs-prepared-at-build-time.md) | החבילות המובנות והלקסיקון מוכנים כבר בבנייה של האפליקציה | התקבלה |
| [0023](0023-own-zim-reader.md) | ויקיפדיה בלי רשת נקראת מקובץ ZIM, בקורא משלנו | התקבלה |
| [0024](0024-own-minyanim.md) | בתי הכנסת והתפילות נשמרים אצל העוזר, והשעה מחושבת מזמני היום | מוצעת |
| [0025](0025-no-model-add-on-for-now.md) | אין תוסף של מודל הבנה ב-0.6, ואם יהיה, הוא ב-LiteRT | התקבלה |
| [0027](0027-waiting-between-steps.md) | המתנה ארוכה בין צעדים נשמרת, וההמשך הוא ריצה חדשה | התקבלה |
| [0028](0028-one-kind-of-list.md) | רשימה היא פתק עם שורות, ויש סוג אחד שלה | התקבלה |
