# tools/release: כלי השחרור

> כלי פיתוח. עודכן: 2026-12-16 · התהליך: [שחרור גרסאות](../../docs/dev/release.md) · הפורמטים: [עדכונים](../../docs/platform/updates.md#3-updatejson) ·
> רץ ב-[`release.yml`](../../.github/workflows/release.yml)

הסקריפטים ש-`release.yml` מריץ כשנדחפת תגית `v*`, ואפשר להריץ גם מקומית. Python 3.11 ומעלה, ספרייה סטנדרטית בלבד.

| קובץ | מה עושה |
|---|---|
| `version.py` | בודק שהתגית תואמת ל-`VERSION`, ומחשב versionCode, pre-release וערוץ |
| `changelog_section.py` | מוציא מ-`CHANGELOG.md` את הסעיף של גרסה אחת, להערות השחרור |
| `make_update_json.py` | כותב `catalog.json` ו-`update.json` מתוך תיקיית `dist/` (גיבובים וגדלים מחושבים) |
| `make-keys.sh` | יצירה חד-פעמית של מפתחות החתימה, מחוץ למאגר |

```bash
python3 -m unittest discover -s tools/release    # בדיקות היחידה (עם jsonschema מותקן: גם מול הסכמות)
```

## `version.py`

```bash
python3 tools/release/version.py v0.1.0-alpha.2
# tag=v0.1.0-alpha.2 · version=0.1.0-alpha.2 · base=0.1.0 · suffix=alpha.2
# versionCode=10002 · prerelease=true · channel=beta
git tag --list 'v*' | python3 tools/release/version.py v0.1.0 --tags-file -    # מוסיף previousTag=
```

- שורות `key=value`, מוכנות ל-`$GITHUB_OUTPUT`. קוד יציאה 1 אם התגית לא תקינה או לא תואמת ל-`VERSION`.
- `versionCode = MAJOR×1,000,000 + MINOR×10,000 + PATCH×100 + (alpha N | beta 30+N | rc 60+N | סופית 99)`.
  גבולות: MINOR ו-PATCH עד 99, alpha ו-beta עד 29, rc עד 38.
- `previousTag`: התגית שהערות השחרור נמדדות ממנה. לגרסה סופית: הגרסה הסופית הקודמת. ל-pre-release: התגית הקודמת, מכל סוג.

## `changelog_section.py`

```bash
python3 tools/release/changelog_section.py 0.1.0-alpha.2                   # קוד 1 אם אין סעיף כזה
python3 tools/release/changelog_section.py 0.1.0-alpha.2 --allow-missing   # pre-release: אזהרה בלבד
```

מחפש כותרת `## [0.1.0-alpha.2] - 2026-12-27` ומדפיס את הסעיף עד הכותרת `##` הבאה, בלי הכותרת עצמה.

## `make_update_json.py`

```bash
python3 tools/release/make_update_json.py \
  --version 0.1.0-alpha.2 --version-code 10002 --repo efrul/ozer-sheli \
  --apk dist/ozer-sheli-0.1.0-alpha.2.apk --signer <SHA-256 של תעודת החתימה> --min-sdk 26 \
  --packs-dir dist/packs --out-dir dist [--models models.json] [--base-url https://מראה/…]
```

- **`catalog.json`** ([סכמה](../../schemas/ozer-catalog.schema.json)): רשומה לכל `.ozpack` ב-`--packs-dir`. השדות `id`, `version`,
  `engine`, `title` (‏`name.he`) ו-`category` נקראים מ-`pack.json` שבתוך החבילה; `signed` = יש בה `SIGNATURE`.
- **`update.json`** ([סכמה](../../schemas/ozer-update.schema.json)): האפליקציה (קישור, sha256, גודל, `signer`, `minSdk`), הקישור
  ל-`catalog.json` והגיבוב שלו, ו-`models` (מתוך `--models`, ברירת מחדל: ריק).
- הקישורים מצביעים על קבצי ה-Release: `https://github.com/<repo>/releases/download/<tag>/<file>`.
- הערוץ: `beta` ל-pre-release ו-`stable` לגרסה סופית, אלא אם `--channel` אומר אחרת.
- הסקריפט בודק ש-versionCode תואם לגרסה, ושהחבילות תקינות (בלי `pack.json`, או שתי חבילות עם אותו `id`: שגיאה).

## `make-keys.sh`

פעם אחת בלבד, על מחשב מהימן, עם JDK (‏`keytool`) ו-`openssl`:

```bash
tools/release/make-keys.sh android/app/src/main/assets/keys/packs.pub    # הסודות נכתבים ל-~/ozer-sheli-keys
```

- יוצר keystore לאנדרואיד (PKCS12, ‏RSA 4096, הכינוי `ozer-release`, סיסמה אקראית), ומפתח Ed25519 לחתימת חבילות.
- הסודות נכתבים רק לתיקייה מחוץ לכל מאגר git (‏`--out-dir`). הסקריפט מסרב לדרוס קובץ קיים.
- המפתח הציבורי של החבילות (PEM) נכתב לנתיב שניתן, ונכנס למאגר ב-PR.
- בסוף מודפסות פקודות `gh secret set` לחמשת הסודות, וטביעת האצבע (SHA-256) של תעודת החתימה.
- **גיבוי:** עותק מוצפן של התיקייה, במנהל סיסמאות ובגיבוי לא מקוון. בלי ה-keystore אי אפשר לעדכן את האפליקציה לעולם.

## החוזה מול שאר המאגר

| מי | מה |
|---|---|
| `:android:app` | קורא את מאפייני Gradle ‏`ozer.signing.storeFile`, `ozer.signing.storePassword`, `ozer.signing.keyAlias`, `ozer.signing.keyPassword` וחותם בהם את `release`. בלעדיהם `assembleRelease` עדיין נבנה (לא חתום, או חתום בדיבוג) |
| `:android:app` | `-PversionSuffix=alpha.2` קובע `versionName` = הגרסה המלאה, ו-`versionCode` לפי הנוסחה. ה-CI משווה את ה-APK ל-`version.py` |
| `ozer pack` | `ozer pack skills/<pack> -o dist/packs/ [--sign-key <PEM של Ed25519>]` כותב `<id>-<version>.ozpack` עם `pack.json` (ו-`SIGNATURE` כשחותמים) |
| הסוד `OZER_PACK_SIGNING_KEY` | ה-PEM הפרטי בקידוד base64 (מה ש-`make-keys.sh` מדפיס). ה-CI מפענח אותו לקובץ זמני ומעביר ל-`--sign-key` |
| `packs.pub` | PEM ‏(SubjectPublicKeyInfo) של Ed25519. המפתח הגולמי הוא 32 הבתים האחרונים של ה-DER |
