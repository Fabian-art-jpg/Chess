package com.example.coachoverlay

import android.content.Context
import android.webkit.JavascriptInterface

class CoachBridge(
    private val context: Context,
    private val onAccentChanged: (String) -> Unit = {},
    private val onOpacityChanged: (Int, Int, Int) -> Unit = { _, _, _ -> }
) {
    private val prefs = context.getSharedPreferences("coach_overlay_prefs", Context.MODE_PRIVATE)

    @JavascriptInterface
    fun saveConfigJson(json: String) {
        prefs.edit().putString("cfg_json", json).apply()
    }

    @JavascriptInterface
    fun loadConfigJson(): String = prefs.getString("cfg_json", "") ?: ""

    @JavascriptInterface
    fun setAccentColor(hex: String) {
        onAccentChanged(hex)
    }

    @JavascriptInterface
    fun setOverlayOpacity(bgAlpha: Int, ctrlAlpha: Int, blur: Int) {
        onOpacityChanged(bgAlpha, ctrlAlpha, blur)
    }

    // Hook opcional para conectar un modelo Maia 3 local en Kotlin si lo agregas después
    @JavascriptInterface
    fun evalMaia3Local(fen: String, elo: Int, mode: String, temperature: Double): String = ""
}
