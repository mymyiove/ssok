package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** 주차 거리 경고(현대 PDW 꼴, 시안 .pdw 2026-10-27): 작은 차 위에 호 세 개. level 0~3 = 가까울수록 많이·빨갛게(종전 막대 세 개는 ≡ 메뉴처럼 보였다) */
class PdwView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private var level = 0
    fun set(lv: Int) { if (lv != level) { level = lv; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val pCar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 1.0) }
    private val pBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(19, 20, 23, 0.92) }
    private val rect = RectF()
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); if (W <= 0 || level == 0) return; val d = resources.displayMetrics.density; val H = height - 5 * d   // 가까울 때만 뜬다(웹과 같다)
        rect.set(0f, 0f, W, height.toFloat()); c.drawRoundRect(rect, 16 * d, 16 * d, pBg)   // 흰 보닛 위에서도 보이게 어두운 판
        rect.set(W / 2 - 5 * d, H - 6 * d, W / 2 + 5 * d, H); c.drawRoundRect(rect, 2 * d, 2 * d, pCar)
        p.strokeWidth = 3 * d
        for (k in 1..3) { val r = (4 + k * 5.5f) * d; val cy = H - 8 * d - (k - 1) * 1.5f * d
            p.color = if (k <= level) Scene.PDW_COL[level] else Scene.rgba(255, 255, 255, 0.4)
            rect.set(W / 2 - r, cy - r, W / 2 + r, cy + r); c.drawArc(rect, 200f, 140f, false, p) }
    }
}
