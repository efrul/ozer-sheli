# עבודה ב-GitHub

> עודכן: 2026-12-16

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
`updates`, `data`, `design`, `docs`, `release`. שינוי שובר: `feat(skills)!:` ושורת `BREAKING CHANGE:` בגוף ההודעה.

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
| **Rulesets** (הגנה על `main`) | חובת PR, CI ירוק, בלי force-push | ⚠️ פעולה של בעל המאגר |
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

תוויות התחום מתווספות אוטומטית לפי הקבצים שהשתנו (`.github/labeler.yml`). התוויות וה-Milestones נוצרים בסקריפט
`tools/github/bootstrap.sh` (דרך `gh api`).

## 4. סודות

ראו [release.md](release.md#4-חתימה). אף פעם לא שומרים מפתחות, keystore או `.env` במאגר; `.gitignore` חוסם אותם.
