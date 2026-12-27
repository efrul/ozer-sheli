> **הערת מחקר (בדיקה במכשיר, 2026-12-18).** נכתבה בעברית. ליד כל ממצא כתוב איך הוא ידוע: **נבדק** (הורץ בטלפון
> וראיתי את התוצאה), **סריקה** (מהמניפסט או מ-`dumpsys`, בלי הרצה) או **קוד** (מקוד מפורק של האפליקציה). אלה ממצאים,
> לא החלטות. ההצעות נמצאות ב[חיבור לאפליקציות אחרות](../skills-system/integrations.md), וההחלטות יירשמו ב-`docs/adr/`.

# חיבור לאפליקציות בטלפון: מה אפשר לשלוח ומה אפשר לקבל

הבדיקה נעשתה בטלפון אחד עם אנדרואיד 13 (API 33) ורוט של Magisk, ועוזר שלי היה מוגדר בו כעוזר ברירת המחדל. ממצא שתלוי
ביצרן הטלפון או בגרסה של אפליקציה מסומן כך. שמות של אנשים ומקומות ותוכן של פתקים הושמטו בכוונה. נתוני הסריקה הגולמיים
(רשימת האפליקציות שבטלפון) לא נכנסים למאגר.

## 1. בקצרה

- **הרבה עובד כבר היום בחבילה, בלי רוט:** שליטה ב-Samsung Music כולל ניגון שיר לפי שם, פתק חדש ב-ColorNote, כרטיסייה
  ב-AnkiDroid, תרגום, פתיחת מקור בספריא, חיפוש בפרדס ומאקרו ב-MacroDroid.
- **קריאת מידע לא צריכה רוט ולא הרשאה,** אבל צריכה פעולה מובנית שקוראת ספק תוכן. המניין הקרוב, הלוח העברי ומונה הצעדים
  פתוחים לכל אפליקציה.
- **"מה מתנגן", הקראת התראות ושליטה בנגן לפי שם** צריכים מאזין התראות.
- **פרטים שאפליקציה לא חושפת,** כמו מספר הטלפון של מקום במפות Google, זמינים בטקסט המסך.
- **רוט נחוץ רק למעט דברים:** קריאת ColorNote, מתגי הגדרות כמו Wi-Fi ונתונים סלולריים, ורכיבים סגורים.

## 2. שיטה

