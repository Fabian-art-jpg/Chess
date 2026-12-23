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

        // Configura aquí tus URLs directas de binarios ELF arm64-v8a (o súbelos como release/asset en tu repo)
        private val ENGINE_MIRRORS: Map<String, List<String>> = mapOf(
            "sf19" to listOf(
                "https://github.com/Fabian-art-jpg/Chess/releases/latest/download/stockfish-19-arm64",
                "https://github.com/official-stockfish/Stockfish/releases/latest/download/stockfish-android-armv8"
            ),
            "sf18" to listOf(
                "https://github.com/Fabian-art-jpg/Chess/releases/latest/download/stockfish-18-arm64",
                "https://github.com/official-stockfish/Stockfish/releases/latest/download/stockfish-android-armv8"
            ),
            "sf_lite" to listOf(
                "https://github.com/Fabian-art-jpg/Chess/releases/latest/download/stockfish-lite-arm64",
                "https://github.com/official-stockfish/Stockfish/releases/latest/download/stockfish-android-armv8"
            )
        )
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
            dpToPx(720),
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
            y = dpToPx(24)
        }

        val webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            clipToOutline = true
            background = createNeonDrawable(dpToPx(24), "#090F1E", "#00F5D4")
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = if (minimized) view.width / 2f else dpToPx(24).toFloat()
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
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
                params.height = dpToPx(720)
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

    private fun engineFile(key: String): File {
        val safeKey = when (key) {
            "sf19", "sf18", "sf_lite" -> key
            else -> "sf19"
        }
        return File(File(filesDir, "engine"), "stockfish_$safeKey")
    }

    private fun isValidElfBinary(file: File): Boolean {
        if (!file.exists() || file.length() < 65536) return false
        return try {
            file.inputStream().use { ins ->
                val magic = ByteArray(4)
                val n = ins.read(magic)
                n == 4 &&
                    magic[0] == 0x7F.toByte() &&
                    magic[1] == 'E'.code.toByte() &&
                    magic[2] == 'L'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
            }
        } catch (_: Exception) {
            false
        }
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
        fun hasStockfish(engineKey: String): Boolean {
            return isValidElfBinary(engineFile(engineKey))
        }

        @JavascriptInterface
        fun getEnginesStatusJson(): String {
            val keys = listOf("sf19", "sf18", "sf_lite")
            val entries = keys.map { k ->
                val f = engineFile(k)
                val ok = isValidElfBinary(f)
                "\"$k\":{\"installed\":$ok,\"size\":${if (f.exists()) f.length() else 0L}}"
            }
            return "{${entries.joinToString(",")}}"
        }

        @JavascriptInterface
        fun saveConfig(json: String) {
            prefs.edit().putString("overlay_config", json).apply()
        }

        @JavascriptInterface
        fun loadConfig(): String = prefs.getString("overlay_config", "{}") ?: "{}"

        @JavascriptInterface
        fun downloadStockfish(engineKey: String) {
            val key = if (engineKey in ENGINE_MIRRORS) engineKey else "sf19"
            val mirrors = ENGINE_MIRRORS[key].orEmpty()

            Thread {
                val dir = File(filesDir, "engine").apply { mkdirs() }
                val target = engineFile(key)
                val temp = File(dir, "${target.name}.part")
                var lastError = "Sin espejos disponibles"

                for (urlStr in mirrors) {
                    try {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 45000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "CoachLiveOverlay/1.0")
                        }
                        val code = conn.responseCode
                        if (code !in 200..299) {
                            lastError = "HTTP $code en $urlStr"
                            conn.disconnect()
                            continue
                        }

                        val contentLen = conn.contentLengthLong.coerceAtLeast(1L)
                        var total = 0L
                        conn.inputStream.use { input ->
                            FileOutputStream(temp).use { out ->
                                val buf = ByteArray(16384)
                                while (true) {
                                    val read = input.read(buf)
                                    if (read == -1) break
                                    out.write(buf, 0, read)
                                    total += read
                                    val pct = ((total * 100) / contentLen).toInt().coerceIn(0, 99)
                                    mainHandler.post {
                                        overlayView?.evaluateJavascript(
                                            "window.onEngineDownloadProgress?.('$key', $pct, 'Descargando $key... $pct%');",
                                            null
                                        )
                                    }
                                }
                            }
                        }

                        if (!isValidElfBinary(temp)) {
                            lastError = "El archivo descargado no es un binario ELF válido (posible HTML/404)"
                            temp.delete()
                            continue
                        }

                        if (target.exists()) target.delete()
                        temp.renameTo(target)
                        target.setExecutable(true, false)

                        mainHandler.post {
                            overlayView?.evaluateJavascript(
                                "window.onEngineDownloadDone?.('$key', true, '$key instalado (${target.length() / 1024} KB)');",
                                null
                            )
                        }
                        return@Thread
                    } catch (e: Exception) {
                        lastError = e.message ?: "Error de red"
                        temp.delete()
                    }
                }

                val cleanErr = lastError.replace("'", "").replace("\n", " ")
                mainHandler.post {
                    overlayView?.evaluateJavascript(
                        "window.onEngineDownloadDone?.('$key', false, 'Fallo $key: $cleanErr');",
                        null
                    )
                }
            }.start()
        }

        @JavascriptInterface
        fun requestEngineEval(engineKey: String, studentSide: String, movesUci: String) {
            val key = if (engineKey in ENGINE_MIRRORS) engineKey else "sf19"
            val bin = engineFile(key)
            if (!isValidElfBinary(bin)) {
                mainHandler.post {
                    overlayView?.evaluateJavascript(
                        "window.onEngineMissing?.('$key', 'Falta el binario ELF de $key. Descárgalo en Configuración (⚙).');",
                        null
                    )
                }
                return
            }

            Thread {
                try {
                    val posCmd = if (movesUci.isBlank()) "position startpos" else "position startpos moves $movesUci"
                    val proc = ProcessBuilder(bin.absolutePath)
                        .redirectErrorStream(true)
                        .start()

                    proc.outputStream.bufferedWriter().use { w ->
                        w.write("uci\nisready\n$posCmd\ngo depth 12\nquit\n")
                        w.flush()
                    }

                    val lines = proc.inputStream.bufferedReader().readLines()
                    val bestMove = lines.lastOrNull { it.startsWith("bestmove ") }
                        ?.removePrefix("bestmove ")?.split(" ")?.firstOrNull() ?: ""

                    val infoLine = lines.lastOrNull { it.contains(" score cp ") || it.contains(" score mate ") }
                    var cpValue: Int? = null
                    var mateValue: Int? = null

                    if (infoLine != null) {
                        if (infoLine.contains(" score mate ")) {
                            mateValue = infoLine.substringAfter(" score mate ").split(" ").firstOrNull()?.toIntOrNull()
                        } else if (infoLine.contains(" score cp ")) {
                            cpValue = infoLine.substringAfter(" score cp ").split(" ").firstOrNull()?.toIntOrNull()
                        }
                    }

                    val evalText = when {
                        mateValue != null -> "Mate en $mateValue ($key)"
                        cpValue != null -> {
                            val pawns = cpValue / 100.0
                            val sign = if (pawns >= 0) "+" else ""
                            "Eval: $sign${"%.2f".format(pawns)} ($key)"
                        }
                        else -> "Eval lista ($key)"
                    }

                    val cpSafe = cpValue ?: 0
                    val mateSafe = mateValue ?: 9999
                    val safeText = evalText.replace("'", "")

                    mainHandler.post {
                        overlayView?.evaluateJavascript(
                            "window.receiveEngineEval?.('$key', '$studentSide', '$bestMove', $cpSafe, $mateSafe, '$safeText');",
                            null
                        )
                    }
                } catch (e: Exception) {
                    val msg = (e.message ?: "Error al ejecutar binario").replace("'", "")
                    mainHandler.post {
                        overlayView?.evaluateJavascript(
                            "window.onEngineMissing?.('$key', '$msg');",
                            null
                        )
                    }
                }
            }.start()
        }
    }
}
