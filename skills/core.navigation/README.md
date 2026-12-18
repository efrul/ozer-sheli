# ניווט (`core.navigation`)

ניווט ליעד ב-Waze, ואם אינו מותקן ב-Google Maps או באפליקציית מפות אחרת, גם בלי אינטרנט (Organic Maps, OsmAnd). ברגל,
באופניים ובתחבורה ציבורית, וממקום למקום, ב-Google Maps. ו"איפה אני": היישוב שבו נמצאים, והמיקום במפה.

| | |
|---|---|
| גרסה | 0.4.0 |
| מנוע | `>=0.3.0` (ה-builtins `location.here` ו-`places.saved` נוספו ב-0.3) |
| קטגוריה | `navigation` |
| הרשאות | `android.permission.ACCESS_FINE_LOCATION`, ל"איפה אני" בלבד. מבקשים אותה מכרטיס התשובה בבקשה הראשונה |
| אפליקציות | `com.waze`, `com.google.android.apps.maps`, `app.organicmaps`, `net.osmand.plus` / `net.osmand`, או כל אפליקציית מפות (`geo:`) |

## כלים

### `navigate.to`: ניווט ליעד

מתחיל ניווט ליעד: כתובת, מקום או עסק.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.waze`
- גיבוי: `navigate.maps`, `navigate.geo`
- דרישות: אין. בלי Waze ובלי Google Maps, `navigate.geo` פותח את היעד בכל אפליקציית מפות.
- דוגמאות: "נווט לקניון עזריאלי" · "תנווטי אותי לדיזנגוף סנטר" · "תנווט לבית של סבתא" · "תנווט מהמיקום שלי לחיפה"

### `navigate.home`: ניווט הביתה או לעבודה

ניווט לכתובת הבית או העבודה ששמורה ב-Waze. בלי Waze, לכתובת שנשמרה בהגדרות (`navigate.saved`).

- סוג: פעולה
- פרמטרים: `place` (בחירה מרשימה, רשימה `saved_place`, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.waze`; בלי Waze, `navigate.saved`
- דוגמאות: "תנווט הביתה" · "נווט לעבודה" · "תנווטי אותי הביתה" · "ניווט הביתה"

### `navigate.saved`: ניווט לכתובת שמורה

פנימי, בלי משפטים: נקרא מ-`navigate.home` כשאין Waze. לוקח את הכתובת של הבית או העבודה מההגדרות (בקטע "מקומות"), ומנווט
אליה כמו `navigate.to`: ב-Google Maps, ובלעדיה באפליקציית מפות אחרת. בלי כתובת שמורה הוא אומר איפה מוסיפים אותה.

- סוג: פעולה
- פרמטרים: `place` (בחירה מרשימה, רשימה `saved_place`, חובה)
- ביצוע: צעדים: `places.saved`, ואז `navigate.to` עם הכתובת

### `navigate.maps`: ניווט ב-Google Maps

מתחיל ניווט ב-Google Maps. משמש גם כגיבוי כש-Waze אינו מותקן.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לאפליקציה `com.google.android.apps.maps`
- גיבוי: `navigate.geo`
- דוגמאות: "תנווט לעבודה בגוגל מפות" · "תנווטי אותי לחיפה עם גוגל מאפס" · "גוגל מפות לתל אביב" · "נווט למשרד בגוגל מפות"

### `navigate.mode`: ניווט ברגל, באופניים או בתחבורה ציבורית

