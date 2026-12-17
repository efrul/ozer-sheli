package io.github.efrul.ozersheli.skills

/**
 * What a builtin (docs/skills-system/builtins.md) accepts and needs, for validation, the registry and docs.
 * The code that runs it is an `engine.Builtin` with the same [id].
 *
 * @property params declared params, or null when the builtin does not declare them (arguments are then not checked).
 * @property permissions Android permissions a pack must declare to use the builtin.
 * @property pure true for builtins in core:builtins (no Android); false for platform builtins in the app.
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
    val pure: Boolean = false,
    /** Confirmation when the builtin is called directly from a plan; null = the default of [kind]. */
    val confirm: ConfirmPolicy? = null,
    /** App version that introduced the builtin (`0.1`). */
    val since: String = "0.1",
) {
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
}
