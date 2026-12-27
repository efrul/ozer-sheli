# סביבת פיתוח

> עודכן: 2026-12-22

## דרישות

| מה | גרסה | הערות |
|---|---|---|
| JDK | 21 | Temurin או כל הפצה אחרת. Gradle עצמו נטען דרך ה-wrapper |
| Android SDK | platform 37.1, build-tools 36.1.0 | ה-compileSdk הוא 37.1, כי הספריות בקטלוג דורשות אותו (AGP מתקין אותו אם חסר). ה-targetSdk נשאר 36 |
| Android Studio | 2026.x (אופציונלי) | הפרויקט נבנה גם בלי, משורת הפקודה |
| Python | 3.11+ | בדיקת התיעוד (`tools/docs-check`), כלי השחרור (`tools/release`) ו-`tools/nlu-eval` |
| Node.js | 20+ (אופציונלי) | רק לבניית סקיצות העיצוב ב-`design/tools` |

### התקנת ה-SDK משורת הפקודה

```bash
android --sdk="$ANDROID_HOME" sdk install platform-tools platforms/android-36 build-tools/36.1.0
```

כלי `android` הוא כלי ה-CLI החדש של Android (מחליף את `sdkmanager`). אחר כך:

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
```

## פקודות שימושיות

| פקודה | מה עושה |
|---|---|
| `./gradlew check` | כל הבדיקות והניתוח הסטטי (ליבה, חבילות, אנדרואיד) |
| `./gradlew :core:nlu:test` | בדיקות של מודול אחד |
| `./gradlew :android:app:assembleDebug` | בניית APK לדיבוג |
| `./gradlew :android:app:prepareOzerAssets` | החבילות והלקסיקון כמו שה-APK מקבל אותם ([ADR-0022](../adr/0022-packs-prepared-at-build-time.md)), אל `android/app/build/generated/assets/prepareOzerAssets/`. רצה בכל בנייה של האפליקציה |
| `./gradlew :android:app:verifyRoborazziDebug` | השוואת צילומי מסך |
| `./gradlew :android:app:recordRoborazziDebug` | עדכון צילומי המסך (אחרי שינוי עיצוב מכוון) |
| `./gradlew :tools:cli:installDist` | בניית `ozer` אל `tools/cli/build/install/ozer/bin/ozer` |
| `./gradlew ktlintFormat` | עיצוב קוד אוטומטי |

## `ozer` משורת הפקודה

```bash
alias ozer="$PWD/tools/cli/build/install/ozer/bin/ozer"
ozer validate --strict skills/        # כל החבילות; --strict הופך אזהרות לשגיאות, כמו ב-CI
ozer test skills/core.notes           # הדוגמאות, השליליות ו-tests.yaml של חבילה אחת (-v: כל המקרים)
ozer run "תזכיר לי מחר בשמונה לקנות חלב" --now 2026-12-16T09:00
ozer run "תזכיר לי לקנות חלב" --reply "מחר בשמונה"   # העוזר שואל "מתי להזכיר?", והתשובה ממשיכה את השיחה
ozer pack skills/core.notes -o dist/ --sign-key ~/keys/packs.pem   # dist/core.notes-<גרסה>.ozpack
ozer bench --report bench.md          # מבחן ההבנה, ראו docs/nlu/evaluation.md
ozer learn -o build/learned           # הרשת של השכבה הלומדת, כחצי דקה
ozer run "נגמר לנו החלב" --learned build/learned   # מה העוזר מציע כשהכללים לא מבינים
ozer run --requests asked.txt --learned build/learned   # הרבה בקשות יחד: שורה לכל בקשה, וטאב לפני מה שנאמר אחריה
ozer help run                         # האפשרויות של פקודה
```

- נתיבים בשורת הפקודה יחסיים לתיקייה הנוכחית. ברירות המחדל (`skills/`, `nlu-data/he`, `nlu-data/benchmark/he`) יחסיות
  לשורש המאגר, ולכן `ozer` עובד מכל תיקייה בתוכו. מחוץ למאגר משתמשים ב-`--packs`, `--lexicon` ו-`--categories`.
- `test`, `run` ו-`bench` מדמים טלפון שכל האפליקציות שב-`apps.yaml` של הלקסיקון מותקנות בו, ולכן "מחשבון" לבד פותח את
  המחשבון ([stage1-rules.md §2.3](../nlu/stage1-rules.md#23-שם-של-אפליקציה-לבד-app)).
- `run` היא הרצה יבשה: היא מדפיסה מה הובן, את התוכנית (`ozer-plan/1`), אילו builtins נקראו ואת התגובה. builtins טהורים
  רצים באמת; builtins של הפלטפורמה לא רצים ומחזירים ערך לדוגמה. `--now` קובע את השעה, `--alt` מוסיף חלופה של זיהוי
  הדיבור, `--reply` הוא מה שנאמר אחר כך באותה שיחה (תשובה לשאלה של העוזר, או בקשה חדשה; אפשר כמה, לפי הסדר), ו-`--json`
  מדפיס הכול כ-JSON.
- `learn` לומד את [השכבה הלומדת](../nlu/learned-layer.md) מהחבילות ומ-`nlu-data/phrasings`. בנייה של האפליקציה עושה את זה לבד
  (המשימה `learnTools`), רק כשמשהו מהם השתנה. בלי `--learned`, ‏`run` ו-`bench` מראים את הכללים לבדם.
- `test` בודק כל חבילה יחד עם שאר החבילות ב-`skills/`, כמו במכשיר. דוגמה שהעוזר היה עונה עליה ב"התכוונתם ל…?" נספרת
  כחלשה, לא ככישלון. טריגר ותנאי שקוראים את אותן מילים ("הטלפון בטעינה") לא עושים דוגמה לחלשה, כי בבקשה הסמן מכריע
  ביניהם ("כש" או "אם", [stage1-rules §5](../nlu/stage1-rules.md#5-בקשות-מורכבות)).
- `--sign-key` מקבל מפתח פרטי Ed25519 בפורמט PEM. המפתח לא נשמר במאגר: ב-CI הוא מגיע מ-GitHub secrets.
- קוד יציאה: `0` תקין, `1` כשלונות (ב-`bench`: ירידה מול הבסיס), `2` שגיאת שימוש.
- סקריפט ההפעלה עובר ל-`C.UTF-8` כשהלוקאל הוא `C` או `POSIX` (קונטיינרים, cron), אחרת בקשות בעברית מגיעות משובשות.

## הרצה על מכשיר או אמולטור

- **מכשיר:** `./gradlew :android:app:installDebug`, ואז: הגדרות → אפליקציות → אפליקציות ברירת מחדל → עוזר דיגיטלי.
- **אמולטור מקומי:** דורש KVM (לינוקס) או Hypervisor (מק/ווינדוס). תמונת מערכת `system-images;android-36;google_apis;x86_64`.
- **בלי אמולטור:** `tools/apk-run/run.sh` מריץ את ה-APK ב-APK-Runner (Robolectric), עם בקשות מוקלדות וצילומי מסך. ראו
  [testing.md §4](testing.md#4-הרצת-האפליקציה-apk-runner).

## מבנה הקוד

ראו [מפת הפרויקט](../PROJECT_MAP.md).
