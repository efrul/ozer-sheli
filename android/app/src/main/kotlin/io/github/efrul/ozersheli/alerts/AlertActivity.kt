package io.github.efrul.ozersheli.alerts

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.platform.HebrewLocale
import io.github.efrul.ozersheli.ui.OzerAppTheme
import kotlinx.coroutines.launch

/**
 * The screen of an alert that comes over the whole phone (docs/design/screens.md §5), a locked or a sleeping one too.
 * Its sound is the notification's: a button, or an alert that is handled anywhere else, ends both. Back stops the ring
 * and leaves the notification. Several at the same time wait for each other, the last that came first.
 */
class AlertActivity : ComponentActivity() {
    private val waiting = mutableStateListOf<Alert>()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(HebrewLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val shown = savedInstanceState?.let { BundleCompat.getParcelableArrayList(it, WAITING, Bundle::class.java) }
        // Made again, as when the phone is turned: with the alerts that came after the first too.
        if (shown == null) add(intent) else restore(shown.mapNotNull { Alert.of(it) })
        val graph = (application as OzerApp).graph
        setContent {
            val appearance by graph.appearance.collectAsStateWithLifecycle()
            OzerAppTheme(appearance) {
                val alert = waiting.lastOrNull() ?: return@OzerAppTheme
                BackHandler { Alerts.hush(this, alert) }
                AlertScreen(alert, onButton = { press(alert, it) }, onOpen = { open(alert) })
            }
        }
        lifecycleScope.launch { Alerts.closed.collect(::remove) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        add(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelableArrayList(WAITING, ArrayList(waiting.map { it.toBundle() }))
    }

    private fun restore(alerts: List<Alert>) {
        waiting += alerts
        if (waiting.isEmpty()) finish()
    }

    private fun add(intent: Intent?) {
        val alert = Alert.of(intent?.getBundleExtra(EXTRA_ALERT))
        if (alert != null) {
            waiting.removeAll { it.key == alert.key }
            waiting += alert
        }
        if (waiting.isEmpty()) finish()
    }

    private fun remove(key: String) {
        waiting.removeAll { it.key == key }
        if (waiting.isEmpty()) finish()
    }

    private fun press(alert: Alert, button: AlertButton) {
        send(button.action)
        Alerts.close(this, alert.key)
    }

    /** What the alert is about, in the app: behind a lock it opens once the phone is unlocked. */
    private fun open(alert: Alert) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            send(alert.open)
            Alerts.close(this, alert.key)
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    send(alert.open)
                    Alerts.close(this@AlertActivity, alert.key)
                }
            },
        )
    }

    private fun send(action: PendingIntent) {
        try {
            action.send()
        } catch (e: PendingIntent.CanceledException) {
            Log.w("AlertActivity", "An alert's action is gone", e)
        }
    }

    companion object {
        private const val EXTRA_ALERT = "io.github.efrul.ozersheli.extra.ALERT"
        private const val WAITING = "waiting"

        fun intent(context: Context, alert: Alert): Intent = Intent(context, AlertActivity::class.java)
            .setData("ozer://alert/${alert.key}".toUri())
            .putExtra(EXTRA_ALERT, alert.toBundle())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}
