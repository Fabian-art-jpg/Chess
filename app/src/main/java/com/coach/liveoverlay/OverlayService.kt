package com.coach.liveoverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.Shader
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

class OverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "coach_live_overlay"
        private const val NOTIF_ID = 1001
        private const val PREFS_NAME = "coach_overlay_prefs"
        private const val KEY_CONFIG_JSON = "config_json"
    }

    private lateinit var windowManager: WindowManager
    private var windowRoot: FrameLayout? = null
    private var overlayRoot: LinearLayout? = null
    private var bubbleRoot: FrameLayout? = null
    private var headerLayout: LinearLayout? = null
    private var webView: WebView? = null
    private var btnMin: Button? = null
    private var btnExit: Button? = null
    private var params: WindowManager.LayoutParams? = null

    private var currentAccentColor: Int = Color.parseColor("#1976D2")
    private var bgAlphaRatio: Float = 0.72f
    private var controlsAlphaRatio: Float = 0.88f
    private var blurDp: Float = 12f
    private var minimized: Boolean = false

    override fun onCreate() {
        super.onCreate()
        startForegroundServiceNotification()
        loadNativePrefs()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val root = LayoutInflater.from(this).inflate(R.layout.overlay_layout, null) as FrameLayout
        root.setBackgroundColor(Color.TRANSPARENT)
        windowRoot = root

        overlayRoot = root.findViewById(R.id.overlay_root)
        bubbleRoot = root.findViewById(R.id.bubble_root)
        headerLayout = root.findViewById(R.id.overlay_header)
        webView = root.findViewById(R.id.webview)
        btnMin = root.findViewById(R.id.btn_min)
        btnExit = root.findViewById(R.id.btn_exit)

        setupWebView()
        setupControls()
        applyVisualStyles()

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

    private fun loadNativePrefs() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return
        try {
            val obj = org.json.JSONObject(raw)
            obj.optString("accent", "").takeIf { it.isNotBlank() }?.let {
                currentAccentColor = Color.parseColor(it)
            }
            if (obj.has("bgAlpha")) {
                bgAlphaRatio = (obj.optDouble("bgAlpha", 72.0) / 100.0).toFloat().coerceIn(0f, 1f)
            }
            if (obj.has("controlsAlpha")) {
                controlsAlphaRatio = (obj.optDouble("controlsAlpha", 88.0) / 100.0).toFloat().coerceIn(0.20f, 1f)
            }
            if (obj.has("blur")) {
                blurDp = obj.optDouble("blur", 12.0).toFloat().coerceIn(0f, 24f)
            }
        } catch (_: Exception) {
        }
    }

    private fun setupWebView() {
        val wv = webView ?: return
        wv.setBackgroundColor(Color.TRANSPARENT)
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        wv.clearCache(true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }

        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = WebViewClient()
        wv.addJavascriptInterface(CoachBridge(), "CoachBridge")
        wv.loadUrl("file:///android_asset/analizador.html")
    }

    private fun setMinimized(value: Boolean) {
        minimized = value
        val lp = params ?: return
        val root = windowRoot ?: return

        if (minimized) {
            overlayRoot?.visibility = View.GONE
            bubbleRoot?.visibility = View.VISIBLE
            lp.width = dp(64)
            lp.height = dp(64)
            lp.gravity = Gravity.TOP or Gravity.END
        } else {
            bubbleRoot?.visibility = View.GONE
            overlayRoot?.visibility = View.VISIBLE
            lp.width = WindowManager.LayoutParams.MATCH_PARENT
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        applyVisualStyles()
        if (root.isAttachedToWindow) {
            windowManager.updateViewLayout(root, lp)
        }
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

        btnMin?.setOnClickListener { setMinimized(true) }

        var bStartX = 0
        var bStartY = 0
        var bTouchX = 0f
        var bTouchY = 0f
        var moved = false

        bubbleRoot?.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            val root = windowRoot ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    bStartX = lp.x
                    bStartY = lp.y
                    bTouchX = event.rawX
                    bTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - bTouchX
                    val dy = event.rawY - bTouchY
                    if (abs(dx) > 8f || abs(dy) > 8f) moved = true
                    lp.x = bStartX - dx.toInt()
                    lp.y = bStartY + dy.toInt()
                    if (root.isAttachedToWindow) windowManager.updateViewLayout(root, lp)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) setMinimized(false)
                    true
                }
                else -> false
            }
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        headerLayout?.setOnTouchListener { _, event ->
            val lp = params ?: return@setOnTouchListener false
            val root = windowRoot ?: return@setOnTouchListener false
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
                    if (root.isAttachedToWindow) windowManager.updateViewLayout(root, lp)
                    true
                }
                else -> false
            }
        }
    }

    private fun applyVisualStyles() {
        val alphaInt = (bgAlphaRatio * 255f).roundToInt().coerceIn(0, 255)
        val bgColor = Color.argb(alphaInt, 16, 19, 26)

        overlayRoot?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(bgColor)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(2), currentAccentColor)
        }

        bubbleRoot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(alphaInt.coerceAtLeast(140), 16, 19, 26))
            setStroke(dp(2.5.toInt()), currentAccentColor)
        }
        bubbleRoot?.findViewById<TextView>(R.id.tv_bubble)?.setTextColor(currentAccentColor)

        val ctrlAlpha = controlsAlphaRatio.coerceIn(0.20f, 1f)
        headerLayout?.alpha = ctrlAlpha
        btnMin?.alpha = ctrlAlpha
        btnExit?.alpha = ctrlAlpha
        btnExit?.backgroundTintList = ColorStateList.valueOf(currentAccentColor)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val effect = if (blurDp > 0.5f) {
                val radius = dp(blurDp.roundToInt()).toFloat()
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            } else {
                null
            }
            overlayRoot?.setRenderEffect(effect)
        }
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
        val root = windowRoot
        if (root != null && root.isAttachedToWindow) {
            windowManager.removeView(root)
        }
        webView?.destroy()
        webView = null
        windowRoot = null
        overlayRoot = null
        bubbleRoot = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    inner class CoachBridge {
        @JavascriptInterface
        fun setAccentColor(hexColor: String) {
            val root = windowRoot ?: return
            root.post {
                try {
                    currentAccentColor = Color.parseColor(hexColor.trim())
                    applyVisualStyles()
                } catch (_: IllegalArgumentException) {
                }
            }
        }

        @JavascriptInterface
        fun setOverlayOpacity(bgAlphaPercent: Int, controlsAlphaPercent: Int, blurValue: Int) {
            val root = windowRoot ?: return
            root.post {
                bgAlphaRatio = (bgAlphaPercent / 100f).coerceIn(0f, 1f)
                controlsAlphaRatio = (controlsAlphaPercent / 100f).coerceIn(0.20f, 1f)
                blurDp = blurValue.toFloat().coerceIn(0f, 24f)
                applyVisualStyles()
            }
        }

        @JavascriptInterface
        fun saveConfigJson(json: String) {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CONFIG_JSON, json)
                .apply()
        }

        @JavascriptInterface
        fun loadConfigJson(): String {
            return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CONFIG_JSON, "") ?: ""
        }
    }
}
