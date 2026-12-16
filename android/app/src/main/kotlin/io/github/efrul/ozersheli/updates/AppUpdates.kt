package io.github.efrul.ozersheli.updates

import java.io.File

/** The installed app, as the updater sees it. [AndroidInstalledApp] reads it from the package manager. */
interface InstalledApp {
    val packageName: String
    val versionName: String
    val versionCode: Long
    val sdkInt: Int
    val targetSdk: Int

    /** SHA-256 (lowercase hex) of each certificate the installed APK is signed with. */
    fun signers(): Set<String>

    /** The installer of record, or null (adb, or unknown). */
    fun installer(): InstallerInfo?

    /** "Install unknown apps" is allowed for this app. */
    fun canRequestPackageInstalls(): Boolean

    /** `UPDATE_PACKAGES_WITHOUT_USER_ACTION` is held (declared, Android 12+). */
    fun mayUpdateWithoutUserAction(): Boolean
}

data class InstallerInfo(val packageName: String, val label: String, val systemApp: Boolean)

/** Who installs new versions of the app (docs/platform/updates.md §5). */
sealed interface UpdateOwner {
    /**
     * The in-app updater. [ownInstaller]: the app is its own installer of record, one condition for updating
     * without asking; after the first update through the updater it is.
     */
    data class InApp(val ownInstaller: Boolean) : UpdateOwner

    /** Obtainium installed the app and keeps it updated: the updater only shows what is new. */
    data object Obtainium : UpdateOwner

    /** Another store or installer app owns the app's updates. */
    data class OtherInstaller(val packageName: String, val label: String) : UpdateOwner
}

object UpdateOwnership {
    val OBTAINIUM = setOf("dev.imranr.obtainium", "dev.imranr.obtainium.fdroid")

    /** App stores that keep the apps they install updated. Some of them are system apps on their devices. */
    val STORES = setOf(
        "com.android.vending",
        "org.fdroid.fdroid",
        "org.fdroid.basic",
        "com.looker.droidify",
        "com.machiav3lli.fdroid",
        "com.aurora.store",
        "app.accrescent.client",
        "com.sec.android.app.samsungapps",
        "com.huawei.appmarket",
        "com.xiaomi.mipicks",
        "com.amazon.venezia",
    )

    private val SHELL = setOf("com.android.shell")

    /**
     * The owner of the app's updates. Installed by itself, by adb, or by the system's package installer (a
     * side-load from a browser or a file manager): the in-app updater. Installed by Obtainium, a store, or any other
     * installer app: that app, and the updater does not install over it.
     */
    fun classify(ownPackage: String, installer: InstallerInfo?): UpdateOwner {
        val name = installer?.packageName
        return when {
            name == null || name in SHELL -> UpdateOwner.InApp(ownInstaller = false)
            name == ownPackage -> UpdateOwner.InApp(ownInstaller = true)
            name in OBTAINIUM -> UpdateOwner.Obtainium
            name in STORES -> UpdateOwner.OtherInstaller(name, installer.label)
            installer.systemApp -> UpdateOwner.InApp(ownInstaller = false)
            else -> UpdateOwner.OtherInstaller(name, installer.label)
        }
    }
}

/**
 * When an update may install without the user's confirmation (docs/platform/updates.md §5): Android 12+, the
 * `UPDATE_PACKAGES_WITHOUT_USER_ACTION` permission, "install unknown apps" allowed for us, we are our own installer of
 * record, and our targetSdk meets the system's bar. The system has the last word: when it still wants the user, the
 * session reports `STATUS_PENDING_USER_ACTION` and a "tap to install" notification follows.
 */
object SilentUpdatePolicy {
    private const val ANDROID_12 = 31

    fun allows(app: InstalledApp, owner: UpdateOwner): Boolean = app.sdkInt >= ANDROID_12 &&
        app.mayUpdateWithoutUserAction() &&
        app.canRequestPackageInstalls() &&
        owner == UpdateOwner.InApp(ownInstaller = true) &&
        app.targetSdk >= minimumTargetSdk(app.sdkInt)

    /** `PackageInstaller.SessionParams#setRequireUserAction`: 29 on Android 12, 30 on 13, 31 on 14, and so on. */
    fun minimumTargetSdk(sdkInt: Int): Int = when {
        sdkInt <= 32 -> 29
        else -> sdkInt - 3
    }
}

/** What the package manager reads from a downloaded APK. */
data class ApkInfo(val packageName: String, val versionCode: Long, val signers: Set<String>)

fun interface ApkInspector {
    /** The APK's package, version and signing certificates, or null when [file] is not a readable APK. */
    fun inspect(file: File): ApkInfo?
}

/** The result of checking a downloaded APK against the installed app and `update.json`. */
enum class ApkCheck {
    OK,
    NOT_AN_APK,
    OTHER_PACKAGE,
    WRONG_VERSION,

    /** Signed with another certificate than the installed app: Android would refuse it as an update anyway. */
    SIGNER_MISMATCH,

    /** Signed with another certificate than `app.signer` in `update.json`. */
    FEED_SIGNER_MISMATCH,
}

object ApkVerifier {
    /**
     * Checks [apk] (null when it could not be read): our package, the versionCode `update.json` promised, the same
     * signing certificates as the installed app, and `app.signer` when the feed has one.
     */
    fun check(apk: ApkInfo?, app: InstalledApp, expectedVersionCode: Long, feedSigner: String?): ApkCheck = when {
        apk == null || apk.signers.isEmpty() -> ApkCheck.NOT_AN_APK
        apk.packageName != app.packageName -> ApkCheck.OTHER_PACKAGE
        apk.versionCode != expectedVersionCode || apk.versionCode <= app.versionCode -> ApkCheck.WRONG_VERSION
        apk.signers != app.signers() -> ApkCheck.SIGNER_MISMATCH
        feedSigner != null && Digests.normalize(feedSigner) !in apk.signers -> ApkCheck.FEED_SIGNER_MISMATCH
        else -> ApkCheck.OK
    }
}

/** Hands a verified APK to the system installer. [PackageInstallerBackend] uses a `PackageInstaller` session. */
fun interface AppInstallBackend {
    /**
     * Starts installing [apk]. [silent]: ask the system not to require the user. [interactive]: the user is looking
     * at the app, so the system's confirmation can open right away instead of as a notification.
     */
    fun install(apk: File, version: String, versionCode: Long, silent: Boolean, interactive: Boolean)
}

/** The network the device is on. */
interface NetworkStatus {
    /** Wi-Fi or another network that is not metered: large downloads are fine. */
    fun isUnmetered(): Boolean
}
