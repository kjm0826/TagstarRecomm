package com.kjm.tagstarrecomm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class RecommendationWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.recommendation_widget)
            val prefs = context.getSharedPreferences("tagstar", Context.MODE_PRIVATE)
            val boss = prefs.getString("boss", "원본 연결 대기") ?: "원본 연결 대기"
            val types = prefs.getString("types", "") ?: ""
            val cards = prefs.getString("cards", "앱을 열어 원본 추천 데이터를 불러오세요.") ?: ""
            val count = prefs.getInt("ownedCount", 0)
            val ko2 = prefs.getBoolean("ko2", false)
            val risky = prefs.getBoolean("risky", false)

            views.setTextViewText(R.id.widgetTitle, "TAGSTAR  ·  $boss")
            views.setTextViewText(R.id.widgetTypes, if (types.isBlank()) "보스 타입 및 약점 정보" else "보스 타입  $types")
            views.setTextViewText(R.id.widgetCards, cards)
            val state = when {
                count == 0 -> "보유 태그 미등록 · 앱에서 태그를 등록하세요"
                ko2 -> "보유 ${count}장 · 2턴 격파 가능 추천"
                risky -> "보유 ${count}장 · 생존 조건 주의"
                else -> "보유 ${count}장 · 원본 계산 결과"
            }
            views.setTextViewText(R.id.widgetHint, state)

            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent(context, MainActivity::class.java)
            val pending = PendingIntent.getActivity(
                context, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, pending)
            manager.updateAppWidget(id, views)
        }
    }
}
