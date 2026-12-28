package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.roundToInt

/** 클러스터에 보일 값 한 벌(프레임마다 MainActivity 가 채운다). gear 는 가상 기어(P R N D), realP = 실차 기어가 P 인가 */
data class ClusterData(val kmh: Double = 0.0, val gear: String = "P", val realP: Boolean = true, val sigL: Boolean = false, val sigR: Boolean = false,
                       val brakeD: Double = 1.0, val latch: Boolean = true, val steer: Double = 0.0, val elapsed: Double = 0.0, val hits: Int = 0, val src: String = "sim", val msg: String = "")

/**
 * 계기판(웹 .dv-clu, PM 2026-12-28): 핸들 뒤에 있어 핸들 살 사이로 보인다. 깜빡이 · 속도 한 줄. 핸들을 돌리면 가려져도 된다.
 * 핸들 칸(280)을 1 로 본 비율로 그린다. 안내 말(msg)은 여기 그리지 않고 카메라 위에 띄운다(MainActivity 의 toast).
 */
class ClusterView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var data = ClusterData(); private set
    fun set(d: ClusterData) { if (d == data) return; data = d; invalidate() }
    private val pBg = Paint(Paint.ANTI_ALIAS_FLAG); private val pGreen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(53, 208, 122) }
    private val pNum = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Fonts.bold(context) }
    private val pUnit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 0.78); textAlign = Paint.Align.CENTER; typeface = Fonts.med(context) }
    private val shape = Path(); private val arrow = Path(); private val rect = RectF()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { val k = w / 280f; val r = 120 * k; val r2 = 20 * k
        rect.set(w * .07f, h * .05f, w * .93f, h * .52f); shape.reset(); shape.addRoundRect(rect, floatArrayOf(r, r, r, r, r2, r2, r2, r2), Path.Direction.CW)
        pBg.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, intArrayOf(Color.rgb(45, 46, 48), Color.rgb(11, 12, 14), Color.rgb(11, 12, 14)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        pNum.textSize = 40 * k; pUnit.textSize = 24 * k }
    private fun tick(c: Canvas, x: Float, y: Float, k: Float, dir: Int) { val s = 28 * k; arrow.reset()   // dir -1 = 왼쪽
        fun px(f: Float) = x + dir * (.5f - f) * s
        arrow.moveTo(px(0f), y); arrow.lineTo(px(.55f), y - s / 2); arrow.lineTo(px(.55f), y - .22f * s); arrow.lineTo(px(1f), y - .22f * s); arrow.lineTo(px(1f), y + .22f * s); arrow.lineTo(px(.55f), y + .22f * s); arrow.lineTo(px(.55f), y + s / 2); arrow.close(); c.drawPath(arrow, pGreen) }
    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); if (W <= 0 || height <= 0) return; val k = W / 280f; val m = W / 2
        c.drawPath(shape, pBg); val y = 49 * k
        if (data.sigL) tick(c, m - 47 * k, y, k, -1); if (data.sigR) tick(c, m + 47 * k, y, k, 1)
        c.drawText(data.kmh.roundToInt().toString(), m, y + 14 * k, pNum); c.drawText("km/h", m, y + 38 * k, pUnit)
    }
}
