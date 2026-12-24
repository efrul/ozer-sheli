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
 * `root` or `panel`), `label` and `text` ("הפעלתי וויפי."). A secure setting is written when the app holds
 * `WRITE_SECURE_SETTINGS`; otherwise the root command runs, when the user turned "פעולות רוט" on. Without either, and
 * for a setting not in the list, it opens the setting's panel ([openPanel], as `settings.open`), and says so.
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
        val toggle = Args.string(args, "on")?.lowercase() == TOGGLE
        val now = if (toggle) states.isOn(setting) else null
        val on = when (Args.string(args, "on")?.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            TOGGLE -> now?.not() ?: true
            else -> return BuiltinResult.fail("device.toggle: missing on")
        }
        // Whether the panel waits for a tap: an automation may not open one by itself.
        var waiting = false
        suspend fun panel(): Boolean {
            if (context.dryRun) return true
            val opened = openPanel(setting)
            waiting = opened == Screens.Opened.BY_TAP
            return opened != Screens.Opened.NO
        }

        val action = DeviceActions.ALL[setting]
        val secureName = action?.secure
        val command = action?.root
        val via = when {
            toggle && now == null -> if (panel()) PANEL else return noPanel()

            secureName != null && secure.granted() -> {
                if (!context.dryRun && !secure.putSecureInt(secureName, if (on) 1 else 0)) {
                    return BuiltinResult.fail("device.toggle: secure_failed")
                }
                SECURE
            }

            command != null && rootEnabled() && root.available() -> {
                if (!context.dryRun &&
                    !root.run(command(on)).ok
                ) {
                    return BuiltinResult.fail("device.toggle: root_failed")
                }
                ROOT
            }

            panel() -> PANEL

            else -> return noPanel()
        }
        val label = action?.label
        val text = when {
            via == PANEL && label != null ->
                "פתחתי את ההגדרות של $label: בלי פעולות רוט, אנדרואיד לא מאפשר לשנות את זה מכאן."

            via == PANEL -> "פתחתי את ההגדרות."

            else -> (if (on) "הפעלתי " else "כיביתי ") + label + "."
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
    }
}
