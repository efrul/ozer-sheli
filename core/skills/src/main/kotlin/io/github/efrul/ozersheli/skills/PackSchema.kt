package io.github.efrul.ozersheli.skills

/** Identifier patterns of the pack format (docs/skills-system/pack-format.md). */
object PackPatterns {
    val PACK_ID = Regex("^[a-z0-9]+(\\.[a-z0-9_-]+)+$")
    val TOOL_ID = Regex("^[a-z0-9_]+(\\.[a-z0-9_-]+)+$")

    /** A condition in a test's expected plan: a tool id, or `not ` and one for a condition said in the negative. */
    val CONDITION = Regex("^(not )?[a-z0-9_]+(\\.[a-z0-9_-]+)+$")
    val CATEGORY = Regex("^[a-z0-9_-]+(/[a-z0-9_-]+)*$")

    /** Names usable in sentences and templates: params, lists, verbs, rules, steps. */
    val NAME = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    val LIST_ITEM_ID = Regex("^[A-Za-z0-9_.-]+$")
    val LIST_REF = Regex("^[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)?$")
    val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    /** `run.intent.component`: `<package>/<class>`, the class full or starting with "." under the package. */
    val COMPONENT =
        Regex(
            "^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+/\\.?[A-Za-z_][A-Za-z0-9_$]*(\\.[A-Za-z_][A-Za-z0-9_$]*)*$",
        )
    val PERMISSION = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    val TAG = Regex("^[a-z0-9][a-z0-9_-]*$")

    /** `content://<authority>/…` → the authority; null when [uri] is not a content URI. */
    fun contentAuthority(uri: String): String? = uri.removePrefix("content://")
        .takeIf { it != uri }
        ?.substringBefore('/')
        ?.substringBefore('?')
        ?.takeIf { it.isNotBlank() }

    /** Material Symbols names are snake_case. */
    val ICON = Regex("^[a-z0-9_]+$")
}

/** The closed shapes of `pack.yaml`, `tests.yaml` and `categories.yaml`. Mirrored by schemas/ozer-pack.schema.json. */
internal object PackSchema {
    private val text = StringShape()
    private val nonEmptyText = StringShape(nonEmpty = true)
    private val textList = ListShape(nonEmptyText)
    private val name = StringShape(PackPatterns.NAME, "a name (letters, digits and _; not starting with a digit)")
    private val toolId = StringShape(PackPatterns.TOOL_ID, "a tool id such as alarm.set")
    private val category = StringShape(PackPatterns.CATEGORY, "a category path such as time/alarms")
    private val packageName = StringShape(PackPatterns.PACKAGE_NAME, "an Android package name such as com.waze")
    private val permission =
        StringShape(PackPatterns.PERMISSION, "an Android permission such as android.permission.CALL_PHONE")
    private val tag = StringShape(PackPatterns.TAG, "a tag (lowercase letters, digits, - and _)")
    private const val NAME_HINT = "a valid name (letters, digits and _; not starting with a digit)"

    val localizedText =
        ObjectShape(
            "localized text",
            mapOf("he" to Field(nonEmptyText, required = true), "en" to Field(text)),
        )

    private val verbForms =
        ObjectShape(
            "verb forms",
            mapOf("fut" to Field(textList), "imp" to Field(textList), "inf" to Field(textList)),
        )

    private val lexiconLanguage =
        ObjectShape(
            "lexicon section",
            mapOf(
                "verbs" to Field(MapShape(verbForms, PackPatterns.NAME, NAME_HINT)),
                "rules" to Field(MapShape(nonEmptyText, PackPatterns.NAME, NAME_HINT)),
                "fillers" to Field(textList),
            ),
        )

    val lexicon = ObjectShape("lexicon", mapOf("he" to Field(lexiconLanguage)))

    private val listItem =
        ObjectShape(
            "list item",
            mapOf(
                "id" to
                    Field(
                        StringShape(PackPatterns.LIST_ITEM_ID, "a list item id (letters, digits, ., _ and -)"),
                    ),
                "known" to Field(StringShape(values = KnownKind.names(ofParams = false))),
                "he" to Field(ListShape(nonEmptyText, minItems = 1), required = true),
                "en" to Field(textList),
            ),
        )

    val param =
        ObjectShape(
            "param",
            mapOf(
                "type" to Field(StringShape(values = ParamType.entries.map { it.key }), required = true),
                "required" to Field(BooleanShape),
                "prefer" to Field(StringShape(values = TimePrefer.entries.map { it.name.lowercase() })),
                "ask" to Field(localizedText),
                "suggest" to Field(ListShape(text)),
                "default" to Field(AnyShape),
                "list" to Field(StringShape(PackPatterns.LIST_REF, "a list name")),
                "known" to Field(StringShape(values = KnownKind.names(ofParams = true))),
                "known_only" to Field(BooleanShape),
                "as_said" to Field(BooleanShape),
            ),
        )

