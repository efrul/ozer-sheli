package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.OffsetDialog
import io.github.efrul.ozersheli.ui.common.offsetText
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

/** The times of the day that `trigger.zmanim` knows, by its `event` ids, as the picker offers them (screens.md §7). */
internal enum class ZmanEvent(
    val id: String,
    @StringRes val label: Int,
    val part: Part,
    /** Given by both the Magen Avraham and the Gra, so the form asks by whom. */
    val twoOpinions: Boolean = false,
) {
    CANDLES("candle_lighting", R.string.pick_candles, Part.SHABBAT),
    HAVDALAH("havdalah", R.string.pick_havdalah, Part.SHABBAT),
    ALOT("alot", R.string.pick_alot, Part.MORNING),
    MISHEYAKIR("misheyakir", R.string.pick_misheyakir, Part.MORNING),
    SUNRISE("sunrise", R.string.pick_sunrise, Part.MORNING),
    SOF_SHMA("sof_shma", R.string.pick_sof_shma, Part.MORNING, twoOpinions = true),
    SOF_TEFILA("sof_tefila", R.string.pick_sof_tefila, Part.MORNING, twoOpinions = true),
    CHATZOT("chatzot", R.string.pick_chatzot, Part.NOON),
    MINCHA_GEDOLA("mincha_gedola", R.string.pick_mincha_gedola, Part.NOON),
    MINCHA_KETANA("mincha_ketana", R.string.pick_mincha_ketana, Part.NOON),
    PLAG("plag", R.string.pick_plag, Part.NOON),
    SUNSET("sunset", R.string.pick_sunset, Part.NIGHT),
    TZEIT("tzeit", R.string.pick_tzeit, Part.NIGHT),
    TZEIT_RT("tzeit_rt", R.string.pick_tzeit_rt, Part.NIGHT),
    CHATZOT_LAYLA("chatzot_layla", R.string.pick_chatzot_layla, Part.NIGHT),
    FAST_START("fast_start", R.string.pick_fast_start, Part.FAST),
    FAST_END("fast_end", R.string.pick_fast_end, Part.FAST),
    ;

    enum class Part(@StringRes val label: Int) {
        SHABBAT(R.string.pick_zman_shabbat),
        MORNING(R.string.pick_zman_morning),
        NOON(R.string.pick_zman_noon),
        NIGHT(R.string.pick_zman_night),
        FAST(R.string.pick_zman_fast),
    }

    companion object {
        /** The one that [call] waits for, when it is `trigger.zmanim`. */
        fun of(call: PlanCall?): ZmanEvent? =
            call?.takeIf { it.call == TRIGGER }?.args?.text("event")?.let { id -> entries.firstOrNull { it.id == id } }

        const val TRIGGER = "trigger.zmanim"
    }
}

