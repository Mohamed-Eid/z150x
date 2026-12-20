package com.z150x.app

/**
 * What the phone hands the rider's Wear OS watch so the watch can be the scooter's key by itself:
 * the three values the phone keeps after pairing, and the app's language. Pure — this file is
 * compiled into both apps (see wear/build.gradle.kts), so the two ends cannot disagree on a name.
 *
 * It travels over the Wear OS Data Layer, which only passes data between the rider's own phone
 * and watch, and only to an app with this application ID signed with the same key.
 */
internal object WatchKeyWire {
    /** The data item that carries the key: the phone writes it, the watch reads it. */
    const val PATH = "/z150x/key"

    /** A watch that has no key yet asks the phone for it with an empty message to this path. */
    const val ASK_PATH = "/z150x/key/ask"

    /** Declared by the watch app (res/values/wear.xml): how the phone knows a watch wants the key. */
    const val CAPABILITY = "z150x_watch_key"

    const val PKE = "pke"
    const val MCU = "mcu"
    const val PSW = "psw"
    const val LANG = "lang"

    /** [lang] is "ar", "en", or empty when the rider never chose one (the watch keeps its own). */
    data class Key(val pke: String, val mcu: String, val psw: String, val lang: String) {
        /** Enough to command the box: a PKE code and a 16-byte MCU ID. */
        val complete: Boolean get() = pke.length >= 8 && PkeCommand.hexToBytes(mcu)?.size == 16
    }

    fun toMap(k: Key): Map<String, String> = mapOf(PKE to k.pke, MCU to k.mcu, PSW to k.psw, LANG to k.lang)

    /** The key in what arrived, or null when it is not a whole one: a half key is never stored. */
    fun fromMap(get: (String) -> String?): Key? {
        val lang = get(LANG).orEmpty().trim().lowercase().takeIf { it == "ar" || it == "en" }.orEmpty()
        val key = Key(
            pke = PkeBattery.cleanCode(get(PKE)),
            mcu = get(MCU).orEmpty().trim().uppercase(),
            psw = get(PSW).orEmpty().trim(),
            lang = lang,
        )
        return key.takeIf { it.complete }
    }
}