    private val returnSpec =
        ObjectShape(
            "return field",
            mapOf(
                "type" to Field(
                    StringShape(
                        values = ValueType.entries.map {
                            it.key
                        },
                    ),
                    required = true,
                ),
            ),
        )

    private val scalarValue = UnionShape(scalar = AnyShape, expected = "a value or a template")
    private val listValue =
        UnionShape(scalar = AnyShape, list = ListShape(scalarValue), expected = "a list of values or a template")

    private val extraObject =
        ObjectShape(
            "intent extra",
            ExtraType.entries.associate { type ->
                type.key to
                    Field(if (type == ExtraType.STRING_LIST || type == ExtraType.INT_LIST) listValue else scalarValue)
            },
            exactlyOneOf = ExtraType.entries.map { it.key },
        )

    private val extra =
        UnionShape(
            scalar = AnyShape,
            obj = extraObject,
            expected = "a string or a typed value such as { int: \"{time.hour}\" }",
        )

    val intent =
        ObjectShape(
            "intent",
            mapOf(
                "action" to Field(nonEmptyText, required = true),
                "data" to Field(text),
                "package" to Field(text),
                // Checked by the rule `intent`, with a message about the form (PackPatterns.COMPONENT).
                "component" to Field(text),
                "type" to Field(text),
                "categories" to Field(textList),
                "extras" to Field(MapShape(extra)),
                "flags" to Field(textList),
                "target" to Field(StringShape(values = IntentTargetKind.entries.map { it.name.lowercase() })),
            ),
        )

    val step =
        ObjectShape(
            "step",
            mapOf(
                "id" to Field(name),
                "call" to Field(toolId, required = true),
                "args" to Field(MapShape(AnyShape, PackPatterns.NAME, NAME_HINT)),
                "as" to Field(name),
                "if" to Field(nonEmptyText),
                "onError" to Field(StringShape(values = OnError.entries.map { it.name.lowercase() })),
            ),
        )

    val run =
        ObjectShape(
            "run",
            mapOf(
                "builtin" to Field(StringShape(PackPatterns.TOOL_ID, "a builtin id such as notes.create")),
                "args" to Field(MapShape(AnyShape, PackPatterns.NAME, NAME_HINT)),
                "intent" to Field(intent),
                "steps" to Field(ListShape(step, minItems = 1)),
            ),
            exactlyOneOf = listOf("builtin", "intent", "steps"),
        )

    val say =
        ObjectShape(
            "say",
            mapOf(
                "he" to Field(nonEmptyText),
                "he.variants" to Field(textList),
                "he.fail" to Field(nonEmptyText),
                "en" to Field(nonEmptyText),
                "en.variants" to Field(textList),
                "en.fail" to Field(nonEmptyText),
            ),
        )

    val followup =
        ObjectShape(
            "followup",
            mapOf(
                "label" to Field(localizedText, required = true),
                "request" to Field(localizedText),
                "prefill" to Field(BooleanShape),
                "if" to Field(nonEmptyText),
            ),
        )

    val rows =
        ObjectShape(
            "rows",
            mapOf(
                "each" to Field(nonEmptyText, required = true),
                "title" to Field(localizedText, required = true),
                "detail" to Field(localizedText),
                "value" to Field(localizedText),
                "badge" to Field(nonEmptyText),
                "icon" to Field(nonEmptyText),
                "request" to Field(localizedText),
            ),
        )

    private val requires =
        ObjectShape(
            "requires",
            mapOf(
                "apps" to Field(ListShape(packageName)),
                "anyApp" to Field(ListShape(packageName)),
                "permissions" to Field(ListShape(permission)),
                "minSdk" to Field(IntegerShape(min = 1, max = 100)),
                "builtins" to Field(ListShape(toolId)),
            ),
        )

    private val sentences = ObjectShape("sentences", mapOf("he" to Field(textList)))

    private val exampleObject =
        ObjectShape(
            "example",
            mapOf(
                "text" to Field(nonEmptyText, required = true),
                "params" to Field(MapShape(AnyShape, PackPatterns.NAME, NAME_HINT)),
                "now" to Field(nonEmptyText),
            ),
        )
    private val example =
        UnionShape(scalar = nonEmptyText, obj = exampleObject, expected = "a sentence or { text, params, now }")

    private val negativeObject =
        ObjectShape("negative", mapOf("text" to Field(nonEmptyText, required = true), "now" to Field(nonEmptyText)))
    private val negative =
        UnionShape(scalar = nonEmptyText, obj = negativeObject, expected = "a sentence or { text, now }")

