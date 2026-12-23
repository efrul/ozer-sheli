# Driving other apps with intents

Snapshot of `docs/skills-system/android-intents.md` (engine 0.3). Use an intent when another installed app owns the
capability: the assistant never needs network access or the app's credentials, and the user sees the result in the
app itself.

## Contents

1. How the engine runs an intent
2. Finding an app's intents and deep links
3. Catalog of known intents
4. Passing complex params
5. Checklist

## 1. How the engine runs an intent

1. Placeholders in `data`, `extras` and `type` are filled in (with filters such as `|url` and `|digits`).
2. `resolveActivity` checks that something handles it. If not (app missing, link not supported), the engine tries the
   tools in `fallback`, in order.
3. Without a `package`, if several apps can handle it, the user's preferred app for that need is used
   (settings, e.g. "navigation: Waze"), otherwise Android shows a chooser.
4. Every intent is started with `FLAG_ACTIVITY_NEW_TASK`; URI grants are added explicitly.

The assistant keeps an index of installed apps (labels in Hebrew and English, nicknames such as "וייז" and "ווצאפ",
and which known intents each app handles), so `requires.apps` / `requires.anyApp` and `apps.open` work without you
listing every spelling.

## 2. Finding an app's intents and deep links

Work from the most to the least reliable source:

1. **The app's own documentation** of deep links or URL schemes (Waze, Google Maps, WhatsApp click-to-chat, Spotify
   URIs). Documented links are the ones that survive app updates.
2. **Standard Android intents** the app declares (`SET_ALARM`, `WEB_SEARCH`, `MEDIA_PLAY_FROM_SEARCH`, `SENDTO`,
   `ACTION_SEARCH` with a `package`). Many apps support them without documenting it.
3. **Its web URLs.** Apps with verified App Links open their own `https://` URLs (`youtube.com/results?search_query=…`).
   An `https` link with a `package` works when the app is installed, and the same link without `package` makes a good
   browser fallback.
4. **What the installed app declares**, on a phone with USB debugging:

   ```bash
   adb shell dumpsys package com.example.app | sed -n '/Activity Resolver Table/,/Receiver Resolver Table/p'
   adb shell cmd package query-activities --brief -a android.intent.action.VIEW -d 'https://example.com/path'
   adb shell am start -a android.intent.action.VIEW -d 'example://search?q=test' -p com.example.app
   ```

   The first shows each activity's actions, schemes, hosts and paths; the second asks which app would handle a given
   link; the third tries it for real. Undocumented links can change in any app update, so always give such a tool a
   `fallback`.

Test the final intent with `am start` (or by running the pack on a phone) before writing examples: a pack whose
intent does nothing still passes `ozer test`, because matching and launching are tested separately.

## 3. Catalog of known intents

