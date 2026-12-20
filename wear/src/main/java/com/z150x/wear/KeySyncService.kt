package com.z150x.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.z150x.app.WatchKeyWire

/**
 * Wear OS wakes this when the phone app writes or removes the scooter key on the Data Layer, the
 * key screen open or not: pair (or re-pair) on the phone and the watch follows.
 */
class KeySyncService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            val item = event.dataItem
            if (item.uri.path != WatchKeyWire.PATH) continue
            when (event.type) {
                DataEvent.TYPE_CHANGED -> {
                    val map = DataMapItem.fromDataItem(item).dataMap
                    WatchKeyWire.fromMap { map.getString(it) }?.let { WatchKey.accept(this, it) }
                }
                DataEvent.TYPE_DELETED -> WatchKey.forget(this)
            }
        }
    }
}
