package com.sumy.oww212.root

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuRequestFilesTest {
    @Test
    fun acceptsOnlyAtomicallyPublishedRequestNames() {
        assertTrue(SuRequestFiles.isPublished("req.10148.345.1234567890"))
        assertTrue(SuRequestFiles.isPublished("req.2000.1.0"))
        listOf(null, "", "req.", "req.10148.345.123.tmp", "req.10148.345.123.tmp.tmp",
            "../req.10148.345.123", "req.10148.foo.123", "req.10148.345.-1").forEach {
            assertFalse("Must not treat $it as a published request", SuRequestFiles.isPublished(it))
        }
    }
}
