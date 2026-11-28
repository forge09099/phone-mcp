package ai.forge.phonemcp

import android.content.Context
import java.io.File
import java.security.SecureRandom

object TokenStore {
    private const val PREFS = "mcp"
    private const val KEY = "token"

    @Volatile
    private var cached: String? = null

    fun get(context: Context): String {
        cached?.let { return it }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var token = prefs.getString(KEY, null)
        if (token.isNullOrBlank()) {
            token = generate()
            prefs.edit().putString(KEY, token).apply()
            // Mirror into internal files dir so it can be retrieved via run-as (debug builds).
            try {
                File(context.filesDir, "token.txt").writeText(token)
            } catch (_: Exception) {
            }
        }
        cached = token
        return token
    }

    private fun generate(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
