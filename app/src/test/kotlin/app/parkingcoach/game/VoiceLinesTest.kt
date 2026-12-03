package app.parkingcoach.game

import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.HazType
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Stages
import app.parkingcoach.vehicle.GearState
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 앱이 소리 내어 읽는 문장을 전부 모은다(코치·연습·돌발·시연 자막) → app/build/voice-lines.txt. 녹음 파일(assets/voice)을 만들 때 쓰는 목록 */
class VoiceLinesTest {
    companion object {
        /** 읽을 글: 이모지·괄호 설명을 빼고 빈칸을 정리(Coach 가 같은 규칙으로 파일을 찾는다) */
        fun spoken(t: String) = t.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]"), "").replace(Regex("\\s+"), " ").trim()
        fun collect(): LinkedHashMap<String, String> {
            val out = LinkedHashMap<String, String>(); fun add(kind: String, t: String) { val s = spoken(t); if (s.isNotEmpty() && s !in out) out[s] = kind }
            val e0 = GameEngine(CarSpec.AVANTE)
            add("시작", e0.startHint); add("연습", "비상등을 켜 보세요"); add("연습", "브레이크를 밟은 채 위 버튼을 한 번 눌러 D 를 넣어요"); add("연습", "다 들어왔으면 멈추고 P 를 눌러요")
            for (h in HazType.values()) { add("돌발", "${h.label}! 멈춰요"); add("돌발", "${h.label}! 멈춰요."); add("돌발", "${h.label} 충돌! 보이면 바로 브레이크") }
            add("돌발", "잘 멈췄어요. 이어서 가요"); add("돌발", "지나갔어요. 보이면 바로 멈춰요")
            add("안내", "들어왔어요. 다 되면 멈추고 P"); add("안내", "들어왔어요. 브레이크 밟고 N"); add("안내", "5분 지났어요. 오늘은 여기까지"); add("안내", "기어를 P에 두면 계속할 수 있어요")
            add("결과", "쏙! 한 번도 부딪히지 않았어요."); add("결과", "아직이에요. 조금만 더 맞춰 보세요."); add("시연", "이제 직접 해 보세요")
            for (spec in CarSpec.ALL) for (opt in Stages.ALL) for (seed in listOf(1L, 2L, 3L, 5L, 8L)) {
                val sc = Scenario.build(spec, opt, seed, noStartJitter = true)
                for (st in sc.coach) { add("코치", st.text); if (st.guide.isNotEmpty()) add("코치", st.guide); add("연습", st.guide.ifEmpty { st.text }.replace(Regex("\\([^)]*\\)"), "")) }
                for (o in sc.obstacles) add("충돌", "${o.label}에 닿았어요. 반대로 빼요")
                for (mistake in listOf<String?>(null, "early")) { val e = GameEngine(spec, seed = seed); e.load(sc); val d = DemoDriver(sc, opt, mistake); var t = 0.0
                    while (t < 240) { t += 0.02; val inp = d.step(e, 0.02); e.tick(inp.copy(gear = GearState.PARK, sourceName = "demo"), 0.02); add("시연", d.caption); add("안내", e.hint); if (d.done) break } }
            }
            return out
        }
    }
    @Test fun writeList() {
        val m = collect(); val f = File("build/voice-lines.txt"); f.parentFile.mkdirs()
        f.writeText(m.entries.mapIndexed { i, (t, k) -> "%03d\t%s\t%s".format(i + 1, k, t) }.joinToString("\n") + "\n")
        println("읽는 문장 ${m.size}개"); assertTrue(m.size > 20)
    }
}
