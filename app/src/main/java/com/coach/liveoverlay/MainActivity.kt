package com.coach.liveoverlay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private val overlayRequestCode = 1001
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.parseColor("#101520"))
        }

        val title = TextView(this).apply {
            text = "Coach Overlay"
            textSize = 22f
            setTextColor(Color.WHITE)
        }

        statusText = TextView(this).apply {
            text = "Verifica el permiso de superposición para iniciar."
            textSize = 14f
            setTextColor(Color.parseColor("#B4BCC8"))
            setPadding(0, 16, 0, 32)
        }

        val btnStart = Button(this).apply {
            text = "Iniciar / Permiso Overlay"
            setOnClickListener { ensureOverlayAndStart() }
        }

        val btnStop = Button(this).apply {
            text = "Detener Overlay"
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                statusText.text = "Overlay detenido."
            }
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(btnStart)
        root.addView(btnStop)
        setContentView(root)

        ensureOverlayAndStart()
    }

    private fun ensureOverlayAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            statusText.text = "Activa 'Mostrar sobre otras apps' y vuelve."
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            @Suppress("DEPRECATION")
            startActivityForResult(intent, overlayRequestCode)
            return
        }
        startOverlayService()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == overlayRequestCode) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                startOverlayService()
            } else {
                statusText.text = "Permiso de superposición no concedido."
            }
        }
    }

    private fun startOverlayService() {
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        statusText.text = "Overlay activo. Ya puedes abrir tu tablero."
    }
}
