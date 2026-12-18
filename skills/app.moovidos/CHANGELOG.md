# שינויים

שינויים בחבילה `app.moovidos`. הפורמט לפי [Keep a Changelog](https://keepachangelog.com/he/1.1.0/), והגרסאות לפי SemVer.

## [0.2.0] - 2026-12-18

### נוסף

- `moovidos.stop_line`: זמני היציאה של קו אחד בתחנה.
- `moovidos.nearby_here`: התחנות הקרובות למיקום הנוכחי.
- `moovidos.call`: שיחה למוקד הקווים של תחנה, לקו אחד, לכמה קווים או לכל הקווים: מיד ב"חיוג ישיר", ואחרת בחייגן.
- `moovidos.dial`: מוקד הקווים בחייגן, בלי להתקשר.
- `moovidos.open_stop`, `moovidos.open_line`, `moovidos.open_nearby`, `moovidos.open_route`: פתיחת המסך במובידוס, כשמבקשים
  במובידוס ומהשבבים שמתחת לתשובות.
- שבבי המשך: "לפתוח במובידוס", "להתקשר למוקד", "לפתוח בחייגן" ו"זמני יציאה".

### שונה

- `moovidos.stop`, `moovidos.line`, `moovidos.nearby` וכלי המסלול עונים בעוזר עצמו, מהנתונים של מובידוס (הכלים `transit.*`),
  במקום לפתוח את המסך. מנוע `>=0.3.0`.
- המסלול והתחנות מהמיקום הנוכחי עוברים דרך `location.here`, ולכן החבילה מצהירה על `ACCESS_FINE_LOCATION`, ולשיחה
  למוקד על `CALL_PHONE`.
- "תנווט ל… במובידוס" פותח את המסלול במובידוס (`moovidos.open_route`).

## [0.1.0] - 2026-12-17

### נוסף

- `moovidos.route`: מסלול בתחבורה ציבורית מהמיקום הנוכחי.
- `moovidos.route_from`: מסלול בתחבורה ציבורית ממקום למקום.
- `moovidos.route_at`: מסלול ביציאה בשעה מסוימת.
- `moovidos.route_by`: מסלול להגעה עד שעה מסוימת.
- `moovidos.stop`: תחנה וזמני היציאה הקרובים לפי מספר התחנה.
- `moovidos.line`: קו וכיווניו.
- `moovidos.line_to`: קו לכיוון מסוים.
- `moovidos.nearby`: תחנות ליד מקום.
- `moovidos.search`: חיפוש במובידוס.
- `moovidos.open_app`: פתיחת מובידוס כגיבוי, כשהגרסה שמותקנת לא מכירה את הקישורים.
