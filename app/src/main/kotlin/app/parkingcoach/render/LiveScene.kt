package app.parkingcoach.render

import android.annotation.SuppressLint
import android.app.Activity
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.sim.OBB
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Pose
import app.parkingcoach.sim.Vec
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * 카메라 · 미러 · 어라운드뷰의 3D 장면(site/drive3d/live.html). 운전 화면 맨 뒤에 한 장 깔고, 앱의 카메라 · 미러 자리는 비워 둔다.
 * 계산 · 조작 · 글자는 전부 앱이 하고 여기는 자세 · 핸들 · 장면만 넘긴다. 파일은 APK 안에서만 읽는다(인터넷 안 씀).
 * 웹뷰나 WebGL2 가 없거나, 느리거나, 도중에 죽으면 ready = false 로 돌아가고 CameraView · MirrorView 가 종전 그림을 그린다.
 */
class LiveScene(private val act: Activity, private val root: ViewGroup, private val onCars: () -> Unit = {}, private val onState: () -> Unit) {
    var ready = false; private set
    var why = ""; private set
    val alive get() = web != null
    private var web: WebView? = null; private var sent: Scenario? = null; private var sentCar = ""; private var lastRects = ""; private var lastFrame = ""

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    fun start() {
        if (web != null) return
        try {
            val w = object : WebView(act) { @SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent) = false }   // 누름은 앱이 받는다
            w.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; w.isFocusable = false; w.setBackgroundColor(act.getColor(app.parkingcoach.R.color.bg))
            w.settings.apply { javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; textZoom = 100 }
            w.webChromeClient = object : WebChromeClient() { override fun onConsoleMessage(m: ConsoleMessage): Boolean { Log.i(TAG, "${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})"); return true } }
            w.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse {
                    val path = (req.url.path ?: "/").trimStart('/')
                    return try { if (req.url.host != HOST) throw SecurityException("밖 주소"); WebResourceResponse(mime(path), if (mime(path).startsWith("text/")) "utf-8" else null, if (path == "font/asta.ttf") act.resources.openRawResource(app.parkingcoach.R.font.asta_sans) else act.assets.open("site/$path")) }
                    catch (e: Exception) { WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream()) } }
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = req.url.host != HOST
                override fun onRenderProcessGone(view: WebView, d: RenderProcessGoneDetail): Boolean { fail("renderer"); return true }   // 처리하지 않으면 앱이 같이 죽는다
            }
            w.addJavascriptInterface(Host(), "SSOKHost"); web = w
            root.addView(w, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); w.loadUrl("https://$HOST/drive3d/live.html")
        } catch (e: Throwable) { fail("webview: ${e.message}") }
    }
    private inner class Host { @JavascriptInterface fun tell(k: String, v: String) { act.runOnUiThread { when (k) { "ready" -> if (web != null) { ready = true; onState() }; "fail" -> fail(v); "cars" -> if (ready) onCars(); "ms" -> Log.i(TAG, "프레임 간격 $v ms") } } } }
    private fun fail(w: String) { Log.w(TAG, "3D 끔: $w"); why = w; ready = false; web?.let { root.removeView(it); it.destroy() }; web = null; onState() }

    /** 자리: 화면 dp. 안 쓰는 쪽은 null */
    fun rects(cam: View?, mir: View?, top: View? = null, bg: String = "#%06X".format(act.getColor(app.parkingcoach.R.color.bg) and 0xFFFFFF)) { val w = web ?: return; val d = act.resources.displayMetrics.density; val o = IntArray(2); w.getLocationInWindow(o)
        fun r(v: View?): String { if (v == null || v.width == 0) return "null"; val p = IntArray(2); v.getLocationInWindow(p); return "[${(p[0] - o[0]) / d},${(p[1] - o[1]) / d},${v.width / d},${v.height / d}]" }
        val s = "{cam:${r(cam)},mir:${r(mir)},top:${r(top)},bg:'$bg'}"; if (s != lastRects) { lastRects = s; js("rects($s)") } }
    fun scene(sc: Scenario, car: String) { if (sc === sent && car + ParkDraw.paint == sentCar) return; if (web == null) return; sent = sc; sentCar = car + ParkDraw.paint; js("scene(${sceneJson(sc, car)})") }
    /** still = 멈춘 그림(미러 맞추기): 바뀔 때만 보낸다. 운전 중에는 깜빡이 · 비 때문에 늘 보낸다 */
    fun frame(f: String, still: Boolean = false) { if (still && f == lastFrame) return; lastFrame = f; js("frame($f)") }
    /** 멈춘 그림 한 장. scene = 새 장면(홈 미리보기) 또는 null(지금 장면). 3D 가 없으면 null 을 돌려준다 */
    fun still(scene: String?, pose: Pose?, steer: Double, w: Int, h: Int, light: Boolean, frame: DoubleArray?, done: (Bitmap?) -> Unit) { val v = web; if (v == null || !ready || w <= 0 || h <= 0) { done(null); return }
        val k = minOf(1.0, 1280.0 / w); val o = JSONObject().put("w", (w * k).toInt()).put("h", (h * k).toInt()).put("light", light).put("st", steer); scene?.let { o.put("scene", JSONObject(it)) }; frame?.let { o.put("fr", JSONArray(it.toList())) }; pose?.let { o.put("p", JSONArray(listOf(it.x, it.y, it.heading))) }
        v.evaluateJavascript("window.SSOKLive?SSOKLive.still($o):''") { s -> done(decode(s)) } }
    private fun js(call: String) { web?.evaluateJavascript("window.SSOKLive&&SSOKLive.$call", null) }
    /** 페이지가 뜨기 전에 보낸 값은 사라지므로 ready 전에는 같은 값도 다시 보낸다 */
    fun forget() { sent = null; lastRects = ""; lastFrame = "" }
    fun pause() { web?.onPause() }
    fun resume() { web?.onResume() }
    fun destroy() { web?.let { root.removeView(it); it.destroy() }; web = null; ready = false }

    companion object {
        /** evaluateJavascript 가 돌려준 "data:image/jpeg;base64,..." → 그림 */
        fun decode(s: String?): Bitmap? { val i = s?.indexOf("base64,") ?: -1; if (i < 0) return null; return try { val b = Base64.decode(s!!.substring(i + 7).trim('"').replace("\\/", "/"), Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size) } catch (e: Exception) { null } }
        const val HOST = "ssok.local"; private const val TAG = "SSOK-3D"
        private fun mime(p: String) = when (p.substringAfterLast('.', "").lowercase()) { "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; "webp" -> "image/webp"; "glb" -> "model/gltf-binary"; else -> "application/octet-stream" }
        private fun box(b: OBB) = JSONArray(listOf(b.c.x, b.c.y, b.heading, b.hx, b.hy))
        fun sceneJson(sc: Scenario, car: String): String = JSONObject().put("car", car).put("paint", ParkDraw.paint).put("kind", sc.kind.name.lowercase()).put("fwd", sc.forward).put("env", sc.env).put("slot", box(sc.slot)).put("bounds", box(sc.bounds))
            .put("start", JSONArray(listOf(sc.start.x, sc.start.y, sc.start.heading))).put("room", sc.room).put("fx", sc.formulaX).put("marks", JSONArray(sc.marks.map { box(it) }))
            .put("obs", JSONArray(sc.obstacles.map { JSONObject().put("b", box(it.box)).put("l", it.label).put("c", it.isCar).put("m", it.model).put("k", "#%06X".format(it.color and 0xFFFFFF)) })).toString()
        fun frameJson(s: GameSnapshot, steer: Double, guide: Boolean, stop: StopMark?, mir: MirrorView, top: TopView? = null, cam: CameraView? = null): String { val o = JSONObject()
            .put("p", JSONArray(listOf(s.pose.x, s.pose.y, s.pose.heading))).put("rev", s.reverse).put("ph", s.phase.name).put("v", s.v).put("st", steer).put("guide", guide)
            .put("side", mir.side).put("dip", mir.dip).put("blink", mir.blink).put("nobcw", mir.noBcw)
            mir.pitchDeg?.let { o.put("mp", it) }; mir.yawDeg?.let { o.put("my", it) }; stop?.let { o.put("stop", JSONArray(listOfNotNull(it.x, it.y, it.h))) }
            s.hazard?.let { h -> o.put("hz", JSONObject().put("t", h.type.name.lowercase()).put("p", JSONArray(listOf(h.pos.x, h.pos.y))).put("d", JSONArray(listOf(h.vel.x, h.vel.y))).put("r", h.type.r).put("h", h.type.height).put("s", h.wasStopped).put("w", h.pauseLeft).put("c", h.crossed).put("b", h.bowT).put("x", h.hitT)) }
            cam?.let { if (it.lookYaw != 0.0 || it.lookPitch != 0.0) o.put("lk", JSONArray(listOf(it.lookYaw, it.lookPitch))) }
            top?.let { t -> val f = t.range() ?: return@let; o.put("tf", JSONArray(f.toList())).put("tg", t.guide).put("tb", t.blink).put("tl", t.light()) }
            return o.toString() }
    }
}
