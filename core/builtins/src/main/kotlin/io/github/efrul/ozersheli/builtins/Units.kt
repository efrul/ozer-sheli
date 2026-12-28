package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `convert.unit { value, from, to }` → `value`, `text`. Length, area, weight, volume (with the Israeli kitchen cup of 240
 * ml, tablespoon 15 ml and teaspoon 5 ml), temperature and time. Units are given by Hebrew name (singular or plural,
 * with or without ה), by symbol (`ק"מ`, `km`, `°F`) or by id (`km`).
 *
 * The measures of the Sages (`amah`, `tefach`, `kezayit`, `reviit`…) have a size by each [SizeOpinion]: to or from one of today's
 * units `text` says each with its name ("48 סנטימטרים לפי ר׳ חיים נאה, …"), `opinions` lists them and `value` is the first.
 * Between themselves they have one ratio. Without `to`, such a measure is told in the unit that suits its size.
 */
class ConvertUnit(private val numbers: (String) -> Double? = { null }) : Builtin {
    override val id: String = "convert.unit"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val value = Args.requireNumber(args, "value", numbers)
        val from = Args.requireText(args, "from").let {
            Units.find(it)
                ?: throw ArgumentException("unknown unit '$it'")
        }
        val to = Args.text(args, "to")?.let {
            Units.find(it) ?: throw ArgumentException("unknown unit '$it'")
        } ?: Units.todays(value, from) ?: throw ArgumentException("'to' is missing")
        if (from.dimension != to.dimension) {
            throw ArgumentException("cannot convert ${from.id} (${from.dimension}) to ${to.id} (${to.dimension})")
        }
        if (from.isOfSages != to.isOfSages) return@guarded byOpinion(value, from, to)
        val result = Units.convert(value, from, to)
        val text = "${Numbers.format(result, decimals = 2)} ${to.name(result)}"
        BuiltinResult(data = mapOf("value" to Numbers.value(result, decimals = 6), "text" to text, "unit" to to.id))
    }

    private fun byOpinion(value: Double, from: MeasureUnit, to: MeasureUnit): BuiltinResult {
        val measure = if (from.isOfSages) from else to
        val opinions = SizeOpinion.entries.filter { it.volumes || measure.dimension == Units.LENGTH }.map { opinion ->
            val result = Units.convert(value, from, to, opinion)
            val decimals = if (result < TEN) 2 else 1
            Triple(opinion, result, "${Numbers.format(result, decimals)} ${to.name(result)}")
        }
        val told = opinions.map { (opinion, _, text) -> "$text לפי ${opinion.label}" }
        return BuiltinResult(
            data = mapOf(
                "value" to Numbers.value(opinions.first().second, decimals = 6),
                "text" to told.dropLast(1).joinToString(", ") + " ו-" + told.last(),
                "unit" to to.id,
                "said" to if (value == 1.0) from.one else "${Numbers.format(value, decimals = 2)} ${from.many}",
                "opinions" to opinions.map { (opinion, result, text) ->
                    mapOf("name" to opinion.label, "value" to Numbers.value(result, decimals = 6), "text" to text)
                },
            ),
        )
    }

    private companion object {
        const val TEN = 10.0
    }
}

/**
 * Whose sizes the measures of the Sages have: all follow the width of a finger ([finger], in centimeters), and a
 * [volumes] opinion also says those of volume by it, with a revi'it of 10.8 cubic fingers. Rav Moshe Feinstein's are not
 * by his finger, so only his lengths are here.
 */
enum class SizeOpinion(val label: String, internal val finger: Double, internal val volumes: Boolean) {
    NAEH("ר׳ חיים נאה", 2.0, true),
    FEINSTEIN("ר׳ משה פיינשטיין", 53.975 / 24, false),
    CHAZON_ISH("החזון איש", 2.4, true),
}

/** A unit: [factor] converts it to the base unit of its [dimension] (temperatures use [toBase] and [fromBase]). */
class MeasureUnit internal constructor(
    val id: String,
    val dimension: String,
    /** Hebrew name for one, and for other amounts. */
    val one: String,
    val many: String,
    val names: List<String>,
    private val factor: Double = 1.0,
    private val offset: Double = 0.0,
    /** A measure of the Sages: how many fingers it is long, or cubic fingers it holds. */
    private val fingers: Double? = null,
) {
    val isOfSages: Boolean get() = fingers != null

    internal fun factorBy(opinion: SizeOpinion): Double = when {
        fingers == null -> factor
        dimension == Units.LENGTH -> fingers * opinion.finger / CM_IN_METER
        else -> fingers * opinion.finger * opinion.finger * opinion.finger
    }

    fun toBase(value: Double): Double = (value + offset) * factor

    fun fromBase(value: Double): Double = value / factor - offset

    /** The Hebrew name for [amount]. */
    fun name(amount: Double): String = if (amount == 1.0) one else many

    private companion object {
        const val CM_IN_METER = 100.0
    }
}

