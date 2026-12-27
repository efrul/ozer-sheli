package io.github.efrul.ozersheli.automations

import android.content.Context
import android.os.PowerManager
import io.github.efrul.ozersheli.builtins.AlertNow
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.builtins.PhoneScreen
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.ScreenTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/** What the phone shows now, from its notifications and from its record of the apps that were opened. */
class AndroidPhoneScreen(
    private val context: Context,
    private val notifications: NotificationSource,
    private val now: () -> Long = System::currentTimeMillis,
) : PhoneScreen {
    override suspend fun alerts(): Read<List<AlertNow>> {
        if (!notifications.allowed()) return Read.Denied(PhoneEvents.NOTIFICATION_ACCESS)
        val all = notifications.active() ?: return Read.Unknown("the notifications are not read yet")
        return Read.Value(all.map { AlertNow(it.packageName, it.title, it.text) })
    }

    override suspend fun app(): Read<String?> = withContext(Dispatchers.IO) {
        if (!ScreenTime.granted(context)) return@withContext Read.Denied(PhoneEvents.USAGE_ACCESS)
        val screen = context.getSystemService(PowerManager::class.java)
        if (screen?.isInteractive == false) return@withContext Read.Value(null)
        // Most of the times a short look back finds it; a film may have been on for hours.
        val to = now()
        Read.Value(LOOK_BACK.firstNotNullOfOrNull { AppInFront.last(context, to - it.toMillis(), to) })
    }

    private companion object {
        val LOOK_BACK = listOf(Duration.ofMinutes(5), Duration.ofHours(1), Duration.ofHours(12))
    }
}
