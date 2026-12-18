
package com.z150x.app

import android.content.Context

/**
 * Small on/off app preferences (kept apart from the video-tuning [VideoPrefs]).
 *
 *  - [autoConnect]  — on launch, if a bike is paired and its Wi-Fi is in range, start connecting
 *    automatically instead of waiting for a tap. Default on; the rider can turn it off.
 *  - [autoRecovery] — the watchdog ([AndroidAutoService]) restarts the bike link if projection
 *    stalls or the dash drops, without a manual Stop/Start. Default on.
 *  - [forceNonTouch] — never advertise a touchscreen to Android Auto (focus/knob UI). Use when
 *    handlebar buttons do nothing because a touch profile was selected for a non-touch dash.
 *  - [forceTouch] — always advertise a touchscreen to Android Auto (touch UI). Use on bikes that
 *    default to focus/knob (e.g. 1000 MT‑X) when the rider wants panel touch. Mutually exclusive
 *    with [forceNonTouch].
 */
object AppSettings {
    private const val PREFS = "z150x_bike"
    private const val KEY_AUTO_CONNECT = "auto_connect"
    private const val KEY_AUTO_RECOVERY = "auto_recovery"
    private const val KEY_LOG_TRIPS = "log_trips"
    private const val KEY_NAME_RIDES = "name_rides_from_map"
    private const val KEY_FORCE_NON_TOUCH = "force_non_touch"
    private const val KEY_FORCE_TOUCH = "force_touch"
    private const val KEY_INCLUDE_SECRETS = "include_secrets_in_logs"
    private const val KEY_TRANSPORT = "wifi_transport"
    private const val KEY_EXTERNAL_CONTROL = "external_control"
    private const val KEY_BT_CLOCK = "bluetooth_clock_sync"
    private const val KEY_CLOCK_LAB_QUERY = "clock_lab_query"
    private const val KEY_CLOCK_LAB_TIMESYNC = "clock_lab_timesync"
    private const val KEY_KEEP_WIFI = "keep_wifi_after_disconnect"
    private const val KEY_CLOCK_RESYNC = "clock_resync_once"          // legacy boolean (zontes-1)
    private const val KEY_CLOCK_RESYNC_MODE = "clock_resync_mode"
    private const val KEY_BT_TRIGGER_MAC = "bt_trigger_mac"
    private const val KEY_BT_TRIGGER_NAME = "bt_trigger_name"
    private const val KEY_VOICE_ASSISTANT = "voice_assistant"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Google Assistant by voice through the dash. Only while this is on does the app ask for the
     * microphone, claim the microphone foreground-service type or open the mic for Android Auto.
     * Never chosen yet: on for a rider who had already allowed the microphone, off for everyone else.
     */
    fun voiceAssistant(ctx: Context): Boolean {
        val p = prefs(ctx)
        val stored = if (p.contains(KEY_VOICE_ASSISTANT)) p.getBoolean(KEY_VOICE_ASSISTANT, false) else null
        return voiceAssistantOn(stored, micGranted(ctx))
    }

    /** False until the rider has answered the question (the Connect dialog or the Settings switch). */
    fun voiceAssistantChosen(ctx: Context): Boolean = prefs(ctx).contains(KEY_VOICE_ASSISTANT)

    fun setVoiceAssistant(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_VOICE_ASSISTANT, on).apply()

    internal fun voiceAssistantOn(stored: Boolean?, micGranted: Boolean): Boolean = stored ?: micGranted

    fun micGranted(ctx: Context): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Voice can work right now: switched on and the microphone allowed. */
    fun voiceReady(ctx: Context): Boolean = voiceAssistant(ctx) && micGranted(ctx)

    fun autoConnect(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_CONNECT, true)
    fun setAutoConnect(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_AUTO_CONNECT, on).apply()

