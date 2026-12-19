# עבודה ב-GitHub

> עודכן: 2026-12-19

## 1. זרימת עבודה

```mermaid
gitGraph
  commit id: "chore: initial commit"
  branch feat/nlu-slots
  commit id: "feat(nlu): duration slot"
  commit id: "test(nlu): duration edge cases"
  checkout main
  merge feat/nlu-slots id: "PR #12 (squash)"
  commit id: "chore(release): 0.1.0-alpha.1" tag: "v0.1.0-alpha.1"
```

- **ענפים:** `feat/…`, `fix/…`, `docs/…`, `chore/…`. ענף לכל נושא, PR לכל ענף.
- **PR קטן וממוקד.** אם התיאור צריך "וגם", כנראה שאלה שני PRs.
- **כותרת PR** בפורמט Conventional Commits, כי היא הופכת להודעת ה-commit במיזוג (squash).
- **מיזוג:** squash כברירת מחדל. PR גדול עם commits מסודרים (כמו ה-PR הראשון) יכול להתמזג ב-rebase כדי לשמור את ההיסטוריה.

### Conventional Commits

```text
<type>(<scope>): <מה השתנה, באנגלית, בזמן הווה>

<למה, אם זה לא ברור מאליו>

Refs #12
```

| type | מתי |
|---|---|
| `feat` | יכולת חדשה |
| `fix` | תיקון באג |
| `docs` | תיעוד בלבד |
| `test` | בדיקות בלבד |
| `refactor` | שינוי מבנה בלי שינוי התנהגות |
| `perf` | ביצועים |
| `build` / `ci` | Gradle / GitHub Actions |
| `chore` | תחזוקה, גרסאות, תלויות |

**scopes:** `nlu`, `skills`, `engine`, `builtins`, `cli`, `app`, `ui`, `widgets`, `assist`, `speech`, `automation`,
`updates`, `data`, `design`, `docs`, `release`, `ci`, `build`. שינוי שובר: `feat(skills)!:` ושורת `BREAKING CHANGE:`
בגוף ההודעה.

## 2. מה GitHub נותן לנו, ומה אנחנו משתמשים בו

