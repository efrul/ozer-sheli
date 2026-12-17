package io.github.efrul.ozersheli.nlu.template

/**
 * An invalid sentence template (`ozer-sentences/1`, docs/nlu/stage1-rules.md §2).
 *
 * @property template the full template text.
 * @property position character index of the problem in [template] (-1 when it is not tied to one place).
 * @property reason what is wrong, in English.
 * @property toolId the tool the template belongs to, when known.
 */
class TemplateSyntaxException(
    val template: String,
    val position: Int,
    val reason: String,
    val toolId: String? = null,
) : IllegalArgumentException(format(template, position, reason, toolId)) {
    internal fun withTool(toolId: String): TemplateSyntaxException =
        TemplateSyntaxException(template, position, reason, toolId)

    private companion object {
        fun format(template: String, position: Int, reason: String, toolId: String?): String = buildString {
            if (toolId != null) append(toolId).append(": ")
            append(reason)
            if (position >= 0) append(" at position ").append(position)
            append(" in template \"").append(template).append('"')
        }
    }
}
