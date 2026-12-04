package com.floatingai.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

class FloatingService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val USER = 0
        private const val AI = 1
        private const val ERROR = 2
        private const val INFO = 3
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var capW = 0
    private var capH = 0
    private var stopping = false

    private var uiBuilt = false
    private lateinit var bubble: TextView
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var panelBg: GradientDrawable
    private lateinit var messages: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var loading: ProgressBar

    private var panelOpen = false
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (uiBuilt) return START_NOT_STICKY

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            setupProjection(code, data)
            buildUi()
            uiBuilt = true
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal memulai FloatingAI: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopping = true
        main.removeCallbacksAndMessages(null)
        if (uiBuilt) {
            try { wm.removeView(bubble) } catch (e: Exception) { }
            try { wm.removeView(panel) } catch (e: Exception) { }
        }
        try { display?.release() } catch (e: Exception) { }
        try { reader?.close() } catch (e: Exception) { }
        try { projection?.stop() } catch (e: Exception) { }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- foreground

    private fun startAsForeground() {
        val channelId = "floatingai"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "FloatingAI", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, channelId)
            .setContentTitle("FloatingAI aktif")
            .setContentText("Floating window berjalan. Tahan bubble AI untuk menutup.")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    // ---------------------------------------------------------------- screen capture

    private fun screenSize(): Triple<Int, Int, Int> {
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    private fun setupProjection(code: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(code, data)
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                main.post { if (!stopping) stopSelf() }
            }
        }, main)

        val (w, h, dpi) = screenSize()
        capW = w
        capH = h
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = p.createVirtualDisplay(
            "FloatingAI", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, null
        )
    }

    /** Jika layar berputar, ubah ukuran display virtual (tanpa membuat yang baru). */
    private fun ensureCaptureSize() {
        val (w, h, dpi) = screenSize()
        if (w == capW && h == capH) return
        val old = reader
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        display?.resize(w, h, dpi)
        display?.surface = r.surface
        reader = r
        capW = w
        capH = h
        old?.close()
    }

    private fun grabBitmap(): Bitmap? {
        val image = reader?.acquireLatestImage() ?: return null
        try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * image.width
            val full = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888
            )
            full.copyPixelsFromBuffer(plane.buffer)
            return Bitmap.createBitmap(full, 0, 0, image.width, image.height)
        } finally {
            image.close()
        }
    }

    /** Sembunyikan overlay, ambil screenshot, lalu tampilkan overlay lagi. */
    private fun capture(onBitmap: (Bitmap?) -> Unit) {
        try { ensureCaptureSize() } catch (e: Exception) { }
        setOverlayVisible(false)
        var tries = 0
        val job = object : Runnable {
            override fun run() {
                val bmp = try { grabBitmap() } catch (e: Exception) { null }
                tries++
                if (bmp == null && tries < 5) {
                    main.postDelayed(this, 300)
                    return
                }
                setOverlayVisible(true)
                onBitmap(bmp)
            }
        }
        main.postDelayed(job, 450)
    }

    private fun setOverlayVisible(v: Boolean) {
        bubble.visibility = if (v) View.VISIBLE else View.GONE
        panel.visibility = if (v && panelOpen) View.VISIBLE else View.GONE
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun roundBg(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun button(label: String, color: Int, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.setTextColor(Color.WHITE)
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER
        tv.setTypeface(tv.typeface, Typeface.BOLD)
        tv.setPadding(dp(12), dp(10), dp(12), dp(10))
        tv.background = roundBg(color, dp(12))
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun overlayParams(w: Int, h: Int, focusable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        return lp
    }

    private fun applyOpacity(o: Float) {
        panelBg.alpha = (o * 255).toInt()
    }

    private fun buildUi() {
        val (sw, sh, _) = screenSize()

        // ---- bubble
        bubble = TextView(this)
        bubble.text = "AI"
        bubble.setTextColor(Color.WHITE)
        bubble.textSize = 16f
        bubble.setTypeface(bubble.typeface, Typeface.BOLD)
        bubble.gravity = Gravity.CENTER
        val oval = GradientDrawable()
        oval.shape = GradientDrawable.OVAL
        oval.setColor(0xFF2563EB.toInt())
        bubble.background = oval
        bubbleLp = overlayParams(dp(56), dp(56), false)
        bubbleLp.x = dp(12)
        bubbleLp.y = dp(160)
        attachDrag(bubble, bubble, bubbleLp, { togglePanel() }, { stopSelf() })
        wm.addView(bubble, bubbleLp)

        // ---- panel
        val pw = min(sw - dp(24), dp(400))
        val ph = min((sh * 0.62f).toInt(), dp(560))
        panelLp = overlayParams(pw, ph, true)
        panelLp.x = (sw - pw) / 2
        panelLp.y = dp(90)

        panelBg = GradientDrawable()
        panelBg.setColor(0xFF111827.toInt())
        panelBg.cornerRadius = dp(20).toFloat()

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = panelBg
        panel.setPadding(dp(12), dp(10), dp(12), dp(12))

        // header (juga jadi pegangan untuk menggeser panel)
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = "FloatingAI"
        title.setTextColor(Color.WHITE)
        title.textSize = 17f
        title.setTypeface(title.typeface, Typeface.BOLD)
        header.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        val close = TextView(this)
        close.text = "✕"
        close.setTextColor(Color.WHITE)
        close.textSize = 18f
        close.setPadding(dp(12), dp(4), dp(4), dp(4))
        close.setOnClickListener { togglePanel() }
        header.addView(close)
        panel.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))
        attachDrag(header, panel, panelLp, null, null)

        // tombol aksi
        val actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        val lpA = LinearLayout.LayoutParams(0, WRAP, 1f)
        lpA.setMargins(0, dp(8), dp(6), 0)
        actions.addView(button("📷 Scan", 0xFF2563EB.toInt()) { runScan() }, lpA)
        val lpB = LinearLayout.LayoutParams(0, WRAP, 1f)
        lpB.setMargins(dp(6), dp(8), 0, 0)
        actions.addView(button("✓ Jawab", 0xFF059669.toInt()) { runAutoAnswer() }, lpB)
        panel.addView(actions, LinearLayout.LayoutParams(MATCH, WRAP))

        // transparansi
        val opRow = LinearLayout(this)
        opRow.orientation = LinearLayout.HORIZONTAL
        opRow.gravity = Gravity.CENTER_VERTICAL
        val opLabel = TextView(this)
        opLabel.text = "Transparansi"
        opLabel.setTextColor(0xFF9CA3AF.toInt())
        opLabel.textSize = 12f
        opRow.addView(opLabel)
        val seek = SeekBar(this)
        seek.max = 80
        seek.progress = 65
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                applyOpacity((20 + p) / 100f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        opRow.addView(seek, LinearLayout.LayoutParams(0, WRAP, 1f))
        val opLp = LinearLayout.LayoutParams(MATCH, WRAP)
        opLp.topMargin = dp(6)
        panel.addView(opRow, opLp)
        applyOpacity(0.85f)

        // daftar pesan
        messages = LinearLayout(this)
        messages.orientation = LinearLayout.VERTICAL
        scroll = ScrollView(this)
        scroll.addView(messages)
        val scrollLp = LinearLayout.LayoutParams(MATCH, 0, 1f)
        scrollLp.topMargin = dp(8)
        panel.addView(scroll, scrollLp)

        // indikator loading
        loading = ProgressBar(this)
        loading.isIndeterminate = true
        loading.visibility = View.GONE
        val loadLp = LinearLayout.LayoutParams(dp(28), dp(28))
        loadLp.gravity = Gravity.CENTER_HORIZONTAL
        loadLp.topMargin = dp(4)
        panel.addView(loading, loadLp)

        // input + kirim
        input = EditText(this)
        input.hint = "Tanya sesuatu..."
        input.setHintTextColor(0xFF6B7280.toInt())
        input.setTextColor(Color.WHITE)
        input.textSize = 14f
        input.maxLines = 3
        input.background = roundBg(0xFF1F2937.toInt(), dp(12))
        input.setPadding(dp(10), dp(8), dp(10), dp(8))
        val sendBtn = button("Kirim", 0xFF2563EB.toInt()) { sendChat() }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        val sendLp = LinearLayout.LayoutParams(WRAP, WRAP)
        sendLp.leftMargin = dp(8)
        row.addView(sendBtn, sendLp)
        val rowLp = LinearLayout.LayoutParams(MATCH, WRAP)
        rowLp.topMargin = dp(8)
        panel.addView(row, rowLp)

        panel.visibility = View.GONE
        wm.addView(panel, panelLp)

        addMessage(
            "Halo! 📷 Scan = baca layar lalu analisis (pilihan ganda / esai). " +
                "✓ Jawab = pilih jawaban lalu ketuk otomatis. Atau ketik pertanyaan di bawah.",
            INFO
        )
    }

    private fun attachDrag(
        handle: View,
        window: View,
        lp: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
        onLong: (() -> Unit)?
    ) {
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        var longFired = false
        val longRun = Runnable {
            if (!moved) {
                longFired = true
                onLong?.invoke()
            }
        }
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    downX = e.rawX
                    downY = e.rawY
                    moved = false
                    longFired = false
                    if (onLong != null) main.postDelayed(longRun, 800)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                        main.removeCallbacks(longRun)
                    }
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        wm.updateViewLayout(window, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longRun)
                    if (!moved && !longFired && e.action == MotionEvent.ACTION_UP) onTap?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    private fun togglePanel() {
        panelOpen = !panelOpen
        panel.visibility = if (panelOpen) View.VISIBLE else View.GONE
    }

    private fun addMessage(text: String, kind: Int) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 14f
        tv.setTextColor(Color.WHITE)
        val color = when (kind) {
            USER -> 0xFF2563EB.toInt()
            ERROR -> 0xFFB91C1C.toInt()
            INFO -> 0xFF374151.toInt()
            else -> 0xFF1F2937.toInt()
        }
        tv.background = roundBg(color, dp(12))
        tv.setPadding(dp(10), dp(8), dp(10), dp(8))
        val lp = LinearLayout.LayoutParams(WRAP, WRAP)
        lp.topMargin = dp(6)
        lp.gravity = if (kind == USER) Gravity.END else Gravity.START
        messages.addView(tv, lp)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setBusy(b: Boolean) {
        busy = b
        loading.visibility = if (b) View.VISIBLE else View.GONE
    }

    private fun fail(msg: String) {
        setBusy(false)
        addMessage("⚠ $msg", ERROR)
    }

    // ---------------------------------------------------------------- aksi

    private fun sendChat() {
        val t = input.text.toString().trim()
        if (t.isEmpty() || busy) return
        input.setText("")
        addMessage(t, USER)
        askAi(t, "chat")
    }

    private fun askAi(text: String, mode: String) {
        setBusy(true)
        AiClient.ask(text, mode) { r ->
            main.post {
                val reply = r.getOrNull()
                if (reply != null) {
                    setBusy(false)
                    addMessage(reply, AI)
                } else {
                    fail(r.exceptionOrNull()?.message ?: "Error tidak diketahui")
                }
            }
        }
    }

    /** Scan layar -> OCR -> AI menganalisis (pilihan ganda atau esai). */
    private fun runScan() {
        if (busy) return
        setBusy(true)
        addMessage("Memindai layar…", INFO)
        capture { bmp ->
            if (bmp == null) {
                fail("Gagal menangkap layar. Coba lagi.")
            } else {
                OcrHelper.recognize(bmp) { res ->
                    main.post {
                        val lines = res.getOrNull()
                        if (lines == null) {
                            fail("OCR gagal: ${res.exceptionOrNull()?.message}")
                        } else if (lines.isEmpty()) {
                            fail("Tidak ada teks terbaca di layar.")
                        } else {
                            val text = lines.joinToString("\n") { it.text }
                            val shown = text.take(500) + (if (text.length > 500) "…" else "")
                            addMessage("Teks terbaca:\n$shown", INFO)
                            askAi(text, "analyze")
                        }
                    }
                }
            }
        }
    }

    /** Scan layar -> OCR -> AI memilih opsi -> ketuk opsi itu lewat Aksesibilitas. */
    private fun runAutoAnswer() {
        if (busy) return
        if (AutoClickService.instance == null) {
            addMessage(
                "⚠ Layanan Aksesibilitas belum aktif. Buka app FloatingAI > langkah 2.",
                ERROR
            )
            return
        }
        setBusy(true)
        addMessage("Membaca soal di layar…", INFO)
        capture { bmp ->
            if (bmp == null) {
                fail("Gagal menangkap layar. Coba lagi.")
            } else {
                OcrHelper.recognize(bmp) { res ->
                    main.post {
                        val lines = res.getOrNull()
                        if (lines == null) {
                            fail("OCR gagal: ${res.exceptionOrNull()?.message}")
                        } else if (lines.isEmpty()) {
                            fail("Tidak ada teks terbaca di layar.")
                        } else {
                            val text = lines.joinToString("\n") { it.text }
                            AiClient.ask(text, "mcq") { r ->
                                main.post {
                                    val reply = r.getOrNull()
                                    if (reply == null) {
                                        fail(r.exceptionOrNull()?.message ?: "Error tidak diketahui")
                                    } else {
                                        handleAnswer(reply, lines)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleAnswer(reply: String, lines: List<OcrLine>) {
        val j = try { JSONObject(reply) } catch (e: Exception) { null }
        if (j == null) {
            fail("Balasan AI bukan JSON valid:\n" + reply.take(200))
            return
        }
        val letter = j.optString("answer").trim().take(1).uppercase()
        val ansText = j.optString("answer_text").trim()
        val reason = j.optString("reason").trim()
        if (letter.isEmpty() || !letter[0].isLetter()) {
            fail("AI tidak menemukan soal pilihan ganda di layar.")
            return
        }
        val msg = "AI memilih: $letter" +
            (if (ansText.isNotEmpty()) " — $ansText" else "") +
            (if (reason.isNotEmpty()) "\n$reason" else "")
        addMessage(msg, AI)

        val target = OcrHelper.findOption(lines, letter, ansText)
        if (target == null) {
            fail("Opsi $letter tidak ditemukan di layar, jadi tidak diketuk.")
            return
        }
        val svc = AutoClickService.instance
        if (svc == null) {
            fail("Layanan Aksesibilitas terputus.")
            return
        }
        // Sembunyikan overlay supaya ketukan tidak jatuh ke panel kita sendiri.
        setOverlayVisible(false)
        main.postDelayed({
            svc.tap(target.rect.exactCenterX(), target.rect.exactCenterY()) { ok ->
                setOverlayVisible(true)
                setBusy(false)
                if (ok) addMessage("✓ Mengetuk opsi $letter.", INFO)
                else addMessage("⚠ Ketukan gagal atau dibatalkan.", ERROR)
            }
        }, 250)
    }
}
