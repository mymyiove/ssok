package app.parkingcoach.render

import android.content.Context
import android.graphics.Typeface
import app.parkingcoach.R

/** 플레오스 시스템 글꼴 Asta Sans. 그림에 직접 쓰는 글자도 화면 글자와 같은 글꼴로 */
object Fonts {
    private var fam: Typeface? = null
    private fun w(c: Context, weight: Int): Typeface = Typeface.create(fam ?: c.resources.getFont(R.font.asta).also { fam = it }, weight, false)
    fun med(c: Context) = w(c, 500)
    fun bold(c: Context) = w(c, 700)
}
