package com.sumy.oww212.root

import com.sumy.oww212.ui.screen.superuser.RootManagerPageState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuCallerPolicyTest {
    @Test
    fun adbShellCanRequestAnExplicitGrant() {
        assertTrue(SuCallerPolicy.isEligible(2000))
        assertTrue(SuCallerPolicy.acceptsRequest(2000, 2000))
    }

    @Test
    fun applicationUidBoundaryIsUnchanged() {
        for (uid in listOf(10000, 10148, 110148)) {
            assertTrue(SuCallerPolicy.isEligible(uid))
            assertTrue(SuCallerPolicy.acceptsRequest(uid, uid))
        }
    }

    @Test
    fun otherLowUidsRemainIneligibleEvenWithMatchingOwner() {
        for (uid in listOf(-1, 0, 1, 1000, 1999, 2001, 9999)) {
            assertFalse(SuCallerPolicy.isEligible(uid))
            assertFalse(SuCallerPolicy.acceptsRequest(uid, uid))
        }
    }

    @Test
    fun shellRequestMustHaveTheActualShellOwner() {
        for (owner in listOf(null, 0, 1000, 10000, 10148)) {
            assertFalse(SuCallerPolicy.acceptsRequest(2000, owner))
        }
    }

    @Test
    fun anApplicationCannotClaimAnotherEligibleUid() {
        assertFalse(SuCallerPolicy.acceptsRequest(10148, 2000))
        assertFalse(SuCallerPolicy.acceptsRequest(10148, 10149))
        assertFalse(SuCallerPolicy.acceptsRequest(10148, null))
    }

    @Test
    fun displayIncludesShellWhenPackageEnumerationOmitsIt() {
        val app = RootManager.ManagedApp(10148, "bin.mt.plus", "MT管理器", null)
        val rows = RootManager.appsForDisplay(listOf(app))
        assertEquals(2, rows.size)
        assertTrue(app in rows)
        assertEquals("ADB Shell", rows.single { it.uid == 2000 }.label)
        assertEquals("com.android.shell", rows.single { it.uid == 2000 }.packageName)
    }

    @Test
    fun shellDisplayIdentityIsCanonicalAndAppearsOnlyOnce() {
        val stale = RootManager.ManagedApp(2000, "uid:2000", "Untrusted name", null)
        val duplicate = RootManager.ManagedApp(2000, "com.android.shell", "Old name", null)
        val rows = RootManager.appsForDisplay(listOf(stale, duplicate))
        assertEquals(1, rows.size)
        assertEquals(RootManager.ManagedApp(2000, "com.android.shell", "ADB Shell", null), rows.single())
        assertEquals(rows, RootManager.appsForDisplay(rows))
    }

    @Test
    fun displayDoesNotOfferGrantsToOtherSystemUids() {
        val rows = RootManager.appsForDisplay(listOf(
            RootManager.ManagedApp(1000, "android", "Android", null),
            RootManager.ManagedApp(9999, "invalid.uid", "Invalid", null),
        ))
        assertEquals(listOf(2000), rows.map { it.uid })
    }

    @Test
    fun shellOnlyDisplayDoesNotCountAsLoadedApplicationData() {
        val state = RootManagerPageState(apps = RootManager.appsForDisplay(emptyList()))
        assertFalse(state.hasApplicationRows)
    }

    @Test
    fun cachedApplicationRowsStillPermitTheNonblockingList() {
        val app = RootManager.ManagedApp(10148, "bin.mt.plus", "MT管理器", null)
        val state = RootManagerPageState(apps = RootManager.appsForDisplay(listOf(app)))
        assertTrue(state.hasApplicationRows)
    }
}
