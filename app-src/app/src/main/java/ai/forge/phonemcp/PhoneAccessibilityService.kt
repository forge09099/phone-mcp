package ai.forge.phonemcp

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors

class PhoneAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PhoneAccessibilityService? = null

        fun require(): PhoneAccessibilityService =
            instance ?: throw IllegalStateException("accessibility service not enabled: enable 'Forge Phone MCP' in Settings > Accessibility > Installed apps")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------- gestures ----------

    private fun gesture(strokes: List<GestureDescription.StrokeDescription>): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val callback = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                ok = true; latch.countDown()
            }

            override fun onCancelled(g: GestureDescription?) {
                ok = false; latch.countDown()
            }
        }
        val built = GestureDescription.Builder().apply { strokes.forEach { addStroke(it) } }.build()
        if (!dispatchGesture(built, callback, null)) return false
        latch.await(3, TimeUnit.SECONDS)
        return ok
    }

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return gesture(listOf(GestureDescription.StrokeDescription(path, 0, 60)))
    }

    fun longPress(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return gesture(listOf(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(100, 5000))))
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        return gesture(listOf(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(50, 5000))))
    }

    // ---------- global actions ----------

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    // ---------- ui tree ----------

    fun uiTree(maxNodes: Int = 600): JSONObject {
        val root = rootInActiveWindow ?: throw IllegalStateException("no active window root (accessibility connected but no window)")
        val counter = intArrayOf(0)
        return nodeToJson(root, 0, counter, maxNodes)
    }

    private fun nodeToJson(node: AccessibilityNodeInfo, depth: Int, counter: IntArray, maxNodes: Int): JSONObject {
        counter[0]++
        val obj = JSONObject()
        obj.put("class", node.className?.toString() ?: "")
        node.text?.let { obj.put("text", it.toString()) }
        node.contentDescription?.let { obj.put("desc", it.toString()) }
        node.viewIdResourceName?.let { obj.put("id", it) }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        obj.put("bounds", JSONArray().put(rect.left).put(rect.top).put(rect.right).put(rect.bottom))
        obj.put("clickable", node.isClickable)
        obj.put("editable", node.isEditable)
        obj.put("focused", node.isFocused)
        obj.put("enabled", node.isEnabled)
        if (depth < 25 && counter[0] < maxNodes) {
            val children = JSONArray()
            for (i in 0 until node.childCount) {
                if (counter[0] >= maxNodes) break
                val child = node.getChild(i) ?: continue
                children.put(nodeToJson(child, depth + 1, counter, maxNodes))
            }
            if (children.length() > 0) obj.put("children", children)
        }
        return obj
    }

    // ---------- input ----------

    fun inputText(text: String): Boolean {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = when {
            focused != null && focused.isEditable -> focused
            focused != null -> findEditable(focused)
            else -> rootInActiveWindow?.let { findEditable(it) }
        } ?: return false
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findEditable(child)?.let { return it }
        }
        return null
    }

    // ---------- screenshot ----------

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    fun screenshotBase64(): Pair<String, String> {
        var result: Pair<String, String>? = null
        var failure: String? = null
        val latch = CountDownLatch(1)
        takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                try {
                    val buffer = screenshot.hardwareBuffer
                    val bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                    if (bitmap == null) {
                        failure = "wrapHardwareBuffer returned null"
                    } else {
                        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        val out = ByteArrayOutputStream()
                        copy.compress(Bitmap.CompressFormat.PNG, 100, out)
                        result = Base64.getEncoder().encodeToString(out.toByteArray()) to "${copy.width}x${copy.height}"
                        copy.recycle()
                        bitmap.recycle()
                    }
                    buffer.close()
                } catch (e: Exception) {
                    failure = "screenshot encode failed: ${e.message}"
                }
                latch.countDown()
            }

            override fun onFailure(errorCode: Int) {
                failure = "takeScreenshot failed, errorCode=$errorCode"
                latch.countDown()
            }
        })
        if (!latch.await(8, TimeUnit.SECONDS)) throw IllegalStateException("takeScreenshot timed out")
        failure?.let { throw IllegalStateException(it) }
        return result ?: throw IllegalStateException("screenshot produced no image")
    }
}
