package com.z150x.wear

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.z150x.app.LogBus
import com.z150x.app.PkeBattery
import com.z150x.app.PkeCommand
import com.z150x.app.WatchKeyWire
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The scooter key as the watch holds it. The key itself lives where the shared key code keeps it
 * ([PkeBattery] / [PkeCommand], the same private store as on the phone); this adds how it gets
 * here — handed over by the phone app on the Wear OS Data Layer — and the app's language.
 */
internal object WatchKey {
    private const val UI_PREFS = "watch_ui"
    private const val KEY_LANG = "lang"

    /** The open key screen, told (on any thread) when the key or the last reading changes. */
    @Volatile var listener: (() -> Unit)? = null

    fun changed() {
        listener?.invoke()
    }

    fun paired(ctx: Context): Boolean =
        WatchKeyWire.Key(PkeBattery.code(ctx), PkeCommand.mcu(ctx), "", "").complete

    // ── language: the one chosen in the phone app; empty = the watch's own

    fun lang(ctx: Context): String = ctx.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, "").orEmpty()

    fun setLang(ctx: Context, lang: String) {
        ctx.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LANG, lang).apply()
    }

    /** [base] in the app's language. Arabic keeps Western digits, as in the phone app. */
    fun localized(base: Context): Context {
        val lang = lang(base)
        if (lang.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(if (lang == "ar") "ar-u-nu-latn" else lang))
        return base.createConfigurationContext(config)
    }

    // ── the key

    fun accept(ctx: Context, key: WatchKeyWire.Key) {
        val app = ctx.applicationContext
        // Another scooter's key: what the watch remembered of the old one goes first.
        if (PkeBattery.code(app) != key.pke) {
            app.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        }
        setLang(app, key.lang)
        PkeCommand.setMcu(app, key.mcu)
        PkeCommand.setPsw(app, key.psw)
        PkeBattery.setCode(app, key.pke) // last: this one announces the change
        LogBus.log("[watch] key received for PKE …${key.pke.takeLast(4)}")
    }

    /** The phone no longer has a key (or the rider unpaired it): the watch drops its copy. */
    fun forget(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        LogBus.log("[watch] key removed")
        changed()
    }

    enum class Asked { HAVE_KEY, WAITING, NO_PHONE, UNAVAILABLE }

    /**
     * Looks for the key the phone has already put on the Data Layer; if there is none, asks the
     * phone for it (the answer arrives in [KeySyncService]). Blocking: call it off the main thread.
     */
    fun fetch(ctx: Context): Asked {
        val app = ctx.applicationContext
        return try {
            val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).authority("*").path(WatchKeyWire.PATH).build()
            val items = Tasks.await(Wearable.getDataClient(app).getDataItems(uri), 5, TimeUnit.SECONDS)
            try {
                for (item in items) {
                    if (item.uri.path != WatchKeyWire.PATH) continue
                    val map = DataMapItem.fromDataItem(item).dataMap
                    val key = WatchKeyWire.fromMap { map.getString(it) } ?: continue
                    accept(app, key)
                    return Asked.HAVE_KEY
                }
            } finally {
                items.release()
            }
            val nodes = Tasks.await(Wearable.getNodeClient(app).connectedNodes, 5, TimeUnit.SECONDS)
            if (nodes.isEmpty()) return Asked.NO_PHONE
            val messages = Wearable.getMessageClient(app)
            for (node in nodes) Tasks.await(messages.sendMessage(node.id, WatchKeyWire.ASK_PATH, ByteArray(0)), 5, TimeUnit.SECONDS)
            LogBus.log("[watch] asked the phone for the key")
            Asked.WAITING
        } catch (e: Exception) {
            LogBus.log("[watch] could not reach the phone: $e")
            Asked.UNAVAILABLE
        }
    }
}
