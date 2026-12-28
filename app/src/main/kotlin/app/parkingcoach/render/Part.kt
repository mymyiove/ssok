package app.parkingcoach.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View

/** 조종칸의 실제 부품 사진(site/preview/ctl, 웹과 같은 파일). 낮 · 밤 같은 부품이라 그 위 글자는 늘 흰색 */
object Part {
    val WHITE = Color.WHITE; val DIM = Scene.rgba(255, 255, 255, 0.72); val LIT = Color.rgb(244, 245, 247); val INK = Color.rgb(19, 20, 23); val RING = Color.rgb(77, 139, 255)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG); private val r = RectF()
    fun bmp(name: String): Bitmap? = Sprites.load("ctl:$name", "preview/ctl/$name.webp")
    /** 부품을 칸에 꽉 채워 그린다. 사진이 아직 없으면 같은 색 판 */
    fun draw(c: Canvas, name: String, l: Float, t: Float, rr: Float, b: Float, radius: Float) { r.set(l, t, rr, b); val im = bmp(name)
        if (im != null) c.drawBitmap(im, null, r, p) else { p.color = Color.rgb(11, 12, 14); c.drawRoundRect(r, radius, radius, p); p.color = Color.WHITE } }
}

/** 버튼 배경으로 쓰는 부품. 누르면 밝아진다 */
class PartDrawable(private val name: String, private val dp: Float, private val lit: Boolean = false) : Drawable() {
    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Part.LIT }
    private val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Scene.rgba(255, 255, 255, 0.16) }; private var down = false
    override fun draw(c: Canvas) { val b = bounds; Part.draw(c, name, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), 26 * dp)
        if (lit) c.drawRoundRect(b.left + 8 * dp, b.top + 8 * dp, b.right - 8 * dp, b.bottom - 8 * dp, 24 * dp, 24 * dp, on)   // 켜짐: 테두리는 두고 안쪽만 밝게(기어와 같다)
        if (down) c.drawRoundRect(b.left + 4 * dp, b.top + 4 * dp, b.right - 4 * dp, b.bottom - 4 * dp, 22 * dp, 22 * dp, hi) }
    override fun isStateful() = true
    override fun onStateChange(s: IntArray): Boolean { val d = s.contains(android.R.attr.state_pressed); if (d == down) return false; down = d; invalidateSelf(); return true }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** 부품 사진 한 장(타기 전 준비 칸). 어느 사진인지는 레이아웃의 tag, 파일은 웹과 같은 것 */
class PartView(ctx: Context, a: AttributeSet?) : View(ctx, a) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF()
    override fun onDraw(c: Canvas) { val b = Part.bmp(tag as? String ?: return) ?: return; r.set(0f, 0f, width.toFloat(), height.toFloat()); c.drawBitmap(b, null, r, p) }
}