| יכולת | שימוש | מצב |
|---|---|---|
| **Actions** | CI, Release, APK-Runner, תוויות אוטומטיות | ✅ |
| **Releases** | APK, חבילות, מודלים, `update.json`; pre-release לגרסאות בטא | ✅ |
| **Milestones** | אבן דרך לכל גרסה (0.1 … 1.0), לפי [roadmap.md](../roadmap.md) | ✅ |
| **Labels** | סוג, תחום, עדיפות, `run:emulator`, `skip-changelog`, `breaking` | ✅ |
| **Issue forms** | באג, בקשת יכולת, "לא הבין אותי", בקשת כישור | ✅ |
| **PR template** | רשימת בדיקה: בדיקות, תיעוד, צילומי מסך | ✅ |
| **Dependabot** | עדכוני Gradle, Actions, npm ו-pip, פעם בשבוע, מקובצים | ✅ |
| **CODEOWNERS** | בעלות לפי תחום | ✅ |
| **Rulesets** (הגנה על `main`) | חובת PR, CI ירוק, בלי force-push ([§5.2](#52-ruleset-ל-main)) | ⚠️ פעולה של בעל המאגר; במאגר פרטי דורש GitHub Pro |
| **Projects** | לוח משימות לפי אבני דרך | אופציונלי |
| **Discussions** | רעיונות ושאלות | אופציונלי |
| **Pages** | גלריית סקיצות העיצוב, ומראה ל-`update.json` | ⚠️ במאגר פרטי דורש תוכנית בתשלום |
| **CodeQL / secret scanning** | ניתוח אבטחה | ⚠️ במאגר פרטי דורש GitHub Advanced Security |

## 3. תוויות

| קבוצה | תוויות |
|---|---|
| סוג | `type:feat`, `type:fix`, `type:docs`, `type:chore`, `type:refactor`, `type:test` |
| תחום | `area:nlu`, `area:skills`, `area:engine`, `area:app`, `area:ui`, `area:widgets`, `area:automation`, `area:updates`, `area:design`, `area:ci`, `area:docs` |
| עדיפות | `priority:high`, `priority:low` |
| מיוחדות | `breaking`, `skip-changelog`, `run:emulator`, `good first issue`, `nlu-miss` |

תוויות מוסיפים ביד, כשהן נחוצות. ה-workflow שהוסיף את תוויות התחום לפי הקבצים נכשל בהפעלה בכל PR, ולכן הוסר
(2026-12-19). התוויות וה-Milestones נוצרים בסקריפט
`tools/github/bootstrap.sh` (דרך `gh api`).

## 4. סודות

ראו [release.md](release.md#4-חתימה). אף פעם לא שומרים מפתחות, keystore או `.env` במאגר; `.gitignore` חוסם אותם.

## 5. הגדרות חד-פעמיות של בעל המאגר

ה-workflows והסקריפטים לא משנים את הגדרות המאגר. את אלה עושים פעם אחת, ביד:

| מה | איפה | פירוט |
|---|---|---|
| תוויות ואבני דרך | `tools/github/bootstrap.sh efrul/ozer-sheli` | [§3](#3-תוויות) |
| סודות החתימה | `tools/release/make-keys.sh`, ואז Settings › Secrets and variables › Actions | [release.md §4](release.md#4-חתימה) |
| שיטות מיזוג | Settings › General › Pull Requests | [§5.1](#51-שיטות-מיזוג) |
| הגנה על `main` | Settings › Rules › Rulesets | [§5.2](#52-ruleset-ל-main) |
| הרשאות Actions | Settings › Actions › General | [§5.3](#53-הרשאות-actions) |
| Immutable releases | Settings › General › Releases | [§5.4](#54-immutable-releases-להשאיר-כבוי) |
| רישיון | קובץ `LICENSE` בשורש | [§5.5](#55-רישיון) |

### 5.1 שיטות מיזוג

- להשאיר **Squash** ו-**Rebase**, ולכבות **Merge commits** (ההיסטוריה של `main` נשארת קווית, כמו ב-[§1](#1-זרימת-עבודה)).
- להדליק **Automatically delete head branches**.

### 5.2 Ruleset ל-`main`

New branch ruleset, יעד: Default branch, מצב Active:

- **Restrict deletions** ו-**Block force pushes**.
- **Require a pull request before merging**, עם 0 אישורים: כשיש מתחזק אחד, חובת אישור חוסמת כל מיזוג (GitHub לא
  מאפשר לאשר PR של עצמך).
- **Require status checks to pass:** `Docs`, `Core and CLI`, `Skill packs and NLU benchmark`, `Android app` (שמות
  ה-jobs ב-`ci.yml`). השמות מופיעים ברשימה רק אחרי ש-CI רץ פעם אחת על PR.
- **Allowed merge methods:** Squash, Rebase.

במאגר פרטי, rulesets (וגם הגנת הענפים הישנה) זמינים רק ב-GitHub Pro ומעלה; ב-GitHub Free הם עובדים רק במאגר ציבורי. עד
אז, הכללים ב-[§1](#1-זרימת-עבודה) הם הסכמה בלבד.

### 5.3 הרשאות Actions

- **Actions permissions:** ברירת המחדל, "Allow all actions and reusable workflows", מתאימה. מי שמגביל צריך לסמן
  "Allow actions created by GitHub" ולהוסיף לרשימה את `gradle/actions/setup-gradle@*` ואת
  `nochem-fm/APK-Runner-tool/.github/workflows/apk-test.yml@*` (בדיקת האמולטור, [testing.md](testing.md)). מאגר פרטי
  יכול לקרוא ל-workflow של מאגר ציבורי.
- **Workflow permissions:** "Read repository contents" מספיק. כל workflow מצהיר בעצמו על מה שהוא צריך (`contents: write`
  רק ב-job של הפרסום וב-job שיוצר את התגית, `actions: write` רק ב-job שמפעיל את השחרור על התגית, `pull-requests: write`
  רק בתוויות).
- דקות Actions במאגר פרטי מוגבלות לפי התוכנית. לכן בדיקת האמולטור (10–20 דקות) רצה רק לפי בקשה, עם התווית
  `run:emulator`, ולפני כל גרסה.

### 5.4 Immutable releases: להשאיר כבוי

ערוץ הבטא הוא release קבוע בשם `channel-beta`, וכל גרסה מחליפה בו את `update.json`
([updates.md §2](../platform/updates.md#2-ערוצים)). גם הרצה חוזרת של workflow השחרור, אחרי כישלון, מעלה מחדש את הקבצים
של release קיים. כש-Immutable releases דולק, אי אפשר לשנות release שפורסם, ושני אלה נכשלים: ערוץ הבטא נתקע. מי שרוצה
להדליק אותו צריך קודם להעביר את ערוץ הבטא למקום אחר, למשל Pages.

### 5.5 רישיון

עדיין אין קובץ `LICENSE`, כך שכל הזכויות שמורות. זה מספיק למאגר פרטי. לפני שהמאגר נפתח לציבור (מה שגם מאפשר עדכונים
מתוך האפליקציה, [updates.md §2](../platform/updates.md#2-ערוצים)), בוחרים רישיון ובודקים שהוא מתיישב עם רישיונות
התלויות ב-[THIRD_PARTY_NOTICES.md](../../THIRD_PARTY_NOTICES.md), למשל LGPL-2.1 של zmanim.
