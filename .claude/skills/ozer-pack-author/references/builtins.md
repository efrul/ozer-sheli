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
| `calc.evaluate` | `expression`: digits or Hebrew words (ועוד, פחות, כפול, חלקי, בחזקת, שורש; since 0.5 "240 פחות 15 אחוז" is 204); give the tool's param the type `expression` | `value`, `text` | 0.1 |
| `calc.percent` | `percent`, `of` | `value`, `text` | 0.1 |
| `calc.gematria` | `text` (a Hebrew word or phrase) | `value`, `word`, `text` ("שלום בגימטריה: 376"); final letters count as plain ones | 0.3 |
| `assistant.say` | `text` (optional) | `text` as given, to choose between the answers of several steps, and `nothing` (true): changes nothing. For a tool that only answers with its `say`, or as the last step of one that found nothing to do (with an `if`), so that the card is not "done" | 0.5 |
| `text.match` | `query`, `items[]`, `limit`: fuzzy Hebrew matching | `matches[]` | 0.1 |
| `date.diff` | `from`, `to` | `days`, `text` ("עוד 12 ימים") | 0.1 |
| `date.add` | `date`, `duration`, `past` (optional: a date after today is the last one before it) | `date` | 0.1 |
| `time.until` | `when` (an hour, its next one, or a date and time), `from` (optional: from an hour, not from now), `past` (optional: how long since) | `minutes`, `length`, `text` ("עד 06:00: 10 שעות ו-35 דקות.") | 0.5 |
| `time.change` | `which` (optional: `summer` or `winter`; without it the nearer) | `date`, `time`, `which`, `days`, `text` ("עוברים לשעון קיץ ביום שישי, 26 במרץ 2027, ב-02:00: השעון זז קדימה. עוד 89 ימים."). Fails in a zone without summer time | 0.5 |
| `time.now` | `city` (optional, 0.5: another place, by name or id) | `time` ("08:00"), `date`, `datetime`, `weekday` ("רביעי"), `text` ("יום רביעי, 16 בדצמבר"; with `city`: "בלונדון השעה 17:00, שעתיים פחות מכאן."), `city` | 0.1 |
| `convert.unit` | `value`, `from`, `to`: length, area (`sqm`, `dunam`, `ha`, `sqkm`, since 0.5), weight, volume (cups and spoons too), temperature, time. Since 0.5 `signed` in place of `value`, for a number below zero ("מינוס 40"), and the measures of the Sages too (`amah`, `tefach`, `kezayit`, `reviit`…), and then `to` is optional | `value`, `text`; of a measure of the Sages by each opinion with its name, and `opinions`, `said` | 0.1 |
| `list.filter` | `items[]`, `where` | `items[]` | 0.2 |

## Hebrew calendar and zmanim (pure, KosherJava)

| Id | Args | Returns | Since |
|---|---|---|---|
| `hebcal.today` | – | `hebrew` ("ו׳ בטבת תשפ״ז"), `text` (with the holiday: "כ״ה בכסלו תשפ״ז, חנוכה"; after sunset, the day that began: "ו׳ בטבת תשפ״ז, ומהשקיעה כבר ז׳ בטבת"), `weekday`, `date`, `parsha`, `holiday`, `omer`, `dafYomi`, `evening`, `tonight`, `tonightHoliday` | 0.1 |
| `hebcal.convert` | `date` | `hebrew`, `dafYomi` ("ערכין ל׳") and the other fields of `hebcal.today` for that date | 0.1 |
| `hebcal.learning` | `study` (optional: `rambam`, one chapter a day and three, `rambam1`, `rambam3`, `mishna` or `tehillim`; all of them without it, with the daf yomi), `date` (optional; today without it) | `text` (a line for each), `dafYomi`, `rambam`, `rambam3`, `mishna`, `tehillim`, `date` | 0.5 |
| `hebcal.prayer` | `part`: `tachanun`, `hallel`, `yaale` (Yaaleh Veyavo), `rain` or `all` (all that is said that day); `date` (optional) | `said` (null where customs differ), `text`, `date` | 0.5 |
| `hebcal.month` | `what`: `molad`, `levana` (when to bless the moon), `mevarchim`, `tekufa`, `leap` or `shmita` | `text`, `date` | 0.5 |
| `date.since` | `date`, or `year` alone: how long ago it was, and the age of who was born then | `days`, `years`, `age`, `text`, `date`; fails for a day that is not past | 0.5 |
| `date.month_days` | `month` (1 to 12), `year` (optional) | `days`, `text` | 0.5 |
| `hebcal.omer` | – | `day` (1–49), `text` ("היום 18 לעומר, שהם שני שבועות וארבעה ימים"), `hebrew`, `evening`; from sunset, the coming night's count; fails outside the Omer | 0.3 |
| `zmanim.get` | `which` (`candle_lighting`, `havdalah`, `sunrise`, `sunset`, `tzeit`, `chatzot`; since 0.3 also `alot`, `misheyakir`, `sof_shma`, `sof_tefila`, `mincha_gedola`, `mincha_ketana`, `plag`, `tzeit_rt`, `chatzot_layla`, `fast_start`, `fast_end`), `date` (optional), `city` (optional: Israeli city or community abroad, Hebrew name or id); since 0.5 also `event` (as in `hebcal.next`, in place of `date`), `before` / `after` (a duration), `range` (`week`: `text` has seven days), `past` (the last one there was, and how long ago) | `time`, `text` (the answer; both the Magen Avraham's and the Gra's time for `sof_shma` and `sof_tefila`), `label`, `name`, `date`, `city`, `place` (0.5: ", בחיפה" when `city` was given, else missing), `mga`, `gra` | 0.1 (new zmanim: 0.3, so a pack that offers them needs `engine: ">=0.3.0"`) |
| `hebcal.next` | `event`: `shabbat`, `rosh_chodesh`, `holiday` (the next one of any kind, the default) or a holiday id or name (`pesach`, "ל״ג בעומר"); since 0.5 also a portion of the Torah or a named Shabbat, by its id in the `parsha` list of `core.hebcal` (`noach`, `shabbat_hagadol`). `back` (since 0.5): the last one before today | `date`, `daysLeft`, `text` ("עוד 12 ימים"), `name`, `hebrew` | 0.1 |

Times use the saved location or the city chosen in settings (Jerusalem when none), and the Land of Israel calendar.

## Automations: triggers and conditions (0.4)

