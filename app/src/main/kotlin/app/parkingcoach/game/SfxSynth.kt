package app.parkingcoach.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 효과음 합성(안드로이드 없이 도는 순수 계산 — 테스트가 WAV 로 뽑아 크기를 잰다). PM 2026-12-03 "싼티 안 나게 · 경고음은 다 같은 크기".
 * 종전: 네모·톱니파에 4~25% 크기라 삑삑거리고 음악(55%)에 묻혔다. 지금:
 *  - 음색: 사인 + 약한 배음(차 경고음 같은 맑은 톤) · 종 소리(완료·후진) · 낮은 '쿵'과 짧은 잡음(충돌·기어·핸들 끝). 처음과 끝을 부드럽게(딸깍 잡음 없음).
 *  - 크기: 경고음(거리 경고·후진·돌발·충돌)과 완료음은 들리는 크기(40 ms 창 RMS 최댓값)를 WARN 으로 똑같이 — 실차의 '경고 음량' 하나와 같다. 조작음(기어·P·핸들 끝)은 누를 때마다 나므로 4 dB 아래.
 *  - 엔진음: 작은 스피커(노트북·TV)에서도 들리게 배음을 더 남기고(저역 통과 480 Hz~) 7.5배.
 */
object SfxSynth {
    const val RATE = 44100
    const val WARN = 0.45       // 경고음 RMS(40 ms 창) ≈ −7 dBFS: 넘치기 직전까지(PM 2026-12-03 "커도 된다, 문제는 작은 것"). 평소 음악(55%)보다 확실히 크다
    private const val KNEE = 0.6
    const val FEEDBACK = 0.284  // 조작음 = WARN − 4 dB

    private class Part(val f: Double, val dur: Double, val at: Double = 0.0, val vol: Double = 1.0, val f2: Double = f,
                       val bell: Boolean = false, val noise: Double = 0.0, val harm: DoubleArray = SOFT)
    private val SOFT = doubleArrayOf(1.0, 1.0, 2.0, 0.16, 3.0, 0.05)                 // (배수, 크기)…: 맑은 경고음
    private val BELL = doubleArrayOf(1.0, 1.0, 2.0, 0.32, 3.0, 0.14, 4.2, 0.05)      // 종: 살짝 어긋난 윗배음
    private val PURE = doubleArrayOf(1.0, 1.0)

    private fun parts(key: String): List<Part> = when (key) {
        "pdw" -> listOf(Part(1568.0, 0.075))                                                   // 주차 거리 경고: 짧은 '띠'
        "pdwc" -> listOf(Part(1568.0, 0.135))                                                  // 0.3 m 안: 이어지는 음
        "rev" -> listOf(Part(1046.5, 0.30, bell = true, harm = BELL))                          // 후진 '띵'
        "haz" -> (0..2).map { Part(1244.5, 0.095, at = it * 0.14) } + (0..2).map { Part(1661.2, 0.095, at = it * 0.14, vol = 0.7) }   // 돌발: 높은 두 음을 빠르게 세 번
        "hit" -> listOf(Part(150.0, 0.40, f2 = 48.0, bell = true, harm = PURE), Part(300.0, 0.16, f2 = 110.0, bell = true, vol = 0.5, harm = PURE), Part(700.0, 0.07, bell = true, noise = 1.0, vol = 0.8))   // 충돌 '쿵'
        "pclick" -> listOf(Part(2400.0, 0.012, bell = true, noise = 1.0, vol = 0.5), Part(640.0, 0.045, bell = true, harm = PURE),
                           Part(2000.0, 0.012, at = 0.055, bell = true, noise = 1.0, vol = 0.4), Part(430.0, 0.07, at = 0.055, bell = true, harm = PURE))   // P 버튼 '딸깍'
        "gear" -> listOf(Part(2200.0, 0.010, bell = true, noise = 1.0, vol = 0.5), Part(390.0, 0.05, bell = true, harm = PURE))            // 기어 '톡'
        "lock" -> listOf(Part(180.0, 0.11, f2 = 72.0, bell = true, harm = PURE), Part(1200.0, 0.014, bell = true, noise = 1.0, vol = 0.45)) // 핸들 끝 '툭'
        "parked" -> listOf(523.25, 659.25, 783.99, 1046.5).mapIndexed { i, f -> Part(f, 0.75, at = i * 0.11, bell = true, harm = BELL) }   // 완료: 도 미 솔 도 종소리
        else -> emptyList()
    }
    val KEYS = listOf("pdw", "pdwc", "rev", "haz", "hit", "pclick", "gear", "lock", "parked")
    fun level(key: String) = if (key == "pclick" || key == "gear" || key == "lock") FEEDBACK else WARN

    /** 들리는 크기: 40 ms 창(5 ms 씩 옮김) RMS 의 최댓값 */
    fun loudness(x: DoubleArray): Double {
        val w = (RATE * 0.04).toInt(); val hop = (RATE * 0.005).toInt(); var best = 0.0; var s = 0
        while (true) { val e = minOf(x.size, s + w); if (e <= s) break
            var a = 0.0; for (i in s until e) a += x[i] * x[i]; best = maxOf(best, sqrt(a / w)); if (e == x.size) break; s += hop }
        return best
    }

