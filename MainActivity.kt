package com.sa.vpn

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object { var backend: GoBackend? = null }

    private val tunnel = object : Tunnel {
        override fun getName() = "savpn"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread { render(newState == Tunnel.State.UP) }
        }
    }

    private lateinit var status: TextView
    private lateinit var timer: TextView
    private lateinit var power: TextView
    private lateinit var input: EditText
    private var up = false
    private var t0 = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!up) return
            val s = (System.currentTimeMillis() - t0) / 1000
            timer.text = String.format("%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
            handler.postDelayed(this, 500)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun glass(radius: Int = 24) = GradientDrawable().apply {
        setColor(0x22FFFFFF)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x44FFFFFF)
    }

    private fun label(text: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (backend == null) backend = GoBackend(applicationContext)

        window.statusBarColor = 0xFF04170E.toInt()
        window.navigationBarColor = 0xFF0A3A22.toInt()
        window.setBackgroundDrawable(
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF04170E.toInt(), 0xFF0A3A22.toInt())
            )
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(28))
        }

        root.addView(label("SA VPN", 24f, Color.WHITE, true))

        status = label("Not connected", 15f, 0xFF8FB8A1.toInt()).apply {
            setPadding(0, dp(18), 0, 0)
        }
        root.addView(status)

        timer = label("00:00:00", 36f).apply { setPadding(0, dp(4), 0, dp(24)) }
        root.addView(timer)

        power = label("Connect", 18f, Color.WHITE, true).apply {
            layoutParams = LinearLayout.LayoutParams(dp(170), dp(170)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            setOnClickListener { toggle() }
        }
        root.addView(power)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass()
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(32) }
        }
        card.addView(TextView(this).apply {
            text = "WireGuard config (paste karo ya file import karo)"
            textSize = 13f
            setTextColor(0xFF8FB8A1.toInt())
        })
        input = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(0x66FFFFFF)
            hint = "[Interface]\nPrivateKey = ...\nAddress = ...\n\n[Peer]\nPublicKey = ...\nEndpoint = ...\nAllowedIPs = 0.0.0.0/0"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            minLines = 7
            gravity = Gravity.TOP
            background = null
            setText(getSharedPreferences("sa", MODE_PRIVATE).getString("conf", ""))
        }
        card.addView(input)

        val importBtn = label("Import .conf file", 15f, Color.WHITE, true).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF0B6B3A.toInt(), 0xFF3CCF84.toInt())
            ).apply { cornerRadius = dp(16).toFloat() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
            setOnClickListener {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }, 101
                )
            }
        }
        card.addView(importBtn)
        root.addView(card)

        setContentView(ScrollView(this).apply { addView(root); isFillViewport = true })
        render(false)
    }

    override fun onResume() {
        super.onResume()
        try {
            val on = backend?.getState(tunnel) == Tunnel.State.UP
            if (on != up) render(on)
        } catch (e: Exception) { }
    }

    private fun render(on: Boolean) {
        val was = up
        up = on
        if (on && !was) { t0 = System.currentTimeMillis(); handler.post(tick) }
        if (!on) timer.text = "00:00:00"
        status.text = if (on) "Connected" else "Not connected"
        power.text = if (on) "Disconnect" else "Connect"
        power.background = if (on) {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B6B3A.toInt(), 0xFF3CCF84.toInt())
            ).apply { shape = GradientDrawable.OVAL }
        } else {
            glass().apply { shape = GradientDrawable.OVAL }
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun toggle() {
        if (up) {
            thread {
                try { backend!!.setState(tunnel, Tunnel.State.DOWN, null) }
                catch (e: Exception) { runOnUiThread { toast(e.message ?: "Error") } }
                runOnUiThread { render(false) }
            }
            return
        }
        val text = input.text.toString().trim()
        if (text.isEmpty()) { toast("Pehle WireGuard config paste karo"); return }
        getSharedPreferences("sa", MODE_PRIVATE).edit().putString("conf", text).apply()
        val intent = VpnService.prepare(this)
        if (intent != null) startActivityForResult(intent, 100) else connect(text)
    }

    private fun connect(text: String) {
        status.text = "Connecting..."
        thread {
            try {
                val cfg = Config.parse(ByteArrayInputStream(text.toByteArray()))
                backend!!.setState(tunnel, Tunnel.State.UP, cfg)
                runOnUiThread { render(true) }
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: "Connect nahi hua"); render(false) }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        if (requestCode == 100) connect(input.text.toString().trim())
        if (requestCode == 101) {
            val uri = data?.data ?: return
            try {
                val t = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                input.setText(t)
            } catch (e: Exception) { toast("File parh nahi saka") }
        }
    }
}
