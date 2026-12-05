package com.sumy.oww212.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootStatusTest {

    @Test
    fun humanUptimeFormatting() {
        assertEquals("—", RootStatusRepo.humanUptime(""))
        assertEquals("—", RootStatusRepo.humanUptime("abc"))
        assertEquals("10分", RootStatusRepo.humanUptime("600"))
        assertEquals("2小时5分", RootStatusRepo.humanUptime("7500"))
        assertEquals("3天4小时", RootStatusRepo.humanUptime("273600"))
    }

    @Test
    fun shortKernelFormatting() {
        assertEquals("—", RootStatusRepo.shortKernel(""))
        assertEquals("5.4.134-00522", RootStatusRepo.shortKernel("5.4.134-perf-00522"))
        assertEquals("5.4.134-00522", RootStatusRepo.shortKernel("5.4.134-perf-00522-g123456"))
        assertEquals("5.4.134", RootStatusRepo.shortKernel("5.4.134-gabcdef"))
        assertEquals("custom-kernel", RootStatusRepo.shortKernel("custom-kernel"))
    }

    @Test
    fun rootStatusReadyCondition() {
        val stUnready = RootStatus(online = true, uid = "2000", daemonRunning = false)
        assertFalse(stUnready.ready)

        val stOffline = RootStatus(online = false, uid = "0", daemonRunning = true)
        assertFalse(stOffline.ready)

        val stReady = RootStatus(online = true, uid = "0", daemonRunning = true)
        assertTrue(stReady.ready)
        assertTrue(stReady.daemonRunning)
    }
}
