package com.sumy.oww212.root

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises the production transaction logic without Android's org.json stubs. */
class AppGrantStoreTest {
    @Test
    fun unrelatedGrantPreservesOriginalPackageBindingAndTime() = runTest {
        val original = GrantRecord(10148, "shared.second", 1000L)
        val backend = MemoryGrantBackend(listOf(original)).apply {
            packages[10148] = setOf("shared.first", "shared.second")
            packages[10149] = setOf("new.app")
        }
        assertTrue(GrantCoordinator { 9000L }.setGranted(backend, 10149, "new.app", true))
        assertEquals(original, backend.records.first { it.uid == 10148 })
        assertEquals(GrantRecord(10149, "new.app", 9000L), backend.records.last())
    }

    @Test
    fun repeatedGrantPreservesOriginalConsentTime() = runTest {
        val original = GrantRecord(10148, "existing.app", 1000L)
        val backend = MemoryGrantBackend(listOf(original))
        assertTrue(GrantCoordinator { 9000L }.setGranted(backend, 10148, "existing.app", true))
        assertEquals(listOf(original), backend.records)
    }

    @Test
    fun invalidUidIsRemovedFromDeviceBeforeLocalCleanupIsPublished() = runTest {
        val stale = GrantRecord(10148, "removed.app", 1000L)
        val backend = MemoryGrantBackend(listOf(stale)).apply {
            packages[10148] = setOf("replacement.app")
            beforeWrite = { assertEquals(listOf(stale), records) }
        }
        assertEquals(emptySet<Int>(), GrantCoordinator().snapshot(backend))
        assertEquals(emptyList<GrantRecord>(), backend.device)
        assertEquals(emptyList<GrantRecord>(), backend.records)
    }

    @Test
    fun failedCleanupKeepsOriginalRecordAndRetriesNextTime() = runTest {
        val stale = GrantRecord(10148, "removed.app", 1000L)
        val backend = MemoryGrantBackend(listOf(stale)).apply {
            packages[10148] = emptySet()
            writesSucceed = false
        }
        val coordinator = GrantCoordinator()
        expectSyncFailure { coordinator.snapshot(backend) }
        assertEquals(listOf(stale), backend.records)
        backend.writesSucceed = true
        assertEquals(emptySet<Int>(), coordinator.snapshot(backend))
        assertEquals(emptyList<GrantRecord>(), backend.device)
        assertEquals(emptyList<GrantRecord>(), backend.records)
        assertEquals(2, backend.writeCalls.size)
    }

    @Test
    fun packageLookupFailureDoesNotEraseRememberedConsent() = runTest {
        val original = GrantRecord(10148, "existing.app", 1000L)
        val backend = MemoryGrantBackend(listOf(original)).apply { lookupFails = true }
        expectSyncFailure { GrantCoordinator().snapshot(backend) }
        assertEquals(listOf(original), backend.records)
        assertTrue(backend.writeCalls.isEmpty())
    }

    @Test
    fun failedDeviceWriteCannotPersistNewGrant() = runTest {
        val backend = MemoryGrantBackend().apply {
            packages[10148] = setOf("new.app")
            writesSucceed = false
        }
        expectSyncFailure { GrantCoordinator().setGranted(backend, 10148, "new.app", true) }
        assertTrue(backend.records.isEmpty())
    }

    @Test
    fun failedSaveRollsBackDeviceInsteadOfLeavingUnrememberedGrant() = runTest {
        val original = GrantRecord(10148, "existing.app", 1000L)
        val backend = MemoryGrantBackend(listOf(original)).apply {
            packages[10149] = setOf("new.app")
            savesSucceed = false
        }
        expectSyncFailure { GrantCoordinator().setGranted(backend, 10149, "new.app", true) }
        assertEquals(listOf(original), backend.records)
        assertEquals(listOf(original), backend.device)
        assertEquals(2, backend.writeCalls.size)
    }

    @Test
    fun failedSaveRestoresValuesAlreadyPublishedInMemory() = runTest {
        val original = GrantRecord(10148, "existing.app", 1000L)
        val backend = MemoryGrantBackend(listOf(original)).apply {
            packages[10149] = setOf("new.app")
            savesSucceed = false
            publishFailedSaves = true
        }
        expectSyncFailure { GrantCoordinator().setGranted(backend, 10149, "new.app", true) }
        assertEquals(listOf(original), backend.records)
        assertEquals(listOf(original), backend.device)
    }

