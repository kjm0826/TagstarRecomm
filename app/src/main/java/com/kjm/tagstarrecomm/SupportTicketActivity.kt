package com.kjm.tagstarrecomm

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONArray
import java.io.File

/** Shows a support ticket image as large as the screen allows, for scanning its QR code. */
class SupportTicketActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val tickets = try {
            JSONArray(File(filesDir, FILE_NAME).readText())
        } catch (_: Exception) {
            JSONArray()
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            fitsSystemWindows = true
        }
        if (tickets.length() == 0) {
            root.addView(TextView(this).apply { text = "앱을 먼저 열어 서포트 티켓 정보를 불러오세요." })
            setContentView(root)
            return
        }

        val names = (0 until tickets.length()).map {
            val ticket = tickets.getJSONObject(it)
            ticket.optString("name") + " · " + ticket.optString("move")
        }
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "서포트 티켓 이미지"
        }
        root.addView(spinner)
        root.addView(image, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long
            ) {
                val bitmap = try {
                    val bytes = Base64.decode(tickets.getJSONObject(position).optString("imageBase64"), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } catch (_: Exception) {
                    null
                }
                image.setImageBitmap(bitmap)
            }
        }
    }

    companion object {
        const val FILE_NAME = "support_tickets.json"
    }
}
