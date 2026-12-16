package com.z150x.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * v2.4 · The physical key actions of the Zontes keyless (PKE 3.0) box — lock, unlock, fuel tank,
 * seat — over the same Nordic UART link as [PkeBattery], with the challenge-answer auth the
 * official Zontes Smart app uses (decompiled: BlueToothOperateActivity + MotorCtrlFragment + a.vf9;
 * 1 Dec 2026).
 *  - Ask:   `*BT,<pke>,10,008#`            → `*AT,…,008,<8-hex challenge>,<volts×10>#`
 *  - token = AES-ECB(key = key16 ⊕ challenge, data = PKE code zero-padded to 16 bytes),
 *    where key16 = AES-ECB(key "TAYOBTa1YCWc2gTS", data = MCU-ID bytes) and, when a Bluetooth
 *    password is set, its first three hex-decoded bytes are XORed in as well (vf9.a/MotorCtrl
 *    path; the older BlueToothOperate path is the same build without that XOR — reproduced by
 *    leaving the password empty).
 *  - Act:   `*BT,<pke>,10,001,<1|2|5|6>,<token>#` → `*AT,…,001,<same id>,<1 ok | 0 refused>#`
 *
 * The MCU ID (32 hex chars) and the optional Bluetooth password are shown by the official app
 * (vehicle management / bind screen); both also sit in the bike's own bind QR, which [bindQr]
 * accepts: `softwareCode;hardwareCode;<pkeCode>;keyVal1…4;<McuID>;<Imsi>` (BindMotorActivity).
 *
 * Pure builders + a blocking [send]; every write goes through [PkeBattery.write] and every frame
 * reaches the log masked ([masked], [PkeBattery.masked]).
 */
@SuppressLint("MissingPermission")
object PkeCommand {
    private const val STATIC_KEY = "TAYOBTa1YCWc2gTS"

    private const val KEY_MCU = "mcu"
    private const val KEY_PSW = "psw"

    /** Zontes command ids: 1 lock, 2 unlock, 5 fuel tank, 6 seat (sub-command 001). */
    enum class Action(val id: String) {
        LOCK("1"), UNLOCK("2"), TANK("5"), SEAT("6");

        /** What [send] should remember of the lock state after a confirmed command. */
        val lockValue: Boolean? get() = when (this) { LOCK -> true; UNLOCK -> false; else -> null }
    }

    enum class Failure { NO_CODE, NO_MCU, NO_PERMISSION, BLUETOOTH_OFF, NOT_FOUND, NO_LINK, BLOCKED, NO_CHALLENGE, NO_TOKEN, NO_ACK, REFUSED }

    class Result(val ok: Boolean, val failure: Failure?, val volts: Float?)

    /** A parsed Zontes bind QR ([bindQr]). */
    data class BindQr(val pke: String, val mcu: String)

    private fun log(s: String) = LogBus.log("[PKE] $s")

    // ── pure bits (unit-tested, golden vectors from the decompiled app itself)

    /** Strict hex decode (vf9.c0: whole pairs only); null on anything the official app would reject. */
    internal fun hexToBytes(s: String): ByteArray? {
        val t = s.trim()
        if (t.isEmpty()) return ByteArray(0)
        if (t.length % 2 != 0) return null
        val out = ByteArray(t.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(t[i * 2], 16)
            val lo = Character.digit(t[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) + lo).toByte()
        }
        return out
    }

