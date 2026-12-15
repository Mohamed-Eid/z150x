package com.z150x.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PkeCommandTest {
    private val mcu = "A1B2C3D4E5F60718293A4B5C6D7E8F90"
    private val pke = "050223176394404"

    @Test fun tokenMatchesTheDecompiledApp() {
        // Golden vectors produced by a line-faithful transcription of a.vf9 (h, i, K, j, N, c0, e).
        assertEquals("e8967f1ca7eee8ee2278c95ee90c8482", PkeCommand.token(mcu, pke, "", "A1B2C3D4"))
        assertEquals("008fe36fb42a17004af2cb333cc1d7ba", PkeCommand.token(mcu, pke, "123456", "DEADBEEF"))
        assertEquals("7fdd797fa8a7b93cacdf26cf46ebd8df", PkeCommand.token(mcu, pke, "0x112233", "00010203"))
        assertEquals("3360e8d4b638b1ad205291d0ae87aea0",
            PkeCommand.token("00112233445566778899AABBCCDDEEFF", pke, "987654", "FFFFFF00"))
        // The official app's Character.digit quirk: non-hex password letters decode as -1 → 0xEF.
        assertEquals("8fb6f8532f95c85221861eb0399377a7", PkeCommand.token(mcu, pke, "zzzz", "0A0B0C0D"))
    }

    @Test fun tokenRejectsWhatTheAppWouldReject() {
        assertNull(PkeCommand.token("A1B2", pke, "", "A1B2C3D4"))              // MCU ID not 16 bytes
        assertNull(PkeCommand.token("nothexnothexnothexnothexnothexno", pke, "", "A1B2C3D4"))
        assertNull(PkeCommand.token(mcu, pke, "", "A1B2C3"))                  // challenge not 4 bytes
        assertNull(PkeCommand.token(mcu, pke, "", "A1B2C3D"))                // odd hex
        assertNull(PkeCommand.token(mcu, "0502231763944044", "", "A1B2C3D4")) // PKE code longer than 15 bytes
        assertNull(PkeCommand.token("", pke, "", "A1B2C3D4"))                 // no MCU ID at all
    }

    @Test fun buildsTheActionFrames() {
        val tok = PkeCommand.token(mcu, pke, "", "A1B2C3D4")!!
        assertEquals("*BT,$pke,10,001,1,$tok#", String(PkeCommand.frame(pke, PkeCommand.Action.LOCK, tok)))
        assertEquals("*BT,$pke,10,001,2,$tok#", String(PkeCommand.frame(pke, PkeCommand.Action.UNLOCK, tok)))
        assertEquals("*BT,$pke,10,001,5,$tok#", String(PkeCommand.frame(pke, PkeCommand.Action.TANK, tok)))
        assertEquals("*BT,$pke,10,001,6,$tok#", String(PkeCommand.frame(pke, PkeCommand.Action.SEAT, tok)))
        assertEquals(setOf("1", "2", "5", "6"), PkeCommand.Action.values().map { it.id }.toSet())
    }

    @Test fun parsesAcks() {
        assertEquals(true, PkeCommand.ackFrom("*AT,x,y,001,1,1#", PkeCommand.Action.LOCK))
        assertEquals(false, PkeCommand.ackFrom("*AT,x,y,001,1,0#", PkeCommand.Action.LOCK))
        assertEquals(true, PkeCommand.ackFrom("*AT,x,y,001,6,1#", PkeCommand.Action.SEAT))
        assertNull(PkeCommand.ackFrom("*AT,x,y,001,2,1#", PkeCommand.Action.LOCK))   // another action's ack
        assertNull(PkeCommand.ackFrom("*AT,x,y,001,7,1#", PkeCommand.Action.LOCK))    // status reply, not an ack
        assertNull(PkeCommand.ackFrom("*BT,x,y,001,1,1#", PkeCommand.Action.LOCK))    // our own frame echoed
        assertNull(PkeCommand.ackFrom("garbage", PkeCommand.Action.SEAT))
    }

    @Test fun lockValueFollowsTheAction() {
        assertEquals(true, PkeCommand.Action.LOCK.lockValue)
        assertEquals(false, PkeCommand.Action.UNLOCK.lockValue)
        assertNull(PkeCommand.Action.TANK.lockValue)
        assertNull(PkeCommand.Action.SEAT.lockValue)
    }

    @Test fun parsesTheBindQr() {
        // BindMotorActivity "scandata": softwareCode;hardwareCode;pkeCode;keyVal1..4;McuID;ImsiStr.
        val qr = "125;Z150X-HW;050223176394404;k1;k2;k3;k4;A1B2C3D4E5F60718293A4B5C6D7E8F90;46000#"
        val b = PkeCommand.bindQr(qr)
        assertNotNull(b)
        assertEquals("050223176394404", b!!.pke)
        assertEquals(mcu, b.mcu)
        assertNull(PkeCommand.bindQr("125;Z150X-HW;050223176394404;k1"))                 // too few fields
        assertNull(PkeCommand.bindQr("125;;050223176394404;k1;k2;k3;k4;nothex;k"))      // MCU ID not hex
        assertNull(PkeCommand.bindQr("125;Z;0502;k1;k2;k3;k4;$mcu;k"))                   // PKE code too short
    }

    @Test fun masksCodeAndToken() {
        val tok = PkeCommand.token(mcu, pke, "", "A1B2C3D4")!!
        val m = PkeCommand.masked("*BT,$pke,10,001,6,$tok#", pke)
        assertFalse(m.contains(pke))
        assertFalse(m.contains(tok))
        assertTrue(m.contains("••••"))
        // Status and ack replies carry no token — they stay readable.
        assertTrue(PkeCommand.masked("*AT,$pke,10,001,7,1#", pke).endsWith("001,7,1#"))
        assertTrue(PkeCommand.masked("*AT,$pke,10,001,6,1#", pke).endsWith("001,6,1#"))
        // The challenge is hidden by the battery half of the mask.
        assertFalse(PkeCommand.masked("*AT,$pke,10,008,SECRETCHAL,129#", pke).contains("SECRETCHAL"))
    }

    @Test fun pairingTriesNoPasswordThenTheFactoryOne() {
        // Nothing typed: the pre-password token first, then the password the official app sets at bind.
        assertEquals(
            listOf(
                PkeCommand.Candidate(PkeCommand.TryStage.NO_PASSWORD, ""),
                PkeCommand.Candidate(PkeCommand.TryStage.FACTORY_PASSWORD, "394404"),
            ),
            PkeCommand.candidates(pke, ""),
        )
        assertEquals(PkeCommand.candidates(pke, ""), PkeCommand.candidates(pke, "   "))
        // A typed password is tried on its own, trimmed.
        assertEquals(listOf(PkeCommand.Candidate(PkeCommand.TryStage.TYPED, "abc123")), PkeCommand.candidates(pke, " abc123 "))
        // A password saved earlier is kept as the last resort, unless it is one of the two already tried.
        assertEquals(PkeCommand.Candidate(PkeCommand.TryStage.TYPED, "mine99"), PkeCommand.candidates(pke, "", "mine99").last())
        assertEquals(3, PkeCommand.candidates(pke, "", "mine99").size)
        assertEquals(2, PkeCommand.candidates(pke, "", "394404").size)
        // The two automatic tries really are two different answers to the same challenge.
        val (a, b) = PkeCommand.candidates(pke, "").map { PkeCommand.token(mcu, pke, it.psw, "A1B2C3D4") }
        assertNotNull(a); assertNotNull(b)
        assertFalse(a == b)
    }

    @Test fun pairingTestsWithTheCommandThatChangesNothing() {
        assertEquals(PkeCommand.Action.LOCK, PkeCommand.testAction(true))     // locked stays locked
        assertEquals(PkeCommand.Action.UNLOCK, PkeCommand.testAction(false))  // unlocked stays unlocked
        assertEquals(PkeCommand.Action.LOCK, PkeCommand.testAction(null))     // unknown: the safe direction
    }

    @Test fun hexDecode() {
        assertEquals(16, PkeCommand.hexToBytes(mcu)!!.size)
        assertEquals(0xA1.toByte(), PkeCommand.hexToBytes(mcu)!![0])
        assertEquals(0x90.toByte(), PkeCommand.hexToBytes(mcu)!![15])
        assertNull(PkeCommand.hexToBytes("A1B"))     // odd length
        assertNull(PkeCommand.hexToBytes("A1B2G4"))  // not hex
        assertEquals(0, PkeCommand.hexToBytes("")!!.size)
    }
}
