package com.sumy.oww212.root

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HiddenApiSettingsGuardTest {
    private class Memory(var value: String? = "Lsafe;") : HiddenApiSettingsGuard.Store, HiddenApiSettingsGuard.Journal {
        var pending: HiddenApiSettingsGuard.Baseline? = null
        val writes = mutableListOf<String?>()
        var failRead = false
        var rejectWrite: (String?) -> Boolean = { false }
        var ignoreWrite: (String?) -> Boolean = { false }
        var saveOk = true
        var clearOk = true
        override fun read(): String? {
            if (failRead) error("read failed")
            return value
        }
        override fun write(value: String?): Boolean {
            writes += value
            if (rejectWrite(value)) return false
            if (!ignoreWrite(value)) this.value = value
            return true
        }
        override fun load(): HiddenApiSettingsGuard.Baseline? = pending
        override fun save(baseline: HiddenApiSettingsGuard.Baseline): Boolean {
            if (saveOk) pending = baseline
            return saveOk
        }
        override fun clear(): Boolean {
            if (clearOk) pending = null
            return clearOk
        }
        fun guard() = HiddenApiSettingsGuard(this, this)
    }

    @Test fun successRestoresOriginalAndCommitsBeforeTemporaryWrite() = runTest {
        val memory = Memory()
        val result = memory.guard().withTemporarySetting { write ->
            assertEquals("Lsafe;", memory.pending?.value)
            write("temporary")
            42
        }
        assertEquals(42, result)
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun missingValueIsRestoredAsMissing() = runTest {
        val memory = Memory(null)
        memory.guard().withTemporarySetting { it("temporary") }
        assertNull(memory.value)
        assertNull(memory.pending)
    }

    @Test fun exceptionRestoresAndRethrows() = runTest {
        val memory = Memory()
        val original = IllegalStateException("probe failed")
        try {
            memory.guard().withTemporarySetting { it("temporary"); throw original }
            fail("must throw")
        } catch (actual: IllegalStateException) {
            assertSame(original, actual)
        }
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun cancellationStillRestoresBeforeJobFinishes() = runTest {
        val memory = Memory()
        val started = CompletableDeferred<Unit>()
        val job = launch {
            memory.guard().withTemporarySetting {
                it("temporary")
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        job.cancelAndJoin()
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun refusedWriteStopsBodyAndRestores() = runTest {
        val memory = Memory().apply { rejectWrite = { it == "temporary" } }
        var continued = false
        try {
            memory.guard().withTemporarySetting { it("temporary"); continued = true }
            fail("must fail")
        } catch (error: HiddenApiSettingsGuard.Failure) {
            assertEquals(HiddenApiSettingsGuard.Outcome.WRITE_FAILED, error.outcome)
        }
        assertFalse(continued)
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun successfulWriteWithMismatchedReadBackIsFailure() = runTest {
        val memory = Memory().apply { ignoreWrite = { it == "temporary" } }
        try {
            memory.guard().withTemporarySetting { it("temporary") }
            fail("must fail")
        } catch (error: HiddenApiSettingsGuard.Failure) {
            assertEquals(HiddenApiSettingsGuard.Outcome.VERIFY_FAILED, error.outcome)
        }
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun restoreFailureKeepsJournalAndNextRecoveryRetries() = runTest {
        val memory = Memory()
        val guard = memory.guard()
        try {
            guard.withTemporarySetting { write ->
                write(LEGACY)
                memory.rejectWrite = { it == "Lsafe;" }
            }
            fail("must fail")
        } catch (error: HiddenApiSettingsGuard.Failure) {
            assertEquals(HiddenApiSettingsGuard.Outcome.WRITE_FAILED, error.outcome)
        }
        assertEquals("Lsafe;", memory.pending?.value)
        memory.rejectWrite = { false }
        assertEquals(HiddenApiSettingsGuard.Outcome.RESTORED, guard.recover())
        assertEquals("Lsafe;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun failedJournalCommitPreventsAnyTemporaryWrite() = runTest {
        val memory = Memory().apply { saveOk = false }
        var entered = false
        try {
            memory.guard().withTemporarySetting { entered = true; it("temporary") }
            fail("must fail")
        } catch (error: HiddenApiSettingsGuard.Failure) {
            assertEquals(HiddenApiSettingsGuard.Outcome.JOURNAL_FAILED, error.outcome)
        }
        assertFalse(entered)
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun legacyResidueWithoutJournalIsCleared() = runTest {
        val memory = Memory(LEGACY)
        assertEquals(HiddenApiSettingsGuard.Outcome.RESTORED, memory.guard().recover())
        assertEquals("", memory.value)
    }

    @Test fun knownMultilineResidueWithoutJournalIsAlsoCleared() = runTest {
        val memory = Memory("LClass1;->method1(\n12\n--runtime-args\n--invoke-with\nlegacy")
        assertEquals(HiddenApiSettingsGuard.Outcome.RESTORED, memory.guard().recover())
        assertEquals("", memory.value)
    }

    @Test fun preexistingLegacyResidueIsNotSavedAsRestoreValue() = runTest {
        val memory = Memory(LEGACY)
        memory.guard().withTemporarySetting {
            assertEquals("", memory.pending?.value)
            it("temporary")
        }
        assertEquals("", memory.value)
    }

    @Test fun normalExemptionsAreNotChangedByRecovery() = runTest {
        val memory = Memory()
        assertEquals(HiddenApiSettingsGuard.Outcome.UNCHANGED, memory.guard().recover())
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun similarMethodPrefixIsNotMistakenForLegacyResidue() = runTest {
        val memory = Memory("LClass1;->method1(Ljava/lang/String;)V")
        assertEquals(HiddenApiSettingsGuard.Outcome.UNCHANGED, memory.guard().recover())
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun activeSessionPreservesAnUnrelatedNewSafeConfiguration() = runTest {
        val memory = Memory()
        memory.guard().withTemporarySetting {
            it("temporary")
            memory.value = "Lexternal;"
        }
        assertEquals("Lexternal;", memory.value)
        assertNull(memory.pending)
    }

    @Test fun unknownMultilineConfigurationBlocksRatherThanOverwriting() = runTest {
        val memory = Memory("other\nconfiguration")
        assertEquals(HiddenApiSettingsGuard.Outcome.UNKNOWN_UNSAFE_VALUE, memory.guard().recover())
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun readFailureDoesNotMasqueradeAsMissingValue() = runTest {
        val memory = Memory().apply { failRead = true }
        assertEquals(HiddenApiSettingsGuard.Outcome.READ_FAILED, memory.guard().recover())
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun nullReadBackDoesNotConfirmAnEmptyWrite() = runTest {
        val memory = Memory(LEGACY).apply {
            ignoreWrite = { value = null; true }
        }
        assertEquals(HiddenApiSettingsGuard.Outcome.VERIFY_FAILED, memory.guard().recover())
    }

    @Test fun journalIsRetainedUntilCleanupIsDurable() = runTest {
        val memory = Memory(LEGACY).apply { pending = HiddenApiSettingsGuard.Baseline("Lsafe;"); clearOk = false }
        assertEquals(HiddenApiSettingsGuard.Outcome.JOURNAL_FAILED, memory.guard().recover())
        assertEquals("Lsafe;", memory.pending?.value)
        assertEquals("Lsafe;", memory.value)
    }

    @Test fun validExternalChangeIsPreservedDuringRecovery() = runTest {
        val memory = Memory("Lexternal;").apply { pending = HiddenApiSettingsGuard.Baseline("Lsafe;") }
        assertEquals(HiddenApiSettingsGuard.Outcome.UNCHANGED, memory.guard().recover())
        assertEquals("Lexternal;", memory.value)
        assertNull(memory.pending)
        assertTrue(memory.writes.isEmpty())
    }

    @Test fun startupRecoveryCannotInterruptAnActiveSession() = runTest {
        val memory = Memory()
        val guard = memory.guard()
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val attempt = launch {
            guard.withTemporarySetting {
                it(LEGACY)
                started.complete(Unit)
                release.await()
            }
        }
        started.await()
        val recovery = async { guard.recover() }
        runCurrent()
        assertFalse(recovery.isCompleted)
        assertEquals(LEGACY, memory.value)
        release.complete(Unit)
        attempt.join()
        assertTrue(recovery.await().safe)
        assertEquals("Lsafe;", memory.value)
    }

    private companion object {
        const val LEGACY = "LClass1;->method1("
    }
}
