# שינויים

שינויים בחבילה `core.notifications`. הפורמט לפי [Keep a Changelog](https://keepachangelog.com/he/1.1.0/), והגרסאות לפי SemVer.

## [0.1.0] - 2026-12-18

### נוסף

- `notifications.read` ("מה ההתראות שלי"), `notifications.from` ("מה כתב לי אבא") ו-`notifications.reply` ("תענה לאמא
  שאני בדרך", תמיד אחרי אישור), דרך מאזין ההתראות של העוזר.
- "תקריא את ההודעה האחרונה" ו"מי כתב לי" מקריאים את ההתראות.
- השולח ב-`notifications.from` הוא שם (`contact`), כך ש"תקריא את מה שכתוב על המסך" לא נקרא כהודעה מ"על המסך".
