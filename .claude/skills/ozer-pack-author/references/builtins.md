# Builtins a pack can call

Snapshot of `docs/skills-system/builtins.md` for engine 0.4. Inside the repo, that file and `ozer validate` are the
truth: a `run.builtin` or `steps[].call` with an unknown id fails validation. A builtin's id can also be used directly
as a tool id in `steps` when no tool wraps it.

**Since** is the first app version that has the builtin. A pack that runs it (in `run.builtin` or a step) starts its
`engine` range there: `ringer.set` is 0.2, so `engine: ">=0.2.0"`. Otherwise the updater offers the pack to older apps,
where the tool fails, and `ozer validate` rejects it (`engine-builtin`). A tool that lists the builtin in
`requires.builtins` is exempt, because older apps leave that tool out.

Pure builtins run anywhere, including the `ozer` CLI. Platform builtins need the Android app; in the CLI they run as
dry-run stubs.

## Calculation and matching (pure)

| Id | Args | Returns | Since |
|---|---|---|---|
| `calc.evaluate` | `expression`: digits or Hebrew words (ועוד, פחות, כפול, חלקי, בחזקת, שורש); give the tool's param the type `expression` | `value`, `text` | 0.1 |
| `calc.percent` | `percent`, `of` | `value`, `text` | 0.1 |
| `calc.gematria` | `text` (a Hebrew word or phrase) | `value`, `word`, `text` ("שלום בגימטריה: 376"); final letters count as plain ones | 0.3 |
| `text.match` | `query`, `items[]`, `limit`: fuzzy Hebrew matching | `matches[]` | 0.1 |
| `date.diff` | `from`, `to` | `days`, `text` ("עוד 12 ימים") | 0.1 |
| `date.add` | `date`, `duration` | `date` | 0.1 |
| `time.now` | – | `time` ("08:00"), `date`, `datetime`, `weekday` ("רביעי"), `text` ("יום רביעי, 16 בדצמבר") | 0.1 |
| `convert.unit` | `value`, `from`, `to`: length, weight, volume (cups and spoons too), temperature, time | `value`, `text` | 0.1 |
| `list.filter` | `items[]`, `where` | `items[]` | 0.2 |

## Hebrew calendar and zmanim (pure, KosherJava)

| Id | Args | Returns | Since |
|---|---|---|---|
| `hebcal.today` | – | `hebrew` ("ו׳ בטבת תשפ״ז"), `text` (with the holiday: "כ״ה בכסלו תשפ״ז, חנוכה"; after sunset, the day that began: "ו׳ בטבת תשפ״ז, ומהשקיעה כבר ז׳ בטבת"), `weekday`, `date`, `parsha`, `holiday`, `omer`, `dafYomi`, `evening`, `tonight`, `tonightHoliday` | 0.1 |
| `hebcal.convert` | `date` | `hebrew`, `dafYomi` ("ערכין ל׳") and the other fields of `hebcal.today` for that date | 0.1 |
| `hebcal.omer` | – | `day` (1–49), `text` ("היום 18 לעומר, שהם שני שבועות וארבעה ימים"), `hebrew`, `evening`; from sunset, the coming night's count; fails outside the Omer | 0.3 |
| `zmanim.get` | `which` (`candle_lighting`, `havdalah`, `sunrise`, `sunset`, `tzeit`, `chatzot`; since 0.3 also `alot`, `misheyakir`, `sof_shma`, `sof_tefila`, `mincha_gedola`, `mincha_ketana`, `plag`, `tzeit_rt`, `chatzot_layla`, `fast_start`, `fast_end`), `date` (optional), `city` (optional: Israeli city or community abroad, Hebrew name or id) | `time`, `text` (the answer; both the Magen Avraham's and the Gra's time for `sof_shma` and `sof_tefila`), `label`, `name`, `date`, `city`, `mga`, `gra` | 0.1 (new zmanim: 0.3, so a pack that offers them needs `engine: ">=0.3.0"`) |
| `hebcal.next` | `event`: `shabbat`, `rosh_chodesh`, `holiday` (the next one of any kind, the default) or a holiday id or name (`pesach`, "ל״ג בעומר") | `date`, `daysLeft`, `text` ("עוד 12 ימים"), `name`, `hebrew` | 0.1 |

Times use the saved location or the city chosen in settings (Jerusalem when none), and the Land of Israel calendar.

## Automations: triggers and conditions (pure, 0.4)

A `trigger` tool runs one of these to say when it fires next; a `condition` tool runs one to say whether it holds when
the trigger fires. A pack that runs them needs `engine: ">=0.4.0"`. Weekday numbers are 1–7, Sunday = 1, as a
`weekdays` param gives them.

