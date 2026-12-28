package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.compound.CompoundRecognizer
import io.github.efrul.ozersheli.nlu.compound.SeveralPeople
import io.github.efrul.ozersheli.nlu.lattice.FillerPhrase
import io.github.efrul.ozersheli.nlu.lattice.Lattice
import io.github.efrul.ozersheli.nlu.lattice.LatticeBuilder
import io.github.efrul.ozersheli.nlu.lattice.Respacer
import io.github.efrul.ozersheli.nlu.lattice.UnitKind
import io.github.efrul.ozersheli.nlu.lattice.Vocabulary
import io.github.efrul.ozersheli.nlu.match.Addresses
import io.github.efrul.ozersheli.nlu.match.HebrewFuzzy
import io.github.efrul.ozersheli.nlu.match.MatchContext
import io.github.efrul.ozersheli.nlu.match.Matcher
import io.github.efrul.ozersheli.nlu.match.PlaceNames
import io.github.efrul.ozersheli.nlu.match.SlotCapture
import io.github.efrul.ozersheli.nlu.match.SpokenValues
import io.github.efrul.ozersheli.nlu.match.TemplateMatch
import io.github.efrul.ozersheli.nlu.match.ToolNames
import io.github.efrul.ozersheli.nlu.slots.AnotherTime
import io.github.efrul.ozersheli.nlu.slots.HebrewBooleans
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.HourByEvent
import io.github.efrul.ozersheli.nlu.slots.HouseNumbers
import io.github.efrul.ozersheli.nlu.slots.MeaningfulWords
import io.github.efrul.ozersheli.nlu.slots.RangeOnDay
import io.github.efrul.ozersheli.nlu.slots.SlotParsers
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenInText
import io.github.efrul.ozersheli.nlu.slots.WhenWords
import io.github.efrul.ozersheli.nlu.slots.ZmanTimes
import io.github.efrul.ozersheli.nlu.template.CompiledTemplate
import io.github.efrul.ozersheli.nlu.template.NodeKind
import io.github.efrul.ozersheli.nlu.template.TemplateCompiler
import io.github.efrul.ozersheli.nlu.template.TemplateSyntaxException
import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.KeyboardLayout
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import java.time.LocalTime
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap

/**
 * Stage-1 recognizer: Hebrew sentence templates matched with rules (docs/nlu/stage1-rules.md).
 *
 * The pipeline per request: normalization → tokenization → lattice (proclitic splits, fillers, joins) → prefilter by
 * anchor words → DP matching of every candidate template with Dicio-style scoring → slot parsing → ranking.
 * [recognizeCompound] splits multi-part requests (sequences, "אם", "כש") and recognizes each part.
 *
 * Construction compiles every template once (keep the instance; it is immutable and thread-safe).
 *
 * @param intents every tool the recognizer knows. Each tool's [IntentSpec.lexicon] (its pack's lexicon) is overlaid on
 *   [lexicon] for that tool's templates only ([Lexicon.overlay]).
 * @param lexicon the global lexicon (`nlu-data/he`, see [io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml.loadDir]).
 * @param strict when true (the default) an invalid template throws [TemplateSyntaxException]; when false it is
 *   skipped and listed in [compileErrors].
 */