| Need | Intent | Notes |
|---|---|---|
| Alarm | `android.intent.action.SET_ALARM` + `android.intent.extra.alarm.HOUR` / `MINUTES` (int), `MESSAGE`, `DAYS`, `SKIP_UI` (bool) | permission `com.android.alarm.permission.SET_ALARM` |
| Timer | `android.intent.action.SET_TIMER` + `android.intent.extra.alarm.LENGTH` (int seconds), `SKIP_UI` | same permission |
| Show alarms | `android.intent.action.SHOW_ALARMS` | |
| Calendar event | `android.intent.action.INSERT`, data `content://com.android.calendar/events`, type `vnd.android.cursor.dir/event`, extras `title`, `beginTime` (long ms) | opens the editor; no permission. Set the type: an app cannot always see the calendar provider to resolve it |
| Dial | `android.intent.action.DIAL`, data `tel:{number|digits}` | no permission; `CALL` needs `CALL_PHONE` |
| SMS | `android.intent.action.SENDTO`, data `smsto:{number|digits}`, extra `sms_body` | opens the composer |
| Email | `android.intent.action.SENDTO`, data `mailto:{to}?subject={subject|url}&body={body|url}` | |
| Waze | `VIEW https://waze.com/ul?q={place.query|url}&navigate=yes`; `ll=lat,lon`; `favorite=home\|work` | package `com.waze` |
| Google Maps | `VIEW google.navigation:q={place.query|url}&mode=d\|w\|b\|l`; `VIEW geo:0,0?q={place.query|url}` | package `com.google.android.apps.maps`; `geo:` works with any maps app |
| Google Maps route | `VIEW https://www.google.com/maps/dir/?api=1&origin={a.query|url}&destination={b.query|url}&travelmode=driving\|walking\|bicycling\|transit&dir_action=navigate` | without `origin`: from the current location; offline only by car, inside a downloaded area |
| Organic Maps | `VIEW geo:0,0?q={place.query|url}` (search), `NAVIGATE geo:…`, `om://`, `https://omaps.app/…` | package `app.organicmaps`; no `google.navigation:`; a text destination opens search (routes need coordinates) |
| OsmAnd | `VIEW geo:0,0?q={place.query|url}` (search), `google.navigation:`, `osmand.api://` | packages `net.osmand.plus`, `net.osmand` |
| Moovit | `VIEW moovit://directions?dest_lat=…&dest_lon=…&dest_name=…&auto_run=true` | needs coordinates (saved places only) |
| Moovidos (offline transit) | `VIEW moovidos://route?to={place.query|url}` (also `from=`, `time=HH:MM`, `date=yyyyMMdd`, `arrive_by=1`), `moovidos://stop/{code}`, `moovidos://line/{line}`, `moovidos://search?q={query|url}`; `geo:0,0?q={place.query|url}` for stops near a place | package `ari.moovidos.com`; places as Hebrew text, no coordinates or network needed |
| WhatsApp | `VIEW https://wa.me/{c.intl}?text={text|url}`; `https://wa.me/?text=…` lets the user pick | package `com.whatsapp`; international number without `+` |
| Telegram | `VIEW tg://resolve?domain={user}`; `https://t.me/{user}` | |
| Play from search | `android.media.action.MEDIA_PLAY_FROM_SEARCH` + extras `query`, `android.intent.extra.focus` (`vnd.android.cursor.item/*`) | support varies between apps: Samsung Music plays, Musicolet loads without playing, jetAudio only opens its song list; always set `package` |
| Search in an app | `android.intent.action.SEARCH` + extra `query`, with `package` | e.g. YouTube `com.google.android.youtube` |
| Web search | `android.intent.action.WEB_SEARCH` + extra `query` | fallback: `VIEW https://www.google.com/search?q={query|url}` |
| Camera | `android.media.action.STILL_IMAGE_CAMERA`, `android.media.action.VIDEO_CAMERA` | `IMAGE_CAPTURE` returns a photo to its caller: not for an assistant |
| Selfie | `STILL_IMAGE_CAMERA` + `android.intent.extras.CAMERA_FACING` (int 1), `android.intent.extras.LENS_FACING_FRONT` (int 1), `android.intent.extra.USE_FRONT_CAMERA` (bool), `com.google.assistant.extra.USE_FRONT_CAMERA` (bool) | unofficial: camera apps know some, or none |
| Voice recording | `MediaStore.Audio.Media.RECORD_SOUND_ACTION` (`android.provider.MediaStore.RECORD_SOUND`) | not every recorder app accepts it; the Android 9 AOSP image has no handler |
| Settings panels | `android.settings.panel.action.WIFI`, `…INTERNET_CONNECTIVITY`, `…NFC`, `…VOLUME`; `android.settings.BLUETOOTH_SETTINGS`, `android.settings.LOCATION_SOURCE_SETTINGS` | the builtin `settings.open` already wraps these |

**Third-party apps tried on a phone (2026-12-18 and 2026-12-20).** Undocumented links can change in an app update, so give these tools a
`fallback`. Details, including what did not work: `docs/research/app-integrations.md` in the repository.

