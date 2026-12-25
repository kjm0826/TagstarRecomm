package com.kjm.tagstarrecomm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class RecommendationWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.recommendation_widget)
            val prefs = context.getSharedPreferences("tagstar", Context.MODE_PRIVATE)
            val boss = prefs.getString("boss", "보스 검색") ?: "보스 검색"
            val types = prefs.getString("types", "") ?: ""
            val turnsJson = prefs.getString("turnsJson", "[]") ?: "[]"
            val bossImageUrl = prefs.getString("bossImageUrl", "") ?: ""
            val supportName = prefs.getString("supportName", "") ?: ""
            val supportMove = prefs.getString("supportMove", "") ?: ""
            val supportImage = prefs.getString("supportImageBase64", "") ?: ""
            fun subLabel(slot: Int): String {
                val raw = prefs.getString("sub$slot", "").orEmpty()
                if (raw.isBlank()) return ""
                return try {
                    val item = if (raw.startsWith("{")) JSONObject(raw) else JSONObject().put("name", raw)
                    val name = item.optString("name")
                    val rank = item.optInt("rank", 0)
                    val set = item.optString("set")
                    if (name.isBlank()) "" else name + (if (rank > 0) " ★$rank" else "") + (if (set.isNotBlank()) " · " + set + "탄" else "")
                } catch (_: Exception) { raw }
            }
            val selectedSubs = listOf(subLabel(1), subLabel(2)).filter { it.isNotBlank() }
            val supportMode = prefs.getString("supportMode", "") ?: ""
            val count = prefs.getInt("ownedCount", 0)
            val ko2 = prefs.getBoolean("ko2", false)
            val risky = prefs.getBoolean("risky", false)

            views.setTextViewText(R.id.widgetTitle, boss)
            views.setTextViewText(R.id.widgetSubs, if (selectedSubs.isEmpty()) "서브 미선택" else "서브 상대  " + selectedSubs.joinToString("  /  "))
            views.setTextViewText(R.id.widgetTypes, if (types.isBlank()) "보스 타입 정보" else {
                val weak = prefs.getString("weak", "").orEmpty()
                if (weak.isBlank()) types else "$types\n약점 $weak"
            })
            views.setTextViewText(R.id.widgetSupport,
                if (supportName.isBlank()) "서포트 추천 대기" else {
                    val strength = prefs.getString("supportEff", "").orEmpty()
                    "$supportName · $supportMove" + if (strength.isBlank()) "" else " · $strength"
                })
            val state = when {
                count == 0 -> "보유 태그 미등록"
                ko2 -> "보유 ${count}장 · 2턴 격파 가능"
                risky -> "보유 ${count}장 · 생존 조건 주의"
                else -> "보유 ${count}장 · 원본 계산 추천"
            }
            views.setTextViewText(R.id.widgetHint, state)
            val turnImageIds = intArrayOf(
                R.id.widgetTurnImage1, R.id.widgetTurnImage2, R.id.widgetTurnImage3
            )
            val turnTextIds = intArrayOf(R.id.widgetTurn1, R.id.widgetTurn2, R.id.widgetTurn3)
            val turnRows = try { JSONArray(turnsJson) } catch (_: Exception) { JSONArray() }
            val imageTasks = mutableListOf<Pair<Int, String>>()
            if (bossImageUrl.isNotBlank()) imageTasks.add(R.id.widgetBossImage to bossImageUrl)

            for (i in 0..2) {
                val row = turnRows.optJSONObject(i)
                if (row == null) {
                    views.setTextViewText(turnTextIds[i],
                        if (count == 0) "${i + 1}턴 · 보유 태그를 등록하세요" else "${i + 1}턴 · 없음")
                    views.setImageViewResource(turnImageIds[i], 0)
                    continue
                }
                val name = row.optString("name", "미추천")
                val rank = row.optString("rank")
                val move = row.optString("move")
                val gimmick = row.optString("gimmick")
                val damage = row.optInt("damage", 0)
                if (row.optBoolean("random")) {
                    views.setImageViewResource(turnImageIds[i], 0)
                    views.setTextViewText(turnTextIds[i], "${i + 1}턴 · 없음")
                    continue
                }
                val line = buildString {
                    val foe = row.optString("foe")
                    append(if (foe.isBlank()) "${i + 1}턴  $name" else "vs $foe  $name")
                    if (rank.isNotBlank()) append(" ★$rank")
                    val strength = row.optString("eff")
                    if (strength.isNotBlank()) append(" · $strength")
                    if (row.optBoolean("reused")) append("\n※ 상성 최적 태그 재사용")
                    else if (move.isNotBlank()) append("\n" + (if (row.optBoolean("backup")) "※ 후순위 · " else "") + move)
                    if (gimmick.isNotBlank()) append(" · $gimmick")
                    val buttonOrder = row.optString("buttonOrder")
                    if (buttonOrder.isNotBlank()) append("\n버튼 순서: $buttonOrder")
                    if (damage > 0) append(" · $damage")
                }
                views.setTextViewText(turnTextIds[i], line)
                val imageUrl = row.optString("imageUrl")
                if (imageUrl.isNotBlank()) imageTasks.add(turnImageIds[i] to imageUrl)
            }

            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent(context, MainActivity::class.java)
            val openApp = PendingIntent.getActivity(
                context, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val searchIntent = Intent(context, BossPopupActivity::class.java)
            val openSearch = PendingIntent.getActivity(
                context, 1, searchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, openApp)
            views.setOnClickPendingIntent(R.id.widgetSearchIcon, openSearch)
            val openTicket = PendingIntent.getActivity(
                context, 2, Intent(context, SupportTicketActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetSupportArea, openTicket)
            val openTrainerId = PendingIntent.getActivity(
                context, 3,
                Intent(context, SupportTicketActivity::class.java)
                    .putExtra(SupportTicketActivity.EXTRA_TRAINER_ID, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetTrainerId, openTrainerId)
            val openStores = PendingIntent.getActivity(
                context, 4, Intent(context, StoreFinderActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetStores, openStores)
            manager.updateAppWidget(id, views)

            imageExecutor.execute {
                imageTasks.forEach { (viewId, url) ->
                    val bitmap = downloadBitmap(url) ?: return@forEach
                    views.setImageViewBitmap(viewId, bitmap)
                }
                if (supportImage.isNotBlank()) {
                    try {
                        val bytes = Base64.decode(supportImage, Base64.DEFAULT)
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bitmap != null) views.setImageViewBitmap(R.id.widgetSupportImage, bitmap)
                    } catch (_: Exception) { }
                }
                manager.updateAppWidget(id, views)
            }
        }
    }

    private fun downloadBitmap(address: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 7000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "TagstarAndroid/1.0")
            }
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private val imageExecutor = Executors.newSingleThreadExecutor()
    }
}
