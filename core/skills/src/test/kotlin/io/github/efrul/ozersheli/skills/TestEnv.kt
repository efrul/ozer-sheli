package io.github.efrul.ozersheli.skills

import java.nio.file.Path
import java.nio.file.Paths

/** Shared fixtures of the core:skills tests. */
object TestEnv {
    fun resource(name: String): Path = Paths.get(
        requireNotNull(TestEnv::class.java.getResource("/$name")) {
            "missing test resource $name"
        }.toURI(),
    )

    fun text(name: String): String = resource(name).toFile().readText()

    val builtins: Map<String, BuiltinSpec> =
        listOf(
            BuiltinSpec("test.echo", pure = true),
            // A builtin of app 0.2: packs that run it start their engine range at 0.2.0 (rule engine-builtin).
            BuiltinSpec("test.quiet", since = "0.2"),
            BuiltinSpec(
                "notes.create",
                params =
                mapOf(
                    "title" to ParamSpec(ParamType.TEXT),
                    "body" to ParamSpec(ParamType.TEXT),
                    "color" to ParamSpec(ParamType.TEXT),
                ),
                undoable = true,
            ),
            BuiltinSpec("sms.send", permissions = setOf("android.permission.SEND_SMS"), confirm = ConfirmPolicy.ALWAYS),
            BuiltinSpec(
                "phone.call",
                permissions = setOf("android.permission.CALL_PHONE"),
                confirm = ConfirmPolicy.ALWAYS,
            ),
            // Free arguments: everything but its own goes into the query (docs/skills-system/app-query.md).
            BuiltinSpec("app.query", kind = ToolKind.QUERY),
            BuiltinSpec("content.query", kind = ToolKind.QUERY),
        ).associateBy { it.id }

    val categories: CategoryTree by lazy { CategoriesLoader.load(resource("categories.yaml")).tree!! }

    val globalLexicon = LexiconNames(verbs = setOf("remind", "open"), rules = setOf("please"), lists = setOf("colors"))

    fun validator(): PackValidator =
        PackValidator(builtins = builtins, categories = categories, globalLexicon = globalLexicon)

    fun parse(yaml: String, file: String = "pack.yaml"): LoadedPack {
        val parsed = PackLoader.parsePack(yaml, file)
        return LoadedPack(
            origin = PackOrigin(file, PackFileKind.YAML, file),
            pack = parsed.pack,
            canonicalJson = parsed.canonicalJson,
            issues = parsed.issues,
            source = parsed.source,
        )
    }

    fun notesPack(): LoadedPack = PackLoader.load(resource("packs/test.notes"))
}
