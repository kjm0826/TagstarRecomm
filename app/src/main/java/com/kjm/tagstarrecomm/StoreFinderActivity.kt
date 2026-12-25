package com.kjm.tagstarrecomm

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Popup showing the official store list, with the phone's location shared with that site only. */
class StoreFinderActivity : Activity() {
    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setGeolocationEnabled(true)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                // Phone, map app and other non-web links are handed to Android.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.scheme == "https" || request.url.scheme == "http") return false
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, request.url))
                    } catch (_: Exception) {
                    }
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String, callback: GeolocationPermissions.Callback
                ) {
                    val host = Uri.parse(origin).host.orEmpty()
                    val official = host == HOST || host.endsWith(".$HOST")
                    callback.invoke(origin, official && hasLocationPermission(), false)
                }
            }
        }

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF24185A"))
                cornerRadius = dp(18).toFloat()
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(TextView(this@StoreFinderActivity).apply {
                text = "태그스타 설치 매장"
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(dp(8), dp(4), dp(8), dp(8))
            })
            addView(webView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(Button(this@StoreFinderActivity).apply {
                text = "닫기"
                setOnClickListener { finish() }
            })
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            fitsSystemWindows = true
            setBackgroundColor(Color.parseColor("#B3000000"))
            addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
            ).apply { setMargins(dp(12), dp(24), dp(12), dp(24)) })
        })

        if (hasLocationPermission()) {
            webView.loadUrl(URL)
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1
            )
        }
    }

    // The list still works without location, through the search box on the page.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        webView.loadUrl(URL)
    }

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val HOST = "pokemontagstar.co.kr"
        const val URL = "https://$HOST/kr/sub/place.php"
    }
}
