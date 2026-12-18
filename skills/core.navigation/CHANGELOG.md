# שינויים

שינויים בחבילה `core.navigation`. הפורמט לפי [Keep a Changelog](https://keepachangelog.com/he/1.1.0/), והגרסאות לפי SemVer.

## [0.3.0] - 2026-12-18

### נוסף

- `location.here` ("איפה אני"): היישוב שבו נמצאים, או הקרוב ביותר, מה-GPS ומרשימת היישובים שבאפליקציה, בלי אינטרנט.
- `location.map` ("תפתח את המיקום שלי במפה"): ב-Organic Maps אם היא מותקנת, ואחרת בכל אפליקציית מפות.
- ההרשאה `ACCESS_FINE_LOCATION` נוספה לחבילה, והיא דורשת עכשיו מנוע 0.3.0 ומעלה.

## [0.2.0] - 2026-12-17

### נוסף

- `navigate.mode`: ניווט ב-Google Maps ברגל, באופניים, בתחבורה ציבורית או ברכב ("תנווט לכותל ברגל", "איך מגיעים לחיפה
  באוטובוס").
- `navigate.route`: מסלול ממקום למקום ב-Google Maps ("תנווט מחיפה לתל אביב").
- `navigate.organic` ו-`navigate.osmand` (עם `navigate.osmand_free`): חיפוש היעד ב-Organic Maps וב-OsmAnd, שעובדות בלי
  אינטרנט.
- `navigate.to`: "תנווט מהמיקום שלי ל…".

### שונה

- `navigate.to` כבר לא דורש Waze או Google Maps: בלי שתיהן, היעד נפתח בכל אפליקציית מפות.

## [0.1.0] - 2026-12-16

### נוסף

- `navigate.to`: ניווט ליעד.
- `navigate.home`: ניווט הביתה או לעבודה.
- `navigate.maps`: ניווט ב-Google Maps.
- `navigate.geo`: פתיחה במפות.
