package app.parkingcoach.render

import android.content.Context
import app.parkingcoach.R
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * 기어 블록(PM 2026-10-27 그림, 시안 .gblock): 세로 블록에 D(위) · N · R(아래), 현재 단만 흰 글자, 널링 질감. 위·아래 버튼(레이아웃 gUp/gDn)이 step(±1),
 * 블록을 끌어도 한 단씩(디텐트 26dp), 글자를 누르면 그 단. 방향은 현대 컬럼식(투싼 2025 매뉴얼: 위로 D · 아래로 R)과 같다.
 * 시뮬·실차 모두 이 레버로 기어를 바꾼다(PM 2026-11-03). locked 는 남겨 둔 잠금 장치(지금은 쓰지 않음).
 */
class StalkView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var gear = "N"; private set
    var locked = false
    var onGear: ((String) -> Unit)? = null
    var onLockedTouch: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private var dragY = 0f; private var dragging = false; private var moved = 0
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG); private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private val rect = RectF()
    private val GP = listOf("D" to 1f / 6, "N" to 0.5f, "R" to 5f / 6)
    private val GV = mapOf("D" to 1, "N" to 0, "R" to -1); private val VG = listOf("R", "N", "D")

    fun set(g: String) { if (g != gear) { gear = g; invalidate() } }
    fun select(g: String) { if (locked) { onLockedTouch?.invoke(); return }; onGear?.invoke(g) }
    /** +1 = D 쪽 한 단, -1 = R 쪽 한 단 */
    fun step(dir: Int) { if (locked) { onLockedTouch?.invoke(); return }; val cur = GV[gear] ?: 0; val nxt = (cur + dir).coerceIn(-1, 1); if (nxt != cur) select(VG[nxt + 1]) }
    private fun gearAt(y: Float) = if (y < height * 0.38f) "D" else if (y > height * 0.62f) "R" else "N"

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (locked) { onLockedTouch?.invoke(); return true }; dragging = true; dragY = e.y; moved = 0; parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_MOVE -> { if (!dragging) return false; val dy = e.y - dragY; if (abs(dy) >= 26 * d) { step(if (dy < 0) 1 else -1); dragY = e.y; moved++ }; return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!dragging) return false; dragging = false
                if (e.actionMasked == MotionEvent.ACTION_UP && moved == 0) { select(gearAt(e.y)); performClick() }; return true }
        }
        return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        // 웹 .dv-gear 와 같은 꼴: 판 위에 글자 셋, 지금 단만 채운 면
        pText.textSize = minOf(36 * d, H * 0.24f)
        for ((k, t) in GP) { val on = k == gear
            if (on) { rect.set(0f, H * (t - 1f / 6), W, H * (t + 1f / 6)); pFill.color = context.getColor(R.color.ink); c.drawRoundRect(rect, 24 * d, 24 * d, pFill) }
            pText.color = context.getColor(if (on) R.color.inkFg else R.color.fg3); c.drawText(k, W / 2, H * t + pText.textSize * 0.35f, pText) }
    }
}
