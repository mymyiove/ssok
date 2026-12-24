package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.parkingcoach.R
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
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG); private val clip = Path()
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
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

    /** 웹 .dv-pedal 과 같은 판: 밟은 만큼 왼쪽부터 짙어지고, 정지선(60%)은 세로 줄. 글자 = '브레이크' + 밟은 정도 */
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val d = resources.displayMetrics.density; val on = depth >= 0.6; val r = 32 * d; val fg = context.getColor(R.color.fg)
        fun a(k: Double) = (fg and 0xFFFFFF) or ((k * 255).toInt() shl 24)
        clip.reset(); rect.set(0f, 0f, W, H); clip.addRoundRect(rect, r, r, Path.Direction.CW)
        pFill.color = context.getColor(R.color.plate); c.drawPath(clip, pFill)
        if (depth > 0) { c.save(); c.clipPath(clip); pFill.color = a(if (on) 0.18 else 0.10); c.drawRect(0f, 0f, (W * depth).toFloat(), H, pFill); c.restore() }
        if (interactive) { pFill.color = a(0.68); c.drawRect(W * 0.6f, 20 * d, W * 0.6f + 3 * d, H - 20 * d, pFill) }
        pText.color = fg; pText.textSize = 24 * d; val y = H / 2 + pText.textSize * 0.35f
        if (interactive) { pText.textAlign = Paint.Align.LEFT; c.drawText("브레이크", 24 * d, y, pText); pText.textAlign = Paint.Align.RIGHT; c.drawText("${Math.round(depth * 100)}%", W - 20 * d, y, pText) }
        else { pText.textAlign = Paint.Align.CENTER; c.drawText(if (on) "브레이크 밟음" else "브레이크", W / 2, y, pText) }
    }
}
