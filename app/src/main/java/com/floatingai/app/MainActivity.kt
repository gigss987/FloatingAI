package com.floatingai.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val reqCapture = 100
    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(64), dp(24), dp(32))
        }

        root.addView(TextView(this).apply {
            text = "FloatingAI"
            textSize = 30f
            setTextColor(Color.parseColor("#111827"))
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Asisten AI melayang + OCR layar. Ikuti 3 langkah di bawah, berurutan."
            textSize = 14f
            setTextColor(Color.parseColor("#4B5563"))
            setPadding(0, dp(6), 0, dp(20))
        })

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#111827"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.parseColor("#E5E7EB"))
        }
        root.addView(status, lp())

        root.addView(button("1. Izinkan tampil di atas aplikasi lain", "#2563EB") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }, lp(top = 16))

        root.addView(button("2. Aktifkan Layanan Aksesibilitas (untuk auto klik)", "#2563EB") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "Cari 'FloatingAI' lalu aktifkan. Jika tombolnya abu-abu: Info Aplikasi > ⋮ > Izinkan setelan terbatas.",
                Toast.LENGTH_LONG
            ).show()
        }, lp(top = 10))

        root.addView(button("3. Mulai FloatingAI", "#059669") { startFlow() }, lp(top = 10))

        root.addView(button("Hentikan FloatingAI", "#B91C1C") {
            stopService(Intent(this, FloatingService::class.java))
            Toast.makeText(this, "FloatingAI dihentikan", Toast.LENGTH_SHORT).show()
        }, lp(top = 24))

        root.addView(TextView(this).apply {
            text = "Backend Flask harus sudah jalan di Termux (http://127.0.0.1:5000).\n" +
                "Tahan lama bubble \"AI\" di layar untuk menutup FloatingAI."
            textSize = 12f
            setTextColor(Color.parseColor("#6B7280"))
            setPadding(0, dp(20), 0, 0)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val overlay = if (Settings.canDrawOverlays(this)) "✓" else "✗"
        val a11y = if (AutoClickService.instance != null) "✓" else "✗"
        status.text = "$overlay Izin overlay\n$a11y Layanan aksesibilitas (hanya perlu untuk tombol Jawab)"
    }

    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Lakukan langkah 1 dulu (izin overlay).", Toast.LENGTH_LONG).show()
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), reqCapture)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqCapture) return
        if (resultCode == RESULT_OK && data != null) {
            val i = Intent(this, FloatingService::class.java)
                .putExtra(FloatingService.EXTRA_CODE, resultCode)
                .putExtra(FloatingService.EXTRA_DATA, data)
            startForegroundService(i)
            Toast.makeText(this, "FloatingAI aktif. Cari bubble \"AI\" di layar.", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Izin tangkap layar ditolak.", Toast.LENGTH_LONG).show()
        }
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun button(label: String, color: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 15f
        tv.setTextColor(Color.WHITE)
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(14), dp(14), dp(14), dp(14))
        tv.background = rounded(Color.parseColor(color))
        tv.setOnClickListener { onClick() }
        return tv
    }
}
