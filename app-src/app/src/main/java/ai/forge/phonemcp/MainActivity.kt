package ai.forge.phonemcp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.NetworkInterface

class MainActivity : Activity() {

    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startForegroundService(Intent(this, McpService::class.java))
        } catch (_: Exception) {
        }

        statusView = TextView(this).apply { textSize = 16f; setPadding(32, 32, 32, 16) }
        val a11yButton = Button(this).apply {
            text = "Open Accessibility Settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val refreshButton = Button(this).apply {
            text = "Refresh Status"
            setOnClickListener { refresh() }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(statusView)
            addView(a11yButton)
            addView(refreshButton)
        }
        setContentView(layout)
        refresh()
        // The service starts asynchronously; re-check shortly so the status text is truthful.
        statusView.postDelayed({ refresh() }, 800)
        statusView.postDelayed({ refresh() }, 2500)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val a11yOn = PhoneAccessibilityService.instance != null
        val serverOn = McpService.server?.running == true
        val ips = StringBuilder()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                for (addr in ni.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr.hostAddress?.contains(':') == false) {
                        ips.append("\n  ${ni.name}: ${addr.hostAddress}")
                    }
                }
            }
        } catch (_: Exception) {
        }
        statusView.text = buildString {
            append("Forge Phone MCP\n")
            append("\nMCP server: ").append(if (serverOn) "RUNNING" else "NOT RUNNING")
            append("\nPort: ").append(McpService.PORT)
            append("\nAccessibility: ").append(if (a11yOn) "ENABLED" else "NOT ENABLED (tap the button below)")
            append("\nAddresses:").append(if (ips.isEmpty()) " none" else ips.toString())
            append("\n\nEndpoint: POST http://<address>:${McpService.PORT}/mcp")
            append("\nAuth: Authorization: Bearer <token>")
        }
    }
}
