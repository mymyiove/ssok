package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import app.parkingcoach.sim.Kind
import app.parkingcoach.sim.Neigh
import app.parkingcoach.sim.Side
import app.parkingcoach.sim.StageOpt

/** 스테이지 아이콘(PM 2026-10-28 "글뿐이라 싫다 — 아이콘으로"): 위에서 본 작은 그림 = 방식 + 옆 차 + 기둥. 시안 index.html stgIcon 과 같은 좌표(44×30). */
class StageIconView(ctx: Context, private val st: StageOpt, private val ink: Int, sel: Boolean = false) : View(ctx) {
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val r = RectF()
    private val accent = ctx.getColor(if (sel) app.parkingcoach.R.color.accentSel else app.parkingcoach.R.color.accentT); private val bg = ctx.getColor(app.parkingcoach.R.color.bg)

    override fun onMeasure(w: Int, h: Int) { val d = resources.displayMetrics.density; setMeasuredDimension((40 * d).toInt(), (28 * d).toInt()) }

    private fun car(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, alpha: Int, front: Char, rot: Float) {
        c.save(); if (rot != 0f) c.rotate(rot, x + w / 2, y + h / 2)
        pFill.color = color; pFill.alpha = alpha; r.set(x, y, x + w, y + h); c.drawRoundRect(r, 2f, 2f, pFill)
        pFill.color = bg; pFill.alpha = 255   // 어두운 화면의 밝은 파랑 위 흰색은 2.5:1
        when (front) { 't' -> r.set(x + 1.5f, y + 1.5f, x + w - 1.5f, y + 3.7f); 'b' -> r.set(x + 1.5f, y + h - 3.7f, x + w - 1.5f, y + h - 1.5f); 'r' -> r.set(x + w - 3.7f, y + 1.5f, x + w - 1.5f, y + h - 1.5f); else -> r.setEmpty() }
        if (!r.isEmpty) c.drawRoundRect(r, 1f, 1f, pFill)
        c.restore()
    }

    private fun line(c: Canvas, path: String, w: Float, a: Float) { pLine.color = ink; pLine.alpha = (a * 255).toInt(); pLine.strokeWidth = w
        val p = Path(); val t = path.trim().split(Regex("\\s+")); var i = 0
        while (i < t.size) { val m = t[i]; val x = t[i + 1].toFloat(); val y = t[i + 2].toFloat(); if (m == "M") p.moveTo(x, y) else p.lineTo(x, y); i += 3 }
        c.drawPath(p, pLine) }

    override fun onDraw(c: Canvas) {
        val s = width / 44f; c.save(); c.scale(s, height / 30f)
        if (st.side == Side.L) { c.scale(-1f, 1f, 22f, 15f) }
        val cars = st.neighbors != Neigh.NONE; val pil = st.neighbors == Neigh.PILLAR; val gA = (0.35f * 255).toInt()
        when (st.kind) {
            Kind.PARALLEL -> { c.translate(0f, -5f)   // 다른 아이콘과 가운데를 맞춘다
                line(c, "M 1 27 L 43 27", 1.8f, .7f); line(c, "M 15 12 L 15 27 M 29 12 L 29 27", 1.4f, .6f)
                if (cars) { car(c, 1f, 14f, 13f, 11f, ink, gA, ' ', 0f); car(c, 30f, 14f, 13f, 11f, ink, gA, ' ', 0f) }
                car(c, 15.5f, 14f, 13f, 11f, accent, 255, 'r', 0f)
            }
            Kind.ANGLED -> {
                line(c, "M 1 3 L 11 27 M 12 3 L 22 27 M 23 3 L 33 27 M 34 3 L 44 27", 1.4f, .7f)
                if (cars) { car(c, 3.5f, 7f, 6f, 15f, ink, gA, ' ', -22.6f); car(c, 25.5f, 7f, 6f, 15f, ink, gA, ' ', -22.6f) }
                car(c, 14.5f, 7f, 6f, 15f, accent, 255, 'b', -22.6f)
            }
            else -> {
                line(c, "M 4 3 L 4 27 L 40 27 L 40 3 M 16 3 L 16 27 M 28 3 L 28 27", 1.4f, .7f)
                if (cars) { car(c, 6f, 8f, 8f, 15f, ink, gA, ' ', 0f); car(c, 30f, 8f, 8f, 15f, ink, gA, ' ', 0f) }
                if (pil) { pFill.color = ink; pFill.alpha = 255; r.set(13.5f, 24f, 18.5f, 29f); c.drawRoundRect(r, 1f, 1f, pFill); r.set(25.5f, 24f, 30.5f, 29f); c.drawRoundRect(r, 1f, 1f, pFill) }
                car(c, 18f, 8f, 8f, 15f, accent, 255, if (st.kind == Kind.PERP_REV) 't' else 'b', 0f)   // 어라운드뷰와 같은 방향: 칸 입구가 위
            }
        }
        c.restore()
    }
}
