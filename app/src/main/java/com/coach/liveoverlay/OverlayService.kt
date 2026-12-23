webView.settings.javaScriptEnabled = true
webView.settings.domStorageEnabled = true
webView.setBackgroundColor(Color.TRANSPARENT)
webView.addJavascriptInterface(
    CoachBridge(
        context = this,
        onMinimizeChanged = { minimized -> updateWindowBubbleMode(minimized) },
        onEvalRequested = { pgn -> runStockfish19Async(pgn) }
    ),
    "CoachBridge"
)
webView.loadUrl("file:///android_asset/analizador.html")
