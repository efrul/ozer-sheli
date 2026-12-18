# עוזר ברירת המחדל של אנדרואיד

> מסמך תכנון. עודכן: 2026-12-18
> מקור: [מחקר פלטפורמה](../research/android-platform.md) (עם הפניות לקוד AOSP). יעד: targetSdk 36, minSdk 26.

## 1. איך הופכים לעוזר ברירת המחדל

- התפקיד `ROLE_ASSISTANT` **לא ניתן לבקשה** מתוך האפליקציה (`requestable="false"`). לכן שולחים את המשתמש להגדרות
  (`Settings.ACTION_VOICE_INPUT_SETTINGS`, ואם לא קיים: `ACTION_MANAGE_DEFAULT_APPS_SETTINGS`) ובודקים בחזרה
  עם `RoleManager.isRoleHeld(ROLE_ASSISTANT)`.
- כדי להופיע ברשימה צריך **אחד** מהשניים (אנחנו מממשים את שניהם):
  1. `VoiceInteractionService` (VIS) עם `sessionService`, `recognitionService` ו-`supportsAssist="true"`.
  2. Activity שמטפלת ב-`ACTION_ASSIST` עם `CATEGORY_DEFAULT`. זה המסלול במכשירי זיכרון נמוך, שבהם המסלול הראשון לא זמין.
- `recognitionService` **חובה**. בלעדיו המערכת מאפסת את העוזר. במכשירי אנדרואיד 11 ומטה מנוע הזיהוי של העוזר הוא גם
  מנוע הזיהוי של המערכת, ולכן המימוש שלנו צריך להיות אמיתי (מעביר למנוע שהמשתמש בחר; ראו [speech.md](speech.md)).
- שמות המחלקות ב-XML חייבים להיות מלאים (`io.github.efrul.ozersheli.assist.AssistantSessionService`).

## 2. רכיבים

| רכיב | מחלקה | תפקיד |
|---|---|---|
| שירות העוזר | `assist.AssistantService` (VIS) | נקשר ע"י המערכת בעדיפות חזית; מארח את מנוע האוטומציות; פותח סשן |
| שירות סשן | `assist.AssistantSessionService` | יוצר `AssistantSession` |
| סשן | `assist.AssistantSession` | חלון העוזר המוקטן (Compose), תוכן המסך, צילום מסך |
| מנוע זיהוי | `stt.RecognitionProxyService` | `RecognitionService` שמעביר למנוע שנבחר (Google / Klomos / אחר) |
| Activity עוזר | `assist.AssistActivity` | `ASSIST`, `VOICE_COMMAND`; גיבוי לזיכרון נמוך, מקשי אוזניות, מסך נעול |
| Activity הקלדה | `assist.TypeActivity` | הקלדת בקשה במסך מלא (מקלדת בתוך חלון הסשן לא אמינה). בגרסה 0.1 ההקלדה קורית ב-`AssistActivity`, בלי Activity נפרדת |
| אריח הגדרות מהירות | `surfaces.AssistTileService` | פתיחת העוזר מהאריח |
| קבלת טקסט | `surfaces.ProcessTextActivity` | "שאל את העוזר" בתפריט בחירת טקסט, ושיתוף טקסט לעוזר. עוד לא קיים בגרסה 0.1 |

## 3. מחזור החיים של החלון המוקטן

```mermaid
sequenceDiagram
  participant S as מערכת
  participant V as AssistantService
  participant SS as AssistantSession
  S->>V: onReady()
  Note over S: לחיצה ארוכה / מחווה / אריח
  S->>SS: onCreate → onPrepareShow → onCreateContentView
  S->>SS: onShow(args, flags)
  S-->>SS: onHandleAssist(AssistState) (טקסט המסך, אם מותר)
  S-->>SS: onHandleScreenshot(bitmap?) (אם מותר)
  SS->>SS: האזנה / הקלדה → הבנה → ביצוע → תוצאה
  SS->>S: hide() / finish()
```

