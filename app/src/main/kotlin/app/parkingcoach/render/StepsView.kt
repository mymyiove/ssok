package app.parkingcoach.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import app.parkingcoach.game.DemoDriver
import app.parkingcoach.game.GameEngine
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.Phase
import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Stages
import app.parkingcoach.vehicle.GearState
import kotlin.math.abs

/**
 * 초보 팁 '주차 전 순서' 그림 다섯 장(PM 2026-12-04 "너무 휑하다, 그림을"): 2번 상황(후면 직각 · 양옆 차)의 시연을 한 번 돌려,
 * ① 출발 자리(비상등) ② D 로 지나가는 중 ③ 멈추고 R 을 넣은 자리 ④ 핸들을 꺾어 들어가는 중 ⑤ 칸 안 — 다섯 순간을 위에서 본 그림으로.
 * 그림은 어라운드뷰와 같은 코드(TopDraw)라 실제 연습 화면과 같은 모습이다. 칸 사이 간격 24dp = 아래 글 다섯 칸과 같은 격자.
 */
class StepsView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    init { TopDraw.font(Fonts.bold(ctx)) }
    private var eng: GameEngine? = null
    private var shots: List<GameSnapshot> = emptyList()
    private var fr: DoubleArray? = null
    init { Sprites.attach(this) }
    private val clip = Path(); private val rect = RectF()
    private val pBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.getColor(app.parkingcoach.R.color.sheet) }

    private fun prepare() {
        if (eng != null) return
        try {
            val spec = CarSpec.AVANTE; val opt = Stages.ALL[1]; val sc = Scenario.build(spec, opt, 1L)
            val e = GameEngine(spec, seed = 1L); e.load(sc); val d = DemoDriver(sc, opt); val all = ArrayList<GameSnapshot>(); var t = 0.0
            while (t < 240) { t += 0.02; val sn = e.tick(d.step(e, 0.02).copy(gear = GearState.PARK, sourceName = "demo"), 0.02); all += sn; if (sn.phase == Phase.PARKED || sn.phase == Phase.HIT) break }
            if (all.isEmpty()) return
            val iD = all.indexOfFirst { it.gear == "D" && it.v != 0.0 }.coerceAtLeast(0)
            val iR = all.indexOfFirst { it.gear == "R" }.let { if (it < 0) all.size / 2 else it }
            val h0 = all[iR].pose.heading
            val iTurn = (iR until all.size).firstOrNull { abs(all[it].pose.heading - h0) > 0.7 } ?: ((iR + all.size) / 2)
            val hE = all.last().pose.heading; val iPar = (iTurn until all.size).firstOrNull { abs(all[it].pose.heading - hE) < 0.06 } ?: iTurn   // 4번 그림 = 칸과 나란해진 순간(웹 drawSteps 와 같다)
            shots = listOf(all[0], all[(iD + iR) / 2], all[iR], all[iPar], all.last()); val sl = sc.slot.c; fr = doubleArrayOf(sl.x - 4.6, sl.x + 6.2, sl.y - 2.9, shots.maxOf { it.pose.y } + 3.4); eng = e
        } catch (_: Exception) { shots = emptyList() }
    }

    override fun onDraw(c: Canvas) {
        prepare(); val e = eng ?: return; if (shots.size < 5) return
        val d = resources.displayMetrics.density; val gap = 24 * d; val w = (width - gap * 4) / 5f; val h = height.toFloat(); val r = h * 0.12f
        for (i in 0 until 5) { val x = i * (w + gap)
            c.save(); rect.set(x, 0f, x + w, h); clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW); c.clipPath(clip); c.drawRect(rect, pBg); c.translate(x, 0f)
            TopDraw.drawTopView(c, w, h, e.model, shots[i], e.scenario, 0.0, guide = false, blink = i == 0, pdw = false, light = !Scene.night(context), stopMark = null, ghost = i < 4, ghostCar = null, frame = fr)
            c.restore() }
    }
}