/** The unit table of [ConvertUnit]. */
object Units {
    private const val CUP_ML = 240.0
    private const val DAY = 86_400.0

    internal const val LENGTH = "length"
    private const val VOLUME = "volume"

    // In fingers.
    private const val TEFACH = 4.0
    private const val AMAH = 6 * TEFACH
    private const val MIL = 2000 * AMAH

    // In cubic fingers: a revi'it is 2 × 2 × 2.7, and an egg and a half.
    private const val REVIIT = 10.8
    private const val EGG = REVIIT / 1.5
    private const val LOG = 6 * EGG

    val ALL: List<MeasureUnit> = listOf(
        // Length, base: meter.
        MeasureUnit("mm", "length", "מילימטר", "מילימטרים", listOf("מ\"מ", "מילימטר", "מילימטרים", "mm"), 0.001),
        MeasureUnit("cm", "length", "סנטימטר", "סנטימטרים", listOf("ס\"מ", "סנטימטר", "סנטימטרים", "סנטי", "cm"), 0.01),
        MeasureUnit("m", "length", "מטר", "מטרים", listOf("מטר", "מטרים", "m"), 1.0),
        MeasureUnit(
            "km",
            "length",
            "קילומטר",
            "קילומטרים",
            listOf("ק\"מ", "קילומטר", "קילומטרים", "קילומטרים", "km"),
            1000.0,
        ),
        MeasureUnit(
            "in",
            "length",
            "אינץ'",
            "אינץ'",
            listOf("אינץ", "אינצ'ים", "אינצים", "in", "inch", "inches"),
            0.0254,
        ),
        MeasureUnit("ft", "length", "רגל", "רגל", listOf("רגל", "רגליים", "פיט", "ft", "feet", "foot"), 0.3048),
        MeasureUnit("yd", "length", "יארד", "יארד", listOf("יארד", "יארדים", "yd", "yard", "yards"), 0.9144),
        MeasureUnit("mi", "length", "מייל", "מייל", listOf("מייל", "מיילים", "מיל", "mi", "mile", "miles"), 1609.344),
        // Area, base: square meter.
        MeasureUnit(
            "sqm",
            "area",
            "מטר רבוע",
            "מטרים רבועים",
            listOf("מ\"ר", "מטר מרובע", "מטרים מרובעים", "m2"),
            1.0,
        ),
        MeasureUnit("dunam", "area", "דונם", "דונם", listOf("דונם", "דונמים", "dunam"), 1000.0),
        MeasureUnit("ha", "area", "הקטר", "הקטר", listOf("הקטר", "הקטרים", "ha", "hectare"), 10_000.0),
        MeasureUnit(
            "sqkm",
            "area",
            "קילומטר רבוע",
            "קילומטרים רבועים",
            listOf("קמ\"ר", "km2"),
            1_000_000.0,
        ),
        // Weight, base: gram.
        MeasureUnit("mg", "weight", "מיליגרם", "מיליגרם", listOf("מ\"ג", "מיליגרם", "מיליגרמים", "mg"), 0.001),
        MeasureUnit("g", "weight", "גרם", "גרם", listOf("גרם", "גרמים", "גר'", "g"), 1.0),
        MeasureUnit(
            "kg",
            "weight",
            "קילו",
            "קילו",
            listOf("ק\"ג", "קילו", "קילוגרם", "קילוגרמים", "קילוגרם", "kg"),
            1000.0,
        ),
        MeasureUnit("t", "weight", "טון", "טון", listOf("טון", "טונות", "t", "ton", "tons"), 1_000_000.0),
        MeasureUnit(
            "lb",
            "weight",
            "פאונד",
            "פאונד",
            listOf("פאונד", "ליברה", "ליברות", "lb", "lbs", "pound", "pounds"),
            453.59237,
        ),
        MeasureUnit(
            "oz",
            "weight",
            "אונקיה",
            "אונקיות",
            listOf("אונקיה", "אונקיות", "אונקייה", "oz", "ounce", "ounces"),
            28.349523125,
        ),
        // Volume, base: milliliter.
        MeasureUnit("ml", "volume", "מיליליטר", "מיליליטר", listOf("מ\"ל", "מיליליטר", "מיליליטרים", "ml"), 1.0),
        MeasureUnit("l", "volume", "ליטר", "ליטר", listOf("ליטר", "ליטרים", "l", "liter", "liters", "litre"), 1000.0),
        MeasureUnit("cup", "volume", "כוס", "כוסות", listOf("כוס", "כוסות", "cup", "cups"), CUP_ML),
        MeasureUnit("tbsp", "volume", "כף", "כפות", listOf("כף", "כפות", "tbsp", "tablespoon", "tablespoons"), 15.0),
        MeasureUnit("tsp", "volume", "כפית", "כפיות", listOf("כפית", "כפיות", "tsp", "teaspoon", "teaspoons"), 5.0),
        MeasureUnit(
            "gal",
            "volume",
            "גלון",
            "גלונים",
            listOf("גלון", "גלונים", "gal", "gallon", "gallons"),
            3785.411784,
        ),
        // Temperature, base: Celsius.
        MeasureUnit(
            "c",
            "temperature",
            "מעלה צלזיוס",
            "מעלות צלזיוס",
            listOf("צלזיוס", "מעלות צלזיוס", "°c", "c", "celsius"),
        ),
        MeasureUnit(
            "f",
            "temperature",
            "מעלה פרנהייט",
            "מעלות פרנהייט",
            listOf("פרנהייט", "פרנהיט", "מעלות פרנהייט", "°f", "f", "fahrenheit"),
            factor = 5.0 / 9,
            offset = -32.0,
        ),
        MeasureUnit("k", "temperature", "קלווין", "קלווין", listOf("קלווין", "קלוין", "k", "kelvin"), offset = -273.15),
        // Time, base: second.
        MeasureUnit("s", "time", "שנייה", "שניות", listOf("שנייה", "שניה", "שניות", "s", "sec", "seconds"), 1.0),
        MeasureUnit("min", "time", "דקה", "דקות", listOf("דקה", "דקות", "min", "minutes"), 60.0),
        MeasureUnit("h", "time", "שעה", "שעות", listOf("שעה", "שעות", "h", "hours"), 3600.0),
        MeasureUnit("day", "time", "יום", "ימים", listOf("יום", "ימים", "day", "days"), DAY),
        MeasureUnit("week", "time", "שבוע", "שבועות", listOf("שבוע", "שבועות", "week", "weeks"), 7 * DAY),
        MeasureUnit("month", "time", "חודש", "חודשים", listOf("חודש", "חודשים", "month", "months"), 30.436875 * DAY),
        MeasureUnit("year", "time", "שנה", "שנים", listOf("שנה", "שנים", "year", "years"), 365.2425 * DAY),
        // The measures of the Sages (SizeOpinion).
        ofSages("etzba", LENGTH, 1.0, "אצבע", "אצבעות"),
        ofSages("tefach", LENGTH, TEFACH, "טפח", "טפחים"),
        ofSages("zeret", LENGTH, AMAH / 2, "זרת", "זרתות"),
        ofSages("amah", LENGTH, AMAH, "אמה", "אמות"),
        // "מיל" alone is how "מייל" is also written.
        ofSages("mil", LENGTH, MIL, "מיל של חז״ל", "מילין", "מיל הלכתי"),
        ofSages("parsa", LENGTH, 4 * MIL, "פרסה", "פרסאות"),
        ofSages("kezayit", VOLUME, EGG / 2, "כזית", "כזיתים", "זית", "זיתים"),
        ofSages("kebeitza", VOLUME, EGG, "כביצה", "ביצים", "ביצה"),
        ofSages("reviit", VOLUME, REVIIT, "רביעית", "רביעיות"),
        ofSages("log", VOLUME, LOG, "לוג", "לוגים"),
        ofSages("kav", VOLUME, 4 * LOG, "קב", "קבים"),
        ofSages("seah", VOLUME, 24 * LOG, "סאה", "סאים"),
    )

