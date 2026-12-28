package io.github.efrul.ozersheli.nlu.template

import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Known
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.slots.QuestionWords
import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

internal enum class NodeKind { START, END, WORDS, PROCLITIC, SLOT }

/** What a place is in a template, by whether a מ comes before it. It tells which words the place may be read from. */
internal enum class PlaceRole {
    /** No מ comes before it: a word that says where a trip starts is not it ("איך מגיעים מחיפה" is not "לחיפה"). */
    PLACE,

    /** After a מ, where a trip starts. A word that people say as it is, as "מרכזית" of "קו 14 מרכזית", is not it. */
    START,

    /** So, after where the trip goes: only a word that is known to say from where, not "מלאכי" of "לקריית מלאכי". */
    START_AFTER_DESTINATION,
}

/**
 * A node of a compiled template graph. Edges ([next]) always point to nodes with a larger [id].
 *
 * - [NodeKind.WORDS]: one word out of [keys] (single-word alternatives and verb forms are merged into one node).
 * - [NodeKind.PROCLITIC]: a proclitic [stack] ("ל", "ב", "של") written as its own token or glued to the next element.
 * - [NodeKind.SLOT]: the slot [slotName] of type [slot]. With [keys], a text that starts with one of these words.
 */
internal class TemplateNode(
    val id: Int,
    val kind: NodeKind,
    words: NodeWords = NodeWords.NONE,
    val stack: String = "",
    val slotName: String = "",
    val slot: SlotSpec? = null,
    /** Whether it is outside every optional part: "תחנה" of "[תראה] [לי] תחנה {code}", and not "תראה". */
    val needed: Boolean = true,
) {
    val keys: Set<String> = words.keys

    /** Of the first words of a slot's text, those that start only with another word after them: "יום" → "הולדת". */
    var seconds: Map<String, Set<String>> = emptyMap()

    /** Whether the text of a slot starts with a word that the template gives: "{text:to_do}". */
    var headed: Boolean = false

    /** Skeleton keys ([HebrewNormalizer.skeleton]) of [keys], for ktiv male/haser variants. */
    val skeletons: Set<String> = words.skeletons

    /** Whether one of [keys] says which tool a request is for ([NodeWords.tells]). */
    val tells: Boolean = words.tells

    var next: IntArray = IntArray(0)

    /** For a proclitic node: a slot may follow it directly, so it can also take unvalidated ("weak") splits. */
    var beforeSlot: Boolean = false

    /** For the slot of a place, or of a list that has "הביתה". Null for any other node, and for such a list after a מ. */
    var role: PlaceRole? = null

    /** For a text that starts with given words: the template itself asks ("מתי {what:event}"), so a question may be there. */
    var asked: Boolean = false

    /** For a place: the words of the template right before it, "תחנת" of "תחנת {stop}". A name may start with them. */
    var wordsBefore: Set<String> = emptySet()

    /**
     * For what is written `<rule!>` or `{slot!}`, and for the מ before a place that the tool can do without: it is never
     * skipped, so a request without it is no match.
     */
    var said: Boolean = false

    /** For `{slot:4-6}`: how many digits the number has. */
    var digits: IntRange? = null

    override fun toString(): String = when (kind) {
        NodeKind.WORDS -> keys.joinToString("|", "(", ")")
        NodeKind.PROCLITIC -> "$stack+"
        NodeKind.SLOT -> if (keys.isEmpty()) "{$slotName}" else keys.joinToString("|", "{$slotName:", "}")
        else -> kind.name
    }
}

/** The words of a [TemplateNode]: their [keys], and the skeletons of those. */
internal class NodeWords(val keys: Set<String>) {
    val skeletons: Set<String> = keys.mapTo(LinkedHashSet()) { HebrewNormalizer.skeleton(it) }.toSet()

    /** Whether one of them is more than a question word. Kept, as every step of the matcher asks it. */
    val tells: Boolean = keys.any { it !in QUESTION_WORDS }