/** All the times of the day, each with the hour it comes at next, as the trigger itself works it out ([preview]). */
@Composable
internal fun ZmanList(preview: Preview, onPick: (ZmanEvent) -> Unit) {
    val times = remember { mutableStateMapOf<ZmanEvent, NextZman>() }
    LaunchedEffect(Unit) {
        ZmanEvent.entries.forEach { event ->
            val data =
                preview(PlanCall(ZmanEvent.TRIGGER, mapOf("event" to JsonPrimitive(event.id))))?.data ?: return@forEach
            val time = data["time"] as? String ?: return@forEach
            times[event] =
                NextZman(time, (data["date"] as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
        }
    }
    ZmanEvent.Part.entries.forEach { part ->
        GroupTitle(stringResource(part.label))
        RowGroup {
            ZmanEvent.entries.filter { it.part == part }.forEach { event ->
                val next = times[event]
                GroupRow(
                    title = stringResource(event.label),
                    // The rest come every day. These come on a day of their own.
                    detail = next?.date?.takeIf { !part.daily }
                        ?.let { "${HebrewDates.weekday(it)}, ${HebrewDates.dayMonth(it)}" },
                    value = next?.time,
                    onClick = { onPick(event) },
                )
            }
        }
    }
}

private class NextZman(val time: String, val date: LocalDate?)

private val ZmanEvent.Part.daily: Boolean get() = this != ZmanEvent.Part.SHABBAT && this != ZmanEvent.Part.FAST

/** At [event] itself, or any while before or after it, and by whose opinion when there are two. */
@Composable
internal fun ColumnScope.ZmanForm(
    event: ZmanEvent,
    given: Map<String, JsonElement>,
    preview: Preview,
    onMade: (PlanCall) -> Unit,
) {
    // In seconds, and negative for after the time.
    var before by remember {
        mutableIntStateOf(
            // "לפני השקיעה", said without how long, is a `lead`.
            given.seconds("before") + given.seconds("lead") - given.seconds("after") - given.seconds("offset"),
        )
    }
    var opinion by remember { mutableStateOf(given.text("opinion") ?: OPINIONS.first().first) }
    // What was said to end another zman does not end this one.
    val said = given.text("until")?.takeIf { given.text("event") == event.id }
    var until by remember { mutableStateOf(said) }
    // The one day that it was said for ("מחר בשקיעה"): shown for as long as it is there, and a tap takes it off.
    var date by remember { mutableStateOf(given.text("date")) }
    val call = PlanCall(
        ZmanEvent.TRIGGER,
        // What this form does not ask about (days) goes on as it was said.
        given - setOf("before", "lead", "after", "offset", "opinion", "until", "date") +
            ("event" to JsonPrimitive(event.id)) +
            date?.let { mapOf("date" to JsonPrimitive(it)) }.orEmpty() +
            when {
                before > 0 -> mapOf("before" to JsonPrimitive(before))
                before < 0 -> mapOf("after" to JsonPrimitive(-before))
                else -> emptyMap()
            } +
            (if (event.twoOpinions) mapOf("opinion" to JsonPrimitive(opinion)) else emptyMap()) +
            until?.let { mapOf("until" to JsonPrimitive(it)) }.orEmpty(),
    )
    OffsetChoices(before, onBefore = { before = it })
    date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { on ->
        PillRow { FilterPill("${HebrewDates.weekday(on)}, ${HebrewDates.dayMonth(on)}", true, { date = null }) }
    }
    if (event.twoOpinions) {
        Choices(
            OPINIONS.map {
                it.first
            },
            opinion,
            { id -> stringResource(OPINIONS.first { it.first == id }.second) },
        ) {
            opinion = it
        }
    }
    // Until when it lasts, for a zman that another one ends, or the one that was said.
    val ends = ZmanEvent.entries.filter { it.id == said || it.id == ENDS[event] }
    if (ends.isNotEmpty()) {
        Choices(
            listOf(null) + ends,
            ends.firstOrNull { it.id == until },
            { end ->
                if (end == null) {
                    stringResource(R.string.until_none)
                } else {
                    stringResource(R.string.until_zman, stringResource(end.label))
                }
            },
        ) { until = it?.id }
    }
    Said(call, preview, once = false, onMade)
}

/** How long before a time of the day, in seconds and negative for after it: the ready ones, or any other. */
@Composable
internal fun OffsetChoices(before: Int, onBefore: (Int) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Choices(BEFORE, before, { offsetText(it) }, more = {
        val other = before !in BEFORE
        FilterPill(if (other) offsetText(before) else stringResource(R.string.offset_other), other, { asking = true })
    }, onChoose = onBefore)
    if (asking) {
        OffsetDialog(
            before = before / MINUTE,
            onBefore = {
                asking = false
                onBefore(it * MINUTE)
            },
            onDismiss = { asking = false },
        )
    }
}

private val OPINIONS = listOf("mga" to R.string.pick_opinion_mga, "gra" to R.string.pick_opinion_gra)

private const val MINUTE = 60

/** The ready times before a zman, in seconds as the trigger takes them; [OffsetDialog] asks for any other. */
private val BEFORE = listOf(0, 15, 30, 60).map { it * MINUTE }

/** What ends when another begins: a Shabbat, a fast, a night and a day. */
private val ENDS = mapOf(
    ZmanEvent.CANDLES to ZmanEvent.HAVDALAH.id,
    ZmanEvent.FAST_START to ZmanEvent.FAST_END.id,
    ZmanEvent.SUNSET to ZmanEvent.SUNRISE.id,
    ZmanEvent.SUNRISE to ZmanEvent.SUNSET.id,
)
