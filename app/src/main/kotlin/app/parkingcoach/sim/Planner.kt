package app.parkingcoach.sim

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 길 찾기(sim.js plan 과 같다): 지금 자세에서 칸까지 가는 길. 핸들은 왼쪽 끝 · 가운데 · 오른쪽 끝, 기어는 D · R 만 쓴다(문장으로 말할 수 있는 동작).
 * 순서대로 했는데 어긋났을 때(지나침 · 치우침 · 닿음) GameEngine.nextHint 가 첫 동작을 알려 준다.
 */
object Planner {
    data class Seg(val gear: String, val steer: Int, val len: Double)
    private class Node(val q: Pose, val g: Int, val k: Int, val d: Double, val cost: Double, val f: Double, val up: Node?, val run: Double = 9.0, val end: Boolean = false) { var late: Boolean? = null }
    private class Box(val c: Vec, val ux: Double, val uy: Double, val hx: Double, val hy: Double)
    const val LOCK = 540.0
    private const val H = PI / 36; private const val STEER = 1.2; private const val GEAR = 1.5; private const val SHORT = 2.0; private const val LATE = 0.4; private const val MAX = 40000

    /** 칸 가운데에서 옆으로(m) */
    fun offSide(sc: Scenario, q: Pose) = abs((q.x - sc.slot.c.x) * -sin(sc.slot.heading) + (q.y - sc.slot.c.y) * cos(sc.slot.heading))
    /** 20 cm · 4도(평행은 30 cm · 6도, 앞뒤 차가 있으면 칸 안) 안이면 잘 들어간 것(sim.js fitOk 와 같다) */
    fun fitOk(sc: Scenario, q: Pose, k: Double = 1.0): Boolean { val m = if (sc.kind != Kind.PARALLEL) k else k * (if (sc.obstacles.any { it.isCar }) 9.0 else 1.5); return offSide(sc, q) <= 0.2 * m && sc.headingDiff(q.heading) <= Math.toRadians(4.0) * m }