    companion object {
        /** Words that ask, or only link them, and so say nothing about which tool a request is for. */
        val QUESTION_WORDS: Set<String> = setOf(
            "מתי", "כמה", "מה", "מי", "איזה", "איזו", "אילו", "איפה", "למה", "האם", "באיזה", "באיזו", "בכמה",
            "לאן", "מאיפה", "זה", "זאת", "יוצא", "יוצאת", "שווה", "יש", "עוד", "זמן", "דקות", "שעה",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        val NONE = NodeWords(emptySet())
    }
}

/**
 * One template compiled for matching.
 *
 * @property alwaysCandidate true when no anchor set exists (templates made only of typed slots): always matched.
 */
internal class CompiledTemplate(
    val source: String,
    val intentIndex: Int,
    val scope: Int,
    val nodes: Array<TemplateNode>,
    anchors: Set<String>,
    val alwaysCandidate: Boolean,
) {
    /** An array and not a set: they are read once, to build the prefilter, and there are over a thousand templates. */
    private val anchorKeys: Array<String> = anchors.toTypedArray()

    /** Keys of words that every useful match contains at least one of (for the prefilter). */
    val anchors: Set<String> get() = anchorKeys.toSet()

    val start: TemplateNode get() = nodes[0]
    val endId: Int get() = nodes.size - 1

    /**
     * For a template that is only a slot of names the device knows (`{app}`, or `{stop}` with `known: stops`): the kind
     * of names ([Known]). It matches one of these names and nothing else, and no word of the request is skipped
     * (docs/nlu/stage1-rules.md §2.3).
     */
    val onlyName: String? = nodes[1].slot?.takeIf { nodes.size == 3 }?.kindOfNames

    /** Whether the template has no word of its own, only slots and letters: "{line} ב{stop}". */
    val wordless: Boolean = nodes.none { it.keys.isNotEmpty() }

    /** Keys of every literal word in the template. */
    val literalKeys: Set<String> get() = nodes.flatMapTo(HashSet()) { it.keys }

    /**
     * The names of the slots that lie on every way through the template, so that a match without a value for one
     * skipped it: "[היום] {days}" needs its slot, "<battery_word> (חלשה|נמוכה)" and "[של {kind}]" do not.
     */
    val neededSlots: Set<String> by lazy {
        nodes.filter { it.kind == NodeKind.SLOT && !reachesEndWithout(it.id) }.mapNotNullTo(HashSet()) { it.slotName }
    }

    private fun reachesEndWithout(skipped: Int): Boolean {
        val seen = BooleanArray(nodes.size)
        val pending = ArrayDeque<Int>()
        pending += start.id
        seen[start.id] = true
        while (pending.isNotEmpty()) {
            val id = pending.removeLast()
            if (id == endId) return true
            for (next in nodes[id].next) {
                if (next != skipped && !seen[next]) {
                    seen[next] = true
                    pending += next
                }
            }
        }
        return false
    }
}

/**
 * Compiles `ozer-sentences/1` templates into [CompiledTemplate] graphs (docs/nlu/stage1-rules.md §2).
 *
 * [lexicon] is the lexicon the templates see (the global one with the tool's pack overlaid, [Lexicon.overlay]).
 * [slotVocabulary] gives the words that can fill an enum or boolean slot; they anchor templates that have no
 * mandatory literal word ("{state} [את] <torch_word>" is anchored by the torch words, "{command}" by the commands).
 *
 * Literal text is tokenized like user input, so "ב-" is the proclitic ב and "7:30" is a time. A proclitic written as
 * its own token ("ל <list_word>") or glued to the next element ("ל{contact}", "ב(גוגל|יוטיוב)", "[ש]{text}") becomes a
 * proclitic node, which matches a split-off prefix ("לרשימת", "בוויז") or a separate one ("ל 0541234567").
 * A word glued to a group of single words is concatenated with them ("תזכורת[ות]"), as in hassil.
 *
 * What templates have in common (a rule, a verb's forms, a word) is worked out once, and held once by all of them;
 * [words] may be shared by the compilers of several lexicons. Not thread-safe.
 */
internal class TemplateCompiler(
    private val lexicon: Lexicon,
    private val words: Words = Words(),
    private val slotVocabulary: (SlotSpec) -> Set<String> = { emptySet() },
) {
    /** What is made of literal texts, once for each: the same few words fill all the templates. */
    class Words {
        private val tokens = HashMap<String, List<Token>>()
        private val nodes = HashMap<List<String>, NodeWords>()

        /** The word tokens of [text]. */
        fun tokens(text: String): List<Token> =
            tokens.getOrPut(text) { Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT } }

        /** A node's words, the same ones for the same [keys] in the same order. */
        fun node(keys: Collection<String>): NodeWords {
            val list = keys.toList()
            return nodes.getOrPut(list) { NodeWords(list.toSet()) }
        }
    }

