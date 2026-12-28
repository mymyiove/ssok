package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.min

/**
 * 핸들: 실제 사진을 조향각만큼 돌린다.
 * interactive 면 끌어서 돌린다(시뮬 모드, 실차에서는 내 차 핸들 값만 보인다). 두 번 누르면 가운데.
 */
class WheelView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var steer = 0.0; set(v) { field = v.coerceIn(-540.0, 540.0); invalidate() }
    var interactive = true
    var onChange: ((Double) -> Unit)? = null
    var onLock: (() -> Unit)? = null   // 끝(±540°)에 닿는 순간
    private var atLock = false
    var onTouchStart: (() -> Unit)? = null
    private val pBmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    init { Sprites.attach(this) }
    private val rect = RectF()
    /** 돌릴 차례면 사진의 바깥 테를 따라 파란 테두리(웹 view.js edgeOf 와 같다) */
    var want = false; set(v) { if (v != field) { field = v; invalidate() } }
    private val pRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; color = Part.RING }; private val ring = android.graphics.Path(); private var edge: FloatArray? = null
    private fun edgeOf(im: android.graphics.Bitmap) = FloatArray(72) { i -> val a = i * Math.PI / 36; val n = im.width; var r = n / 2f - 1; while (r > n / 4f && (im.getPixel((n / 2 + kotlin.math.cos(a) * r).toInt().coerceIn(0, n - 1), (im.height / 2 + kotlin.math.sin(a) * r).toInt().coerceIn(0, im.height - 1)) ushr 24) < 128) r -= 1f; r / n }
    private var dragA = 0.0; private var dragging = false; private var lastTap = 0L

    private fun angAt(x: Float, y: Float) = Math.toDegrees(atan2((y - height / 2.0), (x - width / 2.0)))
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!interactive) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { onTouchStart?.invoke(); dragging = true; dragA = angAt(e.x, e.y); parent?.requestDisallowInterceptTouchEvent(true)
                val now = System.currentTimeMillis(); if (now - lastTap < 300) { steer = 0.0; onChange?.invoke(steer) }; lastTap = now; return true }
            MotionEvent.ACTION_MOVE -> { if (!dragging) return false; var d = angAt(e.x, e.y) - dragA; while (d > 180) d -= 360; while (d < -180) d += 360; dragA = angAt(e.x, e.y); steer += d; val l = kotlin.math.abs(steer) >= 540.0; if (l && !atLock) onLock?.invoke(); atLock = l; onChange?.invoke(steer); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; return true }
        }
        return false
    }

    /** 2026 투싼 실제 핸들 사진(웹 view.js drawWheelFlat 과 같은 파일). 사진 가운데 = 림의 중심 */
    override fun onDraw(c: Canvas) {
        val size = min(width, height).toFloat(); if (size <= 0) return; val im = Part.bmp("wheel") ?: return
        c.save(); c.translate(width / 2f, height / 2f); c.rotate(steer.toFloat()); rect.set(-size / 2, -size / 2, size / 2, size / 2); c.drawBitmap(im, null, rect, pBmp)
        if (want) { val e = edge ?: edgeOf(im).also { edge = it }; val w = size / 70; ring.reset(); for (i in 0 until 72) { val a = i * Math.PI / 36; val k = e[i] * size - w / 2; val x = (kotlin.math.cos(a) * k).toFloat(); val y = (kotlin.math.sin(a) * k).toFloat(); if (i == 0) ring.moveTo(x, y) else ring.lineTo(x, y) }; ring.close(); pRing.strokeWidth = w; c.drawPath(ring, pRing) }
        c.restore()
    }
}