    val tool =
        ObjectShape(
            "tool",
            mapOf(
                "id" to Field(toolId, required = true),
                "kind" to Field(StringShape(values = ToolKind.entries.map { it.key })),
                "name" to Field(localizedText, required = true),
                "description" to Field(localizedText),
                "category" to Field(category),
                "tags" to Field(ListShape(tag)),
                "params" to Field(MapShape(param, PackPatterns.NAME, NAME_HINT)),
                "returns" to Field(MapShape(returnSpec, PackPatterns.NAME, NAME_HINT)),
                "run" to Field(run, required = true),
                "confirm" to Field(StringShape(values = ConfirmPolicy.entries.map { it.key })),
                "say" to Field(say),
                "requires" to Field(requires),
                "fallback" to Field(ListShape(toolId)),
                "sentences" to Field(sentences),
                "examples" to Field(ListShape(example)),
                "negatives" to Field(ListShape(negative)),
                "phrasings" to Field(ListShape(nonEmptyText)),
                "followups" to Field(ListShape(followup)),
                "rows" to Field(rows),
                "ask" to Field(localizedText),
            ),
        )

    val pack =
        ObjectShape(
            "pack",
            mapOf(
                "format" to Field(StringShape(values = listOf(PACK_FORMAT)), required = true),
                "id" to Field(StringShape(PackPatterns.PACK_ID, "a pack id such as core.time.alarms"), required = true),
                "version" to Field(nonEmptyText, required = true),
                "engine" to Field(nonEmptyText, required = true),
                "name" to Field(localizedText, required = true),
                "description" to Field(localizedText),
                "summary" to Field(localizedText),
                "category" to Field(category),
                "tags" to Field(ListShape(tag)),
                "author" to Field(text),
                "license" to Field(text),
                "homepage" to Field(text),
                "permissions" to Field(ListShape(permission)),
                "overrides" to Field(ListShape(toolId)),
                "lexicon" to Field(lexicon),
                "lists" to Field(MapShape(ListShape(listItem, minItems = 1), PackPatterns.NAME, NAME_HINT)),
                "tools" to Field(ListShape(tool), required = true),
            ),
        )

    private val testContext =
        ObjectShape("test context", mapOf("lastTool" to Field(toolId), "lastToolId" to Field(toolId)))

    private val planExpectation =
        ObjectShape(
            "plan expectation",
            mapOf(
                "kind" to Field(StringShape(values = listOf("immediate", "automation"))),
                "trigger" to Field(toolId),
                "conditions" to Field(
                    ListShape(
                        StringShape(PackPatterns.CONDITION, "a tool id such as condition.weekday, or 'not' and one"),
                    ),
                ),
                "steps" to Field(ListShape(toolId)),
            ),
        )

    private val testCase =
        ObjectShape(
            "test",
            mapOf(
                "id" to Field(text),
                "text" to Field(nonEmptyText, required = true),
                "now" to Field(nonEmptyText),
                "context" to Field(testContext),
                "tool" to Field(toolId),
                "params" to Field(MapShape(AnyShape, PackPatterns.NAME, NAME_HINT)),
                "plan" to Field(planExpectation),
            ),
            atLeastOneOf = listOf("tool", "plan"),
        )

    val testsFile = ObjectShape("tests file", mapOf("tests" to Field(ListShape(testCase), required = true)))

    private val categoryEntry =
        ObjectShape(
            "category",
            mapOf(
                "id" to Field(category, required = true),
                "he" to Field(nonEmptyText, required = true),
                "en" to Field(text),
                "icon" to Field(StringShape(PackPatterns.ICON, "a Material Symbols name such as alarm")),
            ),
        )

    val categoriesFile =
        ObjectShape(
            "categories file",
            mapOf(
                "format" to Field(StringShape(values = listOf(CATEGORIES_FORMAT)), required = true),
                "categories" to Field(ListShape(categoryEntry), required = true),
            ),
        )

    /** Object shapes by JSON Schema definition name, for the schema consistency test. */
    val definitions: Map<String, ObjectShape> =
        mapOf(
            "pack" to pack,
            "localizedText" to localizedText,
            "lexicon" to lexicon,
            "lexiconSection" to lexiconLanguage,
            "verbForms" to verbForms,
            "listItem" to listItem,
            "tool" to tool,
            "param" to param,
            "returnField" to returnSpec,
            "run" to run,
            "intent" to intent,
            "extraObject" to extraObject,
            "step" to step,
            "say" to say,
            "followup" to followup,
            "requires" to requires,
            "sentences" to sentences,
            "exampleObject" to exampleObject,
            "negativeObject" to negativeObject,
            "testsFile" to testsFile,
            "testCase" to testCase,
            "testContext" to testContext,
            "planExpectation" to planExpectation,
        )
}
