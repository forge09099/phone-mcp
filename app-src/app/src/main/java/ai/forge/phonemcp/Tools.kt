package ai.forge.phonemcp

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.NetworkInterface

object Tools {

    data class ToolDef(val name: String, val description: String, val schema: JSONObject)

    private fun schema(props: JSONObject, required: JSONArray = JSONArray()): JSONObject =
        JSONObject().put("type", "object").put("properties", props).put("required", required)

    private fun prop(type: String, desc: String): JSONObject =
        JSONObject().put("type", type).put("description", desc)

    private val emptySchema = schema(JSONObject())

    val defs: List<ToolDef> = listOf(
        ToolDef("device_info", "Model, Android version, screen size and IP addresses of this phone.", emptySchema),
        ToolDef("battery", "Battery level, charging state and temperature.", emptySchema),
        ToolDef("screenshot", "Take a screenshot of the current screen. Returns a PNG image.", emptySchema),
        ToolDef("ui_tree", "Accessibility node tree of the active window (text, desc, class, bounds, clickable).", emptySchema),
        ToolDef(
            "tap", "Tap at screen coordinates.",
            schema(JSONObject().put("x", prop("number", "x in pixels")).put("y", prop("number", "y in pixels")), JSONArray().put("x").put("y"))
        ),
        ToolDef(
            "swipe", "Swipe from one point to another.",
            schema(
                JSONObject()
                    .put("x1", prop("number", "start x")).put("y1", prop("number", "start y"))
                    .put("x2", prop("number", "end x")).put("y2", prop("number", "end y"))
                    .put("duration_ms", prop("integer", "duration, default 300")),
                JSONArray().put("x1").put("y1").put("x2").put("y2")
            )
        ),
        ToolDef(
            "long_press", "Long-press at screen coordinates.",
            schema(
                JSONObject().put("x", prop("number", "x")).put("y", prop("number", "y"))
                    .put("duration_ms", prop("integer", "duration, default 600")),
                JSONArray().put("x").put("y")
            )
        ),
        ToolDef("back", "Press the Back button.", emptySchema),
        ToolDef("home", "Press the Home button.", emptySchema),
        ToolDef("recents", "Open the Recents / app switcher.", emptySchema),
        ToolDef(
            "input_text", "Set text on the currently focused editable field.",
            schema(JSONObject().put("text", prop("string", "text to input")), JSONArray().put("text"))
        ),
        ToolDef(
            "launch_app", "Launch an app by package name.",
            schema(JSONObject().put("package", prop("string", "package name, e.g. com.whatsapp")), JSONArray().put("package"))
        ),
        ToolDef("list_apps", "List launchable apps (label + package name).", emptySchema),
    )

    fun toolsListJson(): JSONArray {
        val arr = JSONArray()
        for (d in defs) {
            arr.put(JSONObject().put("name", d.name).put("description", d.description).put("inputSchema", d.schema))
        }
        return arr
    }

    private fun textResult(text: String, isError: Boolean = false): JSONObject {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        return JSONObject().put("content", content).put("isError", isError)
    }

    fun call(context: Context, name: String, args: JSONObject): JSONObject {
        return try {
            when (name) {
                "device_info" -> textResult(deviceInfo(context).toString())
                "battery" -> textResult(battery(context).toString())
                "screenshot" -> {
                    val (b64, size) = PhoneAccessibilityService.require().screenshotBase64()
                    val content = JSONArray()
                        .put(JSONObject().put("type", "text").put("text", "screenshot $size"))
                        .put(JSONObject().put("type", "image").put("data", b64).put("mimeType", "image/png"))
                    JSONObject().put("content", content).put("isError", false)
                }
                "ui_tree" -> textResult(PhoneAccessibilityService.require().uiTree().toString())
                "tap" -> boolResult(PhoneAccessibilityService.require().tap(args.getDouble("x").toFloat(), args.getDouble("y").toFloat()), "tap")
                "swipe" -> boolResult(
                    PhoneAccessibilityService.require().swipe(
                        args.getDouble("x1").toFloat(), args.getDouble("y1").toFloat(),
                        args.getDouble("x2").toFloat(), args.getDouble("y2").toFloat(),
                        args.optLong("duration_ms", 300)
                    ), "swipe"
                )
                "long_press" -> boolResult(
                    PhoneAccessibilityService.require().longPress(
                        args.getDouble("x").toFloat(), args.getDouble("y").toFloat(),
                        args.optLong("duration_ms", 600)
                    ), "long_press"
                )
                "back" -> boolResult(PhoneAccessibilityService.require().back(), "back")
                "home" -> boolResult(PhoneAccessibilityService.require().home(), "home")
                "recents" -> boolResult(PhoneAccessibilityService.require().recents(), "recents")
                "input_text" -> boolResult(PhoneAccessibilityService.require().inputText(args.getString("text")), "input_text")
                "launch_app" -> {
                    val pkg = args.getString("package")
                    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                        ?: return textResult("no launch intent for package $pkg", true)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    textResult("launched $pkg")
                }
                "list_apps" -> textResult(listApps(context).toString())
                else -> textResult("unknown tool: $name", true)
            }
        } catch (e: Exception) {
            textResult("error: ${e.message}", true)
        }
    }

    private fun boolResult(ok: Boolean, what: String): JSONObject =
        textResult(if (ok) "$what ok" else "$what failed", !ok)

    private fun deviceInfo(context: Context): JSONObject {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val ips = JSONArray()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                for (addr in ni.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr.hostAddress?.contains(':') == false) {
                        ips.put(JSONObject().put("iface", ni.name).put("ip", addr.hostAddress))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("device", Build.DEVICE)
            .put("android", Build.VERSION.RELEASE)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("abi", Build.SUPPORTED_ABIS[0])
            .put("screen_px", "${metrics.widthPixels}x${metrics.heightPixels}")
            .put("density_dpi", metrics.densityDpi)
            .put("ips", ips)
    }

    private fun battery(context: Context): JSONObject {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val temp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return JSONObject()
            .put("percent", if (scale > 0) level * 100 / scale else -1)
            .put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
            .put("status", status)
            .put("temperature_c", if (temp > 0) temp / 10.0 else -1)
    }

    private fun listApps(context: Context): JSONArray {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(main, 0)
        val arr = JSONArray()
        val seen = HashSet<String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            if (!seen.add(pkg)) continue
            arr.put(JSONObject().put("package", pkg).put("label", ri.loadLabel(pm).toString()))
        }
        return arr
    }
}