- **Compose בתוך הסשן:** הסשן מממש `LifecycleOwner`, `SavedStateRegistryOwner` ו-`ViewModelStoreOwner`,
  ומתקין אותם על ה-decorView. קוד לדוגמה: [מחקר §1.4](../research/android-platform.md#14-compact-overlay-in-compose).
- **מגע:** `onComputeInsets` מחזיר `TOUCHABLE_INSETS_REGION` עם גבולות הכרטיס, כך שנגיעה מחוץ לכרטיס מגיעה לאפליקציה שמתחת.
  חלופה: רקע מעומעם שסוגר את העוזר בנגיעה. הבחירה בין השתיים היא הגדרה.
- **חזרה ובית:** ברירת המחדל של המערכת היא `hide()`. אנחנו שומרים את מצב הבקשה 60 שניות להמשך שיחה.
- **מסך נעול:** `supportsLaunchVoiceAssistFromKeyguard` פותח `AssistActivity` עם `showWhenLocked`. פעולות רגישות
  (הודעות, פתקים פרטיים) דורשות פתיחת נעילה (`KeyguardManager.requestDismissKeyguard`).
- **מכשירים שבהם הסשן לא מוצג** (חלק מהיצרנים): מעבר אוטומטי ל-`startAssistantActivity` במסך מלא.

עיצוב החלון ומצביו: [design/screens.md](../design/screens.md#3-חלון-העוזר-בתנועת-העוזר).

## 4. הרשאות

### 4.1 ניתנות אוטומטית לבעל התפקיד

כשהאפליקציה היא עוזר ברירת המחדל, המערכת מעניקה את ההרשאות האלה (אם הן מוצהרות במניפסט), גם להתקנה ידנית ובלי "הגדרות מוגבלות":
`SEND_SMS`, `READ_SMS`, `RECEIVE_SMS`, `READ_CALL_LOG`, `SYSTEM_ALERT_WINDOW`, `SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE`.
הן נשללות כשהתפקיד עובר לאפליקציה אחרת, ולכן כל שימוש בהן בודק אותן מחדש.
נבדק בקוד של AOSP: ב-`roles.xml` של `PermissionController` התפקיד `ASSISTANT` מעניק את קבוצת ה-SMS ואת `READ_CALL_LOG`, ו-
`Permissions.grant` מוסיף אותן לרשימת ההרשאות המוגבלות שמותרות ומעניק בלי לבדוק ECM. לפני אנדרואיד 10 אין תפקידים, ולכן
שם, וגם כשהאפליקציה לא העוזר, הכרטיס מבקש את ההרשאה (§4.2). `READ_CALL_LOG` משמשת את `calllog.last` ("מי התקשר אליי"), ו-`SEND_SMS` את `sms.send` ("תשלחו SMS לאמא", תמיד אחרי
אישור; בלעדיה ההודעה נפתחת מוכנה באפליקציית ההודעות).

### 4.2 מבוקשות לפי יכולת (רק כשהמשתמש מפעיל את היכולת)

הרשאה רגילה מבוקשת מכרטיס התשובה, בפעם הראשונה שבקשה צריכה אותה (מ-0.3): ה-builtin נכשל עם `permission <ההרשאה>`, ובכרטיס
מופיע כפתור כמו "גישה ליומן". אחרי האישור הבקשה רצה שוב, בלי להגיד אותה מחדש. מחלון העוזר, שלא יכול לבקש הרשאה, הבקשה
עוברת ל-`AssistActivity`, שמבקש ומריץ. הבקשה עוברת בזיכרון של התהליך ולא ב-Intent, כדי שאפליקציה אחרת לא תוכל להריץ דרכו
בקשה. כשהמערכת עונה מיד בלי חלון, כי ההרשאה נדחתה לתמיד, נפתח מסך פרטי האפליקציה בהגדרות, ושם אפשר לאשר.

| הרשאה | בשביל | מתי מבקשים |
|---|---|---|
| `RECORD_AUDIO` | זיהוי דיבור (שירות הזיהוי בודק שההרשאה אצלנו), הקלטה ישירה (מילת הפעלה, מנוע מקומי) | בלחיצה הראשונה על המיקרופון |
| `POST_NOTIFICATIONS` | תזכורות, תוצאות אוטומציות | בתזכורת הראשונה |
| `READ_CONTACTS` | "התקשר לאמא" | בבקשה הראשונה שצריכה איש קשר, מכפתור "גישה לאנשי הקשר" בכרטיס |
| `CALL_PHONE` | התקשרות ישירה (בלי מסך חייגן): שיחה למוקד הקווים של מובידוס (`moovidos.call`) | בשיחה הראשונה, מכפתור "הרשאה לחייג" בכרטיס |
| `READ_CALENDAR` | "מה יש לי מחר ביומן" (`calendar.events`) | בבקשת היומן הראשונה, מכפתור "גישה ליומן" בכרטיס. הוספה ליומן פותחת את אפליקציית היומן, ולכן `WRITE_CALENDAR` לא נדרשת |
| `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION` | "איפה אני" (`location.here`), "תפתחו את המיקום שלי במפה", וזמני היום "לפי המיקום" | בבקשת המיקום הראשונה, מכפתור "גישה למיקום" בכרטיס, או כשבוחרים "לפי המיקום" בעיר לזמני היום, בהגדרות. שתיהן מבוקשות יחד, כמו שאנדרואיד 12 דורש. מי שבוחר "מיקום משוער" מקבל את היישוב לפי מיקום הרשת, ובטלפון בלי ספק מיקום רשת ייתכן שלא יימצא מיקום. רק בזמן הבקשה, לא ברקע |
| `ACCESS_NOTIFICATION_POLICY` | מצב שקט ונא לא להפריע | בבקשה הראשונה, במסך הגישה של המערכת |
| `WRITE_SETTINGS` | בהירות, זמן כיבוי מסך | בבקשה הראשונה, במסך "שינוי הגדרות מערכת" |
| `BLUETOOTH_CONNECT` | טריגרים של בלוטות' | ביצירת אוטומציה כזו |
| `ACCESS_FINE_LOCATION` + `ACCESS_BACKGROUND_LOCATION` | "כשאני מגיע הביתה" | ביצירת אוטומציה כזו |
| `PACKAGE_USAGE_STATS` | טריגר "כשנפתחת אפליקציה" | ביצירת אוטומציה כזו |

### 4.3 תמיד מוצהרות, בלי שאלה

`USE_EXACT_ALARM` (תזכורות מדויקות; עד אנדרואיד 12L, שבו הוא עוד לא קיים, `SCHEDULE_EXACT_ALARM`),
`RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE_*`, `QUERY_ALL_PACKAGES` (אינדקס אפליקציות),
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `INTERNET` (בודק עדכונים בלבד), `ACCESS_NETWORK_STATE` (‏"הורדה רק ב-Wi-Fi"
ותנאי הרשת של `WorkManager`), `REQUEST_INSTALL_PACKAGES` ו-`UPDATE_PACKAGES_WITHOUT_USER_ACTION` (עדכון עצמי,
[updates.md §5](updates.md#5-התקנת-האפליקציה)), `com.android.alarm.permission.SET_ALARM`. ‏`WAKE_LOCK`
ו-`FOREGROUND_SERVICE` מגיעות מהמניפסט של `WorkManager`, שמריץ את הבדיקה היומית.

### 4.4 הגדרות מוגבלות (אנדרואיד 13+, ו-ECM באנדרואיד 15+)

אפליקציה שהותקנה מקובץ לא יכולה להפעיל נגישות או גישה להתראות עד שהמשתמש מאשר "הגדרות מוגבלות" במסך פרטי האפליקציה.
ב-ECM (15+) זה חל גם על SMS, שכבת-על ושימוש באפליקציות. `ROLE_ASSISTANT` עצמו לא מוגבל.
**לכן:** היכולות שדורשות נגישות או מאזין התראות (מדיה של אפליקציות אחרות, טריגר "כשמגיעה הודעה") הן אופציונליות,
עם מדריך צעד-אחר-צעד באפליקציה.

## 5. סדר ההיכרות (Onboarding)

המסכים עצמם: [screens.md §11](../design/screens.md#11-קליטה-onboarding).

1. הסבר קצר: "העוזר עובד בלי אינטרנט. הכל נשמר רק אצלכם."
2. הגדרה כעוזר ברירת מחדל (מעבר להגדרות וחזרה, עם בדיקה).
3. מיקרופון והתראות.
4. אנשי קשר, והחרגה מאופטימיזציית סוללה (לתזכורות ואוטומציות).
5. בחירת סגנון עיצוב.
6. סיום, עם דוגמאות לבקשות.

עוד לא בהיכרות: בחירת מנוע דיבור (בהגדרות), התקנת אפליקציות לא ידועות (מתבקשת בעדכון הראשון), הגדרות מוגבלות
ומקומות שמורים.

כל שלב אפשר לדלג עליו ולחזור אליו מההגדרות. העוזר עובד גם בלי התפקיד, דרך האפליקציה, הווידג'טים והאריח.

## 6. משטחים נוספים

| משטח | מה עושה |
|---|---|
| אריח בהגדרות מהירות | פותח את העוזר (`showSession` דרך ה-VIS). בגרסה 0.1 האריח פותח את `AssistActivity` |
| ווידג'טים | ראו [design/widgets.md](../design/widgets.md) |
| קיצורי דרך (`shortcuts.xml`) | "פתק חדש", "תזכורת", "רשימת קניות", והצמדת אוטומציות למסך הבית. עוד לא קיימים בגרסה 0.1 |
| התראה קבועה (אופציונלית) | שורת "הקלד בקשה" עם `RemoteInput`, כשמנוע האוטומציות רץ |
| `ACTION_PROCESS_TEXT` / `ACTION_SEND` | שליחת טקסט מסומן לעוזר: "שמור כפתק", "הוסף לרשימה", "תזכיר לי על זה" |

## 7. אנדרואיד 17 ומעבר ל-targetSdk 37

- **שמע ברקע:** שינוי עוצמה, מצב צלצול ונגינה נכשלים בשקט מהרקע, אלא אם יש Activity גלוי או שירות חזית עם WIU.
  אוטומציות שמשנות שמע ירוצו בשירות חזית שהופעל מה-VIS. בודקים עם `adb shell cmd audio set-enable-hardening throw`.
- **ווידג'טים:** חריגה ממגבלת זיכרון הביטמפים זורקת חריגה. לכן אין תמונות גדולות בווידג'טים.
- **הפעלת Activity מהרקע:** `MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE` ב-PendingIntents.
- ההחלטה לעבור ל-37 תתקבל אחרי שבדיקות השמע יעברו באמולטור API 37.
