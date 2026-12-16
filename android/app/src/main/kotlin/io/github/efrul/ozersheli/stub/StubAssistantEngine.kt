package io.github.efrul.ozersheli.stub

import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.Suggestion
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/**
 * A stand-in for `core:engine`'s engine, so the app can be built and tried before the NLU lands. It knows a handful
 * of fixed phrases and runs the real platform builtins for them; everything else is "not understood". Replaced in
 * `AppGraph.createEngine()` by the integrator.
 */
class StubAssistantEngine(builtins: List<Builtin>, private val clock: Clock) : AssistantEngine {
    private val byId = builtins.associateBy { it.id }
    private var lastUndo: (suspend () -> Unit)? = null
    private val pending = mutableMapOf<String, suspend () -> Response>()

    override suspend fun handle(request: Request): Response {
        val texts = listOf(request.text) + request.alternatives
        for (text in texts) {
            val response = match(HebrewText.normalize(text), text.trim())
            if (response != null) return response
        }
        return Response.NotUnderstood(NOT_UNDERSTOOD)
    }

    override suspend fun confirm(token: String): Response =
        pending.remove(token)?.invoke() ?: Response.Failed("הבקשה כבר לא בתוקף.")

    override suspend fun undo(): Response {
        val undo = lastUndo ?: return Response.Failed("אין פעולה שאפשר לבטל.")
        lastUndo = null
        undo()
        return Response.Done("ביטלתי.")
    }

    private suspend fun match(key: String, original: String): Response? {
        NOTE.find(key)?.let { m ->
            val body = original.substringAfter(m.groupValues[1]).trim().trimStart(':', ' ')
            if (body.isEmpty()) return Response.NeedsInput("מה לרשום?", "text")
            return run("notes.create", mapOf("text" to body)) {
                Response.Done(
                    say = "רשמתי: $body",
                    card = ResultCard(
                        title = "פתק",
                        body = body,
                        toolId = "notes.create",
                        icon = "note",
                        actions = listOf("open"),
                    ),
                    undoable = true,
                )
            }
        }
        (ADD_TO_LIST.find(key) ?: ADD_TO_NAMED.find(key))?.let { m ->
            val items = m.groupValues[1]
            val list = m.groupValues[2]
            return run("lists.add", mapOf("list" to list, "items" to items)) { result ->
                @Suppress("UNCHECKED_CAST")
                val added = (result.data["items"] as? List<String>).orEmpty()
                val name = result.data["list"]?.toString() ?: list
                Response.Done(
                    say = "הוספתי לרשימת $name: ${added.joinToString(", ")}",
                    card = ResultCard(
                        title = "רשימת $name",
                        body = added.joinToString(", "),
                        toolId = "lists.add",
                        icon = "list",
                    ),
                    undoable = true,
                )
            }
        }
        SHOW_LIST.find(key)?.let { m ->
            val list = m.groupValues[1]
            return run("lists.show", mapOf("list" to list)) { result ->
                val summary = result.data["summary"]?.toString() ?: "הרשימה ריקה."
                Response.Done(
                    summary,
                    ResultCard(title = "רשימת $list", body = summary, toolId = "lists.show", icon = "list"),
                )
            }
        }
        if (key.contains("סוללה") || key.contains("בטריה")) {
            return run("battery.status", emptyMap()) { result ->
                val summary = result.data["summary"]?.toString() ?: "לא הצלחתי לקרוא את הסוללה."
                Response.Done(
                    summary,
                    ResultCard(title = "סוללה", body = summary, toolId = "battery.status", icon = "battery"),
                )
            }
        }
        if (key.contains("פנס")) {
            val off = OFF_WORDS.any { key.contains(it) }
            return run("torch.set", mapOf("state" to if (off) "off" else "on")) {
                Response.Done(if (off) "כיביתי את הפנס." else "הדלקתי את הפנס.", undoable = true)
            }
        }
        if (key.startsWith("תזכיר") || key.startsWith("תזכורת") || key.startsWith("להזכיר")) {
            return Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה", "הערב", "מחר בבוקר"))
        }
        if (key.startsWith("שלח") || key.startsWith("תשלח")) {
            val token = UUID.randomUUID().toString()
            val message = original.substringAfter(' ', "").ifBlank { original }
            pending[token] = { Response.Failed("שליחת הודעות עוד לא זמינה בגרסה הזו.") }
            return Response.NeedsConfirmation(
                summary = "לשלוח: $message",
                card = ResultCard(title = "הודעה", body = message, icon = "message"),
                token = token,
            )
        }
        if (key == "רשימה" || key == "רשימות" || key == "קניות" || key == "רשימת קניות") {
            return Response.DidYouMean(
                listOf(
                    Suggestion("להוסיף לרשימת הקניות", "lists.add", "תוסיף לרשימת קניות "),
                    Suggestion("להציג את רשימת הקניות", "lists.show", "מה ברשימת הקניות"),
                    Suggestion("ליצור רשימה חדשה", "lists.create", "רשימה חדשה"),
                ),
            )
        }
        return null
    }

    private suspend fun run(id: String, args: Map<String, Any?>, onSuccess: (BuiltinResult) -> Response): Response {
        val builtin = byId[id] ?: return Response.Failed("היכולת הזו עוד לא זמינה.", "missing builtin $id")
        val result = try {
            builtin.invoke(args, BuiltinContext(now = LocalDateTime.now(clock)))
        } catch (e: Exception) {
            return Response.Failed("משהו השתבש. נסו שוב.", e.message)
        }
        if (!result.ok) return Response.Failed("לא הצלחתי לבצע את זה.", result.error)
        lastUndo = result.undo
        return onSuccess(result)
    }

    companion object {
        const val NOT_UNDERSTOOD = "עוד לא הבנתי את זה. אפשר לנסח אחרת, או לבחור אחת מההצעות."
        private val NOTE = Regex("^(פתק|תרשום לי פתק|תרשום לי|תרשום|תרשמי לי|תרשמי|רשום|רשמי|תכתוב לי|תכתבי לי)( |$)")
        private const val ADD = "(?:תוסיף|תוסיפי|תוסיפו|הוסף|הוסיפי|להוסיף)"
        private val ADD_TO_LIST = Regex("^$ADD (.+?) (?:לרשימת|לרשימה של|לרשימה) (?:ה)?(.+)$")

        /** "להוסיף חלב ולחם לקניות": the list is the last word. */
        private val ADD_TO_NAMED = Regex("^$ADD (.+) ל(?:ה)?(\\S+)$")
        private val SHOW_LIST = Regex("^מה (?:יש |כתוב )?ב(?:רשימת |רשימה של )(?:ה)?(.+)$")
        private val OFF_WORDS = listOf("תכבה", "תכבי", "כבה", "כבי", "לכבות", "תסגור", "תסגרי")
    }
}
