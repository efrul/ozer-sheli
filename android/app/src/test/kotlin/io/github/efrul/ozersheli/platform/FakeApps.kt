package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import org.robolectric.Shadows.shadowOf

/** Installs [name], whose one screen opens from the launcher and takes [filters]; [service] is what a service of it does. */
internal fun Application.install(name: String, label: String, vararg filters: IntentFilter, service: String? = null) {
    val shadow = shadowOf(packageManager)
    val info = ApplicationInfo().apply {
        packageName = name
        nonLocalizedLabel = label
        flags = ApplicationInfo.FLAG_INSTALLED
    }
    shadow.installPackage(
        PackageInfo().apply {
            packageName = name
            applicationInfo = info
        },
    )
    val screen = ComponentName(name, "$name.Main")
    shadow.addOrUpdateActivity(
        ActivityInfo().apply {
            packageName = name
            this.name = screen.className
            applicationInfo = info
            nonLocalizedLabel = label
            exported = true
        },
    )
    val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
    (filters.toList() + launcher).forEach { shadow.addIntentFilterForActivity(screen, it) }
    if (service != null) {
        val component = ComponentName(name, "$name.Service")
        shadow.addOrUpdateService(
            ServiceInfo().apply {
                packageName = name
                this.name = component.className
                applicationInfo = info
            },
        )
        shadow.addIntentFilterForService(component, IntentFilter(service))
    }
}