    /** v2.2: after 20 min without the bike, keep waiting for its Wi-Fi in low-power mode. */
    fun waitForBike(ctx: Context): Boolean = prefs(ctx).getBoolean("wait_for_bike", true)
    fun setWaitForBike(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("wait_for_bike", on).apply()

    fun autoRecovery(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_RECOVERY, true)
    fun setAutoRecovery(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_AUTO_RECOVERY, on).apply()

    fun logTrips(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOG_TRIPS, true)
    fun setLogTrips(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_LOG_TRIPS, on).apply()

    /**
     * Name rides from the map ("Maadi → Zamalek"): sends the start and end area of each ride to
     * OpenStreetMap's Nominatim service ([TripNames]). Default on; off means no such request at all.
     */
    fun nameRides(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NAME_RIDES, true)
    fun setNameRides(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_NAME_RIDES, on).apply()

    fun forceNonTouch(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FORCE_NON_TOUCH, true)
    fun setForceNonTouch(ctx: Context, on: Boolean) {
        val e = prefs(ctx).edit().putBoolean(KEY_FORCE_NON_TOUCH, on)
        if (on) e.putBoolean(KEY_FORCE_TOUCH, false)
        e.apply()
        BikeProfileHolder.forceNonTouch = on
        if (on) BikeProfileHolder.forceTouch = false
    }

    fun forceTouch(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FORCE_TOUCH, false)
    fun setForceTouch(ctx: Context, on: Boolean) {
        val e = prefs(ctx).edit().putBoolean(KEY_FORCE_TOUCH, on)
        if (on) e.putBoolean(KEY_FORCE_NON_TOUCH, false)
        e.apply()
        BikeProfileHolder.forceTouch = on
        if (on) BikeProfileHolder.forceNonTouch = false
    }

    /** When true, Share Logs / LogBus keep Wi‑Fi passwords and serials. Default off. */
    fun includeSecretsInLogs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_INCLUDE_SECRETS, false)
    fun setIncludeSecretsInLogs(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_INCLUDE_SECRETS, on).apply()
        LogBus.includeSecrets = on
    }

    fun transport(ctx: Context): WifiTransport =
        WifiTransport.byId(prefs(ctx).getString(KEY_TRANSPORT, null))
    fun setTransport(ctx: Context, t: WifiTransport) =
        prefs(ctx).edit().putString(KEY_TRANSPORT, t.id).apply()

    /**
     * Anonymous install ping + crash/error upload (random UUID only). Default **on**;
     * rider can turn off in Setup → Privacy. See PRIVACY.md.
     */
    /** Answer dash clock over BLE (EC-BTP). Off by default — bike must already be paired. */
    fun bluetoothClockSync(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BT_CLOCK, false)
    fun setBluetoothClockSync(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BT_CLOCK, on).apply()
        ClockLab.bluetooth = on
    }

    /** Clock lab `0x10450` reply. Default empty ack = Latest 2.0.13. Not in SettingsBackup. */
    fun clockLabQuery(ctx: Context): ClockQueryMode =
        ClockQueryMode.byId(prefs(ctx).getString(KEY_CLOCK_LAB_QUERY, null))
    fun setClockLabQuery(ctx: Context, mode: ClockQueryMode) {
        prefs(ctx).edit().putString(KEY_CLOCK_LAB_QUERY, mode.id).apply()
        ClockLab.query = mode
    }

    /** Clock lab `0x10600` reply. Default echo = Latest 2.0.13. Not in SettingsBackup. */
    fun clockLabTimeSync(ctx: Context): ClockTimeSyncMode =
        ClockTimeSyncMode.byId(prefs(ctx).getString(KEY_CLOCK_LAB_TIMESYNC, null))
    fun setClockLabTimeSync(ctx: Context, mode: ClockTimeSyncMode) {
        prefs(ctx).edit().putString(KEY_CLOCK_LAB_TIMESYNC, mode.id).apply()
        ClockLab.timeSync = mode
    }

    fun applyClockLabPreset(ctx: Context, preset: ClockLabPreset) {
        ClockLab.applyPreset(preset)
        prefs(ctx).edit()
            .putString(KEY_CLOCK_LAB_QUERY, ClockLab.query.id)
            .putString(KEY_CLOCK_LAB_TIMESYNC, ClockLab.timeSync.id)
            .putBoolean(KEY_BT_CLOCK, ClockLab.bluetooth)
            .apply()
    }

    /**
     * Stay associated to the bike SoftAP / Wi-Fi Direct after Stop so some dashes keep the clock.
     * Process is unbound so cellular/maps still work. Off by default.
     */
    fun keepWifiAfterDisconnect(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_KEEP_WIFI, false)
    fun setKeepWifiAfterDisconnect(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_KEEP_WIFI, on).apply()
        ClockLab.keepWifi = on
    }

    /**
     * Zontes clock resync policy ([ClockResyncMode]); only acts on channel 21340. Default SMART:
     * resync only after a late QUERY_TIME, up to 3 times per dash boot. Not in SettingsBackup.
     */
    fun clockResyncMode(ctx: Context): ClockResyncMode {
        val p = prefs(ctx)
        p.getString(KEY_CLOCK_RESYNC_MODE, null)?.let { return ClockResyncMode.byId(it) }
        // Migrate the zontes-1 on/off toggle: off stays off, on becomes the new default (smart).
        return if (p.contains(KEY_CLOCK_RESYNC) && !p.getBoolean(KEY_CLOCK_RESYNC, true)) {
            ClockResyncMode.OFF
        } else {
            ClockResyncMode.SMART
        }
    }
    fun setClockResyncMode(ctx: Context, mode: ClockResyncMode) {
        prefs(ctx).edit().putString(KEY_CLOCK_RESYNC_MODE, mode.id).apply()
        ClockLab.resyncMode = mode
    }

    /** v2.3 · Obey com.z150x.app.action.* broadcasts (Key Mapper / Tasker) while projecting. */
    fun externalControl(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EXTERNAL_CONTROL, false)
    fun setExternalControl(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_EXTERNAL_CONTROL, on).apply()

    /** Sync holder flags from prefs (call on process start / before connect). */
    /**
     * Bonded Bluetooth device that starts Connect when it ACL-connects. Null / blank = off.
     * Not exported in [SettingsBackup] (device-specific).
     */
    fun btTriggerMac(ctx: Context): String? =
        prefs(ctx).getString(KEY_BT_TRIGGER_MAC, null)?.takeIf { it.isNotBlank() }

    fun btTriggerName(ctx: Context): String? =
        prefs(ctx).getString(KEY_BT_TRIGGER_NAME, null)?.takeIf { it.isNotBlank() }

    /** True once the rider picked the trigger (or "none") themselves. */
    fun btTriggerChosen(ctx: Context): Boolean = prefs(ctx).getBoolean("bt_trigger_chosen", false)
    fun setBtTriggerChosen(ctx: Context) { prefs(ctx).edit().putBoolean("bt_trigger_chosen", true).apply() }

    fun setBtTrigger(ctx: Context, mac: String?, name: String?) {
        prefs(ctx).edit()
            .putString(KEY_BT_TRIGGER_MAC, mac?.ifBlank { null })
            .putString(KEY_BT_TRIGGER_NAME, name?.ifBlank { null })
            .apply()
    }

    fun applyToHolder(ctx: Context) {
        BikeProfileHolder.forceNonTouch = forceNonTouch(ctx)
        BikeProfileHolder.forceTouch = forceTouch(ctx)
        BikeProfileHolder.aaDpiOverride = VideoPrefs.dpiOverride(ctx)
        LogBus.includeSecrets = includeSecretsInLogs(ctx)
        ProfilePrefs.applyToHolder(ctx)
        ButtonMap.ensureDefaultsMigrated(ctx)
        ScreenMargins.load(ctx)
        ClockLab.applyFrom(
            clockLabQuery(ctx),
            clockLabTimeSync(ctx),
            bluetoothClockSync(ctx),
            keepWifiAfterDisconnect(ctx),
        )
        ClockLab.resyncMode = clockResyncMode(ctx)
    }
}

/** How to join the bike Wi‑Fi. [AUTO] prefers AP when the QR advertises it, else P2P. */
enum class WifiTransport(val id: String, val label: String, @androidx.annotation.StringRes val labelRes: Int) {
    AUTO("auto", "Auto (from QR)", R.string.code_transport_auto),
    AP("ap", "Force Wi‑Fi AP", R.string.code_transport_ap),
    P2P("p2p", "Force Wi‑Fi Direct", R.string.code_transport_p2p),
    ;

    companion object {
        fun byId(id: String?): WifiTransport =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}
