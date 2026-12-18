package io.github.efrul.ozersheli.platform

/**
 * A failure that a runtime permission would fix (docs/platform/assistant.md §4.2). Builtins that need one fail with
 * [reason] ("permission android.permission.READ_CALENDAR"; `contacts.find` still says "permission READ_CONTACTS"),
 * and a tool whose `requires.permissions` is not granted fails with "missing permissions: …". The result card turns
 * either into a button that asks for the permission, and the request runs again once it is granted.
 */
object MissingAccess {
    private const val ANDROID_PREFIX = "android.permission."
    private val PATTERN = Regex("""\bpermissions?:?\s+([A-Za-z_][A-Za-z0-9_.]*)""")

    /** The failure reason a builtin gives when [permission] is not granted. */
    fun reason(permission: String): String = "permission $permission"

    /** The permission a failure [reason] names, in full ("android.permission.READ_CONTACTS"), or null. */
    fun permission(reason: String?): String? {
        val name = reason?.let { PATTERN.find(it)?.groupValues?.get(1) }?.trimEnd('.') ?: return null
        return if ('.' in name) name else ANDROID_PREFIX + name
    }
}
