package io.github.efrul.ozersheli.skills

enum class Severity { ERROR, WARNING }

/**
 * One finding of the loader or the validator. Messages are English and do not depend on the pack's language.
 *
 * @property rule stable rule id (see docs/skills-system/pack-format.md §8), e.g. `schema`, `duplicate-tool`.
 * @property path JSONPath-like location in the file, e.g. `$.tools[0].sentences.he[2]`.
 */
data class ValidationIssue(
    val severity: Severity,
    val rule: String,
    val message: String,
    val path: String = "$",
    val packId: String? = null,
    val toolId: String? = null,
    /** File the issue is in, as given to the loader (`skills/notes/pack.yaml`). */
    val file: String? = null,
    /** 1-based line in [file], when known (YAML sources). */
    val line: Int? = null,
) {
    /** `file:line: severity [rule] path: message`. */
    fun format(): String {
        val where =
            buildString {
                if (file != null) append(file)
                if (line != null) append(':').append(line)
                if (isNotEmpty()) append(": ")
            }
        val level = if (severity == Severity.ERROR) "error" else "warning"
        val subject = if (toolId != null) " (tool $toolId)" else ""
        return "$where$level [$rule] $path$subject: $message"
    }

    fun asError(): ValidationIssue = copy(severity = Severity.ERROR)
}

/** All findings of a validation run. */
data class ValidationReport(val issues: List<ValidationIssue>) {
    val errors: List<ValidationIssue> get() = issues.filter { it.severity == Severity.ERROR }
    val warnings: List<ValidationIssue> get() = issues.filter { it.severity == Severity.WARNING }
    val isValid: Boolean get() = errors.isEmpty()

    /** Strict mode: warnings count as errors. */
    fun strict(): ValidationReport = ValidationReport(issues.map { it.asError() })

    operator fun plus(other: ValidationReport): ValidationReport = ValidationReport(issues + other.issues)
}