    /** 길이 없으면 null. level 0 = 넉넉히, 1 = 넉넉한 길이 없을 때 한 번 더 촘촘히, 2 = 늦게 설 여유 없이 */
    fun plan(model: CarModel, sc: Scenario, pose: Pose, gear: String, steer: Double, level: Int = 0, ban: String? = null, fine: Boolean = false): List<Seg>? {
        val tight = level > 0; val ds = if (tight) 0.2 else 0.3; val pad = if (tight) 0.03 else 0.1; val xy = if (tight) 0.15 else 0.25; val spec = model.spec; val c = sc.slot
        val pre = sc.obstacles.map { Box(it.box.c, cos(it.box.heading), sin(it.box.heading), it.box.hx, it.box.hy) }; val bc = sc.bounds.c; val bx = sc.bounds.hx + sc.room; val by = sc.bounds.hy + sc.room
        fun free(b: OBB, p: Double): Boolean {
            val cs = cos(b.heading); val sn = sin(b.heading); val hx = b.hx + p; val hy = b.hy + p
            if (abs(b.c.x - bc.x) + abs(cs) * hx + abs(sn) * hy > bx || abs(b.c.y - bc.y) + abs(sn) * hx + abs(cs) * hy > by) return false
            for (o in pre) { val dx = b.c.x - o.c.x; val dy = b.c.y - o.c.y; val k = abs(cs * o.ux + sn * o.uy); val z = abs(sn * o.ux - cs * o.uy)
                if (abs(dx * o.ux + dy * o.uy) > o.hx + hx * k + hy * z || abs(dy * o.ux - dx * o.uy) > o.hy + hx * z + hy * k || abs(dx * cs + dy * sn) > hx + o.hx * k + o.hy * z || abs(dy * cs - dx * sn) > hy + o.hx * z + o.hy * k) continue
                return false }
            return true
        }
        val pad0 = if (free(model.body(pose), 0.04)) 0.04 else 0.0   // 돌아 나갈 때 모서리가 스치지 않게
        // 늦게 서도(약 1초) 닿지 않는 자리에서만 멈추게 한다: 그 움직임을 ext 만큼 더 가도 비어 있어야 한다
        val ext = if (level == 2) 0.0 else if (tight) LATE * 0.6 else LATE
        fun late(a: Node): Boolean { if (ext == 0.0) return true; a.late?.let { return it }; var q = a.q; var ok = true; for (i in 0 until 2) { q = model.step(q, a.k * LOCK, a.g.toDouble(), ext / 2); ok = free(model.body(q), 0.0); if (!ok) break }; a.late = ok; return ok }
        val aim = spec.wheelbase / 2; val tol = Math.toRadians(min(3.5, sc.tolDeg * 0.6)); val goalBox = OBB(c.c, c.heading, c.hx + 0.1, max(c.hy + 0.05, spec.width / 2 + 0.2))
        fun goal(q: Pose) = if (fine) sc.parked(model.body(q), q.heading) && fitOk(sc, q, 0.65) else if (tight) sc.parked(model.body(q), q.heading) else sc.headingDiff(q.heading) < tol && model.body(q).inside(goalBox)
        fun est(q: Pose) = max(0.0, hypot(q.x + aim * cos(q.heading) - c.c.x, q.y + aim * sin(q.heading) - c.c.y) - 0.6) + sc.headingDiff(q.heading) * 2.5
        fun rnd(v: Double) = floor(v + 0.5).toLong()
        fun key(n: Node) = (((rnd(n.q.x / xy) + 500) * 1000 + rnd(n.q.y / xy) + 500) * 100 + rnd(((n.q.heading % (2 * PI)) + 2 * PI) % (2 * PI) / H)) * 10 + (if (n.g > 0) 3 else 0) + n.k + 1
        val open = PriorityQueue<Node>(1024) { a, b -> a.f.compareTo(b.f) }; val seen = HashSet<Long>()
        open += Node(pose, if (gear == "R") -1 else 1, if (steer > 270) 1 else if (steer < -270) -1 else 0, 0.0, 0.0, est(pose), null)
        var n = 0
        while (open.isNotEmpty() && n < MAX) {
            val a = open.poll()!!; if (!a.end) { if (!seen.add(key(a))) continue; n++ }
            val at = a.end || a.up != null && goal(a.q) && late(a); val pen = if (at && !a.end) (if (a.k != 0) SHORT else 0.0) + (if (a.run < 0.8) SHORT else 0.0) else 0.0   // 핸들을 돌린 채 · 짧게 가서 끝나는 길은 조금만 늦게 서도 지나친다
            if (pen > 0) open += Node(a.q, a.g, a.k, a.d, a.cost, a.cost + pen + est(a.q) * 2, a.up, a.run, true)
            else if (at) {
                val out = ArrayList<Seg>(); var x: Node = a
                while (x.up != null) { val g = if (x.g > 0) "D" else "R"; val h = out.lastOrNull(); if (h != null && h.gear == g && h.steer == x.k) out[out.size - 1] = h.copy(len = h.len + ds) else out += Seg(g, x.k, ds); x = x.up!! }
                return out.reversed()
            }
            for (g in intArrayOf(1, -1)) for (k in intArrayOf(0, 1, -1)) {
                if (ban != null && a.up == null && (g > 0) == (ban == "D")) continue   // 방금 닿은 쪽으로는 첫 움직임을 하지 않는다(웹 sim.js plan 과 같다)
                if (a.up == null && !(free(model.body(model.step(a.q, k * LOCK, g.toDouble(), 0.02)), 0.0) && free(model.body(model.step(a.q, k * LOCK, g.toDouble(), 0.05)), 0.0))) continue   // 붙어 서 있으면 떼자마자 모서리가 스친다
                var q = a.q; var ok = true
                for (i in 0 until 2) { q = model.step(q, k * LOCK, g.toDouble(), ds / 2); ok = free(model.body(q), if (a.d < 0.7) pad0 else pad); if (!ok) break }
                if (!ok) continue
                val turn = k != a.k || g != a.g; if (turn && a.up != null && !late(a)) continue; val cost = a.cost + ds + (if (k != a.k) STEER else 0.0) + (if (g != a.g) GEAR else 0.0) + (if (turn && a.run < 0.8) SHORT else 0.0); open += Node(q, g, k, a.d + ds, cost, cost + est(q) * 2, a, if (turn) ds else a.run + ds)
            }
        }
        return if (level == 2 || fine && tight) null else plan(model, sc, pose, gear, steer, level + 1, ban, fine)
    }

    /** 이 길대로 가면 부딪히지 않고 칸에 들어가나 */
    fun ok(model: CarModel, sc: Scenario, pose: Pose, segs: List<Seg>, fine: Boolean = false): Boolean {
        var q = pose; var run = 0.0
        fun near(b: OBB): Boolean { val w = OBB(b.c, b.heading, b.hx + 0.05, b.hy + 0.05); return sc.obstacles.any { it.box.intersects(w) } }
        val tightStart = near(model.body(pose))   // 이미 붙어 서 있으면 처음 0.3 m 는 닿지만 않으면 된다
        for (g in segs) { val s = g.steer * LOCK; val dir = if (g.gear == "D") 1.0 else -1.0; var d = 0.0
            while (d < g.len - 1e-6) { val h = min(if (run < 0.06) 0.02 else if (run < 0.3) 0.05 else 0.15, g.len - d); q = model.step(q, s, dir, h); run += h; d += h; val b = model.body(q)
                if (sc.collides(b) != null || (run > 0.3 || !tightStart) && near(b)) return false; if (sc.parked(b, q.heading) && (!fine || fitOk(sc, q))) return true }
            var e = q; for (i in 0 until 2) { e = model.step(e, s, dir, 0.15); if (sc.collides(model.body(e)) != null) return false } }   // 끝에서 늦게 서도(0.3 m) 닿지 않아야 한다
        return false
    }
}