| Id | Args | Returns | Since |
|---|---|---|---|
| `trigger.time.at` | `time`, `days` (none: every day), `date` (once, on that date) | `at` (ISO-8601 with the offset), `next`, `text` ("בימי חול ב-07:00"), `nextText` ("מחר ב-07:00"); fails when it never fires again | 0.4 |
| `trigger.zmanim` | `event` (a `zmanim.get` id), `offset` (seconds or ISO-8601, negative is before) or `before` / `after` (a duration, as a `duration` param gives it), `days`, `city`, `opinion` (`mga` or `gra`) | as `trigger.time.at`, plus `time` and `date` of the zman itself, `name`, `event`, `city` | 0.4 |
| `condition.time.between` | `from`, `to`, or instead `period` (`morning` 06:00–12:00, `noon` 12:00–17:00, `evening` 17:00–22:00, `night` 22:00–06:00) | `value`, `text` ("בין 22:00 ל-06:00", "בלילה") | 0.4 |
| `condition.weekday` | `days`, `day` (days by name, as a pack's list gives them: a number 1–7, `sunday`…`saturday`, `weekdays` for Sunday–Thursday, `weekend`; one day said alone is a date to a `weekdays` param) | `value`, `text` | 0.4 |
| `condition.is_shabbat` | `city` | `value`, `text`; on Shabbat or a holiday also `until` and `name` | 0.4 |

`candle_lighting` comes on the eve of every Shabbat and holiday, `havdalah` at the end of the last holy day in a row,
`fast_start` and `fast_end` on fast days, and the other zmanim every day; `days: [6]` keeps Friday's candle lighting
only. `condition.is_shabbat` holds from candle lighting until havdalah.

## The assistant's own data (platform, on-device database)

| Id | Args | Returns | Undo | Since |
|---|---|---|---|---|
| `notes.create` | `text` | `id` | yes | 0.1 |
| `notes.search` | `query` | `items[]`, `summary` | – | 0.1 |
| `reminders.create` | `text`, `when` (datetime, or `HH:mm` for its next occurrence); to repeat, `days` (a `weekdays` value: all seven daily, Sunday–Thursday on weekdays, any other set weekly per day) or `repeat` (`daily`, `weekdays`, `weekly`, `monthly`); `day` (1–31) puts the first one on that day of the month at the time of `when` (next month once it has passed, the last day of a shorter month), so `day` with `repeat: monthly` is "on the 10th of every month" (it keeps the day: "31" is Feb 28th, then Mar 31st) | `id` | yes | 0.1 |
| `reminders.list` | `range`: `today`, `tomorrow`, `week` (default: today and the next 7 days) or `all` | `count`, `items[]`, `summary` (none when there are no reminders) | – | 0.1 |
| `reminders.complete` | `id` or `text` (part of the reminder); neither: the next one due | `id`, `text` | yes | 0.1 |
| `lists.add` | `list` (default "קניות"), `items` ("חלב, לחם וביצים" is split into items) | `added[]` | yes | 0.1 |
| `lists.remove` | `list`, `item` | `removed` | yes | 0.1 |
| `lists.show` | `list` | `items[]`, `summary` | – | 0.1 |
| `assistant.help` | – | – | – | 0.1 |
| `assistant.undo` | – | – | – | 0.1 |
| `assistant.repeat` | – | `text`: what the assistant last said or asked; fails when there is nothing yet | – | 0.3 |

## Device (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `torch.set` | `state`: `on` \| `off` | – | – | 0.1 |
| `volume.set` | `level`: 0–100 | – | – | 0.1 |
| `volume.adjust` | `direction`: `up` \| `down` | – | – | 0.1 |
| `ringer.set` | `mode`: `silent` \| `vibrate` \| `normal` | `mode`, `text` | `android.permission.ACCESS_NOTIFICATION_POLICY` | 0.2 |
| `dnd.set` | `state`: `on` \| `off` \| `toggle` | `state`, `text` | `android.permission.ACCESS_NOTIFICATION_POLICY` | 0.2 |
| `brightness.set` | `level`: 0–100, or `direction`: `up` \| `down` \| `auto` | `level`, `auto`, `text` | `android.permission.WRITE_SETTINGS` | 0.2 |
| `battery.status` | – | `percent`, `charging` | – | 0.1 |
| `settings.open` | `panel`: `wifi`, `bluetooth`, `nfc`, `internet`, `volume`, `display`, `battery`, `location`, `notifications`, `apps` | – | – | 0.1 |
| `media.control` | `command`: `play`, `pause`, `next`, `previous` | – | – | 0.1 |
| `apps.open` | `app`: name or nickname as spoken | `package` | – | 0.1 |

Android 10+ doesn't let apps switch Wi-Fi, NFC or Bluetooth directly; `settings.open` shows the panel instead.
`ringer.set` (silent), `dnd.set` and `brightness.set` need a special access the user grants in a settings screen; on
first use they open it and fail, so give the tool a `he.fail` that says what to approve.

## Communication (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `contacts.find` | `query`: a name or nickname ("אמא"); `limit` (1–20, default 5); since 0.3 `require: true` makes "no match" a failure, so the tool says its `he.fail` | `found`, `name`, `phone`, `phoneDigits`, `intl` (972…) | `android.permission.READ_CONTACTS` | 0.1 |
| `phone.dial` | `number` | – | none for the dialer; `android.permission.CALL_PHONE` for a direct call | 0.1 |

Declare every permission a builtin needs in the pack's `permissions`, or validation fails.

## Planned (don't use yet)

SMS sending, call log, calendar events (0.2–0.3); triggers and conditions that read the device
(`trigger.location.arrive`, `trigger.battery.below`, `condition.charging`, …) later in 0.4. A pack that needs one of
these should wait, or use an intent that opens the relevant app instead.
