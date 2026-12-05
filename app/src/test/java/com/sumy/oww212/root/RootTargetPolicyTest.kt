package com.sumy.oww212.root

import org.junit.Assert.*
import org.junit.Test

class RootTargetPolicyTest {
    private fun rejection(
        model: String = "OWW212", firmware: String = "OWW212_11_A.142",
        kernel: String = "5.4.134-perf-00522-g123", sdk: Int = 30,
    ) = RootTargetPolicy.rejection(model, firmware, kernel, sdk)

    @Test fun acceptsOnlySupportedTarget() { assertNull(rejection()) }
    @Test fun acceptsFirmwareBuildSuffix() { assertNull(rejection(firmware = "OWW212_11_A.142_123")) }
    @Test fun rejectsOtherModelsEvenWithSpoofedFirmware() {
        listOf("OWW213", "unknown", "").forEach { assertNotNull(rejection(model = it)) }
    }
    @Test fun rejectsProAndLookalikeFirmware() {
        listOf("OWW211_11_A.142", "OWW212_11_A.1420", "OWW212_11_A.143", "")
            .forEach { assertNotNull(rejection(firmware = it)) }
    }
    @Test fun rejectsKernelLookalikesAndMissingIdentity() {
        listOf("5.4.134-perf-005220", "5.4.134-perf-00521", "")
            .forEach { assertNotNull(rejection(kernel = it)) }
    }
    @Test fun rejectsOtherAndroidVersions() { assertNotNull(rejection(sdk = 31)) }
    @Test fun acceptsProOnlyWithMatchingFirmware() {
        assertNull(rejection(model = "OWW211", firmware = "OWW211_11_A.142"))
        assertNotNull(rejection(model = "OWW211", firmware = "OWW212_11_A.142"))
    }
    @Test fun proNeverSelectsCveEvenIfPermissionWasPreviouslyGranted() {
        assertFalse(RootTargetPolicy.usesCveBootstrap("OWW211"))
        assertFalse(RootTargetPolicy.usesCveBootstrap(""))
        assertTrue(RootTargetPolicy.usesCveBootstrap("OWW212"))
        assertTrue(RootTargetPolicy.requiresRootTcp("OWW211"))
        assertTrue(RootTargetPolicy.requiresRootTcp("unknown"))
        assertFalse(RootTargetPolicy.requiresRootTcp("OWW212"))
    }
    @Test fun rootHandshakeRejectsShellUidErrorsAndAmbiguousReplies() {
        assertTrue(RootTargetPolicy.isRootTcpReply("0\n__SUMYUID__0\n"))
        assertTrue(RootTargetPolicy.isRootTcpReply("0\r\n__SUMYUID__0\r\n"))
        listOf("2000\n__SUMYUID__0\n", "0\n__SUMYUID__1\n", "0",
            "0\n2000\n__SUMYUID__0\n", "__SUMYUID__0\n", "0\n__SUMYUID__garbage\n")
            .forEach { assertFalse(it, RootTargetPolicy.isRootTcpReply(it)) }
    }
}
