# android:designsystem

ערכת הנושא והרכיבים המשותפים לאפליקציה ולווידג'טים, לפי [שפת העיצוב](../../docs/design/README.md). Material 3
Expressive, עברית ו-RTL כברירת מחדל.

## מה יש כאן

| קובץ | מה |
|---|---|
| `theme/OzerTheme.kt` | `OzerTheme(preset, shapeFamily, darkTheme, dynamicColor, seedColor, layoutDirection)`, ו-`OzerTheme.shapes`, `.spacing`, `.noteTint(id)`, `.reducedMotion` |
| `theme/StylePreset.kt` | ששת הסגנונות המוכנים כנתונים (`StylePresets`): דינמי, אקספרסיבי, רגוע, קלאסי, ניגודיות גבוהה ולילה OLED. כל סגנון קובע מקור צבע, זרע, וריאנט, גופן, משפחת צורות, ניגודיות וצפיפות |
| `theme/ColorSchemes.kt` | ערכות צבע מזרע עם MaterialKolor (כולל ניגודיות), ו-12 גווני פתקים שעוברים 4.5:1 (7:1 בניגודיות גבוהה) |
| `theme/Shapes.kt` | ארבע משפחות צורות (מעוגל, אקספרסיבי, רך, חד) ומיכלי אייקון מ-`MaterialShapes` |
| `theme/Type.kt` | Heebo, ‏Rubik ו-Assistant, עם הסגנונות המודגשים של M3 Expressive |
| `component/CommandBar.kt` | שורת הפקודה: הקלדה, האזנה עם רמת קול, חשיבה |
| `component/Cards.kt` | `ResultCard` (כרטיס תוצאה: פרשנות, אייקון, כותרת, פעולות), `SectionCard`, `IconContainer`, `segmentShape`, `SuggestionChipsRow` (שבב עם `hint` מסביר את עצמו בלחיצה ארוכה) |
| `component/WhyTooltip.kt` | `WhySuggestedTooltip`: "למה זה מוצע?" בלחיצה ארוכה, עם כפתור אופציונלי (הצמדה) |
| `component/Indicators.kt` | `ListeningIndicator`, `ThinkingIndicator`, `ListeningGlow`, ו-`WavyProgress` (פס התקדמות גלי שהגל בו נע רק בזמן עבודה שרצה) |
| `component/ShortcutPicture.kt` | אייקון מצויר בעיגול, כמו שמסך הבית מצייר אותו |
| `icon/OzerIcons.kt` | כ-130 אייקונים של Material Symbols כ-vector drawables, ו-`byName()` לאייקון לפי שם כלי |
| `icon/ShortcutIcon.kt` | 64 האייקונים המצוירים, למסך הבית של הטלפון ולבחירה של פעולה או אוטומציה. המשאבים שלהם נכתבים ב-`tools/icons/drawn_icons.py` |

גופנים ב-`src/main/res/font/`, והרישיונות שלהם ב-[`src/main/assets/licenses/`](src/main/assets/licenses/) (‏OFL-1.1; ‏Material
Symbols ב-Apache-2.0). הם נארזים באפליקציה, ומוצגים ב"רישיונות קוד פתוח" שבהגדרות.

## שימוש

```kotlin
OzerTheme(preset = StylePresets.Calm, darkTheme = true) {
    ResultCard(title = "כיוונתי תזכורת למחר ב־08:00.", icon = OzerIcons.Reminder, interpretation = "תזכורת · מחר 08:00")
}
```

הסגנון שהמשתמש בחר נשמר ב-`:android:data` ומיושם ב-`OzerAppTheme` של האפליקציה. בדיקות: המסכים של `:android:app`
מצולמים בכמה סגנונות (`android/app/src/test/screenshots/`).
