# android:app

האפליקציה עצמה: המסכים, חלון העוזר (VIS), הדיבור, ה-builtins של הפלטפורמה, התזכורות, ייבוא חבילות כישורים, והעדכונים.
מדבר עם הליבה רק דרך `AssistantEngine` (מתוך `:core:engine`). רקע: [ארכיטקטורה](../../docs/architecture.md),
[העוזר במערכת](../../docs/platform/assistant.md), [מסכים](../../docs/design/screens.md),
[עדכונים](../../docs/platform/updates.md).

## מבנה

| חבילה | מה יש בה |
|---|---|
| `AppGraph`, `OzerApp` | DI ידני (ADR-0008): מסד הנתונים, ההגדרות, הדיבור, החבילות, העדכונים. `createEngine()` הוא המקום היחיד שיוצר מנוע |
| `MainActivity` | edge-to-edge, חזרה חזויה, עברית ו-RTL; קישורים מהווידג'טים, מההתראות ומהאריח; חבילות ב"פתיחה באמצעות" ובשיתוף |
| `ui/` | בית, פתקים, תזכורות, רשימות, מראה, הגדרות, עדכונים, "מה חדש" (`ui/about/Changelog*`, מתוך `CHANGELOG.md`) ורישיונות (`ui/about`, עם הנוסחים ב-`assets/licenses/`). ניווט type-safe ב-`ui/navigation` |
| `assist/` | `AssistantService` (VIS), `AssistantSessionService` ו-`AssistantSession` (חלון הסשן), `AssistActivity`, `AssistantController` (זרימה של בקשה אחת), כרטיסי התוצאה, ובניית המנוע (`EngineFactory`, `DeferredAssistantEngine`) |
| `stt/` | `SpeechInput` (‏`SpeechRecognizer`), `RecognitionProxyService`, שגיאות דיבור ([speech.md](../../docs/platform/speech.md)) |
| `executors/` | ה-builtins של הפלטפורמה. `platformBuiltins(graph)` מחזיר את כולם |
| `platform/` | `AndroidIntentLauncher`, `CapabilityChecker`, אינדקס אפליקציות, אנשי קשר, תאריכים עבריים, מסכי הגדרות המערכת, `DeviceSignals` (מטען, אוזניות, שעון מעורר ותזכורת קרובה, להצעות החכמות) |
| `reminders/` | `AlarmManager`, התראות, ותזמון מחדש אחרי אתחול או שינוי שעה |
| `packs/` | ייבוא חבילות, אימות חתימת Ed25519, ואחסון החבילות המיובאות עם הגרסה הקודמת של כל אחת |
| `updates/` | בודק העדכונים: `update.json` ו-`catalog.json`, הורדה ואימות, `PackageInstaller`, התראות ו-`WorkManager` |
| `surfaces/` | האריחים בהגדרות המהירות, והבחירה של קיצור דרך לעוזר באפליקציה אחרת (`AssistantShortcutActivity`) |

## חיבור המנוע

כל המסכים, חלון העוזר והווידג'טים מקבלים את המנוע מ-`AppGraph.engine`. `AppGraph.createEngine()` הוא המקום היחיד שבונה
אותו, בעזרת `EngineFactory`:

- החבילות שב-`assets/packs/` והחבילות המיובאות מ-`PackStore` (חתומה במפתח הפרויקט נטענת כרשמית), עץ הקטגוריות,
  והלקסיקון מ-`assets/nlu/he/`. חבילה מיובאת עם מזהה של חבילה מובנית היא העדכון שלה, ונטענת רק אחת מהשתיים: הגרסה
  הגבוהה, ובגרסה זהה המיובאת (`copyInUse`, כמו במסך העדכונים).
- מזהה הכללים (`RuleRecognizer`, שלב 1). תבנית שלא מתקמפלת או חבילה שלא נקראת נשארות בחוץ ונרשמות ביומן (`OzerEngine`),
  והעוזר ממשיך לעבוד בלעדיהן.
