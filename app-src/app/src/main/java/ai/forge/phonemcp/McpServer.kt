package ai.forge.phonemcp

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/**
 * Minimal hand-rolled MCP server over HTTP (streamable-HTTP style, stateless):
 * POST /mcp with a JSON-RPC 2.0 body, Bearer token auth. GET /health for liveness.
 */
class McpServer(private val context: Context, private val port: Int, private val token: String) {

    @Volatile
    var running = false
        private set

    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        if (running) return
        val ss = ServerSocket(port)
        serverSocket = ss
        running = true
        Thread {
            while (running) {
                try {
                    val client = ss.accept()
                    pool.execute { handle(client) }
                } catch (e: Exception) {
                    if (running) Log.w("PhoneMCP", "accept failed: ${e.message}")
                }
            }
        }.start()
        Log.i("PhoneMCP", "MCP server listening on $port")
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return closeQuietly(client)
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: ""
            val path = parts.getOrNull(1) ?: ""
            var contentLength = 0
            var authHeader = ""
            var line: String?
            while (true) {
                line = reader.readLine()
                if (line.isNullOrEmpty()) break
                val lower = line.lowercase()
                when {
                    lower.startsWith("content-length:") -> contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    lower.startsWith("authorization:") -> authHeader = line.substringAfter(':').trim()
                }
            }
            val out = client.getOutputStream()
            if (path == "/health") {
                return respond(out, 200, "application/json", "{\"ok\":true,\"service\":\"forge-phone-mcp\"}", client)
            }
            if (method != "POST" || (path != "/mcp" && path != "/")) {
                return respond(out, 404, "application/json", "{\"error\":\"not found\"}", client)
            }
            if (authHeader != "Bearer $token" && authHeader != token) {
                return respond(out, 401, "application/json", "{\"error\":\"unauthorized\"}", client)
            }
            val bodyChars = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = reader.read(bodyChars, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            val body = String(bodyChars, 0, read)
            val responseJson = process(body)
            if (responseJson == null) {
                // Notification: 202 with empty body.
                respondRaw(out, 202, null, ByteArray(0))
                closeQuietly(client)
            } else {
                respond(out, 200, "application/json", responseJson, client)
            }
        } catch (e: Exception) {
            Log.w("PhoneMCP", "handle failed: ${e.message}")
            closeQuietly(client)
        }
    }

    /** Returns the JSON-RPC response string, or null for notifications. */
    private fun process(body: String): String? {
        val req = try {
            JSONObject(body)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "parse error")
        }
        val method = req.optString("method", "")
        val id = req.opt("id")
        val isNotification = id == null || id === JSONObject.NULL
        val result: JSONObject = when (method) {
            "initialize" -> JSONObject()
                .put("protocolVersion", "2024-11-05")
                .put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", "forge-phone-mcp").put("version", "1.0.0"))
            "ping" -> JSONObject()
            "tools/list" -> JSONObject().put("tools", Tools.toolsListJson())
            "tools/call" -> {
                val params = req.optJSONObject("params") ?: JSONObject()
                val name = params.optString("name", "")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                Tools.call(context, name, args)
            }
            else -> {
                if (isNotification) return null
                return errorResponse(id, -32601, "method not found: $method")
            }
        }
        if (isNotification) return null
        return JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)
            .toString()
    }

    private fun errorResponse(id: Any?, code: Int, message: String): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString()

    private fun respond(out: OutputStream, code: Int, contentType: String, body: String, client: Socket) {
        respondRaw(out, code, contentType, body.toByteArray(StandardCharsets.UTF_8))
        closeQuietly(client)
    }

    private fun respondRaw(out: OutputStream, code: Int, contentType: String?, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"; 202 -> "Accepted"; 401 -> "Unauthorized"; 404 -> "Not Found"; else -> "OK"
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        if (contentType != null) sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: ${body.size}\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun closeQuietly(client: Socket) {
        try {
            client.close()
        } catch (_: Exception) {
        }
    }
}
