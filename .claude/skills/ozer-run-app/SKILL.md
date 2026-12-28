---
name: ozer-run-app
description: Run the Ozer Sheli app in this session with APK-Runner, in Robolectric (a simulated Android 14 on the JVM), with no computer, phone or emulator — open it, type Hebrew requests into the command bar, check each answer, take screenshots. Use it to check a change users can see or feel, to reproduce a bug someone reported in the app, before every release (on the release APK), and whenever the repo owner asks to see the app running or for screenshots of it.
---

# Running the app in a session

The repo owner usually has no computer or phone at hand, so the app is checked here: `tools/apk-run/run.sh` runs the
APK with [APK-Runner](https://github.com/nochem-fm/APK-Runner-tool) in Robolectric. It types each request of a scenario
file into the command bar, checks the answer and takes screenshots, in seconds per request. Details:
`docs/dev/testing.md` §4 and `tools/apk-run/README.md`.

## 1. Run it

```bash
tools/apk-run/run.sh                    # debug APK (built first), tools/apk-run/typed-requests.json
tools/apk-run/run.sh --release          # the release APK, shrunk by R8: required before every release
tools/apk-run/run.sh --scenarios /path/to/my.json
tools/apk-run/run.sh --smoke            # open and explore only
```

- The first run fetches APK-Runner at a pinned commit into `~/.cache/apk-runner-tool` and downloads about 0.6 GB. A
  tool call may be cut after a few minutes: run it in the background and wait for it rather than in the foreground.
- Building the APK is most of the time. To run an APK CI already built, download the `app-debug` artifact of the
  branch's latest CI run (`gh api repos/efrul/ozer-sheli/actions/runs/<id>/artifacts`, then `.../artifacts/<id>/zip`) and
  pass it with `--apk`.

## 2. Read the results

- The last lines name the report folder: read `report.txt` first, then open every `screens/*.png` and look at it.
- `RESULT: N pass, M fail` and the exit status: every scenario in `typed-requests.json` must pass, and a failure is
  real until shown otherwise. The alarm scenario needs a clock app, which Robolectric lacks, so it lives in
  `tools/apk-run/emulator-only.json`, for an emulator or a phone.
- Send the owner the screenshots that show the change (`SendUserFile`), and say plainly what was simulated: "ran in a
  simulation of Android 14 (Robolectric)". Never call it a test on a device or a phone.
- `could not read the Compose semantics tree` on the release APK means R8 removed the Compose members APK-Runner reads:
  check the rules at the end of `android/app/proguard-rules.pro`.

## 3. Write a scenario

One scenario per request, each starting with `launch_main`. Compose elements are found by `text`, by `desc` (their
content description) or by `id` (a `testTag`), so give a new control a content description before writing a step for
it.

```json
{"name": "typed note", "steps": [
  {"op": "launch_main"},
  {"op": "click", "text": "מה לעשות?"},
  {"op": "set_text", "desc": "הקלדת בקשה", "value": "תרשום פתק לקנות פרחים"},
  {"op": "click", "desc": "שליחה"},
  {"op": "assert_text", "contains": "רשמתי"},
  {"op": "screenshot", "name": "typed-note"}
]}
```

Add lasting checks to `tools/apk-run/typed-requests.json`; one-off ones go in a scratch file passed with `--scenarios`.

## 4. Limits

- System services (network, location, telephony) answer with simulated values, and native code does not run. A feature
  that depends on them is "not tested" until a phone shows it.
- All the scenarios of a run share one process, and each has an application of its own. The command bar talks to the
  assistant of its own application (`AssistantViewModel.Factory`). In an APK from before 0.6 it does not: there
  `AndroidViewModelFactory` keeps the first application, so in every later scenario the command bar talks to the assistant
  of the first one, with its packs and its data, and a scenario that adds a pack, or checks the dashboard, comes first or
  in a file of its own. A phone has one application in a process, so this never happens there.
- From about the eleventh scenario of a file, and now and then before it, a click on the command bar opens no text field
  ("text field not found"), and the retry alone passes. It comes from the applications that share the process, and not
  from the app: twenty openings with a request each, as steps of one scenario, pass. Split a long file, or put its
  requests in one scenario.
- The dashboard refreshes only after a screenshot.
- An animation that never ends stalls Robolectric: keep endless animations off when motion is reduced or the value is
  stored (see `WavyProgress`).
- A real emulator also works (`python3 apkrun android ...` in the APK-Runner folder), but without hardware acceleration
  it takes minutes to boot and tens of seconds a tap. The GitHub Actions emulator check was removed on 2026-12-19: it
  failed on every release because `uiautomator` never found the dashboard idle.
