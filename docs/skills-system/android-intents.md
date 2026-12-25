# Intents, אפליקציות מותקנות ופרמטרים

> מסמך תכנון. עודכן: 2026-12-18
> קשור: [פורמט החבילה](pack-format.md#53-ביצוע-run) · [מחקר: פלטפורמה](../research/android-platform.md#4-discovering-other-apps-capabilities) · [מחקר: בדיקה במכשיר](../research/app-integrations.md) · [חיבור לאפליקציות אחרות](integrations.md)

## 1. שלושה מקורות לפעולות באפליקציות אחרות

| מקור | איך | דוגמה |
|---|---|---|
| **Intents סטנדרטיים** | פעולות שכל אפליקציה מתאימה מטפלת בהן | `ACTION_SET_ALARM`, `ACTION_DIAL`, `ACTION_SENDTO`, `geo:` |
| **קישורי עומק ידועים** | קטלוג קישורים לאפליקציות נפוצות בישראל, בחבילות | Waze, Moovit, וואטסאפ, טלגרם, Spotify |
| **גילוי אוטומטי** | סריקה של אפליקציות מותקנות ושל יכולות App Actions שלהן | `actions.intent.ORDER_MENU_ITEM` עם פרמטרים |

## 2. אינדקס האפליקציות (`AppIndex`)

נבנה בהפעלת האפליקציה, ומתעדכן ב-`PACKAGE_ADDED`/`REMOVED`/`CHANGED`/`REPLACED`. נדרשת ההרשאה `QUERY_ALL_PACKAGES`
(הרשאה רגילה, ומדיניות Play לא חלה על הפצה עצמאית).

מ-0.4 האינדקס נותן להבנה את השמות של כל האפליקציות שבו, התוויות והכינויים, עם כל בקשה. כך בקשה שכולה שם של אפליקציה
מותקנת ("מחשבון") פותחת אותה, והתקנה של אפליקציה חדשה מוכרת כבר בבקשה הבאה
([stage1-rules.md §2.3](../nlu/stage1-rules.md#23-שם-של-אפליקציה-לבד-app)).

לכל אפליקציה:
- `package`, שם בעברית ובאנגלית (`loadLabel` בשתי השפות), ואייקון (נטען בעצלתיים).
- **כינויים:** רשימה קבועה באפליקציה, ומ-0.4 גם השמות שב-`nlu-data/he/apps.yaml`, שנארז ב-APK (וייז, ווייז, waze).
  תעתיק אוטומטי עברית↔לטינית עוד לא נעשה.
- **יכולות:** לכל Intent בקטלוג, האם האפליקציה מטפלת בו.
- **App Actions** (ניסיוני, 0.3): `shortcuts.xml` נקרא דרך `getResourcesForApplication` ו-`XmlResourceParser`.
  כל `<capability>` הופך לכלי מוצע עם פרמטרים, והמשתמש מאשר אותו לפני שהוא נכנס לשימוש.

**בעמוד של אוטומציה** (0.5) בוחרים גם קיצור דרך קבוע של אפליקציה, משהו שבוחרים בתוכה (`CREATE_SHORTCUT`), או מסך שהיא מייצאת,
בלי חבילה ובלי להכיר את האינטנט ([automation.md §10](../platform/automation.md#10-אפליקציות-מסכים-ואינטנטים-כצעד)).

**לא ניתן:** קיצורי דרך דינמיים ומוצמדים של אפליקציות אחרות (`LauncherApps.getShortcuts` דורש להיות המשגר), ו-AppFunctions
(שמור לתפקידי מערכת). כותבי חבילות יכולים בכל זאת למצוא קיצור דרך ב-`adb shell dumpsys shortcut`, עם ה-Intent שלו. כשהיעד
מיוצא, אפשר לפנות אליו בשמו, אחרי שיהיה שדה `component` ([הצעה](integrations.md#31-שדה-component-ב-runintent)).

## 3. תבנית Intent בחבילה

```yaml
run:
  intent:
    action: android.intent.action.VIEW
    data: "https://waze.com/ul?q={destination.query|url}&navigate=yes"
    package: com.waze
  fallback: [navigate.maps, navigate.geo]
```

**כללי ביצוע:**
1. מצייני המקום מוחלפים בערכים (עם מסננים כמו `|url`).
2. `resolveActivity` בודק שיש מטפל. אם אין, עוברים לכלי הבא ב-`fallback`.
3. אם כמה אפליקציות מטפלות ואין `package`, משתמשים באפליקציה המועדפת מההגדרות ("ניווט: Waze"), ואם אין כזו, מציגים בורר.
4. כל Intent נפתח עם `FLAG_ACTIVITY_NEW_TASK`. אנדרואיד 18 מבטל הענקת URI מרומזת, ולכן מוסיפים `FLAG_GRANT_*` במפורש.
5. `component: <package>/<class>` (מנוע 0.3.0) פונה לרכיב אחד בשמו, גם כשהמסנן שלו לא מצהיר על הפעולה, למשל יעד של קיצור
   דרך ([פורמט החבילה §5.3](pack-format.md#53-ביצוע-run)). עובד רק עם רכיב מיוצא, ובלי מצייני מקום בשם.

## 4. קטלוג קישורים (חבילות הליבה)

| צורך | Intent | הערות |
|---|---|---|
| שעון מעורר | `AlarmClock.ACTION_SET_ALARM` + `EXTRA_HOUR`, `EXTRA_MINUTES`, `EXTRA_MESSAGE`, `EXTRA_DAYS`, `EXTRA_SKIP_UI` | הרשאה `SET_ALARM` |
| טיימר | `ACTION_SET_TIMER` + `EXTRA_LENGTH` (שניות), `EXTRA_SKIP_UI` | |
| הצג שעונים | `ACTION_SHOW_ALARMS` | |
| אירוע ביומן | `ACTION_INSERT` על `Events.CONTENT_URI` (`content://com.android.calendar/events`), סוג `vnd.android.cursor.dir/event`, + `title`, `beginTime` (long, מילי-שניות) | נפתח עורך האירוע, והשמירה בלחיצה שם. בלי הרשאה. הסוג נכתב במפורש, כי אפליקציה רגילה לא תמיד רואה את ספק היומן כדי לפענח אותו |
| חיוג | `ACTION_DIAL tel:` (בלי הרשאה), `ACTION_CALL` (`CALL_PHONE`) | |
| SMS | `ACTION_SENDTO smsto:<num>` + `sms_body` | |
| דוא"ל | `ACTION_SENDTO mailto:` | |
| Waze | `https://waze.com/ul?q=<urlenc>&navigate=yes`, `ll=lat,lon`, `favorite=home\|work` | חבילה `com.waze` |
| Google Maps | `google.navigation:q=<urlenc>&mode=d\|w\|b\|l`, `geo:0,0?q=<urlenc>` | חבילה `com.google.android.apps.maps` |
| Google Maps, מסלול | `https://www.google.com/maps/dir/?api=1&origin=<urlenc>&destination=<urlenc>&travelmode=driving\|walking\|bicycling\|transit&dir_action=navigate` | בלי `origin`: מהמיקום הנוכחי. בלי אינטרנט רק ברכב, באזור שהורד ([Maps URLs](https://developers.google.com/maps/documentation/urls/get-started)) |
| Organic Maps | `VIEW geo:0,0?q=<urlenc>` (חיפוש), `NAVIGATE geo:…`, `om://`, `https://omaps.app/…` | חבילה `app.organicmaps`. לא מטפלת ב-`google.navigation:`. מסלול בקישור צריך קואורדינטות, ולכן יעד בטקסט פותח חיפוש |
| OsmAnd | `VIEW geo:0,0?q=<urlenc>` (חיפוש), `google.navigation:`, `osmand.api://` | חבילות `net.osmand.plus` ו-`net.osmand`. ממשק AIDL עם חיפוש, רק אחרי שמאשרים את האפליקציה ב"אפליקציות מחוברות" של OsmAnd |
| Moovit | `moovit://directions?dest_lat=&dest_lon=&dest_name=&auto_run=true` | צריך קואורדינטות |
| מובידוס | `moovidos://route?to=<urlenc>` (ועוד `from=`, `time=HH:MM`, `date=yyyyMMdd`, `arrive_by=1`), `moovidos://stop/<קוד>`, `moovidos://line/<מספר>`, `moovidos://search?q=<urlenc>`; `geo:0,0?q=<urlenc>` לתחנות ליד מקום | חבילה `ari.moovidos.com`. מקום כטקסט בעברית, בלי קואורדינטות ובלי אינטרנט. החבילה `app.moovidos`. תשובות (זמני יציאה, תחנות, מסלול) דרך ממשק השאילתות שלה ו-`transit.*` ([builtins](builtins.md#תחבורה-ציבורית-פלטפורמה)) |
| וואטסאפ | `https://wa.me/<intl>?text=<urlenc>` (מספר בינלאומי בלי `+` ובלי 0) | `wa.me/?text=` לבחירת איש קשר |
| טלגרם | `tg://resolve?domain=<user>`, `https://t.me/<user>?text=` | |
| נגינה | `MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` + `EXTRA_MEDIA_FOCUS` + `SearchManager.QUERY` | אמינות לא אחידה: Samsung Music מנגנת, מוזיקולט טוענת ולא מנגנת, jetAudio רק פותחת רשימה ([מחקר §4](../research/app-integrations.md#4-מוזיקה-ומדיה)) |
| חיפוש ברשת | `ACTION_WEB_SEARCH` + `SearchManager.QUERY` | |
| מצלמה | `INTENT_ACTION_STILL_IMAGE_CAMERA`, `INTENT_ACTION_VIDEO_CAMERA` | `ACTION_IMAGE_CAPTURE` מחזיר תמונה למי שקרא לו, ולא מתאים לעוזר |
| סלפי | `INTENT_ACTION_STILL_IMAGE_CAMERA` + `android.intent.extras.CAMERA_FACING` (int 1), `android.intent.extras.LENS_FACING_FRONT` (int 1), `android.intent.extra.USE_FRONT_CAMERA` (bool), `com.google.assistant.extra.USE_FRONT_CAMERA` (bool) | לא רשמי: כל אפליקציית מצלמה מכירה חלק מהם, או אף אחד |
| הקלטת קול | `MediaStore.Audio.Media.RECORD_SOUND_ACTION` (`android.provider.MediaStore.RECORD_SOUND`) | לא כל אפליקציית הקלטה מקבלת אותו. בתמונת AOSP של אנדרואיד 9 אין לו מטפל |
| הגדרות | `Settings.Panel.ACTION_WIFI`, `ACTION_INTERNET_CONNECTIVITY`, `ACTION_NFC`, `ACTION_VOLUME`, `ACTION_BLUETOOTH_SETTINGS`… | |

## 5. פרמטרים מורכבים

- **איש קשר → מספר:** `contacts.find` מחזיר `phone`, `phoneDigits`, ו-`intl` (972541234567) לוואטסאפ.
- **מקום → קואורדינטות:** "הבית" ו"העבודה" שמורים בהגדרות. כתובת חופשית עוברת כטקסט (`q=`). המרת כתובת לקואורדינטות
  אופליין אינה בהיקף; Moovit מקבל רק מקומות שמורים.
- **זמן:** `time` עובר כשעה ודקות, ו-`datetime` כמילי-שניות מתחילת עידן יוניקס.

## 6. אפליקציות שנבדקו במכשיר

Intents שאפשר לכתוב בחבילה כבר היום. הם נבדקו ב-2026-12-18 וב-2026-12-20 בטלפון אחד, והפירוט, כולל מה שעוד לא עובד, נמצא
ב[מחקר](../research/app-integrations.md). קישור שלא מתועד אצל האפליקציה עלול להשתנות בעדכון שלה, ולכן כלי שמשתמש בו צריך
`fallback`.

| אפליקציה | פעולה | Intent | בבדיקה |
|---|---|---|---|
| Samsung Music | נגינה, השהיה, הבא, הקודם | שידור (`target: broadcast`) `com.sec.android.app.music.musicservicecommand.play`, ובמקום `play` גם `pause`, `togglepause`, `playnext`, `playprevious`; חבילה `com.sec.android.app.music` | עבד |
| Samsung Music | שיר לפי שם | `MEDIA_PLAY_FROM_SEARCH` + `query`; חבילה `com.sec.android.app.music` | עבד. שם של אלבום מנגן את האלבום |
| ColorNote | פתק חדש | `SEND`, סוג `text/plain`, ‏`android.intent.extra.SUBJECT` (כותרת) ו-`android.intent.extra.TEXT`; חבילה `com.socialnmobile.dictapps.notepad.color.note` | עבד. הפתק נשמר מיד, ולכן `confirm` לפי הצורך |
| AnkiDroid | כרטיסייה חדשה | `org.openintents.action.CREATE_FLASHCARD` + `SOURCE_TEXT`, `TARGET_TEXT`; חבילה `com.ichi2.anki` | עבד. נשמרת רק בלחיצה על שמירה |
| AnkiDroid | חזרה | `VIEW` בלי כתובת; חבילה `com.ichi2.anki` | עבד |
| Google Translate | תרגום טקסט | `PROCESS_TEXT`, סוג `text/plain`, ‏`android.intent.extra.PROCESS_TEXT` ו-`android.intent.extra.PROCESS_TEXT_READONLY` (`bool`); חבילה `com.google.android.apps.translate` | עבד: חלון תרגום צף |
| Google Translate | תרגום לשפה מסוימת | `VIEW https://translate.google.com/m/translate?sl={from}&tl={to}&q={text\|url}` (`auto`, `en`, `iw`); אותה חבילה | עבד. לא מתועד אצל Google |
| ספריא | פתיחת מקור | `VIEW https://www.sefaria.org/{ref}` (למשל `Berakhot.2a`, `Psalms.20`, `Genesis.1.3`); חבילה `org.sefaria.sefaria` | עבד. שם עברי עובד רק עם אינטרנט |
| ספריא | חיפוש | `VIEW https://www.sefaria.org/search?q={query\|url}`; אותה חבילה | עבד |
| פרדס | חיפוש | `VIEW zayit://search?q={query\|url}`; חבילה `io.github.efrul.pardes` | עבד |
| פרדס | פתיחת מקור | `io.github.efrul.pardes.action.OPEN_REF` + `zayit://ref/{ref}` (למשל `Genesis.23`, `Shabbat.31b`); אותה חבילה | עבד, מגרסה 0.10.5 |
| פרדס | פתיחת כל ספר | אותה פעולה + `zayit://ref/{source\|url}` עם המילים בעברית ("רמב״ם הלכות שבת פרק ב"); אותה חבילה | עבד, מגרסה 0.10.5 |
| מובידוס | קו | `VIEW moovidos://line/{line}` | עבד |
| מפות Google | מקום | `VIEW geo:0,0?q={place\|url}`; חבילה `com.google.android.apps.maps` | עבד. הטלפון והשעות של המקום זמינים רק בטקסט המסך |
| מפות Google | זמן ומרחק | `VIEW https://maps.google.com/maps?saddr={from\|url}&daddr={to\|url}&dirflg=d` (בלי `saddr`: מהמיקום הנוכחי); אותה חבילה | עבד, גם בלי אינטרנט כשהאזור הורד. הקישור המתועד (`maps/dir/?api=1`) לא נפתח בלי אינטרנט |
| מפות Google | ניווט בלי כבישי אגרה | `VIEW google.navigation:q={place\|url}&avoid=t`; אותה חבילה | עבד, גם בלי אינטרנט |
| Organic Maps | נקודה עם שם | `VIEW geo:0,0?q={lat},{lon}({name})`; חבילה `app.organicmaps` | עבד, בלי אינטרנט |
| OsmAnd | הקלטת מסלול | `VIEW osmand.api://start_gpx_rec`, ‏`stop_gpx_rec` | בלי התוסף "הקלטת מסלול" הבקשה נבלעת, בלי הודעה |
| אנשי קשר | כרטיס חדש | `INSERT`, סוג `vnd.android.cursor.dir/contact`, ‏`name`, ‏`phone` | עבד (Google Contacts). נשמר רק בלחיצה על שמירה |
| MacroDroid | הרצת מאקרו | `VIEW macrodroid://googleassistactions?macro={name\|url}` | הבקשה התקבלה. מאקרו אמיתי לא הורץ |
| LibrePods | ביטול רעשים | `me.kavishdevar.librepods.SET_ANC_MODE` + `mode`: `off`, `anc`, `adaptive`, `transparency`; חבילה `me.kavishdevar.librepods` | לא הורץ |
