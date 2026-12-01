package com.z150x.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PkeParamsTest {
    @Test fun parsesTheReadReply() {
        // BlueToothSetParamActivity splits after '=': group, mode, idle-off, ESS, seat, brake.
        val p = PkeParams.readFrom("READ_PARAM=5,0,15,0,1,1")!!
        assertEquals(0, p.mode)
        assertEquals(15, p.idleOffMin)
        assertFalse(p.essAlarm)
        assertTrue(p.dblClickSeat)
        assertTrue(p.brakeAlarm)

        val q = PkeParams.readFrom("READ_PARAM=5,2,30,1,0,0\r\n")!!
        assertEquals(2, q.mode)
        assertEquals(30, q.idleOffMin)
        assertTrue(q.essAlarm)
        assertFalse(q.dblClickSeat)
        assertFalse(q.brakeAlarm)
    }

    @Test fun rejectsWhatTheBoxShouldNeverSay() {
        assertNull(PkeParams.readFrom("READ_PARAM=5,3,15,0,1,1"))   // mode out of range
        assertNull(PkeParams.readFrom("READ_PARAM=5,1,0,1,1,1"))    // zero minutes
        assertNull(PkeParams.readFrom("READ_PARAM=5,1,31,1,1,1"))   // over 30 minutes
        assertNull(PkeParams.readFrom("READ_PARAM=5,1,15,2,1,1"))   // flag not 0/1
        assertNull(PkeParams.readFrom("READ_PARAM=5,1,15"))         // short line
        assertNull(PkeParams.readFrom("READ_PARAM 5,1,15,1,1,1"))   // no '='
        assertNull(PkeParams.readFrom("SET_PARAM_FAIL"))            // not a read reply at all
        assertNull(PkeParams.readFrom("READ_PARAM=5,x,15,1,1,1"))   // not a number
    }

    @Test fun buildsTheApplyFrame() {
        assertEquals("AT+READ_PARAM\r\n", PkeParams.READ_FRAME)
        assertEquals(
            "AT+SET_PARAM=5,2,20,1,1,1\r\n",
            String(PkeParams.applyFrame(PkeParams.Params(2, 20, essAlarm = true, dblClickSeat = true, brakeAlarm = true))),
        )
        assertEquals(
            "AT+SET_PARAM=5,0,1,0,0,0\r\n",
            String(PkeParams.applyFrame(PkeParams.Params(0, 1, essAlarm = false, dblClickSeat = false, brakeAlarm = false))),
        )
    }

    @Test fun onlyValidRangesAreSent() {
        assertTrue(PkeParams.Params(0, 1, true, true, true).valid)
        assertTrue(PkeParams.Params(2, 30, false, false, false).valid)
        assertFalse(PkeParams.Params(3, 15, true, true, true).valid)  // mode
        assertFalse(PkeParams.Params(1, 0, true, true, true).valid)    // minutes
        assertFalse(PkeParams.Params(1, 31, true, true, true).valid)   // minutes
    }

    @Test fun factoryDefaultsMatchTheOfficialApp() {
        // BlueToothSetParamActivity ships: n=0, o=15, p=0 (ESS off), q=1 (seat on), r=1 (brake on).
        val d = PkeParams.FACTORY_DEFAULTS
        assertEquals(0, d.mode)
        assertEquals(15, d.idleOffMin)
        assertFalse(d.essAlarm)
        assertTrue(d.dblClickSeat)
        assertTrue(d.brakeAlarm)
        assertTrue(d.valid)
    }
}
