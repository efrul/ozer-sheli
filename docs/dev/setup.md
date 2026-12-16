# סביבת פיתוח

> עודכן: 2026-12-16

## דרישות

| מה | גרסה | הערות |
|---|---|---|
| JDK | 21 | Temurin או כל הפצה אחרת. Gradle עצמו נטען דרך ה-wrapper |
| Android SDK | platform 37.1, build-tools 36.1.0 | ה-compileSdk הוא 37.1, כי הספריות בקטלוג דורשות אותו (AGP מתקין אותו אם חסר). ה-targetSdk נשאר 36 |
| Android Studio | 2026.x (אופציונלי) | הפרויקט נבנה גם בלי, משורת הפקודה |
| Python | 3.11+ | בדיקת התיעוד (`tools/docs-check`), כלי השחרור (`tools/release`) ו-`tools/nlu-eval` |
| Node.js | 20+ (אופציונלי) | רק לבניית סקיצות העיצוב ב-`design/tools` |

### התקנת ה-SDK משורת הפקודה

```bash
android --sdk="$ANDROID_HOME" sdk install platform-tools platforms/android-36 build-tools/36.1.0
```

כלי `android` הוא כלי ה-CLI החדש של Android (מחליף את `sdkmanager`). אחר כך:

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
```

## פקודות שימושיות

| פקודה | מה עושה |
|---|---|
| `./gradlew check` | כל הבדיקות והניתוח הסטטי (ליבה, חבילות, אנדרואיד) |
| `./gradlew :core:nlu:test` | בדיקות של מודול אחד |
| `./gradlew :android:app:assembleDebug` | בניית APK לדיבוג |
| `./gradlew :android:app:verifyRoborazziDebug` | השוואת צילומי מסך |
| `./gradlew :android:app:recordRoborazziDebug` | עדכון צילומי המסך (אחרי שינוי עיצוב מכוון) |
| `./gradlew :tools:cli:installDist` | בניית `ozer` אל `tools/cli/build/install/ozer/bin/ozer` |
| `./gradlew ktlintFormat` | עיצוב קוד אוטומטי |

## `ozer` משורת הפקודה

```bash
alias ozer="$PWD/tools/cli/build/install/ozer/bin/ozer"
ozer validate skills/                 # כל החבילות
ozer test skills/notes                # הבדיקות של חבילה אחת
ozer run "תזכיר לי מחר בשמונה לקנות חלב"
ozer pack skills/notes -o dist/       # אריזה ל-.ozpack
```

## הרצה על מכשיר או אמולטור

- **מכשיר:** `./gradlew :android:app:installDebug`, ואז: הגדרות → אפליקציות → אפליקציות ברירת מחדל → עוזר דיגיטלי.
- **אמולטור מקומי:** דורש KVM (לינוקס) או Hypervisor (מק/ווינדוס). תמונת מערכת `system-images;android-36;google_apis;x86_64`.
- **בלי אמולטור:** ה-CI מריץ את ה-APK ב-APK-Runner ומחזיר צילומי מסך. ראו [testing.md](testing.md#4-הרצה-אמיתית-apk-runner).

## מבנה הקוד

ראו [מפת הפרויקט](../PROJECT_MAP.md).
