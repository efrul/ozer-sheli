package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.DeviceActions
import io.github.efrul.ozersheli.platform.RootShell
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.SecureWriter
import io.github.efrul.ozersheli.platform.SwitchStates

/**
 * `device.toggle { setting, on }`: switches one setting of [DeviceActions] itself → `setting`, `on`, `via` (`secure`,
 * `root`, `panel` or `none`), `label` and `text` ("הפעלתי וויפי."). A secure setting is written when the app holds
 * `WRITE_SECURE_SETTINGS`; otherwise the root command runs, when the user turned "פעולות רוט" on. Without either, and
 * for a setting not in the list, it opens the setting's panel ([openPanel], as `settings.open`), and says so. What
 * [states] says is already so stays as it is, and the answer says that ("חיסכון בסוללה כבר דלוק.").
 *
 * `on: toggle` (U8, "וויפי" with no verb) reads the setting from [states] and switches it over. When it can't be read
 * the panel opens rather than guessing a direction.
 */
class DeviceToggle(
    private val root: RootShell,
    private val secure: SecureWriter,
    private val rootEnabled: suspend () -> Boolean,
    private val openPanel: suspend (String) -> Screens.Opened,
    private val states: SwitchStates = SwitchStates { null },
) : Builtin {
    override val id = "device.toggle"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val setting = Args.string(args, "setting") ?: return BuiltinResult.fail("missing setting")
        val now = states.isOn(setting)
        val asked = when (Args.string(args, "on")?.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            TOGGLE -> now?.not()
            else -> return BuiltinResult.fail("device.toggle: missing on")
        }
        val on = asked ?: true
        // Whether the panel waits for a tap: an automation may not open one by itself.
        var waiting = false
        suspend fun panel(): Boolean {
            if (context.dryRun) return true
            val opened = openPanel(setting)
            waiting = opened == Screens.Opened.BY_TAP
            return opened != Screens.Opened.NO
        }

        val action = DeviceActions.ALL[setting]
        val secureName = action?.secure?.takeIf { secure.granted() }
        val command = action?.root?.takeIf { rootEnabled() && root.available() }
        // Dark mode by the hours of the day: switched by hand, it stays so.
        val scheduled = states.isScheduled(setting)
        val via = when {
            asked == null -> if (panel()) PANEL else return noPanel()

            // A dry run asks how it is switched, whatever it is now: an automation will find it some other way.
            action != null && now == asked && !context.dryRun -> NONE

            secureName != null -> {
                if (!context.dryRun && !secure.putSecureInt(secureName, if (on) 1 else 0)) {
                    return BuiltinResult.fail("device.toggle: secure_failed")
                }
                SECURE
            }

            command != null -> {
                if (!context.dryRun && !root.run(command(on)).ok) {
                    return BuiltinResult.fail("device.toggle: root_failed")
                }
                ROOT
            }

            panel() -> PANEL

            else -> return noPanel()
        }
        val label = action?.label
        val text = when {
            via == PANEL && label == null -> "פתחתי את ההגדרות."

            via == PANEL && (secureName != null || command != null) ->
                "פתחתי את ההגדרות של $label, כי לא ידוע לי מה המצב עכשיו. אפשר גם לבקש להדליק או לכבות."

            via == PANEL -> "פתחתי את ההגדרות של $label: בלי פעולות רוט, אנדרואיד לא מאפשר לשנות את זה מכאן."

            via == NONE -> action?.already(on).orEmpty()

            else -> (if (on) "הפעלתי " else "כיביתי ") + label + "." +
                if (scheduled) " עד עכשיו זה התחלף לבד לפי השעות, ומעכשיו זה קבוע." else ""
        }
        return BuiltinResult(
            data = buildMap {
                put("setting", setting)
                put("on", on)
                put("via", via)
                label?.let { put("label", it) }
                put("text", text)
            },
            waiting = waiting,
        )
    }

    private fun noPanel() = BuiltinResult.fail("device.toggle: no_panel")

    private companion object {
        const val TOGGLE = "toggle"
        const val SECURE = "secure"
        const val ROOT = "root"
        const val PANEL = "panel"
        const val NONE = "none"
    }
}
