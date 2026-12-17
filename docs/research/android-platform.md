> **Research note (planning phase, 2026-12-16).** Written in English by a research agent; claims are tagged as verified/unverified inside. Summarized in Hebrew in the planning docs. Do not treat as final decisions; see `docs/adr/`.

# Android platform research: offline default-assistant app (2026-12-16)

**Platform status:** Android 16 = API 36 (our target). Android 17 = API 37, stable since 2026-06-16 (QPR2 = "37.2"). Android 18 Beta 1 is out; for us it only drops implicit URI grants on SEND/IMAGE_CAPTURE, so add `FLAG_GRANT_*` yourself.

**Tags:** **[src]** = checked this session in AOSP source (`android.googlesource.com/platform/…`) or developer.android.com; **unverified**/**memory** = not checked.

## 1. Default assistant

### 1.1 Role rules [src]
**Asking for the role**
- `ROLE_ASSISTANT` is exclusive and `requestable="false"`, so `RoleManager.createRequestRoleIntent()` does not work.
- Send the user to `Settings.ACTION_VOICE_INPUT_SETTINGS`, falling back to `ACTION_MANAGE_DEFAULT_APPS_SETTINGS`.
- Check the result with `RoleManager.isRoleHeld(ROLE_ASSISTANT)` (29+) or `VoiceInteractionService.isActiveService(ctx, cn)`.
- OEMs can hide the picker (`config_showDefaultAssistant`).

**Who qualifies** (`AssistantRoleBehavior`). Either of:
- a VIS with `permission=BIND_VOICE_INTERACTION` and meta-data `android.voice_interaction` whose XML has `sessionService`, `recognitionService` and `supportsAssist="true"`. This path is ignored on low-RAM devices.
- an exported activity resolving `ACTION_ASSIST` with `MATCH_DEFAULT_ONLY`, so it needs `CATEGORY_DEFAULT`.

**XML parsing** (`VoiceInteractionServiceInfo`)
- The service is rejected if the permission or meta-data is missing, the root tag is wrong, "No sessionService specified" or "No recognitionService specified".
- Names are resolved with `new ComponentName(pkg, name)`, so **use fully-qualified class names**.

**`recognitionService` is mandatory**
- attrs.xml: "This is required. On Android 11 and earlier, this must be a valid RecognitionService. From Android 12 onward, this attribute does nothing… the system will reset the current assistant if this isn't specified."
- If it is missing, `VoiceInteractionManagerService` logs "The RecognitionService must be set to avoid boot loop…" and clears `Settings.Secure.ASSISTANT`.
- On Android ≤11 the assistant's recognizer also becomes the system STT, so with minSdk 26 we need a **real** offline `RecognitionService`, not Home Assistant's `ERROR_CLIENT` stub.
- `<recognition-service android:selectableAsDefault="false">` stops our engine being picked as the default recognizer.

```xml
<!-- res/xml/voice_interaction_service.xml -->
<voice-interaction-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:sessionService="app.pkg.assist.AssistantSessionService"
    android:recognitionService="app.pkg.stt.LocalRecognitionService"
    android:settingsActivity="app.pkg.ui.SettingsActivity"
    android:supportsAssist="true"
    android:supportsLaunchVoiceAssistFromKeyguard="true"/>
```

### 1.2 What a VIS gives over an ACTION_ASSIST activity [src: VoiceInteractionManagerServiceImpl, VoiceInteractionSessionConnection, FGS docs]
- **Persistent binding.** The system binds the VIS with `BIND_AUTO_CREATE|BIND_FOREGROUND_SERVICE|BIND_INCLUDE_CAPABILITIES|BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS`. While we hold the role we get foreground-service priority and background activity starts, which makes the VIS the natural automation host.
- **Mic FGS from the background.** The FGS while-in-use exemptions list includes "started by an app which provides the VoiceInteractionService". Home Assistant calls `startForeground(id, n, FOREGROUND_SERVICE_TYPE_MICROPHONE)` inside its VIS for its microWakeWord wake word.
- **Session priority.** A shown session's binding adds `BIND_TREAT_LIKE_ACTIVITY|BIND_SCHEDULE_LIKE_TOP_APP|BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE`. Its window is `TYPE_VOICE_INTERACTION`, drawn over the current app without pausing it.
- **Assist data.**
  - `onHandleAssist(AssistState)` (29+) runs once per visible activity. `getAssistStructure()` may be null.
  - `onHandleScreenshot(Bitmap?)` delivers a screenshot.
  - Both are gated by the user's "use text/screenshot" toggles (`ASSIST_STRUCTURE_ENABLED`, `ASSIST_SCREENSHOT_ENABLED`) and by FLAG_SECURE.
- **Keyguard.** `supportsLaunchVoiceAssistFromKeyguard` routes to `onLaunchVoiceAssistFromKeyguard()`, which must start an activity with `showWhenLocked`.

### 1.3 Lifecycle [src: VoiceInteractionSession.java]
- **VIS**
  - `onReady()` comes first. `showSession()` does not work before it.
  - `showSession(args, SHOW_WITH_ASSIST|SHOW_WITH_SCREENSHOT)` starts a session from wake word, tile or widget.
  - `onShutdown()` is called when the user picks another assistant.
- **Session service**: `onNewSession(Bundle)` creates the session.
- **Session**
  - Order: `onCreate` → `onPrepareShow` → `onCreateContentView` (first show only) → `onShow(args, flags)` → `onHandleAssist`/`onHandleScreenshot` → `onHide` → `onDestroy`.
  - `hide()` keeps the session; `finish()` destroys it.
  - By default `onBackPressed`, `onCloseSystemDialogs` (Home) and `onLockscreenShown` all call `hide()`.
- **Show sources**: `SHOW_SOURCE_ASSIST_GESTURE`, `_APPLICATION`, `_ACTIVITY`, `_PUSH_TO_TALK`, `_NOTIFICATION`. On 14+ `args` is non-null and carries `KEY_SHOW_SESSION_ID`.
- **Full-screen UI**
  - `startAssistantActivity(intent)` (28+, memory) opens a new task in the assistant layer, outside multi-window.
  - Calling `setUiEnabled(false)` in `onPrepareShow` skips the overlay window.
  - Home Assistant instead calls `startActivity(NEW_TASK)`, then `Handler(mainLooper).post { finish() }`. Its comment says calling `finish()` synchronously in `onShow` throws `BadTokenException`.

### 1.4 Compact overlay in Compose
**Window facts [src]**
- The session window is a full-screen Dialog (`MATCH_PARENT`, `Gravity.BOTTOM`).
- Flags: `FLAG_LAYOUT_IN_SCREEN|FLAG_LAYOUT_INSET_DECOR`, with `setFitInsetsTypes(0)`.
- The default `onComputeInsets` uses `TOUCHABLE_INSETS_FRAME`, which consumes every touch.

**Code** (our pattern; verify on device). It supplies the ViewTree owners that `ComposeView` needs and makes only the card touchable:

```kotlin
class AssistantSession(ctx: Context) : VoiceInteractionSession(ctx),
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
  private val reg = LifecycleRegistry(this)
  private val ssrc = SavedStateRegistryController.create(this)
  override val lifecycle: Lifecycle get() = reg
  override val savedStateRegistry get() = ssrc.savedStateRegistry
  override val viewModelStore = ViewModelStore()
  private val card = Rect()
  override fun onCreate() { super.onCreate(); ssrc.performRestore(null); reg.currentState = Lifecycle.State.CREATED }
  override fun onCreateContentView(): View {
    window.window!!.decorView.apply {            // Dialog -> android.view.Window
      setViewTreeLifecycleOwner(this@AssistantSession)
      setViewTreeSavedStateRegistryOwner(this@AssistantSession)
      setViewTreeViewModelStoreOwner(this@AssistantSession)
    }
    return ComposeView(context).apply { setContent {
      OverlayCard(Modifier.onGloballyPositioned { c -> c.boundsInWindow().run {
        card.set(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()) } }, onDismiss = ::hide)
    } }
  }
  override fun onShow(args: Bundle?, flags: Int) { super.onShow(args, flags); reg.currentState = Lifecycle.State.RESUMED }
  override fun onHide() { reg.currentState = Lifecycle.State.CREATED; super.onHide() }
  override fun onDestroy() { reg.currentState = Lifecycle.State.DESTROYED; viewModelStore.clear(); super.onDestroy() }
  override fun onComputeInsets(out: Insets) {
    super.onComputeInsets(out)
    out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
    out.touchableRegion.set(card)                 // touches outside the card reach the app below
  }
}
```

- **Alternative:** keep FRAME, draw a scrim, and call `hide()` when the scrim is tapped.
- **Text input:** IME behaviour in the session window is unverified, so use `startAssistantActivity` for typing.

### 1.5 Reference apps [src]
- **Dicio** (`raw.githubusercontent.com/Stypox/dicio-android/main/app/src/main/AndroidManifest.xml`, commit 3d1c154, Oct 2026) has **no VIS**.
  - `MainActivity` declares `ASSIST`+`VOICE_COMMAND`+`DEFAULT`, `com.android.systemui.action_assist_icon` meta-data and `showOnLockScreen`.
  - It debounces 100 ms because "Android sends the assist intent twice".
  - `SttService` (a `RecognitionService`) uses `permission=RECORD_AUDIO`, FGS type microphone; `SttPopupActivity` handles `RECOGNIZE_SPEECH`; `WakeService` is a mic FGS.
- **Home Assistant** (`home-assistant/android` main) has VIS + session + a stub recognizer, all `BIND_VOICE_INTERACTION`. It adds an `ASSIST` activity (singleTask, `showWhenLocked`, translucent) and a `VOICE_COMMAND` activity-alias.
- **Recommendation:** use a VIS with a session overlay as the primary path. Also export an `ASSIST`/`VOICE_COMMAND` activity: it covers low-RAM devices and headset long-press.

## 2. Speech input [src: SpeechRecognizer, RecognizerIntent reference]
**Choosing and calling an engine**
- `SpeechRecognizer.createSpeechRecognizer(ctx, ComponentName)` binds a specific engine. Use it on the main thread.
- Enumerate engines with `queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE))`. This needs `<queries><intent><action android:name="android.speech.RecognitionService"/></intent></queries>`.
- `createOnDeviceSpeechRecognizer` / `isOnDeviceRecognitionAvailable` (31) are now marked **"Deprecated in API level 10000"**, an in-development SDK. Their replacement is unverified. The on-device engine is usually Google's, so it gives no offline guarantee.
- `checkRecognitionSupport(intent, executor, RecognitionSupportCallback)` (33) reports installed, pending and supported on-device languages.
- `triggerModelDownload` exists from 33; the listener overload from 34.
- New errors: `ERROR_LANGUAGE_NOT_SUPPORTED`=12, `ERROR_LANGUAGE_UNAVAILABLE`=13.

**RecognizerIntent extras**
- `EXTRA_LANGUAGE_MODEL` is required for `ACTION_RECOGNIZE_SPEECH`.
- Common: `EXTRA_LANGUAGE` (BCP-47), `EXTRA_PREFER_OFFLINE`, `EXTRA_PARTIAL_RESULTS`.
- Newer: `EXTRA_BIASING_STRINGS`, `EXTRA_ENABLE_LANGUAGE_DETECTION`/`_SWITCH`, `EXTRA_AUDIO_SOURCE` (a ParcelFileDescriptor, so we can pass our wake-word buffer), `EXTRA_SEGMENTED_SESSION`, `EXTRA_ENABLE_FORMATTING`.
- Results of the activity action come back via `startActivityForResult` or `EXTRA_RESULTS_PENDINGINTENT`.

**Our `RecognitionService`**
- Implement `onStartListening(intent, cb)`, `onStopListening`, `onCancel`, and on 33+ `onCheckRecognitionSupport`/`onTriggerModelDownload`.
- Report through `cb.readyForSpeech`, `rmsChanged`, `partialResults`, `results(Bundle{RESULTS_RECOGNITION})` and `error`.
- Protect it with `RECORD_AUDIO`, as Dicio does. Home Assistant's `BIND_VOICE_INTERACTION` would lock out other apps.
- Also export a `RECOGNIZE_SPEECH` popup activity so other apps can use our offline STT.

**Hebrew**
- For apps targeting 35+, `java.util.Locale` no longer turns `he` into `iw` (Android 15 behavior change). Send `he-IL`.
- Old engines may only match `iw-IL` (unverified). Probe with `checkRecognitionSupport` and fall back.

## 3. Permissions and restrictions (sideloaded, Android 13–17)

### 3.1 Assistant-role grants [src: Permission module roles.xml, role-controller Permissions.java]
**Granted to the role holder**, but only for permissions our manifest declares:
- the `sms` set: `SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_WAP_PUSH`, `RECEIVE_MMS`, `READ_CELL_BROADCASTS`
- `READ_CALL_LOG`
- app-op **`SYSTEM_ALERT_WINDOW`**
- `SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE` (33+), for `KeyguardManager.addKeyguardLockedStateListener`
- internal/role permissions: `READ_ASSISTANT_APP_SEARCH_DATA` (33), `EXECUTE_APP_ACTION` (34), `MANAGE_CONTENT_SUGGESTIONS` (35), `EMBED_ANY_APP_IN_UNTRUSTED_MODE` (35), `ACCESS_BLOBS_ACROSS_USERS` (31)

**How the grant works**
- The role controller allowlists hard-restricted permissions itself (`FLAG_PERMISSION_WHITELIST_SYSTEM`) and grants with `FLAG_PERMISSION_GRANTED_BY_ROLE`.
- So SMS and call log should work for a sideloaded holder without the restricted-settings step. Verify this on OEM and old non-Mainline builds.
- The grants are revoked when the role is lost.

**Not granted to us**
- `EXECUTE_APP_FUNCTIONS` (AppFunctions) goes only to device-policy and system-intelligence roles.
- `ACCESS_SHORTCUTS` (signature|role|recents).

### 3.2 Restricted settings / ECM [src: packages/modules/Permission/service/java/com/android/ecm/EnhancedConfirmationService.java]
**Android 13–14:** apps from non-session installers can't enable accessibility or notification-listener access until the user tries once, then picks App info ⋮ → "Allow restricted settings".

**Android 15+ (Enhanced Confirmation Mode)**
- An app is guarded when `packageSource` is `LOCAL_FILE`/`DOWNLOADED_FILE` (set by the system installer for browser and file installs), or when its installer is untrusted and a trusted list exists.
- Protected:
  - SMS permissions, `ROLE_SMS`, `ROLE_DIALER`
  - `BIND_DEVICE_ADMIN`
  - accessibility and notification access
  - `SYSTEM_ALERT_WINDOW`
  - `GET_USAGE_STATS` / `LOADER_USAGE_STATS`
  - `REQUEST_INSTALL_PACKAGES`, only during untrusted calls (flagged)
- **`ROLE_ASSISTANT` is not protected** (there is a TODO in the source).
- The state is app-op `ACCESS_RESTRICTED_SETTINGS`: ALLOWED = not guarded, ERRORED = guarded, IGNORED = acknowledged, at which point "Allow restricted settings" is offered.
- Unverified: whether Obtainium installs or our own self-updates change the guarded state.

**Android 16**: enabling accessibility or unknown sources is blocked during calls (AndroidAuthority; partly unverified).

### 3.3 Foreground services [src: developer.android.com/develop/background-work/services/fgs/*]
**Types we may use**
- `microphone`: needs `FOREGROUND_SERVICE_MICROPHONE` and granted `RECORD_AUDIO`. It is while-in-use (WIU), so it cannot start from the background unless exempt (VIS provider, notification or widget tap, a PendingIntent from a visible app).
- `specialUse`: needs `FOREGROUND_SERVICE_SPECIAL_USE` and `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="…"/>`. It may start from `BOOT_COMPLETED`.
- `shortService`: about 3 min. `dataSync`: 6 h per 24 h (target 35).

**Boot restriction.** From `BOOT_COMPLETED`, target 35 may not start dataSync, camera, mediaPlayback, phoneCall, mediaProjection or microphone FGS (microphone since 14).

**Background-start exemptions**
- boot, `MY_PACKAGE_REPLACED`, and time/timezone/locale broadcasts
- exact alarms
- battery-optimization exemption (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
- SAW, but only with a visible overlay on 15+
- CDM-associated apps
- apps allowed to start activities from the background (so the VIS)

### 3.4 Alarms, notifications, full-screen [src]
- `POST_NOTIFICATIONS` is a runtime permission on 33+.
- **Exact alarms:** declare `USE_EXACT_ALARM` (33+, normal, auto-granted; Play's policy limits don't apply to sideloads) plus `SCHEDULE_EXACT_ALARM maxSdkVersion=32`. Check `canScheduleExactAlarms()`.
- **Full-screen intents:** the system installer **denies** `USE_FULL_SCREEN_INTENT` for sideloads (`InstallRepository.kt`). Check `canUseFullScreenIntent()`, then open `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` (34).

### 3.5 Background activity launch [src]
**Exceptions that cover us**: the VIS binding, a granted SAW (role-granted), a visible window, and notification PendingIntents.

**PendingIntent opt-ins:** senders (target 34) `setPendingIntentBackgroundActivityStartMode`; creators (target 35) `setPendingIntentCreatorBackgroundActivityStartMode`.

**Android 17**
- Use `MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE`; BAL rules now cover `IntentSender`.
- The opt-in `allowCrossUidActivitySwitchFromBelow=false` may break assistant flows, so test before enabling it.

### 3.6 Target-SDK notes [src: behavior-changes-16/17, 17/changes/bg-audio]
**36:** edge-to-edge mandatory; predictive back on (`onBackPressed` not called, use `OnBackPressedDispatcher`); orientation/resizability ignored on sw≥600dp; opt-in `intentMatchingFlags="enforceIntentFilter"`.

**37**
- Widget bitmap memory cap now throws.
- `ACCESS_LOCAL_NETWORK` becomes a runtime permission.
- SMS that contains OTPs is withheld for 3 h. The doc exempts "the default SMS assistant app"; whether the assistant role counts is unverified.
- Certificate Transparency (CT) on by default; static-final reflection blocked; CP2 PII columns removed.

**Android 17 background audio, all apps**
- Volume, ringer, focus and playback (`setStreamVolume`, `adjustStreamVolume`, `setRingerMode`, …) silently fail in the background unless the app has a visible activity or a non-shortService FGS.
- At target 37 that FGS must also have WIU. Exception: exact-alarm apps using `USAGE_ALARM`.
- The doc says FGS started via system bindings "such as for a VoiceInteractionService" get WIU.
- So run audio automations inside an FGS started from the VIS. A specialUse FGS started at boot lacks WIU (our inference).
- Test with `adb shell cmd audio set-enable-hardening throw`.

## 4. Discovering other apps' capabilities
**Seeing other apps:** `QUERY_ALL_PACKAGES` (normal; Play policy irrelevant; Dicio uses it); list launchables with `LauncherApps.getActivityList(null, user)`.

**Probing actions**
- Call `queryIntentActivities(intent, MATCH_DEFAULT_ONLY or GET_RESOLVED_FILTER)` for each catalog intent.
- `ResolveInfo.filter` exposes the matched schemes and hosts. There is no public API to dump another app's filters.

**Static shortcuts / App Actions capabilities** (feasible; unverified at scale)
- Get the resource id: `activityInfo.metaData.getInt("android.app.shortcuts")` (use `GET_META_DATA`).
- Load it: `pm.getResourcesForApplication(ai).getXml(id)`.
- Parse `<capability android:name="actions.intent.*">`, `<intent targetClass>` and `<parameter android:name android:key>`. This maps BII slots to intent extras. Resolve `@string` refs with that app's Resources.

**Off limits:** dynamic and pinned shortcuts (`LauncherApps.getShortcuts` needs the launcher role or `ACCESS_SHORTCUTS`) and AppFunctions.

**Built-in intents** [src: guide/components/intents-common, google-maps-intents]

| Need | Intent |
|---|---|
| Alarm | `AlarmClock.ACTION_SET_ALARM`: `EXTRA_HOUR`, `EXTRA_MINUTES`, `EXTRA_MESSAGE`, `EXTRA_DAYS` (ArrayList of `Calendar.MONDAY`…), `EXTRA_RINGTONE`, `EXTRA_VIBRATE`, `EXTRA_SKIP_UI`; needs `com.android.alarm.permission.SET_ALARM` |
| Timer | `ACTION_SET_TIMER`: `EXTRA_LENGTH` (s), `EXTRA_MESSAGE`, `EXTRA_SKIP_UI`; `ACTION_SHOW_ALARMS` |
| Event | `Intent(ACTION_INSERT, Events.CONTENT_URI)` + `EXTRA_EVENT_BEGIN_TIME`/`END_TIME`/`ALL_DAY`, `Events.TITLE`, `EVENT_LOCATION`, `Intent.EXTRA_EMAIL` |
| Music | `MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` + `EXTRA_MEDIA_FOCUS` (required) + `SearchManager.QUERY` |
| Camera | `ACTION_IMAGE_CAPTURE`/`ACTION_VIDEO_CAPTURE` (`EXTRA_OUTPUT`), `INTENT_ACTION_STILL_IMAGE_CAMERA` |
| Note | `com.google.android.gms.actions.CREATE_NOTE` |
| Maps | `geo:0,0?q=<urlenc>`, `geo:lat,lng?z=`, `google.navigation:q=…&mode=d\|b\|l\|w&avoid=t\|h\|f`, `setPackage("com.google.android.apps.maps")` |
| Phone/SMS/mail (memory) | `ACTION_DIAL tel:` (no perm) / `ACTION_CALL` (`CALL_PHONE`); `ACTION_SENDTO smsto:` + `sms_body`; `ACTION_SENDTO mailto:`; `ACTION_WEB_SEARCH` + `SearchManager.QUERY` |

**Third-party deep links** (always call `resolveActivity` first and fall back to the https form)
- **Waze** [src: developers.google.com/waze/deeplinks]: `https://waze.com/ul?q=<urlenc>&navigate=yes`, `ll=lat,lon`, `favorite=home|work`. Package `com.waze`.
- **WhatsApp** [src: faq.whatsapp.com/5913398998672934]: `https://wa.me/<intl digits, no + or leading 0>?text=<urlenc>`. Use `wa.me/?text=` to pick the contact.
- **Telegram** [src: core.telegram.org/api/links]: `tg://resolve?domain=<user>`, `https://t.me/<user>?text=`, `tg://msg_url?url=&text=`.
- **Moovit** [src: moovit.com/developers/deeplinking]: `moovit://directions?dest_lat=&dest_lon=&dest_name=&orig_lat=&orig_lon=&auto_run=true&partner_id=`.
- **Spotify** [src]: `ACTION_VIEW spotify:album:<id>`, package `com.spotify.music`. Unverified: `spotify:search:` and `PLAY_FROM_SEARCH` reliability, and YouTube `ACTION_SEARCH` with `setPackage("com.google.android.youtube")`.

## 5. Direct device control
| Function | API | Limits |
|---|---|---|
| Wi-Fi, NFC | `setWifiEnabled` returns false for target ≥29 [src] | user taps in `Settings.Panel.ACTION_WIFI`/`ACTION_INTERNET_CONNECTIVITY`/`ACTION_NFC`/`ACTION_VOLUME` (29) |
| Bluetooth | `BluetoothAdapter.enable()` returns false for target ≥33 [src] | `ACTION_REQUEST_ENABLE` dialog (`BLUETOOTH_CONNECT`) |
| Torch | `CameraManager.setTorchMode` (23), `turnOnTorchWithStrengthLevel` (33) | no permission; fails if the camera is busy (memory) |
| Volume/ringer | `AudioManager.setStreamVolume`/`setRingerMode` | silent/DND needs notification-policy access (`ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`); Android 17 audio rules (§3.6) |
| DND | `addAutomaticZenRule` + `setAutomaticZenRuleState` | on 15+ `setInterruptionFilter` creates an implicit rule [src] |
| Brightness/rotation/timeout | `Settings.System.putInt(SCREEN_BRIGHTNESS[_MODE], ACCELEROMETER_ROTATION, SCREEN_OFF_TIMEOUT)` | `WRITE_SETTINGS` special access (`canWrite`, `ACTION_MANAGE_WRITE_SETTINGS`); not under ECM |
| Media | `AudioManager.dispatchMediaKeyEvent` (no permission); `MediaSessionManager.getActiveSessions(listenerCN)` | listener is a restricted setting |
| SMS/calls | `SmsManager.sendTextMessage` (role-granted); `ACTION_CALL`; `TelecomManager.acceptRingingCall`/`endCall` (`ANSWER_PHONE_CALLS`, memory) | |
| Lock, global actions, UI automation | `AccessibilityService.performGlobalAction`/`dispatchGesture`; `DevicePolicyManager.lockNow` | both ECM-restricted; the assist structure or screenshot is the light way to read the screen |
| Airplane, mobile data, location mode | privileged only | power users can use `adb pm grant … WRITE_SECURE_SETTINGS` or Shizuku `cmd connectivity airplane-mode enable` (unverified) |
| Wi-Fi SSID | `NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` (31) + fine location | background access needs background location (unverified) |

## 6. Automation triggers and architecture
**Trigger mechanisms**
- **Time**
  - `setExactAndAllowWhileIdle`/`setAlarmClock`. Exact alarms also allow FGS starts.
  - Re-arm on boot, `MY_PACKAGE_REPLACED`, `TIME_SET` and `TIMEZONE_CHANGED`.
  - WorkManager 2.12.0 handles periodic work (≥15 min) and `addContentUriTrigger` for calendar and contacts changes.
- **Manifest receivers still allowed** [src: broadcast-exceptions]: boot, time, locale, `NEXT_ALARM_CLOCK_CHANGED`; `BluetoothDevice.ACTION_ACL_CONNECTED/DISCONNECTED`, headset/A2DP `ACTION_CONNECTION_STATE_CHANGED`; `SMS_RECEIVED`, `PHONE_STATE`, `NEW_OUTGOING_CALL`; `CalendarContract.ACTION_EVENT_REMINDER`; `PACKAGE_FULLY_REMOVED`/`DATA_CLEARED`; USB and media mounts.
- **Dynamic-only** (register in the long-lived process with `ContextCompat.registerReceiver(…, RECEIVER_NOT_EXPORTED)`, mandatory at target 34):
  - `POWER_CONNECTED/DISCONNECTED`, `SCREEN_ON/OFF`, `USER_PRESENT`, `HEADSET_PLUG` (or `AudioDeviceCallback`), `BATTERY_LOW/OKAY`, `AIRPLANE_MODE`.
- **Network**: `registerNetworkCallback(request, PendingIntent)` survives process death (memory).
- **Location**: `LocationManager.addProximityAlert`, no GMS; needs fine and background location.
- **Bluetooth companion**: `CompanionDeviceManager.startObservingDevicePresence` → `CompanionDeviceService.onDeviceAppeared` (31+, memory).
- **Behind restricted settings** (opt-in):
  - `NotificationListenerService` for notifications and media sessions
  - `UsageStatsManager.queryEvents` polling for "app opened"
  - `AccessibilityService`
- **Manual**: voice, QS tile, widget, shortcut, NFC tag (`NDEF_DISCOVERED`), notification action.

**Engine design**
- **Rule model.** Rules are Trigger → Conditions → Actions (Tasker/MacroDroid model), stored in Room. Each action declares a `requiredCapability`, checked before the rule is armed, with a "fix" UI when it is missing.
- **Where the engine runs.** One `AutomationEngine` in the main process.
  - With the assistant role, the VIS hosts it.
  - Without the role, an opt-in `specialUse` FGS hosts it, started from the UI or at boot.
  - Audio actions run inside an FGS started from the VIS, because of the WIU rule (§3.6).
- **Receivers.** Manifest receivers just `goAsync()` and hand the event to the engine, or enqueue expedited work.
- **UI from the background.** Use the VIS's background-activity-start privilege, otherwise a notification.
- **Battery.** Request the battery-optimization exemption. OEM task killers remain a risk (unverified per OEM).

## 7. Self-update from GitHub Releases
**Check** [src: docs.github.com/en/rest/releases/releases; github.blog changelog 2025-06-03]
- Call `GET https://api.github.com/repos/{o}/{r}/releases/latest`, which returns the newest non-draft, non-prerelease release.
- Headers: `Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2026-03-10`, `If-None-Match`.
- Unauthenticated calls are limited to 60/h per IP (memory), so check at most daily.
- Each asset has `browser_download_url`, `size` and `digest` (`"sha256:<hex>"`).
- Put the versionCode in the tag.

**Download and verify:** a Worker downloads into `noBackupFilesDir`, checks the SHA-256, and compares `getPackageArchiveInfo(path, GET_SIGNING_CERTIFICATES).signingInfo` with ours (a different signer fails anyway with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`).

```kotlin
val pi = ctx.packageManager.packageInstaller
val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
  setAppPackageName(ctx.packageName); setSize(apk.length())
  if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
}
pi.openSession(pi.createSession(p)).use { s ->
  s.openWrite("base.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
  s.commit(PendingIntent.getBroadcast(ctx, 0, Intent(ctx, InstallReceiver::class.java),
      PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
}
// InstallReceiver: EXTRA_STATUS == STATUS_PENDING_USER_ACTION -> start EXTRA_INTENT (+NEW_TASK)
```

**Silent update** happens only if all of these hold [src: `PackageInstallerSession.computeUserActionRequirement`, SessionParams docs]:
1. `USER_ACTION_NOT_REQUIRED` is set (31+).
2. The manifest declares `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (normal permission).
3. `isInstallDisabledForPackage` passes, i.e. "Install unknown apps" is on for us (that this is the unknown-sources check is from memory). Declare `REQUEST_INSTALL_PACKAGES`, check `canRequestPackageInstalls()`, else open `ACTION_MANAGE_UNKNOWN_APP_SOURCES` with `package:`.
4. We are updating ourselves, or we are the installer of record. If another app holds **update ownership**, the result is `REASON_REMIND_OWNERSHIP`, which prompts.
5. The APK's targetSdk meets the floor for the running OS (Android 12→29, 13→30, 14→31, 15→33, 16→34, 17→35). Our target 36 passes.
6. `SilentUpdatePolicy` is not throttling. Rapid repeat installs fall back to a prompt.

**Otherwise**
- The result is `STATUS_PENDING_USER_ACTION`; launch `EXTRA_INTENT` from the foreground or from a notification.
- Android 8–11 always prompts.
- Handle `MY_PACKAGE_REPLACED` to restart the engine and re-arm alarms.

**Obtainium** [src: wiki.obtainium.imranr.dev/deep_links]
- Add links: `obtainium://add/<github-url>`, or `obtainium://app/<urlencoded {"id","url","author","name"}>`. The web redirect is `https://apps.obtainium.imranr.dev/redirect?r=…`.
- If Obtainium is the installer of record or the update owner (unverified), offer "updates managed externally".

**Developer verification — the biggest distribution risk** [src: android-developers.googleblog.com/2026/03/android-developer-verification.html; androidauthority.com/android-sideloading-rules-developer-verification-global-3737188]
- **Timeline**
  - Aug 2026: verification APIs, limited-distribution accounts (no ID or fee, device cap) and a power-user "advanced flow".
  - 2026-09-30: enforcement on certified devices in Brazil, Indonesia, Singapore and Thailand.
  - **January 2027**: global rollout begins and expands over months.
- **Advanced flow:** dev options → allow unverified → confirm "not coached" → restart → wait 24 h → authenticate → allow for 7 days or indefinitely. ADB installs are reportedly exempt.
- **Action:** register the package name and signing key now, and keep the key stable.

## 8. Other surfaces [src: developer.android.com/jetpack/androidx/releases/glance, develop/ui/compose/glance/*]
**Glance widgets**
- Versions: `glance-appwidget` 1.2.0 stable (2026-08-26, minSdk 23); 1.3.0-alpha02 adds snap scrolling, which needs compileSdk 37, AGP ≥9.2 and Android 17 devices.
- `LazyColumn` becomes a RemoteViews collection; give items an `itemId`.
- **Generated previews:** `providePreview()` + `GlanceAppWidgetManager.setWidgetPreviews(Receiver::class)`. Android 15+, about 2 calls/h. Keep `previewImage`/`previewLayout` as a fallback.
- **Target 37:** total widget bitmaps must stay ≤ 6×w×h bytes, or the update throws.

**Widget configuration**
- Activity for `ACTION_APPWIDGET_CONFIGURE`. Set `RESULT_CANCELED` first; on success return `RESULT_OK` with `EXTRA_APPWIDGET_ID`.
- Map the id with `GlanceAppWidgetManager.getGlanceIdBy(appWidgetId)`.
- Declare `widgetFeatures="reconfigurable|configuration_optional"`.

**Lock-screen widgets:** phones/tablets since Android 16 QPR1, shown when the OEM decides (e.g. charging). Use `widgetCategory="home_screen|keyguard"`; opt out with `not_keyguard` in `xml-v36`.

**QS tile** (memory)
- `TileService` with `BIND_QUICK_SETTINGS_TILE`. Use `startActivityAndCollapse(PendingIntent)`; the Intent overload throws at target 34.
- `StatusBarManager.requestAddTileService` (33); the tile can call `showSession()` on our in-process VIS.

**Shortcuts and notifications** (memory)
- `shortcuts.xml`, plus `ShortcutManagerCompat.pushDynamicShortcut` and `requestPinShortcut` for automations.
- An FGS notification with a `RemoteInput` "type a command" action. Its PendingIntent must be `FLAG_MUTABLE` with an explicit Intent.

**Text:** `ACTION_PROCESS_TEXT` ("Ask assistant" in the selection menu) and an `ACTION_SEND` share target.

## Recommended architecture & manifest checklist for our app
1. **Modules**
   - `assist` (VIS, session, Compose overlay, keyguard activity)
   - `stt` (offline `RecognitionService` + `RECOGNIZE_SPEECH` popup)
   - `nlu`
   - `actions` (intent catalog + device executors with capability checks)
   - `automation` (engine, Room, receivers, alarms, workers)
   - `update`
   - `surfaces` (Glance, tile, shortcuts)
2. **One process.** The VIS hosts the engine while we hold the role; otherwise the `specialUse` FGS does. Run audio actions in an FGS started from the VIS.
3. **Onboarding order**
   1. Default assistant
   2. `RECORD_AUDIO`, `POST_NOTIFICATIONS`
   3. Battery-optimization exemption
   4. Exact-alarm check
   5. "Install unknown apps" (for updates)
   6. Optional restricted settings, with the "Allow restricted settings" guide
   7. Full-screen-intent access
4. **SDK plan.** targetSdk 36 now. Run the Android 17 audio-hardening tests, then move to 37 (widget bitmaps, local network, BAL). Register with developer verification before January 2027.

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO"/>
<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE"/>
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED"/>
<uses-permission android:name="android.permission.USE_EXACT_ALARM"/>
<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32"/>
<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"/>
<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES"/>
<uses-permission android:name="android.permission.USE_FULL_SCREEN_INTENT"/>
<!-- auto-granted while we hold ROLE_ASSISTANT -->
<uses-permission android:name="android.permission.SEND_SMS"/>
<uses-permission android:name="android.permission.READ_SMS"/>
<uses-permission android:name="android.permission.RECEIVE_SMS"/>
<uses-permission android:name="android.permission.READ_CALL_LOG"/>
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
<uses-permission android:name="android.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE"/>
<!-- per feature: CALL_PHONE, READ_CONTACTS, READ_CALENDAR, READ_PHONE_STATE, ANSWER_PHONE_CALLS,
     BLUETOOTH_CONNECT, ACCESS_FINE/BACKGROUND_LOCATION, ACCESS_NOTIFICATION_POLICY, WRITE_SETTINGS,
     PACKAGE_USAGE_STATS, com.android.alarm.permission.SET_ALARM -->
<uses-permission android:name="android.permission.INTERNET"/>  <!-- updater only -->
<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>
<uses-permission android:name="android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"/>
<queries><intent><action android:name="android.speech.RecognitionService"/></intent></queries>

<service android:name=".assist.AssistantService" android:exported="true"
    android:permission="android.permission.BIND_VOICE_INTERACTION" android:foregroundServiceType="microphone">
  <meta-data android:name="android.voice_interaction" android:resource="@xml/voice_interaction_service"/>
  <intent-filter><action android:name="android.service.voice.VoiceInteractionService"/></intent-filter>
</service>
<service android:name=".assist.AssistantSessionService" android:exported="true"
    android:permission="android.permission.BIND_VOICE_INTERACTION"/>
<service android:name=".stt.LocalRecognitionService" android:exported="true"
    android:permission="android.permission.RECORD_AUDIO" android:foregroundServiceType="microphone">
  <intent-filter><action android:name="android.speech.RecognitionService"/>
    <category android:name="android.intent.category.DEFAULT"/></intent-filter>
  <meta-data android:name="android.speech" android:resource="@xml/recognition_service"/>
</service>
<activity android:name=".assist.AssistActivity" android:exported="true" android:launchMode="singleTask"
    android:showWhenLocked="true" android:theme="@style/Theme.Assist.Translucent">
  <intent-filter>
    <action android:name="android.intent.action.ASSIST"/>
    <action android:name="android.intent.action.VOICE_COMMAND"/>
    <category android:name="android.intent.category.DEFAULT"/>
  </intent-filter>
</activity>
<service android:name=".automation.EngineService" android:exported="false" android:foregroundServiceType="specialUse">
  <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="user-defined automations"/>
</service>
<receiver android:name=".automation.SystemEventReceiver" android:exported="true">
  <intent-filter>
    <action android:name="android.intent.action.BOOT_COMPLETED"/>
    <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
    <action android:name="android.intent.action.TIME_SET"/>
    <action android:name="android.intent.action.TIMEZONE_CHANGED"/>
  </intent-filter>
</receiver>
<receiver android:name=".update.InstallReceiver" android:exported="false"/>
<service android:name=".surfaces.AssistTileService" android:exported="true"
    android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">
  <intent-filter><action android:name="android.service.quicksettings.action.QS_TILE"/></intent-filter>
</service>
```
