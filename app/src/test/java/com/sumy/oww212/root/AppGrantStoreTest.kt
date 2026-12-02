package com.sumy.oww212.root

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGrantStoreTest {

    @Test
    fun grantRecordProperties() {
        val record = GrantRecord(10148, "bin.mt.plus", 123456789L)
        assertEquals(10148, record.uid)
        assertEquals("bin.mt.plus", record.packageName)
        assertEquals(123456789L, record.grantedAt)
    }

    @Test
    fun grantRecordSerializationRoundTrip() {
        val records = listOf(
            GrantRecord(10148, "bin.mt.plus", 1000L),
            GrantRecord(2000, "com.android.shell", 2000L)
        )
        val array = JSONArray()
        records.forEach { r ->
            array.put(
                JSONObject()
                    .put("uid", r.uid)
                    .put("packageName", r.packageName)
                    .put("grantedAt", r.grantedAt)
            )
        }
        val encoded = array.toString()

        val parsedArray = JSONArray(encoded)
        val parsed = buildList {
            for (i in 0 until parsedArray.length()) {
                val obj = parsedArray.getJSONObject(i)
                add(
                    GrantRecord(
                        uid = obj.getInt("uid"),
                        packageName = obj.getString("packageName"),
                        grantedAt = obj.getLong("grantedAt")
                    )
                )
            }
        }

        assertEquals(records.size, parsed.size)
        assertEquals(records[0], parsed[0])
        assertEquals(records[1], parsed[1])
    }

    @Test
    fun auditRecordProperties() {
        val audit = AuditRecord(1L, 1000L, 10148, "bin.mt.plus", true)
        assertEquals(1L, audit.id)
        assertEquals(1000L, audit.timestamp)
        assertEquals(10148, audit.uid)
        assertEquals("bin.mt.plus", audit.packageName)
        assertTrue(audit.allowed)
    }
}