    fun render(key: String): DoubleArray {
        val ps = parts(key); val total = ps.maxOf { it.at + it.dur } + 0.01; val n = (total * RATE).toInt(); val buf = DoubleArray(n)
        var seed = 0x2F6E2B1L
        for (p in ps) {
            val s0 = (p.at * RATE).toInt(); val len = (p.dur * RATE).toInt(); var ph = 0.0; var lp = 0.0
            val att = if (p.bell) 0.003 else 0.005; val rel = if (p.bell) 0.012 else 0.018
            for (i in 0 until len) {
                val t = i.toDouble() / RATE; val u = t / p.dur
                val f = p.f * (p.f2 / p.f).pow(u)                                   // 음높이 미끄러짐(쿵·툭)
                ph += f / RATE
                var w = 0.0
                if (p.noise > 0) { seed = (seed * 1103515245L + 12345L) and 0x7fffffffL; val r = seed / 1073741824.0 - 1.0
                    lp += (r - lp) * (1 - exp(-2 * PI * f / RATE)); w = lp * 2.2 }  // 낮게 거른 잡음(딸깍·쿵의 겉소리)
                else { var k = 0; while (k < p.harm.size) { w += sin(2 * PI * ph * p.harm[k]) * p.harm[k + 1]; k += 2 } }
                val a = if (t < att) 0.5 - 0.5 * cos(PI * t / att) else 1.0        // 부드러운 시작
                val d = if (p.bell) exp(-5.0 * u) else 1.0                          // 종: 서서히 사라짐 · 경고음: 고른 크기
                val r = p.dur - t; val e = if (r < rel) 0.5 - 0.5 * cos(PI * r / rel) else 1.0   // 부드러운 끝
                val k = s0 + i; if (k < n) buf[k] += w * p.vol * a * d * e
            }
        }
        // 들리는 크기를 목표에 맞춘다. 꼭대기가 넘치는 소리(쿵·종)는 0.6 위만 부드럽게 눌러(무릎) 크기를 지킨다 — 세 번 되풀이해 목표에 붙인다
        val out = DoubleArray(n); var g = 1.0
        repeat(4) {
            for (i in buf.indices) { val v = buf[i] * g; val a = abs(v); out[i] = if (a <= KNEE) v else (if (v > 0) 1 else -1) * (KNEE + (0.97 - KNEE) * kotlin.math.tanh((a - KNEE) / (0.97 - KNEE))) }
            val l = loudness(out); if (l > 0) g *= level(key) / l
        }
        for (i in buf.indices) { val v = buf[i] * g; val a = abs(v); out[i] = if (a <= KNEE) v else (if (v > 0) 1 else -1) * (KNEE + (0.97 - KNEE) * kotlin.math.tanh((a - KNEE) / (0.97 - KNEE))) }
        return out
    }
    fun pcm(key: String): ShortArray { val x = render(key); return ShortArray(x.size) { (x[it].coerceIn(-1.0, 1.0) * 32767).toInt().toShort() } }

    /** 엔진음(이어 붙이는 합성): 시동 때 부릉 한 번 → 낮은 울림, 속도에 따라 조금 올라감 */
    class Engine {
        companion object { const val RATE = 22050; const val GAIN = 12.0; fun lowpass(kmh: Double) = 480 + kmh * 35 }
        private val ph = DoubleArray(4); private val det = doubleArrayOf(1.0, 1.00405, 0.99712)
        private var f = 42.0; var g = 0.0; private set
        private var lp = 480.0; private var y = 0.0; private var t = 0.0
        fun fill(buf: ShortArray, engF: Double, engG: Double, engLp: Double) {
            for (i in buf.indices) {
                val target = if (t < 0.35) 42 + 53 * (t / 0.35) else if (t < 1.1) 95 - 51 * ((t - 0.35) / 0.75) else engF   // 부릉: 올렸다 내림
                val gTarget = if (t < 0.25) 0.06 * (t / 0.25) else if (t < 1.1) 0.06 else engG
                f += (target - f) * 0.0004; g += (gTarget - g) * 0.0003; lp += (engLp - lp) * 0.0004
                var sm = 0.0; for (k in 0..2) { ph[k] += f * det[k] / RATE; if (ph[k] >= 1) ph[k] -= 1; sm += 2 * ph[k] - 1 }
                ph[3] += f / RATE; if (ph[3] >= 1) ph[3] -= 1; sm += sin(2 * PI * ph[3])
                y += (sm / 4 - y) * (1 - exp(-2 * PI * lp / RATE))   // 1차 저역 통과
                buf[i] = (y * g * GAIN * 32767).coerceIn(-32767.0, 32767.0).toInt().toShort(); t += 1.0 / RATE }
        }
    }
}