    private fun ofSages(
        id: String,
        dimension: String,
        fingers: Double,
        one: String,
        many: String,
        vararg also: String,
    ) = MeasureUnit(id, dimension, one, many, listOf(one, many) + also, fingers = fingers)

    private val byName: Map<String, MeasureUnit> = buildMap {
        for (unit in ALL) {
            put(unit.id, unit)
            for (name in unit.names + unit.one + unit.many) put(HebrewKeys.normalize(name), unit)
        }
    }

    /** The unit called [name], or null. A leading ה, ב or ל and the word "מעלות" are ignored. */
    fun find(name: String): MeasureUnit? {
        val key = HebrewKeys.normalize(name)
        byName[key]?.let { return it }
        byName[key.removePrefix("מעלות ").removePrefix("מעלה ")]?.let { return it }
        if (key.length > 2 && key[0] in "הבל") return byName[key.substring(1)]
        return null
    }

    fun convert(value: Double, from: MeasureUnit, to: MeasureUnit): Double =
        if (from.isOfSages) convert(value, from, to, SizeOpinion.NAEH) else to.fromBase(from.toBase(value))

    /** [convert] with a measure of the Sages, whose size is by [opinion]. */
    fun convert(value: Double, from: MeasureUnit, to: MeasureUnit, opinion: SizeOpinion): Double =
        value * from.factorBy(opinion) / to.factorBy(opinion)

    /** The unit of today that suits the size of [value] of [measure], when that is one of the Sages'. */
    internal fun todays(value: Double, measure: MeasureUnit): MeasureUnit? {
        if (!measure.isOfSages) return null
        val size = value * measure.factorBy(SizeOpinion.NAEH)
        val id = when {
            measure.dimension == VOLUME -> if (size < ML_IN_LITER) "ml" else "l"
            size < 1 -> "cm"
            size < METERS_IN_KM -> "m"
            else -> "km"
        }
        return find(id)
    }

    private const val ML_IN_LITER = 1000.0
    private const val METERS_IN_KM = 1000.0
}
