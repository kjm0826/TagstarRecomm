package com.kjm.tagstarrecomm

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews

class RecommendationWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.recommendation_widget)
            val prefs = context.getSharedPreferences("tagstar", Context.MODE_PRIVATE)
            val boss = prefs.getString("boss", "큐레무") ?: "큐레무"
            val cards = prefs.getString("cards", "1. 엠페르트 ★5 · 강철\n2. 초염몽 ★5 · 격투\n3. 메타그로스 ★6 · 강철") ?: ""
            views.setTextViewText(R.id.widgetTitle, "태그추천 · $boss")
            views.setTextViewText(R.id.widgetCards, cards)
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                val pending = android.app.PendingIntent.getActivity(context, 0, launch,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widgetTitle, pending)
                views.setOnClickPendingIntent(R.id.widgetCards, pending)
                views.setOnClickPendingIntent(R.id.widgetHint, pending)
            }
            manager.updateAppWidget(id, views)
        }
    }
}
