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