- ה-builtins הטהורים מ-`:core:builtins` (מחשבון, לוח עברי, וזמנים לפי העיר שבהגדרות) יחד עם `platformBuiltins(this)`,
  ו-`AndroidIntentLauncher` ו-`CapabilityChecker` לביצוע intents ולבדיקת אפליקציות והרשאות.

קריאת החבילות והקומפילציה של התבניות לוקחות זמן, ולכן `AppGraph.engine` הוא `DeferredAssistantEngine`: `OzerApp` מתחיל
לבנות את המנוע ברקע כשהאפליקציה עולה, ובקשה שמגיעה לפני שהוא מוכן מחכה לו. אחרי התקנה או הסרה של חבילה
(`PackStore.revision`) המנוע נבנה מחדש, והחבילה פועלת מיד.

המשימה `prepareOzerAssets` קוראת ובודקת בבנייה את `skills/<id>/pack.yaml`, את `skills/categories.yaml` ואת `nlu-data/he/`,
וכותבת אותם כ-JSON אל `assets/packs/` ו-`assets/nlu/he/`, שנקרא מהר יותר בכל הפעלה
([ADR-0022](../../docs/adr/0022-packs-prepared-at-build-time.md)). חבילה שלא נטענת עוצרת את הבנייה, עם שם הקובץ והמקום בו.

המשימה `bundleChangelog` מעתיקה את `CHANGELOG.md` אל `assets/changelog.md`, למסך "מה חדש". אחרי עדכון `WhatsNew` משווה את
השינויים של הגרסה האחרונה לאלה שהיו קודם, וההודעה "התעדכנתי" בלוח הבית אומרת מה נוסף.

## builtins של הפלטפורמה

הקטלוג המלא: [builtins.md](../../docs/skills-system/builtins.md). כל builtin תומך ב-`dryRun` (תצוגה מקדימה בלי לבצע),
וכל מה שמשנה משהו מחזיר `undo`.