    /** A verb's forms: the one-word ones, which share a node, and the others word by word. */
    private class VerbWords(val singles: NodeWords, val multi: List<List<Token>>)

    private val parsedRules = HashMap<String, SequenceElement>()
    private val verbWords = HashMap<String, VerbWords>()
    private val listsWithHome = HashMap<String?, Boolean>()

    /** Whether [slot] is a place, or a value of a list that has "הביתה". */
    private fun isPlace(slot: SlotSpec): Boolean = slot.type == SlotType.PLACE ||
        (slot.type == SlotType.ENUM && listsWithHome.getOrPut(slot.list) { HOME in slotVocabulary(slot) })

    /** Compiles [template] of [intent]; throws [TemplateSyntaxException] on any error. */
    fun compile(template: String, intent: IntentSpec, intentIndex: Int = 0, scope: Int = 0): CompiledTemplate {
        val root = TemplateParser.parse(template)
        val builder = Builder(template, intent)
        val start = builder.add(NodeKind.START)
        val result = builder.sequence(root, listOf(start.id), procliticGlue = false, rules = emptyList())
        if (builder.nodes.size == 1) throw TemplateSyntaxException(template, -1, "template has no words or slots")
        val end = builder.add(NodeKind.END)
        builder.link(result.frontier, end.id)
        val nodes = builder.finish()

        val literalKeys = nodes.flatMapTo(LinkedHashSet()) { it.keys }
        // Very common function words ("את", "לי", "של") would make almost every template a candidate.
        val anchors = literalKeys.filterTo(HashSet()) { it !in WEAK_ANCHORS }.ifEmpty { HashSet(literalKeys) }
        // When every word but a weak one is optional ("{state} את {kind} [בבלוטות׳]"), the weak word anchors it too:
        // the optional ones alone would make it a candidate only when one of them is said.
        if (result.mandatoryLiteral && readsWithoutStrongWords(nodes)) anchors += literalKeys
        var always = false
        if (!result.mandatoryLiteral) {
            for (node in nodes) {
                val spec = node.slot ?: continue
                when (spec.type) {
                    SlotType.ENUM, SlotType.BOOLEAN -> anchors += slotVocabulary(spec)
                    SlotType.TEXT, SlotType.CONTACT, SlotType.APP, SlotType.PLACE, SlotType.LIST -> Unit
                    else -> always = true
                }
            }
            if (anchors.isEmpty()) always = true
        }
        return CompiledTemplate(template, intentIndex, scope, nodes, anchors, always)
    }

    private class Result(val frontier: List<Int>, val mandatoryLiteral: Boolean)

    private fun wordTokens(text: String): List<Token> = words.tokens(text)

    private fun verbWords(forms: List<String>): VerbWords {
        val singles = LinkedHashSet<String>()
        val multi = ArrayList<List<Token>>()
        for (form in forms) {
            val tokens = wordTokens(form)
            when (tokens.size) {
                0 -> Unit
                1 -> singles += tokens[0].key
                else -> multi += tokens
            }
        }
        return VerbWords(words.node(singles), multi)
    }

