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
 * 소리(파일 없음, 합성 — 음색·크기는 SfxSynth. 2026-12-03 부터 시안 Web Audio 와 다르다: 앱이 더 크고 맑다): 주차 거리 경고(0.3 m 안은 연속음) · 후진 경고음 띠띠띠 · 돌발 경보 · 충돌 · 완료 차임 · 기어 클릭.
 * 깜빡이·비상등 틱톡은 없다(PM 2026-10-25). 진동: 거리 경고·충돌·돌발.
 */
class Sfx(context: Context) {
    var enabled = true
    /** 경고음이 날 때 음악을 잠깐 줄인다(Music.duck) */
    var onDuck: (() -> Unit)? = null
    private val vib: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } catch (e: Exception) { null }

    private val cache = HashMap<String, ShortArray>()

    private fun play(key: String) {
        if (!enabled) return
        if (key != "gear" && key != "parked" && key != "pclick") onDuck?.invoke()
        try {
            val pcm = cache.getOrPut(key) { SfxSynth.pcm(key) }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SfxSynth.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
            track.write(pcm, 0, pcm.size); track.setNotificationMarkerPosition(pcm.size)
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener { override fun onMarkerReached(t: AudioTrack) { try { t.release() } catch (e: Exception) {} }; override fun onPeriodicNotification(t: AudioTrack) {} })
            track.play()
        } catch (e: Exception) {}
    }
    // 음색·크기는 SfxSynth(순수 계산, 테스트가 잰다)
    fun pdw() = play("pdw"); fun pdwCont() = play("pdwc"); fun rev() = play("rev"); fun hazard() = play("haz"); fun hit() = play("hit")
    fun pclick() = play("pclick"); fun parked() = play("parked"); fun gear() = play("gear")
    fun lock() = play("lock")   // 핸들 끝까지 '툭'(PM 2026-10-27)

    // 엔진음(합성 스트리밍): 시동 때 부릉 한 번 → 낮은 울림, 속도에 따라 조금 올라감. 크지 않게(PM 2026-10-27 "부릉 소리는 나야 차 탄 것 같다"). 시안 engStart/engUpdate 와 같은 수치
    @Volatile private var engF = 44.0; @Volatile private var engG = 0.0; @Volatile private var engLp = 480.0
    private var engThread: Thread? = null
    fun engine(run: Boolean, kmh: Double) {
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
