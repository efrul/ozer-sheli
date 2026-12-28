# בדיקות

> עודכן: 2026-12-24

## 1. השכבות

| שכבה | מה בודקים | כלי | איפה | זמן |
|---|---|---|---|---|
| ליבה | נרמול, תבניות, משבצות, ציון, תוכניות, builtins | JUnit 5 | `core/*/src/test` | שניות |
| חבילות | כל `examples` ו-`negatives` של כל כלי, ו-`tests.yaml` | `ozer test` | `skills/*` | שניות |
| מבחן ההבנה | דיוק מול `nlu-data/benchmark/he/` | `ozer bench` | CI | עשרות שניות |
| המבחן העיוור | דיוק מול `nlu-data/benchmark/blind/`, הבקשות של העוזר הקודם, עם בסיס משלו | `ozer bench --data nlu-data/benchmark/blind` | CI | עשרות שניות |
| אנדרואיד (לוגיקה) | Room ומיגרציות שלו (`MigrationTest`), מבצעים, חימוש התראות | Robolectric | `android/*/src/test` | דקה |
| צילומי מסך | מסכים, חלון העוזר, ווידג'טים, בסגנונות שונים | Roborazzi | `android/*/src/test` | דקות |
| הרצת ה-APK | פתיחה, בקשות מוקלדות ובדיקת התשובות, צילומי מסך | APK-Runner (Robolectric) | בסשן: `tools/apk-run/run.sh` | פחות מדקה, אחרי הבנייה |

## 2. כללים

- **תיקון באג = בדיקה** שנכשלת לפני התיקון ועוברת אחריו.
- **כלי חדש = דוגמאות:** לפחות 10 `examples` ו-3 `negatives`. פחות מ-3 דוגמאות היא שגיאה תמיד; פחות מ-10 דוגמאות
  או מ-3 שליליות היא אזהרה, וה-CI מריץ `ozer validate --strict` שהופך אזהרות לשגיאות. כלי פנימי (בלי `sentences`) פטור.
- **שינוי בהבנה = מבחן:** ירידה של יותר מנקודת אחוז בכוונה כלשהי במבחן חוסמת את ה-PR. שיפור מעדכן את קובץ הבסיס
  (`nlu-data/benchmark/baseline.json`) יחד עם השינוי. את הבסיס מורידים רק באישור של בעל המאגר.
