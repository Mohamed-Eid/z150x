package com.z150x.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/**
 * The scooter key on the phone's home screen: the last state the bike reported, with lock and
 * unlock one tap away. The taps open [KeyQuickActivity], which does the talking (and asks for the
 * phone's own lock before unlocking). An unpaired phone gets one tap into pairing instead.
 */
class KeyWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = render(ctx, mgr, ids)

    companion object {
        /** Redraw every placed widget; called whenever the pairing or the last reading changes. */
        fun refresh(ctx: Context) {
            try {
                val app = ctx.applicationContext
                val mgr = AppWidgetManager.getInstance(app) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(app, KeyWidget::class.java))
                if (ids.isNotEmpty()) render(app, mgr, ids)
            } catch (e: Exception) {
                LogBus.log("[widget] key widget refresh failed: $e")
            }
        }

        private fun activity(ctx: Context, code: Int, intent: Intent): PendingIntent = PendingIntent.getActivity(
            ctx, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun render(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val paired = KeyUi.paired(ctx)
            val last = PkeBattery.last(ctx)
            for (id in ids) {
                val v = RemoteViews(ctx.packageName, R.layout.widget_key)
                if (!paired) {
                    v.setTextViewText(R.id.wk_state, ctx.getString(R.string.kw_unknown))
                    v.setTextViewText(R.id.wk_sub, ctx.getString(R.string.kw_setup))
                    v.setImageViewResource(R.id.wk_icon, R.drawable.ic_z_key)
                    v.setViewVisibility(R.id.wk_lock, View.GONE)
                    v.setViewVisibility(R.id.wk_unlock, View.GONE)
                    v.setOnClickPendingIntent(R.id.wk_root, activity(ctx, 4321, Intent(ctx, KeylessPairingActivity::class.java)))
                } else {
                    v.setTextViewText(R.id.wk_state, ctx.getString(when (last?.locked) {
                        true -> R.string.key_state_locked
                        false -> R.string.key_state_unlocked
                        null -> R.string.kw_unknown
                    }))
                    v.setImageViewResource(R.id.wk_icon, when (last?.locked) {
                        true -> R.drawable.ic_z_lock
                        false -> R.drawable.ic_z_unlock
                        null -> R.drawable.ic_z_key
                    })
                    val volts = last?.volts?.let { ctx.getString(R.string.kp_stat_volts, "%.1f".format(java.util.Locale.US, it)) }
                    v.setTextViewText(R.id.wk_sub, volts ?: ctx.getString(R.string.z_keyless))
                    v.setViewVisibility(R.id.wk_lock, View.VISIBLE)
                    v.setViewVisibility(R.id.wk_unlock, View.VISIBLE)
                    v.setOnClickPendingIntent(R.id.wk_root, activity(ctx, 4322, Intent(ctx, KeylessActivity::class.java)))
                    v.setOnClickPendingIntent(R.id.wk_lock, activity(ctx, 4323, KeyQuickActivity.intent(ctx, PkeCommand.Action.LOCK)))
                    v.setOnClickPendingIntent(R.id.wk_unlock, activity(ctx, 4324, KeyQuickActivity.intent(ctx, PkeCommand.Action.UNLOCK)))
                }
                mgr.updateAppWidget(id, v)
            }
        }
    }
}
