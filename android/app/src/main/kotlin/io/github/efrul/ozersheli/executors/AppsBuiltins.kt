package io.github.efrul.ozersheli.executors

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.ContactsDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** `apps.open`: `app` (an app object with `package`, a package name, or a spoken name) → `package`, `label`. */
class AppsOpen(private val context: Context, private val apps: AppIndex) : Builtin {
    override val id = "apps.open"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.field(args, "app", "package")?.toString() ?: Args.string(args, "app")
            ?: return BuiltinResult.fail("missing app")
        val app = apps.resolve(query) ?: return BuiltinResult.fail("app not found")
        val data = mapOf("package" to app.packageName, "label" to app.label)
        if (context.dryRun) return BuiltinResult(data = data)
        return try {
            withContext(Dispatchers.Main) { this@AppsOpen.context.startActivity(apps.launchIntent(app)) }
            BuiltinResult(data = data)
        } catch (e: Exception) {
            BuiltinResult.fail("cannot open ${app.packageName}: ${e.message}")
        }
    }
}

/** `apps.find`: `query`, optional `limit` (default 5) → `count`, `apps` (package, label), `best`. */
class AppsFind(private val apps: AppIndex) : Builtin {
    override val id = "apps.find"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: Args.string(args, "app") ?: return BuiltinResult.fail("missing query")
        val matches = apps.find(query, Args.int(args, "limit")?.coerceIn(1, 20) ?: 5)
        return BuiltinResult(
            data = mapOf(
                "count" to matches.size,
                "apps" to matches.map { mapOf("package" to it.app.packageName, "label" to it.app.label) },
                "best" to matches.firstOrNull()?.app?.label,
                "found" to matches.isNotEmpty(),
            ),
        )
    }
}

/**
 * `phone.dial`: `number`, optional `direct` → `number`. Opens the dialer with the number (`ACTION_DIAL`, no
 * permission). With `direct: true` and `CALL_PHONE` granted, calls right away (`ACTION_CALL`).
 */
class PhoneDial(private val context: Context) : Builtin {
    override val id = "phone.dial"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val raw = Args.field(args, "number", "phone")?.toString() ?: Args.string(args, "number")
            ?: return BuiltinResult.fail("missing number")
        val number = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (number.isEmpty()) return BuiltinResult.fail("bad number")
        val direct = Args.bool(args, "direct") == true && ContextCompat.checkSelfPermission(
            this.context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        if (context.dryRun) return BuiltinResult(data = mapOf("number" to number, "direct" to direct))
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(this.context.packageManager) == null) return BuiltinResult.fail("no dialer")
        return try {
            withContext(Dispatchers.Main) { this@PhoneDial.context.startActivity(intent) }
            BuiltinResult(data = mapOf("number" to number, "direct" to direct))
        } catch (e: SecurityException) {
            BuiltinResult.fail("not allowed: ${e.message}")
        }
    }
}

/**
 * `contacts.find`: `query` (a name, nickname or family word such as "אמא"), optional `limit` → `found`, `name`,
 * `phone`, `phoneDigits`, `intl`, `count`, `matches`. With `require: true` (since 0.3) no match is a failure, so a
 * tool that only answers with the contact ("מה המספר של…") says its `he.fail`. Needs `READ_CONTACTS`.
 */
class ContactsFind(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.find"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query =
            Args.string(args, "query") ?: Args.string(args, "contact") ?: return BuiltinResult.fail("missing query")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val matches = contacts.find(query, Args.int(args, "limit")?.coerceIn(1, 20) ?: 5)
        val best = matches.firstOrNull()?.phone
        if (best == null && Args.bool(args, "require") == true) return BuiltinResult.fail("no contact matches $query")
        return BuiltinResult(
            data = mapOf(
                "found" to (best != null),
                "name" to best?.name,
                "phone" to best?.number,
                "phoneDigits" to best?.digits,
                "intl" to best?.international,
                "count" to matches.size,
                "matches" to matches.map { mapOf("name" to it.phone.name, "phone" to it.phone.number) },
            ),
        )
    }
}
