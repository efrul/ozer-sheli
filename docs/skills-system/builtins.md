# יכולות מובנות (builtins)

> קטלוג. עודכן: 2026-12-18
> קשור: [פורמט החבילה](pack-format.md#53-ביצוע-run) · [Intents](android-intents.md) · [פלטפורמה](../platform/assistant.md)
> ההצעות מ[חיבור לאפליקציות אחרות](integrations.md#3-שינויים-מוצעים-בעוזר) נכנסו ב-0.3: `app.query` ו-`content.query`
> ([אפליקציות אחרות](#אפליקציות-אחרות-פלטפורמה)), `alarm.next`, `media.session` ו-`device.toggle` ([מכשיר](#מכשיר-פלטפורמה)),
> ו-`notifications.*` ([תקשורת](#תקשורת-פלטפורמה)).

Builtin הוא יכולת שהאפליקציה מממשת בקוד, וחבילות מפעילות אותה לפי מזהה. יש שני סוגים:
- **טהורים** (`core/builtins`): בלי Android. נבדקים ב-JVM, ורצים גם ב-`ozer` בשורת הפקודה.
- **פלטפורמה** (`android/app/.../executors`): משתמשים ב-API של Android או במסד הנתונים שלנו.

כל builtin מצהיר על פרמטרים, ערכי החזרה, הרשאות ויכולת undo. החבילה חייבת להצהיר על ההרשאות ב-`permissions`.
העמודה "גרסה" היא גרסת האפליקציה הראשונה שיש בה את ה-builtin, ו-`engine` של חבילה שמפעילה אותו מתחיל בה
([גרסאות](#גרסאות)).

## חישוב, סינון והתאמה (טהורים)

| מזהה | פרמטרים | מחזיר | גרסה |
|---|---|---|---|
| `calc.evaluate` | `expression` (עם מילים: ועוד, פחות, כפול, חלקי, בחזקת, שורש, אחוז) | `value`, `text` | 0.1 |
| `calc.percent` | `percent`, `of` | `value`, `text` | 0.1 |
| `convert.unit` | `value`, `from`, `to` (אורך, משקל, נפח כולל כוס/כף/כפית, טמפרטורה, זמן) | `value`, `text` | 0.1 |
| `calc.gematria` | `text` (מילה או ביטוי בעברית) | `value`, `word`, `text` ("שלום בגימטריה: 376"). אות סופית שווה כמו הרגילה, ותווים שאינם אותיות לא נספרים | 0.3 |
| `text.match` | `query`, `items[]`, `limit` (התאמה עמומה בעברית) | `matches[]` | 0.1 |
| `list.filter` | `items[]`, `where` (ביטוי) | `items[]` | 0.2 |
| `date.diff` | `from`, `to` | `days`, `text` ("עוד 12 ימים") | 0.1 |
| `date.add` | `date`, `duration` | `date` | 0.1 |
| `time.now` | – | `time` ("08:00"), `date`, `datetime`, `weekday` ("רביעי"), `text` ("יום רביעי, 16 בדצמבר") | 0.1 |

## לוח עברי וזמנים (טהורים, KosherJava)

| מזהה | פרמטרים | מחזיר | גרסה |
|---|---|---|---|
| `hebcal.today` | – | `hebrew` ("ו׳ בטבת תשפ״ז"), `text` (עם החג: "כ״ה בכסלו תשפ״ז, חנוכה"; אחרי השקיעה: "ו׳ בטבת תשפ״ז, ומהשקיעה כבר ז׳ בטבת"), `weekday`, `date`, `parsha`, `holiday`, `omer`, `dafYomi`, `evening`, `tonight`, `tonightHoliday` | 0.1 |
| `hebcal.convert` | `date` | `hebrew`, `dafYomi` ("ערכין ל׳") ושאר השדות של `hebcal.today` לתאריך הזה | 0.1 |
| `hebcal.omer` | – | `day` (1–49), `text` ("היום 18 לעומר, שהם שני שבועות וארבעה ימים"), `hebrew` ("י״ח בעומר"), `evening`. מהשקיעה, הספירה של הערב ("הערב סופרים 19 לעומר, …"). נכשל מחוץ לימי הספירה | 0.3 |
| `hebcal.next` | `event` (שבת, ראש חודש, חג לפי מזהה או שם; מ-0.3 גם יום בחודש עברי: `23 shvat`, "כ״ג בשבט"; בלי: החג הקרוב) | `date`, `daysLeft`, `text`, `name`, `hebrew`, `weekday` | 0.1 |
| `zmanim.get` | `which` (`candle_lighting`, `havdalah`, `sunrise`, `sunset`, `tzeit`, `chatzot`; מ-0.3 גם `alot`, `misheyakir`, `sof_shma`, `sof_tefila`, `mincha_gedola`, `mincha_ketana`, `plag`, `tzeit_rt`, `chatzot_layla`, `fast_start`, `fast_end`), `date` (רשות), `city` (רשות) | `time`, `text`, `label`, `name`, `date`, `city`; ב-`sof_shma` וב-`sof_tefila` גם `mga` ו-`gra` | 0.1 |

ברירת המחדל לזמנים: המיקום השמור האחרון, או עיר שנבחרה בהגדרות, ובלי אף אחד מהם ירושלים. זה עובד בלי רשת. ברירת המחדל לחגים היא לוח ארץ ישראל (`setInIsrael`).

## נתונים של העוזר (פלטפורמה, Room)

| מזהה | גרסה |
|---|---|
| `notes.create`, `notes.append`, `notes.search`, `notes.open`, `notes.delete` | 0.1 |
| `reminders.create`, `reminders.list`, `reminders.complete`, `reminders.snooze`, `reminder.notify` | 0.1 |

`reminders.create` מקבל `text` ו-`when` (תאריך ושעה, או `HH:mm` לפעם הבאה של השעה). תזכורת חוזרת: `days` (ימים 1–7,
ראשון = 1, כמו בפרמטר `weekdays`) או `repeat` (`daily`, `weekdays`, `weekly`, `monthly`). עם `days`, כל השבוע היא תזכורת
יומית, ראשון עד חמישי תזכורת של ימי חול, וכל קבוצה אחרת היא תזכורת שבועית לכל יום, שמתחילה ביום הקרוב שלו. `day`
(1–31) מעביר את התזכורת הראשונה ליום הזה בחודש, בשעה של `when`: החודש אם עוד לא עבר, אחרת בחודש הבא, ובחודש קצר יותר
ביום האחרון שלו. עם `repeat: monthly` זו תזכורת חודשית ("ב-10 בכל חודש"), שזוכרת את היום: "ב-31" מגיעה ב-28 בפברואר
וב-31 במרץ. ביטול (`assistant.undo`) מוחק את כולן.

`notes.search` מקבל `query` ומחזיר `count`, `items` ו-`summary` ("מצאתי 2 פתקים: …"; בלי תוצאות, אין `summary`). מ-0.3
אפשר בלי `query`: כל הפתקים, האחרון שנערך קודם, ו-`summary` שסופר אותם ("יש 5 פתקים. האחרונים: …", או "אין עדיין
פתקים."). כשהביטוי כולו לא נמצא, החיפוש מחפש כל מילה שלו שאומרת משהו, בלי ה׳ הידיעה ובלי מילים כמו "של", בכל סדר:
"הקוד של האזעקה" מוצא "קוד אזעקה: 4521".

`notes.delete` (מומש באפליקציה מ-0.3) מקבל `id`, או `note`: הכותרת או מילים מהפתק ("החניה"), ומוחק פתק אחד. הוא מחזיר
`id`, `title` ו-`text` של הפתק שנמחק, וביטול (`assistant.undo`) מחזיר אותו. כשאף פתק לא מתאים, הוא נכשל ולא מוחק פתק
אחר. כלי שמשתמש בו מבקש אישור (`confirm: always`) ומצהיר `requires: { builtins: [notes.delete] }`, כי בגרסאות קודמות
של האפליקציה הוא לא היה.

`reminders.list` מקבל `range`: `today`, `tomorrow`, `week` (ברירת המחדל: היום ושבעת הימים הבאים) או `all`. הוא מחזיר
`count`, `items` ו-`summary` ("יש 2 תזכורות: היום 09:00 לקנות חלב, …"). בלי תזכורות, אין `summary`.

`screen.read` (ניסיוני) מחזיר את הטקסט של המסך שמעליו נפתח העוזר: `text` (השורות לפי הסדר, כל שורה פעם אחת, עד 2,000
תווים) ו-`numbers` (מספרי הטלפון הישראליים שבו, כספרות). אנדרואיד נותן את המסך ב-`onHandleAssist` רק לעוזר ברירת המחדל,
ורק כשההגדרה "שימוש בטקסט מהמסך" מופעלת. הטקסט נשמר בזיכרון בלבד, עד שחלון העוזר נסגר. בלי מסך הוא נכשל
(`no screen content`).

`places.saved` מקבל `place` (`home` או `work`) ומחזיר את הכתובת שנשמרה בהגדרות, בקטע "מקומות": `address` (כמו שנכתבה),
`label` ("הבית"), `to` ("הביתה") ו-`geo` (`geo:0,0?q=…`). בלי כתובת שמורה הוא נכשל (`places.saved: none`). כך "נווט הביתה"
עובד גם בלי Waze (`navigate.saved` ב-`core.navigation`).

`assistant.repeat` מחזיר `text`: מה שהעוזר אמר או שאל אחרון ("חזור על זה"). בחירה בין אפשרויות ("התכוונתם ל…?") לא
נשמרת. בלי תשובה קודמת הוא נכשל.

`reminders.complete` ו-`reminders.snooze` מקבלים `id` או `text` (חלק מהתזכורת). בלי אף אחד מהם הם פועלים על התזכורת
הקרובה. תזכורת חוזרת שמסמנים עוברת לפעם הבאה שלה. דחייה של תזכורת חוזרת מוסיפה תזכורת חד-פעמית בזמן החדש, והחוזרת
נשארת בשעה שלה (אם היא אמורה להגיע לפני הזמן החדש, הפעם הזאת שלה מדולגת). ביטול הדחייה מוחק את החד-פעמית.

| `lists.add`, `lists.remove`, `lists.show`, `lists.create`, `lists.clear_done` | 0.1 |
| `history.last`, `assistant.undo`, `assistant.help` | 0.1 |
| `assistant.repeat` | 0.3 |
| `places.saved` | 0.3 |
| `screen.read` | 0.3 |
| `automations.create`, `automations.enable`, `automations.list` | 0.4 |

## מכשיר (פלטפורמה)

| מזהה | API | מגבלות | גרסה |
|---|---|---|---|
| `torch.set` | `CameraManager.setTorchMode` | נכשל אם המצלמה בשימוש | 0.1 |
| `volume.set` / `volume.adjust` | `AudioManager` | אנדרואיד 17: לא ברקע בלי שירות חזית | 0.1 |
| `ringer.set` | `AudioManager.setRingerMode`: `mode` (`silent`, `vibrate`, `normal`) → `mode`, `text` | שקט, ויציאה משקט, דורשים גישת "נא לא להפריע"; רטט לא | 0.2 |
| `dnd.set` | `NotificationManager.setInterruptionFilter`: `state` (`on`, `off`, `toggle`) → `state`, `text`. "מופעל" הוא הכללים שהמשתמש הגדיר (`PRIORITY`) | דורש גישת "נא לא להפריע" | 0.2 |
| `brightness.set` | `Settings.System`: `level` (0–100, מיקום המחוון) או `direction` (`up`, `down`, `auto`) → `level`, `auto`, `text` | דורש `WRITE_SETTINGS` | 0.2 |
| `settings.open` | `Settings.Panel.*`, `ACTION_*_SETTINGS`; מ-0.3 גם `hotspot` (`android.settings.TETHER_SETTINGS`, שאין לו קבוע ציבורי, ואחריו `ACTION_WIRELESS_SETTINGS`). לוח שהאפליקציה לא מכירה פותח את מסך ההגדרות הראשי | וויפי, NFC ובלוטות' נפתחים כלוח בלבד (מגבלה של אנדרואיד 10+) | 0.1 |
| `battery.status` | `BatteryManager` | – | 0.1 |
| `storage.status` | `StorageStatsManager` | – | 0.1 |
| `apps.open` | `PackageManager.getLaunchIntentForPackage` | – | 0.1 |
| `apps.find` | אינדקס האפליקציות | – | 0.1 |
| `apps.actions` | ניסיוני. `app` → `app`, `package`, `capabilities` (ה-App Actions שהאפליקציה מצהירה בקובץ הקיצורים שלה, כמו שאומרים אותן: "לשלוח הודעה"), `shortcuts` (קיצורי הדרך הקבועים), `text`. מה-meta-data `android.app.shortcuts` של פעילות ההפעלה, דרך המשאבים של האפליקציה ([assistant.md §6.1](../platform/assistant.md#61-מה-אפליקציות-מצהירות-app-actions-ניסיוני-מ-03)). קיצורי דרך דינמיים לא נראים | – | 0.3 |
| `media.control` | `AudioManager.dispatchMediaKeyEvent` | נגינה, עצירה, הבא, הקודם | 0.1 |
| `device.toggle` | רשימה סגורה (`DeviceActions`): `setting` (`wifi`, `internet`, `bluetooth`, `airplane`, `location`, `dark_mode`, `battery_saver`, `nfc`, `night_light`), `on` (`on`/`off`). כשיש `WRITE_SECURE_SETTINGS` נכתבת הגדרה מאובטחת (אור לילה); אחרת רצה פקודת רוט, כשהמשתמש הפעיל "פעולות רוט", וכל הרצה נרשמת; אחרת, וגם להגדרה שלא ברשימה, נפתח הלוח שלה כמו ב-`settings.open` → `setting`, `on`, `via` (`secure`, `root`, `panel`), `label`, `text` ("הפעלתי וויפי.", "פתחתי את ההגדרות של וויפי: …") ([ADR-0017](../adr/0017-root-and-secure-settings.md)) | `WRITE_SECURE_SETTINGS` (רק מהמחשב), או רוט | 0.3 |
| `media.session` | `MediaSessionManager.getActiveSessions` דרך מאזין ההתראות: בלי `command`, מה מתנגן → `playing`, `title`, `artist`, `app`, `package`, `text` ("מתנגן עכשיו ב-Samsung Music: ירושלים של זהב, נעמי שמר.", או "אף נגן לא מנגן עכשיו."). עם `command` (`play`, `pause`, `next`, `previous`, `stop`) ו-`app` (חבילה, או חלק משם האפליקציה), הפקודה מגיעה לנגן הזה, ולא לנגן שניגן אחרון כמו ב-`media.control` → `done`, `app`. בלי גישה להתראות נכשל עם `permission android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`, והכרטיס פותח את המסך שלה | גישה להתראות | 0.3 |
| `screen.context` | `AssistStructure` מהחלון | רק כשהמשתמש אישר "שימוש בטקסט שעל המסך" | 0.3 |
| `stopwatch.start` | הסטופר של העוזר: זמן ההתחלה נשמר בהעדפות, והתראה שקטה עם שעון רץ וכפתור "עצירה" → `started` (false כשהוא כבר רץ), `seconds`, `text`. ביטול עוצר אותו כאילו לא הופעל | ההתראה רק עם `POST_NOTIFICATIONS`; הסטופר עובד גם בלעדיה | 0.3 |
| `stopwatch.stop` | עוצר ואומר כמה זמן רץ → `stopped`, `seconds`, `clock` ("05:12"), `text` ("עצרתי את הסטופר: 5 דקות ו-12 שניות."). ביטול מריץ אותו הלאה מההתחלה הקודמת | – | 0.3 |
| `stopwatch.status` | כמה זמן הסטופר רץ, בלי לעצור → `running`, `seconds`, `clock`, `text` | – | 0.3 |
| `alarm.next` | `AlarmManager.getNextAlarmClock()`: השעון המעורר הבא של כל אפליקציה → `found`, `time` ("06:30"), `date`, `day` ("מחר"), `in` ("7 שעות ו-12 דקות", כשהוא בתוך יממה), `package` ו-`app` (האפליקציה שכיוונה אותו), `text` ("השעון המעורר הבא: מחר ב-06:30, בעוד 7 שעות ו-12 דקות."). כשאין שעון מכוון, `found` שקר ו-`text` "אין שעון מעורר מכוון.", בלי כישלון. אפליקציות השעון סוגרות את הנתונים שלהן, ולכן זו הדרך היחידה ([מחקר §6](../research/app-integrations.md#6-זמנים-לוח-עברי-ותפילה)) | – | 0.3 |
| `location.here` | `LocationManager` (GPS, ובלי מיקום מדויק הרשת), והיישוב מרשימת היישובים שבאפליקציה → `latitude`, `longitude`, `accuracy` (מטרים), `place`, `distanceKm`, `inside`, `lat`, `lon` (מחרוזות, 5 ספרות), `geo` (`geo:lat,lon?q=lat,lon`), `text` ("המיקום: ירושלים.", "המיקום: ליד צור הדסה, בערך 3 ק״מ ממנו."). מיקום אחרון שנמצא, עד 2 דקות, משמש כמו שהוא; אחרת מחכה עד 20 שניות למיקום חדש, ובלעדיו לוקח את האחרון ואומר מלפני כמה זמן הוא | `ACCESS_FINE_LOCATION` (בלעדיה נכשל עם `permission android.permission.ACCESS_FINE_LOCATION`, והכרטיס מבקש אותה); כשהמיקום כבוי נכשל עם `location off` | 0.3 |

**הרשאה חסרה:** builtin שצריך הרשאה רגילה ולא קיבל אותה נכשל עם `permission <ההרשאה>` (למשל
`permission android.permission.READ_CALENDAR`; `contacts.find` אומר `permission READ_CONTACTS`). גם כלי שה-`requires.permissions`
שלו לא מתקיים נכשל כך (`missing permissions: …`). כרטיס התשובה מראה אז, במקום "ניסיון חוזר", כפתור שמבקש את ההרשאה
("גישה ליומן", "גישה לאנשי הקשר"), ואחרי האישור הבקשה רצה שוב ([assistant.md §4.2](../platform/assistant.md#42-מבוקשות-לפי-יכולת-רק-כשהמשתמש-מפעיל-את-היכולת)).

**סטופר משלנו:** לאפליקציות השעון אין דרך שאפליקציה אחרת תפעיל סטופר. ב-DeskClock של AOSP מיוצאים רק שעונים מעוררים
וטיימרים (`SET_ALARM`, `SET_TIMER`, `SHOW_ALARMS`, `SHOW_TIMERS`, `DISMISS_*`, `SNOOZE_ALARM`), והקיצור של שעון Google
(`START_STOPWATCH`) סגור לאפליקציות אחרות ([מחקר האינטגרציות §6](../research/app-integrations.md#6-זמנים-לוח-עברי-ותפילה)).
לכן `stopwatch.*` מודדים בעצמם, מזמן התחלה שנשמר, כך שהסטופר ממשיך לרוץ גם כשהעוזר סגור.

**איפה אני, בלי אינטרנט:** אין אפליקציית מפות שמחזירה כתובת למיקום בלי אינטרנט, ולכן `location.here` אומר את היישוב,
לא את הכתובת. הרשימה היא 1,329 יישובים בישראל וביהודה ושומרון עם שם עברי, מ-[GeoNames](https://www.geonames.org/)
(CC BY 4.0), ונבנית מחדש ב-`tools/places/build_localities.py`. ל-GeoNames יש נקודה לכל יישוב ולא גבול, ולכן "בתוך"
יישוב הוא עד רדיוס שגדל עם האוכלוסייה (קילומטר לכפר, כשבעה לירושלים). רחוק יותר, התשובה היא "ליד" היישוב הקרוב עד
15 ק״מ, ומעבר לזה המרחק ממנו. יישוב שאין לו שם עברי ב-GeoNames חסר ברשימה, ובמקומו נאמר הקרוב. כדי לראות את
המקום עצמו, השבב "לפתוח במפה" (`location.map` ב-`core.navigation`) פותח את הנקודה ב-Organic Maps או באפליקציית
המפות שבטלפון.

גישת "נא לא להפריע" ו"שינוי הגדרות מערכת" הן גישות מיוחדות שהמשתמש מאשר במסך הגדרות, ולא בחלון הרשאה. כשהגישה
חסרה, `ringer.set`, `dnd.set` ו-`brightness.set` פותחים את המסך הזה ונכשלים עם `no access`, וה-`he.fail` של הכלי
מסביר מה לאשר. הבהירות נמדדת כמו המחוון של המערכת (עקומת גאמה מאנדרואיד 9), כך ש"בהירות 50" שם את המחוון באמצע.
ביטול מחזיר את המצב הקודם, כולל בהירות אוטומטית.

## תקשורת (פלטפורמה)

| מזהה | API | הרשאה | גרסה |
|---|---|---|---|
| `contacts.find` | `ContactsContract`, עם התאמה עמומה וכינויים ("אמא"). `query`, `limit` (1–20, ברירת מחדל 5), ומ-0.3 `require`: כשאין התאמה, הכלי נכשל ואומר את ה-`he.fail` שלו | `READ_CONTACTS` | 0.1 |
| `phone.dial` | `number`, `direct` → `ACTION_DIAL` (בלי הרשאה), או `ACTION_CALL` כש-`direct` אמת, או בלי `direct` כשההגדרה "חיוג ישיר" מופעלת; `direct: false` תמיד חייגן (חירום) → `number`, `direct`, `action` ("התקשרתי" או "פתחתי חיוג", ל-`say`) | `CALL_PHONE` לחיוג ישיר: בלעדיה נכשל עם `permission android.permission.CALL_PHONE`, והכרטיס מבקש אותה | 0.1 |
| `sms.send` | `SmsManager.sendMultipartTextMessage`: `number`, `text`, `name` (לתשובה) → `sent`, `opened`, `text` ("שלחתי לאמא: אני בדרך"). מחכה עד 20 שניות לאישור שההודעה יצאה. בלי ההרשאה, או כשהשליחה נכשלת, פותח את ההודעה מוכנה באפליקציית ההודעות (`SENDTO smsto:`). בקטלוג `confirm: always` | `SEND_SMS` (תפקיד העוזר מעניק אותה מאנדרואיד 10, לפי `roles.xml` ב-AOSP) | 0.3 |
| `calllog.last` | `CallLog.Calls`: `type` (`any`, ברירת המחדל, `missed`, `incoming`, `outgoing`) → `found`, `name` (איש הקשר, או המספר בקבוצות: "050-123-4567"), `number`, `callback`, `callTo` ("לאמא"; אין למספר חסוי), `kind`, `time`, `day`, `count`, `items`, `text`. ב-`missed` השיחות שלא נענו בשבוע האחרון, עד 3, שורה לכל אחת; אחרת השיחה האחרונה מהסוג הזה, עם משך השיחה. השם מהמטמון של החייגן, בלי הרשאה לאנשי הקשר | `READ_CALL_LOG` (תפקיד העוזר מעניק אותה מאנדרואיד 10, לפי `roles.xml` ב-AOSP; בלעדיו הכרטיס מבקש אותה) | 0.3 |
| `calendar.events` | `CalendarContract.Instances` (לפי יום, כך שאירוע חוזר מופיע כמו ביומן; רק יומנים מוצגים, בלי הזמנות שנדחו): `date` (רשות; בלעדיו היום) → `count`, `items` (`title`, `time`, `end`, `allDay`, `location`), `date`, `day` ("מחר", "ביום שלישי"), `text` (משפט עם המספר ושורה לכל אירוע, של כל היום קודם, עד 8). בלי ההרשאה נכשל עם `permission android.permission.READ_CALENDAR` | `READ_CALENDAR` | 0.3 |
| `notifications.read` | `NotificationListenerService.getActiveNotifications` (מאזין ההתראות של העוזר, אחרי שהמשתמש נתן לו גישה להתראות): `app` (חבילה, או חלק משם האפליקציה), `from` (מי שכתב: חלק מהכותרת או מהטקסט), `limit` (5, עד 10) → `count`, `items` (`app`, `title`, `text`, `time`), `first`, `text` ("יש 2 התראות:" ושורה לכל אחת, החדשה ראשונה: "וואטסאפ · אמא: אני בדרך"; בלי התראות "אין התראות."). התראות קבועות, סיכומי קבוצה וההתראות של העוזר לא נכנסות. שום דבר לא נשמר. בלי גישה נכשל עם `permission android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`, והכרטיס פותח את המסך שלה | גישה להתראות | 0.3 |
| `notifications.reply` | הפעולה עם `RemoteInput` שבהתראה: `from`, `text`, `app` → עונה להתראה החדשה ביותר מ-`from` שיש בה תשובה בכתב, והאפליקציה שלה שולחת → `to`, `app`, `text`. בקטלוג `confirm: always`. בלי התראה כזו נכשל עם `notifications.reply: not_found` | גישה להתראות | 0.3 |

## תחבורה ציבורית (פלטפורמה)

מהנתונים של מובידוס שבטלפון, דרך ממשק השאילתות שלה לאפליקציות אחרות (גרסה 1), בלי אינטרנט. החבילה `app.moovidos`
משתמשת בהם, ורק כשמובידוס מותקנת.

| מזהה | API | הרשאה | גרסה |
|---|---|---|---|
| `transit.departures` | שאילתת `stop`: `stop` (מספר התחנה, או שם לחיפוש), `line` (רשות: קו אחד) → `code`, `name`, `address`, `lat`, `lon`, `dial` (קישור החיוג), `count`, `next`, `text` ("בתחנה סילבר/הדקל:" ושורה לכל קו וכיוון: "קו 71 לגילה: בעוד 4 דקות (08:04), ואחריו ב-08:19"; כשאין עוד יציאות היום, "מחר ב-…") | – | 0.3 |
| `transit.nearby` | שאילתת `nearby`: `lat` ו-`lon` (מ-`location.here`), או `place` (שם, שמובידוס מוצאת בשאילתת `resolve`), `limit` (ברירת מחדל 3) → `code`, `name`, `address`, `distance` (מטרים, אווירי) של הקרובה, `count`, `text` (שורה לכל תחנה: "יפו/כיכר ציון, 120 מ׳: קווים 1, 3 ו-5") | – | 0.3 |
| `transit.route` | שאילתת `route`: `to` (שם), ו-`from` (שם) או `lat`, `lon`; `time`, `date`, `arrive_by` → `departure`, `arrival`, `minutes`, `transfers`, `from`, `to`, `text` (הדרך המומלצת: שורה לכל נסיעה, ומתי מגיעים). ההגדרות של המשתמש במובידוס (הליכה, החלפות, רכבת) חלות | – | 0.3 |
| `transit.line` | שאילתת `line`: `line` → `line`, `agency`, `count`, `text` ("לקו 71 של סופרבוס שני כיוונים: לגילה ולרמות."; כמה חברות, שורה לכל אחת) | – | 0.3 |
| `transit.dial` | שאילתת `dial`: `stop`, `line` (רשות: קו אחד, כמה קווים, "71 ו-74", שנשלחים כ-`71*74`, או בלי, לכל הקווים), `direct` → פותח את החייגן (`ACTION_DIAL`) עם המספר שמובידוס מחייגת, כמו שהוא (עם ההשהיות והמקשים של התחנה והקווים), ועם `direct` מתקשר מיד (`ACTION_CALL`) → `code`, `name`, `number`, `lines` ("קווים 71 ו-74", "כל הקווים"), `direct`. בתחנת רכבת אין מספר | `CALL_PHONE` רק ל-`direct`: בלעדיה נכשל עם `permission android.permission.CALL_PHONE`, והכרטיס מבקש אותה | 0.3 |

**איך שואלים:** דרך חוזה השאילתות בין אפליקציות ([`ozer-app-query/1`](app-query.md)), באותו ערוץ כמו `app.query`.
השאילתה יוצאת ב-Intent `ari.moovidos.com.action.QUERY` לחבילה של מובידוס, עם `PendingIntent` לשידור
שמחזיר את התשובה (משתנה, כדי שמובידוס תוסיף לו את התוצאה, ומפורש, כמו שאנדרואיד 14 דורש). המקלט נרשם רק לשאילתה הזו, עם
פעולה חד־פעמית, ולא מיוצא. מובידוס מזהה את העוזר לפי החבילה שיצרה את ה-`PendingIntent`. בשאלה הראשונה היא שואלת את
המשתמש אם לאשר, ולכן ההמתנה לתשובה ארוכה (45 שניות). כישלון אומר את הקוד של מובידוס (`moovidos: denied`, `not_found`,
`to_not_found`, `not_ready`, `rate_limited`), או `not_installed`, `not_supported` (גרסה בלי הממשק) ו-`timeout`; את ההסבר
אומר ה-`he.fail` של הכלי. המכסה של מובידוס: 30 שאילתות בדקה ו-600 ביום.

**"איפה אני" עם מובידוס:** אחרי שמובידוס ענתה פעם אחת (העוזר זוכר שאושר), `location.here` מוסיף שורה עם התחנה הקרובה
והרחוב שלה ("התחנה הקרובה: יפו/כיכר ציון (יפו 40), 80 מ׳."). לפני האישור הוא לא שואל את מובידוס, כדי ש"איפה אני" לא
יפתח את חלון האישור שלה.

## אפליקציות אחרות (פלטפורמה)

נתונים מכל אפליקציה שמממשת את חוזה השאילתות בין אפליקציות ([`ozer-app-query/1`](app-query.md)), בלי אינטרנט ובלי קוד
חדש בעוזר לכל אפליקציה.

| מזהה | API | הרשאה | גרסה |
|---|---|---|---|
| `app.query` | Intent `<app>.action.QUERY` לחבילה `app`, עם שאלה מסוג `type`; כל ארגומנט אחר נכנס לשאלה כמו שהוא → כל השדות של `data` בתשובה, ועוד `app` ו-`type`. לרשימה קצרה בקול: `list` (שדה בתשובה שמחזיק רשימה), `line` (שורה לכל פריט, עם השדות שלו ב-`{{field}}`), `title`, `limit` (ברירת מחדל 5, עד 20) → `text` (הכותרת ושורה לכל פריט) ו-`count`. כישלון: `app.query: <error>`, עם הקוד של האפליקציה (`denied`, `not_found`, `rate_limited`…), או `not_installed`, `not_supported` (בלי הפעולה) ו-`timeout` | – | 0.3 |

| `content.query` | `ContentResolver.query` לספק תוכן של אפליקציה אחרת: `uri` (`content://<authority>/…`; מצייני מקום רק בנתיב), `projection`, `selection`, `args`, `sort` (עוברים לספק כמו שהם), `where` (מפה של עמודה וערך: השורות שבהן העמודות שוות לערכים, בצד העוזר, כי יש ספקים שמתעלמים מ-`selection`), `limit` (ברירת מחדל 5, עד 50), `require` (אמת: בלי שורה זה כישלון), `line` ו-`title` (כמו ב-`app.query`) → `authority`, `count`, `rows` (שורה היא מפה של עמודה וערך: טקסט, מספר שלם או עשרוני; עמודות בינאריות לא נכנסות), `first` (השורה הראשונה, ל-`{result.first.steps}`), `text`. כישלון: `content.query: not_found` (אין ספק כזה, או בלי שורה עם `require`), `denied` (הספק דורש הרשאה), `bad_request` | – (ספק שדורש הרשאה: החבילה מצהירה עליה) | 0.3 |

החבילה כותבת את `app` במפורש, וגם ב-`requires.apps` או ב-`requires.anyApp` של הכלי (הכלל `app-query` ב-`ozer validate`).
כך הכלי מוסתר כשהאפליקציה לא מותקנת, ומסך הסקירה בייבוא מראה מאילו אפליקציות החבילה מקבלת נתונים. בשאלה הראשונה
האפליקציה העונה שואלת את המשתמש אם לאשר, ולכן ההמתנה לתשובה ארוכה (45 שניות). `transit.*` עוברים באותו ערוץ, עם ניסוח
עברי משלהם לכל תשובה.

ב-`content.query` ה-authority כתוב במפורש ב-`uri`, ומסך הסקירה מראה אותו. אסור לקרוא בו את ההודעות, יומן השיחות, אנשי
הקשר, היומן, ההגדרות או הנתונים של העוזר עצמו: לאלה יש builtins משלהם, עם בקשת ההרשאה והאישור שסביבם (הכלל
`content-query`, [ADR-0015](../adr/0015-reading-content-providers.md)).

## טריגרים ותנאים (פלטפורמה)

ראו [platform/automation.md](../platform/automation.md) לפירוט של כל מנגנון.

| מזהה | מנגנון | גרסה |
|---|---|---|
| `trigger.time.at` | `AlarmManager.setExactAndAllowWhileIdle` | 0.4 |
| `trigger.location.arrive` / `leave` | `LocationManager.addProximityAlert` (בלי Google Play) | 0.4 |
| `trigger.battery.below` / `trigger.charging` | Receiver דינמי בשירות המנוע | 0.4 |
| `trigger.bluetooth.connected` | `ACTION_ACL_CONNECTED` | 0.4 |
| `trigger.wifi.connected` | `NetworkCallback` + מיקום | 0.4 |
| `trigger.zmanim` | `AlarmManager` לפי זמני KosherJava | 0.4 |
| `trigger.notification` | `NotificationListenerService` (הגדרה מוגבלת) | 0.6 |
| `trigger.sms.received` | `SMS_RECEIVED` | 0.6 |
| `condition.time.between`, `condition.weekday`, `condition.battery.below`, `condition.charging`, `condition.wifi.connected`, `condition.is_shabbat` | בדיקה ישירה | 0.4 |

## גרסאות

העמודה "גרסה" בטבלאות היא `since` של ה-builtin בקטלוג (`BuiltinCatalog`): גרסת האפליקציה הראשונה שיש בה אותו, בצורה
`MAJOR.MINOR`. היא קובעת מאיזו גרסה חבילה יכולה להפעיל אותו:

- חבילה שמפעילה builtin, ב-`run.builtin` או בצעד (`steps[].call`), מצהירה על `engine` שמתחיל בגרסה שלו או אחריה. למשל
  `ringer.set` נוסף ב-0.2, ולכן `core.device` 0.2.0 מצהירה על `engine: ">=0.2.0"`. אחרת בודק העדכונים מציע את החבילה גם
  לאפליקציה ישנה יותר, שבה הכלי נכשל ([updates.md §10](../platform/updates.md#10-מה-מומש)).
- כלי שרשום אצלו `requires.builtins` עם ה-builtin פטור: אפליקציה ישנה יותר משאירה אותו בחוץ
  ([pack-format.md §5.6](pack-format.md#56-דרישות)), ושאר הכלים של החבילה עובדים בה.
- `ozer validate` בודק את זה (הכלל `engine-builtin`): הגרסה הנמוכה ביותר שהטווח מקבל, בלי סיומת pre-release, צריכה להיות
  לפחות ה-`since` של כל builtin שהחבילה מפעילה.
- builtin חדש נכנס עם `since` של הגרסה שבפיתוח, כלומר `VERSION` ([release.md §1](../dev/release.md#1-מספרי-גרסה)).

## המימוש של הטהורים (`core/builtins`)

- `PureBuiltins.all()` מחזיר את כל הטהורים. `PureBuiltins.catalog` הוא הקטלוג ש-`ozer validate` בודק מולו: הטהורים,
  ועוד builtins הפלטפורמה עם ההרשאות שלהם (מ-0.3 גם `calendar.events`, `calllog.last`, `sms.send`, `location.here`, `transit.*` והסטופר). builtins שעוד לא מומשו (כמו `list.filter`) לא בקטלוג,
  ולכן חבילה שקוראת להם נכשלת בבדיקה.
- `hebcal.today`: היום העברי מתחיל בשקיעה בעיר שבהגדרות, או לפי המיקום (ירושלים כשלא נבחרה, וב-`ozer` תמיד), באותה שקיעה של
  `zmanim.get`. השדות נשארים של התאריך של היום; אחרי השקיעה `evening` הוא `true`, `tonight` ו-`tonightHoliday` הם התאריך
  והחג של היום העברי שהתחיל, ו-`text` אומר את שניהם (בשנה החדשה גם את השנה). אחרי צאת השבת `parsha` היא של השבוע הבא,
  כמו בווידג'ט. החגים והפרשה לפי לוח ארץ ישראל, ובעיר בחו״ל לפי חו״ל. `hebcal.convert` ממיר תאריך לועזי ליום העברי שלו,
  בלי שעה, ולכן לפי היום.
- `text.match` מחזיר גם `best` ו-`found`. `date.diff` מחשב מהיום כשאין `from`. `date.add` מחזיר גם `datetime` כשיש שעה.
- `hebcal.next`: `event` הוא `shabbat`, `rosh_chodesh`, `holiday` (החג הקרוב מכל סוג), או חג לפי מזהה או שם ("פסח",
  "ל״ג בעומר"). הרשימה `event` בחבילה `core.hebcal` משתמשת באותם מזהים. הוא מחזיר גם `text` ("עוד 12 ימים"), `name` ו-`hebrew`. היום נחשב: בחנוכה, החנוכה הבא הוא היום.
  מ-0.3 `event` יכול להיות גם יום בחודש עברי: מספר או אותיות (עם גרש וגרשיים או בלעדיהם) ואחריו חודש, במזהה של הרשימה
  `hebrew_month` (`tishrei` … `elul`, `adar1`, `adar2`) או בשם עברי ("23 shvat", "כ״ג בשבט", "ז׳ באדר א"). `name` הוא אז
  התאריך העברי ("כ״ג בשבט"). אדר בשנה מעוברת הוא אדר ב׳, ויום שאין בחודש השנה (ל׳ בחשוון קצר) מחפשים בשנה שאחריה.
- `zmanim.get` מקבל גם `city` (עיר בישראל או קהילה בחו"ל, בשם עברי או במזהה) ומחזיר גם `date` ו-`city`. בלי `city`, העיר
  שנבחרה בהגדרות האפליקציה, וירושלים כשלא נבחרה (וב-`ozer` תמיד). מ-0.3 אפשר לבחור שם "לפי המיקום" (`ZmanimPlaces.at`):
  המקום האחרון שהטלפון מצא, בלי לחכות, ובאזור הזמן של הטלפון. בישראל `city` הוא היישוב מרשימת "איפה אני", והדלקת הנרות
  לפי המנהג של העיר כשיש לה כזה (ירושלים, חיפה); בחו"ל לוח חו"ל, והשם של קהילה מהרשימה עד 50 ק״מ. בלי גישה למיקום, או
  כשעוד לא נמצא מיקום, ירושלים. בלי `date`, הדלקת נרות וצאת שבת הן
  של השבת או החג הקרובים, ושאר הזמנים של היום, או של מחר כשהזמן של היום כבר עבר ("סוף זמן קריאת שמע" בלילה הוא של
  הבוקר). זריחה ושקיעה בגובה פני הים, כמו בלוחות בישראל. הדלקת נרות: 40 דקות לפני השקיעה בירושלים, 30
  בחיפה, 18 בשאר המקומות. בליל חג שני, ובחג שבא מיד אחרי שבת, מדליקים בצאת הכוכבים, והזמן מעוגל כלפי מעלה. חג שחל ביום
  שישי לא משנה את הדלקת נרות השבת: היא לפני השקיעה, כמו בכל יום שישי. צאת שבת וצאת הכוכבים: 8.5° מתחת לאופק. הזמנים
  מעוגלים לצד המחמיר: הדלקת נרות ושקיעה כלפי מטה, צאת שבת, צאת הכוכבים וזריחה כלפי מעלה. `label` של צאת שבת הוא "צאת החג" כשהיום האחרון הוא יום טוב, ו"צאת השבת" בכל שבת
  אחרת, גם בחנוכה, בראש חודש ובחול המועד. האפליקציה מציגה את אותם זמנים, באותו חישוב (`DayZmanim`), בתאריך העברי שבלוח
  ובווידג'ט ובהדלקת הנרות שבהצעות.
- **שאר זמני היום (מ-0.3)**, לפי השיטות הנפוצות בלוחות בישראל, כמו ב-Hebcal ובלוח ארץ ישראל:

  | `which` | הזמן | השיטה | עיגול |
  |---|---|---|---|
  | `alot` | עלות השחר | השמש 16.1° מתחת לאופק (כ-72 דקות לפני הזריחה בירושלים, בניסן ובתשרי) | למעלה |
  | `misheyakir` | משיכיר (טלית ותפילין) | 11.5° | למעלה |
  | `sof_shma`, `sof_tefila` | סוף זמן קריאת שמע ותפילה | **שתי השיטות**: לפי המג"א היום נמשך מעלות השחר (16.1°) עד 16.1° בערב, ולפי הגר"א מהזריחה עד השקיעה; 3 ו-4 שעות זמניות. `time` הוא המוקדם מביניהם, ו-`text` אומר את שניהם: "סוף זמן קריאת שמע לפי המג״א: 08:24, ולפי הגר״א: 09:03" | למטה |
  | `mincha_gedola` | מנחה גדולה | לפי הגר"א, 6.5 שעות זמניות, ולא לפני חצי שעה אחרי חצות (בחורף חצי השעה מאוחרת יותר) | למעלה |
  | `mincha_ketana`, `plag` | מנחה קטנה, פלג המנחה | לפי הגר"א, 9.5 ו-10.75 שעות זמניות | למעלה, לקרוב |
  | `tzeit_rt` | צאת הכוכבים לרבנו תם | 72 דקות אחרי השקיעה | למעלה |
  | `chatzot_layla` | חצות הלילה | של KosherJava (`getChatzosHalayla`) | לקרוב |
  | `fast_start` | תחילת הצום הקרוב (או של היום) | צום קל: עלות השחר (16.1°). תשעה באב: השקיעה בערב שלפניו. יום כיפור: הדלקת הנרות בערב שלפניו | למטה |
  | `fast_end` | סוף הצום | 6.45° (לוח ארץ ישראל של הרב טוקצ'ינסקי; כ-25–30 דקות אחרי השקיעה בירושלים). יום כיפור: צאת החג (8.5°) | למעלה |

  שם הצום נכנס לתשובה ("סוף צום עשרה בטבת ביום ראשון ב-17:09", "כניסת יום כיפור"). זמן לפני שמותר לעשות משהו מעוגל
  כלפי מעלה, וזמן שעד אליו צריך לעשות משהו מעוגל כלפי מטה. חבילה שמציעה זמן חדש מצהירה על `engine` מהגרסה שבה הוא נוסף
  (`Zman.since`); `ozer validate` בודק רק מזהי builtins, ולכן `ZmanimPackTest` בודק את זה ל-`core.hebcal`.

## כללים להוספת builtin

1. רק כשאין דרך לעשות זאת ב-`intent` או ב-`steps`.
2. מזהה בפורמט `תחום.פעולה`, פרמטרים וערכי החזרה מתועדים כאן, והרשאות מוצהרות ב-`BuiltinSpec`.
3. בדיקת יחידה (טהור), או בדיקת Robolectric (פלטפורמה).
4. עדכון הטבלה כאן ושורה ב-`CHANGELOG.md`.
