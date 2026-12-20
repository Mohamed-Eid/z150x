package com.z150x.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchKeyWireTest {
    private val mcu = "00112233445566778899AABBCCDDEEFF"
    private val key = WatchKeyWire.Key("123456789012345", mcu, "345678", "ar")

    @Test fun `a key survives the trip to the watch`() {
        val wire = WatchKeyWire.toMap(key)
        assertEquals(key, WatchKeyWire.fromMap { wire[it] })
    }

    @Test fun `what arrives is cleaned like what the phone stores`() {
        val wire = mapOf("pke" to " 1234-5678 9012345 ", "mcu" to " ${mcu.lowercase()} ", "psw" to " 345678 ", "lang" to "AR")
        assertEquals(key, WatchKeyWire.fromMap { wire[it] })
    }

    @Test fun `half a key is not a key`() {
        assertFalse(WatchKeyWire.Key("", mcu, "", "").complete)
        assertFalse(WatchKeyWire.Key("123456789012345", "0011", "", "").complete)
        assertTrue(key.complete)
        assertNull(WatchKeyWire.fromMap { mapOf("pke" to "123456789012345")[it] })
        assertNull(WatchKeyWire.fromMap { mapOf("mcu" to mcu)[it] })
        assertNull(WatchKeyWire.fromMap { null })
    }

    @Test fun `no password and no language are fine`() {
        val bare = WatchKeyWire.fromMap { mapOf("pke" to "123456789012345", "mcu" to mcu)[it] }
        assertEquals(WatchKeyWire.Key("123456789012345", mcu, "", ""), bare)
        val odd = WatchKeyWire.fromMap { mapOf("pke" to "123456789012345", "mcu" to mcu, "lang" to "fr")[it] }
        assertEquals("", odd?.lang)
    }

    @Test fun `the watch listens where the phone writes`() {
        // The watch's manifest filters on the key path; the ask path must not look like a key.
        assertTrue(WatchKeyWire.ASK_PATH.startsWith(WatchKeyWire.PATH))
        assertFalse(WatchKeyWire.ASK_PATH == WatchKeyWire.PATH)
    }
}