פותח ב-Google Maps מסלול ליעד ברגל, באופניים, בתחבורה ציבורית או ברכב.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה), `mode` (בחירה מרשימה, רשימה `travel_mode`: `walking`, `bicycling`, `transit`,
  `driving`, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` לכתובת
  `https://www.google.com/maps/dir/?api=1&destination=…&travelmode=…&dir_action=navigate`, לאפליקציה
  `com.google.android.apps.maps`
- גיבוי: `navigate.geo`
- דוגמאות: "תנווט לכותל ברגל" · "תנווט לחיפה בתחבורה ציבורית בגוגל מפות" · "איך הולכים לבית הכנסת" · "תנווטי אותי לפארק באופניים"

### `navigate.route`: מסלול ממקום למקום

פותח ב-Google Maps מסלול מנקודת מוצא ליעד.

- סוג: פעולה
- פרמטרים: `origin` (מקום, חובה), `destination` (מקום, חובה), `mode` (בחירה מרשימה, `travel_mode`, ברירת מחדל `driving`)
- ביצוע: Intent: `android.intent.action.VIEW` לכתובת
  `https://www.google.com/maps/dir/?api=1&origin=…&destination=…&travelmode=…`, לאפליקציה `com.google.android.apps.maps`
- גיבוי: `navigate.geo` (ליעד בלבד)
- דוגמאות: "תנווט מחיפה לתל אביב" · "איך מגיעים מחיפה לתל אביב באוטובוס" · "מסלול מהתחנה המרכזית לכותל ברגל"

### `navigate.organic`: חיפוש ב-Organic Maps

פותח את היעד בחיפוש של Organic Maps, שעובדת בלי אינטרנט עם מפות שהורדו. מהתוצאה בוחרים מסלול.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` ל-`geo:0,0?q=…`, לאפליקציה `app.organicmaps`
- גיבוי: `navigate.geo`
- דוגמאות: "תנווט לחיפה באורגניק מאפס" · "תחפשי את הכנרת באורגניק" · "ניווט לחוף פלמחים באורגניק מאפס"

### `navigate.osmand`: חיפוש ב-OsmAnd

פותח את היעד בחיפוש של OsmAnd, שעובדת בלי אינטרנט עם מפות שהורדו. מהתוצאה בוחרים ניווט.

- סוג: פעולה
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` ל-`geo:0,0?q=…`, לאפליקציה `net.osmand.plus`
- גיבוי: `navigate.osmand_free` (`net.osmand`), `navigate.geo`
- דוגמאות: "תנווט לאילת באוסמאנד" · "תחפשי את מכתש רמון ב-OsmAnd" · "תפתח באוסמאנד את מצדה"

### `navigate.osmand_free`: חיפוש ב-OsmAnd (החינמית)

כלי פנימי: אותו חיפוש בגרסה החינמית של OsmAnd, כשהגרסה המלאה לא מותקנת.

- סוג: פעולה · כלי פנימי
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW` ל-`geo:0,0?q=…`, לאפליקציה `net.osmand`

### `navigate.geo`: פתיחה במפות

כלי פנימי: פותח את היעד בכל אפליקציית מפות שמותקנת.

- סוג: פעולה · כלי פנימי
- פרמטרים: `destination` (מקום, חובה)
- ביצוע: Intent: `android.intent.action.VIEW`

### `location.here`: איפה אני

אומר מה המיקום הנוכחי: היישוב שבו נמצאים ("המיקום: ירושלים."), או הקרוב ביותר ("המיקום: ליד צור הדסה, בערך 2 ק״מ
ממנו.").

- סוג: שאלה
- ביצוע: builtin `location.here`. המיקום מה-GPS, שעובד בלי אינטרנט, והיישוב מרשימת היישובים שבאפליקציה (GeoNames,
  ‏CC BY 4.0). בלי אינטרנט אין כתובת, רק יישוב. מיקום ישן מ-10 דקות נאמר כ"המיקום האחרון שנמצא"
- בלי הרשאה: כפתור "גישה למיקום" בכרטיס. כשהמיקום כבוי בטלפון, ה-`he.fail` אומר להפעיל אותו
- שבב המשך: "לפתוח במפה"
- דוגמאות: "איפה אני" · "מה המיקום שלי" · "באיזה יישוב אני נמצא" · "תגידי לי באיזה מקום אנחנו נמצאים"

### `location.map`: המיקום שלי במפה

פותח את המיקום הנוכחי במפה: ב-Organic Maps אם היא מותקנת, ואחרת באפליקציית המפות שבטלפון.

- סוג: פעולה
- ביצוע: רצף צעדים: `location.here` ← `location.show`, ואם Organic Maps לא מותקנת, `location.show_any`
- דוגמאות: "תפתח את המיקום שלי במפה" · "תראי לי איפה אני על המפה" · "המיקום שלי במפה"

### `location.show`, `location.show_any`: נקודה במפה

כלים פנימיים: `geo:<רוחב>,<אורך>?q=<רוחב>,<אורך>`, ב-Organic Maps (`app.organicmaps`) או בכל אפליקציית מפות.

## הערות

- סדר הניסיון: Waze, אחריו Google Maps, ואחריו כל אפליקציית מפות (`geo:`), כמו Organic Maps או OsmAnd.
- **תחבורה ציבורית עם מובידוס:** כשמובידוס מותקנת, "איך מגיעים ל… באוטובוס" (או ברכבת, בתחבורה ציבורית) עובר לחבילה
  `app.moovidos`, שעונה בעצמה עם הדרך המומלצת. "תנווט ל… בתחבורה ציבורית" ו"בגוגל מפות" נשארים כאן ופותחים את Google Maps.
- "הביתה" ו"לעבודה" (`navigate.home`) משתמשים בכתובות ששמורות ב-Waze. בלי Waze, בכתובות שנשמרו בהגדרות של העוזר
  (בקטע "מקומות"), ואם אין כאלה, אפשר לומר את הכתובת עצמה.
- **בלי אינטרנט:** Organic Maps ו-OsmAnd מחפשות ומנווטות במפות שהורדו. Google Maps מנווטת בלי אינטרנט רק ברכב, ורק
  כשכל המסלול בתוך אזור שהורד מראש. ברגל, באופניים ובתחבורה ציבורית היא צריכה אינטרנט
  ([העזרה של Google Maps](https://support.google.com/maps/answer/6291838)). העוזר עצמו לא משתמש ברשת בשום מקרה.
- Organic Maps ו-OsmAnd מקבלות יעד כטקסט רק כחיפוש, ולא כמסלול ישיר: מסלול בקישור שלהן צריך קואורדינטות. לכן העוזר פותח
  את החיפוש, ובוחרים את התוצאה. לפי הקוד של שתי האפליקציות ([Organic Maps](https://github.com/organicmaps/organicmaps),
  [OsmAnd](https://github.com/osmandapp/OsmAnd)); לא נבדק בטלפון.

## בדיקה

```bash
ozer validate --strict skills/core.navigation
ozer test skills/core.navigation
```

איך לכתוב ולשנות חבילה: [מדריך הכתיבה](../../docs/skills-system/authoring.md) · [פורמט החבילה](../../docs/skills-system/pack-format.md).
