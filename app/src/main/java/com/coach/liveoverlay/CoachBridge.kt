package com.fabian.chessoverlay

import android.content.Context
import android.webkit.JavascriptInterface
import java.io.File

class CoachBridge(
    private val context: Context,
    private val onMinimizeChanged: (Boolean) -> Unit,
    private val onEvalRequested: (String) -> Unit
) {
    private val engineDir: File
        get() = File(context.filesDir, "engine").apply { mkdirs() }

    private val prefs = context.getSharedPreferences("coach_bridge_prefs", Context.MODE_PRIVATE)

    @JavascriptInterface
    fun saveVisualConfig(json: String) {
        prefs.edit().putString("visual_cfg", json).apply()
    }

    @JavascriptInterface
    fun loadVisualConfig(): String {
        return prefs.getString("visual_cfg", "{}") ?: "{}"
    }

    @JavascriptInterface
    fun setMinimized(minimized: Boolean) {
        onMinimizeChanged(minimized)
    }

    @JavascriptInterface
    fun onMoveApplied(moveUci: String, pgn: String) {
        prefs.edit().putString("last_pgn", pgn).apply()
    }

    @JavascriptInterface
    fun onCopyPgn(pgn: String) {
        prefs.edit().putString("last_pgn", pgn).apply()
    }

    @JavascriptInterface
    fun requestEngineEval(pgn: String) {
        val engineBin = File(engineDir, "stockfish19")
        if (engineBin.exists()) {
            onEvalRequested(pgn)
        }
    }
}
