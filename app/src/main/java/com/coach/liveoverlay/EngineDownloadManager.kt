package com.coach.liveoverlay

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class EngineVariantSpec(
    val id: String,
    val jsName: String,
    val wasmName: String,
    val jsUrls: List<String>,
    val wasmUrls: List<String>,
    val expectedWasmSha256: String? = null
)

object StockfishCatalog {
    private const val RELEASE_BASE =
        "https://github.com/nmrugg/stockfish.js/releases/download/v19.0.2"

    val order: List<String> = listOf("lite", "single", "normal")

    val variants: Map<String, EngineVariantSpec> = mapOf(
        "lite" to EngineVariantSpec(
            id = "lite",
            jsName = "stockfish-19-lite.js",
            wasmName = "stockfish-19-lite.wasm",
            jsUrls = listOf(
                "$RELEASE_BASE/stockfish-19-lite.js",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-lite.js"
            ),
            wasmUrls = listOf(
                "$RELEASE_BASE/stockfish-19-lite.wasm",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-lite.wasm"
            )
        ),
        "single" to EngineVariantSpec(
            id = "single",
            jsName = "stockfish-19-single.js",
            wasmName = "stockfish-19-single.wasm",
            jsUrls = listOf(
                "$RELEASE_BASE/stockfish-19-single.js",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-single.js"
            ),
            wasmUrls = listOf(
                "$RELEASE_BASE/stockfish-19-single.wasm",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-single.wasm"
            )
        ),
        "normal" to EngineVariantSpec(
            id = "normal",
            jsName = "stockfish-19.js",
            wasmName = "stockfish-19.wasm",
            jsUrls = listOf(
                "$RELEASE_BASE/stockfish-19.js",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19.js"
            ),
            wasmUrls = listOf(
                "$RELEASE_BASE/stockfish-19.wasm",
                "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19.wasm"
            )
        )
    )
}

class EngineDownloadManager(private val context: Context) {

    val engineDir: File
        get() = File(context.filesDir, "engine").apply { mkdirs() }

    fun isInstalled(variantId: String): Boolean {
        val spec = StockfishCatalog.variants[variantId] ?: return false
        val jsFile = File(engineDir, spec.jsName)
        val wasmFile = File(engineDir, spec.wasmName)
        return jsFile.
