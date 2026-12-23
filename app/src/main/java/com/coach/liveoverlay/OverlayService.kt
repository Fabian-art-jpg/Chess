package com.coach.liveoverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.roundToInt

class OverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "coach_live_overlay"
        private const val NOTIF_ID = 1001
    }

    private lateinit var windowManager: WindowManager
    private var overlayRoot: View? = null
    private var headerLayout: LinearLayout? = null
    private var webView: WebView? = null
    private var btnMin: Button? = null
    private var btnExit: Button? = null
    private var params: WindowManager.LayoutParams? = null
    private var currentAccentColor: Int = Color.parseColor("#1976D2")
    private var minimized = false

    override fun onCreate() {
        super.onCreate()
        startForegroundServiceNotification()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LayoutInflater.from(this).inflate(R.layout.overlay_layout, null)
        root.setBackgroundColor(Color.TRANSPARENT)
        overlayRoot = root

        headerLayout = root.findViewById(R.id.overlay_header)
        webView = root.findViewById(R.id.webview)
        btnMin = root.findViewById(R.id.btn_min)
        btnExit = root.findViewById(R.id.btn_exit)

        setupWebView()
        setupControls()
        applyAccentToNativeFrame(currentAccentColor)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }
        params = lp

        windowManager.addView(root, lp)
    }

    private fun setupWebView() {
        val wv = webView ?: return
        wv.setBackgroundColor(Color.TRANSPARENT)
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }

        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = WebViewClient()
        wv.addJavascriptInterface(CoachBridge(), "CoachBridge")
        wv.loadUrl("file:///android_asset/analizador.html")
    }

    private fun setupControls() {
        btnExit?.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
        }

        btnMin?.setOnClickListener {
            minimized = !minimized
            webView?.visibility = if (minimized) View.GONE else View.VISIBLE
            btnMin?.text = if (minimized) "+" else "X"
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        headerLayout?.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            val root = overlayRoot ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = initialX + (event.rawX - initialTouchX).toInt()
                    lp.y = initialY + (event.rawY - initialTouchY).toInt()
                    if (root.isAttachedToWindow) {
                        windowManager.updateViewLayout(root, lp)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyAccentToNativeFrame(accentColor: Int) {
        currentAccentColor = accentColor
        val root = overlayRoot ?: return

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.parseColor("#B810131A"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(2), accentColor)
        }
        root.background = bg

        btnExit?.backgroundTintList = ColorStateList.valueOf(accentColor)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun startForegroundServiceNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Coach Live Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setContentTitle("Coach Live Overlay")
            .setContentText("Overlay activo")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        startForeground(NOTIF_ID, notification)
    }

    override fun onDestroy() {
        super.onDestroy()
        val root = overlayRoot
        if (root != null && root.isAttachedToWindow) {
            windowManager.removeView(root)
        }
        webView?.destroy()
        webView = null
        overlayRoot = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    inner class CoachBridge {
        @JavascriptInterface
        fun setAccentColor(hexColor: String) {
            val root = overlayRoot ?: return
            root.post {
                try {
                    val parsed = Color.parseColor(hexColor.trim())
                    applyAccentToNativeFrame(parsed)
                } catch (_: IllegalArgumentException) {
                }
            }
        }
    }
}
