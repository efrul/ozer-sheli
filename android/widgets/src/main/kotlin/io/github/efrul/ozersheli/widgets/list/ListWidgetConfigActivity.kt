package io.github.efrul.ozersheli.widgets.list

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.launch

/**
 * Chooses the list a list widget shows. Opened when the widget is added (optional) and from "reconfigure" on the
 * home screen.
 */
class ListWidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val glanceId = runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId) }.getOrNull()
        if (glanceId == null) {
            finish()
            return
        }
        val lists = widgetDependencies().lists
        lifecycleScope.launch {
            val current = runCatching {
                getAppWidgetState(this@ListWidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId)[
                    ListWidget.ListIdKey,
                ]
            }.getOrNull()
            setContent {
                OzerTheme {
                    val summaries by lists.summaries.collectAsState(initial = emptyList())
                    ListPicker(
                        lists = summaries,
                        selected = current,
                        onPick = { choose(glanceId, it) },
                        onCancel = ::finish,
                    )
                }
            }
        }
    }

    private fun choose(glanceId: GlanceId, listId: Long?) {
        lifecycleScope.launch {
            ListWidget.choose(this@ListWidgetConfigActivity, glanceId, listId)
            setResult(RESULT_OK, resultIntent())
            finish()
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ListPicker(lists: List<ListSummary>, selected: Long?, onPick: (Long?) -> Unit, onCancel: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.widget_config_subtitle)) },
                actions = { TextButton(onClick = onCancel) { Text(stringResource(R.string.widget_config_cancel)) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "auto") {
                ListItem(
                    selected = selected == null,
                    onClick = { onPick(null) },
                    supportingContent = { Text(stringResource(R.string.widget_config_auto_body)) },
                    leadingContent = { RadioButton(selected = selected == null, onClick = null) },
                ) { Text(stringResource(R.string.widget_config_auto)) }
            }
            items(lists, key = { it.id }) { list ->
                ListItem(
                    selected = selected == list.id,
                    onClick = { onPick(list.id) },
                    supportingContent = { Text(stringResource(R.string.widget_config_items, list.total)) },
                    leadingContent = { RadioButton(selected = selected == list.id, onClick = null) },
                ) { Text(list.name, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}