    @Test
    fun rollbackNeverRestoresAnInvalidPriorUid() = runTest {
        val stale = GrantRecord(10148, "removed.app", 1000L)
        val backend = MemoryGrantBackend(listOf(stale)).apply {
            packages[10148] = setOf("replacement.app")
            packages[10149] = setOf("new.app")
            savesSucceed = false
        }
        expectSyncFailure { GrantCoordinator().setGranted(backend, 10149, "new.app", true) }
        assertEquals(listOf(stale), backend.records)
        assertTrue(backend.device.isEmpty())
    }

    @Test
    fun cancellationDuringDeviceWriteStillFinishesTheTransaction() = runTest {
        val finishWrite = CompletableDeferred<Unit>()
        val backend = MemoryGrantBackend().apply {
            packages[10148] = setOf("new.app")
            beforeWrite = { finishWrite.await() }
        }
        val operation = launch(start = CoroutineStart.UNDISPATCHED) {
            GrantCoordinator { 9000L }.setGranted(backend, 10148, "new.app", true)
        }
        assertEquals(1, backend.writeCalls.size)
        operation.cancel()
        assertFalse(operation.isCompleted)
        finishWrite.complete(Unit)
        operation.join()
        assertEquals(listOf(GrantRecord(10148, "new.app", 9000L)), backend.records)
        assertEquals(backend.records, backend.device)
    }

    @Test
    fun racedOrForgedPackageCannotBeGranted() = runTest {
        val backend = MemoryGrantBackend().apply { packages[10148] = setOf("real.app") }
        assertFalse(GrantCoordinator().setGranted(backend, 10148, "different.app", true))
        assertTrue(backend.records.isEmpty())
        assertTrue(backend.writeCalls.isEmpty())
    }

    @Test
    fun dialogAndSwitchTransactionsCannotOverwriteOneAnother() = runTest {
        val original = GrantRecord(10148, "old.app", 1000L)
        val releaseFirstWrite = CompletableDeferred<Unit>()
        val backend = MemoryGrantBackend(listOf(original)).apply {
            packages[10149] = setOf("dialog.app")
            beforeWrite = { if (writeCalls.size == 1) releaseFirstWrite.await() }
        }
        val coordinator = GrantCoordinator { 9000L }
        val revoke = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.setGranted(backend, 10148, "old.app", false)
        }
        val allow = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.setGranted(backend, 10149, "dialog.app", true)
        }
        assertEquals(1, backend.writeCalls.size)
        assertEquals(listOf(original), backend.records)
        releaseFirstWrite.complete(Unit)
        assertTrue(revoke.await())
        assertTrue(allow.await())
        val expected = listOf(GrantRecord(10149, "dialog.app", 9000L))
        assertEquals(expected, backend.records)
        assertEquals(expected, backend.device)
    }

    @Test
    fun shellIdentityMustUseItsReservedPackageName() = runTest {
        val backend = MemoryGrantBackend()
        val coordinator = GrantCoordinator()
        assertFalse(coordinator.setGranted(backend, 2000, "forged.shell", true))
        assertTrue(coordinator.setGranted(backend, 2000, "com.android.shell", true))
        assertEquals(setOf(2000), coordinator.snapshot(backend))
    }

    private suspend fun expectSyncFailure(block: suspend () -> Unit) {
        var failed = false
        try {
            block()
        } catch (_: GrantSyncException) {
            failed = true
        }
        assertTrue("Operation must surface unconfirmed device/storage state", failed)
    }
}

private class MemoryGrantBackend(initial: List<GrantRecord> = emptyList()) : GrantBackend {
    var records = initial.toList()
    var device = initial.toList()
    val packages = initial.associate { it.uid to setOf(it.packageName) }.toMutableMap()
    val writeCalls = mutableListOf<List<GrantRecord>>()
    var writesSucceed = true
    var savesSucceed = true
    var publishFailedSaves = false
    var lookupFails = false
    var beforeWrite: (suspend (List<GrantRecord>) -> Unit)? = null

    override fun readRecords(): List<GrantRecord> = records.toList()
    override fun packagesForUid(uid: Int): Set<String> {
        if (lookupFails) throw GrantSyncException("Package lookup unavailable")
        return packages[uid].orEmpty()
    }
    override suspend fun writeDeviceGrants(records: List<GrantRecord>): Boolean {
        writeCalls += records.toList()
        beforeWrite?.invoke(records)
        if (!writesSucceed) return false
        device = records.toList()
        return true
    }
    override fun saveRecords(records: List<GrantRecord>): Boolean {
        if (!savesSucceed) {
            if (publishFailedSaves) this.records = records.toList()
            return false
        }
        this.records = records.toList()
        return true
    }
}
