package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * 기어 블록(웹 .dv-gear): 신형 그랜저 · 투싼 · 아반떼의 레버 표시 그대로 ▲ R N D ▼(PM 2026-12-28), 현재 단만 흰 칸.
 * 블록을 끌면 한 단씩(디텐트 26dp, 위 = R 쪽), 화살표나 글자를 누르면 그 단.
 * 시뮬·실차 모두 이 레버로 기어를 바꾼다(PM 2026-11-03). locked 는 남겨 둔 잠금 장치(지금은 쓰지 않음).
 */
class StalkView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var gear = "N"; private set
    var locked = false
    var onGear: ((String) -> Unit)? = null
    var onLockedTouch: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private var dragY = 0f; private var dragging = false; private var moved = 0
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG); private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.bold(context) }
    private val rect = RectF()
    private val KS = listOf("R", "N", "D")
    init { Sprites.attach(this) }
    private val GV = mapOf("D" to 1, "N" to 0, "R" to -1); private val VG = listOf("R", "N", "D")

    fun set(g: String) { if (g != gear) { gear = g; invalidate() } }
    fun select(g: String) { if (locked) { onLockedTouch?.invoke(); return }; onGear?.invoke(g) }
    /** +1 = D 쪽 한 단, -1 = R 쪽 한 단 */
    fun step(dir: Int) { if (locked) { onLockedTouch?.invoke(); return }; val cur = GV[gear] ?: 0; val nxt = (cur + dir).coerceIn(-1, 1); if (nxt != cur) select(VG[nxt + 1]) }
    private fun gearAt(y: Float) = if (y < height * 0.38f) "R" else if (y > height * 0.62f) "D" else "N"

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (locked) { onLockedTouch?.invoke(); return true }; dragging = true; dragY = e.y; moved = 0; parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_MOVE -> { if (!dragging) return false; val dy = e.y - dragY; if (abs(dy) >= 26 * d) { step(if (dy < 0) -1 else 1); dragY = e.y; moved++ }; return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!dragging) return false; dragging = false
                if (e.actionMasked == MotionEvent.ACTION_UP && moved == 0) { select(gearAt(e.y)); performClick() }; return true }
        }
        return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    /** 지금 넣을 단(안내가 가리키는 것)에 파란 테두리 — 웹 .want 와 같다 */
    var want = ""; set(v) { if (v != field) { field = v; invalidate() } }
    private val pRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * d }
    private val pTri = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(153, 255, 255, 255); strokeJoin = Paint.Join.ROUND; style = Paint.Style.FILL_AND_STROKE }; private val tp = android.graphics.Path()
    /** ▲(s = 1) · ▼(s = -1): 웹 .ga 와 같은 크기(27 × 15) */
    private fun tri(c: Canvas, x: Float, y: Float, k: Float, s: Float) { pTri.strokeWidth = 3 * k; tp.reset(); tp.moveTo(x, y - 6 * k * s); tp.lineTo(x + 12 * k, y + 6 * k * s); tp.lineTo(x - 12 * k, y + 6 * k * s); tp.close(); c.drawPath(tp, pTri) }
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        // 웹 .dv-gear 와 같다: 검은 유리 부품 위에 ▲ R N D ▼, 지금 단만 켜진 흰 칸
        Part.draw(c, "gear", 0f, 0f, W, H, 26 * d); val k0 = H / 280f; val x0 = (W - 88 * k0) / 2; pText.textSize = 40 * k0; tri(c, W / 2, 21 * k0, k0, 1f); tri(c, W / 2, H - 21 * k0, k0, -1f)
        for ((i, k) in KS.withIndex()) { val on = k == gear; val cy = (71 + 69 * i) * k0; rect.set(x0, cy - 33 * k0, W - x0, cy + 33 * k0)
            if (on) { pFill.color = Part.LIT; c.drawRoundRect(rect, 16 * k0, 16 * k0, pFill) } else if (k == want) { rect.inset(2 * d, 2 * d); pRing.color = Part.RING; c.drawRoundRect(rect, 14 * k0, 14 * k0, pRing) }
            pText.color = if (on) Part.INK else if (k == want) Part.WHITE else Part.DIM; c.drawText(k, W / 2, cy + pText.textSize * 0.35f, pText) }
    }
}
