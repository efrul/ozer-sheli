package io.github.efrul.ozersheli.ui.minyan

import android.content.ActivityNotFoundException
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.MinyanRule
import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.minyan.MinyanAlerts
import io.github.efrul.ozersheli.minyan.rules
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.places.rememberLocating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZonedDateTime

/**
 * The minyanim in the app (docs/design/screens.md §19), moved on every minute. [deleted] is a synagogue that its own screen
 * was asked to delete: it goes here, where it can be put back, and [onDeleted] is called.
 */
@Composable
fun MinyanimDestination(
    graph: AppGraph,
    onBack: () -> Unit,
    onEdit: (Long?) -> Unit,
    deleted: Long = 0L,
    onDeleted: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val instant by produceState(Instant.now(graph.clock)) {
        while (true) {
            value = Instant.now(graph.clock)
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }
    val shuls by graph.minyanim.shuls.collectAsStateWithLifecycle(null)
    val place by produceState<ZmanimPlace?>(null) { value = graph.zmanimPlace() }
    val ui by produceState<MinyanimUi?>(null, instant, shuls, place) {
        value = withContext(Dispatchers.Default) {
            minyanimUi(
                instant.atZone(graph.clock.zone),
                shuls ?: return@withContext null,
                place ?: return@withContext null,
            )
        } ?: value
    }
    val removed = stringResource(R.string.minyanim_shul_deleted)
    val undo = stringResource(R.string.minyanim_undo)
    LaunchedEffect(deleted) {
        if (deleted == 0L) return@LaunchedEffect
        val old = graph.minyanim.get(deleted)
        onDeleted()
        if (old == null) return@LaunchedEffect
        graph.minyanim.delete(old.shul.id)
        graph.minyanimChanged()
        // Not in this effect: the answer to it changes [deleted], which ends the effect.
        scope.launch {
            val said = removed.format(old.shul.name)
            if (snackbar.showSnackbar(said, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                graph.minyanim.restore(old)
                graph.minyanimChanged()
            }
        }
    }
    val actions = object : MinyanimActions {
        override fun edit(id: Long?) = onEdit(id)

        override fun remind(rule: MinyanRule, minutesBefore: Int?) {
            scope.launch {
                graph.minyanim.remind(mapOf(rule.id to minutesBefore))
                graph.minyanimChanged()
            }
        }

        override fun navigate(destination: String) {
            try {
                context.startActivity(MinyanAlerts.navigation(destination))
            } catch (_: ActivityNotFoundException) {
                // No map app: nothing opens, as in an event's place.
            }
        }
    }
    ui?.let { MinyanimScreen(it, actions, onBack, snackbar = snackbar) } ?: LoadingPage()
}

/** What the screen shows at [now]: the coming prayers of all and of each kind, up to [COMING] of them. */
internal fun minyanimUi(now: ZonedDateTime, shuls: List<ShulWithMinyanim>, place: ZmanimPlace): MinyanimUi {
    val rules = shuls.rules()
    val kinds: List<Prayer?> = listOf(null) + Prayer.entries
    return MinyanimUi(
        now = now,
        shuls = shuls,
        comingOf = kinds.associateWith { prayer ->
            MinyanTimes.after(now, rules.filter { prayer == null || it.prayer == prayer }, place).take(COMING).toList()
        },
    )
}

/** A new synagogue, or the one with [id] to change. [onDelete] closes it for it to be deleted. */
@Composable
fun ShulDestination(graph: AppGraph, id: Long, onClose: () -> Unit, onDelete: () -> Unit) {
    val locate = rememberLocating(graph.location)
    val scope = rememberCoroutineScope()
    // As it was before, to know whether anything changed, and as it is being written.
    var before by rememberSaveable { mutableStateOf(if (id == 0L) ShulDraft.new() else null) }
    var draft by rememberSaveable { mutableStateOf(before) }
    LaunchedEffect(id) {
        if (draft != null) return@LaunchedEffect
        val saved = graph.minyanim.get(id)?.let { ShulDraft(it.shul, it.minyanim) }
        before = saved
        draft = saved
        if (saved == null) onClose()
    }
    val shown = draft ?: return
    ShulScreen(
        draft = shown,
        onChange = { draft = it },
        onSave = {
            scope.launch {
                val shul = shown.shul.copy(
                    name = ShulNames.bare(shown.shul.name),
                    address = shown.shul.address?.trim()?.ifEmpty { null },
                    area = shown.shul.area?.trim()?.ifEmpty { null },
                    note = shown.shul.note?.trim()?.ifEmpty { null },
                )
                graph.minyanim.save(shul, shown.minyanim)
                graph.minyanimChanged()
                onClose()
            }
        },
        onDelete = onDelete.takeUnless { shown.isNew },
        onClose = onClose,
        changed = shown != before,
        locate = locate,
    )
}

private const val MINUTE_MS = 60_000L

/** A day or two of prayers in two or three synagogues; more is a list to look things up in, and not what comes. */
private const val COMING = 8
