# R8 rules for the release build (docs/dev/release.md §4). The libraries bring their own rules (kotlinx.serialization,
# Room, WorkManager, Glance, Compose, App Startup); these cover what they leave out.

# Names stay as they are: the app is open source, so obfuscation hides nothing, and a stack trace from a phone stays
# readable without a mapping file. Shrinking and optimization still run.
-dontobfuscate

# Glance creates an action callback from its class name (actionRunCallback<T>(), as NextUpWidget's
# CompleteReminderAction). Glance's own rule keeps the class, but not its constructor, which R8 removes in full mode.
-keepclassmembers class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# Runs as root in a process of its own, which app_process starts by this name (docs/adr/0017-root-and-secure-settings.md).
-keep class io.github.efrul.ozersheli.platform.BluetoothRoot {
    public static void main(java.lang.String[]);
}

# APK-Runner runs the release APK in Robolectric before a release (tools/apk-run, docs/dev/testing.md §4) and finds
# Compose elements the way UI tests do: through the semantics tree, by reflection. R8 would remove these members,
# because nothing in the app calls them, and the runner would see an empty screen.
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeView {
    public *** getSemanticsOwner();
}
-keepclassmembers class androidx.compose.ui.semantics.SemanticsOwner,
                        androidx.compose.ui.semantics.SemanticsNode,
                        androidx.compose.ui.semantics.SemanticsConfiguration,
                        androidx.compose.ui.semantics.SemanticsPropertyKey,
                        androidx.compose.ui.semantics.AccessibilityAction,
                        androidx.compose.ui.geometry.Rect {
    public *;
}