class RuleRecognizer @JvmOverloads constructor(
    intents: List<IntentSpec>,
    private val lexicon: Lexicon,
    private val config: NluConfig = NluConfig(),
    strict: Boolean = true,
) : Recognizer {
    private val intents: List<IntentSpec> = intents.map(::withZmanim)
    private val fuzzy = HebrewFuzzy(lexicon.confusions, lexicon.words)

    /** One lexicon scope per distinct pack lexicon (scope 0: the global lexicon alone). */
    private val scopeLexicons: List<Lexicon>
    private val intentScope: IntArray
    private val parsers: List<SlotParsers>
    private val templates: List<CompiledTemplate>

    /** The slots that a template cannot be matched in full without ([CompiledTemplate.neededSlots]), by [slotKey]. */
    private val neededSlots: Map<String, Set<String>>
    private val vocabulary: Vocabulary

    /** The words of the [vocabulary] that some sentence, list or value has: "מטבח" is only known not to be "מטבע". */
    private val sentenceWords: Vocabulary
    private val places: PlaceNames
    private val addresses: Addresses
    private val latticeBuilder: LatticeBuilder
    private val respacer: Respacer
    private val prefilter: Prefilter

    /**
     * The prefilter of the templates of some kinds only: a part of a compound request read against the few trigger
     * tools does not look for the anchors of all the others (fuzzily, the costly part).
     */
    private val kindPrefilters = ConcurrentHashMap<Set<IntentKind>, Prefilter>()
    private val compound: CompoundRecognizer
    private val commandForms: Set<String>

    /** The verbs that each verb form is of, by its key: [MatchContext.isOtherVerb]. */
    private val verbsOf: Map<String, Set<String>>

    /** Keys of the negation words ("לא", "אל"): a negation before a command is never skipped. */
    private val negations: Set<String> = lexicon.negations.flatMapTo(HashSet()) { keysOf(it) }

    private val kinds: Map<String, IntentKind> = this.intents.associate { it.toolId to it.kind }
    private val slots: Map<String, Map<String, SlotSpec>>

    /** Templates that failed to compile (only when not strict). */
    val compileErrors: List<TemplateSyntaxException>

    /** Number of compiled templates. */
    val templateCount: Int get() = templates.size

    init {
        val scopeIds = LinkedHashMap<Lexicon, Int>()
        scopeIds[Lexicon()] = 0
        val lexicons = arrayListOf(lexicon)
        intentScope = IntArray(this.intents.size) { i ->
            val pack = this.intents[i].lexicon
            scopeIds.getOrPut(pack) {
                lexicons += lexicon.overlay(pack)
                lexicons.size - 1
            }
        }
        scopeLexicons = lexicons
        parsers = scopeLexicons.map { SlotParsers(it, fuzzy) }

        val errors = ArrayList<TemplateSyntaxException>()
        val compiled = ArrayList<CompiledTemplate>()
        val literals = TemplateCompiler.Words()
        val compilers = scopeLexicons.mapIndexed { s, lex ->
            TemplateCompiler(lex, literals) { spec -> slotWords(s, spec) }
        }
        for ((i, intent) in this.intents.withIndex()) {
            val s = intentScope[i]
            for (sentence in intent.sentences) {
                try {
                    val t = compilers[s].compile(sentence, intent, i, s)
                    checkLists(t, s, intent)
                    compiled += t
                } catch (e: TemplateSyntaxException) {
                    val error = if (e.toolId == null) e.withTool(intent.toolId) else e
                    if (strict) throw error
                    errors += error
                }
            }
        }
        templates = compiled
        compileErrors = errors
        neededSlots = compiled.filter { it.neededSlots.isNotEmpty() }
            .associate { slotKey(this.intents[it.intentIndex].toolId, it.source) to it.neededSlots }

        // Vocabulary: every word any scope knows.
        val words = HashSet<String>()
        val verbForms = HashSet<String>()
        val commandForms = HashSet<String>()
        val verbsOf = HashMap<String, MutableSet<String>>()
        for (t in templates) words += t.literalKeys
        // A scope knows the global lexicon's words and its own pack's (Lexicon.overlay), so each lexicon is read once.
        for (lex in listOf(lexicon) + scopeIds.keys.drop(1)) {
            for ((verb, forms) in lex.verbs) {
                for (f in forms.inf) verbForms += keysOf(f)
                for (f in forms.fut + forms.imp) commandForms += keysOf(f)
                for (f in forms.all) keysOf(f).singleOrNull()?.let { verbsOf.getOrPut(it, ::HashSet) += verb }
            }
            for (f in lex.fillers) words += keysOf(f)
        }
        verbForms += commandForms
        for (f in lexicon.leadingFillers + lexicon.trailingFillers) words += keysOf(f)
        words += SlotParsers.VOCABULARY
        for (p in parsers) p.addVocabulary(words)
        val markers = lexicon.sequenceConnectors + lexicon.triggerMarkers + lexicon.conditionMarkers +
            lexicon.unlessMarkers + lexicon.negations + lexicon.repeatMarkers + lexicon.recurringWords
        for (m in markers) words += keysOf(m)
        val traps = lexicon.traps.mapTo(HashSet()) { HebrewNormalizer.key(it) }
        sentenceWords = Vocabulary(words.toSet(), verbForms, emptySet())
        words += traps
        vocabulary = Vocabulary(words, verbForms, traps)
        places = PlaceNames(lexicon.places)
        addresses = Addresses(places, fuzzy)
        this.commandForms = commandForms
        this.verbsOf = verbsOf
        latticeBuilder = LatticeBuilder(vocabulary, fillerPhrases(), places)
        respacer = Respacer(vocabulary, places)

        prefilter = Prefilter.of(templates)

        val startWords = HashSet<String>()
        for (t in templates) startWords += firstWords(t)
        slots = this.intents.associate { it.toolId to it.slots }
        fun needed(reading: Interpretation) = neededSlots[slotKey(reading.toolId, reading.matchedSentence)].orEmpty()
        compound = CompoundRecognizer(
            lexicon = lexicon,
            config = config,
            commandForms = commandForms,
            infinitives = verbForms - commandForms,
            startWords = startWords,
            restorable = this.intents.filter { it.restorable }.mapTo(HashSet()) { it.toolId },
            kindOf = { toolId -> kinds[toolId] ?: IntentKind.ACTION },
            needsSlot = { reading -> needed(reading).isNotEmpty() },
            leavesOutItem = { reading ->
                val spec = slots[reading.toolId].orEmpty()
                needed(reading).any { it !in reading.params && spec[it]?.type == SlotType.ENUM }
            },
            // "ותגביר את הצלצול": without its {mode} the tool would do its default, and the phone be silent.
            runsByDefault = { reading ->
                val spec = slots[reading.toolId].orEmpty()
                needed(reading).any { name ->
                    name !in reading.params && spec[name]?.let { it.type == SlotType.ENUM && !it.required } == true
                }
            },
            isWhole = { reading ->
                val spec = slots[reading.toolId].orEmpty()
                reading.missing.all { spec[it]?.type == SlotType.DATETIME }
            },
            // "נווט לסבתא, הרצל 5, ותשלח לה הודעה": an address between two requests is no third one.
            recognizeSpan = { text, context -> recognizeSpan(text, context).filterNot { it.isAddress } },
            hasTriggers = this.intents.any { it.kind == IntentKind.TRIGGER },
        )
    }

    override fun recognize(text: String, context: RecognitionContext): List<Interpretation> =
        readings(ZmanTimes.listed(text), context)

    private fun readings(text: String, context: RecognitionContext): List<Interpretation> {
        val readings = recognizeSpan(text, context).map {
            if (people(it, context) !=
                null
            ) {
                it.copy(mayBeSeveral = true)
            } else {
                it
            }
        }
        // What a sentence says in full stays, for a name may also be a request of its own: "עזרה", "מחשבון".
        val best = readings.firstOrNull()?.takeIf { it.score >= config.executeThreshold }?.specificity
        if (best != null && best.whole && best.freeWords == 0) return readings
        val named = names.read(text) { i, spec, words ->
            val said = Tokenizer.tokenize(words).filter { it.type != TokenType.PUNCT }.map { it.text }
            parsers[intentScope[i]].parse(spec, said, words, context.now)?.value
        }.filter { context.kinds == null || kinds[it.toolId] in context.kinds }.map { reading ->
            // "הדלקה וכיבוי של הגדרה" does not say which of them, and that is asked.
            val command = commandSlots[reading.toolId]?.takeIf { it !in reading.params && it !in reading.missing }
            if (reading.params.isEmpty() &&
                command != null
            ) {
                reading.copy(missing = reading.missing + command)
            } else {
                reading
            }
        }
        return named.ifEmpty { readings }
    }

    private val names = ToolNames(this.intents)

    /** The readings of a request, or of a part of one: only a whole request is the name of a tool. */
    private fun recognizeSpan(text: String, context: RecognitionContext): List<Interpretation> =
        recognizeRanked(text, context).map {
            HourByEvent.leaveOut(it, slots[it.toolId].orEmpty(), text, context.now, context.zmanim)
        }.map { AnotherTime.leaveOut(it, slots[it.toolId].orEmpty(), text, context.now) }

    override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? =
        if (text.isBlank()) null else compoundOf(ZmanTimes.listed(text), context)

    private fun compoundOf(text: String, context: RecognitionContext): CompoundInterpretation? {
        compound.withAsking(text) { recognizeCompound(it, context) }?.let { return it }
        // The compound must beat the best request the text is on its own; a trigger or a condition alone is not one.
        val kinds = context.kinds?.let { it intersect SINGLE_KINDS } ?: SINGLE_KINDS
        fun best(said: String) =
            if (kinds.isEmpty()) null else recognize(said, context.copy(kinds = kinds)).firstOrNull()
        compound.putBackLater(text, context, ::best)?.let { return it }
        compound.withPutBack(text, context, ::best)?.let { return it }
        compound.forSoLong(text, context, ::best)?.let { return it }
        val single = best(text)
        // A reading that takes one of two times that were said is no reason not to look for two requests.
        val whole = single?.let { AnotherTime.disregarded(it, text, context.now) }
        compound.recognize(text, context, whole)?.let { return it }
        val reading = single?.takeIf { it.score >= config.suggestThreshold } ?: return null
        val people = people(reading, context) ?: return null
        return SeveralPeople.each(text, reading, people) {
            recognizeSpan(it, context.copy(kinds = kinds)).firstOrNull()
        }
    }

    /** The people that [reading] is to, when they are several and the tool asks before it goes out to them. */
    private fun people(reading: Interpretation, context: RecognitionContext): List<String>? {
        if (reading.toolId !in askingFirst) return null
        return context.names(Known.CONTACTS)?.let { SeveralPeople.names(reading, it) }
    }

    private val askingFirst: Set<String> = this.intents.filter { it.asksFirst }.mapTo(HashSet()) { it.toolId }

    override fun readAs(
        toolId: String,
        text: String,
        context: RecognitionContext,
        guesser: ToolGuesser?,
    ): Interpretation? {
        val index = intents.indexOfFirst { it.toolId == toolId }
        val intent = intents.getOrNull(index) ?: return null
        val values = SpokenValues(matchContext(latticeBuilder.build(text), context), intentScope[index], context.known)
        val params = values.of(intent.slots) { type, words, taken, most ->
            guesser?.locate(toolId, type, words, taken, most)
        }
        // "תחשיכי את הפנס" is about the flashlight, and which way is not known: it is asked, and the tool's default
        // ("פנס" alone turns it on) does not answer it. A value that may come instead does ("בהירות 40").
        val command = commandSlots[toolId]?.takeIf { it !in params }
            ?.takeIf { params.keys.all { name -> intent.slots.getValue(name).required } }
        val missing = intent.slots.filter { (name, spec) -> spec.required && name !in params }.keys.toList()
        val read = Interpretation(toolId, params, 0.0, Source.MODEL, missing = missing + listOfNotNull(command))
        val which =
            intent.slots.entries.singleOrNull { (name, spec) -> spec.which && name !in params }?.key ?: return read
        return withWhich(read, which, subjects.getOrPut(index) { subjectsOf(index) }, text)
    }

    /**
     * [read] with the value of its slot [which]: what [text] says after one of [subjects], the things that the tool is about.
     * "שטיח של התזכורת להשקות עציצים" was heard for "תמחק את", and the reminder is still said. When none of them is said,
     * the value is asked for: any other one would be a guess ("תורידי לי את העציצים").
     */
    private fun withWhich(read: Interpretation, which: String, subjects: Set<String>, text: String): Interpretation {
        val words = Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }
        val at = words.indexOfFirst { SlotWords.matches(it.text, subjects) }
        if (at < 0) return read.copy(missing = read.missing + which)
        val rest = words.drop(at + 1).dropWhile { word ->
            word.text.length == 1 ||
                HebrewNormalizer.key(word.text).let { it in subjects || it in TemplateCompiler.WEAK_ANCHORS }
        }
        // "התזכורת של מחר": which one is said by its day.
        val others = read.params.values.flatMapTo(HashSet()) { value -> SlotWords.words(value.raw).map(SlotWords::key) }
        if (rest.all { HebrewNormalizer.key(it.text) in others }) return read
        val said = rest.joinToString(" ") { it.text }
        return read.copy(params = read.params + (which to SlotValue.Text(said, said)))
    }

    private val subjects = ConcurrentHashMap<Int, Set<String>>()

    /** What the tool at [index] is about: the words, and no verbs, that most of its sentences have ("תזכורת"). */
    private fun subjectsOf(index: Int): Set<String> {
        val own = templates.filter { it.intentIndex == index }
        val count = HashMap<String, Int>()
        for (t in own) for (key in t.literalKeys) count.merge(key, 1, Int::plus)
        return count.filter { (key, times) ->
            times * 2 >= own.size && key.length > 2 && key !in verbsOf && key !in TemplateCompiler.WEAK_ANCHORS
        }.keys
    }

    /**
     * The slot of a tool that is the command itself, for the tools that can do without it: the {state} of "{state} [את]
     * <torch_word>", whose list has "תדליק" and "תכבה".
     */
    private val commandSlots: Map<String, String> by lazy {
        val slots = HashMap<String, String>()
        for (t in templates) {
            for (id in t.start.next) {
                val node = t.nodes[id]
                val spec = node.slot?.takeIf { it.type == SlotType.ENUM && !it.required } ?: continue
                val list = parsers[t.scope].enumMatcher(spec.list)?.vocabulary.orEmpty()
                if (list.any { it in commandForms }) slots.putIfAbsent(intents[t.intentIndex].toolId, node.slotName)
            }
        }
        slots
    }

    /** Ranked interpretations of [text] (keyboard-layout fallback included). */
    private fun recognizeRanked(text: String, context: RecognitionContext): List<Interpretation> {
        if (text.isBlank()) return emptyList()
        val ranked = withRespaced(text, matchAll(text, context), context)
        val all = if (KeyboardLayout.looksMistyped(text, vocabulary.latinWords)) {
            val converted = matchAll(KeyboardLayout.latinToHebrew(text), context)
            (ranked + converted).groupBy {
                it.interpretation.toolId
            }.values.map { group -> group.sortedWith(ORDER).first() }
        } else {
            ranked
        }
        return withoutMissingNames(all).sortedWith(rankOrder(context))
            .filter { it.interpretation.score >= config.minScore }
            .take(context.maxResults.coerceAtLeast(1))
            // What was left out is read only for the readings returned: every tool has a best reading, and parsing
            // their skipped words as values for all of them costs more than the matching itself.
            .map { r ->
                r.interpretation.copy(
                    unparsed = r.match.skipped.mapNotNull { meaningful(it) },
                    leftOut = r.match.skippedInside.map { it.joinToString(" ") },
                    strange = r.match.skipped.flatMap(::strange),
                ) to r.intent
            }
            .map { (reading, intent) ->
                val moved = WhenInText.move(reading, intent.slots, text, context.now, context.zmanim)
                RangeOnDay.place(moved, intent.slots, context.now)
            }
    }

    /**
     * [readings] with those of a name that the device does not have below the surest of the others that knows every word:
     * such a reading can only fail, so it makes no other one unsure. "תפתח בבבא מציאה ס״ו" is a page of a book, and no app
     * is called so. "יומן גוגל" is asked about when it is not installed, for the calendar leaves "גוגל" out, and so is
     * "תפעיל את המזגן", which may be a song only as any words may.
     */
    private fun withoutMissingNames(readings: List<Ranked>): List<Ranked> {
        val sure = readings.filter { r ->
            r.match.unknownNames == 0 && r.match.skipped.isEmpty() && r.match.captures.none { it.free }
        }.maxOfOrNull { it.interpretation.score }
        if (sure == null || sure < config.executeThreshold) return readings
        val most = sure - config.marginThreshold
        return readings.map { r ->
            val over = r.interpretation.score - most
            if (r.match.unknownNames > 0 && over > 0) r.lowered(over) else r
        }
    }

    /**
     * [ranked] together with a second reading of [text] whose glued words are written apart ([Respacer]), a little
     * lower ([RESPACE_PENALTY]); each tool keeps its better reading.
     */
    private fun withRespaced(text: String, ranked: List<Ranked>, context: RecognitionContext): List<Ranked> {
        val respaced = respacer.respace(text) ?: return ranked
        val second = matchAll(respaced, context).map { it.lowered(RESPACE_PENALTY) }
        return (ranked + second).groupBy { it.interpretation.toolId }.values.map { group ->
            group.sortedWith(ORDER).first()
        }
    }

    /** One interpretation with the facts used for tie-breaking. */
    private class Ranked(val interpretation: Interpretation, val match: TemplateMatch, val intent: IntentSpec) {
        /** The same reading, [penalty] lower. */
        fun lowered(penalty: Double): Ranked {
            val score = (match.score - penalty).coerceAtLeast(0.0)
            return Ranked(interpretation.copy(score = score), match.withScore(score), intent)
        }
    }

    private fun matchAll(text: String, said: RecognitionContext): List<Ranked> {
        val context = said.copy(known = said.known + (Known.ADDRESSES to addresses))
        val lattice = latticeBuilder.build(text)
        if (lattice.tokens.none { it.type != TokenType.PUNCT }) return emptyList()
        val matcher = Matcher(matchContext(lattice, context))
        val bestByIntent = HashMap<Int, TemplateMatch>()
        val listNames = listNames(lattice, context)
        val candidates = candidates(lattice, prefilterFor(context.kinds))
        var ti = candidates.nextSetBit(0)
        while (ti >= 0) {
            val t = templates[ti]
            val intent = intents[t.intentIndex]
            // A template that is only a slot of names reads nothing when the device does not know any.
            val names = t.onlyName?.let { context.names(it)?.isEmpty == false } ?: true
            if ((context.kinds == null || intent.kind in context.kinds) && names) {
                val m = matcher.match(t)?.takeUnless { isCutVerb(it, intent) }
                    ?.let { known(said(it, intent), intent, context) }
                    ?.let {
                        val cut = cutsName(it, intent, listNames, context.names(Known.LISTS))
                        if (cut) it.withScore(it.score * CUT_NAME) else it
                    }
                if (m != null) {
                    val prev = bestByIntent[t.intentIndex]
                    if (prev == null || compareMatches(m, prev) < 0) bestByIntent[t.intentIndex] = m
                }
            }
            ti = candidates.nextSetBit(ti + 1)
        }
        return bestByIntent.map { (i, m) -> Ranked(toInterpretation(intents[i], m), m, intents[i]) }
    }

    /** The names of several words of the lists that there are, as they are said in the request: see [InstalledApps.near]. */
    private fun listNames(lattice: Lattice, context: RecognitionContext): List<List<String>> {
        val names = context.names(Known.LISTS)?.takeIf { it.maxWords > 1 } ?: return emptyList()
        val words = lattice.tokens.filter { it.type != TokenType.PUNCT && it.type != TokenType.PROCLITIC }
            .map { it.text }
        return words.indices.flatMap { i ->
            val bare = words[i].takeIf { it.length > 2 && it[0] in LIST_PREFIXES }?.drop(1)
            (2..minOf(names.maxWords, words.size - i)).flatMap { n ->
                val span = words.subList(i, i + n)
                listOfNotNull(span, bare?.let { listOf(it) + span.drop(1) })
            }
        }.filter { names.distance(it) != null || names.near(it) != null }
    }

    /**
     * Whether [m] takes for a list the start of one of [listNames], as "ציוד" of "תוסיף לרשימת ציוד לטיול פנס", or one that was
     * heard almost right and what comes after it.
     */
    private fun cutsName(
        m: TemplateMatch,
        intent: IntentSpec,
        listNames: List<List<String>>,
        names: InstalledApps?,
    ): Boolean = listNames.isNotEmpty() && names != null && m.captures.any { c ->
        val query = (c.value as? SlotValue.Entity)?.query ?: return@any false
        val words = query.split(' ')
        intent.slots[c.name]?.type == SlotType.LIST &&
            listNames.any { name ->
                val both = minOf(name.size, words.size)
                name.size != words.size && name.subList(0, both) == words.subList(0, both) &&
                    (name.size > words.size || names.distance(name) == null)
            }
    }

    private fun matchContext(lattice: Lattice, context: RecognitionContext) = MatchContext(
        lattice,
        context.now,
        parsers,
        fuzzy,
        commandForms,
        negations,
        context::names,
        verbsOf,
        places,
        context.zmanim,
    )

    /**
     * Whether [m] is a verb alone ("~add"), of a request that says more: "תוסיף חלב" has its item, and is not asked for it
     * (docs/nlu/stage1-rules.md §2.8).
     */
    private fun isCutVerb(m: TemplateMatch, intent: IntentSpec): Boolean =
        m.captures.isEmpty() && m.literalWords == 1 &&
            m.skippedInside.isNotEmpty() && m.template.neededSlots.isEmpty() && intent.slots.values.any { it.required }

    /** [m], lower when it lacks a value that the request has to say, for the tool has no question for it. */
    private fun said(m: TemplateMatch, intent: IntentSpec): TemplateMatch {
        val unsaid = intent.slots.any { (name, spec) ->
            spec.required && !spec.asked && m.captures.none { it.name == name }
        }
        return if (unsaid) m.withScore(m.score * UNSAID_VALUE) else m
    }

    /**
     * [m] with its values checked against the names the device knows (U64): one that is a known name counts as a list
     * item, and one that is none lowers the score by [UNKNOWN_NAME]. A template that is only a slot of names already
     * matches names only. In one with no word of its own ("{line} ב{stop}") the name alone says what was meant: one
     * that the device does not know is a guess after a letter ("5 בכיכר השעון"), and no match without it ("5 תפוחים").
     * A slot of known names only ([SlotSpec.knownOnly]) has no guess: another name is no match, but for a new list's
     * before a colon ([SlotCapture.isNewName]).
     */
    private fun known(m: TemplateMatch, intent: IntentSpec, context: RecognitionContext): TemplateMatch? {
        if (m.template.onlyName == Known.ADDRESSES) return m.withScore(m.score * ONLY_ADDRESS)
        if (m.template.onlyName != null) return m
        val wordless = m.template.wordless
        var found = 0
        var unknown = 0
        var addresses = 0
        for (c in m.captures) {
            val spec = intent.slots[c.name] ?: continue
            if (c.isNewName) {
                found++
                continue
            }
            // No apps means they are not known; a kind given with no names (no automation saved) is known and empty.
            val names = context.names(spec.kindOfNames ?: continue)
            if (names == null) {
                if (spec.knownOnly) return null
                if (wordless && spec.known != null) unknown++
                continue
            }
            val text = when (val v = c.value) {
                is SlotValue.Text -> v.value
                is SlotValue.Entity -> v.query
                else -> continue
            }
            val words = Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }.map { it.text }
            val isKnown = names.distance(words) != null
            when {
                spec.known == Known.ADDRESSES -> if (wordless) if (isKnown) addresses++ else return null

                isKnown -> found++

                spec.knownOnly -> return null

                spec.known != Known.ARTISTS -> unknown++

                // Not all music is known, but "השיר הבא שלי יהיה על אהבה" tells something, and names no song.
                words.any { it in TELLS } -> return m.withScore(m.score * TELLING, unknown = 1)
            }
        }
        if (addresses > 0) {
            // "לחיפה" does not lack where from: it is not asked for that way.
            if (intent.slots.any { (name, spec) -> spec.required && m.captures.none { it.name == name } }) return null
            // It has no word that says what to do, and all of it is known.
            if (m.skipped.isEmpty()) return m.withScore(ONLY_ADDRESS)
        }
        if (found == 0 && unknown == 0) return m
        if (wordless && unknown > 0) {
            return if (m.literalWords > 0) m.withScore(m.score * GUESSED_NAME, unknown = unknown) else null
        }
        // A word of the tool's own besides the verb ("תפעילו את האוטומציה…", "את המאקרו…") says what was meant: an
        // unknown name lowers only a reading that is the verb and the name.
        if (found == 0 && m.literalWords > NAME_ONLY_WORDS) return m
        return m.withScore(if (unknown > 0) m.score * UNKNOWN_NAME else m.score, known = found, unknown = unknown)
    }

    /** An address with the number of its house in digits ([HouseNumbers]); a name that the device knows stays as it is. */
    private fun withHouseInDigits(value: SlotValue, spec: SlotSpec?, m: TemplateMatch): SlotValue =
        if (value is SlotValue.Entity && spec?.type == SlotType.PLACE && spec.known != Known.STOPS &&
            m.knownNames == 0
        ) {
            value.copy(query = HouseNumbers.inDigits(value.query))
        } else {
            value
        }

    private fun toInterpretation(intent: IntentSpec, m: TemplateMatch): Interpretation {
        val params = LinkedHashMap<String, SlotValue>()
        for (c in m.captures) params[c.name] = withHouseInDigits(c.value, intent.slots[c.name], m)
        sharePartOfDay(m.captures, params)
        val missing = intent.slots.filter { (name, spec) -> spec.required && name !in params }.keys.toList()
        return Interpretation(
            toolId = intent.toolId,
            params = params,
            score = m.score,
            source = Source.RULES,
            matchedSentence = m.template.source,
            missing = missing,
            specificity = Specificity(
                m.typedSlots,
                m.freeWords,
                m.literalWords,
                listItems = listItems(m),
                whole = m.whole,
                headed = m.captures.count { it.headed },
                heads = m.captures.count { it.headed && it.words == 1 },
            ),
            mayBeSeveral = params.values.any { it is SlotValue.Text && startsNext(it.value) } ||
                (
                    intent.slots.values.any { it.type == SlotType.LIST } &&
                        params.values.any { it is SlotValue.Text && holdsCommand(it.value) }
                    ),
            isAddress = m.template.wordless && m.captures.any { intent.slots[it.name]?.known == Known.ADDRESSES },
        )
    }

    /** Whether a command comes in the middle of [text], what goes into a list: "חלב ותתקשר", "תדליק את הפנס ותוסיף חלב". */
    private fun holdsCommand(text: String): Boolean =
        keysOf(text).drop(1).any { it in commandForms || (it.startsWith("ו") && it.substring(1) in commandForms) }

    /** Whether [text] is the next request, and no value: "ותתקשר לרופא" of "תבטל את התזכורת ותתקשר לרופא". */
    private fun startsNext(text: String): Boolean =
        keysOf(text).firstOrNull()?.let { it.startsWith("ו") && it.substring(1) in commandForms } == true

    /**
     * A range of two times with a part of day said once, at its end ("בין שבע לתשע בערב"): the part of day is the
     * first one's too, 19:00 to 21:00, and not 07:00 to 21:00. The first takes the reading that comes closest before
     * the second ("בין עשר לשתים עשרה בלילה" is 22:00 to midnight). A second hour that could be either half of the day is
     * the one that comes first after the first: "מאחת עשרה בלילה עד שבע" ends at 07:00, "מתשע עד חמש" at 17:00. With a day
     * of its own the second is no end of the first: "בחמש … ומחר בתשע" is 09:00.
     */
    private fun sharePartOfDay(captures: List<SlotCapture>, params: MutableMap<String, SlotValue>) {
        val times = captures.filter { it.value is SlotValue.Time || it.value is SlotValue.Date }
        for ((a, b) in times.zipWithNext()) {
            if (a.value !is SlotValue.Time || b.value !is SlotValue.Time) continue
            val first = a.value
            val second = b.value
            val clock = HebrewTimes.parseClock(first.raw) ?: continue
            val last = HebrewTimes.parseClock(second.raw) ?: continue
            if (last.ambiguous) {
                val next = HebrewTimes.candidates(last).minByOrNull { minutesUntil(first.time, it) } ?: continue
                params[b.name] = second.copy(time = next)
                continue
            }
            if (!clock.ambiguous) continue
            val end = second.time
            val closest = HebrewTimes.candidates(clock).minByOrNull { minutesUntil(it, end) } ?: continue
            params[a.name] = first.copy(time = closest)
        }
    }

    /** From [from] to the next time it is [to]; a whole day when they are the same. */
    private fun minutesUntil(from: LocalTime, to: LocalTime): Long {
        val gap = java.time.Duration.between(from, to).toMinutes()
        return if (gap > 0) gap else gap + MINUTES_IN_DAY
    }

    /**
     * The part of a skipped run of words that carries a value (U12): a duration, a time, a date or a number
     * ("לעשרים דקות", "בשמונה", "לפני שמונה", "ביום ראשון", "3"), days that repeat ("בימי שישי"), or where a trip starts
     * ("מתל אביב"), as said. Null when the run is only words with no value.
     */
    private fun meaningful(run: List<String>): String? {
        for (len in run.size downTo 1) {
            for (from in 0..run.size - len) {
                val words = run.subList(from, from + len)
                val text = words.joinToString(" ")
                val told = MeaningfulWords.isValue(text) || MeaningfulWords.isRepeat(words) ||
                    (if (len > 1) WhenWords.say(words) else WhenWords.isPartOfThisDay(words[0]))
                if (told) return text
            }
        }
        val keys = run.map { HebrewNormalizer.key(it) }
        val from = keys.indices.firstOrNull { places.placeAfterFrom(keys, it) > 0 } ?: return null
        return run.subList(from, from + places.placeAfterFrom(keys, from)).joinToString(" ")
    }

    /**
     * The words of a skipped [run] that say the request may be about something else: those that no sentence has, "לא"
     * ("זה לא עובד"), a verb that ends or changes things ("תבטלו" of "תבטלו מצב שקט"), and whose it is ("המיקום של דני").
     */
    private fun strange(run: List<String>): List<String> {
        val keys = run.map { HebrewNormalizer.key(it) }
        return run.filterIndexed { i, word ->
            !isKnown(word) || keys[i] in negations || verbsOf[keys[i]].orEmpty().any { it in ENDING } ||
                keys.getOrNull(i - 1) == OF
        }
    }

    /** Whether some sentence or list has [word], as it is or without the letters before it ("לשעון"). */
    private fun isKnown(word: String): Boolean {
        val key = HebrewNormalizer.key(word)
        return (0..MAX_PROCLITICS).any { cut ->
            key.length - cut >= MIN_KNOWN_LETTERS && key.take(cut).all { it in HebrewLetters.PROCLITIC_LETTERS } &&
                sentenceWords.isKnownStem(key.drop(cut))
        }
    }

    /** The prefilter of the templates of [kinds], or of all of them. */
    private fun prefilterFor(kinds: Set<IntentKind>?): Prefilter {
        if (kinds == null || intents.all { it.kind in kinds }) return prefilter
        return kindPrefilters.computeIfAbsent(kinds) { wanted ->
            prefilter.only { intents[templates[it].intentIndex].kind in wanted }
        }
    }

    /**
     * Templates worth matching: those of [filter] with an anchor word in the input (exactly, by skeleton or fuzzily).
     */
    private fun candidates(lattice: Lattice, filter: Prefilter): BitSet {
        val set = BitSet(templates.size)
        for (i in filter.alwaysCandidates) set.set(i)
        val seen = HashSet<String>()
        for (units in lattice.unitsFrom) {
            for (u in units) {
                if (u.kind != UnitKind.WORD && u.kind != UnitKind.PROCLITIC) continue
                if (!seen.add(u.key)) continue
                filter.anchorIndex[u.key]?.forEach { set.set(it) }
                if (u.key.length >= MIN_SKELETON_ANCHOR) filter.skeletonIndex[u.skeleton]?.forEach { set.set(it) }
                if (u.fuzzyEligible && u.key.length >= MIN_FUZZY_ANCHOR) {
                    for (len in u.key.length - 2..u.key.length + 2) {
                        for (a in filter.anchorsByLength[len].orEmpty()) {
                            if (fuzzy.penalty(u.key, a) != null) filter.anchorIndex[a]?.forEach { set.set(it) }
                        }
                    }
                }
            }
        }
        return set
    }

    /**
     * The prefilter indexes of some templates (indices into the recognizer's templates): their anchor words, exactly,
     * by skeleton and by length for fuzzy lookup, and the templates without anchors, which are always matched.
     */
    private class Prefilter(
        val anchorIndex: Map<String, IntArray>,
        val skeletonIndex: Map<String, IntArray>,
        val anchorsByLength: Map<Int, List<String>>,
        val alwaysCandidates: IntArray,
    ) {
        /** The same indexes, with only the templates that [include] accepts. */
        fun only(include: (Int) -> Boolean): Prefilter {
            fun of(index: Map<String, IntArray>) = index.mapValues { (_, templates) -> templates.only(include) }
                .filterValues { it.isNotEmpty() }
            val anchors = of(anchorIndex)
            return Prefilter(anchors, of(skeletonIndex), byLength(anchors.keys), alwaysCandidates.only(include))
        }

        companion object {
            fun of(templates: List<CompiledTemplate>): Prefilter {
                val index = HashMap<String, MutableList<Int>>()
                val skeletons = HashMap<String, MutableList<Int>>()
                val always = ArrayList<Int>()
                for ((ti, t) in templates.withIndex()) {
                    if (t.alwaysCandidate) {
                        always += ti
                        continue
                    }
                    for (a in t.anchors) {
                        index.getOrPut(a) { ArrayList() } += ti
                        if (a.length >= MIN_SKELETON_ANCHOR) {
                            skeletons.getOrPut(HebrewNormalizer.skeleton(a)) { ArrayList() } += ti
                        }
                    }
                }
                val anchorIndex = index.mapValues { it.value.distinct().toIntArray() }
                return Prefilter(
                    anchorIndex = anchorIndex,
                    skeletonIndex = skeletons.mapValues { it.value.distinct().toIntArray() },
                    anchorsByLength = byLength(anchorIndex.keys),
                    alwaysCandidates = always.toIntArray(),
                )
            }

            private fun byLength(anchors: Set<String>): Map<Int, List<String>> =
                anchors.filter { it.length >= MIN_FUZZY_ANCHOR }.groupBy { it.length }

            private fun IntArray.only(include: (Int) -> Boolean): IntArray = filter(include).toIntArray()
        }
    }

    private fun rankOrder(context: RecognitionContext): Comparator<Ranked> = Comparator { a, b ->
        val c = compareMatches(a.match, b.match)
        if (c != 0) return@Comparator c
        if (a.intent.priority != b.intent.priority) return@Comparator b.intent.priority.compareTo(a.intent.priority)
        val al = a.intent.toolId == context.lastToolId
        val bl = b.intent.toolId == context.lastToolId
        if (al != bl) return@Comparator if (al) -1 else 1
        a.intent.toolId.compareTo(b.intent.toolId)
    }

    private fun slotWords(scope: Int, spec: SlotSpec): Set<String> = when (spec.type) {
        SlotType.ENUM -> parsers[scope].enumMatcher(spec.list)?.vocabulary ?: emptySet()
        SlotType.BOOLEAN -> HebrewBooleans.vocabulary + parsers[scope].booleanWords
        else -> emptySet()
    }

    private fun checkLists(t: CompiledTemplate, scope: Int, intent: IntentSpec) {
        for (node in t.nodes) {
            val spec = node.slot ?: continue
            if (spec.type == SlotType.ENUM && parsers[scope].enumMatcher(spec.list) == null) {
                throw TemplateSyntaxException(
                    t.source,
                    -1,
                    "slot {${node.slotName}} uses unknown list '${spec.list}'",
                    intent.toolId,
                )
            }
        }
    }

    private fun fillerPhrases(): List<FillerPhrase> {
        val owners = LinkedHashMap<List<String>, Pair<Boolean, MutableSet<Int>>>()
        val proclitic = HashMap<List<String>, Boolean>()
        fun add(filler: String, scope: Int?) {
            val tokens = Tokenizer.tokenize(filler).filter { it.type != TokenType.PUNCT }
            if (tokens.isEmpty() || (tokens.size == 1 && tokens[0].type == TokenType.PROCLITIC)) return
            val keys = tokens.map { it.key }
            proclitic[keys] = tokens.size > 1 && tokens.last().type == TokenType.PROCLITIC
            val prev = owners[keys]
            if (scope == null) {
                owners[keys] = true to (prev?.second ?: HashSet())
            } else {
                val entry = prev ?: (false to HashSet<Int>())
                entry.second += scope
                owners[keys] = entry
            }
        }
        for (f in lexicon.fillers) add(f, null)
        for (s in 1 until scopeLexicons.size) for (f in scopeLexicons[s].fillers - lexicon.fillers) add(f, s)
        val phrases = owners.map { (keys, o) ->
            FillerPhrase(keys, proclitic[keys] == true, o.first, o.second.toIntArray())
        }

        // A filler that is also anywhere-skippable stays so; the leading ones only start a request, and the trailing
        // ones only end it.
        fun placed(fillers: Set<String>, leading: Boolean) = fillers.mapNotNull { f ->
            val tokens = Tokenizer.tokenize(f).filter { it.type != TokenType.PUNCT }
            val keys = tokens.map { it.key }
            if (tokens.isEmpty() || keys in owners || tokens.last().type == TokenType.PROCLITIC) return@mapNotNull null
            FillerPhrase(keys, false, global = true, scopes = IntArray(0), leading = leading, trailing = !leading)
        }.distinctBy { it.keys }
        return phrases + placed(lexicon.leadingFillers, leading = true) +
            placed(lexicon.trailingFillers, leading = false)
    }

    /** Keys a template can start with (first literal or enum words after optional parts), for compound boundaries. */
    private fun firstWords(t: CompiledTemplate): Set<String> {
        val out = HashSet<String>()
        val visited = BooleanArray(t.nodes.size)
        fun visit(id: Int, depth: Int) {
            if (visited[id] || depth > 3) return
            visited[id] = true
            val node = t.nodes[id]
            when (node.kind) {
                NodeKind.WORDS -> out += node.keys
                NodeKind.SLOT -> out += slotWords(t.scope, node.slot!!).filter { it.length >= 2 }
                else -> Unit
            }
            if (node.kind == NodeKind.START || node.kind == NodeKind.PROCLITIC) {
                for (n in node.next) visit(n, depth + 1)
            }
        }
        visit(0, 0)
        return out
    }

    private companion object {
        /** The letters that may be before a word ("ולשעון"), and the least that is left without them ([isKnown]). */
        const val MAX_PROCLITICS = 2
        const val MIN_KNOWN_LETTERS = 2
        const val OF = "של"

        /** The verbs of the lexicon that say something else than what a request without them asks for. */
        val ENDING = setOf(
            "cancel", "undo", "turn_off", "stop", "pause", "finish", "close", "disconnect", "delete", "remove", "clear",
            "raise", "lower",
        )

        private const val MINUTES_IN_DAY = 24 * 60L

        val SINGLE_KINDS = setOf(IntentKind.ACTION, IntentKind.QUERY)

        /**
         * [intent] with the slots whose value may be said by a zman marked ([SlotSpec.byZmanim]), and those that are only
         * the day of what has its hours apart ([SlotSpec.dayAlone]).
         */
        fun withZmanim(intent: IntentSpec): IntentSpec {
            val slots = intent.slots
            // An alarm rings once; a weekly reminder, a trigger and a condition have an hour that stays.
            val once = intent.kind in SINGLE_KINDS && slots.values.none { it.type == SlotType.WEEKDAYS } &&
                slots.values.none { it.required && it.type != SlotType.TIME && !SlotParsers.isFreeText(it.type) }
            val hasRest = slots.values.any { it.type == SlotType.TIME || it.type == SlotType.DATE }
            return intent.copy(
                slots = slots.mapValues { (_, spec) ->
                    val day = hasRest && spec.type == SlotType.DATETIME && spec.asSaid
                    if (day) return@mapValues spec.copy(dayAlone = true)
                    val moment = spec.type == SlotType.DATETIME || (spec.type == SlotType.TIME && once)
                    if (moment) spec.copy(byZmanim = true) else spec
                },
            )
        }

        /** A template of a tool, as a reading names it ([Interpretation.matchedSentence]). */
        fun slotKey(toolId: String, template: String?): String = "$toolId\u0000$template"
        const val MIN_SKELETON_ANCHOR = 4
        const val MIN_FUZZY_ANCHOR = 3

        /** How much lower a reading with glued words written apart starts ([Respacer]). */
        const val RESPACE_PENALTY = 0.03
        const val EPS = 1e-9

        fun keysOf(text: String): List<String> =
            Tokenizer.tokenize(text).filter { it.type != TokenType.PUNCT }.map { it.key }

        /**
         * Higher score first; at the same score, the more specific reading, as [Specificity.dominates] judges it: fewer
         * words left to free text, then more anchored words (typed values and template words), then more of them the
         * template's own ("היום" written in the template before a date slot that reads it).
         */
        fun compareMatches(a: TemplateMatch, b: TemplateMatch): Int {
            val d = a.score - b.score
            if (d > EPS) return -1
            if (d < -EPS) return 1
            if (a.freeWords != b.freeWords) return a.freeWords.compareTo(b.freeWords)
            val anchoredA = a.typedSlots + a.literalWords
            val anchoredB = b.typedSlots + b.literalWords
            if (anchoredA != anchoredB) return anchoredB.compareTo(anchoredA)
            if (a.literalWords != b.literalWords) return b.literalWords.compareTo(a.literalWords)
            return listItems(b).compareTo(listItems(a))
        }

        /** Typed values that are items of a closed list (a holiday by its name ranks above a date that reads it), and known names. */
        fun listItems(m: TemplateMatch): Int =
            m.captures.count { !it.free && it.value is SlotValue.Enum } + m.knownNames

        /** The score of a reading whose value is no name of its kind, of those the device knows (U64). */
        const val UNKNOWN_NAME = 0.95

        /** What is left of a reading that takes a part of the name of a list for all of it: the whole name is better. */
        const val CUT_NAME = 0.8

        /** The letters before the name of a list: "לסידורים", "בסידורים". */
        const val LIST_PREFIXES = "לבמ"

        /** What is left of a reading by a letter and a name that the device does not know: it is offered, not done. */
        const val GUESSED_NAME = 0.8

        /**
         * The score of a request that is only an address, with no word left out: enough to run when one tool takes it, and
         * clearly less than any sentence that has the same words: "בית מרקחת" is what is around here.
         */
        const val ONLY_ADDRESS = 0.86

        /** The score of a reading that lacks a value which only the request can give ([SlotSpec.asked]). */
        const val UNSAID_VALUE = 0.8

        /** With one of these it is a sentence, and hardly the name of a song. */
        private val TELLS = setOf("היה", "הייתה", "היתה", "היו", "יהיה", "תהיה", "יהיו")

        /** The score of a reading that takes a sentence for a name: it is asked about, and does not run. */
        const val TELLING = 0.85

        /** Template words of a reading that is only a verb and a name ("תפעילו את …"). */
        private const val NAME_ONLY_WORDS = 2

        val ORDER: Comparator<Ranked> = Comparator { a, b -> compareMatches(a.match, b.match) }
    }
}
