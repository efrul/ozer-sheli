package io.github.efrul.ozersheli.updates

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest

/** [InstalledApp] from the package manager. */
class AndroidInstalledApp(private val context: Context) : InstalledApp {
    private val pm: PackageManager get() = context.packageManager
    private val info: PackageInfo? by lazy { runCatching { packageInfo(context.packageName, 0) }.getOrNull() }

    override val packageName: String get() = context.packageName
    override val versionName: String get() = info?.versionName.orEmpty()
    override val versionCode: Long get() = info?.let(PackageInfoCompat::getLongVersionCode) ?: 0L
    override val sdkInt: Int get() = Build.VERSION.SDK_INT
    override val targetSdk: Int get() = context.applicationInfo.targetSdkVersion

    override fun signers(): Set<String> = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        certificateDigests(packageInfo(context.packageName, flags))
    }.getOrDefault(emptySet())

    override fun installer(): InstallerInfo? {
        val name = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(context.packageName)
            }
        }.getOrNull() ?: return null
        val application = runCatching { pm.getApplicationInfo(name, 0) }.getOrNull()
        return InstallerInfo(
            packageName = name,
            label = application?.let { pm.getApplicationLabel(it).toString() } ?: name,
            systemApp = application != null && application.flags and ApplicationInfo.FLAG_SYSTEM != 0,
        )
    }

    override fun canRequestPackageInstalls(): Boolean = runCatching {
        pm.canRequestPackageInstalls()
    }.getOrDefault(false)

    override fun mayUpdateWithoutUserAction(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION) ==
        PackageManager.PERMISSION_GRANTED

    private fun packageInfo(name: String, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(name, flags)
        }

    companion object {
        /** SHA-256 of each current signing certificate: what apksigner prints as "certificate SHA-256 digest". */
        fun certificateDigests(info: PackageInfo?): Set<String> {
            @Suppress("DEPRECATION") // GET_SIGNATURES is all Android 8 has, and the fallback for archives
            val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info?.signingInfo?.apkContentsSigners ?: info?.signatures
            } else {
                info?.signatures
            }
            return signatures.orEmpty().map { signature ->
                Digests.hex(MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()))
            }.toSet()
        }
    }
}

/** [ApkInspector] through `PackageManager.getPackageArchiveInfo`. */
class AndroidApkInspector(private val context: Context) : ApkInspector {
    override fun inspect(file: File): ApkInfo? = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(file.path, flags)
        } ?: return@runCatching null
        ApkInfo(
            packageName = info.packageName,
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            signers = AndroidInstalledApp.certificateDigests(info),
        )
    }.getOrNull()
}

/**
 * Installs through a `PackageInstaller` session (docs/platform/updates.md §5). The result comes back to
 * [InstallStatusReceiver]: installed (our process is replaced, and `MY_PACKAGE_REPLACED` re-arms the reminders), a
 * confirmation the user has to give, or a failure.
 */
class PackageInstallerBackend(private val context: Context) : AppInstallBackend {
    override fun install(apk: File, version: String, versionCode: Long, silent: Boolean, interactive: Boolean) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(
                    if (silent) {
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    } else {
                        PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                    },
                )
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                session.commit(
                    InstallStatusReceiver.pendingIntent(context, sessionId, version, interactive).intentSender,
                )
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }
}

/** [NetworkStatus] from the connectivity manager (`ACCESS_NETWORK_STATE`). */
class AndroidNetworkStatus(private val context: Context) : NetworkStatus {
    override fun isUnmetered(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return manager.activeNetwork != null && !manager.isActiveNetworkMetered
    }
}

/** Status broadcasts of the install sessions, and the intent the user confirms an install with. */
internal object InstallIntents {
    const val ACTION_STATUS = "io.github.efrul.ozersheli.action.INSTALL_STATUS"
    const val EXTRA_VERSION = "io.github.efrul.ozersheli.extra.VERSION"
    const val EXTRA_INTERACTIVE = "io.github.efrul.ozersheli.extra.INTERACTIVE"

    fun status(context: Context, version: String, interactive: Boolean): Intent =
        Intent(context, InstallStatusReceiver::class.java)
            .setAction(ACTION_STATUS)
            .setPackage(context.packageName)
            .putExtra(EXTRA_VERSION, version)
            .putExtra(EXTRA_INTERACTIVE, interactive)

    /** The session fills in its status, so the PendingIntent must be mutable (it is explicit, to our receiver). */
    val mutableFlag: Int get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
}
