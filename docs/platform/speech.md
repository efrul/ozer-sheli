# קלט דיבור

> מסמך תכנון. עודכן: 2026-12-16
> מקור: [מחקר פלטפורמה §2](../research/android-platform.md#2-speech-input-src-speechrecognizer-recognizerintent-reference)

## 1. העיקרון

העוזר **לא מממש זיהוי דיבור בעצמו** בשלב הזה. הוא משתמש במנוע הדיבור שמותקן במכשיר: מנוע המערכת, Google,
או אפליקציית הזיהוי הנפרדת של המשתמש (Klomos). ההבנה מתחילה מטקסט, ולכן כל מנוע שמחזיר טקסט עובד.

## 2. שתי דרכים להפעיל מנוע

| דרך | API | מתי |
|---|---|---|
| **שירות** (ברירת מחדל) | `SpeechRecognizer.createSpeechRecognizer(ctx, component)` | בתוך חלון העוזר: תמליל חי, עוצמת קול, בלי חלון נוסף |
| **מסך** (גיבוי) | `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` | מנוע שאין לו שירות, או שהשירות נכשל |

את המנועים המותקנים מוצאים עם `queryIntentServices(RecognitionService.SERVICE_INTERFACE)` (צריך `<queries>` מתאים).
המשתמש בוחר מנוע בהגדרות. בהפעלה הראשונה בוחרים לפי סדר: Klomos אם מותקן, אחר כך מנוע עם עברית מקומית מותקנת,
ואחר כך ברירת המחדל של המערכת.

## 3. פרמטרים לכל האזנה

| Extra | ערך | למה |
|---|---|---|
| `EXTRA_LANGUAGE_MODEL` | `LANGUAGE_MODEL_FREE_FORM` | חובה |
| `EXTRA_LANGUAGE` | `he-IL` (ואם לא נתמך: `iw-IL`) | מאנדרואיד 15 `he` לא מומר ל-`iw` אוטומטית |
| `EXTRA_PREFER_OFFLINE` | `true` | רמז למנוע לעבוד מקומית |
| `EXTRA_PARTIAL_RESULTS` | `true` | תמליל חי בגלולה |
| `EXTRA_MAX_RESULTS` | `5` | כמה השערות. ההבנה בוחרת את ההשערה שהיא מבינה הכי טוב (ראו §5) |
| `EXTRA_BIASING_STRINGS` (33+) | עד 100 מילים | שמות אנשי קשר, רשימות, אפליקציות ומקומות שמורים |

בדיקת תמיכה: `checkRecognitionSupport` (33+) מחזיר שפות מותקנות, בהורדה ונתמכות. אם עברית נתמכת אבל לא מותקנת,
מציעים `triggerModelDownload`.

## 4. מצבים ושגיאות

```mermaid
stateDiagram-v2
  [*] --> Ready: onReadyForSpeech
  Ready --> Speaking: onBeginningOfSpeech
  Speaking --> Speaking: onRmsChanged / onPartialResults
  Speaking --> Final: onResults
  Final --> [*]: טקסט להבנה
  Ready --> Error
  Speaking --> Error
  Error --> [*]
```

| שגיאה | מה המשתמש רואה |
|---|---|
| `ERROR_NO_MATCH`, `ERROR_SPEECH_TIMEOUT` | "לא שמעתי. נסו שוב או הקלידו" (עם מעבר להקלדה) |
| `ERROR_NETWORK`, `ERROR_NETWORK_TIMEOUT` | "מנוע הדיבור הזה צריך אינטרנט. אפשר לבחור מנוע אחר בהגדרות" |
| `ERROR_LANGUAGE_NOT_SUPPORTED` / `_UNAVAILABLE` | "אין עברית במנוע הזה" + הצעה להוריד, או לבחור מנוע אחר |
| `ERROR_INSUFFICIENT_PERMISSIONS` | מעבר להרשאת מיקרופון של המנוע |
| `ERROR_RECOGNIZER_BUSY` | ניסיון חוזר אחד אחרי 300ms, ואז מסך הגיבוי |

## 5. בחירת ההשערה הטובה ביותר

המנוע מחזיר עד 5 השערות עם ציון ביטחון (`CONFIDENCE_SCORES`, אם יש). ההבנה מריצה את כולן ובוחרת לפי:

`score = 0.8 · nluScore + 0.2 · asrConfidence`

כך "תזכיר לי לקנות חלב" ינצח את "תזכיר לי לקנות חלף". הבחירה וההשערות האחרות נשמרות בהיסטוריה, כדי ש"לא, התכוונתי ל…" יעבוד.

## 6. שירות הזיהוי שלנו (חובה לעוזר דיפולטי)

עוזר דיפולטי חייב להצהיר על `recognitionService`. באנדרואיד 11 ומטה הוא גם מנוע הזיהוי של כל המכשיר.
`stt.RecognitionProxyService` הוא שירות אמיתי שמעביר כל בקשה למנוע שהמשתמש בחר, ומחזיר את התוצאות.
- מונע לולאה: אם המנוע שנבחר הוא אנחנו, עוברים לברירת המחדל של המערכת.
- `selectableAsDefault="false"`, כדי שלא ייבחר כמנוע מערכת באנדרואיד 12+.
- מוגן ב-`RECORD_AUDIO`.

## 7. Klomos: חוזה אינטגרציה מוצע

כדי ש-Klomos יעבוד הכי טוב עם העוזר, מוצע ש-Klomos יממש:
1. `RecognitionService` רגיל עם `he-IL`, `EXTRA_PARTIAL_RESULTS` ו-`EXTRA_BIASING_STRINGS`.
2. `ACTION_RECOGNIZE_SPEECH` כגיבוי.
3. אופציונלי: `EXTRA_AUDIO_SOURCE` (33+), כדי שהעוזר יוכל להעביר אודיו שכבר הוקלט (למשל אחרי מילת הפעלה).

אם Klomos כבר מממש את 1, אין צורך בשינוי.

## 8. תגובה קולית (TTS)

- `TextToSpeech` עם קול עברי מותקן (`he-IL`). אם אין, העוזר מציג טקסט בלבד ומציע להתקין קול.
- **מתי מדברים:** כשהבקשה נפתחה בקול (מצב "ידיים חופשיות"), או כשהמשתמש ביקש. כשהבקשה הוקלדה, לא מדברים.
- הטקסט המדובר הוא `say` של הכלי, בלי אימוג'י וסימנים. מספרים, שעות ותאריכים מומרים למילים.

## 9. מילת הפעלה (לא בגרסאות 0.x)

`AlwaysOnHotwordDetector` שמור לאפליקציות מערכת. האפשרויות לעתיד: מזהה מילת הפעלה מקומי בתוך שירות חזית מסוג
`microphone` שה-VIS מפעיל (כך עושה Home Assistant), או מילת הפעלה ב-Klomos. ההחלטה תלויה בצריכת סוללה, ותתקבל ב-ADR נפרד.
