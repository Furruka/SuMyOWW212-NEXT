package com.sumy.oww212.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootFileProtocolTest {
    @Test
    fun wrapperKeepsCompletionMarkerOutsideCommandSubshell() {
        val marker = "__SUMY_DONE_test"
        val wrapped = RootFileProtocol.wrapCommand("echo before; exit 7", marker)

        assertTrue(wrapped.startsWith("(\necho before; exit 7\n)\n"))
        assertTrue(wrapped.contains("__sumy_exec_rc=\$?\n"))
        assertTrue(wrapped.contains("printf '\\n$marker:%s\\n' \"\$__sumy_exec_rc\""))
        assertTrue(wrapped.endsWith("exit \"\$__sumy_exec_rc\""))
    }

    @Test
    fun ignoresOldOrIncompleteFileChannelResults() {
        val marker = "__SUMY_DONE_current"
        val stale = "__SUMY_DONE_old:0\n--- rc=0 ---\n"
        val incomplete = "$marker:0\n"

        assertNull(RootFileProtocol.parseResponse(stale, stale, stale.length.toLong(), marker))
        assertNull(RootFileProtocol.parseResponse(incomplete, incomplete, incomplete.length.toLong(), marker))
    }

    @Test
    fun parsesCurrentMarkerAndBoundsLargeOutput() {
        val marker = "__SUMY_DONE_current"
        val tail = "$marker:7\n--- rc=7 ---\n"
        val small = RootFileProtocol.parseResponse("hello\n$tail", tail, 40, marker)
        assertEquals("hello", small?.out)
        assertEquals(7, small?.code)
        assertFalse(small?.truncated ?: true)

        val large = RootFileProtocol.parseResponse(
            "kept head",
            tail,
            RootFileProtocol.MAX_OUTPUT_BYTES.toLong() + 100,
            marker,
        )
        assertTrue(large?.truncated ?: false)
        assertTrue(large?.out?.contains("output truncated") == true)
    }
}
