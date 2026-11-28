package ai.forge.phonemcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder

class McpService : Service() {

    companion object {
        const val PORT = 8930

        @Volatile
        var server: McpServer? = null
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Forge Phone MCP", NotificationManager.IMPORTANCE_LOW))
        val notification: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Forge Phone MCP")
            .setContentText("MCP server listening on port $PORT")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
        startForeground(1, notification)
        if (server == null) {
            val s = McpServer(applicationContext, PORT, TokenStore.get(applicationContext))
            s.start()
            server = s
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }
}

private const val CHANNEL = "forge_phone_mcp"
