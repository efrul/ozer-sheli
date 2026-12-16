# Builtins a pack can call

Snapshot of `docs/skills-system/builtins.md` for engine 0.1. Inside the repo, that file and `ozer validate` are the
truth: a `run.builtin` or `steps[].call` with an unknown id fails validation. A builtin's id can also be used directly
as a tool id in `steps` when no tool wraps it.

Pure builtins run anywhere, including the `ozer` CLI. Platform builtins need the Android app; in the CLI they run as
dry-run stubs.

## Calculation and matching (pure)

| Id | Args | Returns | Since |
|---|---|---|---|
| `calc.evaluate` | `expression`: digits or Hebrew words (ועוד, פחות, כפול, חלקי, בחזקת, שורש) | `value`, `text` | 0.1 |
| `calc.percent` | `percent`, `of` | `value`, `text` | 0.1 |
| `text.match` | `query`, `items[]`, `limit`: fuzzy Hebrew matching | `matches[]` | 0.1 |
| `date.diff` | `from`, `to` | `days`, `text` ("עוד 12 ימים") | 0.1 |
| `date.add` | `date`, `duration` | `date` | 0.1 |
| `convert.unit` | `value`, `from`, `to` | `value`, `text` | 0.2 |
| `list.filter` | `items[]`, `where` | `items[]` | 0.2 |

## Hebrew calendar and zmanim (pure, KosherJava)

| Id | Args | Returns | Since |
|---|---|---|---|
| `hebcal.today` | – | `hebrew` ("ו׳ בטבת תשפ״ז"), `parsha`, `holiday`, `omer`, `dafYomi` | 0.1 |
| `hebcal.convert` | `date` | `hebrew` | 0.1 |
| `zmanim.get` | `which` (`candle_lighting`, `havdalah`, `sunrise`, `sunset`, `tzeit`, `chatzot`), `date` (optional) | `time`, `label` | 0.1 |
| `hebcal.next` | `event` (holiday, rosh chodesh, shabbat) | `date`, `daysLeft` | 0.2 |

Times use the saved location or the city chosen in settings (Jerusalem when none), and the Land of Israel calendar.

## The assistant's own data (platform, on-device database)

| Id | Args | Returns | Undo | Since |
|---|---|---|---|---|
| `notes.create` | `text` | `id` | yes | 0.1 |
| `notes.search` | `query` | `items[]`, `summary` | – | 0.1 |
| `reminders.create` | `text`, `when` (datetime) | `id` | yes | 0.1 |
| `reminders.list` | – | `items[]`, `summary` | – | 0.1 |
| `lists.add` | `list` (default "קניות"), `items` ("חלב, לחם וביצים" is split into items) | `added[]` | yes | 0.1 |
| `lists.remove` | `list`, `item` | `removed` | yes | 0.1 |
| `lists.show` | `list` | `items[]`, `summary` | – | 0.1 |
| `assistant.help` | – | – | – | 0.1 |
| `assistant.undo` | – | – | – | 0.1 |

## Device (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `torch.set` | `state`: `on` \| `off` | – | – | 0.1 |
| `volume.set` | `level`: 0–100 | – | – | 0.1 |
| `volume.adjust` | `direction`: `up` \| `down` | – | – | 0.1 |
| `battery.status` | – | `percent`, `charging` | – | 0.1 |
| `settings.open` | `panel`: `wifi`, `bluetooth`, `nfc`, `internet`, `volume`, `display`, `battery`, `location`, `notifications`, `apps` | – | – | 0.1 |
| `media.control` | `command`: `play`, `pause`, `next`, `previous` | – | – | 0.1 |
| `apps.open` | `app`: name or nickname as spoken | `package` | – | 0.1 |

Android 10+ doesn't let apps switch Wi-Fi, NFC or Bluetooth directly; `settings.open` shows the panel instead.

## Communication (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `contacts.find` | `query`: a name or nickname ("אמא") | `found`, `name`, `phone`, `phoneDigits`, `intl` (972…) | `android.permission.READ_CONTACTS` | 0.1 |
| `phone.dial` | `number` | – | none for the dialer; `android.permission.CALL_PHONE` for a direct call | 0.1 |

Declare every permission a builtin needs in the pack's `permissions`, or validation fails.

## Planned (don't use yet)

Ringer and do-not-disturb, brightness, SMS sending, call log, calendar events (0.2–0.3); triggers and conditions for
automations (`trigger.time.at`, `trigger.location.arrive`, `trigger.battery.below`, `condition.is_shabbat`, …) from
0.4. A pack that needs one of these should wait, or use an intent that opens the relevant app instead.
