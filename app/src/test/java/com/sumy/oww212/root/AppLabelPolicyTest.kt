package com.sumy.oww212.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLabelPolicyTest {
    @Test
    fun failedLookupKeepsPreviouslyResolvedName() {
        assertEquals("MT管理器", AppLabelPolicy.preferred("bin.mt.plus", "bin.mt.plus", "MT管理器"))
        assertEquals("MT管理器", AppLabelPolicy.preferred("bin.mt.plus", "  ", "MT管理器"))
        assertEquals("MT管理器", AppLabelPolicy.preferred("bin.mt.plus", null, "MT管理器"))
    }

    @Test
    fun newlyResolvedNameReplacesOldName() {
        assertEquals("新名称", AppLabelPolicy.preferred("app.test", " 新名称 ", "旧名称"))
    }

    @Test
    fun packageFallbackRemainsUnresolvedUntilARealNameExists() {
        assertEquals("app.test", AppLabelPolicy.preferred("app.test", "", "app.test"))
        assertFalse(AppLabelPolicy.isResolved("app.test", " app.test "))
        assertTrue(AppLabelPolicy.isResolved("app.test", "应用名"))
    }

    @Test
    fun helperAcceptsOnlyExpectedPackageAndUidWithResolvedName() {
        val prefix = AppLabelPolicy.HELPER_PREFIX
        val output = "binary log header\u0000" +
            prefix + "bin.mt.plus\t10148\t MT管理器 \n" +
            prefix + "other.app\t10148\t不属于本次解析\n" +
            prefix + "app.baduid\t0\tWrong caller\n" +
            prefix + "app.fallback\t10149\tapp.fallback\n"
        assertEquals(
            mapOf("bin.mt.plus" to "MT管理器"),
            AppLabelPolicy.parseHelperLabels(output, mapOf(
                "bin.mt.plus" to 10148, "app.baduid" to 10150, "app.fallback" to 10149,
            )),
        )
    }

    @Test
    fun unresolvedNameWaitsTwentyFourHoursBeforeAutomaticRetry() {
        val failedAt = 1_000_000L
        val miss = AppLabelPolicy.Miss(10148, "zh-CN", failedAt)
        assertFalse(AppLabelPolicy.shouldRetry(10148, "zh-CN", miss, failedAt))
        assertFalse(AppLabelPolicy.shouldRetry(10148, "zh-CN", miss,
            failedAt + AppLabelPolicy.MISS_TTL_MILLIS - 1))
        assertTrue(AppLabelPolicy.shouldRetry(10148, "zh-CN", miss,
            failedAt + AppLabelPolicy.MISS_TTL_MILLIS))
    }

    @Test
    fun manualRefreshBypassesRecentNameFailure() {
        val miss = AppLabelPolicy.Miss(10148, "zh-CN", 1_000_000L)
        assertTrue(AppLabelPolicy.shouldRetry(10148, "zh-CN", miss, 1_000_001L, forceRetry = true))
    }

    @Test
    fun changedUidOrLocaleInvalidatesNameFailure() {
        val miss = AppLabelPolicy.Miss(10148, "zh-CN", 1_000_000L)
        assertTrue(AppLabelPolicy.shouldRetry(10149, "zh-CN", miss, 1_000_001L))
        assertTrue(AppLabelPolicy.shouldRetry(10148, "en-US", miss, 1_000_001L))
    }

    @Test
    fun absentFailureOrClockCorrectionAllowsRetry() {
        assertTrue(AppLabelPolicy.shouldRetry(10148, "zh-CN", null, 1_000_000L))
        val futureMiss = AppLabelPolicy.Miss(10148, "zh-CN", 1_000_001L)
        assertTrue(AppLabelPolicy.shouldRetry(10148, "zh-CN", futureMiss, 1_000_000L))
    }
}
