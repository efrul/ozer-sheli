# Intents, אפליקציות מותקנות ופרמטרים

> מסמך תכנון. עודכן: 2026-12-17
> קשור: [פורמט החבילה](pack-format.md#53-ביצוע-run) · [מחקר: פלטפורמה](../research/android-platform.md#4-discovering-other-apps-capabilities)

## 1. שלושה מקורות לפעולות באפליקציות אחרות

| מקור | איך | דוגמה |
|---|---|---|
| **Intents סטנדרטיים** | פעולות שכל אפליקציה מתאימה מטפלת בהן | `ACTION_SET_ALARM`, `ACTION_DIAL`, `ACTION_SENDTO`, `geo:` |
| **קישורי עומק ידועים** | קטלוג קישורים לאפליקציות נפוצות בישראל, בחבילות | Waze, Moovit, וואטסאפ, טלגרם, Spotify |
| **גילוי אוטומטי** | סריקה של אפליקציות מותקנות ושל יכולות App Actions שלהן | `actions.intent.ORDER_MENU_ITEM` עם פרמטרים |

## 2. אינדקס האפליקציות (`AppIndex`)

נבנה בהפעלה הראשונה, ומתעדכן ב-`PACKAGE_ADDED`/`REMOVED`/`CHANGED`. נדרשת ההרשאה `QUERY_ALL_PACKAGES`
(הרשאה רגילה, ומדיניות Play לא חלה על הפצה עצמאית).

לכל אפליקציה:
- `package`, שם בעברית ובאנגלית (`loadLabel` בשתי השפות), ואייקון (נטען בעצלתיים).
- **כינויים:** מ-`nlu-data/he/apps.yaml` (וייז, ווייז, waze), ותעתיק אוטומטי עברית↔לטינית.
- **יכולות:** לכל Intent בקטלוג, האם האפליקציה מטפלת בו.
- **App Actions** (ניסיוני, 0.3): `shortcuts.xml` נקרא דרך `getResourcesForApplication` ו-`XmlResourceParser`.
  כל `<capability>` הופך לכלי מוצע עם פרמטרים, והמשתמש מאשר אותו לפני שהוא נכנס לשימוש.

**לא ניתן:** קיצורי דרך דינמיים ומוצמדים של אפליקציות אחרות (`LauncherApps.getShortcuts` דורש להיות המשגר), ו-AppFunctions
(שמור לתפקידי מערכת).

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
| וואטסאפ | `https://wa.me/<intl>?text=<urlenc>` (מספר בינלאומי בלי `+` ובלי 0) | `wa.me/?text=` לבחירת איש קשר |
| טלגרם | `tg://resolve?domain=<user>`, `https://t.me/<user>?text=` | |
| נגינה | `MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` + `EXTRA_MEDIA_FOCUS` + `SearchManager.QUERY` | אמינות לא אחידה בין אפליקציות |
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
