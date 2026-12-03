package app.parkingcoach.game

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** 실제 녹음 효과음(assets/sfx, tools/sfx/build_sfx.py 가 만든다)의 크기·깨끗함: 경고음은 기준을 넘지 않고, 충돌은 3 dB 아래, 넘침·딸깍 잡음 없음 */
class SfxAssetTest {
    private fun load(k: String): Pair<DoubleArray, Int> { val b = File("src/main/assets/sfx/$k.wav").readBytes()
        fun i32(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
        var o = 12; var rate = 0
        while (true) { val id = String(b, o, 4, Charsets.US_ASCII); val len = i32(o + 4)
            if (id == "fmt ") rate = i32(o + 12)
            if (id == "data") return DoubleArray(len / 2) { ((b[o + 8 + it * 2].toInt() and 255) or (b[o + 9 + it * 2].toInt() shl 8)).toShort() / 32768.0 } to rate
            o += 8 + len + (len and 1) } }
    private fun db(a: Double, b: Double) = 20 * log10(a / b)
    private fun loud(x: DoubleArray, r: Int): Double { val w = (r * 0.04).toInt(); val h = (r * 0.005).toInt(); var best = 0.0; var s = 0
        while (s < x.size) { val e = minOf(x.size, s + w); var a = 0.0; for (i in s until e) a += x[i] * x[i]; best = maxOf(best, sqrt(a / w)); if (e == x.size) break; s += h }; return best }

    @Test fun clipsWithinLevelNoClipNoClick() {
        val warn = listOf("pdw", "pdwc", "rev", "haz"); val fb = listOf("gear", "pclick", "lock")
        for (k in warn + fb + "hit") { val (x, r) = load(k); val l = loud(x, r); val peak = x.maxOf { abs(it) }
            println("%-7s %.2f초 · 크기 %.1f dBFS · 꼭대기 %.2f".format(k, x.size / r.toDouble(), db(l, 1.0), peak))
            assertTrue("$k 넘침", peak <= 0.96); assertTrue("$k 처음·끝 0", abs(x.first()) < 0.02 && abs(x.last()) < 0.02)
            val target = if (k in warn) SfxSynth.WARN else if (k == "hit") SfxSynth.WARN * 0.708 else SfxSynth.FEEDBACK
            assertTrue("$k 기준보다 크면 안 된다: ${db(l, target)}", db(l, target) < 0.3)
            if (k in warn) assertTrue("$k 경고음은 기준에서 3 dB 안: ${db(l, target)}", db(l, target) > -3.0) }
        for (k in listOf("tick", "tock")) { val (x, r) = load(k); assertTrue("$k 는 조작음보다 6 dB 넘게 작아야", db(loud(x, r), SfxSynth.FEEDBACK) < -6); assertTrue("$k 넘침", x.maxOf { abs(it) } <= 0.96) }
        val (e, r) = load("engine"); val rms = sqrt(e.sumOf { it * it } / e.size)
        println("engine  %.2f초 · 전체 %.1f dBFS · 이음매 %.3f".format(e.size / r.toDouble(), db(rms, 1.0), abs(e.first() - e.last())))
        assertTrue("엔진음은 경고음보다 10 dB 넘게 아래", db(rms, SfxSynth.WARN) < -10); assertTrue("엔진 이음매", abs(e.first() - e.last()) < 0.03); assertTrue("엔진 넘침", e.maxOf { abs(it) } < 0.9)
    }
}
