package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.nlu.HeardWords
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers

/** The personal hearing fixes that are kept ("תיקוני שמיעה", docs/platform/speech.md §5.2). */
interface HearingFixes {
    /** The newest first. */
    suspend fun all(): List<HeardFix>

    /** Keeps [fix] in place of what was kept for the same heard words. */
    suspend fun add(fix: HeardFix)

    suspend fun remove(fix: HeardFix)
}

/**
 * `hearing.fix { heard, meant }` ("אמרתי נועם, לא נועה") → `heard`, `meant`, `text`, and `again`: what was asked last, put
 * right, when it had the wrong words. Words that sound nothing alike are no fix ("אמרתי לך שאני לא בא"), nor is what
 * says when: "אמרתי שלוש, לא שש" is about one request, and kept, every alarm for six would be set for three. The
 * opposite of a fix that is kept takes that one away, since it was the mistake.
 */
class HearingFix(private val fixes: HearingFixes, private val lastAsked: suspend () -> String?) : Builtin {
    override val id = "hearing.fix"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val heard = Args.string(args, "heard")?.trim(*MARKS)
        val meant = Args.string(args, "meant")?.trim(*MARKS)
        if (heard.isNullOrEmpty() || meant.isNullOrEmpty()) return BuiltinResult.fail("missing words")
        val fix = HeardFix(heard, meant)
        if (!HeardWords.isFix(fix)) return BuiltinResult.fail("hearing.fix: the same words")
        if (!HeardWords.soundAlike(fix)) return BuiltinResult.fail("hearing.fix: nothing alike")
        val kept = fixes.all()
        val opposite = kept.firstOrNull { HeardWords.same(it.heard, meant) && HeardWords.same(it.meant, heard) }
        if (opposite == null && saysWhen(heard)) return BuiltinResult.fail("hearing.fix: a number or a day")
        val before = kept.firstOrNull { HeardWords.same(it.heard, heard) }
        val again = lastAsked()?.let { last -> HeardWords.fix(last, listOf(fix)).takeIf { it != last } }
        if (!context.dryRun) if (opposite != null) fixes.remove(opposite) else fixes.add(fix)
        return BuiltinResult(
            data = mapOf(
                "heard" to heard,
                "meant" to meant,
                "again" to again.orEmpty(),
                "text" to if (opposite != null) {
                    "מחקתי את התיקון של \"$meant\". מעכשיו מה שנשמע כך נשאר כך."
                } else {
                    "מעכשיו, כשנשמע \"$heard\", הכוונה ל\"$meant\"."
                },
            ),
            undo = {
                if (opposite != null) {
                    fixes.add(opposite)
                } else {
                    fixes.remove(fix)
                    before?.let { fixes.add(it) }
                }
            },
        )
    }

    private companion object {
        val MARKS = charArrayOf(' ', '"', '”', '„', '“', '.', ',', '?', '!')
        val DAYS = setOf(
            "ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת", "היום", "מחר", "מחרתיים", "אתמול", "בוקר", "ערב",
        )
        const val LETTERS = "ולבכמשה"

        /** Whether a word of [text] is a number, a day or a part of one, also after a letter or two ("בשלישי"). */
        fun saysWhen(text: String): Boolean = text.split(' ', '-').filter { it.isNotEmpty() }.any { word ->
            word.any(Char::isDigit) || HebrewNumbers.parse(word) != null ||
                (0..2).any { word.take(it).all(LETTERS::contains) && word.drop(it) in DAYS }
        }
    }
}

/** `hearing.list` ("אילו תיקוני שמיעה יש") → `count`, `items` (each `heard` and `meant`) and `text`. */
class HearingList(private val fixes: HearingFixes) : Builtin {
    override val id = "hearing.list"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val all = fixes.all()
        val text = if (all.isEmpty()) {
            "אין עדיין תיקוני שמיעה. אפשר לומר \"אמרתי נועם, לא נועה\"."
        } else {
            all.joinToString("\n") { "\"${it.heard}\" הוא \"${it.meant}\"" }
        }
        return BuiltinResult(
            data = mapOf(
                "count" to all.size,
                "items" to all.map { mapOf("heard" to it.heard, "meant" to it.meant) },
                "text" to text,
            ),
        )
    }
}

/** `hearing.forget { word }`, by what was heard or by what was meant → `removed`, `text`. */
class HearingForget(private val fixes: HearingFixes) : Builtin {
    override val id = "hearing.forget"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val word = Args.string(args, "word") ?: return BuiltinResult.fail("missing word")
        val found = fixes.all().filter { HeardWords.same(it.heard, word) || HeardWords.same(it.meant, word) }
        if (found.isEmpty()) return BuiltinResult.fail("hearing.forget: none")
        if (!context.dryRun) found.forEach { fixes.remove(it) }
        return BuiltinResult(
            data = mapOf(
                "removed" to found.size,
                "text" to "מחקתי את תיקון השמיעה: " + found.joinToString(", ") { "\"${it.heard}\" ← \"${it.meant}\"" },
            ),
            undo = { found.reversed().forEach { fixes.add(it) } },
        )
    }
}