    /** Whether some reading of the template ([nodes], edges to larger ids) has no literal word but [WEAK_ANCHORS]. */
    private fun readsWithoutStrongWords(nodes: Array<TemplateNode>): Boolean {
        val reached = BooleanArray(nodes.size)
        reached[0] = true
        for (node in nodes) {
            if (!reached[node.id]) continue
            if (node.kind == NodeKind.END) return true
            if (node.keys.isNotEmpty() && node.keys.none { it in WEAK_ANCHORS }) continue
            for (n in node.next) reached[n] = true
        }
        return false
    }

    private inner class Builder(val template: String, val intent: IntentSpec) {
        val nodes = ArrayList<TemplateNode>()
        private val edges = ArrayList<MutableSet<Int>>()

        /** How many optional parts the element being compiled is in. */
        private var optionalDepth = 0

        fun add(
            kind: NodeKind,
            words: NodeWords = NodeWords.NONE,
            stack: String = "",
            slotName: String = "",
            slot: SlotSpec? = null,
        ): TemplateNode {
            val node = TemplateNode(nodes.size, kind, words, stack, slotName, slot, needed = optionalDepth == 0)
            nodes += node
            edges.add(LinkedHashSet())
            return node
        }

        private fun addWords(keys: Collection<String>): TemplateNode = add(NodeKind.WORDS, words.node(keys))

        fun link(frontier: List<Int>, to: Int) {
            for (f in frontier) edges[f] += to
        }

        fun finish(): Array<TemplateNode> {
            for (node in nodes) node.next = edges[node.id].toIntArray()
            for (node in nodes) {
                if (node.kind == NodeKind.PROCLITIC) {
                    node.beforeSlot = node.next.any { nodes[it].kind == NodeKind.SLOT }
                }
            }
            val asks = nodes.any { it.kind == NodeKind.WORDS && it.needed && it.keys.any(QuestionWords::asks) }
            for (node in nodes) node.asked = asks
            val places = nodes.filter { it.slot?.let(::isPlace) == true }
            for (place in places) {
                place.role = role(place, places)
                place.wordsBefore = nodes.filter { place.id in it.next }.flatMapTo(HashSet()) { it.keys }
            }
            return nodes.toTypedArray()
        }

        /** The role of [place], one of the [places] of the template. Marks the מ before it ([TemplateNode.said]). */
        private fun role(place: TemplateNode, places: List<TemplateNode>): PlaceRole? {
            val before = nodes.filter { place.id in it.next }
            val from = before.filter { it.stack == FROM }
            if (from.isEmpty()) return PlaceRole.PLACE
            // A list says itself what its values are ("מהבית").
            if (place.slot?.type != SlotType.PLACE) return null
            if (!place.slot.required) from.forEach { it.said = true }
            val goes = places.any { to ->
                nodes.any { to.id in it.next && leadsTo(it) && reaches(place, it) }
            }
            val afterDestination = from.size == before.size && places.any { to -> from.any { reaches(to, it) } }
            return if (afterDestination && !goes) PlaceRole.START_AFTER_DESTINATION else PlaceRole.START
        }

        private fun leadsTo(node: TemplateNode): Boolean = node.stack == TO || node.keys.any { it in TOWARD }

        /** Whether a reading of the template may come to [to] after [from]. Edges go to larger ids. */
        private fun reaches(from: TemplateNode, to: TemplateNode): Boolean {
            val reached = BooleanArray(nodes.size)
            reached[from.id] = true
            for (id in from.id..to.id) if (reached[id]) for (n in nodes[id].next) reached[n] = true
            return from.id < to.id && reached[to.id]
        }

        fun sequence(seq: SequenceElement, from: List<Int>, procliticGlue: Boolean, rules: List<String>): Result {
            var frontier = from
            var mandatory = false
            var i = 0
            val elements = seq.elements
            while (i < elements.size) {
                val element = elements[i]
                val glued = seq.glued[i] && i + 1 < elements.size
                val next = if (glued) elements[i + 1] else null
                val glueHere = if (i == elements.size - 1) procliticGlue && !seq.trailingSpace else glued
                // hassil-style concatenation: "תזכורת[ות]", "(שעון|שעונים)מעורר".
                if (element is TextElement && next is GroupElement) {
                    val concat = concatWordGroup(element, next, frontier)
                    if (concat != null) {
                        frontier = concat.frontier
                        mandatory = mandatory || concat.mandatoryLiteral
                        i += 2
                        continue
                    }
                }
                if (element is GroupElement && next is TextElement) {
                    val concat = concatGroupWord(element, next, frontier)
                    if (concat != null) {
                        frontier = concat.frontier
                        mandatory = mandatory || concat.mandatoryLiteral
                        i += 2
                        continue
                    }
                }
                val r = element(element, frontier, glueHere, rules)
                frontier = r.frontier
                mandatory = mandatory || r.mandatoryLiteral
                i++
            }
            return Result(frontier, mandatory)
        }

        private fun element(
            element: Element,
            frontier: List<Int>,
            procliticGlue: Boolean,
            rules: List<String>,
        ): Result = when (element) {
            is TextElement -> text(element, frontier, procliticGlue)

            is GroupElement -> group(element, frontier, procliticGlue, rules)

            is SlotElement -> {
                val spec = intent.slots[element.name]
                    ?: fail(element.pos, "unknown slot {${element.name}} (not in the tool's params)")
                val heads = element.head?.let { headWords(element, it, spec) }.orEmpty()
                val head = heads.mapTo(LinkedHashSet()) { it.first() }
                val node = add(NodeKind.SLOT, words.node(head), slotName = element.name, slot = spec)
                val alone = heads.filter { it.size == 1 }.mapTo(HashSet()) { it.first() }
                node.seconds = heads.filter { it.size > 1 && it.first() !in alone }
                    .groupBy({ it.first() }, { it.last() }).mapValues { it.value.toSet() }
                node.said = element.said
                node.headed = head.isNotEmpty()
                node.digits = element.digits
                if (element.digits != null && spec.type != SlotType.INTEGER) {
                    fail(element.pos, "{${element.name}}: only an integer has a number of digits")
                }
                link(frontier, node.id)
                Result(listOf(node.id), mandatoryLiteral = head.isNotEmpty())
            }

            is VerbElement -> verb(element, frontier)

            is RuleElement -> rule(element, frontier, procliticGlue, rules)
        }

        private fun text(element: TextElement, frontier: List<Int>, procliticGlue: Boolean): Result {
            val tokens = wordTokens(element.text)
            var f = frontier
            var mandatory = false
            for ((k, token) in tokens.withIndex()) {
                val glued = procliticGlue && k == tokens.size - 1
                val node = if (isProclitic(token, glued)) {
                    add(NodeKind.PROCLITIC, stack = token.key)
                } else {
                    mandatory = true
                    addWords(listOf(token.key))
                }
                link(f, node.id)
                f = listOf(node.id)
            }
            return Result(f, mandatory)
        }

        private fun group(
            element: GroupElement,
            frontier: List<Int>,
            procliticGlue: Boolean,
            rules: List<String>,
        ): Result {
            if (!element.optional) return alternatives(element, frontier, procliticGlue, rules)
            optionalDepth++
            return alternatives(element, frontier, procliticGlue, rules).also { optionalDepth-- }
        }

        private fun alternatives(
            element: GroupElement,
            frontier: List<Int>,
            procliticGlue: Boolean,
            rules: List<String>,
        ): Result {
            val out = LinkedHashSet<Int>()
            var mandatory = !element.optional
            // Single-word alternatives share one node; the others are compiled one by one.
            val singles = LinkedHashSet<String>()
            val others = ArrayList<SequenceElement>()
            for (alt in element.alternatives) {
                val glue = procliticGlue && !alt.trailingSpace
                val word = singleWord(alt)
                if (word != null && !isProclitic(word, glue)) singles += word.key else others += alt
            }
            if (singles.isNotEmpty()) {
                val node = addWords(singles)
                link(frontier, node.id)
                out += node.id
            }
            for (alt in others) {
                if (alt.isEmpty) {
                    out += frontier
                    mandatory = false
                    continue
                }
                val r = sequence(alt, frontier, procliticGlue, rules)
                out += r.frontier
                if (!r.mandatoryLiteral) mandatory = false
            }
            if (element.optional) out += frontier
            return Result(out.toList(), mandatory)
        }

        private fun verb(element: VerbElement, frontier: List<Int>): Result {
            val verb = verbWords.getOrPut(element.name) {
                val forms = lexicon.verbs[element.name]?.all
                    ?: fail(element.pos, "unknown verb ~${element.name} (not in the lexicon)")
                verbWords(forms)
            }
            if (verb.singles.keys.isEmpty() && verb.multi.isEmpty()) {
                fail(element.pos, "verb ~${element.name} has no forms")
            }
            val out = ArrayList<Int>()
            if (verb.singles.keys.isNotEmpty()) {
                val node = add(NodeKind.WORDS, verb.singles)
                link(frontier, node.id)
                out += node.id
            }
            for (tokens in verb.multi) {
                var f = frontier
                for (token in tokens) {
                    val node = if (token.type == TokenType.PROCLITIC) {
                        add(NodeKind.PROCLITIC, stack = token.key)
                    } else {
                        addWords(listOf(token.key))
                    }
                    link(f, node.id)
                    f = listOf(node.id)
                }
                out += f
            }
            return Result(out, mandatoryLiteral = true)
        }

        private fun rule(
            element: RuleElement,
            frontier: List<Int>,
            procliticGlue: Boolean,
            rules: List<String>,
        ): Result {
            val name = element.name
            if (name in
                rules
            ) {
                fail(element.pos, "rule <$name> refers to itself (${(rules + name).joinToString(" → ")})")
            }
            val from = nodes.size
            val result = sequence(ruleBody(name, element.pos), frontier, procliticGlue, rules + name)
            if (element.said) for (id in from until nodes.size) nodes[id].said = true
            return result
        }

        /** The body of rule [name], as one group of its alternatives. */
        private fun ruleBody(name: String, position: Int): SequenceElement {
            val body = lexicon.rules[name] ?: fail(position, "unknown rule <$name> (not in the lexicon)")
            return parsedRules.getOrPut(name) {
                try {
                    TemplateParser.parse("($body)")
                } catch (e: TemplateSyntaxException) {
                    fail(position, "rule <$name> is invalid: ${e.reason} in \"$body\"")
                }
            }
        }

        /** What the text of [slot] starts with, the words of rule [name]: "{title:event_noun}". */
        private fun headWords(slot: SlotElement, name: String, spec: SlotSpec): List<List<String>> {
            if (spec.type != SlotType.TEXT && spec.type != SlotType.PLACE) {
                fail(slot.pos, "{${slot.name}:$name}: only a text or a place starts with given words")
            }
            return oneOrTwoWords(ruleBody(name, slot.pos), listOf(name))
                ?: fail(slot.pos, "{${slot.name}:$name}: the rule <$name> has more than one or two words")
        }

        /** The keys of the words of [seq] when it is a choice of a word or two ("פגישה", "יום הולדת"), else null. */
        private fun oneOrTwoWords(seq: SequenceElement, rules: List<String>): List<List<String>>? {
            if (seq.elements.all { it is TextElement }) {
                val words = seq.elements.flatMap { wordTokens((it as TextElement).text) }.map { it.key }
                return if (words.size in 1..2) listOf(words) else null
            }
            return when (val element = seq.elements.singleOrNull()) {
                is GroupElement -> element.takeUnless { it.optional }?.alternatives
                    ?.flatMap { oneOrTwoWords(it, rules) ?: return null }

                is RuleElement -> element.name.takeIf { it !in rules }
                    ?.let { oneOrTwoWords(ruleBody(it, element.pos), rules + it) }

                else -> null
            }
        }

        /** "תזכורת[ות]": a word glued to a group of single words is concatenated with each of them. */
        private fun concatWordGroup(text: TextElement, group: GroupElement, frontier: List<Int>): Result? {
            val tokens = wordTokens(text.text)
            val last = tokens.lastOrNull() ?: return null
            if (isProclitic(last, glued = true)) return null
            val suffixes = group.alternatives.map { if (it.isEmpty) "" else singleWord(it)?.key ?: return null }
            if (suffixes.any { it.isNotEmpty() && HebrewLetters.isProcliticStack(it) && it.length == 1 }) return null
            var f = frontier
            for (token in tokens.dropLast(1)) {
                val node = addWords(listOf(token.key))
                link(f, node.id)
                f = listOf(node.id)
            }
            val keys = LinkedHashSet<String>()
            for (suffix in suffixes) keys += HebrewNormalizer.key(last.text + suffix)
            if (group.optional) keys += last.key
            val node = addWords(keys)
            link(f, node.id)
            return Result(listOf(node.id), mandatoryLiteral = true)
        }

        /** "(שעון|שעונים)מעורר": a group of single (non-proclitic) words glued to a word is concatenated with it. */
        private fun concatGroupWord(group: GroupElement, text: TextElement, frontier: List<Int>): Result? {
            val tokens = wordTokens(text.text)
            val first = tokens.firstOrNull() ?: return null
            val prefixes = group.alternatives.map { if (it.isEmpty) null else singleWord(it) ?: return null }
            if (prefixes.any { it != null && isProclitic(it, glued = true) }) return null
            val keys = LinkedHashSet<String>()
            for (p in prefixes) keys += HebrewNormalizer.key((p?.text ?: "") + first.text)
            if (group.optional) keys += first.key
            val node = addWords(keys)
            link(frontier, node.id)
            var f = listOf(node.id)
            for (token in tokens.drop(1)) {
                val n = addWords(listOf(token.key))
                link(f, n.id)
                f = listOf(n.id)
            }
            return Result(f, mandatoryLiteral = true)
        }

        /** The only word token of [seq] when it is a single literal word, else null. */
        private fun singleWord(seq: SequenceElement): Token? {
            val element = seq.elements.singleOrNull() as? TextElement ?: return null
            return wordTokens(element.text).singleOrNull()
        }

        private fun isProclitic(token: Token, glued: Boolean): Boolean =
            token.type == TokenType.PROCLITIC || (glued && HebrewLetters.isProcliticStack(token.key))

        private fun fail(position: Int, reason: String): Nothing =
            throw TemplateSyntaxException(template, position, reason, intent.toolId)
    }

    private companion object {
        /** Words that do not anchor a template when it has other literal words (docs/nlu/stage1-rules.md §1.4). */
        val WEAK_ANCHORS: Set<String> = setOf(
            "את", "לי", "לנו", "לך", "אותי", "אותנו", "של", "על", "עם", "אל", "גם", "זה", "זאת", "יש", "אני", "בבקשה",
            "עכשיו", "רק", "כל", "עוד",
        ).mapTo(HashSet()) { HebrewNormalizer.key(it) }

        /** The letters of where a trip starts and where it goes, and the words that may stand in place of the ל. */
        const val FROM = "מ"
        const val TO = "ל"
        val TOWARD: Set<String> = setOf("אל", "לכיוון", "בכיוון", "עד").mapTo(HashSet()) { HebrewNormalizer.key(it) }
        val HOME: String = HebrewNormalizer.key("הביתה")
    }
}
