package app.parkingcoach.game

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 소리(파일 없음, 합성 — 음색·크기는 SfxSynth. 2026-12-03 부터 시안 Web Audio 와 다르다: 앱은 실제 녹음(CC0) + 완료 차임만 합성): 주차 거리 경고(0.3 m 안은 연속음) · 후진 경고음(R 에 넣을 때 한 번) · 돌발 경보 · 충돌 · 완료 차임 · 기어 클릭.
 * 깜빡이·비상등 틱톡은 없다(PM 2026-10-25). 진동: 거리 경고·충돌·돌발.
 */
class Sfx(private val context: Context) {
    var enabled = true
    /** 경고음이 날 때 음악을 잠깐 줄인다(Music.duck) */
    var onDuck: (() -> Unit)? = null
    private val vib: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } catch (e: Exception) { null }

    /** 소리 하나 = (PCM 16비트 모노, 샘플 속도). 실제 녹음(assets/sfx/<이름>.wav, 모두 CC0 — tools/sfx/build_sfx.py 가 잘라 크기를 맞춘다)이 있으면 그것, 없으면 합성(SfxSynth) */
    private class Clip(val pcm: ShortArray, val rate: Int)
    private val cache = HashMap<String, Clip>()
    private fun asset(key: String): Clip? = try {
        val b = context.assets.open("sfx/$key.wav").use { it.readBytes() }
        fun i32(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
        var o = 12; var rate = 44100; var clip: Clip? = null
        while (o + 8 <= b.size && clip == null) { val id = String(b, o, 4, Charsets.US_ASCII); val len = i32(o + 4)
            if (id == "fmt ") rate = i32(o + 12)
            else if (id == "data") { val n = minOf(len, b.size - o - 8) / 2; clip = Clip(ShortArray(n) { ((b[o + 8 + it * 2].toInt() and 255) or (b[o + 9 + it * 2].toInt() shl 8)).toShort() }, rate) }
            o += 8 + len + (len and 1) }
        clip
    } catch (e: Exception) { null }
    private fun clip(key: String) = cache.getOrPut(key) { asset(key) ?: Clip(SfxSynth.pcm(key), SfxSynth.RATE) }

    private fun play(key: String) {
        if (!enabled) return
        if (key != "gear" && key != "parked" && key != "pclick" && key != "tick" && key != "tock") onDuck?.invoke()
        try {
            val c = clip(key); val pcm = c.pcm
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(c.rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            track.write(pcm, 0, pcm.size); track.setNotificationMarkerPosition(pcm.size)
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener { override fun onMarkerReached(t: AudioTrack) { try { t.release() } catch (e: Exception) {} }; override fun onPeriodicNotification(t: AudioTrack) {} })
            track.play()
        } catch (e: Exception) {}
    }
    // 실제 녹음: 거리 경고·후진·돌발·충돌·기어·P·핸들 끝. 합성: 완료 차임(SfxSynth)
    fun pdw() = play("pdw"); fun pdwCont() = play("pdwc"); fun rev() = play("rev"); fun hazard() = play("haz"); fun hit() = play("hit")
    fun pclick() = play("pclick"); fun parked() = play("parked"); fun gear() = play("gear")
    fun lock() = play("lock")   // 핸들 끝까지 '툭'(PM 2026-10-27)
    /** 비상등 틱·톡(깜빡이 릴레이 녹음): 조용하게 — 켜졌는지 알 만큼만(PM 2026-12-03. 10-25 에 뺐던 것은 크게 내내 울려서였다) */
    fun tick() = play("tick"); fun tock() = play("tock")

    // 엔진음: 실제 차 공회전 녹음(assets/sfx/engine.wav)을 이음매 없이 돌린다 — 속도에 따라 조금 높아지고 커진다. 켜고 끌 때는 서서히(프레임마다 불린다). 녹음이 없으면 합성(engLoop)
    private var engTrack: AudioTrack? = null; private var engVol = 0f; private var engRate = 22050; private var engNoAsset = false
    fun engine(run: Boolean, kmh: Double) {
        if (engNoAsset) { engineSynth(run, kmh); return }
        val want = enabled && run
        if (want && engTrack == null) {
            val c = asset("engine"); if (c == null) { engNoAsset = true; engineSynth(run, kmh); return }
            try { engRate = c.rate
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(c.rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(c.pcm.size * 2).build()
                t.write(c.pcm, 0, c.pcm.size); t.setLoopPoints(0, c.pcm.size, -1); engVol = 0f; t.setVolume(0f); t.play(); engTrack = t
            } catch (e: Exception) { engTrack = null; engNoAsset = true; return } }
        val t = engTrack ?: return
        val target = if (!want) 0f else if (kmh > 0.3) 1f else 0.75f
        engVol += (target - engVol) * 0.06f                                           // 60 프레임 기준 0.3초쯤에 걸쳐
        try { t.setVolume(engVol); t.playbackRate = (engRate * (1 + minOf(kmh, 12.0) * 0.03)).toInt() } catch (e: Exception) {}
        if (!want && engVol < 0.01f) engineStop()
    }
    /** 바로 끈다(화면이 내려갈 때 — 프레임이 더 오지 않는다) */
    fun engineStop() { engG = 0.0; val t = engTrack ?: return; engTrack = null; engVol = 0f; try { t.pause(); t.flush(); t.release() } catch (e: Exception) {} }

    // 합성 엔진음(녹음이 없을 때): 시동 때 부릉 한 번 → 낮은 울림
    @Volatile private var engF = 44.0; @Volatile private var engG = 0.0; @Volatile private var engLp = 480.0
    private var engThread: Thread? = null
    private fun engineSynth(run: Boolean, kmh: Double) {
        if (!enabled || !run) { engG = 0.0; return }
        engF = 44 + minOf(kmh, 12.0) * 3.2; engG = if (kmh > 0.3) 0.05 else 0.035; engLp = SfxSynth.Engine.lowpass(kmh)
        if (engThread == null) engThread = Thread { engLoop() }.apply { isDaemon = true; start() }
    }
    private fun engLoop() {
        val track = try { AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SfxSynth.Engine.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(8192).build() } catch (e: Exception) { engThread = null; return }
        try { track.play() } catch (e: Exception) { engThread = null; return }
        val eng = SfxSynth.Engine(); val buf = ShortArray(1024); var quiet = 0
        while (true) {
            eng.fill(buf, engF, engG, engLp)
            if (track.write(buf, 0, buf.size) < 0) break
            quiet = if (engG == 0.0 && eng.g < 0.0005) quiet + 1 else 0; if (quiet > 8) break
        }
        try { track.stop(); track.release() } catch (e: Exception) {}
        engThread = null
    }

    fun vibrate(pattern: LongArray) { try { val v = vib ?: return; if (!v.hasVibrator()) return
        if (pattern.size == 1) v.vibrate(VibrationEffect.createOneShot(pattern[0], VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(VibrationEffect.createWaveform(longArrayOf(0) + pattern, -1)) } catch (e: Exception) {} }
}
