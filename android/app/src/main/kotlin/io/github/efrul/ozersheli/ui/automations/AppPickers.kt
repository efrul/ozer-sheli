package io.github.efrul.ozersheli.ui.automations

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowIcon
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppOffer
import io.github.efrul.ozersheli.platform.AppOffers
import io.github.efrul.ozersheli.platform.Offered
import io.github.efrul.ozersheli.platform.PhoneSetting
import io.github.efrul.ozersheli.platform.ShortcutMaker
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.LoadingPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The installed apps with what each opens for others, and the screens of the phone's settings, to pick a step from. */
@Immutable
class AppPicks(
    val apps: suspend () -> List<AppEntry> = { emptyList() },
    val offered: suspend (AppEntry) -> Offered = { Offered() },
    /** The icon of an app, or of one of its shortcuts, so many pixels wide. */
    val icon: suspend (AppEntry, AppOffer?, Int) -> Bitmap? = { _, _, _ -> null },
    /** What an app answered after a choice in it; null when no other app can open that. */
    val made: (Intent?) -> AppOffer? = { null },
    /** The screens of the settings that this phone has. It is asked about each of them, so not before they are shown. */
    val settings: suspend () -> List<PhoneSetting> = { PhoneSetting.entries },
    /** The name of the screen that an intent opens, or null when none does. */
    val opens: suspend (Intent) -> String? = { null },
    /** Does a step now; why it did not work, or null when it did. */
    val onTry: suspend (PlanCall) -> String? = { null },
    /** The saved places, to navigate to. */
    val places: suspend () -> List<SavedPlace> = { emptyList() },
    /** The names of the synagogues that the user added. */
    val shuls: suspend () -> List<String> = { emptyList() },
)

/** What this phone has, for the page of an automation and for the editor of an action. */
fun AppGraph.appPicks(): AppPicks {
    val offers = AppOffers(context)
    return AppPicks(
        apps = { appIndex.all() },
        offered = offers::of,
        icon = { app, offer, size -> if (offer == null) offers.icon(app, size) else offers.icon(app, offer, size) },
        made = offers::made,
        settings = {
            withContext(Dispatchers.IO) { PhoneSetting.entries.filter { it.screen(context) != null } }
        },
        opens = offers::nameOf,
        places = settings.places::first,
        shuls = { minyanim.all().let { all -> all.map { it.shul.name } + all.mapNotNull { it.shul.area }.distinct() } },
        onTry = { call ->
            val step = PlanStep(id = "s1", call = call.call, args = call.args)
            val said = try {
                engine.run(Plan(steps = listOf(step)), "")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Response.Failed(context.getString(R.string.automation_run_now_failed))
            }
            (said as? Response.Failed)?.say
        },
    )
}

/** Where the list of apps was left, for the way back to it from the page of one. */
@Stable
internal class AppListState(val list: LazyListState) {
    var query by mutableStateOf("")
    var apps by mutableStateOf<List<AppEntry>?>(null)
}

@Composable
internal fun rememberAppListState(): AppListState {
    val list = rememberLazyListState()
    return remember(list) { AppListState(list) }
}

/** The installed apps, each with its own icon, and a search over them. */
@Composable
internal fun AppList(state: AppListState, picks: AppPicks, onApp: (AppEntry) -> Unit) {
    LaunchedEffect(state, picks) { state.apps = picks.apps() }
    val apps = state.apps
    val shown = remember(apps, state.query) { apps?.filter { it.isCalled(state.query) } }
    Search(state.query, { state.query = it }, stringResource(R.string.pick_app_search))
    if (shown == null) {
        LoadingPage(Modifier.height(LOADING_HEIGHT))
        return
    }
    if (shown.isEmpty()) Quiet(stringResource(R.string.pick_app_none))
    PickList(state.list) {
        itemsIndexed(shown, key = { _, app -> app.id }) { index, app ->
            GroupRow(
                title = app.label,
                leading = { AppIcon(picks, app) },
                modifier = Modifier.clip(rowShape(index, shown.size)),
                onClick = { onApp(app) },
            )
        }
    }
}

internal fun AppEntry.isCalled(query: String): Boolean = query.trim().let { said ->
    said.isEmpty() || label.contains(said, ignoreCase = true) || aliases.any { it.contains(said, ignoreCase = true) }
}

/**
 * What [app] opens: itself, its shortcuts, what is chosen in it ([ShortcutMaker]), and its screens, which are many and of
 * less use, so they are folded. A touch picks a row, and the triangle at its end tries it first.
 */
