package app.parkingcoach.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 타기 전 준비(시안 prep.js · drawPrep 과 같은 사진 · 같은 규칙): 같은 자리에서 찍은 운전석 사진을 단계별로 갈아 끼운다.
 * 의자 0(핸들에 닿음) ~ 4(너무 멂), 핸들 0(낮음) ~ 2(높음). 알맞은 자리는 의자 2 · 핸들 1(같은 사진). 룸미러는 유리 자리가 뚫린 사진 아래로 뒷모습을 움직인다.
 */
class PrepView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var seat = 4.0; var wheel = 0.0; var mx = 22.0; var my = -14.0
    /** "seat" · "wheel" · "room" */
    var tab = "seat"; set(v) { field = v; last = null; prev = null; preload(); invalidate() }
    var onChange: (() -> Unit)? = null
    val seatStep get() = Math.round(seat).toInt(); val wheelStep get() = Math.round(wheel).toInt()
    val roomOk get() = abs(mx) < 9 && abs(my) < 7

    private var drag: DoubleArray? = null; private var last: String? = null; private var prev: String? = null; private var t0 = 0L; private var boxW = 0f; private var boxH = 0f
    private val pB = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val dst = RectF()
    private val pT = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.med(context) }
    init { Sprites.attach(this) }

    private fun img(n: String): Bitmap? = Sprites.load("prep:$n", "preview/prep/$n.webp")
    private fun preload() { for (n in names()) img(n) }
    private fun names() = when (tab) { "room" -> listOf("room", "back"); "wheel" -> listOf("wheel0", "seat2", "wheel2"); else -> (0..4).map { "seat$it" } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); drag = doubleArrayOf(e.x.toDouble(), e.y.toDouble(), mx, my, seat, wheel); return true }
            MotionEvent.ACTION_MOVE -> { val d = drag ?: return false; val dx = e.x - d[0]; val dy = e.y - d[1]; val bw = if (boxW > 0) boxW else width.toFloat(); val bh = if (boxH > 0) boxH else height.toFloat()
                when (tab) { "room" -> { mx = (d[2] + dx / width * 130).coerceIn(-40.0, 40.0); my = (d[3] + dy / height * 90).coerceIn(-30.0, 30.0) }
                    "wheel" -> wheel = (d[5] - dy / (bh * 0.06)).coerceIn(0.0, 2.0)
                    else -> seat = (d[4] + dx / (bw * 0.033)).coerceIn(0.0, 4.0) }
                invalidate(); onChange?.invoke(); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (drag == null) return false; drag = null; seat = seatStep.toDouble(); wheel = wheelStep.toDouble(); invalidate(); onChange?.invoke(); performClick(); return true }
        }
        return false
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    /** 화면을 꽉 채우되 (fx, fy) 가 가운데에 오게. vw = 사진에서 꼭 보여야 하는 폭 */
    private fun cover(im: Bitmap, fx: Float, fy: Float, vw: Float) { val W = width.toFloat(); val H = height.toFloat(); val k = max(W / (im.width * vw), H / im.height); val w = im.width * k; val h = im.height * k
        val x = min(0f, max(W - w, W / 2 - fx * w)); val y = min(0f, max(H - h, H / 2 - fy * h)); dst.set(x, y, x + w, y + h) }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat(); if (W <= 0 || H <= 0) return
        val dark = Scene.night(context); c.drawColor(if (dark) Color.rgb(29, 30, 33) else Color.rgb(247, 248, 250))
        if (names().any { img(it) == null }) { val bad = names().any { Sprites.state("prep:$it") == Sprites.State.FAILED }
            pT.textSize = 24 * resources.displayMetrics.scaledDensity; pT.color = if (dark) Color.rgb(199, 201, 206) else Color.rgb(104, 106, 114); c.drawText(if (bad) "그림을 불러오지 못했어요" else "운전석을 준비하고 있어요", W / 2, H / 2, pT); return }
        if (tab == "room") { drawRoom(c, W, H); return }
        val n = if (tab == "seat") "seat$seatStep" else listOf("wheel0", "seat2", "wheel2")[wheelStep]; val now = SystemClock.uptimeMillis()
        if (n != last) { prev = last; last = n; t0 = now }
        val im = img(n)!!; cover(im, 0.44f, 0.44f, 1f); boxW = dst.width(); boxH = dst.height(); val old = prev?.let { img(it) }; val a = if (old != null) min(1f, (now - t0) / 160f) else 1f   // 0.16초 겹쳐 넘기기
        if (a < 1f) { pB.alpha = 255; c.drawBitmap(old!!, null, dst, pB) }
        pB.alpha = (a * 255).toInt(); c.drawBitmap(im, null, dst, pB); pB.alpha = 255; if (a < 1f) postInvalidateOnAnimation() else prev = null
    }
    private fun drawRoom(c: Canvas, W: Float, H: Float) {
        val im = img("room")!!; val bk = img("back")!!; val gx = 0.2406f; val gy = 0.3208f; val gw = 0.5165f; val gh = 0.2646f; val cyf = 0.355f   // 유리 자리 · 뒷유리 가운데(사진 비율)
        cover(im, gx + gw / 2, 0.5f, (W / H / (im.width.toFloat() / im.height)).coerceIn(0.62f, 1f)); val L = dst.left; val T = dst.top; val bw = dst.width(); val bh = dst.height()
        val x = L + gx * bw; val y = T + gy * bh; val w0 = gw * bw; val h0 = gh * bh; val k = w0 / (bk.width * 0.74f); val w = bk.width * k; val h = bk.height * k; val u = (mx / 40).toFloat().coerceIn(-1f, 1f); val v = (my / 30).toFloat().coerceIn(-1f, 1f)
        c.save(); c.clipRect(x, y, x + w0, y + h0); c.translate(x + w0 / 2 + u * (w - w0) / 2, y + h0 / 2 + if (v > 0) v * (cyf * h - h0 / 2) else v * ((1 - cyf) * h - h0 / 2) * 0.6f); c.scale(-1f, 1f); dst.set(-w / 2, -cyf * h, w / 2, (1 - cyf) * h); c.drawBitmap(bk, null, dst, pB); c.restore()
        dst.set(L, T, L + bw, T + bh); c.drawBitmap(im, null, dst, pB)
    }
}