- **שינוי עיצוב = צילומים:** מריצים `recordRoborazzi`, ומצרפים לפני/אחרי לתיאור ה-PR.
- **ביטויים רגולריים:** המנוע של אנדרואיד (ICU) דוחה ביטויים שהמחשב מקבל, למשל `}` בלי `\` לפניו, והאפליקציה קורסת רק בטלפון.
  `AndroidRegexTest` קורא את כל ה-`Regex(…)` שבקוד של האפליקציה ובודק אותם לפי הכללים שלו.
- בדיקות לא תלויות בשעון אמיתי, באזור זמן או ברשת: `Clock` מוזרק, אזור הזמן קבוע (`Asia/Jerusalem`).
  `now` קבוע בבקשה לא מספיק: אישור, ביטול ושאלה פתוחה נמדדים לפי ה-`clock` של המנוע, ובדיקה שלא נותנת לו אחד נופלת כמה דקות אחרי
  השעה שכתובה בה, ומאז תמיד. כדי למצוא כאלה, מריצים את הבדיקות עם שעון של יום אחר:

  ```bash
  apt-get install -y faketime
  cat > /tmp/clock.init.gradle.kts <<'EOF'
  allprojects {
      tasks.withType<Test>().configureEach {
          environment("LD_PRELOAD", "/usr/lib/x86_64-linux-gnu/faketime/libfaketimeMT.so.1")
          environment("FAKETIME", "@2027-01-01 17:40:00")
          environment("FAKETIME_DONT_FAKE_MONOTONIC", "1")
          environment("TZ", "Asia/Jerusalem")
      }
  }
  EOF
  ./gradlew -I /tmp/clock.init.gradle.kts --continue :core:engine:test :core:builtins:test :tools:cli:test
  ./gradlew -I /tmp/clock.init.gradle.kts :android:app:testDebugUnitTest --tests '*MinyanimAppTest*'
  ```

  בדיקות האפליקציה רצות כך לאט בערך פי חמישה, ולכן מריצים מהן רק את המחלקות החדשות.
- **בדיקה שבונה `AppGraph` בעצמה** רצה עם `@Config(application = PlainApp::class)`, ולא עם `Application` רגילה: כש-`PlainApp`
  נסגרת, גם מה שרץ ברקע של הגרף נעצר. בלי זה הגרף נשאר בזיכרון (כ-30MB כל אחד), ובסוף הבדיקות נגמר ה-2GB שלהן. מה שעוד
  נשאר, כמו ViewModel שבדיקה יצרה ולא סגרה, משתחרר ב-JVM חדש לכל 60 מחלקות (`setForkEvery` ב-`android/app/build.gradle.kts`).

## 3. צילומי מסך (Roborazzi)

- **מכשירים:** טלפון (411×891dp), טלפון קטן (360×640dp), טאבלט (840×1200dp) למסכים שתומכים.
- **כפתור בלי שם מכשיל את הבדיקה,** בכל מכשיר: משהו שאפשר ללחוץ עליו ואין בו טקסט או `contentDescription`, ולכן קורא המסך אומר עליו
  רק "כפתור" (`assertAllNamed`).
- **טלפון קטן עם גופן גדול** (`Shots.MINI_PHONE`: ‏349×597dp, גופן 1.31), לפי
  [שפת העיצוב §6](../design/README.md#מסך-קטן-וגופן-גדול): כל מסך וכל ווידג'ט מצולם גם בו, בשם שנגמר ב-`_mini_phone`.
  - **איך מוסיפים:** בדיקה עם `@Config(qualifiers = Shots.MINI_PHONE)`, במחלקה שהכלל `ShotDevice` בה לפני הכלל של Compose.
    הוא קובע את גודל הגופן של המערכת לפני שהמסך נפתח, ולכן הוא מגיע גם לחלונות דו-שיח.
  - **טקסט חתוך מכשיל את הבדיקה:** טקסט שנגמר ב-"…", שגבוה או רחב מהמקום שלו, או שמילה בו נשברת באמצע. השוואת תמונות
    מראה רק שמשהו השתנה, ולא שמסך חדש חותך טקסט. מה שמותר לו להיחתך, כמו טקסט שהמשתמש כתב, רשום ב-`MAY_BE_CUT`
    ([`ScreenshotSupport.kt`](../../android/app/src/test/kotlin/io/github/efrul/ozersheli/screenshots/ScreenshotSupport.kt)).
  - **"גודל התצוגה" צעד אחד למעלה** בהגדרות של אנדרואיד מצמצם את אותו טלפון ל-339×604dp (`Shots.MINI_PHONE_ZOOMED`). מסך שבו משהו נכנס
    בדיוק, כמו שלושה כפתורים ליד כותרת, מצולם בגודל הזה.
- **חלון דו-שיח** מצולם ב-`captureScreen`, ברוחב שיש לו בטלפון (320dp לכל היותר). זה תלוי במאפיין
  `robolectric.windowManager.useRequestedSize` ב-`android/app/build.gradle.kts`: בלעדיו Robolectric פורס אותו על כל רוחב
  המסך, ובדיקה של חלון עם שדה טקסט נתקעת ([robolectric#8460](https://github.com/robolectric/robolectric/issues/8460)).
- **שפה:** עברית, RTL. **ערכות:** בהיר, כהה. **סגנונות:** דינמי (צבע מקור קבוע), אקספרסיבי, ניגודיות גבוהה.
- **גודל גופן:** 100% ו-130%.
- קבצי הייחוס נשמרים ב-`android/<module>/src/test/screenshots/`. ב-CI מורץ `verify`, ודוח ההשוואה עולה כ-artifact.
- **צילום מחדש בלי לבנות במחשב,** כשיש כבר PR פתוח (בלעדיו ה-CI לא רץ): דוחפים את הענף, ובסוף ה-CI מורידים את `roborazzi-report`
  (`gh run download <id> -n roborazzi-report`). `<name>_actual.png` הוא הצילום החדש, והוא נכנס לקבצי הייחוס בשם
  `<name>.png`. כך הצילום בא מאותה סביבה שבודקת אותו.

## 4. הרצת האפליקציה: APK-Runner

[APK-Runner](https://github.com/nochem-fm/APK-Runner-tool) מריץ APK בהדמיה של אנדרואיד 14 על ה-JVM (Robolectric): פותח
את האפליקציה, מקליד בקשות לפי תרחיש, בודק את התשובות ומצלם. הוא רץ בסשן, גם בענן, תוך שניות, בלי מחשב ובלי אמולטור.

```bash
tools/apk-run/run.sh                                  # בונה APK דיבאג ומריץ את tools/apk-run/typed-requests.json
tools/apk-run/run.sh --release                        # גרסת השחרור, אחרי R8, כמו שמשתמשים מקבלים אותה
tools/apk-run/run.sh --apk path/to/app.apk --scenarios my.json
```

- **מה רץ:** שבע בקשות שמוקלדות בסרגל הפקודה (רשימה, תזכורת, תזכורת שנתית בתאריך עברי, פתק, חישוב, ניסוח שרק
  [השכבה הלומדת](../nlu/learned-layer.md) מכירה, ואוטומציה), וכל אחת נבדקת לפי התשובה. בבקשה
  לרשימה נבדק גם שהרשימה החדשה מופיעה בלוח הבית ("נשארו 2"), ובאוטומציה השאלה "לשמור אוטומציה?" והאישור שלה. כל
  תרחיש מתחיל כשהאפליקציה סגורה. קוד יציאה 0 אומר שכולן עברו.
- **התוצאות:** `report.txt` וצילומי `screens/*.png` בתיקיית הדוח של הכלי. הנתיב מודפס בסוף ההרצה.
- **מתי:** אחרי שינוי שמשתמשים רואים, ולפני כל גרסה עם `--release`: R8 יכול להסיר מחלקה שנוצרת לפי שם, וזה מתגלה רק
  בהרצה ([ADR-0013](../adr/0013-r8-without-obfuscation.md)).
- **גרסת השחרור:** הכלי מוצא את מה שעל המסך דרך עץ הסמנטיקה של Compose, ו-`android/app/proguard-rules.pro` שומר את
  החברים שהוא קורא. בלי זה R8 מסיר אותם, והמסך נראה לכלי ריק.
- **מגבלות ההדמיה:**
  - שירותי המערכת (רשת, מיקום, טלפון) עונים תשובות מדומות, וקוד נייטיב לא רץ.
  - אין בה אפליקציית שעון. לכן תרחיש השעון המעורר נמצא בקובץ נפרד, `tools/apk-run/emulator-only.json`, לאמולטור או
    לטלפון.
  - כל התרחישים של הרצה חולקים תהליך אחד, ולכל אחד אפליקציה משלו. ב-APK מלפני 0.6, שורת הבקשה בכולם מדברת עם העוזר של התרחיש
    הראשון, ולכן שם תרחיש שמוסיף כישור, או שבודק את לוח הבית, צריך להיות ראשון או בקובץ משלו.
  - לוח הבית מתעדכן בה רק אחרי צילום מסך. לכן תרחיש הרשימה מצלם לפני שהוא בודק את הלוח.
  - אנימציה שלא נגמרת תוקעת אותה. כך התגלה שהגל בכרטיס הרשימה נע בלי סוף.
- **אמולטור אמיתי:** הכלי יודע להריץ גם אמולטור (`apkrun android`), אבל בלי האצת חומרה הוא איטי מאוד. הבדיקה באמולטור
  של GitHub Actions הוסרה ב-2026-12-19: היא נכשלה בכל גרסה, כי `uiautomator` אף פעם לא קיבל את לוח הבית במנוחה, ולכן
  לא החזיר את הטקסט שעליו.

## 5. מבחן ההבנה

```bash
ozer bench                               # כל המבחן, מול baseline.json
ozer bench --pack notes --noise          # חבילה אחת, עם רעש
ozer bench --report build/bench.md       # דוח Markdown (ה-CI מצרף אותו לסיכום העבודה)
ozer learn -o build/learned && ozer bench --learned build/learned   # גם מה השכבה הלומדת מוסיפה
```

הפורמט, המדדים והיעדים: [nlu/evaluation.md](../nlu/evaluation.md). שינוי ב-`nlu-data/phrasings` או בקוד הלמידה מודדים ב-`--learned`, גם על
`--data nlu-data/benchmark/blind` ו-`--data nlu-data/benchmark/massive`, ומשווים לטבלאות ב-[learned-layer.md §6](../nlu/learned-layer.md#6-מה-נמדד).
כמה טוב מובן כישור שמישהו מוסיף מודדים ב-`ozer bench --added nlu-data/benchmark/added --learned build/learned`.

## 6. ב-CI

| Workflow | מתי | מה |
|---|---|---|
| `ci.yml` | כל PR ודחיפה ל-`main` | תיעוד (קישורים, מפת פרויקט), ליבה, חבילות, מבחן ההבנה והמבחן העיוור (כל אחד מול הבסיס שלו), אנדרואיד (הבדיקות של `app`, `data`, `widgets` ו-`designsystem`, כולל `MigrationTest`), lint של `app`, צילומי מסך, APK כ-artifact, ובניית גרסת השחרור (R8) |
| `release.yml` | תגית `v*`, או Run workflow עם גרסה | בנייה חתומה, `update.json`, `catalog.json`, חבילות, Release |

תוצאות JUnit מוצגות בסיכום העבודה (Job Summary), ודוחות Roborazzi ומבחן ההבנה עולים כ-artifacts.

### בלי PR: אותן בדיקות בסשן

ה-CI לא רץ על ענף בלי PR, וה-PR נפתח רק בסוף ([סדר העבודה](agent-sessions.md#1-סדר-העבודה)). לכן לפני הניסיון בטלפון הסשן
מריץ פעם אחת את כל מה ש-`ci.yml` מריץ, לפי ארבע העבודות שלו. מי שמשנה את `ci.yml` מעדכן גם כאן.

```bash
# תיעוד
python3 tools/docs-check/check_docs.py --changelog-base origin/main
pip install "jsonschema==4.26.0"
for dir in tools/docs-check tools/release tools/github; do python3 -m unittest discover -s "$dir"; done
# ליבה
./gradlew --continue :core:nlu:test :core:skills:test :core:engine:test :core:builtins:test :tools:cli:test ktlintCheck
./gradlew :core:zim:test   # הקורא של ויקיפדיה: עוד לא ב-ci.yml, ולכן רץ רק כאן
# חבילות ומבחני ההבנה
./gradlew :tools:cli:installDist && export PATH="$PWD/tools/cli/build/install/ozer/bin:$PATH"
ozer validate --strict skills/ && ozer test skills/
ozer bench --baseline nlu-data/benchmark/baseline.json
ozer bench --data nlu-data/benchmark/blind
# אנדרואיד
./gradlew --continue :android:app:assembleDebug :android:app:testDebugUnitTest :android:app:verifyRoborazziDebug \
  :android:data:testDebugUnitTest :android:widgets:testDebugUnitTest :android:designsystem:testDebugUnitTest \
  :android:app:lintDebug :android:app:assembleRelease
```

צילום מחדש (`recordRoborazziDebug`) הוא הרצה נפרדת, לפני כן. מה שלא רץ, או לא היה אפשר להריץ, נכתב בהעברה וב-PR.

**הורדות מ-Maven Central:** כשהרבה ריצות מורידות בבת אחת, Maven Central עונה 429 (Too Many Requests). Gradle מנסה שוב
אחרי 429, אבל כברירת מחדל שלוש פעמים בתוך כשלוש שניות, ואז העבודה נכשלת. ב-CI הפעולה `.github/actions/setup-build`
מגדירה שישה ניסיונות, עם המתנה של 5, 10, 20, 40 ו-80 שניות (`org.gradle.internal.repository.max.tentatives`
ו-`initial.backoff`). בנייה מקומית נשארת עם ברירות המחדל של Gradle.

**המטמון של Gradle:** הספריות שהורדו נשמרות במטמון של GitHub Actions, מ-`main` בלבד. PR ותגיות רק קוראים ממנו.
לעבודות של הליבה והחבילות יש מטמון אחד, של `setup-gradle`: המפתח שלו הוא גיבוב של קובצי הבנייה, אותו מפתח לכל
העבודות, והעבודה שמסיימת ראשונה ב-`main` שומרת אותו. לכן לעבודת האנדרואיד יש מטמון משלה (`actions/cache`, מפתח
`gradle-android-...`), עם קובצי האנדרואיד של Robolectric (`~/.m2/repository/org/robolectric`) ובלי מטמון התוצרים של
Gradle, כדי שהבדיקות ירוצו תמיד. העבודה שומרת אותו בסוף ריצה ירוקה ב-`main`, כשקובצי הבנייה השתנו מאז השמירה
הקודמת. כשאין מפתח זהה, נטען המטמון האחרון של האנדרואיד. קודם עבודת האנדרואיד קיבלה מטמון בלי ספריות האנדרואיד,
הורידה את כולן בכל ריצה, ונתקלה ב-429.
