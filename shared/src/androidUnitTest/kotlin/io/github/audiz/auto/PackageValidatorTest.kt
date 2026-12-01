package io.github.audiz.auto

import android.os.Process
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PackageValidatorTest {

    private val myUid = 10123
    private val myPkg = "io.github.audiz.yandexdownloader"

    @Test
    fun allowsOwnApp() {
        val byUid = PackageValidator.evaluateCaller(
            packageName = "other.pkg",
            uid = myUid,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertTrue(byUid.allowed)
        assertEquals("own_app", byUid.reason)

        val byPkg = PackageValidator.evaluateCaller(
            packageName = myPkg,
            uid = 99999,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertTrue(byPkg.allowed)
        assertEquals("own_app", byPkg.reason)
    }

    @Test
    fun allowsSystemAndBluetooth() {
        val systemDecision = PackageValidator.evaluateCaller(
            packageName = "com.android.systemui",
            uid = Process.SYSTEM_UID,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = true,
            isDebuggableBuild = false
        )
        assertTrue(systemDecision.allowed)
        assertEquals("system_uid_or_ui", systemDecision.reason)

        val btDecision = PackageValidator.evaluateCaller(
            packageName = "com.android.bluetooth",
            uid = 1002,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = true,
            isDebuggableBuild = false
        )
        assertTrue(btDecision.allowed)
        assertEquals("bluetooth", btDecision.reason)
    }

    @Test
    fun allowsAndroidAutoAndAssistantInRelease() {
        val gearhead = PackageValidator.evaluateCaller(
            packageName = "com.google.android.projection.gearhead",
            uid = 10200,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertTrue(gearhead.allowed)
        assertEquals("known_media_client", gearhead.reason)

        val assistant = PackageValidator.evaluateCaller(
            packageName = "com.google.android.googlequicksearchbox",
            uid = 10201,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = true,
            isDebuggableBuild = false
        )
        assertTrue(assistant.allowed)
        assertEquals("known_media_client", assistant.reason)
    }

    @Test
    fun rejectsEmptyAndUntrustedPackagesInRelease() {
        val empty = PackageValidator.evaluateCaller(
            packageName = "   ",
            uid = 10300,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = true
        )
        assertFalse(empty.allowed)
        assertEquals("empty_package", empty.reason)

        val untrusted = PackageValidator.evaluateCaller(
            packageName = "com.evil.scraper",
            uid = 10301,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertFalse(untrusted.allowed)
        assertEquals("untrusted_caller", untrusted.reason)
    }

    @Test
    fun allowsMediaTestClientsInDebugBuildOnly() {
        val debugTest = PackageValidator.evaluateCaller(
            packageName = "androidx.media3.test.session",
            uid = 10400,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = true
        )
        assertTrue(debugTest.allowed)

        val releaseTest = PackageValidator.evaluateCaller(
            packageName = "androidx.media3.test.session",
            uid = 10400,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertFalse(releaseTest.allowed)
    }

    @Test
    fun allowsLegacyInternalControllerOnlyWithUnknownUid() {
        val legacyInternal = PackageValidator.evaluateCaller(
            packageName = "android.media.session.MediaController",
            uid = -1,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertTrue(legacyInternal.allowed)
        assertEquals("legacy_internal_controller", legacyInternal.reason)

        val spoofedWithRealUid = PackageValidator.evaluateCaller(
            packageName = "android.media.session.MediaController",
            uid = 10500,
            myUid = myUid,
            myPackageName = myPkg,
            isSystemOrUpdatedSystemApp = false,
            isDebuggableBuild = false
        )
        assertFalse(spoofedWithRealUid.allowed)
        assertEquals("untrusted_caller", spoofedWithRealUid.reason)
    }
}
