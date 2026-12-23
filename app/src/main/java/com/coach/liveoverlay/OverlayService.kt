package com.coach.liveoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: WebView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var minimized: Boolean = false
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        private const val CHANNEL_ID = "coach_live_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        // Reemplaza por tu URL directa de release (arm64-v8a / pie) si tienes un mirror propio
        private const val STOCKFISH_URL =
            "https://github.com/official-stockfish/Stockfish/releases/latest/download/stockfish-android-armv8"
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForegroundServiceNotification()
        createOverlayWindow()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createOverlayWindow() {
        if (overlayView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dpToPx(700),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dpToPx(28)
        }

        val webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            clipToOutline = true
            background = createNeonDrawable(dpToPx(24), "#090F1E", "#00F5D4")
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = if (minimized) view.width / 2f else dpToPx(24).toFloat()
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }
            addJavascriptInterface(CoachBridge(), "CoachBridge")
            loadUrl("file:///android_asset/analizador.html")
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false

        webView.setOnTouchListener { _, event ->
            if (!minimized) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) dragging = true
                    if (dragging) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        safeUpdate(params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) setMinimizedState(false)
                    true
                }
                else -> false
            }
        }

        layoutParams = params
        overlayView = webView
        windowManager.addView(webView, params)
    }

    private fun createNeonDrawable(radiusPx: Int, fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dpToPx(2), Color.parseColor(strokeHex))
        }
    }

    fun setFocusableMode(focusable: Boolean) {
        mainHandler.post {
            val params = layoutParams ?: return@post
            val base = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            params.flags = if (focusable) base else (base or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            safeUpdate(params)
        }
    }

    fun setMinimizedState(value: Boolean) {
        minimized = value
        mainHandler.post {
            val params = layoutParams ?: return@post
            val view = overlayView ?: return@post
            if (minimized) {
                val size = dpToPx(72)
                params.width = size
                params.height = size
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#091326"))
                    setStroke(dpToPx(2), Color.parseColor("#00F5D4"))
                }
            } else {
                params.width = WindowManager.LayoutParams.MATCH_PARENT
                params.height = dpToPx(700)
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                view.background = createNeonDrawable(dpToPx(24), "#090F1E", "#00F5D4")
            }
            view.invalidateOutline()
            safeUpdate(params)
            val flag = if (minimized) "true" else "false"
            view.evaluateJavascript("window.setOverlayMinimized?.($flag);", null)
        }
    }

    private fun safeUpdate(params: WindowManager.LayoutParams) {
        val view = overlayView ?: return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun findEngineBinary(): File? {
        val dir = File(filesDir, "engine")
        if (!dir.exists()) return null
        return dir.listFiles()?.firstOrNull { it.isFile && it.length() > 1024 }
    }

    private fun startForegroundServiceNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Coach Live Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Coach Live Overlay activo")
            .setContentText("Analizador flotante listo")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notif)
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        overlayView?.let {
            try { windowManager.removeView(it) } catch (_: IllegalArgumentException) {}
            it.destroy()
        }
        overlayView = null
        layoutParams = null
        super.onDestroy()
    }

    inner class CoachBridge {
        private val prefs = getSharedPreferences("coach_overlay_prefs", Context.MODE_PRIVATE)

        @JavascriptInterface
        fun setMinimized(value: Boolean) = setMinimizedState(value)

        @JavascriptInterface
        fun setInputFocus(focusable: Boolean) = setFocusableMode(focusable)

        @JavascriptInterface
        fun closeOverlay() {
            mainHandler.post { stopSelf() }
        }

        @JavascriptInterface
        fun hasStockfish(): Boolean = findEngineBinary() != null

        @JavascriptInterface
        fun saveConfig(json: String) {
            prefs.edit().putString("overlay_config", json).apply()
        }

        @JavascriptInterface
        fun loadConfig(): String = prefs.getString("overlay_config", "{}") ?: "{}"

        @JavascriptInterface
        fun downloadStockfish() {
            Thread {
                try {
                    val dir = File(filesDir, "engine").apply { mkdirs() }
                    val target = File(dir, "stockfish")
                    val conn = (URL(STOCKFISH_URL).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                    }
                    conn.inputStream.use { input ->
                        FileOutputStream(target).use { output ->
                            val buf = ByteArray(8192)
                            var total = 0L
                            val contentLen = conn.contentLengthLong.coerceAtLeast(1L)
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                                total += read
                                val pct = ((total * 100) / contentLen).toInt().coerceIn(0, 99)
                                mainHandler.post {
                                    overlayView?.evaluateJavascript(
                                        "window.onEngineDownloadProgress?.($pct, 'Descargando Stockfish...$pct%');",
                                        null
                                    )
                                }
                            }
                        }
                    }
                    target.setExecutable(true, false)
                    mainHandler.post {
                        overlayView?.evaluateJavascript(
                            "window.onEngineDownloadDone?.(true, 'Stockfish listo en files/engine');",
                            null
                        )
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        val msg = (e.message ?: "Error de red").replace("'", "")
                        overlayView?.evaluateJavascript(
                            "window.onEngineDownloadDone?.(false, 'No se pudo descargar: $msg');",
                            null
                        )
                    }
                }
            }.start()
        }

        @JavascriptInterface
        fun requestEngineEval(engineMode: String, studentSide: String, fenOrMoves: String) {
            val bin = findEngineBinary()
            if (bin == null) {
                mainHandler.post {
                    overlayView?.evaluateJavascript(
                        "window.onEngineMissing?.('Stockfish no está instalado. Descárgalo para evaluar.');",
                        null
                    )
                }
                return
            }
            Thread {
                try {
                    val proc = ProcessBuilder(bin.absolutePath)
                        .redirectErrorStream(true)
                        .start()
                    proc.outputStream.bufferedWriter().use { w ->
                        w.write("uci\nisready\nposition startpos moves $fenOrMoves\ngo depth 10\nquit\n")
                        w.flush()
                    }
                    val lines = proc.inputStream.bufferedReader().readLines()
                    val bestMove = lines.lastOrNull { it.startsWith("bestmove ") }
                        ?.removePrefix("bestmove ")?.split(" ")?.firstOrNull() ?: ""
                    val cpLine = lines.lastOrNull { it.contains(" score cp ") || it.contains(" score mate ") }
                    val evalText = when {
                        cpLine == null -> "Motor listo"
                        cpLine.contains(" score mate ") -> {
                            val m = cpLine.substringAfter(" score mate ").split(" ").firstOrNull() ?: "0"
                            "Mate en $m"
                        }
                        else -> {
                            val cp = cpLine.substringAfter(" score cp ").split(" ").firstOrNull()?.toIntOrNull() ?: 0
                            val pawns = cp / 100.0
                            "Eval: ${if (pawns >= 0) "+" else ""}${"%.1f".format(pawns)} ($engineMode · $studentSide)"
                        }
                    }
                    mainHandler.post {
                        overlayView?.evaluateJavascript(
                            "window.receiveEngineEval?.('$bestMove', '✓', '$evalText');",
                            null
                        )
                    }
                } catch (_: Exception) {
                    mainHandler.post {
                        overlayView?.evaluateJavascript(
                            "window.onEngineMissing?.('Binario incompatible o sin permisos de ejecución.');",
                            null
                        )
                    }
                }
            }.start()
        }
    }
}
