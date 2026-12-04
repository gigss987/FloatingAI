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
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private val reqCapture = 100
    private var status: TextView? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Simpan log crash supaya bisa ditampilkan di layar utama pada pembukaan berikutnya.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                File(filesDir, "crash.txt").writeText(Log.getStackTraceString(e))
            } catch (x: Exception) {
            }
            prev?.uncaughtException(t, e)
        }

        try {
            buildUi()
        } catch (e: Exception) {
            val tv = TextView(this)
            tv.text = "Gagal memuat tampilan:\n" + Log.getStackTraceString(e)
            tv.setTextColor(Color.BLACK)
            tv.textSize = 12f
            tv.setPadding(dp(16), dp(48), dp(16), dp(16))
            setContentView(ScrollView(this).apply { addView(tv) })
        }
    }

    private fun buildUi() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F9FAFB"))
            setPadding(dp(24), dp(64), dp(24), dp(32))
        }
        // Android 15+ menggambar di bawah status bar; beri jarak sesuai inset sistem.
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(
                dp(24),
                insets.systemWindowInsetTop + dp(24),
                dp(24),
                insets.systemWindowInsetBottom + dp(24)
            )
            insets
        }

        val crash = File(filesDir, "crash.txt")
        if (crash.exists()) {
            val log = try { crash.readText().take(1500) } catch (e: Exception) { "" }
            root.addView(TextView(this).apply {
                text = "Crash terakhir:\n$log"
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = rounded(Color.parseColor("#B91C1C"))
            }, lp(bottom = 8))
            root.addView(button("Hapus log crash", "#6B7280") {
                crash.delete()
                recreate()
            }, lp(bottom = 16))
        }

        root.addView(TextView(this).apply {
            text = "FloatingAI"
            textSize = 30f
            setTextColor(Color.parseColor("#111827"))
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Asisten AI melayang + OCR layar. Ikuti 3 langkah di bawah, berurutan. (v1.1)"
            textSize = 14f
            setTextColor(Color.parseColor("#4B5563"))
            setPadding(0, dp(6), 0, dp(20))
        })

        val st = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#111827"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.parseColor("#E5E7EB"))
        }
        status = st
        root.addView(st, lp())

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

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F9FAFB"))
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        val overlay = if (Settings.canDrawOverlays(this)) "✓" else "✗"
        val a11y = if (AutoClickService.instance != null) "✓" else "✗"
        status?.text = "$overlay Izin overlay\n$a11y Layanan aksesibilitas (hanya perlu untuk tombol Jawab)"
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

    private fun lp(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply {
        topMargin = dp(top)
        bottomMargin = dp(bottom)
    }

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
