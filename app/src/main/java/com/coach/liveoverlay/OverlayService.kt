package com.coach.liveoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.File

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var webView: WebView? = null
    private var bridge: CoachBridge? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate() {
        super.onCreate()
        startAsForeground()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val localEngineDir = File(filesDir, "engine").apply { mkdirs() }
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler(
                "/local-engine/",
                WebViewAssetLoader.InternalStoragePathHandler(this, localEngineDir)
            )
            .build()

        val wv = WebView(this)
        val coachBridge = CoachBridge(
            context = this,
            evaluateJs = { script -> wv.post { wv.evaluateJavascript(script, null) } },
            onCollapsedChanged = { collapsed -> setCollapsedMode(collapsed) }
        )
        bridge = coachBridge

        wv.apply {
            setBackgroundColor(Color.TRANSPARENT)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            }

            addJavascriptInterface(coachBridge, "CoachBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
            }

            loadUrl("https://appassets.androidplatform.net/assets/analizador.html")
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val density = resources.displayMetrics.density
        val compactHeight = (540 * density).toInt()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            compactHeight,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (28 * density).toInt()
        }

        layoutParams = params
        webView = wv
        windowManager?.addView(wv, params)
    }

    private fun setCollapsedMode(collapsed: Boolean) {
        val params = layoutParams ?: return
        val wv = webView ?: return
        val density = resources.displayMetrics.density
        params.height = if (collapsed) {
            (52 * density).toInt()
        } else {
            (540 * density).toInt()
        }
        windowManager?.updateViewLayout(wv, params)
    }

    private fun startAsForeground() {
        val channelId = "coach_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Coach Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("Coach Overlay activo")
                .setContentText("Análisis local Stockfish 19 listo")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(openIntent)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Coach Overlay activo")
                .setContentText("Análisis local Stockfish 19 listo")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(openIntent)
                .build()
        }

        startForeground(101, notification)
    }

    override fun onDestroy() {
        bridge?.destroy()
        bridge = null
        webView?.let {
            windowManager?.removeView(it)
            it.destroy()
        }
        webView = null
        layoutParams = null
        windowManager = null
        super.onDestroy()
    }
}
