package app.parkingcoach.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** 효과음 크기·깨끗함: 경고음은 다 같은 크기, 조작음은 4 dB 아래, 넘침·딸깍 잡음 없음. 미리 듣기 WAV 를 app/build/sfx-preview/ 에 남긴다 */
class SfxSynthTest {
    private fun db(a: Double, b: Double) = 20 * log10(a / b)
    private fun wav(f: File, x: ShortArray, rate: Int) { f.parentFile.mkdirs(); DataOutputStream(FileOutputStream(f)).use { o ->
        fun i32(v: Int) { o.write(v); o.write(v shr 8); o.write(v shr 16); o.write(v shr 24) }; fun i16(v: Int) { o.write(v); o.write(v shr 8) }
        o.writeBytes("RIFF"); i32(36 + x.size * 2); o.writeBytes("WAVEfmt "); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16); o.writeBytes("data"); i32(x.size * 2)
        for (s in x) i16(s.toInt()) } }

    @Test fun warningsSameLoudnessFeedbackFourDbBelowNoClipNoClick() {
        val dir = File("build/sfx-preview"); val all = ArrayList<Short>()
        for (k in SfxSynth.KEYS) {
            val x = SfxSynth.render(k); val l = SfxSynth.loudness(x); val peak = x.maxOf { abs(it) }
            println("%-7s 크기 %.1f dBFS · 꼭대기 %.2f · 길이 %.2f초".format(k, db(l, 1.0), peak, x.size / SfxSynth.RATE.toDouble()))
            assertTrue("$k 넘침 $peak", peak <= 0.951)
            assertTrue("$k 처음·끝이 0 에서 시작해야(딸깍 잡음): ${x.first()} ${x.last()}", abs(x.first()) < 0.02 && abs(x.last()) < 0.02)
            if (peak < 0.949) assertEquals("$k 크기", 0.0, db(l, SfxSynth.level(k)), 0.1)      // 꼭대기에 걸리지 않았으면 목표 그대로
            else assertTrue("$k 꼭대기에 걸려도 목표에서 2 dB 안", db(l, SfxSynth.level(k)) > -2.0)
            val p = SfxSynth.pcm(k); wav(File(dir, "$k.wav"), p, SfxSynth.RATE); all += p.toList(); repeat(SfxSynth.RATE * 6 / 10) { all += 0 }
        }
        wav(File(dir, "all.wav"), all.toShortArray(), SfxSynth.RATE)
        assertEquals("조작음은 경고음보다 4 dB 아래", -4.0, db(SfxSynth.FEEDBACK, SfxSynth.WARN), 0.05)
    }

    @Test fun engineAudibleOnSmallSpeakers() {
        val e = SfxSynth.Engine(); val buf = ShortArray(1024); val out = ArrayList<Short>(); val r = SfxSynth.Engine.RATE
        fun run(sec: Double, kmh: Double) { var n = 0; while (n < sec * r) { e.fill(buf, 44 + minOf(kmh, 12.0) * 3.2, if (kmh > 0.3) 0.05 else 0.035, SfxSynth.Engine.lowpass(kmh)); out += buf.toList(); n += buf.size } }
        run(2.5, 0.0); run(3.0, 2.2); run(1.5, 0.0)
        val x = out.map { it / 32767.0 }
        fun rms(a: Int, b: Int): Double { var s = 0.0; for (i in a until b) s += x[i] * x[i]; return sqrt(s / (b - a)) }
        val idle = rms((1.6 * r).toInt(), (2.4 * r).toInt()); val move = rms((4.0 * r).toInt(), (5.4 * r).toInt())
        // 150 Hz 위 성분(작은 스피커가 내는 대역): 1차 고역 통과 뒤 크기
        var y = 0.0; var px = 0.0; val a = 1 / (1 + 2 * Math.PI * 150 / r); var hs = 0.0; var hn = 0
        for (i in (4.0 * r).toInt() until (5.4 * r).toInt()) { y = a * (y + x[i] - px); px = x[i]; hs += y * y; hn++ }
        val high = sqrt(hs / hn)
        println("엔진: 서 있을 때 %.1f dBFS · 움직일 때 %.1f dBFS · 150 Hz 위 %.1f dBFS · 꼭대기 %.2f".format(db(idle, 1.0), db(move, 1.0), db(high, 1.0), x.maxOf { abs(it) }))
        assertTrue("움직일 때 엔진음은 경고음보다 8 dB 넘게 작아야(묻지 않게): ${db(move, SfxSynth.WARN)}", db(move, SfxSynth.WARN) < -8)
        assertTrue("서 있을 때도 들려야: ${db(idle, 1.0)}", db(idle, 1.0) > -34)
        assertTrue("작은 스피커 대역에 소리가 있어야: ${db(high, 1.0)}", db(high, 1.0) > -32)
        assertTrue("넘침", x.maxOf { abs(it) } < 0.9)
        wav(File("build/sfx-preview/engine.wav"), out.toShortArray(), r)
    }
}
