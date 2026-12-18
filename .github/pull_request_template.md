<!--
כותרת ה-PR: Conventional Commits באנגלית, למשל feat(nlu): parse Hebrew ordinal dates
(PR title in Conventional Commits form; it becomes the squash commit message). התיאור יכול להיות בעברית.
-->

## מה ולמה (summary)

<!-- מה השתנה ולמה. קישור ל-issue: Closes #123 -->

## סוג השינוי (type)

- [ ] `feat`: יכולת חדשה
- [ ] `fix`: תיקון באג
- [ ] `docs`: תיעוד בלבד
- [ ] `refactor` / `perf` / `test`
- [ ] `build` / `ci` / `chore`
- [ ] שינוי שובר: `!` בכותרת, שורת `BREAKING CHANGE:`, והתווית `breaking` (breaking change)

## איך זה נבדק (testing)

<!-- אילו פקודות הורצו. מה שלא היה אפשר להריץ (למשל בלי Android SDK או אמולטור) כותבים כאן, ולא מסמנים כעובר. -->

## רשימת בדיקה (checklist)

- [ ] `./gradlew check` עובר (build, tests, ktlint)
- [ ] נוספו או עודכנו בדיקות. תיקון באג כולל בדיקה שנכשלת לפני התיקון (tests)
- [ ] חבילות או הבנה: `ozer validate --strict skills/` ו-`ozer test skills/` עוברים, ותוצאות `ozer bench` למטה, בלי ירידה של יותר מנקודה באף כוונה (packs / NLU)
- [ ] שינוי בממשק: צילומי Roborazzi הוקלטו מחדש, ולפני/אחרי מצורפים למטה (UI screenshots)
- [ ] התיעוד עודכן לפי הטבלה ב-`docs/dev/documentation.md` (docs)
- [ ] ההתקדמות נרשמה: הסעיף סומן בבלוק "מצב" של הגרסה ב-`docs/roadmap.md`, והחלטות מסקירת העיצוב נוספו ל"מה כבר נכנס" (progress)
- [ ] `CHANGELOG.md`, תחת `[Unreleased]` ובעברית, או התווית `skip-changelog` לשינוי שמשתמשים לא מרגישים (changelog)
- [ ] `docs/PROJECT_MAP.md` עודכן, אם נוספו, הוזזו או נמחקו תיקייה או מודול (project map)
- [ ] ADR להחלטה ארכיטקטונית. שינוי בפורמט: מפרט, סכמה והערת הגירה (ADR / formats)
- [ ] כותרת ה-PR ב-Conventional Commits (title)

## צילומי מסך ומבחן ההבנה (screenshots, ozer bench)

<!-- לפני/אחרי לשינויי ממשק, וטבלת ozer bench לשינויי הבנה. אם לא רלוונטי, מוחקים את הסעיף. -->
