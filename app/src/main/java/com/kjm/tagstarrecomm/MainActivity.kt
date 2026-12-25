package com.kjm.tagstarrecomm

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {
    private val bosses = listOf("큐레무", "제크로무", "그란돈", "이상해꽃", "레시라무", "단지래플", "애프룡", "케르디오", "플라이곤", "미라이돈")
    private lateinit var summary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 24, 20, 16) }
        root.addView(TextView(this).apply { text = "태그추천"; textSize = 25f; setTypeface(null, android.graphics.Typeface.BOLD) })
        root.addView(TextView(this).apply { text = "보스를 선택해 추천 카드와 공략을 확인하세요."; textSize = 14f; setPadding(0, 8, 0, 16) })
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, bosses)
        root.addView(spinner)
        summary = TextView(this).apply { textSize = 16f; setPadding(0, 18, 0, 18) }
        root.addView(summary)
        root.addView(Button(this).apply {
            text = "선택한 보스 위젯에 적용"
            setOnClickListener { updateBoss(spinner.selectedItem.toString()) }
        })
        root.addView(Button(this).apply {
            text = "원본 스타더스트 랩 열기"
            setOnClickListener {
                val view = WebView(this@MainActivity)
                view.settings.javaScriptEnabled = true
                view.webViewClient = WebViewClient()
                view.loadUrl("https://shootdoy.github.io/stardust-lab/")
                setContentView(view)
            }
        })
        setContentView(root)
        val saved = getSharedPreferences("tagstar", MODE_PRIVATE).getString("boss", "큐레무")
        spinner.setSelection(bosses.indexOf(saved).coerceAtLeast(0))
        updateBoss(spinner.selectedItem.toString())
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                updateBoss(bosses[position])
            }
        }
    }

    private fun updateBoss(boss: String) {
        val lines = if (boss == "큐레무") listOf(
            "1. 엠페르트 ★5 · 초월나선연격 · 강철 ×2",
            "2. 초염몽 ★5 · 전력무쌍격렬권 · 격투 ×2",
            "3. 메타그로스 ★6 · 다이스틸 · 강철 ×2"
        ) else listOf(
            "1. 공략 데이터 수록 준비 중",
            "2. 원본 사이트에서 추천 확인",
            "3. 보유 카드 최적화는 후속 구현 예정"
        )
        summary.text = "추천 카드\n" + lines.joinToString("\n")
        getSharedPreferences("tagstar", MODE_PRIVATE).edit()
            .putString("boss", boss).putString("cards", lines.joinToString("\n")).apply()
        val manager = AppWidgetManager.getInstance(this)
        val component = ComponentName(this, RecommendationWidgetProvider::class.java)
        RecommendationWidgetProvider().onUpdate(this, manager, manager.getAppWidgetIds(component))
    }
}
