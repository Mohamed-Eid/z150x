package com.z150x.app

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Hands the scooter key to the rider's Wear OS watch, so the watch can lock and unlock the
 * scooter by itself (the :wear app). The key goes on the Wear OS Data Layer, which only delivers
 * between this phone and the watches paired with it, and only to Z150X signed with the same key.
 *
 * Nothing is sent unless a watch with the Z150X watch app is there to take it. After that the
 * watch follows the phone: pair again, change the Bluetooth password or remove the key here, and
 * the watch gets the same.
 */
object WatchKeySync {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "watch-key").apply { isDaemon = true } }

    /** Kept here because SharedPreferences only holds its listeners weakly. */
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** What the watch was last given, so a new battery reading doesn't send the key again. */
    @Volatile private var sent: WatchKeyWire.Key? = null

    /** This phone has no Wear OS link at all (no watch app, no Play services): stop trying. */
    @Volatile private var unavailable = false

    private fun log(s: String) = LogBus.log("[watch] $s")

    /** Called once from [Z150XApp]: send what there is, then follow every change to the key. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> push(app) }
        prefsListener = listener
        app.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
        push(app)
    }

    /** [force]: a watch asked, so it gets an answer even if the key is the one already sent. */
    fun push(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        worker.execute {
            if (unavailable && !force) return@execute
            try {
                pushNow(app, force)
            } catch (e: Exception) {
                val api = (e.cause as? ApiException) ?: (e as? ApiException)
                if (api?.statusCode == CommonStatusCodes.API_NOT_CONNECTED || api?.statusCode == ConnectionResult.API_UNAVAILABLE) {
                    // The usual case: a phone that never had a watch. Said once, then left alone.
                    unavailable = true
                    log("no Wear OS on this phone: the key stays here")
                } else {
                    log("could not reach the watch: ${e.cause ?: e}")
                }
            }
        }
    }

    private fun current(ctx: Context) = WatchKeyWire.Key(PkeBattery.code(ctx), PkeCommand.mcu(ctx), PkeCommand.psw(ctx), language(ctx))

    /** The language chosen inside the app; empty when it follows the phone (the watch keeps its own). */
    private fun language(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 33) return ""
        val tags = ctx.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty()
        return when {
            tags.isEmpty() -> ""
            tags.startsWith("ar") -> "ar"
            else -> "en"
        }
    }

    private fun pushNow(app: Context, force: Boolean) {
        val key = current(app)
        if (!force && key == sent) return
        val data = Wearable.getDataClient(app)
        if (!key.complete) {
            // No key on the phone (any more): the watch must not keep one either.
            val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchKeyWire.PATH).build()
            val removed = Tasks.await(data.deleteDataItems(uri), 5, TimeUnit.SECONDS)
            if (removed > 0) log("key removed from the watch")
            sent = key
            return
        }
        val watches = Tasks.await(
            Wearable.getCapabilityClient(app).getCapability(WatchKeyWire.CAPABILITY, CapabilityClient.FILTER_ALL),
            5, TimeUnit.SECONDS,
        ).nodes
        // No watch app to take it: the key stays in the app. A watch installed later asks for it.
        if (watches.isEmpty()) return
        val request = PutDataMapRequest.create(WatchKeyWire.PATH)
        WatchKeyWire.toMap(key).forEach { (name, value) -> request.dataMap.putString(name, value) }
        // The Data Layer drops a write that changes nothing; the time makes an asked-for copy a change.
        request.dataMap.putLong("at", System.currentTimeMillis())
        Tasks.await(data.putDataItem(request.asPutDataRequest().setUrgent()), 5, TimeUnit.SECONDS)
        sent = key
        log("key sent to the watch for PKE …${key.pke.takeLast(4)}")
    }
}

/** Wear OS wakes this when a watch without a key asks for it ([WatchKeyWire.ASK_PATH]). */
class WatchKeyAskService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == WatchKeyWire.ASK_PATH) WatchKeySync.push(this, force = true)
    }
}
