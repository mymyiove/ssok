package app.parkingcoach.game

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 코칭 문장을 음성으로. 같은 문장은 한 번만 읽는다.
 * 목소리 = 녹음(assets/voice/NNN.mp3, PM 이 ElevenLabs 로 뽑아 문장별로 자른 것 — tools/voice, 2026-12-03 "브라우저 목소리가 어색하다 · 앱에서도 나와야").
 *   문장 → 번호는 assets/voice/lines.tsv. 녹음이 없는 문장은 차의 음성 엔진(TTS)으로, 그것도 없으면 자막만.
 *   숫자가 바뀌는 결과 문장은 고정 문장으로 읽는다(숫자는 화면에): 쏙! … → '쏙! 한 번도 부딪히지 않았어요' 또는 '쏙!' · 아직이에요 … → '아직이에요. 조금만 더 맞춰 보세요'.
 * 오디오 포커스(AAOS 규칙, 리서치 2026-10-27): 음성은 USAGE_ASSISTANT + GAIN_TRANSIENT_MAY_DUCK(음악이 잠깐 작아짐), 내비 usage 는 쓰지 않는다(내비 앱 전용 채널).
 */
class Coach(private val context: Context) {
    companion object {
        /** 문장을 찾는 열쇠: 이모지를 빼고 빈칸을 하나로, 끝 마침표를 뗀다(웹 voiceKey · tools/voice 와 같은 규칙) */
        fun key(t: String) = t.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]"), "").replace(Regex("\\s+"), " ").trim().trimEnd('.').trim()
        /** 숫자가 바뀌는 문장 → 녹음이 있는 고정 문장 */
        fun fixed(k: String) = when {
            k.startsWith("쏙! 한 번도 부딪히지 않았어요") -> "쏙! 한 번도 부딪히지 않았어요"
            k.startsWith("쏙! ") && k.contains("부딪혔어요") -> "쏙!"
            k.startsWith("아직이에요.") -> "아직이에요. 조금만 더 맞춰 보세요"
            else -> k
        }
    }
    private var tts: TextToSpeech? = null
    private var ready = false
    private var last = ""
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener { f -> if (f == AudioManager.AUDIOFOCUS_LOSS || f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }.build()   // 플레오스 음성 비서나 통화가 소리를 가져가면 바로 멈춘다(공식 오디오 규정). 지난 안내를 뒤늦게 이어 읽지 않는다
    /** 녹음: 열쇠 → 파일 */
    private val clips: Map<String, String> = try {
        val have = (context.assets.list("voice") ?: emptyArray()).toSet()
        context.assets.open("voice/lines.tsv").bufferedReader().readLines().mapNotNull { l -> val p = l.split("\t"); if (p.size >= 2 && "${p[0]}.mp3" in have) key(p[1]) to "voice/${p[0]}.mp3" else null }.toMap()
    } catch (e: Exception) { emptyMap() }
    val recorded get() = clips.isNotEmpty()
    private var mp: MediaPlayer? = null
    init {
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS && tts?.setLanguage(Locale.KOREAN) != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setSpeechRate(1.05f); tts?.setAudioAttributes(attrs)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { finished() }
                @Deprecated("") override fun onError(id: String?) { try { am.abandonAudioFocusRequest(focus) } catch (e: Exception) {} }
            })
        }
    }
    var onDuck: (() -> Unit)? = null
    // 대사 순서(R12, 시안 say 와 같다): 급한 말(돌발·충돌)만 끊고 바로, 나머지는 지금 말을 끝낸 뒤 가장 최근 것 하나 — 다음 단계로 넘어가며 앞 대사가 잘리던 것. then() 만 줄을 선다(인사 두 문장)
    private val queue = ArrayDeque<String>()
    private var lastClip: String? = null
    private fun speaking() = (try { mp?.isPlaying == true } catch (e: Exception) { false }) || tts?.isSpeaking == true
    private fun finished() { val n = synchronized(queue) { queue.removeFirstOrNull() }; if (n != null) speakNow(n, false) else try { am.abandonAudioFocusRequest(focus) } catch (e: Exception) {} }
    private fun clipOf(text: String) = clips[fixed(key(text))]
    fun has(text: String) = clipOf(text) != null
    /** 지금 말하는 중인가(시연이 말을 기다릴 때 본다) */
    val speakingNow get() = speaking()
    fun say(text: String, urgent: Boolean = false) {
        if (text == last) return
        last = text
        val c = clipOf(text)
        if (c == null && !ready) return
        if (c != null && c == lastClip && !urgent) return                              // 같은 녹음을 잇달아 두 번 읽지 않는다(결과 문장과 안내 문장이 같은 녹음으로 갈 때)
        if (!urgent && speaking()) { synchronized(queue) { queue.clear(); queue.addLast(text) }; return }
        synchronized(queue) { queue.clear() }; speakNow(text, urgent)
    }
    /** 녹음이 있는 문장만 읽는다(계기판 팝업·화면 안내·결과 — 녹음이 없으면 조용히). 코치 문장의 '방금 읽은 것'은 건드리지 않는다 */
    fun sayRecorded(text: String, urgent: Boolean = false) { if (clipOf(text) == null) return
        if (!urgent && speaking()) { synchronized(queue) { queue.clear(); queue.addLast(text) }; return }
        synchronized(queue) { queue.clear() }; speakNow(text, urgent) }
    /** 이어서 읽기(인사): 앞 말이 끝나면 차례로 */
    fun then(text: String) { if (clipOf(text) == null) return; if (speaking()) synchronized(queue) { queue.addLast(text) } else speakNow(text, false) }
    private fun speakNow(text: String, flush: Boolean) {
        onDuck?.invoke()
        val ok = try { am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_FAILED } catch (e: Exception) { true }
        if (!ok) { synchronized(queue) { queue.clear() }; return }   // 소리를 못 얻으면(통화 중) 말하지 않는다
        val f = clipOf(text); lastClip = f
        if (f != null) {
            try { tts?.stop() } catch (e: Exception) {}
            try { mp?.release() } catch (e: Exception) {}
            try { val p = MediaPlayer(); mp = p; p.setAudioAttributes(attrs)
                context.assets.openFd(f).use { fd -> p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
                p.setOnCompletionListener { finished() }; p.setOnErrorListener { _, _, _ -> finished(); true }; p.prepare(); p.start()
            } catch (e: Exception) { mp = null; finished() }
            return
        }
        if (flush) try { mp?.release(); mp = null } catch (e: Exception) {}
        tts?.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "coach")
    }
    fun stop() { synchronized(queue) { queue.clear() }; lastClip = null; try { tts?.stop() } catch (e: Exception) {}; try { mp?.release() } catch (e: Exception) {}; mp = null; try { am.abandonAudioFocusRequest(focus) } catch (e: Exception) {} }
    fun release() { stop(); tts?.shutdown(); tts = null }
}
