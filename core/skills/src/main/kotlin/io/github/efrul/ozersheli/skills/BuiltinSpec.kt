package io.github.efrul.ozersheli.skills

/**
 * What a builtin (docs/skills-system/builtins.md) accepts and needs, for validation, the registry and docs.
 * The code that runs it is an `engine.Builtin` with the same [id].
 *
 * @property params declared params, or null when the builtin does not declare them (arguments are then not checked).
 * @property permissions Android permissions a pack must declare to use the builtin.
 * @property pure true for builtins in core:builtins (no Android); false for platform builtins in the app.
 * @property since the app version that first has the builtin, as `MAJOR.MINOR` (`0.2`): the "גרסה" column of
 *   builtins.md. A pack that runs it declares an `engine` range that starts there ([PackValidator], rule
 *   `engine-builtin`), so the updater never offers the pack to an older app (docs/skills-system/builtins.md#גרסאות).
 */
data class BuiltinSpec(
    val id: String,
    val kind: ToolKind = ToolKind.ACTION,
    val name: LocalizedText = LocalizedText(he = id),
    val description: String = "",
    val params: Map<String, ParamSpec>? = null,
    val returns: Map<String, ReturnSpec> = emptyMap(),
    val permissions: Set<String> = emptySet(),
    val undoable: Boolean = false,
    /**
     * Whether what it changes can be put back after the process is gone: it changes a state of the phone and answers
     * a `restore` (the torch, the volume), so an automation can return it "בסיום" (docs/platform/automation.md §3.1).
     */
    val restorable: Boolean = false,
    /**
     * Whether it opens a screen of another app or of the phone, which Android does not let an automation do while
     * nobody looks at the assistant (docs/platform/automation.md §9). One that opens a screen only when it cannot do
     * without (`device.toggle`, `sms.send`) does not count.
     */
    val opensScreen: Boolean = false,
    val pure: Boolean = false,
    /** Confirmation when the builtin is called directly from a plan; null = the default of [kind]. */
    val confirm: ConfirmPolicy? = null,
    val since: String = FIRST_VERSION,
) {
    /** [since] as a version: `0.2` is `0.2.0`. A value that does not read counts as [FIRST_VERSION]. */
    val sinceVersion: SemVer
        get() = SemVer.parse("$since.0") ?: SemVer.parse(since) ?: FIRST

    /** The builtin as a tool without sentences, so plans and steps can call it by id. */
    fun asTool(): Tool = Tool(
        id = id,
        kind = kind,
        name = name,
        description = description.takeIf { it.isNotEmpty() }?.let { LocalizedText(en = it) },
        params = params.orEmpty(),
        returns = returns,
        run = RunSpec(builtin = id),
        confirm = confirm,
    )

    companion object {
        /** The first app version: every builtin it shipped with has this [since]. */
        const val FIRST_VERSION = "0.1"

        private val FIRST = SemVer(0, 1, 0)
    }
}
