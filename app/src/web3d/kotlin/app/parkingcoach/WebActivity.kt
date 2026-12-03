package app.parkingcoach

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.parkingcoach.vehicle.PleosVehicleSource
import app.parkingcoach.vehicle.VehicleInputSource
import app.parkingcoach.vehicle.VehicleState

/**
 * 시험판: 새 화면(site/drive3d — 새 배치 + 3D 장면)을 앱에 넣을 수 있는지 본다.
 *  - 화면: APK 안의 site/ 를 https://ssok.local/ 로 내어 준다(모듈 스크립트·fetch 가 file:// 에서는 막히므로).
 *  - 차 신호: Pleos Vehicle SDK(핸들 각도 · 브레이크 · 비상등)를 화면의 __ssokIn 으로 넘긴다. 기어 D·R 은 화면 레버(PM 2026-11-03).
 *  - 볼 것: 3D 가 켜지는지(왼쪽 위 숫자 = 한 장 그리는 ms), 끊기지 않는지, 핸들·브레이크가 따라오는지, 소리.
 */
class WebActivity : Activity() {
    private lateinit var web: WebView
    private var source: VehicleInputSource? = null
    private var last = VehicleState()
    private var ready = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this); web.setBackgroundColor(Color.BLACK); setContentView(web)
        web.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        web.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false; useWideViewPort = true; loadWithOverviewMode = true }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean { Log.i("SSOK-WEB", "${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})"); return true }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url; if (u.host != HOST) return null
                var path = (u.path ?: "/").trimStart('/'); if (path.isEmpty() || path.endsWith("/")) path += "index.html"
                return try { WebResourceResponse(mime(path), if (mime(path).startsWith("text/") || path.endsWith(".json") || path.endsWith(".webmanifest")) "utf-8" else null, assets.open("site/$path")) }
                catch (e: Exception) { WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream()) }
            }
            override fun onPageFinished(view: WebView, url: String) { view.evaluateJavascript(BRIDGE, null); ready = true; send(last, true) }
        }
        web.loadUrl("https://$HOST/drive3d/drive.html?real")
    }

    override fun onResume() {
        super.onResume()
        if (source == null && PleosVehicleSource.isAvailable(this)) source = PleosVehicleSource(this)
        source?.start { s -> runOnUiThread { send(s, false) } }
        web.onResume()
    }
    override fun onPause() { source?.stop(); web.onPause(); super.onPause() }
    override fun onDestroy() { web.destroy(); super.onDestroy() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { if (web.canGoBack()) web.goBack() else super.onBackPressed() }

    /** 바뀐 값만 넘긴다(핸들은 0.5° 넘게 바뀌면) */
    private fun send(s: VehicleState, force: Boolean) {
        val p = last; last = s; if (!ready) return
        val sb = StringBuilder()
        if (force || kotlin.math.abs(s.steeringDeg - p.steeringDeg) >= 0.5f) sb.append("steer:${s.steeringDeg},")
        if (force || s.brake != p.brake) sb.append("brake:${s.brake},")
        if (s.hazardFromCar && (force || s.hazardLights != p.hazardLights)) sb.append("haz:${s.hazardLights},")
        if (force || s.connected != p.connected) sb.append("car:${s.connected},")
        if (sb.isNotEmpty()) web.evaluateJavascript("window.__ssokIn&&__ssokIn({$sb})", null)
    }

    private fun mime(p: String) = when (p.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html"; "js", "mjs" -> "text/javascript"; "css" -> "text/css"; "json" -> "application/json"; "webmanifest" -> "application/manifest+json"
        "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"
        "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"; "glb" -> "model/gltf-binary"; "woff2" -> "font/woff2"
        else -> "application/octet-stream"
    }

    companion object {
        const val HOST = "ssok.local"
        /** 화면 쪽 받는 곳: 핸들 각도는 그대로, 브레이크는 밟음/뗌, 비상등은 차에서 읽힐 때만. 왼쪽 위에 3D 상태를 작게 적는다(시험판 전용) */
        const val BRIDGE = """(function(){ if (window.__ssokIn) return;
  window.__ssokIn = function(v){ var S = window.__ssok; if (!S) return;
    if (v.steer !== undefined) S.steer = Math.max(-540, Math.min(540, v.steer));
    if (v.brake !== undefined && typeof setBrake === 'function') setBrake(!!v.brake);
    if (v.haz !== undefined && typeof setHaz === 'function') setHaz(!!v.haz);
    if (v.car !== undefined) window.__ssokCar = !!v.car; };
  var t = document.createElement('div'); t.style.cssText = 'position:fixed;left:4px;top:4px;z-index:99999;font:12px monospace;color:#0f0;background:rgba(0,0,0,.6);padding:2px 6px;border-radius:4px;pointer-events:none'; document.body.appendChild(t);
  var f0 = 0, m0 = 0; setInterval(function(){ var g = window.SSOK_3D || {}; var df = (g.frames||0) - f0, dm = (g.ms||0) - m0; f0 = g.frames||0; m0 = g.ms||0;
    t.textContent = (g.ready ? '3D on ' + (df ? (dm/df).toFixed(1) + ' ms x' + df + '/s' : 'idle') : g.failed ? '3D off: ' + (g.why||'') : '3D loading') + (window.__ssokCar ? ' | car' : ' | no car'); }, 1000); })();"""
    }
}
