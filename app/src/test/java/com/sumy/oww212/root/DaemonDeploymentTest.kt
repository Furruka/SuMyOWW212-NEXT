package com.sumy.oww212.root

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaemonDeploymentTest {
    @Test
    fun runningDaemonIsPreservedWithoutReplacingItsExecutable() = runBlocking {
        val result = DaemonDeployment().ensureRunning(
            probe = { true },
            stage = { error("A live daemon must not be overwritten") },
            start = { error("A live daemon must not be restarted") },
        )
        assertTrue(result)
    }

    @Test
    fun simultaneousInitialDeploymentAndRecoveryStartOnlyOneDaemon() = runBlocking {
        val deployment = DaemonDeployment()
        val stagingEntered = CompletableDeferred<Unit>()
        val finishStaging = CompletableDeferred<Unit>()
        var running = false
        var stages = 0
        var starts = 0
        val probe: suspend () -> Boolean? = { running }
        val stage: suspend () -> Boolean = {
            stages++
            stagingEntered.complete(Unit)
            finishStaging.await()
            true
        }
        val start: suspend () -> Boolean = {
            starts++
            running = true
            true
        }

        val initial = async { deployment.ensureRunning(probe, stage, start) }
        stagingEntered.await()
        // A foreground refresh saw an absent daemon before initial deployment finished.
        val recovery = async(start = CoroutineStart.UNDISPATCHED) {
            deployment.ensureRunning(probe, stage, start)
        }
        finishStaging.complete(Unit)

        assertTrue(initial.await())
        assertTrue(recovery.await())
        assertEquals(1, stages)
        assertEquals(1, starts)
    }

    @Test
    fun daemonThatAppearsDuringStagingIsNotStartedAgain() = runBlocking {
        var running = false
        val result = DaemonDeployment().ensureRunning(
            probe = { running },
            stage = { running = true; true },
            start = { error("The daemon became available while the asset was staged") },
        )
        assertTrue(result)
    }

    @Test
    fun unknownProbeNeverTriggersADeployment() = runBlocking {
        val result = DaemonDeployment().ensureRunning(
            probe = { null },
            stage = { error("Probe failure does not prove that the daemon stopped") },
            start = { error("Cannot start without a successful probe") },
        )
        assertFalse(result)
    }

    @Test
    fun failedStagingDoesNotStartAndALaterRecoveryCanRetry() = runBlocking {
        val deployment = DaemonDeployment()
        assertFalse(deployment.ensureRunning(
            probe = { false },
            stage = { false },
            start = { error("An incomplete executable must not be started") },
        ))
        var started = false
        assertTrue(deployment.ensureRunning(
            probe = { false },
            stage = { true },
            start = { started = true; true },
        ))
        assertTrue(started)
    }

    @Test
    fun probeMustContainACompleteCountLine() {
        assertFalse(DaemonDeployment.runningFromOutput("DAEMON_0")!!)
        assertTrue(DaemonDeployment.runningFromOutput("noise\nDAEMON_2\n--- rc=0 ---")!!)
        assertNull(DaemonDeployment.runningFromOutput(""))
        assertNull(DaemonDeployment.runningFromOutput("DAEMON_unknown"))
        assertNull(DaemonDeployment.runningFromOutput("echo DAEMON_1"))
        assertNull(DaemonDeployment.runningFromOutput("DAEMON_999999999999999999999999"))
    }
}
