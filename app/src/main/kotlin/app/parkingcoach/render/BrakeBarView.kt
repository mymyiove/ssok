package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 브레이크 = 핸들 아래 가로로 넓은 고무 페달 패드(PM 2026-10-26 '가로로 긴 모양', 시안 .pedal). 누른 자리가 강도(왼쪽 살살 · 오른쪽 세게, PM 2026-10-25) —
 * 60% 정지선 아래는 누르는 동안만, 정지선을 넘겨 밟고 떼면 멈춘 채 고정(오토홀드), 왼쪽을 톡 치면 풀림. 채움이 왼쪽부터 밝아지고 글자는 가운데.
 * 시뮬 모드 전용. 실차에서는 브레이크 페달 신호를 받아 밟음/뗌만 표시한다(interactive = false).
 */
class BrakeBarView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var depth = 1.0; private set
    var latch = true; private set
    var interactive = true
    var onChange: ((Double) -> Unit)? = null
    var onTouchStart: (() -> Unit)? = null
    private var hold = false
    private val pPad = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 29, 34) }
    private val pEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 0.22) }
    private val pStop = Paint().apply { color = Scene.rgba(255, 255, 255, 0.35) }
    private val pSym = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pRidge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 0.14) }
    private val pOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Scene.rgba(255, 90, 90, 0.55) }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true; color = Color.WHITE; setShadowLayer(2f, 0f, 1f, Scene.rgba(0, 0, 0, 0.6)) }
    private val rect = RectF()

    fun set(d: Double, latched: Boolean) { depth = d.coerceIn(0.0, 1.0); latch = latched && depth >= 0.6; invalidate(); onChange?.invoke(depth) }
    private fun at(x: Float) = ((x - 10f) / (width - 20f)).toDouble().coerceIn(0.0, 1.0)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { onTouchStart?.invoke(); hold = true; parent?.requestDisallowInterceptTouchEvent(true); set(at(e.x), false); return true }
            MotionEvent.ACTION_MOVE -> { if (hold) set(at(e.x), false); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!hold) return false; hold = false; if (depth >= 0.6) set(1.0, true) else set(0.0, false); return true }
        }
        return false
    }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val d = resources.displayMetrics.density; val on = depth >= 0.6; val r = 22 * d
        // 실물 페달 꼴(PM 2026-12-04 "핸들처럼 진짜 같이"): 금속 테(위 밝고 아래 어둡게) 안에 고무 패드 — 가로 홈 · 위 안쪽 그림자. 밟은 만큼 패드가 밝아지고, 정지선(60%)은 흰 줄
        rect.set(0f, 0f, W, H); pPad.shader = LinearGradient(0f, 0f, 0f, H, Color.rgb(96, 102, 114), Color.rgb(38, 41, 48), Shader.TileMode.CLAMP); c.drawRoundRect(rect, r, r, pPad); pPad.shader = null
        val m = 5 * d; rect.set(m, m, W - m, H - m); pPad.color = Color.rgb(24, 26, 30); c.drawRoundRect(rect, r - m, r - m, pPad)
        c.save(); c.clipRect(rect); var y = rect.top + 5 * d
        while (y < rect.bottom - 3 * d) { pRidge.color = Scene.rgba(255, 255, 255, 0.08); c.drawRect(rect.left, y, rect.right, y + 2 * d, pRidge); pRidge.color = Scene.rgba(0, 0, 0, 0.35); c.drawRect(rect.left, y + 2 * d, rect.right, y + 4 * d, pRidge); y += 10 * d }
        val fw = (W * depth).toFloat(); if (fw > 0) { pFill.shader = null; pFill.color = Scene.rgba(255, 255, 255, if (on) 0.16 else 0.09); c.drawRect(0f, 0f, fw, H, pFill) }
        pEdge.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, intArrayOf(Scene.rgba(0, 0, 0, 0.55), Color.TRANSPARENT, Color.TRANSPARENT, Scene.rgba(0, 0, 0, 0.35)), floatArrayOf(0f, 0.22f, 0.85f, 1f), Shader.TileMode.CLAMP); c.drawRect(rect, pEdge); pEdge.shader = null
        c.restore()
        if (interactive) { pStop.color = Scene.rgba(255, 255, 255, 0.7); c.drawRect(W * 0.6f, 20 * d, W * 0.6f + 3 * d, H - 20 * d, pStop) }
        // 'BRAKE' 한 낱말만: 뗐을 때는 흐리게, 밟으면 또렷하게(판도 밝아진다). 경고등 그림은 '브레이크 고장' 표시라 쓰지 않는다(PM 2026-12-04)
        pText.textSize = 26 * d; pText.isFakeBoldText = true; pText.setShadowLayer(3f, 0f, 2f, Scene.rgba(0, 0, 0, 0.8)); pText.color = if (on) Color.WHITE else Scene.rgba(255, 255, 255, 0.38)
        if (interactive) { pText.textAlign = Paint.Align.LEFT; c.drawText("BRAKE", 24 * d, H / 2 + pText.textSize * 0.35f, pText) } else { pText.textAlign = Paint.Align.CENTER; c.drawText("BRAKE", W / 2, H / 2 + pText.textSize * 0.35f, pText) }
        pText.color = Color.WHITE
        if (interactive && depth > 0) { pText.textSize = 24 * d; pText.isFakeBoldText = true; pText.textAlign = Paint.Align.RIGHT; c.drawText("${Math.round(depth * 100)}%", W - 20 * d, H / 2 + pText.textSize * 0.35f, pText); pText.textAlign = Paint.Align.CENTER }
    }
}