| App | Need | Intent | Result |
|---|---|---|---|
| Samsung Music | play, pause, next, previous | `target: broadcast`, action `com.sec.android.app.music.musicservicecommand.play` (or `pause`, `togglepause`, `playnext`, `playprevious`), package `com.sec.android.app.music` | worked |
| Samsung Music | song by name | `android.media.action.MEDIA_PLAY_FROM_SEARCH` + `query`, package `com.sec.android.app.music` | worked; an album name plays the album |
| ColorNote | new note | `android.intent.action.SEND`, type `text/plain`, `android.intent.extra.SUBJECT` (title), `android.intent.extra.TEXT`, package `com.socialnmobile.dictapps.notepad.color.note` | worked; saved at once, no further tap |
| AnkiDroid | new card | `org.openintents.action.CREATE_FLASHCARD` + `SOURCE_TEXT`, `TARGET_TEXT`, package `com.ichi2.anki` | worked; saved only when the user taps save |
| AnkiDroid | review | `VIEW` without data, package `com.ichi2.anki` | worked |
| Google Translate | translate text | `android.intent.action.PROCESS_TEXT`, type `text/plain`, `android.intent.extra.PROCESS_TEXT`, `android.intent.extra.PROCESS_TEXT_READONLY` (bool), package `com.google.android.apps.translate` | worked; floating translation window |
| Google Translate | translate into a given language | `VIEW https://translate.google.com/m/translate?sl={from}&tl={to}&q={text|url}` (`auto`, `en`, `iw`), same package | worked; Google does not document it |
| Sefaria | open a source | `VIEW https://www.sefaria.org/{ref}` (e.g. `Berakhot.2a`, `Psalms.20`, `Genesis.1.3`), package `org.sefaria.sefaria` | worked; a Hebrew name only with a network |
| Sefaria | search | `VIEW https://www.sefaria.org/search?q={query|url}`, same package | worked |
| Pardes | search | `VIEW zayit://search?q={query|url}`, package `io.github.efrul.pardes` | worked |
| Pardes | open a source | `io.github.efrul.pardes.action.OPEN_REF` + `zayit://ref/{ref}` (e.g. `Genesis.23`, `Shabbat.31b`), same package | worked, from version 0.10.5 |
| Pardes | open any book | same action + `zayit://ref/{source|url}`, the words in Hebrew ("רמב״ם הלכות שבת פרק ב"), same package | worked, from version 0.10.5 |
| Moovidos | bus line | `VIEW moovidos://line/{line}` | worked |
| Google Maps | time and distance | `VIEW https://maps.google.com/maps?saddr={from|url}&daddr={to|url}&dirflg=d` (no `saddr`: from here), package `com.google.android.apps.maps` | worked, also without a network in a downloaded area; the documented `maps/dir/?api=1` does not open without one |
| Google Maps | navigate without toll roads | `VIEW google.navigation:q={place|url}&avoid=t`, same package | worked, also without a network |
| Organic Maps | a point with a name | `VIEW geo:0,0?q={lat},{lon}({name})`, package `app.organicmaps` | worked, without a network |
| OsmAnd | record a track | `VIEW osmand.api://start_gpx_rec`, `stop_gpx_rec` | without its "Trip recording" plugin the request is dropped in silence |
| MacroDroid | run a macro | `VIEW macrodroid://googleassistactions?macro={name|url}` | accepted; no real macro was run |
| LibrePods | noise control | action `me.kavishdevar.librepods.SET_ANC_MODE` + `mode` (`off`, `anc`, `adaptive`, `transparency`), package `me.kavishdevar.librepods` | not run |

Shortcuts of other apps are listed with their intents by `adb shell dumpsys shortcut`. Many target an exported activity
without a matching filter: since engine 0.3.0, reach those with `component: <package>/<class>` in `run.intent` (written
out, exported components only; the pack's `engine` starts at `>=0.3.0`).

## 4. Passing complex params

- **Contact → number:** call `contacts.find` in `steps` (`as: c`), then use `{c.phone}`, `{c.phoneDigits}` or
  `{c.intl}` (972541234567, for WhatsApp). Add `if: "c.found"` to the next step.
- **Place:** free text goes to the app as a query (`q={destination.query|url}`). Converting addresses to coordinates
  offline is out of scope, so apps that need coordinates (Moovit) only work with saved places.
- **Time:** `time` gives `{t.hour}` and `{t.minute}` (use `{ int: "…" }` extras); `datetime` gives
  `{w.epochMillis}` for apps that take milliseconds (`{ long: "…" }`).
- **Text in URLs:** always `|url`. Phone numbers in URIs: `|digits`.

## 5. Checklist

- [ ] `requires.apps` or `requires.anyApp` names the app(s); `package` set when the link is app-specific.
- [ ] A `fallback` exists (another app, a `geo:` or `https:` link, or the web).
- [ ] Every placeholder in a URL is `|url`-encoded.
- [ ] Extras have the right type (`int`, `long`, `bool`), or the target app ignores them.
- [ ] The intent was tried on a phone with `adb shell am start …`, or you said it wasn't.
- [ ] `confirm: always` if the target app would send or delete something without a further tap.
