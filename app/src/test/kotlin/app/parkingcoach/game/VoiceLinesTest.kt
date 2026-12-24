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
            add("시작", e0.startHint); add("연습", "비상등을 켜 보세요"); add("연습", "브레이크를 밟은 채 위 버튼을 한 번 눌러 D를 넣어요"); add("연습", "다 들어왔으면 멈추고 P를 눌러요")
            for (h in HazType.values()) { add("돌발", "${h.label}! 멈춰요"); add("돌발", "${h.label}! 멈춰요."); add("돌발", "${h.label} 충돌! 보이면 바로 브레이크") }
            add("돌발", "잘 멈췄어요. 이어서 가요"); add("돌발", "지나갔어요. 보이면 바로 멈춰요")
            add("안내", "들어왔어요. 다 되면 멈추고 P"); add("안내", "들어왔어요. 브레이크 밟고 N"); add("안내", "5분 지났어요. 오늘은 여기까지"); add("안내", "기어를 P에 두면 계속할 수 있어요")
            add("결과", "쏙! 한 번도 부딪히지 않았어요."); add("결과", "아직이에요. 조금만 더 맞춰 보세요."); add("시연", "이제 직접 해 보세요")
            for (spec in CarSpec.ALL) for (opt in Stages.ALL) for (seed in listOf(1L, 2L, 3L, 5L, 8L)) {
                val sc = Scenario.build(spec, opt, seed, noStartJitter = true)
                for (st in sc.coach) { add("코치", st.guide.ifEmpty { st.text }); add("연습", st.guide.ifEmpty { st.text }.replace(Regex("\\([^)]*\\)"), "")) }
                for (o in sc.obstacles) add("충돌", "${o.label}에 닿았어요. 반대로 빼요")
                for (mistake in listOf<String?>(null, "early")) { val e = GameEngine(spec, seed = seed); e.load(sc); val d = DemoDriver(sc, opt, mistake); var t = 0.0
                    while (t < 240) { t += 0.02; val inp = d.step(e, 0.02); e.tick(inp.copy(gear = GearState.PARK, sourceName = "demo"), 0.02); add("시연", d.caption); if (sc.coach.none { it.guide.isNotEmpty() && it.text == e.hint }) add("안내", e.hint); if (d.done) break } }
            }
            return out
        }
    }
    @Test fun writeList() {
        val m = collect(); val f = File("build/voice-lines.txt"); f.parentFile.mkdirs()
        f.writeText(m.entries.mapIndexed { i, (t, k) -> "%03d\t%s\t%s".format(i + 1, k, t) }.joinToString("\n") + "\n")
        println("읽는 문장 ${m.size}개"); assertTrue(m.size > 20)
    }

    /** 앱이 읽는 문장은 모두 녹음 목록(tools/voice/lines.tsv)에 있어야 한다 — 숫자가 바뀌는 결과 문장은 고정 문장으로 */
    @Test fun everySpokenLineIsInTheRecordingList() {
        val listed = File("../tools/voice/lines.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { Coach.key(it.split("\t")[2]) }.toSet()
        val miss = collect().keys.map { Coach.fixed(Coach.key(it)) }.filter { it !in listed }
        assertTrue("녹음 목록에 없는 문장: $miss", miss.isEmpty())
        for (t in listOf("안녕하세요. 쏙입니다.", "오늘은 어떤 주차를 연습할까요?", "주차, 한 번에, 쏙.", "쏙! 잘 들어갔어요.", "아직이에요. 한 번 더 해 볼까요?", "브레이크를 밟고 변속하세요", "멈춘 뒤 P를 누르세요", "브레이크를 밟고 시작하세요",
            "주행 중에는 쓸 수 없어요.\n차를 세우고 P에 두면 이어서 합니다.", "카메라 · 노란 선 = 갈 길 · 빨간 선 = 0.5 m", "P · 다 되면 멈추고 P")) assertTrue("목록에 없다: $t", Coach.key(t) in listed)
        org.junit.Assert.assertEquals("쏙!", Coach.fixed(Coach.key("쏙! 2번 부딪혔어요. 리플레이에서 어디서 각을 잘못 잡았나 보세요.")))
        org.junit.Assert.assertEquals("아직이에요. 조금만 더 맞춰 보세요", Coach.fixed(Coach.key("아직이에요. 옆으로 0.4 m 치우쳤어요.")))
    }
    /** 녹음 파일: 목록 앞에서부터 번호대로 있고(assets/voice), 앱 목록(lines.tsv)의 글이 녹음 목록과 같다 */
    @Test fun recordedClipsMatchTheList() {
        val dir = File("src/main/assets/voice"); if (!dir.exists()) return
        val src = File("../tools/voice/lines.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { it.split("\t") }
        val man = File(dir, "lines.tsv").readLines().filter { it.isNotBlank() }.map { it.split("\t") }
        assertTrue("녹음이 하나도 없다", man.isNotEmpty())
        man.forEachIndexed { i, m -> org.junit.Assert.assertEquals(src[i][0], m[0]); org.junit.Assert.assertEquals(src[i][2], m[1]); assertTrue("${m[0]}.mp3 없음", File(dir, "${m[0]}.mp3").length() > 2000) }
        println("녹음 ${man.size}/${src.size}문장")
    }
}
