package com.coach.liveoverlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class CoachBridge(
    context: Context,
    private val evaluateJs: (String) -> Unit,
    private val onAccentChanged: (String) -> Unit = {},
    private val onOpacityChanged: (Int, Int, Int) -> Unit = { _, _, _ -> },
    private val onCollapsedChanged: (Boolean) -> Unit = {}
) {
    private val prefs = context.getSharedPreferences("coach_overlay_prefs", Context.MODE_PRIVATE)
    private val downloader = EngineDownloadManager(context.applicationContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @JavascriptInterface
    fun saveConfigJson(json: String) {
        prefs.edit().putString("cfg_json", json).apply()
    }

    @JavascriptInterface
    fun loadConfigJson(): String = prefs.getString("cfg_json", "") ?: ""

    @JavascriptInterface
    fun setAccentColor(hex: String) {
        mainHandler.post { onAccentChanged(hex) }
    }

    @JavascriptInterface
    fun setOverlayOpacity(bgAlpha: Int, ctrlAlpha: Int, blur: Int) {
        mainHandler.post { onOpacityChanged(bgAlpha, ctrlAlpha, blur) }
    }

    @JavascriptInterface
    fun setOverlayCollapsed(collapsed: Boolean) {
        mainHandler.post { onCollapsedChanged(collapsed) }
    }

    @JavascriptInterface
    fun getInstalledEnginesJson(): String = downloader.installedVariantsJson()

    @JavascriptInterface
    fun downloadEngine(variantId: String) {
        scope.launch {
            notifyEngineProgress(variantId, 0, "Iniciando descarga...")
            val res = downloader.downloadVariant(variantId) { pct, msg ->
                notifyEngineProgress(variantId, pct, msg)
            }
            if (res.isFailure) {
                notifyEngineProgress(
                    variantId,
                    -1,
                    res.exceptionOrNull()?.message ?: "Error de descarga"
                )
            }
        }
    }

    @JavascriptInterface
    fun downloadAllEngines() {
        scope.launch {
            val order = StockfishCatalog.order
            val failed = mutableListOf<String>()
            for ((idx, variantId) in order.withIndex()) {
                if (downloader.isInstalled(variantId)) {
                    notifyEngineProgress(variantId, 100, "Ya instalada (${idx + 1}/${order.size})")
                    continue
                }
                notifyEngineProgress(variantId, 0, "Preparando ${idx + 1}/${order.size}...")
                val res = downloader.downloadVariant(variantId) { pct, msg ->
                    notifyEngineProgress(variantId, pct, "[${idx + 1}/${order.size}] $msg")
                }
                if (res.isFailure) {
                    val err = res.exceptionOrNull()?.message ?: "Error descargando $variantId"
                    failed.add("$variantId ($err)")
                    notifyEngineProgress(variantId, -1, err)
                }
            }
            if (failed.isNotEmpty()) {
                notifyEngineProgress(
                    order.last(),
                    -1,
                    "Completado con fallos: ${failed.joinToString("; ")}"
                )
            }
        }
    }

    @JavascriptInterface
    fun deleteEngine(variantId: String): Boolean {
        val ok = downloader.deleteVariant(variantId)
        notifyEngineProgress(variantId, 0, if (ok) "Eliminado" else "No se pudo eliminar")
        return ok
    }

    @JavascriptInterface
    fun evalMaia3Local(fen: String, elo: Int, mode: String, temperature: Double): String = ""

    fun destroy() {
        scope.cancel()
    }

    private fun notifyEngineProgress(variantId: String, pct: Int, msg: String) {
        val safeId = variantId.replace("\\", "\\\\").replace("'", "\\'")
        val safeMsg = msg.replace("\\", "\\\\").replace("'", "\\'")
        val js = "window.onEngineDownloadProgress && window.onEngineDownloadProgress('$safeId', $pct, '$safeMsg')"
        mainHandler.post { evaluateJs(js) }
    }
}
