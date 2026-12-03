package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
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
        val r = 14 * d; rect.set(0f, 0f, W, H)
        // 새 디자인(2026-12-03): 홈 없는 판 위에 D · N · R, 지금 기어만 흰 면 + 검은 글자(웹 시안과 같다)
        pText.textSize = minOf(36 * d, H * 0.24f); pText.clearShadowLayer()
        for ((k, t) in listOf("D" to 1f / 6, "N" to 0.5f, "R" to 5f / 6)) { val on = k == gear
            if (on) { rect.set(0f, H * (t - 1f / 6) + 2 * d, W, H * (t + 1f / 6) - 2 * d); pFill.shader = null; pFill.style = Paint.Style.FILL; pFill.color = Color.WHITE; c.drawRoundRect(rect, 20 * d, 20 * d, pFill) }
            pText.color = if (on) Color.rgb(19, 20, 23) else Scene.rgba(255, 255, 255, 0.64)
            c.drawText(k, W / 2, H * t + pText.textSize * 0.35f, pText) }
        pText.clearShadowLayer()
    }
}
