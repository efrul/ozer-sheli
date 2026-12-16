package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `convert.unit { value, from, to }` → `value`, `text`. Length, weight, volume (with the Israeli kitchen cup of 240
 * ml, tablespoon 15 ml and teaspoon 5 ml), temperature and time. Units are given by Hebrew name (singular or plural,
 * with or without ה), by symbol (`ק"מ`, `km`, `°F`) or by id (`km`).
 */
class ConvertUnit(private val numbers: (String) -> Double? = { null }) : Builtin {
    override val id: String = "convert.unit"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val value = Args.requireNumber(args, "value", numbers)
        val from = Args.requireText(args, "from").let {
            Units.find(it)
                ?: throw ArgumentException("unknown unit '$it'")
        }
        val to = Args.requireText(args, "to").let {
            Units.find(it) ?: throw ArgumentException("unknown unit '$it'")
        }
        if (from.dimension != to.dimension) {
            throw ArgumentException("cannot convert ${from.id} (${from.dimension}) to ${to.id} (${to.dimension})")
        }
        val result = Units.convert(value, from, to)
        val text = "${Numbers.format(result, decimals = 2)} ${to.name(result)}"
        BuiltinResult(data = mapOf("value" to Numbers.value(result, decimals = 6), "text" to text, "unit" to to.id))
    }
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
) {
    fun toBase(value: Double): Double = (value + offset) * factor

    fun fromBase(value: Double): Double = value / factor - offset

    /** The Hebrew name for [amount]. */
    fun name(amount: Double): String = if (amount == 1.0) one else many
}

/** The unit table of [ConvertUnit]. */
object Units {
    private const val CUP_ML = 240.0
    private const val DAY = 86_400.0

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
    )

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

    fun convert(value: Double, from: MeasureUnit, to: MeasureUnit): Double = to.fromBase(from.toBase(value))
}
