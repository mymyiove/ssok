package app.parkingcoach.render

import kotlin.math.hypot
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 브레이크 = 아래 띠 오른쪽 끝에 세로로 선 고무 페달(PM 2026-12-28 "실제처럼 세로로"). 끌면 그 높이가 세기(아래 살살 · 위 세게) —
 * 60% 정지선 아래는 누르는 동안만, 정지선을 넘겨 밟고 떼면 멈춘 채 고정(오토홀드), 톡 치면 밟음과 뗌이 번갈아. 채움이 아래부터 밝아지고 글자는 가운데 두 줄.
 * 시뮬 모드 전용. 실차에서는 브레이크 페달 신호를 받아 밟음/뗌만 표시한다(interactive = false).
 */
class BrakeBarView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var depth = 1.0; private set
    var latch = true; private set
    var interactive = true
    var onChange: ((Double) -> Unit)? = null
    var onTouchStart: (() -> Unit)? = null
    private var hold = false; private var downX = 0f; private var downY = 0f; private var was = false; private var drag = false   // 톡 = 밟음 · 뗌이 번갈아, 끌면 그 자리가 세기(웹과 같다)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG); private val clip = Path()
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold(context) }
    private val rect = RectF()

    fun set(d: Double, latched: Boolean) { depth = d.coerceIn(0.0, 1.0); latch = latched && depth >= 0.6; invalidate(); onChange?.invoke(depth) }
    private fun at(y: Float) = ((height - 10f - y) / (height - 20f)).toDouble().coerceIn(0.0, 1.0)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { onTouchStart?.invoke(); hold = true; parent?.requestDisallowInterceptTouchEvent(true); downX = e.x; downY = e.y; was = depth >= 0.6; drag = false; if (!was) set(1.0, false); return true }
            MotionEvent.ACTION_MOVE -> { if (hold) { if (hypot(e.x - downX, e.y - downY) > 16 * resources.displayMetrics.density) drag = true; if (drag) set(at(e.y), false) }; return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!hold) return false; hold = false; if (if (drag) depth >= 0.6 else !was) set(1.0, true) else set(0.0, false); return true }
        }
        return false
    }

    /** 웹 .dv-pedal 과 같다: 고무 페달 사진 위에 밟은 만큼 밝아지고, 글자 = '브레이크 100%' */
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val d = resources.displayMetrics.density; val on = depth >= 0.6
        Part.draw(c, "pedal_v", 0f, 0f, W, H, 26 * d)
        if (depth > 0) { clip.reset(); rect.set(4 * d, 4 * d, W - 4 * d, H - 4 * d); clip.addRoundRect(rect, 22 * d, 22 * d, Path.Direction.CW); c.save(); c.clipPath(clip); pFill.color = Scene.rgba(255, 255, 255, if (on) 0.16 else 0.10); c.drawRect(0f, (H * (1 - depth)).toFloat(), W, H, pFill); c.restore() }
        pText.color = Part.WHITE; pText.textSize = 24 * d; pText.textAlign = Paint.Align.CENTER
        val sub = if (interactive) (if (depth > 0) "${Math.round(depth * 100)}%" else null) else if (on) "밟음" else null
        if (sub == null) c.drawText("브레이크", W / 2, H / 2 + 8.4f * d, pText) else { c.drawText("브레이크", W / 2, H / 2 - 7.6f * d, pText); c.drawText(sub, W / 2, H / 2 + 24.4f * d, pText) }
    }
    init { Sprites.attach(this) }
}