| מזהה | פרמטרים | מחזיר | הערות |
|---|---|---|---|
| `notes.create` | `text` (או `title` + `body`), `color`, `pinned` | `id`, `title`, `text` | undo מוחק |
| `notes.append` | `text`, ו-`id` או `note` (כותרת או מילים מתוכו); בלעדיהם הפתק האחרון | `id`, `title`, `text` | ברשימת סימון נוספת שורה. undo מחזיר את מה שהיה |
| `notes.search` | `query` (בלי: כל הפתקים, האחרון קודם) | `count`, `items`, `summary` | |
| `notes.delete` | `id`, או `note` (כותרת או מילים מתוכו) | `id`, `title`, `text` | מעביר פתק אחד לאשפה, ונכשל כשאף פתק לא מתאים. undo מחזיר אותו |
| `screen.read` | – | `text`, `numbers` | המסך שמעליו נפתח העוזר, מ-`onHandleAssist`; רק בזיכרון, עד שהחלון נסגר |
| `reminders.create` | `text`, `when` (ISO-8601, ‏`HH:mm` או מילישניות), `repeat` (`none`, `daily`, `weekdays`, `weekly`, `monthly`) | `id`, `text`, `epochMillis`, `time`, `date` | נכשל לזמן שעבר. undo מוחק גם את ההתראה |
| `reminders.list` | `range` (`today`, `tomorrow`, `week`, `all`) | `count`, `items`, `summary` | |
| `reminders.complete` | `id` או `text` | `id`, `text` | תזכורת חוזרת עוברת למועד הבא |
| `reminders.snooze` | `id` או `text`, ומתי: `minutes` מעכשיו (ברירת מחדל 10), `by` שניות אחרי השעה שלה, `to` או `to_day` | `id`, `text`, `date`, `time` | |
| `lists.add` | `list` (נוצרת אם חסרה), `items` או `item` (רשימה, או טקסט כמו "חלב, ביצים ולחם") | `list`, `listId`, `items`, `count`, `created` | undo מסיר את מה שנוסף |
| `lists.remove` | `list`, `item` או `items` | `list`, `removed`, `count` | |
| `lists.show` | `list` | `list`, `listId`, `count`, `total`, `items`, `done`, `summary` | |
| `lists.create` | `name` (או `list`) | `list`, `listId`, `created` | |
| `lists.clear_done` | `list` | `list`, `count` | |
| `torch.set` | `state` (`on`, `off`, `toggle`) | `state` | נכשל כשהמצלמה בשימוש |
| `volume.set` | `level` (0–100), `stream` (`media`, `ring`, `alarm`, `notification`) | `level` | |
| `volume.adjust` | `direction` (`up`, `down`, `mute`, `unmute`), `steps`, `stream` | `level` | |
| `battery.status` | – | `percent`, `charging`, `summary` | |
| `settings.open` | `panel`: מזהה של `PhoneSetting` (`wifi`, `bluetooth`, `battery`, `accessibility`, `vpn` ועוד כ-35); כל דבר אחר פותח את ההגדרות הראשיות | `panel` | וויפי, NFC, אינטרנט ועוצמה נפתחים כלוח באנדרואיד 10 ומעלה |
| `media.control` | `command` (`play`, `pause`, `toggle`, `next`, `previous`, `stop`) | `command` | |
| `apps.open` | `app` (אובייקט עם `package`, שם חבילה או שם מדובר) | `package`, `label` | |
| `intent.send` | `uri` (אינטנט כטקסט, או קישור), `how` (`screen`, `broadcast`, `service`), `label` | `label`, `text` | לא לחלקים פנימיים של העוזר ([automation.md §10](../../docs/platform/automation.md#10-אפליקציות-מסכים-ואינטנטים-כצעד)) |
| `apps.find` | `query`, `limit` | `count`, `apps`, `best` | |
| `apps.actions` | `app` | `app`, `package`, `capabilities`, `shortcuts`, `text` | ניסיוני: מ-`shortcuts.xml` של האפליקציה |
| `phone.dial` | `number`, `direct` | `number` | `ACTION_DIAL` בלי הרשאה; `direct` עם `CALL_PHONE` מחייג מיד |
| `contacts.find` | `query` (שם, כינוי, "אמא"), `limit` | `found`, `name`, `phone`, `count`, `matches` | `READ_CONTACTS` |

## חבילות כישורים: ייבוא וחתימה

- **ייבוא:** הגדרות ← חבילות כישורים ← ייבוא מקובץ, "פתיחה באמצעות" של קובץ, או שיתוף שלו לאפליקציה. מקבל
  `.ozpack` (zip עם `pack.json` ו-`SIGNATURE`), וגם `pack.json` או `pack.yaml` בודדים, עד 8MB. מה הקובץ, נקבע לפי התוכן
  ולא לפי השם. לפני ההתקנה מוצגים הכלים, ה-builtins, ה-intents, ההרשאות, הכלים שהחבילה דורסת, ומצב החתימה. החבילות
  נשמרות ב-`files/packs/imported/<id>/`, והתקנה מחדש מחליפה את הגרסה הקודמת בבת אחת ושומרת אותה ב-`.previous/<id>/`,
  ל"חזרה לגרסה קודמת".
- **חתימה:** `SIGNATURE` הוא חתימת Ed25519 על הבתים של `pack.json` (64 בתים, או base64). המפתח הציבורי נקרא מ-
  `assets/keys/packs.pub` (PEM, ‏SubjectPublicKeyInfo), שהבעלים יוצר עם `tools/release/make-keys.sh`. אנדרואיד לא מספקת
  Ed25519 לפני API 33, ולכן האימות הוא מימוש של RFC 8032 ב-`packs/Ed25519.kt`, בלי ספרייה חיצונית.
- **בלי המפתח:** החבילות שבתוך ה-APK נטענות כרגיל (הן לא עוברות בדיקת חתימה). ייבוא של חבילה חתומה מציג "אי אפשר לאמת את
  החתימה" ומאפשר התקנה רק באישור מפורש. חתימה שגויה חוסמת התקנה. חבילה בלי חתימה מקבלת אזהרה.

## עדכונים

המפרט: [updates.md](../../docs/platform/updates.md). מה שמומש ממנו, ובמה זה שונה:
[§10](../../docs/platform/updates.md#10-מה-מומש).

| קובץ | מה |
|---|---|
| `UpdateManager` | הבדיקה (`If-None-Match`), ההורדה, האימות וההתקנה של האפליקציה ושל החבילות, והמצב של מסך "עדכונים" |
| `UpdateFeed`, `Versions`, `UpdateSources` | קריאת `ozer-update/1` ו-`ozer-catalog/1`, ‏SemVer וטווחי `engine`, כתובות הערוצים |
| `AppUpdates`, `PackUpdates` | הכללים: מי המתקין (Obtainium, חנות), עדכון שקט, בדיקת ה-APK, אילו חבילות מוצעות ומה דורש סקירה |
| `Http`, `Downloader`, `UpdateStore` | `HttpURLConnection` עם `User-Agent` בלבד, הורדה עם בדיקת גודל ו-sha256, ומצב שמור ב-`noBackupFilesDir/updates/` |
| `AndroidUpdates`, `InstallStatusReceiver` | `PackageManager`, ‏`PackageInstaller` ותוצאות ההתקנה, ומצב הרשת |
| `AndroidUpdateNotifier`, `UpdateWork` | ערוץ ההתראות "עדכונים", והבדיקה היומית וההורדה שמחכה ל-Wi-Fi ב-`WorkManager` |

כל מה שנוגע באנדרואיד מאחורי ממשק, ולכן `UpdateManager` נבדק ב-JVM עם זיופים
(`src/test/.../updates/UpdateFakes.kt`). מצב "כבוי" לא פונה לרשת ומבטל את העבודה ברקע. ההרשאות: `INTERNET`,
`ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES` ו-`UPDATE_PACKAGES_WITHOUT_USER_ACTION`.

## בנייה, גרסה וחתימה

| מה | איך |
|---|---|
| `versionName` | הקובץ `VERSION`, ועוד `-PversionSuffix` אופציונלי (`alpha.N`, `beta.N`, `rc.N`) |
| `versionCode` | `MAJOR·1,000,000 + MINOR·10,000 + PATCH·100 +` (‏alpha N, beta 30+N, rc 60+N, סופית 99). סיומת לא חוקית עוצרת את הבנייה |
| חתימת `release` | כשכל ארבעת המאפיינים `ozer.signing.storeFile`, `ozer.signing.storePassword`, `ozer.signing.keyAlias`, `ozer.signing.keyPassword` קיימים. בלי אף אחד מהם ה-APK לא חתום; חלק מהם עוצר את הבנייה |
| R8 ב-`release` | מסיר קוד ומשאבים שלא בשימוש ומייעל, בלי לשנות שמות (`-dontobfuscate`, [ADR-0013](../../docs/adr/0013-r8-without-obfuscation.md)). הכללים ב-`proguard-rules.pro`: מחלקה שנוצרת רק לפי שם צריכה שם כלל |
| פרופיל בסיס | `src/main/baseline-prof.txt`: הקוד שאנדרואיד מהדר מראש, בתבניות כלליות. מתי הוא עובד ואיך בודקים שהוא ב-APK: [release.md](../../docs/dev/release.md#פרופיל-הבסיס) |
| פלט | APK אחד בדיוק לכל סוג בנייה (בלי פיצול לפי ABI או צפיפות) |

```bash
./gradlew :android:app:assembleDebug
./gradlew :android:app:assembleRelease -PversionSuffix=alpha.1
```

## בדיקות

```bash
./gradlew :android:app:testDebugUnitTest         # בדיקות יחידה ו-Robolectric
./gradlew :android:app:recordRoborazziDebug      # צילום מחדש של מסכי הייחוס
./gradlew :android:app:verifyRoborazziDebug      # השוואה למסכי הייחוס
```

- בדיקות יחידה: `AssistantController`, המנוע האמיתי מתוך נכסי ה-APK (`EngineFactoryTest`: בקשות מקצה לקצה, חבילה מיובאת,
  ועדכון של חבילה מובנית), `DeferredAssistantEngine`, builtins (Robolectric עם מסד בזיכרון), `AndroidIntentLauncher`,
  תאריכים עבריים, Ed25519 (וקטורי הבדיקה של RFC 8032), קריאת חבילות ואחסונן, ה-Intents של "פתיחה באמצעות" ושיתוף,
  "פעולות מומלצות" בלוח (הקשה מריצה, לחיצה ארוכה מסבירה ומצמידה), והעדכונים: SemVer וטווחים, קריאת `update.json`
  ו-`catalog.json` (הדוגמה שב-updates.md ופלט אמיתי של `make_update_json.py` ב-`src/test/resources/updates/`),
  `UpdateManager` מול שרת מזויף, ועדכוני חבילות. מפתחות לבדיקה נוצרים בזמן הריצה.
- צילומי מסך: Robolectric ו-Roborazzi, בעברית ו-RTL, בגודל טלפון, עם נתונים ושעון קבועים ובלי צבעי טפט. תמונות הייחוס
  נמצאות ב-`src/test/screenshots/` ונכנסות למאגר; הפלט של ההשוואה נשאר תחת `build/` (‏`outputs`, `reports`
  ו-`test-results` של `roborazzi`). יש מסכים לבית (בהיר, כהה, אקספרסיבי, רגוע, ניגודיות גבוהה), לחלון העוזר (פתיחה עם
  הצעות, האזנה, תוצאה, "התכוונתם ל…?"), לפתקים, לרשימות, למסך המראה ולמסך העדכונים (גרסה זמינה, מאגר פרטי, ו-Obtainium
  בכהה). הווידג'טים מצולמים כמו במסך הבית: Glance מרכיב אותם ל-RemoteViews, והם מוצגים בתוך `AppWidgetHostView` על רקע
  בצבעי טפט (`WidgetScreenshotTest`, עם מסד בזיכרון), בכל הסגנונות ובמצב כהה, וגם מסך ההגדרה שלהם. כל מסך וכל ווידג'ט
  מצולם גם בטלפון קטן עם גופן גדול (`*_mini_phone.png`), ושם הבדיקה נכשלת גם כשטקסט נחתך
  ([testing.md §3](../../docs/dev/testing.md#3-צילומי-מסך-roborazzi)).

## חריגות מהמסמכים בגרסה 0.1

- **compileSdk 37.1** (ב-ADR-0002 כתוב 36): הספריות שבקטלוג דורשות אותו. ה-targetSdk נשאר 36.
- **אין `TypeActivity`:** ההקלדה קורית ב-`AssistActivity`, עם המקלדת בתוך החלון שלה.
- **האריח** פותח תמיד את `AssistActivity`, ולא את הסשן דרך ה-VIS.
- **עוד לא קיימים:** `ProcessTextActivity` ("שאל את העוזר" בבחירת טקסט ושיתוף טקסט לעוזר) וההתראה הקבועה עם שורת הקלדה.
- **זמני היום** מחושבים לעיר שנבחרה בהגדרות (ירושלים כשלא נבחרה), או לעיר שנאמרה בבקשה. עוד אין מיקום שמור מה-GPS. כך גם
  בתאריך העברי בלוח ובווידג'ט ובהדלקת הנרות שבהצעות (`AppGraph.zmanimPlace`).
- **העדכונים:** הגרסה הקודמת של חבילה נשמרת ב-`.previous/<id>/` ולא בתיקייה לכל גרסה; אין עדיין מודלים; "הורדה רק
  ב-Wi-Fi" חל רק על ה-APK; שיתוף מקבל קובץ אחד. הפירוט: [updates.md §10](../../docs/platform/updates.md#חריגות-מהתכנון).
- **הצעות חכמות** בלי אירועי יומן, כי לאפליקציה אין הרשאת יומן
  ([מסכים §1](../../docs/design/screens.md#1-לוח-הבית-במקום-צאט)).
- **"למה זה מוצע?" בווידג'ט:** הלחיצה הארוכה שייכת למסך הבית, ולכן בווידג'ט "פעולות מומלצות" ההסבר נקרא ב-TalkBack.
  הקשה שולחת ל-`AssistActivity` רק מזהה (`MODE_RUN`), ו-`runSuggestion` מריץ מה שהדירוג מציע עכשיו
  ([ווידג'טים](../../docs/design/widgets.md#חריגות-מהתכנון)).
