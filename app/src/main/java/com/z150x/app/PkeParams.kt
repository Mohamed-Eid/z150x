package com.z150x.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * v2.4 · The keyless box's own settings — the "Vehicle Settings" screen of the official app
 * (decompiled: BlueToothSetParamActivity; 1 Dec 2026) — over the same Nordic UART link as
 * [PkeBattery]/[PkeCommand]. Five values live in the box, group 5:
 *  - key detection mode (0 / 1 / 2 — what happens when the key fob leaves range)
 *  - idle auto power-off (1–30 minutes)
 *  - ESS emergency-brake alarm on/off
 *  - double-click-opens-seat on/off
 *  - hand-brake alarm on/off
 *
 * Plain AT lines, no challenge and no token: `AT+READ_PARAM\r\n` → `READ_PARAM=5,<mode>,
 * <min>,<ess>,<seat>,<brake>`, and `AT+SET_PARAM=5,<mode>,<min>,<ess>,<seat>,<brake>\r\n` →
 * `SET_PARAM_OK` / `SET_PARAM_FAIL`. Values are checked against the official ranges before
 * anything is sent ([Params.valid]), and the two brake alarms stay on by default — they are
 * safety features; the pairing card says so when a rider turns one off.
 */
@SuppressLint("MissingPermission")
object PkeParams {
    internal const val READ_FRAME = "AT+READ_PARAM\r\n"

    /** The five box settings. [valid] gates everything that is sent to the box. */
    data class Params(
        val mode: Int,
        val idleOffMin: Int,
        val essAlarm: Boolean,
        val dblClickSeat: Boolean,
        val brakeAlarm: Boolean,
    ) {
        val valid: Boolean get() = mode in 0..2 && idleOffMin in 1..30
    }

    /** The box's factory defaults — the official app's own initial values (BlueToothSetParamActivity). */
    val FACTORY_DEFAULTS = Params(mode = 0, idleOffMin = 15, essAlarm = false, dblClickSeat = true, brakeAlarm = true)

    enum class Failure { NO_CODE, NO_PERMISSION, BLUETOOTH_OFF, NOT_FOUND, NO_LINK, BLOCKED, NO_REPLY, BAD_VALUES, REFUSED }

    class ReadResult(val params: Params?, val failure: Failure?)

    class ApplyResult(val ok: Boolean, val failure: Failure?)

    private fun log(s: String) = LogBus.log("[PKE] $s")

    // ── pure bits (unit-tested)

    private fun on(b: Boolean) = if (b) 1 else 0

    /** `AT+SET_PARAM=5,<mode>,<idleOffMin>,<ess>,<seat>,<brake>\r\n`. */
    internal fun applyFrame(p: Params): ByteArray =
        "AT+SET_PARAM=5,${p.mode},${p.idleOffMin},${on(p.essAlarm)},${on(p.dblClickSeat)},${on(p.brakeAlarm)}\r\n"
            .toByteArray(Charsets.US_ASCII)

    /** `READ_PARAM=5,<mode>,<min>,<ess>,<seat>,<brake>`, `\r` tail tolerated; null if out of range. */
    internal fun readFrom(reply: String): Params? {
        if (!reply.contains("READ_PARAM")) return null
        val eq = reply.indexOf('=')
        if (eq < 0) return null
        val f = reply.substring(eq + 1).trim().trimEnd('\r').split(",")
        if (f.size < 6) return null
        fun num(i: Int): Int? = f[i].trim().toIntOrNull()
        fun flag(i: Int): Boolean? = when (f[i].trim()) { "1" -> true; "0" -> false; else -> null }
        val p = Params(num(1) ?: return null, num(2) ?: return null, flag(3) ?: return null, flag(4) ?: return null, flag(5) ?: return null)
        return p.takeIf { it.valid }
    }

    // ── blocking calls (call them off the main thread)

    fun read(ctx: Context): ReadResult {
        val pre = precheck(ctx)
        if (pre != null) return ReadResult(null, pre)
        log("reading the keyless box settings")
        return PkeBattery.retryIfBlocked({ it.failure == Failure.BLOCKED }) { readOnce(ctx) }
    }

    private fun readOnce(ctx: Context): ReadResult {
        val link = connect(ctx) ?: return ReadResult(null, lastConnectFailure)
        try {
            val reply = ask(link, READ_FRAME.toByteArray(Charsets.US_ASCII), { it.contains("READ_PARAM") }, 6_000)
                ?: return ReadResult(null, if (link.blocked) Failure.BLOCKED else Failure.NO_REPLY)
            val p = readFrom(reply)
            if (p == null) { log("unrecognised settings reply: $reply"); return ReadResult(null, Failure.NO_REPLY) }
            log("settings: mode ${p.mode} · idle-off ${p.idleOffMin} min · ESS ${on(p.essAlarm)} · double-click-seat ${on(p.dblClickSeat)} · brake alarm ${on(p.brakeAlarm)}")
            return ReadResult(p, null)
        } finally {
            drop(link)
        }
    }

    fun apply(ctx: Context, p: Params): ApplyResult {
        if (!p.valid) return ApplyResult(false, Failure.BAD_VALUES)
        val pre = precheck(ctx)
        if (pre != null) return ApplyResult(false, pre)
        log("applying settings to the keyless box")
        return PkeBattery.retryIfBlocked({ it.failure == Failure.BLOCKED }) { applyOnce(ctx, p) }
    }

    private fun applyOnce(ctx: Context, p: Params): ApplyResult {
        val link = connect(ctx) ?: return ApplyResult(false, lastConnectFailure)
        try {
            val bytes = applyFrame(p)
            val reply = ask(link, bytes, { it.contains("SET_PARAM_OK") || it.contains("SET_PARAM_FAIL") }, 8_000)
                ?: return ApplyResult(false, if (link.blocked) Failure.BLOCKED else Failure.NO_REPLY)
            return if (reply.contains("SET_PARAM_OK")) ApplyResult(true, null)
            else ApplyResult(false, Failure.REFUSED)
        } finally {
            drop(link)
        }
    }

    // ── the plumbing (shared shape with PkeCommand, kept local like the rest of the app)

    private var lastConnectFailure = Failure.NO_LINK

    private fun precheck(ctx: Context): Failure? {
        if (PkeBattery.code(ctx).length < 8) return Failure.NO_CODE
        if (Build.VERSION.SDK_INT >= 31 && listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
                .any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) {
            return Failure.NO_PERMISSION
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Failure.BLUETOOTH_OFF
        return null
    }

    private fun connect(ctx: Context): PkeBattery.Link? {
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val c = PkeBattery.connect(ctx, adapter, PkeBattery.code(ctx))
        lastConnectFailure = when (c.failure) {
            PkeBattery.Failure.NOT_FOUND -> Failure.NOT_FOUND
            else -> Failure.NO_LINK
        }
        return c.link
    }

    private fun drop(link: PkeBattery.Link) {
        runCatching { link.gatt.disconnect() }; runCatching { link.gatt.close() }
    }

    /** Writes [bytes] and waits for a reply matching [want] (other frames are logged and skipped). */
    private fun ask(link: PkeBattery.Link, bytes: ByteArray, want: (String) -> Boolean, timeoutMs: Long): String? {
        link.replies.clear()
        val ok = PkeBattery.write(link, bytes)
        log("→ ${String(bytes, Charsets.US_ASCII).trim()}${if (ok) "" else " (write refused)"}")
        if (link.blocked) return null
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = until - System.currentTimeMillis()
            if (left <= 0) { log("no answer"); return null }
            val r = link.replies.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
            if (want(r)) return r
        }
    }
}
