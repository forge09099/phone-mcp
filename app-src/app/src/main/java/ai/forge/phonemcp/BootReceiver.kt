package ai.forge.phonemcp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            try {
                context.startForegroundService(Intent(context, McpService::class.java))
            } catch (e: Exception) {
                Log.w("PhoneMCP", "boot start failed: ${e.message}")
            }
        }
    }
}
