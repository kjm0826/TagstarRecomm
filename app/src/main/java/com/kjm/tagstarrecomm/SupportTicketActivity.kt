package com.kjm.tagstarrecomm

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.io.File

/** Popup over the home screen showing a saved ticket or trainer ID QR code. */
class SupportTicketActivity : Activity() {
    private lateinit var title: TextView
    private lateinit var image: ImageView
    private lateinit var hint: TextView
    private lateinit var openApp: Button
    private var names = listOf<String>()
    private var labels = listOf<String>()
    private var selected = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        loadEntries()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#FF24185A"), 22).apply {
                setStroke(dp(1), Color.parseColor("#FF5B44C0"))
            }
            setPadding(dp(18), dp(14), dp(18), dp(16))
            isClickable = true
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        title = text(18f, Color.WHITE).apply { setTypeface(null, Typeface.BOLD) }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(text(22f, Color.parseColor("#FFBCA9FF")).apply {
            text = "✕"
            setPadding(dp(12), dp(4), dp(4), dp(4))
            contentDescription = "닫기"
            setOnClickListener { finish() }
        })
        card.addView(header)

        val width = minOf(resources.displayMetrics.widthPixels - dp(48), dp(340))
        image = ImageView(this).apply {
            background = rounded(Color.WHITE, 16)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "QR 코드"
        }
        val side = minOf(width - dp(36), resources.displayMetrics.heightPixels * 2 / 5)
        card.addView(image, LinearLayout.LayoutParams(side, side).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(12)
        })
        hint = text(13f, Color.parseColor("#FFBCA9FF")).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        card.addView(hint)
        openApp = Button(this).apply {
            text = "원본 화면 열기"
            setOnClickListener {
                startActivity(Intent(this@SupportTicketActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
        }
        card.addView(openApp)
        card.addView(Button(this).apply {
            text = "사진에서 QR 등록"
            setOnClickListener {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),
                    PICK_IMAGE
                )
            }
        })
        card.addView(Button(this).apply {
            text = "다른 QR 선택"
            setOnClickListener {
                AlertDialog.Builder(this@SupportTicketActivity, android.R.style.Theme_Material_Dialog_Alert)
                    .setItems(labels.toTypedArray()) { _, which -> show(which) }
                    .show()
            }
        })

        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#B3000000"))
            setOnClickListener { finish() }
            addView(card, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT))
        })
        show(initialIndex())
    }

    // Saves the chosen screenshot as the QR of the entry currently shown.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK) return
        try {
            val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: throw IllegalStateException()
            qrFile(this, names[selected]).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            show(selected)
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, "사진을 불러오지 못했습니다.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    // Index 0 is the trainer ID; tickets follow in recommendation order.
    private fun initialIndex() =
        if (intent.getBooleanExtra(EXTRA_TRAINER_ID, false) || names.size == 1) 0 else 1

    private fun loadEntries() {
        val tickets = try {
            JSONArray(File(filesDir, FILE_NAME).readText())
        } catch (_: Exception) {
            JSONArray()
        }
        val items = (0 until tickets.length()).map { tickets.getJSONObject(it) }
        names = listOf(TRAINER_ID) + items.map { it.optString("name") }
        labels = listOf(TRAINER_ID) + items.map { it.optString("name") + " · " + it.optString("move") }
    }

    private fun show(index: Int) {
        selected = index
        title.text = labels[selected]
        val saved = qrFile(this, names[selected])
        val bitmap = if (saved.exists()) BitmapFactory.decodeFile(saved.path) else null
        image.setImageBitmap(bitmap)
        hint.text = if (bitmap != null) "배틀 시작 전에 기기로 스캔하세요"
            else "저장된 QR이 없습니다. QR 화면을 캡처해 QR 부분만 자른 뒤 사진에서 등록하세요."
        openApp.visibility = if (bitmap != null) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
    }

    companion object {
        const val FILE_NAME = "support_tickets.json"
        const val TRAINER_ID = "트레이너 ID"
        const val EXTRA_TRAINER_ID = "trainer_id"
        private const val PICK_IMAGE = 1

        fun qrFile(context: Context, name: String) =
            File(context.filesDir, "qrcode_" + name.replace(File.separator, "_") + ".png")
    }
}
