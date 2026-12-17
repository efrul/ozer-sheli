package io.github.efrul.ozersheli.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatesTest {
    @Test
    fun `who owns the updates comes from the installer of record`() {
        fun owner(name: String?, label: String = name.orEmpty(), system: Boolean = false) =
            UpdateOwnership.classify(PACKAGE, name?.let { InstallerInfo(it, label, system) })

        assertEquals(UpdateOwner.InApp(ownInstaller = true), owner(PACKAGE))
        assertEquals("adb", UpdateOwner.InApp(ownInstaller = false), owner(null))
        assertEquals(UpdateOwner.InApp(ownInstaller = false), owner("com.android.shell"))
        assertEquals(
            "a side-load through the system's package installer",
            UpdateOwner.InApp(ownInstaller = false),
            owner("com.google.android.packageinstaller", system = true),
        )
        assertEquals(UpdateOwner.Obtainium, owner("dev.imranr.obtainium"))
        assertEquals(UpdateOwner.Obtainium, owner("dev.imranr.obtainium.fdroid"))
        assertEquals(
            UpdateOwner.OtherInstaller("com.android.vending", "Google Play"),
            owner("com.android.vending", "Google Play", system = true),
        )
        assertEquals(UpdateOwner.OtherInstaller("org.fdroid.fdroid", "F-Droid"), owner("org.fdroid.fdroid", "F-Droid"))
        assertEquals(
            "any other installer app keeps the app it installed",
            UpdateOwner.OtherInstaller("com.example.store", "Store"),
            owner("com.example.store", "Store"),
        )
    }

    @Test
    fun `silent updates only under every condition of the spec`() {
        val own = UpdateOwner.InApp(ownInstaller = true)
        assertTrue(SilentUpdatePolicy.allows(FakeApp(), own))
        assertFalse("Android 11", SilentUpdatePolicy.allows(FakeApp(sdkInt = 30), own))
        assertFalse(SilentUpdatePolicy.allows(FakeApp(withoutUserAction = false), own))
        assertFalse("install unknown apps", SilentUpdatePolicy.allows(FakeApp(unknownSources = false), own))
        assertFalse("first update", SilentUpdatePolicy.allows(FakeApp(), UpdateOwner.InApp(ownInstaller = false)))
        assertFalse(SilentUpdatePolicy.allows(FakeApp(), UpdateOwner.Obtainium))
        assertFalse("targetSdk too old for Android 14", SilentUpdatePolicy.allows(FakeApp(targetSdk = 30), own))
        assertTrue(SilentUpdatePolicy.allows(FakeApp(sdkInt = 31, targetSdk = 29), own))
        assertEquals(29, SilentUpdatePolicy.minimumTargetSdk(32))
        assertEquals(30, SilentUpdatePolicy.minimumTargetSdk(33))
        assertEquals(33, SilentUpdatePolicy.minimumTargetSdk(36))
    }

    @Test
    fun `a download installs only as our next version, signed like the installed app`() {
        val app = FakeApp()
        val good = ApkInfo(PACKAGE, 20031, setOf(Fixtures.SIGNER))
        assertEquals(ApkCheck.OK, ApkVerifier.check(good, app, 20031, Fixtures.SIGNER))
        assertEquals(ApkCheck.OK, ApkVerifier.check(good, app, 20031, feedSigner = null))
        assertEquals(ApkCheck.NOT_AN_APK, ApkVerifier.check(null, app, 20031, Fixtures.SIGNER))
        assertEquals(ApkCheck.OTHER_PACKAGE, ApkVerifier.check(good.copy(packageName = "com.evil"), app, 20031, null))
        assertEquals(ApkCheck.WRONG_VERSION, ApkVerifier.check(good.copy(versionCode = 20030), app, 20031, null))
        assertEquals(
            "a downgrade",
            ApkCheck.WRONG_VERSION,
            ApkVerifier.check(good, FakeApp(versionCode = 20099), 20031, null),
        )
        val other = "0".repeat(64)
        assertEquals(ApkCheck.SIGNER_MISMATCH, ApkVerifier.check(good.copy(signers = setOf(other)), app, 20031, null))
        val rotated = FakeApp(signerDigests = setOf(other))
        assertEquals(
            ApkCheck.FEED_SIGNER_MISMATCH,
            ApkVerifier.check(good.copy(signers = setOf(other)), rotated, 20031, Fixtures.SIGNER),
        )
    }
}
