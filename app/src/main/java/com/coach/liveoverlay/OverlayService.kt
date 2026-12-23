package com.coach.liveoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import java.io.File
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: WebView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var minimized: Boolean = false
    private var pgn: String = ""
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        private const val CHANNEL_ID = "coach_live_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_TOGGLE_MINIMIZE = "com.coach.liveoverlay.ACTION_TOGGLE_MINIMIZE"
        const val ACTION_STOP = "com.coach.liveoverlay.ACTION_STOP"
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForegroundServiceNotification()
        createOverlayWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_MINIMIZE -> setMinimizedState(!minimized)
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createOverlayWindow() {
        if (overlayView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dpToPx(560),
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
            y = dpToPx(48)
        }

        val webView = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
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
                    if (abs(dx) > 8 || abs(dy) > 8) {
                        dragging = true
                    }
                    if (dragging) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        safeUpdateLayout(params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        setMinimizedState(false)
                    }
                    true
                }
                else -> false
            }
        }

        layoutParams = params
        overlayView = webView
        windowManager.addView(webView, params)
    }

    fun setMinimizedState(value: Boolean) {
        minimized = value
        mainHandler.post {
            val params = layoutParams ?: return@post
            if (minimized) {
                val bubbleSize = dpToPx(68)
                params.width = bubbleSize
                params.height = bubbleSize
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            } else {
                params.width = WindowManager.LayoutParams.MATCH_PARENT
                params.height = dpToPx(560)
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            safeUpdateLayout(params)
            val jsFlag = if (minimized) "true" else "false"
            overlayView?.evaluateJavascript(
                "document.getElementById('overlayRoot')?.classList.toggle('minimized', $jsFlag);",
                null
            )
        }
    }

    private fun safeUpdateLayout(params: WindowManager.LayoutParams) {
        val view = overlayView ?: return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: IllegalArgumentException) {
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

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Coach Live Overlay activo")
            .setContentText("Analizador en pantalla listo")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
            }
            view.destroy()
        }
        overlayView = null
        layoutParams = null
        super.onDestroy()
    }

    inner class CoachBridge {
        private val prefs = getSharedPreferences("coach_overlay_prefs", Context.MODE_PRIVATE)

        @JavascriptInterface
        fun setMinimized(value: Boolean) {
            setMinimizedState(value)
        }

        @JavascriptInterface
        fun saveVisualConfig(json: String) {
            prefs.edit().putString("visual_config", json).apply()
        }

        @JavascriptInterface
        fun loadVisualConfig(): String {
            return prefs.getString("visual_config", "{}") ?: "{}"
        }

        @JavascriptInterface
        fun onMoveApplied(moveUci: String, currentPgn: String) {
            pgn = currentPgn
            prefs.edit().putString("last_pgn", currentPgn).putString("last_move", moveUci).apply()
        }

        @JavascriptInterface
        fun onCopyPgn(currentPgn: String) {
            pgn = currentPgn
            prefs.edit().putString("last_pgn", currentPgn).apply()
        }

        @JavascriptInterface
        fun requestEngineEval(currentPgn: String) {
            pgn = currentPgn
            val engineDir = File(filesDir, "engine")
            val hasEngine = engineDir.listFiles()?.isNotEmpty() == true
            mainHandler.post {
                val status = if (hasEngine) "SF19 listo" else "Sin binario en files/engine"
                overlayView?.evaluateJavascript(
                    "window.receiveEngineEval?.('', '✓', 'Eval: local ($status)');",
                    null
                )
            }
        }
    }
}
