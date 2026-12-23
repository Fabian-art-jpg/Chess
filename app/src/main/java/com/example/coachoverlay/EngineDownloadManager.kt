package com.example.coachoverlay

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
    val jsUrl: String,
    val wasmUrl: String,
    val expectedWasmSha256: String? = null
)

object StockfishCatalog {
    val order: List<String> = listOf("lite", "single", "normal")

    val variants: Map<String, EngineVariantSpec> = mapOf(
        "lite" to EngineVariantSpec(
            id = "lite",
            jsName = "stockfish-19-lite.js",
            wasmName = "stockfish-19-lite.wasm",
            jsUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-lite.js",
            wasmUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-lite.wasm"
        ),
        "single" to EngineVariantSpec(
            id = "single",
            jsName = "stockfish-19-single.js",
            wasmName = "stockfish-19-single.wasm",
            jsUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-single.js",
            wasmUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19-single.wasm"
        ),
        "normal" to EngineVariantSpec(
            id = "normal",
            jsName = "stockfish-19.js",
            wasmName = "stockfish-19.wasm",
            jsUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19.js",
            wasmUrl = "https://cdn.jsdelivr.net/npm/stockfish@19.0.2/src/stockfish-19.wasm"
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
        return jsFile.exists() && jsFile.length() > 0 && wasmFile.exists() && wasmFile.length() > 0
    }

    fun installedVariantsJson(): String {
        val flags = StockfishCatalog.order.joinToString(",") { id ->
            "\"$id\":${isInstalled(id)}"
        }
        return "{$flags}"
    }

    fun deleteVariant(variantId: String): Boolean {
        val spec = StockfishCatalog.variants[variantId] ?: return false
        val okJs = File(engineDir, spec.jsName).let { !it.exists() || it.delete() }
        val okWasm = File(engineDir, spec.wasmName).let { !it.exists() || it.delete() }
        return okJs && okWasm
    }

    suspend fun downloadVariant(
        variantId: String,
        onProgress: (percent: Int, status: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val spec = StockfishCatalog.variants[variantId]
            ?: return@withContext Result.failure(IllegalArgumentException("Variante desconocida: $variantId"))

        try {
            onProgress(5, "Descargando ${spec.jsName}...")
            val tempJs = File(engineDir, "${spec.jsName}.part")
            val finalJs = File(engineDir, spec.jsName)
            downloadFile(spec.jsUrl, tempJs) { pct ->
                onProgress((pct * 0.15).toInt().coerceIn(0, 15), "JS ${spec.id}: $pct%")
            }
            if (finalJs.exists()) finalJs.delete()
            if (!tempJs.renameTo(finalJs)) {
                tempJs.copyTo(finalJs, overwrite = true)
                tempJs.delete()
            }

            val finalWasm = File(engineDir, spec.wasmName)
            val tempWasm = File(engineDir, "${spec.wasmName}.part")
            onProgress(15, "Descargando ${spec.wasmName}...")
            downloadFile(spec.wasmUrl, tempWasm) { pct ->
                onProgress(15 + (pct * 0.80).toInt(), "WASM ${spec.id}: $pct%")
            }

            spec.expectedWasmSha256?.let { expected ->
                val actual = sha256Hex(tempWasm)
                if (!actual.equals(expected, ignoreCase = true)) {
                    tempWasm.delete()
                    return@withContext Result.failure(IllegalStateException("SHA-256 inválido en ${spec.wasmName}"))
                }
            }

            if (finalWasm.exists()) finalWasm.delete()
            if (!tempWasm.renameTo(finalWasm)) {
                tempWasm.copyTo(finalWasm, overwrite = true)
                tempWasm.delete()
            }

            onProgress(100, "Stockfish 19 (${spec.id}) listo offline")
            Result.success(Unit)
        } catch (e: Exception) {
            File(engineDir, "${spec.jsName}.part").delete()
            File(engineDir, "${spec.wasmName}.part").delete()
            Result.failure(e)
        }
    }

    private fun downloadFile(urlStr: String, target: File, onPct: (Int) -> Unit) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} en $urlStr")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: -1L
            var readTotal = 0L
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        readTotal += n
                        if (total > 0L) {
                            onPct(((readTotal * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                    output.flush()
                }
            }
            onPct(100)
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
