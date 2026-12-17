# ADR-0002: Kotlin, Jetpack Compose ו-Material 3 Expressive

- **סטטוס:** התקבלה
- **תאריך:** 2026-12-16

## הקשר

העוזר צריך שילוב עמוק עם אנדרואיד: `VoiceInteractionService`, ווידג'טים, אריחים, התראות, `RecognitionService`.
העיצוב צריך להיות Material 3 עדכני (Expressive), עם עברית מלאה מימין לשמאל.

## החלטה

- **שפה:** Kotlin 2.5. **ממשק:** Jetpack Compose (BOM 2026.12.00), `material3` 1.5.0 עם רכיבי M3 Expressive.
- **ווידג'טים:** Jetpack Glance 1.2.0.
- **minSdk 26** (אנדרואיד 8.0), **targetSdk 36**, compileSdk 36. מעבר ל-37 אחרי בדיקות השמע של אנדרואיד 17.
- **בנייה:** Gradle 9 עם AGP 9 (Kotlin מובנה), ו-version catalog (`gradle/libs.versions.toml`).

## השלכות

- גישה ישירה לכל API של אנדרואיד, בלי גשר.
- רכיבי Expressive שעדיין ניסיוניים (`LoadingIndicator`, `MaterialShapes`) עטופים ב-`designsystem`, כדי שאפשר יהיה להחליף אותם.
- minSdk 26 מאפשר `java.time` ו-KosherJava בלי desugaring.

## חלופות שנשקלו

| חלופה | למה לא |
|---|---|
| Flutter | שילוב עם VIS, Glance ושירותי מערכת דורש הרבה קוד native ממילא; M3 Expressive מגיע אליו באיחור |
| Views + XML | לא מקבל את רכיבי Expressive החדשים, ופיתוח איטי יותר |
| Compose Multiplatform | אין כרגע צורך ב-iOS או בדסקטופ; הליבה ממילא Kotlin טהור וניתנת להעברה |