    private fun aesEcbNoPad(key: ByteArray, data: ByteArray): ByteArray? = try {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        c.doFinal(data)
    } catch (_: Exception) { null }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /**
     * vf9.j: XOR the first three hex-decoded password bytes into the block. Character.digit's
     * -1 on non-hex letters replicates the official app byte-for-byte; an odd trailing char would
     * crash there and is simply dropped here.
     */
    private fun xorPsw(psw: String, block: ByteArray): ByteArray {
        val out = block.copyOf()
        val hex = psw.removePrefix("0x")
        val pairs = hex.length / 2
        for (i in 0 until minOf(3, pairs)) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            val b = ((hi shl 4) + lo).toByte()
            out[i] = (out[i].toInt() xor b.toInt()).toByte()
        }
        return out
    }

    /**
     * The challenge answer (vf9.a / BlueToothOperateActivity.y0 + t0). Null when the MCU ID isn't
     * 16 bytes of hex, the challenge isn't 4 bytes of hex, or the PKE code won't fit the
     * official app's 15-byte zero-pad.
     */
    internal fun token(mcuHex: String, pke: String, psw: String, nonceHex: String): String? {
        val mcu = hexToBytes(mcuHex) ?: return null
        if (mcu.size != 16) return null
        val nonce = hexToBytes(nonceHex) ?: return null
        if (nonce.size != 4) return null
        val key16 = aesEcbNoPad(STATIC_KEY.toByteArray(Charsets.UTF_8), mcu) ?: return null
        val block = ByteArray(16) {
            if (it < 12) key16[it] else (key16[it].toInt() xor nonce[it - 12].toInt()).toByte()
        }
        val mixed = if (psw.isBlank()) block else xorPsw(psw.trim(), block)
        val pkeBytes = pke.toByteArray(Charsets.UTF_8)
        if (pkeBytes.size > 15) return null
        val key = ByteArray(16).also { pkeBytes.copyInto(it) }
        return aesEcbNoPad(mixed, key)?.toHex()
    }

    /** `*BT,<pke>,10,001,<id>,<token>#` — the authenticated action frame. */
    internal fun frame(pke: String, action: Action, token: String): ByteArray =
        "*BT,$pke,10,001,${action.id},$token#".toByteArray(Charsets.US_ASCII)

    /** true ack ok, false refused, null not an ack to [action] (status 7 replies, other ids…). */
    internal fun ackFrom(reply: String, action: Action): Boolean? {
        val p = reply.trim().removeSuffix("#").split(",")
        if (p.firstOrNull() != "*AT") return null
        val i = p.indexOf("001").takeIf { it >= 1 } ?: return null
        if (p.getOrNull(i + 1) != action.id) return null
        return when (p.getOrNull(i + 2)?.trim()) { "1" -> true; "0" -> false; else -> null }
    }

    /** The Zontes bind QR (semicolon fields, BindMotorActivity "scandata"); field 7 is the MCU ID. */
    internal fun bindQr(raw: String): BindQr? {
        val f = raw.trim().removeSuffix("#").split(";")
        if (f.size < 8) return null
        val pke = PkeBattery.cleanCode(f[2])
        val mcu = f[7].trim()
        if (pke.length < 8) return null
        if (hexToBytes(mcu)?.size != 16) return null
        return BindQr(pke, mcu)
    }

    /** Frames as they appear in the log: PKE code masked by [PkeBattery.masked], token hidden. */
    internal fun masked(text: String, pke: String): String {
        val t = PkeBattery.masked(text, pke)
        val p = t.split(",")
        val i = p.indexOf("001")
        if (i >= 1 && p.size > i + 2 && p[i + 2].length > 8)
            return p.toMutableList().also { it[i + 2] = "••••" }.joinToString(",")
        return t
    }

    // ── storage (the same pke_box prefs as the battery code)

    fun mcu(ctx: Context): String = ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).getString(KEY_MCU, "").orEmpty()

    fun setMcu(ctx: Context, v: String) {
        ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MCU, v.trim().uppercase()).apply()
    }

    /** The Bluetooth pairing password set in the official app; blank keeps the pre-password token. */
    fun psw(ctx: Context): String = ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).getString(KEY_PSW, "").orEmpty()

    fun setPsw(ctx: Context, v: String) {
        ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PSW, v.trim()).apply()
    }

    // ── the command (blocking: call it off the main thread)

    fun send(ctx: Context, action: Action): Result {
        val pke = PkeBattery.code(ctx)
        if (pke.length < 8) return Result(false, Failure.NO_CODE, null)
        val mcuId = mcu(ctx)
        if (hexToBytes(mcuId)?.size != 16) return Result(false, Failure.NO_MCU, null)
        val btPsw = psw(ctx)
        if (Build.VERSION.SDK_INT >= 31 && listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
                .any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) {
            return Result(false, Failure.NO_PERMISSION, null)
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Result(false, Failure.BLUETOOTH_OFF, null)
        log("asking the keyless box to ${action.name.lowercase()} for PKE …${pke.takeLast(4)}")
        // A blocked write never reached the bike, so the second round can't repeat an action.
        return PkeBattery.retryIfBlocked({ it.failure == Failure.BLOCKED }) { sendOnce(ctx, adapter, pke, mcuId, btPsw, action) }
    }

    private fun sendOnce(ctx: Context, adapter: android.bluetooth.BluetoothAdapter, pke: String, mcuId: String, btPsw: String, action: Action): Result {
        val c = PkeBattery.connect(ctx, adapter, pke)
        val link = c.link ?: return Result(false, when (c.failure) {
            PkeBattery.Failure.NOT_FOUND -> Failure.NOT_FOUND
            else -> Failure.NO_LINK
        }, null)
        try {
            val x = exchange(link, pke, mcuId, btPsw, action)
            if (x.failure != null) {
                if (x.failure == Failure.REFUSED) log("the bike refused ${action.name.lowercase()} — MCU ID / Bluetooth password wrong?")
                return Result(false, x.failure, x.volts)
            }
            action.lockValue?.let { locked ->
                PkeBattery.save(ctx, PkeBattery.Reading(x.volts, locked, System.currentTimeMillis()))
            }
            log("${action.name.lowercase()} ok${x.volts?.let { " · battery %.1f V".format(it) } ?: ""}")
            return Result(true, null, x.volts)
        } finally {
            runCatching { link.gatt.disconnect() }; runCatching { link.gatt.close() }
        }
    }

    /** One challenge-and-command round on an open link: null [failure] means the bike took it. */
    private class Exchange(val failure: Failure?, val volts: Float?)

    private fun exchange(link: PkeBattery.Link, pke: String, mcuId: String, btPsw: String, action: Action): Exchange {
        val challenge = ask(link, pke, PkeBattery.frame(pke, PkeBattery.Query.HANDSHAKE), "008", null, 6_000)
            ?: return Exchange(if (link.blocked) Failure.BLOCKED else Failure.NO_CHALLENGE, null)
        val volts = PkeBattery.voltsFrom(challenge)
        val p = challenge.trim().removeSuffix("#").split(",")
        val i = p.indexOf("008")
        val nonce = p.getOrNull(i + 1)?.trim()?.removePrefix("0x").orEmpty()
        val tok = token(mcuId, pke, btPsw, nonce) ?: return Exchange(Failure.NO_TOKEN, volts)
        val ack = ask(link, pke, frame(pke, action, tok), "001", action, 8_000)
            ?: return Exchange(if (link.blocked) Failure.BLOCKED else Failure.NO_ACK, volts)
        return Exchange(if (ackFrom(ack, action) == true) null else Failure.REFUSED, volts)
    }

    // ── finding the Bluetooth password (pairing): the rider is only asked when the bike says no

    /** Where [findPassword] is, for the pairing screen's checklist. */
    enum class TryStage { FOUND, NO_PASSWORD, FACTORY_PASSWORD, TYPED }

    enum class TryState { RUNNING, OK, REFUSED }

    /** A password to try, and which checklist line it belongs to. */
    internal data class Candidate(val stage: TryStage, val psw: String)

    /** [failure] null = [psw] works and is saved; REFUSED = every candidate was turned down. */
    class Found(val failure: Failure?, val stage: TryStage?, val volts: Float?, val locked: Boolean?)

    /**
     * What pairing tries, in order. With nothing [typed]: no password (boxes never bound by the
     * newer official app), then the last 6 digits of the PKE code — the password the official app
     * itself sets at bind time (BindMotorActivity) — then whatever was [stored] before, if it is
     * neither of those. A [typed] password is tried alone.
     */
    internal fun candidates(pke: String, typed: String, stored: String = ""): List<Candidate> {
        if (typed.isNotBlank()) return listOf(Candidate(TryStage.TYPED, typed.trim()))
        val out = mutableListOf(Candidate(TryStage.NO_PASSWORD, ""))
        if (pke.length >= 6) out += Candidate(TryStage.FACTORY_PASSWORD, pke.takeLast(6))
        val old = stored.trim()
        if (old.isNotEmpty() && out.none { it.psw == old }) out += Candidate(TryStage.TYPED, old)
        return out
    }

    /**
     * The command a password is tested with: the one that leaves the bike as it is. A locked (or
     * unreadable) bike is told to lock, an unlocked one to unlock — so nothing opens or shuts
     * because the phone was pairing.
     */
    internal fun testAction(locked: Boolean?): Action = if (locked == false) Action.UNLOCK else Action.LOCK

    /**
     * Tries each of [candidates] against the bike and keeps the first one it accepts (blocking:
     * call it off the main thread). A refusal changes nothing on the bike and there is no lockout
     * (RE notes §6), so trying is safe. [onStage] reports progress from this thread.
     */
    fun findPassword(ctx: Context, typed: String, onStage: (TryStage, TryState) -> Unit): Found {
        val pke = PkeBattery.code(ctx)
        if (pke.length < 8) return Found(Failure.NO_CODE, null, null, null)
        val mcuId = mcu(ctx)
        if (hexToBytes(mcuId)?.size != 16) return Found(Failure.NO_MCU, null, null, null)
        if (Build.VERSION.SDK_INT >= 31 && listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
                .any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) {
            return Found(Failure.NO_PERMISSION, null, null, null)
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Found(Failure.BLUETOOTH_OFF, null, null, null)

        fun open(): PkeBattery.Link? = PkeBattery.connect(ctx, adapter, pke).link
        fun close(l: PkeBattery.Link?) { l ?: return; runCatching { l.gatt.disconnect() }; runCatching { l.gatt.close() } }

        log("pairing: looking for the Bluetooth password of PKE …${pke.takeLast(4)}")
        onStage(TryStage.FOUND, TryState.RUNNING)
        var link = open() ?: return Found(Failure.NOT_FOUND, null, null, null)
        var volts: Float? = null
        var refusals = 0
        var silences = 0
        try {
            fun status(l: PkeBattery.Link) = ask(l, pke, PkeBattery.frame(pke, PkeBattery.Query.STATUS), "001", null, 4_000)
                ?.let { PkeBattery.lockedFrom(it) }
            var locked = status(link)
            // Blocked is not "unreadable": guessing «locked» here could lock an unlocked bike.
            if (link.blocked) {
                close(link)
                link = open() ?: return Found(Failure.NO_LINK, null, null, null)
                locked = status(link)
                if (link.blocked) return Found(Failure.BLOCKED, null, null, null)
            }
            val action = testAction(locked)
            onStage(TryStage.FOUND, TryState.OK)
            for (c in candidates(pke, typed, psw(ctx))) {
                onStage(c.stage, TryState.RUNNING)
                var x = exchange(link, pke, mcuId, c.psw, action)
                // A box that went quiet after a refusal gets one fresh connection before giving up.
                if (x.failure == Failure.NO_CHALLENGE || x.failure == Failure.NO_ACK || x.failure == Failure.BLOCKED) {
                    close(link)
                    link = open() ?: return Found(Failure.NO_LINK, c.stage, volts, locked)
                    x = exchange(link, pke, mcuId, c.psw, action)
                }
                volts = x.volts ?: volts
                when (x.failure) {
                    null -> {
                        setPsw(ctx, c.psw)
                        PkeBattery.save(ctx, PkeBattery.Reading(volts, action.lockValue, System.currentTimeMillis()))
                        log("pairing: the bike accepted ${c.stage.name.lowercase()}")
                        onStage(c.stage, TryState.OK)
                        return Found(null, c.stage, volts, action.lockValue)
                    }
                    Failure.REFUSED -> {
                        refusals++
                        log("pairing: the bike refused ${c.stage.name.lowercase()}")
                        onStage(c.stage, TryState.REFUSED)
                    }
                    // Challenged twice and never answered the command: some boxes may say no by
                    // saying nothing, so this one counts as turned down and the next is tried.
                    Failure.NO_ACK -> {
                        silences++
                        log("pairing: no answer to ${c.stage.name.lowercase()} — moving on")
                        onStage(c.stage, TryState.REFUSED)
                    }
                    else -> return Found(x.failure, c.stage, volts, locked)
                }
            }
            // Nothing but silence is a bad link, not a password problem: don't ask for one.
            if (refusals == 0 && silences > 0) return Found(Failure.NO_ACK, null, volts, locked)
            return Found(Failure.REFUSED, null, volts, locked)
        } finally {
            close(link)
        }
    }

    /** Writes [bytes] and waits for the reply to that sub-command (other frames are skipped). */
    private fun ask(link: PkeBattery.Link, pke: String, bytes: ByteArray, want: String, action: Action?, timeoutMs: Long): String? {
        link.replies.clear()
        val ok = PkeBattery.write(link, bytes)
        log("→ ${masked(String(bytes, Charsets.US_ASCII), pke)}${if (ok) "" else " (write refused)"}")
        if (link.blocked) return null
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = until - System.currentTimeMillis()
            if (left <= 0) { log("no answer to $want${action?.let { ",${it.id}" } ?: ""}"); return null }
            val r = link.replies.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
            val p = r.split(",")
            val i = p.indexOf(want)
            if (i >= 1 && (action == null || p.getOrNull(i + 1) == action.id)) return r
        }
    }
}
