# מבחן MASSIVE: בקשות מתורגמות מאנגלית

> נתונים. עודכן: 2026-12-18 · מפרט: [docs/nlu/evaluation.md](../../../docs/nlu/evaluation.md) · יוצר:
> [tools/nlu-eval/massive.py](../../../tools/nlu-eval/massive.py)

2,566 בקשות לעוזר בעברית מ-MASSIVE, שמופו לכלים שלנו. מבחן נפרד מהמבחן הראשי ומהמבחן העיוור: הבקשות תורגמו ועובדו מאנגלית,
ולכן הן בודקות ניסוחים שאף אחד מאיתנו לא היה כותב, ובקשות רבות שאסור שיפעילו כלי (מזג אוויר, חדשות, דואר, בית חכם).

## מקור ורישיון

- **MASSIVE 1.1** של Amazon ([github.com/alexa/massive](https://github.com/alexa/massive)), ברישיון
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). MASSIVE נבנה מתרגום ומהתאמה של SLURP
  ([github.com/pswietojanski/slurp](https://github.com/pswietojanski/slurp)), גם הוא ב-CC BY 4.0.
- הקובץ כאן הוא עבודה נגזרת: רק העברית (`he-IL`), רק חלק המבחן (`test`, 2,974 בקשות), עם התווית שלנו במקום הכוונה של
  MASSIVE, ובלי הכוונות שלא מופו (למטה). הטקסט של הבקשות לא שונה.
- הרישום ב-[THIRD_PARTY_NOTICES.md](../../../THIRD_PARTY_NOTICES.md). הקובץ לא מופץ באפליקציה.

```bash
python3 -I tools/nlu-eval/massive.py <הנתיב ל-1.1/data/he-IL.jsonl>   # מ-amazon-massive-dataset-1.1.tar.gz
ozer bench --data nlu-data/benchmark/massive                         # מול ה-baseline.json שבתיקייה
```

## מיפוי

| כוונה ב-MASSIVE | כלי |
|---|---|
| `alarm_set`, `alarm_query` | `alarm.set`; `alarms.show`, או `alarm.next` כשהשאלה מתי |
| `audio_volume_up`, `audio_volume_down`, `audio_volume_mute` | `volume.adjust`, `volume.mute` |
| `calendar_set`, `calendar_query` | `calendar.add` ו-`calendar.events`, או `reminders.create` ו-`reminders.list` כשמדובר בתזכורת |
| `datetime_query` | `time.now` או `date.today` |
| `lists_createoradd`, `lists_query`, `lists_remove` | `lists.add`, `lists.show`, `lists.remove` |
| `play_music`, `play_podcasts`, `play_audiobook` | `music.play` (בלי שיר או אמן מסוים: `media.control`) |
| `music_query` | `media.now` |
| `qa_factoid`, `qa_definition`, `qa_maths` | `web.search`, `calc.evaluate` |
| `email_querycontact` עם "מספר" או "טלפון" | `contacts.number` |
| מזג אוויר, חדשות, דואר, רשתות חברתיות, בישול, משחקים, המלצות, מניות ומטבע, משלוחי אוכל, מוניות, כרטיסים, תנועה, בית חכם (חוץ מאורות), בדיחות וסתם שיחה | מחוץ לתחום (`null`) |

לא נכנסו: אורות בבית (זה לא הפנס), רכבת או אוטובוס בלי תחנה (`transport_query`), רדיו, מחיקת אירוע או שעון, המרת אזורי
זמן, השעה בעיר אחרת, הגדרות של הנגן, והוספת איש קשר.

## התוצאות

| מדד | מדידה ראשונה (2026-12-18) | אחרי הסבב מהיומן (2026-12-19) |
|---|---|---|
| דיוק כוונה | 45.3% (1,196 שורות) | 46.8% |
| F1 משבצות | 73.7% | 73.7% |
| התאמה מלאה | 45.3% | 46.8% |
| דחייה נכונה | 93.9% (1,370 שורות) | 93.9% |

המדידה הראשונה נעשתה בלי לכוונן מול MASSIVE. השיפור ב-2026-12-19 בא מהתיקונים שנעשו בשביל היומן: "תעירי אותי בעוד חצי
שעה", "תן לי מידע על…" ותזכורת בלי שעה. בסבב הזה MASSIVE גם מצא שתי ירידות, והן תוקנו לפני המיזוג: "תמחקי את הפריט"
הגיע למחיקת פתק, ו"תזכורת לפגישה" לתזכורת קבועה. שלוש שורות מקבלות עכשיו תשובה אחרת מהתווית שלהן:

- "תחפשי" לבד שואל מה לחפש, ולא נדחה.
- "נגן שיר הבא" עובר לשיר הבא.
- "קבע תאריך לאירוע בלוח השנה עם האחרים" נקרא כתזכורת, בציון נמוך (0.65), ולכן העוזר שואל לפני שהוא עושה משהו.

חלק מהפער הוא בין הכוונות של MASSIVE להחלטות שלנו, ולא בהבנה:

- "התראה" בתרגום היא לפעמים שעון מעורר ("כווני התראה לתשע בבוקר"), ואצלנו היא תזכורת.
- "מצב שקט" מסומן ב-MASSIVE כהשתקה, ואצלנו הוא מצב השקט של הטלפון (`ringer.set`).
- הרבה בקשות מתורגמות מילה במילה ("התקן את ההתראה שלי לשעה שבע בבוקר"), וכאלה עברית מדוברת לא אומרת.

בדחייה, רוב הטעויות הן "תנגן…" על דברים שהם לא מוזיקה, ו"מה זה…" שנפתח כחיפוש.