@Composable
internal fun AppPage(app: AppEntry, picks: AppPicks, onPick: (PlanCall) -> Unit) {
    val offered by produceState<Offered?>(null, app, picks) { value = picks.offered(app) }
    var unfolded by rememberSaveable(app.id) { mutableStateOf(false) }
    // The row that did not work, and why.
    var failed by remember(app) { mutableStateOf<Pair<Any, String>?>(null) }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    // Where in the app something is being chosen: the answer comes back after its screen closed.
    var asked by remember(app) { mutableStateOf<ShortcutMaker?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val maker = asked
        if (result.resultCode == Activity.RESULT_OK && maker != null) {
            val made = picks.made(result.data)
            if (made != null) {
                onPick(AppSteps.offer(app, made))
            } else {
                failed = maker to resources.getString(R.string.pick_app_only_home)
            }
        }
    }
    val offer: @Composable (AppOffer, Int, Int) -> Unit = { offer, index, count ->
        val call = remember(app, offer) { AppSteps.offer(app, offer) }
        val problem = failed?.takeIf { it.first == offer }?.second
        GroupRow(
            title = offer.label,
            detail = problem ?: offer.detail,
            detailColor = MaterialTheme.colorScheme.run { if (problem != null) error else onSurfaceVariant },
            leading = { AppIcon(picks, app, offer) },
            trailing = {
                ActionIcon(OzerIcons.Run, stringResource(R.string.pick_try), {
                    failed = null
                    scope.launch { failed = picks.onTry(call)?.let { offer to it } }
                })
            },
            modifier = Modifier.clip(rowShape(index, count)),
            onClick = { onPick(call) },
        )
    }
    PickList {
        item("open") {
            GroupRow(
                title = stringResource(R.string.pick_app_open),
                leading = { AppIcon(picks, app) },
                modifier = Modifier.clip(rowShape(0, 1)),
                onClick = { onPick(AppSteps.open(app)) },
            )
        }
        val found = offered
        if (found == null) {
            item("loading") { LoadingPage(Modifier.height(LOADING_HEIGHT)) }
            return@PickList
        }
        if (found == Offered()) item("nothing") { Quiet(stringResource(R.string.pick_app_nothing)) }
        if (found.shortcuts.isNotEmpty()) {
            title(R.string.pick_app_shortcuts)
            itemsIndexed(found.shortcuts) { index, each -> offer(each, index, found.shortcuts.size) }
        }
        if (found.makers.isNotEmpty()) {
            title(R.string.pick_app_makers)
            itemsIndexed(found.makers) { index, maker ->
                GroupRow(
                    title = maker.label,
                    detail = failed?.takeIf { it.first == maker }?.second,
                    detailColor = MaterialTheme.colorScheme.error,
                    icon = OzerIcons.Shortcut,
                    trailingIcon = OzerIcons.Forward,
                    modifier = Modifier.clip(rowShape(index, found.makers.size)),
                    onClick = {
                        failed = null
                        asked = maker
                        if (runCatching { chooser.launch(maker.intent) }.isFailure) {
                            failed = maker to resources.getString(R.string.pick_app_failed)
                        }
                    },
                )
            }
        }
        if (found.screens.isNotEmpty()) {
            item("screens") {
                Spacer(Modifier.height(14.dp))
                GroupRow(
                    title = stringResource(R.string.pick_app_screens, found.screens.size),
                    detail = stringResource(R.string.pick_app_screens_note),
                    plainIcon = OzerIcons.Smartphone,
                    trailingIcon = if (unfolded) OzerIcons.ExpandLess else OzerIcons.ExpandMore,
                    modifier = Modifier.clip(rowShape(0, if (unfolded) found.screens.size + 1 else 1)),
                    onClick = { unfolded = !unfolded },
                )
            }
            if (unfolded) {
                itemsIndexed(found.screens) { index, each -> offer(each, index + 1, found.screens.size + 1) }
            }
        }
    }
}

/** The screens of the phone's settings, with a search over them. */
@Composable
internal fun SettingList(picks: AppPicks, onPick: (PlanCall) -> Unit) {
    val resources = LocalResources.current
    val named by produceState<List<Pair<PhoneSetting, String>>?>(null, picks) {
        value = picks.settings().map { it to resources.getString(it.label) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(named, query) { named?.filter { it.second.contains(query.trim(), ignoreCase = true) } }
    Search(query, { query = it }, stringResource(R.string.pick_setting_search))
    if (shown == null) {
        LoadingPage(Modifier.height(LOADING_HEIGHT))
        return
    }
    if (shown.isEmpty()) Quiet(stringResource(R.string.pick_setting_none))
    PickList {
        itemsIndexed(shown, key = { _, (setting, _) -> setting.id }) { index, (setting, name) ->
            GroupRow(
                title = name,
                icon = setting.icon,
                modifier = Modifier.clip(rowShape(index, shown.size)),
                onClick = { onPick(AppSteps.setting(setting)) },
            )
        }
    }
}

/** A list that fills the panel, so that the panel keeps its height while a search makes the list shorter. */
@Composable
private fun PickList(state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(
            start = OzerTheme.spacing.screen,
            end = OzerTheme.spacing.screen,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(),
        content = content,
    )
}

private fun LazyListScope.title(text: Int) = item(text) { GroupTitle(stringResource(text), inset = false) }

/** "Back" from a search shows everything again, and only the next one closes the panel. */
@Composable
private fun Search(query: String, onQuery: (String) -> Unit, label: String) {
    BackHandler(enabled = query.isNotEmpty()) { onQuery("") }
    SearchPill(
        query = query,
        onQuery = onQuery,
        placeholder = label,
        clearLabel = stringResource(R.string.skills_search_clear),
        modifier = Modifier
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = 12.dp),
    )
}

@Composable
private fun Quiet(text: String) {
    Text(
        text,
        style = rowDetailStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 12.dp),
    )
}

/** The icon of [app], or of its [offer], which takes a moment to read; one without an icon gets the app's own. */
@Composable
private fun AppIcon(picks: AppPicks, app: AppEntry, offer: AppOffer? = null) {
    val size = with(LocalDensity.current) { ICON.roundToPx() }
    val icon by produceState<Loaded?>(null, picks, app, offer) {
        value = Loaded((picks.icon(app, offer, size) ?: picks.icon(app, null, size))?.asImageBitmap())
    }
    val loaded = icon
    when {
        loaded == null -> Box(
            Modifier.size(ICON).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        )

        loaded.image == null -> RowIcon(OzerIcons.Apps, size = ICON)

        else -> Image(loaded.image, contentDescription = null, modifier = Modifier.size(ICON))
    }
}

private class Loaded(val image: ImageBitmap?)

private val ICON = 40.dp

/** The room that a list is waited for in. */
private val LOADING_HEIGHT = 180.dp
