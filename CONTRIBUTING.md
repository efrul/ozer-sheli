# תרומה לפרויקט

תודה שאתם כאן. המסמך הזה קצר בכוונה; הפרטים נמצאים ב-`docs/dev/`.

## לפני שמתחילים

- קוראים את [החזון](docs/vision.md), את [מפת הפרויקט](docs/PROJECT_MAP.md) ואת [חובת התיעוד](docs/dev/documentation.md).
- מכינים סביבה לפי [setup.md](docs/dev/setup.md).
- לשינוי גדול: פותחים issue קודם, ואם זו החלטה ארכיטקטונית, מציעים [ADR](docs/adr/0000-template.md).

## איך תורמים

1. ענף חדש מ-`main`: `feat/…`, `fix/…`, `docs/…` או `chore/…`.
2. commits קטנים ב-[Conventional Commits](docs/dev/github.md#conventional-commits), באנגלית: `feat(nlu): parse hebrew durations`.
   דוחפים אחרי כל שלב.
3. בדיקות: `./gradlew check`, ואם נגעתם בכישורים או בהבנה, גם `ozer test skills/` ו-`ozer bench`. ראו [testing.md](docs/dev/testing.md).
4. תיעוד יחד עם השינוי: `CHANGELOG.md`, המסמך הרלוונטי, ו-`docs/PROJECT_MAP.md` אם המבנה השתנה. אם השינוי מכניס סעיף
   מ[מפת הדרכים](docs/roadmap.md), מסמנים אותו בבלוק "מצב" של הגרסה.
5. PR אחד בסוף, כשהכול מוכן ובדוק, עם כותרת בפורמט Conventional Commits ותבנית PR ממולאת. בלי PR באמצע, גם לא טיוטה.
   סשן של כלי AI פותח אותו רק אחרי אישור של בעל המאגר ([סדר העבודה](docs/dev/agent-sessions.md#1-סדר-העבודה)).

## להוסיף כישור (בלי לגעת בקוד)

[איך מוסיפים יכולת](docs/skills-system/authoring.md). אפשר גם לבקש מכלי AI, עם הסקיל
[`ozer-pack-author`](.claude/skills/ozer-pack-author/SKILL.md).

## לדווח על בעיה

- **באג:** תבנית "באג", עם גרסה, מכשיר, וצעדים לשחזור.
- **"לא הבין אותי":** תבנית "לא הבין אותי", עם המשפט המדויק ומה ציפיתם שיקרה. אלה הופכים לבדיקות במבחן ההבנה.
- **בקשת יכולת או כישור:** התבניות המתאימות.

## סגנון

- Kotlin: ktlint (`./gradlew ktlintFormat`, ובדיקה ב-`./gradlew ktlintCheck`). ההגדרות ב-`.editorconfig`.
- טקסט בממשק: עברית בלשון ניטרלית. העוזר מדבר בגוף ראשון עבר ("כיוונתי"), ופונה למשתמש ברבים.
- שמות, קוד והערות בקוד: אנגלית.
