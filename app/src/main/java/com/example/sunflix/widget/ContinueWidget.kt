package com.example.sunflix.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import com.example.sunflix.MainActivity
import com.example.sunflix.R
import com.example.sunflix.data.BackgroundSync
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem

/** Startbildschirm-Widget: die nächsten drei Titel zum Weiterschauen (sonst Neuheiten). */
class ContinueWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Daten im Hintergrund laden (Netzwerk ist im Receiver nicht erlaubt)
        BackgroundSync.runOnce(context)
    }

    override fun onEnabled(context: Context) {
        BackgroundSync.schedule(context)
    }

    companion object {
        private val SLOTS = listOf(
            Triple(R.id.slot1, R.id.img1, R.id.title1),
            Triple(R.id.slot2, R.id.img2, R.id.title2),
            Triple(R.id.slot3, R.id.img3, R.id.title3),
        )

        fun hasWidgets(context: Context): Boolean =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, ContinueWidget::class.java)).isNotEmpty()

        /** Lädt Titel + Bilder und zeichnet alle Widgets neu (läuft im Hintergrund-Worker). */
        suspend fun refresh(context: Context, client: EmbyClient?) {
            if (!hasWidgets(context)) return
            val views = RemoteViews(context.packageName, R.layout.widget_continue)
            views.setOnClickPendingIntent(R.id.widget_header, openIntent(context, null, 0))

            if (client == null) {
                showEmpty(views, "Bitte in Sunflix anmelden")
            } else {
                val resume = runCatching { client.resume() }.getOrDefault(emptyList())
                val items = resume.ifEmpty { runCatching { client.latest() }.getOrDefault(emptyList()) }.take(3)
                views.setTextViewText(
                    R.id.widget_header,
                    if (resume.isNotEmpty()) "☀ Sunflix · Weiterschauen" else "☀ Sunflix · Neu für dich"
                )
                if (items.isEmpty()) showEmpty(views, "Nichts zum Weiterschauen")
                else {
                    views.setViewVisibility(R.id.widget_empty, View.GONE)
                    views.setViewVisibility(R.id.widget_row, View.VISIBLE)
                    SLOTS.forEachIndexed { i, (slot, img, title) ->
                        val item = items.getOrNull(i)
                        if (item == null) {
                            views.setViewVisibility(slot, View.INVISIBLE)
                        } else {
                            views.setViewVisibility(slot, View.VISIBLE)
                            views.setTextViewText(title, item.name)
                            thumbnail(client, item)?.let { views.setImageViewBitmap(img, it) }
                            views.setOnClickPendingIntent(slot, openIntent(context, item.id, i + 1))
                        }
                    }
                }
            }
            AppWidgetManager.getInstance(context)
                .updateAppWidget(ComponentName(context, ContinueWidget::class.java), views)
        }

        private fun showEmpty(views: RemoteViews, text: String) {
            views.setTextViewText(R.id.widget_empty, text)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            views.setViewVisibility(R.id.widget_row, View.GONE)
        }

        /** Querformat-Bild (Folgenbild / Hintergrund), klein genug für das Widget. */
        private suspend fun thumbnail(client: EmbyClient, item: EmbyItem): Bitmap? {
            for ((type, id, tag) in item.imageCandidates(wide = true)) {
                BackgroundSync.loadBitmap(client.imageUrl(id, tag, type, 220))?.let { return it }
            }
            return null
        }

        fun openIntent(context: Context, itemId: String?, requestCode: Int): PendingIntent =
            PendingIntent.getActivity(
                context, 1000 + requestCode,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .apply { itemId?.let { putExtra(MainActivity.EXTRA_OPEN_ITEM, it) } },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
