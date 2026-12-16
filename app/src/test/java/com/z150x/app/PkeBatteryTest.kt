package com.z150x.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PkeBatteryTest {
    @Test fun cleanCodeKeepsDigits() {
        assertEquals("050223176394404", PkeBattery.cleanCode(" 0502 2317-6394404 "))
        assertEquals("", PkeBattery.cleanCode(null))
    }

    @Test fun onlyBuildsTheTwoReadQueries() {
        assertEquals("*BT,0502,10,008#", String(PkeBattery.frame("0502", PkeBattery.Query.HANDSHAKE)))
        assertEquals("*BT,0502,10,001,7#", String(PkeBattery.frame("0502", PkeBattery.Query.STATUS)))
        // This file stays the read-only half; the lock/unlock/seat/tank frames are PkeCommand's.
        assertEquals(setOf("008", "001,7"), PkeBattery.Query.values().map { it.cmd }.toSet())
    }

    @Test fun parsesVoltage() {
        assertEquals(12.9f, PkeBattery.voltsFrom("*AT,0502,10,008,A1B2C3D4,129#")!!, 0.01f)
        assertEquals(13.4f, PkeBattery.voltsFrom("*AT,x,y,008,CHAL,134")!!, 0.01f)
        assertNull(PkeBattery.voltsFrom("*AT,x,y,008,CHAL,999#")) // out of range
        assertNull(PkeBattery.voltsFrom("*BT,0502,10,008#"))      // our own request, not a reply
        assertNull(PkeBattery.voltsFrom("garbage"))
    }

    @Test fun parsesLockState() {
        assertEquals(true, PkeBattery.lockedFrom("*AT,x,y,001,7,1#"))
        assertEquals(false, PkeBattery.lockedFrom("*AT,x,y,001,7,2#"))
        assertNull(PkeBattery.lockedFrom("*AT,x,y,001,1,1#")) // action 1 (lock command echo), not status 7
        assertNull(PkeBattery.lockedFrom("*AT,x,y,008,c,129#"))
    }

    @Test fun matchesBoxByCodeOrName() {
        val pke = "050223176394404"
        val adv = ("prefix" + pke + "tail").toByteArray()
        assertTrue(PkeBattery.matches(adv, null, pke))
        assertTrue(PkeBattery.matches(null, "PKE-4404", pke))
        assertFalse(PkeBattery.matches(null, "SomeEarbuds", pke))
        assertFalse(PkeBattery.matches(null, null, "0502")) // too short to match on
    }

    @Test fun masksCodeAndChallenge() {
        val m = PkeBattery.masked("*AT,050223176394404,10,008,SECRETCHAL,129#", "050223176394404")
        assertFalse(m.contains("050223176394404"))
        assertFalse(m.contains("SECRETCHAL"))
        assertTrue(m.contains("4404"))
        assertTrue(m.contains("129"))
    }

    @Test fun splitsProtocolFramesAndAtLines() {
        fun frames(vararg chunks: String): List<String> {
            val b = StringBuilder()
            for (c in chunks) b.append(c)
            return PkeBattery.takeFrames(b)
        }
        // Plain protocol frame.
        assertEquals(listOf("*AT,x,y,001,7,1#"), frames("*AT,x,y,001,7,1#"))
        // AT line replies (READ_PARAM / SET_PARAM) carry no * or # — only \r\n.
        assertEquals(listOf("READ_PARAM=5,1,15,1,1,1"), frames("READ_PARAM=5,1,15,1,1,1\r\n"))
        assertEquals(listOf("AT+SET_PARAM_OK"), frames("AT+SET_PARAM_OK\r\n"))
        // Both shapes in one stream, in order, even when split across notifications.
        assertEquals(
            listOf("SET_PARAM_OK", "*AT,x,y,001,7,1#"),
            frames("SET_PARAM_OK\r", "\n*AT,x,y,001,", "7,1#"),
        )
        // A line before a frame, and garbage before a frame is dropped as before.
        assertEquals(listOf("SET_PARAM_FAIL", "*AT,a#"), frames("SET_PARAM_FAIL\r\nxx*AT,a#"))
        // Incomplete frames stay buffered, not emitted.
        val b = StringBuilder("*AT,x,y,008,CHAL")
        assertEquals(emptyList<String>(), PkeBattery.takeFrames(b))
        b.append(",129#")
        assertEquals(listOf("*AT,x,y,008,CHAL,129#"), PkeBattery.takeFrames(b))
        // An incomplete frame is never eaten by a later newline.
        val c = StringBuilder("*AT,x,y,008")
        c.append(",129#AT+SET_PARAM_OK\r\n")
        assertEquals(listOf("*AT,x,y,008,129#", "AT+SET_PARAM_OK"), PkeBattery.takeFrames(c))
    }

    @Test fun aWriteThePhoneForbidsDoesNotCrash() {
        assertEquals(PkeBattery.Sent.OK, PkeBattery.attempt { true })
        assertEquals(PkeBattery.Sent.REFUSED, PkeBattery.attempt { false })
        // OPPO CPH2235, Android 13 (crash log of 15 Dec 2026).
        assertEquals(PkeBattery.Sent.BLOCKED, PkeBattery.attempt { throw SecurityException("Need BLUETOOTH PRIVILEGED permission") })
    }

    @Test fun aBlockedRoundIsTriedOnceMoreAndNoMore() {
        var rounds = 0
        assertEquals("ok", PkeBattery.retryIfBlocked({ it == "blocked" }) { if (++rounds == 1) "blocked" else "ok" })
        assertEquals(2, rounds)
        rounds = 0
        assertEquals("blocked", PkeBattery.retryIfBlocked({ it == "blocked" }) { rounds++; "blocked" })
        assertEquals(2, rounds)
        rounds = 0
        assertEquals("ok", PkeBattery.retryIfBlocked({ it == "blocked" }) { rounds++; "ok" })
        assertEquals(1, rounds)
    }
}
