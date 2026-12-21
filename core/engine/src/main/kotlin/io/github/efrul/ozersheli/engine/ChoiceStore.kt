package io.github.efrul.ozersheli.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * Answers the user asked to keep: "תמיד בפרדס" to "בפרדס או בספריא?" (docs/nlu/README.md, "הקשר ודיאלוג"). A key names
 * the list of answers in its pack ("app.sources/reader"), so every tool of the pack that asks from it shares the
 * answer. The value is the id of the list item, or [ASK].
 *
 * The same answer fills an enum param with a default, or an optional one, when the request does not say it: the app a
 * pack opens, chosen in "ברירות מחדל" (U28). There [ASK] asks the param's question instead of taking the default.
 */
interface ChoiceStore {
    /** The answer kept for [key], or null when the assistant is to ask. */
    suspend fun get(key: String): String?

    /** Keeps [value] for [key]; null forgets what was kept, and the assistant asks again. */
    suspend fun set(key: String, value: String?)

    companion object {
        /** "לשאול": ask each time. Not a list id, which the schema keeps to `[A-Za-z0-9_.-]`. */
        const val ASK = "*ask"
    }
}

/** Keeps answers only as long as the object lives: the default of [EngineOptions], for tests and the CLI. */
class MemoryChoiceStore : ChoiceStore {
    private val kept = ConcurrentHashMap<String, String>()

    override suspend fun get(key: String): String? = kept[key]

    override suspend fun set(key: String, value: String?) {
        if (value == null) kept.remove(key) else kept[key] = value
    }
}