A `trigger` tool runs one of these to say when it fires next, or, for a device trigger, what the app listens for
(`watch`); a `condition` tool runs one to say whether it holds when the trigger fires. A pack that runs them needs
`engine: ">=0.4.0"`, and declares the permissions of the device triggers it runs. Weekday numbers are 1–7, Sunday = 1,
as a `weekdays` param gives them.

| Id | Args | Returns | Since |
|---|---|---|---|
| `trigger.time.at` | `night` (`true`: 7 to 12 are of the evening), `time`, `days` (none: every day), `date` (once, on that date), `until` (since 0.6: the hour it lasts to) | `at` (ISO-8601 with the offset), `next`, `text` ("בימי חול ב-07:00"), `nextText` ("מחר ב-07:00"), `end` with `until`; fails when it never fires again | 0.4 |
| `trigger.zmanim` | `event` (a `zmanim.get` id), `offset` (seconds or ISO-8601, negative is before) or `before` / `after` (a duration, as a `duration` param gives it), `days`, `date` (since 0.5: the zman of that date, once), `city`, `opinion` (`mga` or `gra`), `until` (since 0.6: the zman it lasts to) | as `trigger.time.at`, plus `time` and `date` of the zman itself, `name`, `event`, `city` | 0.4 |
| `trigger.every` | `every`: `30m`, `2h`, `2d`, `2w` or `3mo`, at least 10 minutes. Minutes and hours: `from` and `to` (08:00 to 22:00), `round: day` (the night too), `days`. Days, weeks and months: `time` (08:00), `start` (the date it is counted from) | as `trigger.time.at`, plus `repeats`, and `keep` (`start`): values the engine saves in the automation | 0.5 |
| `trigger.alarm` | `before` (a duration) | as `trigger.time.at`, for the phone's next alarm clock, whichever app set it; plus `repeats`, `follows: alarm`; `watch: alarm.next` when none is set | 0.5 |
| `trigger.minyan` | `prayer`, `shul` (any saved prayer without them), `before` (a duration), `days` | as `trigger.time.at`, plus what `minyanim.next` returns | 0.5 |
| `trigger.battery.below` | `percent` (1–99, default 15) | `watch: battery_low`, `percent`, `text` ("כשהסוללה יורדת ל-20%"); fires once each time the level falls to `percent` or below | 0.4 |
| `trigger.battery.above` | `percent` (1–99, default 80), `reaches` ("מגיעה ל-": under 50 it is a falling battery, as `trigger.battery.below`) | `watch: battery_high`, `percent`, `text` ("כשהסוללה עולה ל-80%"); once each time the level rises to it | 0.5 |
| `trigger.charging` | `state`: `connected` (default), `disconnected`, `full` | `watch: power`, `state`, `text` ("כשמחברים את הטלפון לטעינה") | 0.4 |
| `trigger.headphones` | `state`: `connected` (default) or `disconnected` | `watch: headphones`, `state`, `text` ("כשמחברים אוזניות"); wired, USB or Bluetooth | 0.4 |
| `trigger.bluetooth` | `state`, `kind` (`car`, `speaker`, `watch`, `headphones`), `device` (part of the device's name; wins over `kind`) | `watch: bluetooth`, `state`, `kind`, `device`, `text`, `permissions` (`BLUETOOTH_CONNECT`) | 0.4 |
| `trigger.wifi` | `state`, `network` (the network's name) | `watch: wifi`, `state`, `network`, `text`; with `network` also `permissions` (fine and background location) | 0.4 |
| `trigger.internet` | `state`: `connected` (default) or `disconnected` | `watch: internet`, `state`, `text` ("כשאין אינטרנט"), `end`; over Wi-Fi or mobile data, and gone only after 30 seconds without it | 0.5 |
| `trigger.said` | `phrase` (what is said), `also` (other ways to say it, one on a line) | `watch: said`, `phrases` (all of them), `text` (`כשאומרים "לילה טוב"`): the automation is a command, which runs when a request is one of these; fails when `phrase` has no words | 0.5 |
| `trigger.place` | `place` (`home`, `work` or the id of a place the user added, with a position saved in the settings or by `places.remember`), `state`: `arrive` (default), `leave`, or `toward`, which always fails (a phone does not know where to), `radius` (whole meters 50–10,000, default 150) | `watch: place`, `place`, `state`, `radius`, `latitude`, `longitude`, `text` ("כשמגיעים הביתה", "כשיוצאים מהעבודה"), `permissions` (fine and background location); fails with `no position saved for home` | 0.4 |
| `trigger.screen` | `state`: `unlocked` (default), `on` or `off` | `watch: screen`, `state`, `text` ("כשפותחים את הטלפון") | 0.5 |
| `trigger.app` | `app` (a name or a package), `state`: `opened` (default) or `closed` | `watch: app`, `app`, `label`, `state`, `text` ("כשפותחים את וייז"), `permissions` (usage access) | 0.5 |
| `trigger.nfc` | `tag` (optional): what the user calls it; an unknown tag gets the name when it is first tapped | `watch: nfc`, `tag`, `text`; fails with "no NFC" on a phone without it | 0.5 |
| `trigger.calendar.event` | `edge`: `start` (default) or `end`; `before` (a duration); `words` (in the event's title) | `at`, `next`, `text` ("10 דקות לפני כל אירוע ביומן"), and `title`, `start`, `end`, `location` for `{trigger.…}`; `ends` (when the event is over) | 0.5 |
| `trigger.calendar.change` | `state`: `added`, `changed` or `removed` (any without it); `words` (not with `removed`) | `watch: calendar`, these, `text` ("כשנוסף אירוע ליומן"); the event has `title` | 0.5 |
| `trigger.notification` | `kind: message` (only what somebody wrote), `from` (a person or a group), `app` (a name or a package), `words` | `watch: notification`, these, `text` ("כשמגיעה הודעה מאמא"), `permissions` (notification access), `cooldown`; the event has `from`, `message`, `chat`, `label` for `{trigger.…}` | 0.5 |
| `trigger.call` | `state`: `ringing` (default), `answered`, `ended`, `missed`, `outgoing`; `from`, `number`; `who: unknown` for a number that is not a contact's | `watch: call`, these, `text`, `permissions` (phone state; with a person also the call log and contacts) | 0.5 |
| `trigger.boot` | – | `watch: boot`, `text`: the phone has started up | 0.5 |
| `trigger.mode` | `state`: `airplane_on`, `airplane_off`, `saver_on`, `saver_off`, `silent`, `vibrate` or `normal` | `watch: mode`, `state`, `text` ("כשמצב טיסה נדלק") | 0.5 |
| `trigger.music` | `state`: `started` (default) or `stopped` | `watch: music`, `state`, `text` ("כשמתחילה להתנגן מוזיקה"), and `end` for the beginning; music, a video or a podcast in any app | 0.5 |
| `trigger.installs` | `state`: `installed` (default) or `removed` | `watch: installs`, `state`, `text` ("כשמותקנת אפליקציה"); an update is neither | 0.5 |
| `steps.wait` | `duration`: a second to a day, or `until`: a datetime of the coming week; the steps after it come then. Inside a tool's own `steps`, up to 10 seconds; fails when no step comes after it | `seconds`, `long`, `text` ("ההמשך בעוד 5 דקות.", empty for a short wait) | 0.5 |
| `steps.restore` | – | `text` ("החזרתי למה שהיה."). Puts back what the steps before it in the plan changed, also after a long wait: only what can be put back (ringer, do not disturb, volume, brightness, rotation, torch). What was changed by hand since stays. Fails when nothing was changed | 0.5 |
| `condition.time.between` | `from`, `to` (one is enough: from 22:00 is until 06:00, from before 18:00 until midnight, and `to` is from midnight), or instead `period` (`morning` 06:00–12:00, `noon` 12:00–17:00, `evening` 17:00–22:00, `night` 22:00–06:00) | `value`, `text` ("בין 22:00 ל-06:00", "בלילה") | 0.4 |
| `condition.weekday` | `days`, `day` (days by name, as a pack's list gives them: a number 1–7, `sunday`…`saturday`, `weekdays` for Sunday–Thursday, `weekend`; one day said alone is a date to a `weekdays` param) | `value`, `text` | 0.4 |
| `condition.monthday` | `day` (1–31), `to` (the last day of a range, in; over the end of the month too), or instead `period` (`start` 1–10, `middle` 11–20, `end` from 21, `last` the last day) | `value`, `text` ("ב-10 לחודש") | 0.5 |
| `condition.is_shabbat` | `city` | `value`, `text`; on Shabbat or a holiday also `until` and `name` | 0.4 |
| `condition.zmanim` | `after`, `before` (`zmanim.get` ids), or `light`: `dark` or `light`; `city`, `opinion` | `value`, `text` ("אחרי השקיעה"); after a zman of the evening holds until sunrise, after one of the day until midnight | 0.5 |
| `condition.date` | `month` (`january`…`december`, or `tishrei`…`elul`), `day` of that month (1–31), `kind`: `rosh_chodesh`, `fast`, `chol_hamoed`, `holiday_eve`, `chanukah`, `purim` or `omer`; `city`. All that are given hold | `value`, `text` ("בראש חודש") | 0.5 |

`candle_lighting` comes on the eve of every Shabbat and holiday, `havdalah` at the end of the last holy day in a row,
`fast_start` and `fast_end` on fast days, and the other zmanim every day; `days: [6]` keeps Friday's candle lighting
only. `condition.is_shabbat` holds from candle lighting until havdalah. A device trigger's `text` starts with "כש", and
the assistant asks "לשמור אוטומציה? בכל פעם שמחברים אוזניות: …": an automation that waits for an event repeats. Before
it asks, it asks for the permissions the trigger answered.

### Conditions that read the device (0.4)

Their logic is in the core, but the app reads the phone for them, so in the `ozer` CLI they only run dry: they answer
`text`, and `permissions` when the app needs one to read the phone, and no `value`, so a dry run goes on as if they
held. The assistant asks for those permissions before it saves the automation. A condition that cannot read the phone
fails ("permission <name>" when a permission would let it), and a failed condition is *not checked*: neither it nor its
negation holds, no step runs, and the user is told.

| Id | Args | Returns | Since |
|---|---|---|---|
| `condition.battery.below` | `percent` (1–99, default 15) | `value` (at `percent` or below), `level`, `text` ("כשהסוללה ב-20% או פחות") | 0.4 |
| `condition.battery.above` | `percent` (1–99, default 50) | `value` (above `percent`), `level`, `text` ("כשהסוללה מעל 50%") | 0.5 |
| `condition.charging` | – | `value` (connected to power, charging or full), `text` ("בזמן טעינה") | 0.4 |
| `condition.headphones` | – | `value` (wired, USB or Bluetooth), `text` ("כשאוזניות מחוברות") | 0.4 |
| `condition.bluetooth` | `kind` (`car`, `speaker`, `watch`, `headphones`), `device` (part of the name; wins over `kind`) | `value`, `text` ("כשהטלפון מחובר לרכב בבלוטות'"), `permissions` (`BLUETOOTH_CONNECT`) | 0.4 |
| `condition.wifi` | `network` (the network's name) | `value`, `text` ("כשהטלפון מחובר לרשת Home"); with `network` also `permissions` (fine and background location) | 0.4 |
| `condition.internet` | – | `value` (there is internet now), `text` ("כשיש אינטרנט") | 0.5 |
| `condition.ringer` | `mode`: `silent`, `vibrate` or `normal` | `value`, `text` ("במצב שקט"); vibrate is not silent | 0.4 |
| `condition.phone` | `state`: `locked`, `unlocked`, `screen_on`, `screen_off`, `call`, `music`, `airplane`, `saver`, `dnd`, `wifi_on`, `wifi_off`, `bluetooth_on` or `bluetooth_off` (the switch, not a connection) | `value`, `text` ("כשהטלפון נעול") | 0.5 |
| `condition.place` | `place` (`home`, `work` or an added place's id), `radius` (whole meters, 50–10,000, default 150) | `value`, `text` ("כשנמצאים בבית"), `permissions` (fine and background location); fails with no position saved for the place | 0.5 |
| `condition.event` | `words` (in the title of the event) | `value`, `title`, `text` ("כשיש עכשיו אירוע ביומן"), `permissions` while the phone's calendar needs one; an event without an end is an hour long, and all-day events do not count | 0.5 |
| `condition.alert` | `app` (a name or a package), `from` (a person or a group), `words`; with none of them, any notification | `value`, `text` ("כשיש התראה מוואטסאפ"), `permissions` (notification access); not ongoing ones, nor the assistant's; fails with `app not found` | 0.5 |
| `condition.app` | `app` (a name or a package) | `value` (on the screen now, also under the assistant), `text` ("כשוייז על המסך"), `permissions` (usage access); fails with `app not found` | 0.5 |

## The assistant's own data (platform, on-device database)

| Id | Args | Returns | Undo | Since |
|---|---|---|---|---|
| `notes.create` | `text` (the words before a colon become the title: "קוד הכניסה: 4821"), or `title` and `body` | `id`, `title`, `text` | yes | 0.1 |
| `notes.append` | `text`, and `note` (a title, words of the note, or "האחרון") or `id`; without either, the note edited last | `id`, `title`, `text` | yes | 0.1 |
| `notes.search` | `query`; without it (0.3): every note, the latest first, and a `summary` that counts them | `count`, `items[]`, `summary` | – | 0.1 |
| `notes.read` | `note` (the title, words from it, or "האחרון"); without it the note written last | `title`, `text`, `summary` (what to say), `count` (rows left in a checklist), `more` | – | 0.5 |
| `screen.read` | – (experimental: the screen the assistant was opened over, when "use text from screen" is on) | `text`, `numbers[]`; since 0.5 `addresses[]`, `address`, `gist` (the last line that says something) | – | 0.3 |
| `screen.capture` | – (the screenshot of the screen the assistant was opened over, when "use screenshot" is on; saved to Pictures/Screenshots) | `name`, `uri`, `text` | – | 0.5 |
| `screen.off` | – (turns the screen off; fails without root and the user's "פעולות רוט") | `text` | root | 0.5 |
| `reminders.create` | `text`, `when` (datetime, or `HH:mm` for its next occurrence); `style` (0.5: `quiet`, `sound`, `ring` or `full`, over the whole screen; default: as the settings say); to repeat, `days` (a `weekdays` value: all seven daily, Sunday–Thursday on weekdays, any other set weekly per day) or `repeat` (`daily`, `weekdays`, `weekly`, `monthly`); `day` (1–31) puts the first one on that day of the month at the time of `when` (next month once it has passed, the last day of a shorter month), so `day` with `repeat: monthly` is "on the 10th of every month" (it keeps the day: "31" is Feb 28th, then Mar 31st); `repeat: month_end` and `hebrew_month_end` (0.5) are the last day of every month, and `hebrew_monthly` is `day` of every Hebrew month, its 1st without one; `every` then says so | `id` | yes | 0.1 |
| `reminders.list` | `range`: `today`, `tomorrow`, `week` (default: today and the next 7 days) or `all` | `count`, `items[]`, `summary` (none when there are no reminders), and since 0.5 `days[]`, by which the card shows them | – | 0.1 |
| `reminders.complete` | `id` or `text` (part of the reminder), `at` (0.5, `HH:mm`: only one of that hour); none of them: the next one due. `all: true` (0.5): every one, or those of `day`. `cancel: true` (0.6): it is not to come, and one that repeats ends unless it is found by its `day`; `every`: only one that repeats | `id`, `text`; with `cancel` `told`; with `all` `count`, `text` | yes | 0.1 |
| `reminders.move` | which: as `reminders.complete`, or `which: rang` (the last one that came and was not done); to when: `in` (from now), `by` (later than it was), or `date` and `time` | `id`, `text`, `date`, `time`, `once` (a repeating one: only this time moved) | yes | 0.5 |
| `lists.add` | `list` (default "קניות"), `to` (the name of a list that there is, before `list`; 0.5), `items` ("חלב, לחם וביצים" is split into items; a quantity such as "2 חלב" or "קילו עגבניות" is kept apart from its item and shown at the side of the row) | `list`, `items[]` | yes | 0.1 |
| `lists.create` | `name`, with items after a colon ("ציוד לטיול: פנס, מפה"; 0.5) | `list`, `listId`, `created`, `items`, `text`, `ask` | yes | 0.1 |
| `lists.remove` | `list`, `item` | `removed`, `listId` | yes | 0.1 |
| `lists.all` | – | `count`, `text`, `items[]` (`name`, `detail`, `show`: the request that reads it out) | – | 0.5 |
| `lists.has` | `item`, `list`, `to` | `found`, `list`, `text` | – | 0.5 |
| `lists.clear_done` | `list` | `list`, `count`, `text` (0.5) | yes | 0.1 |
| `lists.change` | `do`: `empty`, `delete` or `rename` (with `name`); `list`, by its very name | `list`, `count`, `text` | yes | 0.5 |
| `lists.move` | `item`, `to` (made when there is none), `list` (any that has it without one) | `list`, `moved[]`, `text` | yes | 0.5 |
| `lists.show` | `list` | `items[]`, `summary` | – | 0.1 |
| `assistant.help` | `examples` (0.5: a list of `{ text, icon }`, the sentences the answer shows; without it, one sentence of each category) | `examples[]`, `summary` | – | 0.1 |
| `assistant.undo` | – | – | – | 0.1 |
| `assistant.repeat` | – | `text`: what the assistant last said or asked; fails when there is nothing yet | – | 0.3 |
| `hearing.fix` | `heard`, `meant`: from now on what is heard as `heard` in a spoken request is `meant` | `heard`, `meant`, `text`, `again` (the last request, put right; empty when it had not the word); fails when the words are the same or sound nothing alike | yes | 0.5 |
| `hearing.list` | – | `count`, `items[]` (`heard`, `meant`), `text` | – | 0.5 |
| `hearing.forget` | `word`: what is heard, or what is meant | `removed`, `text` | yes | 0.5 |

## Device (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `torch.set` | `state`: `on` \| `off` \| `toggle` | `state`, `text` (the new state, "כיביתי את הפנס.") | – | 0.1 |
| `volume.set` | `level`: 0–100 | – | – | 0.1 |
| `volume.adjust` | `direction`: `up` \| `down`; `steps` (1), or since 0.5 `by` (a percent of the whole range) | – | – | 0.1 |
| `volume.sound` | `sound`* (`ring`, `alarm`, `notification`, `call`), `direction`, `level` or `extreme` (`max`, `half`, `min`) | `level`, `text`; undoable | – | 0.5 |
| `ringer.set` | `mode`: `silent` \| `vibrate` \| `normal` | `mode`, `text` | `android.permission.ACCESS_NOTIFICATION_POLICY` | 0.2 |
| `dnd.set` | `state`: `on` \| `off` \| `toggle` | `state`, `text` | `android.permission.ACCESS_NOTIFICATION_POLICY` | 0.2 |
| `brightness.set` | `level`: 0–100, or `direction`: `up` \| `down` \| `auto`; since 0.5 with `steps` (of 15 points) or `by` (points) | `level`, `auto`, `text` | `android.permission.WRITE_SETTINGS` | 0.2 |
| `rotation.set` | `state`: `on` (default) \| `off` | `state`, `text` | `android.permission.WRITE_SETTINGS` | 0.5 |
| `screen.timeout` | `duration`: 15 seconds to 30 minutes | `seconds`, `text` | `android.permission.WRITE_SETTINGS` | 0.5 |
| `phone.vibrate` | – | – | `android.permission.VIBRATE` | 0.5 |
| `notify.show` | `text`: a notification that says it, with a sound | `text` | `android.permission.POST_NOTIFICATIONS` | 0.5 |
| `clipboard.copy` | `text` | `text` | – | 0.5 |
| `battery.status` | – | `percent`, `charging`, `text` (since 0.5; also how long is left, when Android can tell) | – | 0.1 |
| `text.size` | `change`* (`bigger`, `smaller`, `normal`) | `percent`, `text`; undoable | "modify system settings" | 0.5 |
| `screen.turn` | `way` (`wide`, `tall`; without it, the other one) | `way`, `text`; undoable | "modify system settings" | 0.5 |
| `storage.status` | – | `free`, `total` ("42 ג׳יגה"), `usedPercent`, `text` | – | 0.5 |
| `usage.time` | `app`, `day` (`today`, `yesterday`) | `minutes`, `text`, `items` (`name`, `detail`) | usage access | 0.5 |
| `bluetooth.battery` | `device`, `kind` | battery of the connected device, or of each: `name`, `percent`, `text` | `BLUETOOTH_CONNECT` | 0.5 |
| `wifi.network` | – | `connected`, `name`, `text`; no name while location is off | `ACCESS_FINE_LOCATION` | 0.5 |
| `phone.about` | `what`* (`version`, `model`, `uptime`) | `text` | – | 0.5 |
| `clipboard.read` | – (what is marked as sensitive, such as a password, is not said) | `found`, `copied`, `text` | – | 0.5 |
| `clipboard.write` | `text`* | `copied` | – | 0.5 |
| `media.latest` | `kind`* (`photo`, `screenshot`, `video`, `recording`), `share` (opens the share menu instead), `trash` (Android's own question whether to move it to the trash) | opens the newest one; `text`, `what`, `name`, `when` | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` or `READ_MEDIA_AUDIO`, by the kind: the pack declares what it needs | 0.5 |
| `history.last` | `query`, `date` | `count`, `text`, `items` (`text`, `detail`): what was asked before | – | 0.5 |
| `settings.open` | `panel`: `wifi`, `bluetooth`, `nfc`, `internet`, `volume`, `display`, `battery`, `location`, `notifications`, `apps`; since 0.5 about 40 screens (`accessibility`, `keyboard`, `language`, `vpn`, `sim`, `storage`, `developer`…), as in the list `settings_screen` of `core.device` | `panel` | – | 0.1 |
| `media.control` | `command`: `play`, `pause`, `next`, `previous` | – | – | 0.1 |
| `apps.open` | `app`: name or nickname as spoken | `package` | – | 0.1 |
| `intent.send` | `uri`: an intent as Android writes it (`intent:#Intent;…;end`) or a link; `how`: `screen` (default) \| `broadcast` \| `service`; `label`: what it is called. For steps that the app builds; a pack writes `run: { intent: … }` | `label`, `text` | – | 0.5 |
| `apps.actions` | `app` (experimental: what the app declares in its `shortcuts.xml`) | `app`, `capabilities[]` (spoken), `shortcuts[]`, `text` | – | 0.3 |

Android 10+ doesn't let apps switch Wi-Fi, NFC or Bluetooth directly; `settings.open` shows the panel instead.
`ringer.set` (silent), `dnd.set` and `brightness.set` need a special access the user grants in a settings screen; on
first use they open it and fail, so give the tool a `he.fail` that says what to approve.

## Communication (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `contacts.find` | `query`: a name or nickname ("אמא"); `limit` (1–20, default 5); since 0.3 `require: true` makes "no match" a failure, so the tool says its `he.fail`; since 0.5 `line` (`mobile`, `home`, `work`): that number of theirs, and without one, `ambiguous` with the numbers that there are | `found`, `name`, `phone`, `phoneDigits`, `intl` (972…), `ambiguous`, `text` ("לאיזה נועם? …"), `items` (rows to ask with), `card` ("יעל כהן: נייד 052-111-2222."; since 0.5) | `android.permission.READ_CONTACTS` | 0.1 |
| `phone.dial` | `number`; `direct`: `true` calls right away, `false` always opens the dialer (emergency numbers); without it the user's "חיוג ישיר" setting decides; since 0.5 `name`, for `text`, `speaker` (starts on the speaker) and `digits` ("3", pressed once it is answered) | `number`, `direct`, `action` ("התקשרתי" or "פתחתי חיוג", for `say`), `text` ("פתחתי חיוג לנועם לוי."; since 0.5) | none for the dialer; `android.permission.CALL_PHONE` for a direct call (without it the tool fails and the card asks for it) | 0.1 |
| `phone.end` | – (ends the call that goes on, or turns down the one that rings) | `done`, `text` | `android.permission.ANSWER_PHONE_CALLS`; not needed with root actions on | 0.5 |
| `phone.answer` | – (answers the call that rings) | `done`, `text` | `android.permission.ANSWER_PHONE_CALLS`; not needed with root actions on | 0.5 |
| `sms.send` | `number`, `text`, `name` (for the answer). Opens the message in the SMS app when it cannot send. `confirm: always` | `sent`, `opened`, `text` | `android.permission.SEND_SMS` | 0.3 |
| `calllog.last` | `type`: `any` (default), `missed`, `incoming`, `outgoing` | `found`, `name`, `number`, `callTo` ("לאמא"), `time`, `day`, `count`, `items`, `ask` ("לחייג לאחת מהן?", empty when there is nobody to call), `text` | `android.permission.READ_CALL_LOG` | 0.3 |
| `contacts.address` | `query` | `count`, `name`, `address` (when there is one), `items[]` (`name`, `detail`, `request`), `text`; fails without an address | – | 0.5 |
| `contacts.mail` | `query`, `optional` | `count`, `name`, `mail`, `ambiguous` (several people: no `mail`, a `question`, and `items[]` with `name`, `detail`, `request`), `text`; fails without a mail unless `optional`, and then `note` says so | – | 0.5 |
| `contacts.whatsapp` | `number`, `video` | `uri`, `type`: the row to open with `VIEW` in `com.whatsapp`; fails when the number is not there | – | 0.5 |
| `contacts.who` | `number` | `found`, `name`, `number`, `text` | – | 0.5 |
| `contacts.numbers` | `query`; `all: true` for everyone with that name in theirs, and not only the contact that is meant. No match is a failure | `count`, `name`, `text`, `items` (`name`, `detail`, `request`: a row for each number, when there are several) | `android.permission.READ_CONTACTS` | 0.5 |
| `calllog.find` | `contact` (optional, a name); `type`: `any` (default), `from`, `to`, `missed`, `unreturned` (numbers whose latest call of the last week was missed); `day`: `any` (default), `today`, `yesterday` | `found`, `count`, `name`, `number`, `callTo`, `kind`, `time`, `day`, `items` (`name`, `number`, `kind`, `time`, `day`, `calls`, `callTo`, and for a row `detail`, `icon`, `request`), `ask`, `text` | `android.permission.READ_CALL_LOG` | 0.4 |
| `events.change` | Cancels an event of the assistant's own calendar (`do: delete`), moves it (`do: move`), or makes it `longer` or `shorter`: `text` (its name; the next one), `day` and `at` (its day and hour; without a name, only when it is the only one). To move: `date` and `time`, or `by`, a duration (sooner with `do: earlier`). How long it is changes by `by`, or to `length`. Fails for an event that repeats, for one of the phone's calendars and for a time that is past. Use `confirm: always` to delete | `id`, `title`, `date`, `time`, `until`, `when` | – | 0.5 |
| `calendar.events` | `date` (optional; today without it), and since 0.5 `range` (optional: `week`, seven days from the date, `next_week`, seven days from the coming Sunday, `next_month`, the next calendar month, `two_days`, the date and the day after it, `next`, the next event, or `birthdays`, the next five birthdays that the calendar has, or `free`, when the day is free, or whether it is at `time`), and `text` (optional: looks for an event or a reminder by its name, the next one in a year or else the last one). The assistant's own calendar, and the phone's when it may be read; since 0.5 the reminders of those days too | `count` (events), `reminders`, `items` (`kind`: event, phone or reminder, `title`, `time`, `end`, `allDay`, `location`), `days`, `day`, `text` | optional: `android.permission.READ_CALENDAR`, for the phone's calendar (since 0.5; needed before) | 0.3 |
| `events.add` | A new event in the assistant's own calendar: `title`; `when`, a datetime, or a day alone for a whole-day event (use an `as_said` param, so that a Hebrew date is kept by the Hebrew calendar); `repeat`: `yearly`, `monthly`, `weekly`, `daily`. Instead of `when`: `days` (a `weekdays` param) and an optional `time`, for an event of every week, or with `repeat: none` once on the next of each; or `repeat: month_end`, `hebrew_month_end` or `hebrew_monthly` (with `day`, 1 by itself) and an optional `time`. An event with an hour may end `until` an hour or after a `length`; `before` is how long before it to remind. With `last`, a date, there is an event for each day from `when` (or from `day` of the same month, the Hebrew one with `hebrew: true`) to it, up to 31: whole days, or with the hours of `when` and `until` | `id`, `title`, `date`, `time`, `until`, `allDay`, `hebrew`, `when` ("מחר ב-10:00"), `text` ("רשמתי ביומן, מחר ב-10:00: פגישה עם רונית.") | – | 0.5 |
| `notifications.read` | `app`, `from` (who wrote: part of the title or text), `limit` (5, at most 10) | `count`, `items` (`app`, `title`, `text`, `time`), `first`, `text` ("יש 2 התראות:" and a line each) | notification access (a special access the user gives in the system settings; nothing to declare) | 0.3 |
| `notifications.aloud` | – ; reads aloud the message the automation ran on (`trigger.notification`), or the newest notification | `spoken` (false in silent mode without headphones), `from`, `text` | notification access | 0.5 |
| `speech.say` | `text`: said aloud, and the next step waits for it | `spoken`, `text`; fails with `no_voice` without a Hebrew voice | – | 0.5 |
| `compass.read` | `to` (`north`, `east`, `south`, `west`, `jerusalem`, or a town by its Hebrew name) | `heading`, `bearing`, `turn` (degrees), `text` | `android.permission.ACCESS_FINE_LOCATION`, only for a place | 0.5 |
| `assistant.voice` | `speed` (`slower`, `faster`, `normal`) or `replies` (`always`, `spoken`, `never`) | `text` | – | 0.5 |
| `notifications.reply` | `from`, `text`, `app` | `to`, `app`, `text`; `confirm: always` (it sends a message) | notification access | 0.3 |
| `notifications.latest` | `text`* | `from`, `app`, `message`, `text`, `request` (answers the newest message by name) | notification access | 0.5 |
| `notifications.clear` | – (dismisses what the user could swipe away) | `count`, `text` | notification access | 0.5 |

Declare every permission a builtin needs in the pack's `permissions`, or validation fails. A builtin that lacks a
runtime permission fails with `permission <name>`, and the answer card offers a button that asks for it.

## Stopwatch, next alarm and location (platform)

| Id | Args | Returns | Permission | Since |
|---|---|---|---|---|
| `stopwatch.start`, `stopwatch.stop`, `stopwatch.status` | – | `seconds`, `clock` ("05:12"), `text`; `started`, `stopped`, `running` | none (the ongoing notification needs `POST_NOTIFICATIONS`) | 0.3 |
| `timers.start` | `duration` (seconds), `label` | `id`, `seconds`, `until` ("14:10"), `text`; undo cancels it | none (ringing needs `POST_NOTIFICATIONS`) | 0.5 |
| `timers.stop` | `label`, `duration` (the length it was started with), `which`: `all`; none of them: the one that rings, else the only one | `stopped`, `text`; when several run and none was named, `stopped` is 0 and `items[]` (`name`, `detail`, `left`, `stop`: the request that cancels it); undo puts back what had not ended | none | 0.5 |
| `timers.change` | `do`: `add` (with `by`, a duration), `pause` or `resume`; `label` | `changed` (0 or 1), `text`; when several fit and none was named nothing changes and `text` asks; undo puts it back as it was | none | 0.5 |
| `timers.left` | `label`, `duration` | `count`, `text` ("הטיימר יצלצל בעוד 4 דקות, ב-14:10."), `items[]` when there are several | none | 0.5 |
| `places.saved` | `place`: `home`, `work`, or the id or the name of a place the user added | what is saved for it in the settings ("מקומות"): `place` (its id), `address` (as written, or "lat,lon" without one), `label` ("הבית"), `to` ("הביתה", "לסבתא"), `geo`, `point` ("lat,lon(name)", or the address), `latitude` and `longitude` when its position was saved; fails with `places.saved: none` when nothing was, and `places.saved: unknown place '…'` | none | 0.3 |
| `places.remember` | `place`: as in `places.saved`; another name is a new place | saves the phone's position now as the place's, for `trigger.place`: `place`, `label`, `added` (true for a new one), `latitude`, `longitude`, `accuracy` (meters), `text` ("שמרתי את המיקום הנוכחי בתור הבית."); fails with `no fresh position` (older than 2 minutes) or `position not precise: <meters>` (over 500); undo puts back the position before | `android.permission.ACCESS_FINE_LOCATION` | 0.4 |
| `minyanim.next` | `prayer` (`shacharit`, `mincha`, `arvit`), `shul` (id or name, or a neighborhood), `after`, `until` (hours), `date`, `before` (a duration, for `remindAt`), `count`, `last` (only the last one of its day), `lat` and `lon` (only what is within 5 km of there: the next one in each, nearest first) | the coming prayers of the user's own synagogues: `text`, `count`, `prayer`, `prayerName`, `shul`, `shulId`, `where`, `place` (for `navigate.to`), `time`, `date`, `at`, `remindAt`, `remindText`, `wakeText`, `meters`, `items`; with none, `count` is 0 and `none` says why | - | 0.5 |
| `minyanim.times` | `shul` (id or name, or a neighborhood; all without it) | `text`: the prayers as they were saved, a line for each under its synagogue, without the notes; `count`, 0 with none, and then `text` says why | - | 0.5 |
| `minyanim.add` | `prayer`, `shul`, and `time`, or `zman` (a `zmanim.get` id) with `before` or `after`; `days` (Sunday to Thursday without them); or `shul` alone | saves the prayer, and the synagogue when it is new; `shul` alone saves the synagogue: `id`, `shul`, `shulId`, `added` (false when it is there already), `text`; undo | - | 0.5 |
| `minyanim.remind` | `prayer`, `shul`, `before` (a quarter of an hour without it), `off` | a reminder before every saved prayer of those, not on Shabbat and holidays: `count`, `text`; undo | - | 0.5 |
| `minyanim.change` | `prayer`, `shul`, `time`, or `zman` with `before` or `after`; `days` | moves a saved prayer; `count` is 0 and `text` says why when none, or several, fit; undo | - | 0.5 |
| `minyanim.remove` | `prayer` (without it the whole synagogue), `shul`, `time` (which of several) | deletes: `count`, `removed`, `text`; undo | - | 0.5 |
| `media.session` | `command` (`play`, `pause`, `next`, `previous`, `stop`), `app` | without `command`: `playing`, `title`, `artist`, `app`, `text` ("מתנגן עכשיו ב-…"); with it: `done`, `app` | notification access | 0.3 |
| `media.seek` | `way`* (`forward`, `back`, `start`), `by` (duration, 30 seconds without it) | `done`, `text` | notification access | 0.5 |
| `device.toggle` | `setting` (`wifi`, `internet`, `bluetooth`, `airplane`, `location`, `dark_mode`, `battery_saver`, `nfc`, `night_light`), `on` (`on`/`off`, or `toggle` from 0.4: reads the current state and switches it over; opens the panel when it can't be read) | `via` (`secure`, `root` or `panel`), `label`, `text`. Switches it with secure settings or root when the user allowed them; otherwise opens its panel | none to declare | 0.3 |
| `setting.state` | `setting`* (of `device.toggle`, `torch`, `dnd`, `ringer`) | `known`, `on`, `text`, `label`, `change` (a request that turns it over) | – | 0.5 |
| `sound.status` | `sound` (`media`, `ring`, `alarm`, `call`) | `mode`, `level`, `text` | – | 0.5 |
| `change.hold` | `what`* (`ringer`, `dnd`, `torch`, or a setting of `device.toggle`), `value`* (`silent`, `vibrate`, `normal` for the ringer, else `on`, `off`), `duration` or `until` | `text`, `until`; puts back what was before at the end; undoable | as what it changes | 0.5 |
| `change.back` | `what`*, `to`*, `from` | the end of `change.hold`, which calls it itself; not for packs | – | 0.5 |
| `music.find` | `name`, `kind` (as said or kept: `song`, `artist`, `album`, `playlist`, `folder`), `order`, `player` | what the name is of: `kind`, or `search` (true) when only the player can tell. What the player has decides for a name alone; then the kept answer, and then it asks the tool's param `kind` | `android.permission.READ_MEDIA_AUDIO`, as `music.start` | 0.5 |
| `music.start` | `name`, `kind` (`artist`, `album`, `playlist`, `folder`), `order` (`shuffle`, `in_order`), `player` (a package) | plays it from the library that the player shows, with no screen: `done`, `kind`, `title`, `player`, `items` to choose from when several fit or none does (`name`, `detail`, `request`), `ask`, `text`. A player that shows no library is given the songs out of the phone's music files (Samsung Music) or is asked in words; a folder that it has no way to is played by another player, and `text` says so. For a `name` alone it only returns `text`, and the pack sends the name (`MEDIA_PLAY_FROM_SEARCH`) | notification access for many players; `android.permission.READ_MEDIA_AUDIO` in the pack's `permissions`, asked only for a player that hides its library | 0.5 |
| `music.library` | `kind`, `by` (an artist), `name` (is there one of that name?), `player` | `count`, `player` (another one, when the one asked shows none), `items` as above, `ask`, `text` | `android.permission.READ_MEDIA_AUDIO`, as above | 0.5 |
| `music.mode` | `mode` (`shuffle`, `in_order`, `repeat_one`, `repeat_all`), `on` (`on`/`off`), `player` | `done`, `player`, `text` | as `music.start` | 0.5 |
| `bluetooth.connect` | `device` (a name, also an English one said in Hebrew), `kind` (`headphones`, `car`, `speaker`, `watch`, and by the brand `airpods`, `buds`), `on` (`on` by default, `off`); with neither name nor kind, the only one | `done` (whether it is so now), `name`, `via` (`phone`, `panel` or `none`), `items` to choose from when several fit or none does (`name`, `detail`, `icon`, `request`), `ask`, `text`. A paired device only; from Android 11 it needs the user's root actions, and otherwise opens the Bluetooth settings | `android.permission.BLUETOOTH_CONNECT` | 0.5 |
| `bluetooth.devices` | – | `count`, `connected`, `items` as above, `ask`, `text` ("מחובר עכשיו: JBL Flip 5.") | `android.permission.BLUETOOTH_CONNECT` | 0.5 |
| `wiki.answer` | `query` (what an article is called), or `random: true` for any article | the opening of the article, from the file of Wikipedia (ZIM) that the user chose in the settings: `file` (false, and no `text`, when none was chosen), `found`, `title`, `more`, `items` when the name has several meanings (`name`, `detail`, `request`), `text` | none | 0.5 |
| `wiki.fact` | `query` (what an article is called), `what` (`born_where`, `born_when`, `died_where`, `died_when`, `buried`, `age`, `spouse`, `children`, `capital`, `population`, `language`, `area`, `height`, `length`, `founded`) | one thing that the article says: as `wiki.answer`, and `question` ("מקום הלידה של הרצל", to search the web with) | none | 0.5 |
| `wiki.next` | – | the next part of the article that `wiki.answer` opened in the last ten minutes: `open` (false, and no `text`, when none is), `title`, `more`, `text` | none | 0.5 |
| `wiki.save` | `query` | a note of what was read of that article in the last ten minutes, or of how it opens: `saved`, `id`, `title`, `file` and `items` as `wiki.answer`, `text` | none | 0.5 |
| `alarm.next` | – | `found`, `time`, `date`, `day` ("מחר"), `in` (within a day), `package`, `app`, `text` ("אין שעון מעורר מכוון." when none; not a failure); also an alarm that the assistant keeps as a reminder where there is no clock app | none | 0.3 |
| `location.here` | – | `place` (the nearest locality), `distanceKm`, `inside`, `lat`, `lon`, `geo` (`geo:` URI for a map chip), `text` | `android.permission.ACCESS_FINE_LOCATION` | 0.3 |
| `compass.read` | `toward` (a locality; optional) | `heading`, `side`, `bearing`, `text`: which way the phone faces, or where the place is from there | with `toward`: `android.permission.ACCESS_FINE_LOCATION` | 0.5 |

## Public transport (platform, Moovidos)

From the Moovidos app's data on the phone, through its query interface. Only for tools that require
`ari.moovidos.com`; the first query shows Moovidos's approval dialog.

| Id | Args | Returns | Since |
|---|---|---|---|
| `transit.departures` | `stop` (code or name), `line` (optional) | `code`, `name`, `count`, `next`, `items` (per line and direction), `departures` (per departure: `line`, `to`, `eta`, `time`, `detail`), `text` (a line per line and direction) | 0.3 |
| `transit.nearby` | `lat`, `lon` (from `location.here`) or `place`; `limit` (3); since 0.5 `line`: only stops it goes through, among the ten nearest (else it fails with `moovidos: no_line`) | `code`, `name`, `distance`, `count`, `text` | 0.3 |
| `transit.route` | `to`; `from` or `lat`, `lon`; `time`, `date`, `arrive_by` | `departure`, `arrival`, `minutes`, `transfers`, `items` (per ride), `steps` (the time line: `kind`, `time`, `title`, `line`), since 0.5 `trips` (every way found, the recommended first: `departure`, `arrival`, `minutes`, `day`, `legs`), `text` | 0.3 |
| `transit.line` | `line` | `line`, `agency`, `count`, `text` | 0.3 |
| `transit.dial` | `stop`, `line` (one, several or none for all), `direct` | `code`, `name`, `number`, `lines`, `action`; `android.permission.CALL_PHONE` for `direct` | 0.3 |

## Other apps (platform)

`app.query` asks any app that implements the inter-app query contract (`ozer-app-query/1`,
`docs/skills-system/app-query.md`) and returns its answer, offline, after the user approves the assistant in that app.

| Id | Args | Returns | Since |
|---|---|---|---|
| `app.query` | `app` (the package, written out), `type` (the query's type); any other arg goes into the query as is. To read a short list aloud: `list` (a field of the answer that holds a list), `line` (a line per item, its fields in `{{field}}`), `title`, `limit` (5, at most 20) | every field of the answer's `data`, plus `app` and `type`; with `list`, `text` (the title and a line per item) and `count`. A failure is `app.query: <error>` (`denied`, `not_found`, `rate_limited`, `not_installed`, `not_supported`, `timeout`…) | 0.3 |

```yaml
  - id: myapp.info
    kind: query
    requires: { apps: [com.example.data] }       # required: the queried app (rule app-query)
    run:
      builtin: app.query
      args:
        app: com.example.data
        type: nearby
        list: stops
        line: "{{name}}, {{distance_m}} מ׳"      # doubled braces: the item's fields, not the tool's params
        title: "התחנות הקרובות:"
    say: { he: "{result.text}", fail: "האפליקציה לא ענתה. אולי צריך לאשר את העוזר בה." }
```

`content.query` reads rows from another app's content provider, offline. The authority is written out in `uri`
(placeholders only in the path), and the user's messages, calls, contacts, calendar and settings are refused: they
have builtins of their own.

| Id | Args | Returns | Since |
|---|---|---|---|
| `content.query` | `uri` (`content://<authority>/…`), `projection`, `selection`, `args`, `sort` (passed to the provider), `where` (column → value, filtered on the assistant's side, since some providers ignore `selection`), `limit` (5, at most 50), `require` (`true`: no row is a failure), `line`, `title` | `authority`, `count`, `rows`, `first` (`{result.first.steps}`), `text`. A failure is `content.query: not_found`, `denied` or `bad_request` | 0.3 |

A tool that passes what it read from another app on to an intent needs `confirm: always`.

## Planned (don't use yet)

Arriving at or leaving a place (`trigger.location.arrive`, `trigger.location.leave`) later in 0.4. A pack that needs one
of these should wait, or use an intent that opens the relevant app instead.