| שלב | מה נעשה |
|---|---|
| סריקת מניפסטים | תוכנית Java קטנה רצה בטלפון דרך `app_process` בהרשאות shell. היא קראה מ-`PackageManager` את הרכיבים, המסננים, ההרשאות, הספקים וקיצורי הדרך של 257 אפליקציות, וסיווגה כל רכיב: פתוח, דורש הרשאה, או סגור (רק ברוט) |
| נתוני מערכת | `dumpsys role`, `shortcut`, `media_session`, `alarm` ו-`package`, ‏`appops get`, ו-`settings get` לרשימות של מאזיני ההתראות ושירותי הנגישות |
| קוד | פירוק ב-jadx של ColorNote, שעון Google, AnkiDroid, מניינים קרובים, לוח שנה עברי, ספק הצעדים ו-Nova: נתיבי ה-`UriMatcher`, העמודות, ובדיקות ההרשאה שבקוד |
| הרצה | `am start` ו-`am broadcast` כמו שחבילה תשלח, `content query` כ-shell וכ-root, ותוכנית `MediaSession` קטנה ([§12](#12-איך-חוזרים-על-הבדיקות)). אחרי כל פעולה: צילום מסך ו-`uiautomator dump` |
| הגדרות | קריאה בלבד: `settings get`, `dumpsys` והעזרה של פקודות `cmd`. לא שונתה אף הגדרה |

## 3. הדרכים להגיע לאפליקציה

יש תשע דרכים להפעיל אפליקציה אחרת או לקבל ממנה מידע, והעוזר משתמש היום רק בראשונה. המספרים הם מהסריקה של הטלפון
הנבדק.

| דרך | מה היא נותנת | בטלפון הנבדק |
|---|---|---|
| Intent מחבילה (`run.intent`) | פתיחת מסך או שליחת שידור, עם action, חבילה, כתובת ו-extras פשוטים | 1,245 נקודות כניסה |
| פנייה לרכיב בשמו | מחלקה מיוצאת שאין לה מסנן מתאים, כולל היעדים של קיצורי דרך | 517 נקודות כניסה, ו-41 מתוך 99 קיצורי דרך |
| extras מורכבים | `KeyEvent` לנגן מסוים, `Bundle` לתוספים של Tasker ו-Locale. אי אפשר לכתוב אותם בפורמט החבילה | נגני מוזיקה, MacroDroid |
| חיבור לשירות (bind) | ממשק עשיר: ספריית מדיה (`MediaBrowserService`), AIDL | 300 שירותים |
| ספק תוכן | שורות נתונים שחוזרות לעוזר | 137 ספקים פתוחים |
| מאזין התראות | כל ההתראות, תשובה מתוך התראה, וכל ה-`MediaSession` הפעילים | כל האפליקציות |
| טקסט המסך | `AssistStructure` של החלון הפתוח, ברגע שמפעילים את העוזר | כל האפליקציות |
| גשר דרך MacroDroid | מה ש-MacroDroid יודע: נגישות, התראות, לחיצות במסך | מאקרו לפי שם |
| רוט (`su`) | רכיבים סגורים, שאילתה לכל ספק, קריאת קבצי מסדי נתונים | 739 רכיבים, 206 ספקים, 43 אפליקציות עם מסדי נתונים |

## 4. מוזיקה ומדיה

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| נגינה, השהיה, הבא והקודם ב-Samsung Music | שידור לחבילה `com.sec.android.app.music` עם הפעולה `com.sec.android.app.music.musicservicecommand.play`, ובמקום `play` גם `pause`, `togglepause`, `playnext` או `playprevious`. המקלט, `MediaCommandReceiver`, פתוח בלי הרשאה | ההשמעה התחילה, השיר התחלף, וההשמעה נעצרה | נבדק |
| שיר לפי שם ב-Samsung Music | `android.media.action.MEDIA_PLAY_FROM_SEARCH` עם `query`, ועם `package` | השיר המבוקש התנגן. שם של אלבום מנגן את האלבום, וכשיש התאמה גם לאלבום, האלבום גובר | נבדק |
| שיר לפי שם במוזיקולט | אותו Intent | מוזיקולט מצאה את השיר וטענה אותו, אבל לא התחילה לנגן. ביומן נראה שהיא ביקשה פוקוס שמע וניסתה להציג הודעה שאנדרואיד חסם. ההרשאה `POST_NOTIFICATIONS` שלה לא ניתנה, וזו כנראה הסיבה | נבדק; הסיבה לא נבדקה |
| שיר לפי שם ב-jetAudio | אותו Intent | נפתחה רשימת כל השירים, בלי חיפוש ובלי השמעה. גם ה-`MediaSession` שלה לא מציע אף פעולה | נבדק |
| "עצור", "הבא" | `media.control` הקיים: מקש מדיה דרך `AudioManager` | המקש מגיע לנגן שניגן אחרון, לא בהכרח לנגן שנפתח עכשיו | נבדק, דרך `input keyevent` שעובר באותו מסלול |
| "מה מתנגן?", שליטה בנגן לפי שם | `MediaSessionManager.getActiveSessions`, ואז ה-`MediaController` של הנגן: שם השיר, האמן, האלבום, המצב, ו-`playFromSearch`. לאפליקציה רגילה זה דורש מאזין התראות | תוכנית בהרשאות shell קראה את השיר ואת האמן, ודרכה מוזיקולט טענה שיר לפי חיפוש | נבדק (shell) |
| אמן, אלבום, פלייליסט או תיקייה | `MediaBrowser` מתחבר ל-`MediaBrowserService` של הנגן, `subscribe` נותן את המדפים שלו, כמו שרכב רואה אותם, ו-`playFromMediaId` מנגן. בלי הרשאה ובלי מסך | Fossify Music Player והנגן של AOSP הראו אמנים, אלבומים ופלייליסטים, ו-Fossify גם תיקיות. התור שניגן היה בדיוק התיקייה או האלבום. Fossify (Media3) מתעלם מפקודות, ו-Vinyl מסרב להתחבר, עד שלאפליקציה יש גישה להתראות | נבדק באמולטור, אנדרואיד 9, 2026-12-25 |
| אותו דבר במוזיקולט 6.15 | אותה דרך. המדפים: "תורים", "ספרייה" (ובה אלבומים, אמנים, תיקיות) ו"רשימות השמעה" | אמן, אלבום ותיקייה התנגנו, עם התור הנכון. בשליש השנייה הראשונה אחרי שהוא עולה המדפים ריקים, ואז הוא מודיע שוב לאותו `subscribe`. התיקיות מתחילות מהאחסון של הטלפון, ולכל אחת שורה "נגן: …" שמנגנת את כולה. באלבום לא כתוב של מי הוא | נבדק בטלפון, 2026-12-26 |
| אמן או אלבום ב-Samsung Music 16.2 | הספרייה שלה מסרבת להתחבר. `playFromSearch` ב-`MediaSession` שלה (צריך גישה להתראות), עם `android.intent.extra.focus` ו-`android.intent.extra.album` או `artist` | התנגן תוך פחות משנייה, בלי מסך, עם כל השירים בתור. כשאין שם כזה היא ממשיכה כרגיל ולא אומרת כלום. כשהיא סגורה אין לה `MediaSession`, ואותם extras עובדים ב-`MEDIA_PLAY_FROM_SEARCH`. פלייליסט לא נבדק, כי לא היה כזה | נבדק בטלפון, 2026-12-26 |
| סדר אקראי וחזרה | לאנדרואיד עצמו אין פקודה. `sendCustomAction` עם `android.support.v4.media.session.action.SET_SHUFFLE_MODE` או `SET_REPEAT_MODE`, כמו ש-`MediaControllerCompat` שולח, כשבפעולות של הנגן דלוקים הדגלים `1 << 21` ו-`1 << 18` | ב-Fossify שני הכפתורים נדלקו וכבו. הנגן של AOSP לא מקבל | נבדק באמולטור, 2026-12-25 |
| תיקייה, או כל רשימה של שירים, ב-Samsung Music 16.2 | שידור לחבילה עם הפעולה `com.samsung.musicplus.intent.action.PLAY_CONTENTS`, למקלט הפתוח `MediaCommandReceiver`. ‏extras: ‏`base_uri` (`Uri`: ‏`content://media/external/audio/media`), ‏`list` (`long[]`: המזהים של השירים ב-`MediaStore`) ו-`listPosition` (`int`: מאיזה להתחיל). אותם מזהים ב-`com.sec.android.app.music.intent.action.ENQUEUE` אמורים להוסיף לתור | 433 השירים של תיקייה התנגנו לפי הסדר שנשלח, בלי מסך, בלי הרשאה ובלי רוט | נבדק בטלפון, 2026-12-26; ‏`ENQUEUE` רק נקרא |
| סדר אקראי וחזרה במוזיקולט וב-Samsung Music | מוזיקולט מקבל את שתי ההודעות האלה. ל-Samsung Music יש שני כפתורים משלה, שניהם `com.samsung.android.bt.AVRCP`, וב-extras של כל אחד הערך שהוא יקבע: `shuffle` (0 או 1) או `repeat` (0, ‏1 לשיר, 2 לרשימה) | שליחת הפעולה עם ערך אחר קבעה אותו, גם פעמיים ברצף. המצב כתוב ב-extras של ה-session בשני הנגנים: `com.sec.android.app.music.EXTRA_SHUFFLE` ו-`EXTRA_REPEAT` | נבדק בטלפון, 2026-12-26 |
| הרשימות של Samsung Music ("רצועות מועדפות", "נוספו לאחרונה") | קיצורי הדרך שלה: `LAUNCH_DETAIL_LIST_FROM_APP_SHORTCUT` עם `launchListType` ו-`launchListID`. הפעולה לא מוצהרת במסנן, ולכן צריך פנייה לרכיב. ערכי ה-extras לא ידועים | – | סריקה |
| "ערבב הכל", "המשך השמעה" במוזיקולט | קיצורי דרך ל-`GhostActivity`, שסגורה לאפליקציות אחרות | – | סריקה |
| מעבר תחנה ברדיו FM | `com.android.fmradio` (של היצרן) חושפת את `FmService` כ-`MediaBrowserService` פתוח. מתחברים אליו, מקבלים את ה-`MediaSession` שלו ושולחים "הבא". לא צריך מאזין התראות | – | סריקה |

נקודות כניסה נוספות של Samsung Music (סריקה): `ActivityLauncher` מטפל גם ב-`MEDIA_PLAY_FROM_SEARCH`, בחיפוש של Samsung
ובפתיחת רשימות. `MediaCommandReceiver` מקבל גם `PLAY_FROM_SEARCH` ו-`ENQUEUE`. ‏`CapsuleProvider` (של Bixby) פתוח,
ו-`MusicSearchProvider` דורש הרשאה רגילה. לשלושת הנגנים יש מקלט `MEDIA_BUTTON` פתוח, אבל הוא צריך `KeyEvent` כ-extra,
ואת זה אין בפורמט החבילה.

לשלושת הנגנים יש אותה עדיפות ל-`MEDIA_PLAY_FROM_SEARCH`, ולכן בלי `package` אנדרואיד מציג בורר. כך נשלח היום
`music.play` (`core.music`).

## 5. פתקים, לימוד ותרגום

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| פתק חדש ב-ColorNote | `SEND` עם `text/plain` לחבילה `com.socialnmobile.dictapps.notepad.color.note`: הכותרת ב-`EXTRA_SUBJECT`, התוכן ב-`EXTRA_TEXT` | נפתח העורך, והפתק נשמר מיד, בלי לחיצה נוספת | נבדק |
| קריאת פתקים מ-ColorNote | הספק `content://note.socialnmobile.provider.colornote/notes`, עם הנתיבים `notes/#`, `notes/title/*`, `counts`, `search_suggest_query` ו-`tempnotes`. הקוד מאשר רק את ColorNote עצמה ומי שמחזיק `GLOBAL_SEARCH`, וכל אחד אחר מקבל `null` | כ-shell: אין תשובה. כ-root: 29 עמודות, ובהן `title`, `note`, `folder_id`, `color_index`, `modified_date`, `encrypted`, ועמודות התזכורת (`reminder_*`). מפת העמודות דוחה `count(*)` | נבדק |
| קריאה ישירה של הקובץ | `colornote.db`, עם יומן החזרה (לא WAL). יש בטבלת הפתקים עמודות סנכרון (`dirty`, `revision`, `staged`, `uuid`), ולכן לא כותבים אליה ישירות | הקריאה ברוט עבדה | נבדק |
| פתק נעול | השדה `encrypted`. התוכן מוצפן ולא קריא | – | קוד |
| חיפוש ב-ColorNote | `android.intent.action.SEARCH` עם `query`, למסך `activity.Search` | – | סריקה |
| עורך ריק | `INSERT` עם הסוג `vnd.android.cursor.dir/vnd.socialnmobile.colornote.note`, ל-`activity.NoteEditor` | – | סריקה |
| כרטיסייה חדשה ב-AnkiDroid | `org.openintents.action.CREATE_FLASHCARD` עם `SOURCE_TEXT` ו-`TARGET_TEXT` | נפתח עורך הכרטיסייה עם שני הצדדים. היא נשמרת רק אחרי לחיצה על שמירה | נבדק |
| חזרה ב-AnkiDroid | `VIEW` בלי כתובת, לחבילה `com.ichi2.anki` | נפתח מסך החזרה | נבדק |
| "כמה כרטיסים לחזרה היום?" | הספק `content://com.ichi2.anki.flashcards`. הקוד בודק את ההרשאה `com.ichi2.anki.permission.READ_WRITE_DATABASE`, שהעוזר צריך לבקש מהמשתמש | – | קוד |
| נקודות כניסה נוספות ב-AnkiDroid | `PROCESS_TEXT`, ‏`SEND` עם `text/plain` לעורך המהיר, ו-`anki://x-callback-url/browser` | – | סריקה |
| תרגום | `PROCESS_TEXT` עם `EXTRA_PROCESS_TEXT` ו-`EXTRA_PROCESS_TEXT_READONLY`, לחבילה `com.google.android.apps.translate` | נפתח חלון התרגום הצף (`TapToTranslateActivity`) | נבדק |
| תרגום לשפה מסוימת | `VIEW https://translate.google.com/m/translate?sl=…&tl=…&q=…`, לאותה חבילה | נפתח מסך התרגום עם הטקסט ועם שתי השפות (2026-12-20). בלי אינטרנט מתורגמות רק שפות שהורדו | נבדק |
| מקור בספריא | `VIEW https://www.sefaria.org/Berakhot.2a` עם `package org.sefaria.sefaria` | ספריא נפתחה ישר בדף. ב-2026-12-20 גם פרק (`Psalms.20`), פסוק (`Genesis.1.3`) וחיפוש (`search?q=`). שם עברי בקישור עובד רק עם אינטרנט | נבדק |
| חיפוש בפרדס | `VIEW zayit://search?q=…` | נפתחו תוצאות החיפוש. "בראשית כג" בחיפוש מוצא אזכורים של הפרק, ולא פותח אותו | נבדק |
| ספר ושורה בפרדס | `VIEW zayit://book/<ספר>/line/<שורה>`, לפי המספרים של הספרייה | נפתח המקום המדויק. המספרים תלויים בגרסת הספרייה, ולכן חבילה לא יכולה להכיל אותם | נבדק |
| מקור לפי שם בפרדס | `io.github.efrul.pardes.action.OPEN_REF` עם `zayit://ref/Genesis.23`, `Genesis.23.2` או `Shabbat.31b`, מפרדס 0.10.5 | נפתחו הפרק, הפסוק והעמוד, בלשונית חדשה (באמולטור, 2026-12-23). גרסה קודמת לא מכירה את הפעולה, והשליחה נכשלת במקום להיפתח על כלום | נבדק |
| לשונית חדשה בפרדס | קיצור הדרך `NEW_TAB`, שצריך פנייה לרכיב | – | סריקה |

## 6. זמנים, לוח עברי ותפילה

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| "מתי המניין הקרוב?" | הספק של "מניינים קרובים" (`com.meir.minyanimkrovim`): ‏`content://com.meir.minyanimkrovim.query/next?prayer=…&count=…&profile=…`. ‏`count` בין 1 ל-20, ברירת המחדל 3. העמודות: `shul`, `nusach`, `prayer`, `prayer_label`, `minutes`, `time`, `note`, `day` (היום או מחר), `profile`, `profile_label`, `area`. הנתיב `/profiles` מחזיר `slot`, `label` ו-`active`. פתוח בלי הרשאה | שלוש שורות של המניינים הבאים, ושני פרופילים | נבדק (shell) |
| "תפתח את המניין הקרוב" | `com.meir.minyanimkrovim.action.NEXT_MINYAN` ל-`.MainActivity`. הפעולה לא מוצהרת במסנן, ולכן צריך פנייה לרכיב | נפתח המסך של בית הכנסת עם מנייני היום | נבדק |
| "מה יש לי בלוח העברי?" | הספק של "לוח שנה עברי" (`com.sec.jewishcalendar`): ‏`content://com.sec.jewishcalendar.events.provider.Events/events` ו-`events/#`. הטבלה `events_details`: ‏`_id`, `eventDescription`, `fromDateAndTime`, `toDateAndTime`, `_recurrence`, `_reminder`. פתוח לקריאה ולכתיבה בלי הרשאה | ספירת האירועים עבדה | נבדק (shell) |
| "מתי השעון המעורר הבא?" | `AlarmManager.getNextAlarmClock()`: ‏API ציבורי, בלי הרשאה. הספק של שעון Google זורק "No external queries", ורק `call("get_bedtime_info")` מותר בו, ורק ל-Digital Wellbeing | השעון הבא נראה ב-`dumpsys alarm` | קוד וסריקה |
| "תתחיל סטופר" | קיצור הדרך `com.android.deskclock.action.START_STOPWATCH` ל-`com.android.deskclock.HandleShortcuts`, שסגורה | בלי רוט: `SecurityException`. ברוט הסטופר התחיל, ו-`PAUSE_STOPWATCH` עצר אותו | נבדק |
| שעון מעורר וטיימר | `alarm.set` ו-`timer.set` הקיימים, עם `SET_ALARM` ו-`SET_TIMER` | – | סריקה |

אפליקציות של זמנים וסידורים שנבדקו (זמני תפילה הלכתיים, סידור כלילת יופי, תפילון) רק נפתחות. זה מספיק, כי העוזר מחשב
זמנים בעצמו (`zmanim.get`).

## 7. ניווט, מקומות ותחבורה

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| טלפון, כתובת ושעות של מקום | `geo:0,0?q=<שם המקום>` עם `package com.google.android.apps.maps`, לחיצה על התוצאה, וקריאת הטקסט של כרטיס המקום | הכרטיס הראה כתובת, מספר טלפון, שעות פתיחה ודירוג, והטקסט נקרא ב-`uiautomator`. זה עבד גם בלי אינטרנט, מהמפות שהורדו (עם "מידע מוגבל"). למפות Google אין ספק או API שנותן את המידע הזה לאפליקציה אחרת | נבדק |
| "נווט הביתה" במפות Google | הקיצורים "בית" ו"עבודה": `.LauncherShortcutActivity` עם `extra_destination_home_key` או `extra_destination_work_key` | סגורים לאפליקציות אחרות (רק ברוט) | סריקה |
| "נווט ל-X" בלי `package` | ל-`geo:` היו חמישה מטפלים: מפות Google, Organic Maps, מובידוס, OsmAnd ו-GPSTest. בלי `package` אנדרואיד מציג בורר | – | סריקה |
| קו אוטובוס במובידוס | `VIEW moovidos://line/<מספר קו>` | נפתח חיפוש עם הקווים המתאימים | נבדק |
| שאלות תחבורה למובידוס | מובידוס חושפת ממשק שאילתות, `ari.moovidos.com.action.QUERY`, שמחזיר JSON | – | סריקה |
| ניווט, סמנים ונקודות שמורות ב-OsmAnd | שירותי ה-AIDL ‏`OsmandAidlService` ו-`OsmandAidlServiceV2` מיוצאים בלי הרשאה. OsmAnd עצמה מבקשת לאשר כל אפליקציה ב"אפליקציות מחוברות" ([Intents §4](../skills-system/android-intents.md#4-קטלוג-קישורים-חבילות-הליבה)) | – | סריקה |
| זמן ומרחק במפות Google | `https://maps.google.com/maps?daddr=…&dirflg=d`, ועם `saddr=` ממקום אחר | נפתחו הזמן והמרחק, גם בלי אינטרנט (2026-12-20): "לא מקוון, אין נתוני תנועה". הקישור המתועד (`maps/dir/?api=1`) אמר "לא ניתן להתחבר" | נבדק |
| ניווט ב-Organic Maps | `geo:` או `NAVIGATE`, לחבילה `app.organicmaps`. הכלי `navigate.organic` ב-`core.navigation` כבר משתמש בזה | – | סריקה |

כשאין Waze, הכלי `navigate.home` לא זמין, כי הוא דורש Waze. הכלי `navigate.to` עובר ל-`navigate.maps` ול-`navigate.geo`.

## 8. אוטומציה ומכשיר

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| "תפעיל את המאקרו X" | `VIEW macrodroid://googleassistactions?macro=<שם>` | עם שם שלא קיים, MacroDroid קיבלה את הבקשה ונסגרה בלי הודעה. מאקרו אמיתי לא הורץ | נבדק חלקית |
| הפעלה וכיבוי של MacroDroid, משתנים | השידורים `com.arlosoft.macrodroid.ENABLE` ו-`DISABLE` (ל-`EnableMacroDroidReceiver`), ‏`com.arlosoft.macrodroid.SET_VARIABLE` (ל-`SetVariableReceiver`) ו-`SHORTCUT_TRIGGER`. כולם פתוחים. שמות ה-extras של `SET_VARIABLE` לא מופיעים במניפסט | – | סריקה |
| MacroDroid כגשר | ל-MacroDroid יש בטלפון גישה להתראות ושני שירותי נגישות. מאקרו יכול לקרוא התראה או טקסט מהמסך ולשלוח אותו ב-Intent לעוזר | – | סריקה |
| ביטול רעשים ושקיפות ב-AirPods | `me.kavishdevar.librepods.SET_ANC_MODE` ל-`NoiseControlShortcutActivity` של LibrePods, עם `mode`: ‏`off`, `anc`, `adaptive` או `transparency` (מקיצורי הדרך שלה). יש גם `librepods://noise-control` | לא הורץ, כי לא היה ידוע אם האוזניות מחוברות | סריקה |
| "כמה צעדים הלכתי היום?" | ספק הצעדים של היצרן: `content://com.agui.providers.pedometer/step`, עם `date` (טקסט, כמו `2026-12-18`) ו-`steps`. ויש גם `/setting` עם `_key` ו-`_value`. פתוח לקריאה ולכתיבה בלי הרשאה, ולכן רק קוראים ממנו | יותר מ-300 ימים, כולל היום | נבדק (shell) |
| "כמה זמן הייתי היום בטלפון?" | `UsageStatsManager`, עם גישה לנתוני שימוש שהמשתמש מאשר פעם אחת. Digital Wellbeing חושפת מסכים כמו `FOCUS_MODE` ו-`APP_USAGE_DASHBOARD` | – | סריקה |
| "תדליק את הטלוויזיה" | לטלפון יש משדר אינפרא-אדום (`consumerir`). אפליקציית השלט (SURE) לא חושפת ממשק, אבל העוזר יכול לשדר בעצמו דרך `ConsumerIrManager` (הרשאה רגילה, `TRANSMIT_IR`). צריך מאגר קודים למכשירים | – | סריקה |
| פעולות של Xposed Edge | `VIEW` ל-`.ui.ActivityPerformAction`, עם extras מספריים `__0` (מזהה הפעולה) ו-`__1`. אין מסנן, ולכן צריך פנייה לרכיב | – | סריקה |
| המשגר Nova | `LAUNCHER_ACTION` עם הערך היחיד הידוע `SET_DEFAULT_LAUNCHER`. ‏`ApiProvider` (‏`integration/*`) בודק מי הקורא | – | קוד |
| זיהוי דיבור בקולמוס (Klomos) | `RecognitionService` ו-`RECOGNIZE_SPEECH`, בעברית ובלי אינטרנט. העוזר כבר יכול לבחור בו כמנוע ([דיבור](../platform/speech.md)) | – | סריקה |

## 9. הגדרות המכשיר: מה משתנה ומה רק נפתח

רק פנס, עוצמת קול ושליטה במדיה משתנים בלי שום אישור. "נא לא להפריע", בהירות, זמן כיבוי המסך וסיבוב אוטומטי משתנים
אחרי אישור חד-פעמי במסך ההגדרות. השאר נפתח לאפליקציה רגילה רק כמסך או כלוח, ועם רוט אפשר לשנות גם אותו. כל פקודות הרוט
בטבלה קיימות בטלפון הנבדק: נבדקה רק העזרה שלהן, ואף אחת מהן לא הורצה.

| הגדרה | בלי רוט | פירוט | עם רוט |
|---|---|---|---|
| פנס | משתנה | `torch.set` הקיים (`CameraManager.setTorchMode`) | – |
| עוצמת קול | משתנה | `volume.set` ו-`volume.adjust` הקיימים | – |
| "נא לא להפריע", מצב שקט | אחרי אישור | גישה ל"נא לא להפריע". העוזר מצהיר על ההרשאה, אבל בטלפון הנבדק הגישה עוד לא אושרה | `cmd notification set_dnd on`, או פעם אחת `cmd notification allow_dnd <package>` |
| בהירות, זמן כיבוי מסך, סיבוב אוטומטי | אחרי אישור | "שינוי הגדרות מערכת" (`WRITE_SETTINGS`). בטלפון הנבדק עוד לא אושר | `settings put system screen_brightness <0-255>` |
| Wi-Fi | רק לוח | `Settings.Panel.ACTION_WIFI`. מאנדרואיד 10, אפליקציה לא מדליקה Wi-Fi בעצמה | `cmd wifi set-wifi-enabled enabled` |
| נתונים סלולריים | רק לוח | לוח האינטרנט (`ACTION_INTERNET_CONNECTIVITY`), שנפתח בבדיקה עם מתג הנתונים | `cmd phone data enable` |
| Bluetooth | רק מסך | מאנדרואיד 13, `BluetoothAdapter.enable()` לא עובד לאפליקציות רגילות | `cmd bluetooth_manager enable` |
| מצב טיסה | רק מסך | מסך ההגדרות | `cmd connectivity airplane-mode enable` |
| מיקום | רק מסך | מסך ההגדרות | `cmd location set-location-enabled true` |
| מצב כהה | רק מסך | מסך התצוגה | `cmd uimode night yes` (וגם `no`, `auto`, `custom_schedule`, `custom_bedtime`) |
| חיסכון בסוללה | רק מסך | מסך הסוללה | `cmd power set-mode 1` (‏`0` מכבה) |
| NFC | רק לוח | `Settings.Panel.ACTION_NFC` | `svc nfc enable` |
| נקודה חמה | רק מסך | מסך הנקודה החמה | לא נמצאה פקודה בגרסה הזו: ל-`cmd wifi` אין `start-softap` |
| מגש ההתראות, הגדרות מהירות | צריך נגישות | `GLOBAL_ACTION_NOTIFICATIONS` בשירות נגישות | `cmd statusbar expand-notifications`, ‏`expand-settings`, ‏`collapse` |
| כל מסך הגדרות אחר | נפתח | `settings.open` מגיע ל-143 מסכים | – |

יש גם דרך ביניים: ההרשאה `WRITE_SECURE_SETTINGS`, שנותנים פעם אחת ב-adb (`pm grant`) או ברוט. איתה אפליקציה כותבת בעצמה
להגדרות המאובטחות (`Settings.Secure` ו-`Settings.Global`), למשל אור לילה, ויכולה גם להפעיל לעצמה גישה להתראות בלי המסך של
"הגדרות מוגבלות". הפקודה `svc` בטלפון הנבדק מכירה רק את `power`, `usb`, `nfc` ו-`system-server`.

## 10. שיחות, הודעות והתראות

| בקשה | איך | מה קרה | איך ידוע |
|---|---|---|---|
| "תשלח הודעה לאמא: …" | `sms.compose` ו-`sms.open` הקיימים פותחים `SENDTO smsto:` | בטלפון הנבדק תפקיד ה-SMS היה אצל אפליקציית גיבוי, ואפליקציית ההודעות הייתה מוסתרת. רק שתי אפליקציות גיבוי טיפלו ב-`smsto:`, ונפתח מסך ריק של אחת מהן | נבדק |
| שליחת SMS בלי לפתוח מסך | `sms.send` המתוכנן (`SmsManager`). ‏`SEND_SMS` ניתנת אוטומטית לבעל תפקיד העוזר, והשליחה לא תלויה באפליקציית ההודעות | – | – |
| "תתקשר לאמא" | `contacts.find` ו-`phone.dial` הקיימים | לעוזר יש `READ_CONTACTS` ו-`CALL_PHONE` | סריקה |
| "מי התקשר?" | `calllog.last` המתוכנן, עם `READ_CALL_LOG` | – | – |
| "תקריא לי את ההתראות", "מה כתב לי X?" | `NotificationListenerService`: האפליקציה, הכותרת והטקסט של כל התראה | – | – |
| "תענה לו: אני בדרך" | הפעולה עם `RemoteInput` שבהתראה, דרך מאזין ההתראות | – | – |
| התראות דרך MacroDroid, עד שיהיה מאזין | מאקרו עם הטריגר "התקבלה התראה" שולח את הטקסט לעוזר | – | – |

העוזר הותקן מקובץ, ו-`appops` הראה אצלו `ACCESS_RESTRICTED_SETTINGS: deny`. לכן לפני שמפעילים לו גישה להתראות, צריך לאשר
"הגדרות מוגבלות" במסך פרטי האפליקציה ([עוזר ברירת מחדל §4.4](../platform/assistant.md#44-הגדרות-מוגבלות-אנדרואיד-13-ו-ecm-באנדרואיד-15)).
ההרשאה `ACCESS_NOTIFICATION_POLICY` מוצהרת, אבל הגישה ל"נא לא להפריע" עצמה לא ניתנה. בטלפון הנבדק לא הייתה WhatsApp,
ולכן כלי WhatsApp לא זמינים בו.

## 11. מה לא נבדק

- ממשק השאילתות של מובידוס. צריך אפליקציה שואלת אמיתית ואישור של המשתמש, ואי אפשר לבדוק אותו מ-adb.
- החלפת מצב ב-LibrePods, כי לא היה ידוע אם האוזניות מחוברות.
- הרצה של מאקרו אמיתי ב-MacroDroid, ושמות ה-extras של `SET_VARIABLE`.
- הרשימות של Samsung Music, ה-AIDL של OsmAnd, והספק של AnkiDroid עם הרשאה.
- שינוי הגדרות ברוט: נקראה רק העזרה של הפקודות.
- מוזיקולט עם הרשאת התראות, כדי לוודא שזו הסיבה שהיא לא מנגנת.
- מפות Google עם אינטרנט. כרטיס מקום מקוון כנראה מראה יותר פרטים.

## 12. איך חוזרים על הבדיקות

הבדיקות רצות מהמחשב עם `adb` ("ניפוי באגים ב-USB" פעיל). הן קוראות בלבד, חוץ מהשורות שמסומנות כפעולה.

```bash
# שידור ו-Intent, כמו ש-run.intent ישלח (פעולה: מנגן)
adb shell am broadcast -a com.sec.android.app.music.musicservicecommand.play -p com.sec.android.app.music
adb shell am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -e query "<שם שיר>" -p com.sec.android.app.music

# ספק תוכן: כ-shell, וכ-root
adb shell content query --uri "content://com.meir.minyanimkrovim.query/next?count=3"
adb shell "su -c 'content query --uri content://note.socialnmobile.provider.colornote/notes --projection _id:modified_date'"

# רכיב סגור, דרך רוט (פעולה: מפעיל סטופר)
adb shell "su -c 'am start -n com.google.android.deskclock/com.android.deskclock.HandleShortcuts -a com.android.deskclock.action.START_STOPWATCH'"

# הטקסט של המסך הפתוח, כמו ש-screen.context יראה אותו
adb shell uiautomator dump /data/local/tmp/ui.xml && adb shell cat /data/local/tmp/ui.xml

# מה פתוח באפליקציה
adb shell dumpsys package <package> | sed -n '/Activity Resolver Table/,/Receiver Resolver Table/p'
adb shell dumpsys shortcut        # קיצורי הדרך של כל האפליקציות, עם ה-Intent שלהם
adb shell dumpsys media_session   # הנגנים הפעילים והפעולות שהם מציעים
```

**קוד בהרשאות shell.** תוכנית Java שמקומפלת מול `android.jar` (‏`javac --release 8`, ואז `d8 --min-api 26`), נדחפת
ל-`/data/local/tmp` ורצה ב-`CLASSPATH=/data/local/tmp/x.dex app_process / <מחלקה>`. כך נקראו ה-`MediaSession` הפעילים.
תחת `app_process` מנהל שירותי המדיה לא מאותחל, ו-`MediaSessionManager` נכשל עם `NullPointerException` עד שמאתחלים אותו:

```java
Looper.prepareMainLooper();
Object thread = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
Context ctx = (Context) thread.getClass().getMethod("getSystemContext").invoke(thread);
// Not initialized under app_process: without this, MediaSessionManager throws a NullPointerException.
Class<?> msm = Class.forName("android.media.MediaServiceManager");
Class.forName("android.media.MediaFrameworkPlatformInitializer")
    .getMethod("setMediaServiceManager", msm)
    .invoke(null, msm.getConstructor().newInstance());
MediaSessionManager sessions = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
List<MediaController> active = sessions.getActiveSessions(null);
```

קבצים שנדחפים ל-`/data/local/tmp` נשארים שם עד שמוחקים אותם.
