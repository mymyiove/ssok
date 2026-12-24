package app.parkingcoach.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 화면 사진 · 차 그림(assets/site, 원본은 저장소의 site/ 하나뿐이고 빌드할 때 복사한다). 뒤에서 읽고, 다 읽으면 붙어 있는 화면을 다시 그린다.
 * 내 차 90각도 그림은 펼치면 약 35MB 라 한 차종만 들고 있는다. 옆 차는 서 있어서 필요한 각도 한 칸만 잘라 둔다.
 */
object Sprites {
    enum class State { LOADING, READY, FAILED }
    private class Slot(@Volatile var state: State = State.LOADING, @Volatile var bmp: Bitmap? = null)
    private val slots = ConcurrentHashMap<String, Slot>()
    private val views: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "sprites").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val ui by lazy { Handler(Looper.getMainLooper()) }
    /** 테스트에서만: 부른 자리에서 바로 읽는다 */
    var sync = false
    private var app: Context? = null

    fun attach(v: View) { app = v.context.applicationContext; views += v }
    fun state(key: String) = slots[key]?.state ?: State.LOADING
    fun bitmap(key: String) = slots[key]?.bmp

    /** path 그림을 key 로. cell 을 주면 cols × rows 로 나눈 그 칸만 남긴다 */
    fun load(key: String, path: String, cell: Int = -1, cols: Int = 1, rows: Int = 1): Bitmap? {
        val s0 = slots[key]; if (s0 != null) return s0.bmp
        val ctx = app ?: return null; val s = Slot(); if (slots.putIfAbsent(key, s) != null) return slots[key]?.bmp
        val job = Runnable {
            try {
                val full = ctx.assets.open("site/$path").use { BitmapFactory.decodeStream(it) } ?: throw IllegalStateException("그림을 풀지 못함: $path")
                s.bmp = if (cell < 0) full else { val w = full.width / cols; val h = full.height / rows
                    Bitmap.createBitmap(full, cell % cols * w, cell / cols * h, w, h).also { if (it !== full) full.recycle() } }
                s.state = State.READY
            } catch (e: Throwable) { android.util.Log.w("SSOK", "sprite $path", e); s.state = State.FAILED }
            if (!sync) ui.post { views.forEach { it.invalidate() } }
        }
        if (sync) job.run() else io.execute(job)
        return s.bmp
    }
    /** keep 로 시작하지 않는 내 차 그림을 버린다(차종을 바꿨을 때) */
    fun dropOwnExcept(model: String) { for (k in slots.keys) if (k.startsWith("own:") && k != "own:$model") slots.remove(k) }   // recycle 은 그리는 중일 수 있어 GC 에 맡긴다
}
