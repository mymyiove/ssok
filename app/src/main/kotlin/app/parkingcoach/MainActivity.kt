package app.parkingcoach

import kotlin.math.roundToInt
import android.graphics.Color
import android.os.Bundle
import android.text.Html
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import app.parkingcoach.game.Coach
import app.parkingcoach.game.DemoDriver
import app.parkingcoach.game.GameEngine
import app.parkingcoach.game.GameSnapshot
import app.parkingcoach.game.HazStats
import app.parkingcoach.game.Music
import app.parkingcoach.game.Phase
import app.parkingcoach.game.Sfx
import app.parkingcoach.render.BrakeBarView
import app.parkingcoach.render.CameraView
import app.parkingcoach.render.ClusterData
import app.parkingcoach.render.ClusterView
import app.parkingcoach.render.MirrorView
import app.parkingcoach.render.LiveScene
import app.parkingcoach.render.PrepView
import app.parkingcoach.render.Part
import app.parkingcoach.render.PartDrawable
import app.parkingcoach.render.Sprites
import app.parkingcoach.render.ReplayView
import app.parkingcoach.render.Scene
import app.parkingcoach.render.StalkView
import app.parkingcoach.render.StageIconView
import app.parkingcoach.render.TopView
import app.parkingcoach.render.WheelView
import app.parkingcoach.sim.CarSpec
import app.parkingcoach.sim.Kind
import app.parkingcoach.sim.Neigh
import app.parkingcoach.sim.Pose
import app.parkingcoach.sim.Scenario
import app.parkingcoach.sim.Side
import app.parkingcoach.sim.StageOpt
import app.parkingcoach.sim.Stages
import app.parkingcoach.sim.Tier
import app.parkingcoach.sim.Vec
import app.parkingcoach.vehicle.GearState
import app.parkingcoach.vehicle.PleosVehicleSource
import app.parkingcoach.vehicle.Signal
import app.parkingcoach.vehicle.SimulatedVehicleSource
import app.parkingcoach.vehicle.VehicleInputSource
import app.parkingcoach.vehicle.VehicleState
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 쏙 SSOK 화면(브라우저 시안 site/preview/index.html 과 같은 구성·흐름): 오프닝 → 홈(오늘의 상황 · 15 스테이지 · 졸업 코스 · 자유 연습 · [시연 보기][연습하기][점수 모드]) → 연습(카메라 · 어라운드뷰 · 클러스터 · 미러 하나) → 결과(기록 · 리플레이).
 * 세 모드(PM 2026-10-27): 시연 = 차가 공식대로 혼자, 연습 = 한 단계씩 시키고 확인(비상등 → D → 공식 단계 → 멈추고 P), 점수 = 코치 없이 기록.
 * 실차(Pleos)면 핸들·브레이크·비상등을 차에서 읽고(화면 핸들·브레이크는 표시만), 기어는 시뮬·실차 모두 화면 레버(PM 2026-11-03). 실차 깜빡이는 계기판 화살표에만 보인다.
 */
class MainActivity : AppCompatActivity() {
    // 화면은 1280×720 dp 기준. Pleos 에뮬레이터 2.1.0 실측(2026-10-26, PC 세션): 앱 창이 2560×1440 의 오른쪽 1682×1350 px · 160 dpi 라
    // 그대로면 글자·핸들·브레이크가 기준의 3/4 크기로 작다 → 창이 기준보다 크면 dp 를 키워 기준 폭에 맞춘다(여기선 ×1.31, 작은 화면·테스트는 그대로).
    override fun attachBaseContext(base: android.content.Context) {
        val c = base.resources.configuration
        val s = min(c.screenWidthDp / 1280f, c.screenHeightDp / 720f)
        if (s <= 1.05f) { super.attachBaseContext(base); return }
        val cfg = android.content.res.Configuration(c).apply {
            densityDpi = (c.densityDpi * s).toInt(); screenWidthDp = (c.screenWidthDp / s).toInt(); screenHeightDp = (c.screenHeightDp / s).toInt()
            smallestScreenWidthDp = (c.smallestScreenWidthDp / s).toInt()
        }
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }
    /** 화면 밝기(PM 2026-12-24): 밝게(기본) · 어둡게 · 자동(차의 낮밤을 따른다). 웹 ssok.look 과 같다 */
    private fun applyLook() = AppCompatDelegate.setDefaultNightMode(when (prefs.getString("look", "light")) { "dark" -> AppCompatDelegate.MODE_NIGHT_YES; "auto" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM; else -> AppCompatDelegate.MODE_NIGHT_NO })
    /** 밝기가 바뀌면 화면을 새로 만든다. 하던 연습(자리 · 핸들 · 브레이크 · 비상등)은 들고 넘어간다 */
    private class Keep(val engine: GameEngine, val seed: Long, val mode: String, val stage: Int, val course: Course?, val steer: Double, val brake: Double, val latch: Boolean, val haz: Boolean, val signal: Signal, val more: Boolean, val music: Boolean)
    @Deprecated("Deprecated in Java") override fun onRetainCustomNonConfigurationInstance(): Any? = if (!running) null else Keep(engine, seed, mode, stageIdx, course, simSteer, simBrakeD, brake.latch, simHaz, simSignal, more, music.playing)
    @Suppress("DEPRECATION") private fun restoreKeep() { val k = lastCustomNonConfigurationInstance as? Keep ?: return; v<View>(R.id.opening).visibility = View.GONE
        spec = k.engine.model.spec; stageIdx = k.stage; homeTab = tabOf(stageIdx); course = k.course; seed = k.seed; mode = k.mode; load(true); start()
        engine = k.engine; cam.engine = engine; top.engine = engine; mir.engine = engine; engine.autoPark = false
        simSteer = k.steer; wheel.steer = k.steer; brake.set(k.brake, k.latch); simBrakeD = k.brake; simHaz = k.haz; simSignal = k.signal; syncHaz(); if (k.more) menu(true); if (k.music) music.toggle() }
    private val prefs by lazy { getSharedPreferences("ssok", MODE_PRIVATE) }
    private lateinit var engine: GameEngine
    private lateinit var source: VehicleInputSource
    private lateinit var coach: Coach
    private lateinit var sfx: Sfx
    private var vs = VehicleState()
    /** 시연을 시작할 때의 실차 핸들 각도: 여기서 20° 넘게 돌리면 시연이 끝난다 */
    private var demoSteer0 = 0f
    private var demoHold: VehicleState? = null; private var demoHoldUntil = 0L; private var demoLast: VehicleState? = null; private var demoCapShown = ""; private var lastSpeed = 0.0
    private var sim = true
    private var spec = CarSpec.AVANTE
    private var stageIdx = 0
    private var seed = 1L
    private var running = false
    private var guide = true
    private var coachMode = "on"; private var scoreCoach = "off"   // 점수 모드에서 켠 안내는 다시를 눌러도 그대로
    /** 모드: demo(시연 보기) · guide(연습하기, 기본) · score(점수 모드) */
    private var mode = "guide"
    private class Gd(var haz: Boolean = false, var d: Boolean = false, var lastStep: Int = -1)
    private var gd = Gd(); private var guideNow: GuideNow? = null
    private class GuideNow(val k: Int, val n: Int, val t: String, val say: String)
    /** 미러 각도는 쪽마다 따로(끌어 조정한 값, null = 기본 + R 연동 하향) */
    private val mirAdj = HashMap<Int, Pair<Double?, Double?>>()
    private var hintUntil = 0L
    private var demo: DemoDriver? = null; private var demoDone = false
    private var lastFrameNs = 0L
    private var wasDriving = false
    private var wasParked = false; private var lastPhase = Phase.READY; private var lastHazTotal = 0
    private var pdwNext = 0L; private var revGear = ""; private var blinkWas = false
    private var saved = false; private var lastScore: GameEngine.Score? = null
    private var course: Course? = null
    private var toastUntil = 0L
    private var sound = true; private var musicMuted = false
    // 시뮬 모드 입력(화면 부품)
    private var simSteer = 0.0; private var simSignal = Signal.OFF; private var simBrakeD = 1.0; private var simHaz = false
    // 거울 맞추기
    private var mpPitch = 2.0; private var mpYaw = 27.0; private var mpEngine: GameEngine? = null; private var mpSnap: GameSnapshot? = null; private var mpDrag: FloatArray? = null

    private class Course(val list: List<Int>, var i: Int = 0, val s: Array<GameEngine.Score?> = arrayOfNulls(3), val hits: IntArray = IntArray(3))
    private val FREE = Stages.ALL.size; private val DAILY = FREE + 1; private val COURSE = FREE + 2; private val DAILY3 = FREE + 3
    private fun isCourse() = stageIdx == COURSE || stageIdx == DAILY3   // 3개 연속(졸업 코스 · 오늘 3개)
    private val GOAL = "파란 칸에 차를 넣어요"

    private fun <T : View> v(id: Int): T = findViewById(id)
    private fun col(id: Int) = getColor(id)
    private fun hex(id: Int) = "#%06X".format(0xFFFFFF and getColor(id))
    private var more = false
    private var clusterMsg = ""; private var clusterMsgUntil = 0L
    private lateinit var music: Music
    private fun clusterSay(t: String, ms: Long = 2000) { clusterMsg = t; clusterMsgUntil = System.currentTimeMillis() + ms; if (sound) coach.sayRecorded(t) }
    private var lastGear: String? = null
    private val stalk by lazy { v<StalkView>(R.id.stalk) }
    private val lastBg = HashMap<Int, Int>()
    /** 배경을 프레임마다 다시 넣으면 requestLayout 이 매 프레임 돈다 — 바뀔 때만 */
    private fun setBg(id: Int, res: Int) { if (lastBg[id] == res) return; lastBg[id] = res; v<View>(id).setBackgroundResource(res) }
    private fun setBgColor(id: Int, color: Int) { if (lastBg[id] == color) return; lastBg[id] = color; v<View>(id).setBackgroundColor(color) }
    private val lastText = HashMap<Int, CharSequence>()
    /** 프레임마다 같은 글을 다시 넣으면 재배치가 돈다(차 화면에서 낭비) — 바뀔 때만 */
    private fun setT(id: Int, t: CharSequence) { val prev = lastText[id]; if (prev != null && prev.toString() == t.toString()) return; lastText[id] = t; v<TextView>(id).text = t }
    private val cam by lazy { v<CameraView>(R.id.cam) }; private val top by lazy { v<TopView>(R.id.topView) }
    private val mir by lazy { v<MirrorView>(R.id.mir) }; private val prep by lazy { v<View>(R.id.prep) }; private val prepView by lazy { v<PrepView>(R.id.prepView) }
    private val wheel by lazy { v<WheelView>(R.id.wheel) }; private val brake by lazy { v<BrakeBarView>(R.id.brake) }
    private val setup by lazy { v<View>(R.id.setup) }; private val done by lazy { v<View>(R.id.done) }; private val tips by lazy { v<View>(R.id.tips) }; private val mirprac by lazy { v<View>(R.id.mirprac) }

    // ---- 오늘의 상황 · 졸업 코스 ----
    private data class Daily(val key: String, val seed: Long, val idx: Int, val label: String)
    private fun daily(): Daily { val c = Calendar.getInstance(); val y = c.get(Calendar.YEAR); val mo = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
        val n = y * 10000L + mo * 100 + d; return Daily("%04d-%02d-%02d".format(y, mo, d), n, (n % Stages.ALL.size).toInt(), "$mo.$d") }
    /** 오늘 3개(맥락 간섭, 리서치 2026-10-27): 날짜 씨앗으로 초·중·고 하나씩 — 모두 같은 3개(시안 pickDaily3 와 같은 LCG) */
    private fun pickDaily3(): Course { var x = daily().seed; fun rnd(): Double { x = (x * 1103515245L + 12345L) % 2147483648L; return x / 2147483648.0 }
        return Course(Tier.ALL.map { t -> val l = Stages.ALL.indices.filter { Stages.ALL[it].tier == t }; l[(rnd() * l.size).toInt().coerceIn(0, l.size - 1)] }) }
    private fun newCourse(idx: Int) = if (idx == DAILY3) pickDaily3() else pickCourse()
    private fun pickCourse() = Course(Tier.ALL.map { t -> val l = Stages.ALL.indices.filter { Stages.ALL[it].tier == t }; l[(Math.random() * l.size).toInt().coerceIn(0, l.size - 1)] })
    private fun currentOpt(): StageOpt = when (stageIdx) {
        FREE -> StageOpt(Kind.values()[v<Spinner>(R.id.fKind).selectedItemPosition], Tier.ALL[v<Spinner>(R.id.fTier).selectedItemPosition], freeNeigh(), Side.values()[v<Spinner>(R.id.fSide).selectedItemPosition], hazards = v<Spinner>(R.id.fHaz).selectedItemPosition)
        DAILY -> Stages.ALL[daily().idx]
        COURSE, DAILY3 -> (course ?: newCourse(stageIdx).also { course = it }).let { Stages.ALL[it.list[it.i]] }
        else -> Stages.ALL[stageIdx] }
    /** 기둥은 직각 주차에만 있다: 평행 · 사선에서 고르면 양옆 차로 */
    private fun freeNeigh(): Neigh { val n = Neigh.values()[v<Spinner>(R.id.fNeigh).selectedItemPosition]; val k = Kind.values()[v<Spinner>(R.id.fKind).selectedItemPosition]; return if (n == Neigh.PILLAR && (k == Kind.PARALLEL || k == Kind.ANGLED)) Neigh.CARS else n }
    private fun newSeed() { seed = if (stageIdx == DAILY) daily().seed else if (stageIdx == DAILY3) daily().seed * 10 + (course?.i ?: 0) + 1 else (System.currentTimeMillis() % 1_000_000L) + 1 }
    /** 제목은 크게, 상황은 작고 연하게: 가운데 점으로 잇지 않는다(PM 2026-12-28) */
    private fun stripNo(t: String) = t.replace(Regex("^\\d+\\. "), "").replace(Regex("^\\[[^]]*] "), "")

    // ---- 리더보드(이 기기): 키 lb.<스테이지>.<차종>, 값 "total|name|date|pen|clean;..." ----
    private data class Rec(val total: Int, val name: String, val date: String, val time: Double, val clean: Boolean)
    private fun lbKey(idx: Int = stageIdx) = "pt." + (when (idx) { FREE -> "free"; DAILY -> "daily." + daily().key; COURSE -> "course"; DAILY3 -> "daily3." + daily().key; else -> Stages.ALL[idx].no.toString() }) + "." + spec.key
    private fun lbList(key: String = lbKey()): MutableList<Rec> = prefs.getString(key, "")!!.split(";").filter { it.isNotBlank() }.mapNotNull { val f = it.split("|"); if (f.size < 5) null else Rec(f[0].toInt(), f[1], f[2], f[3].toDouble(), f[4] == "1") }.sortedWith(lbCmp).toMutableList()
    private val lbCmp = compareByDescending<Rec> { it.total }.thenBy { it.time }   // 점수가 높은 쪽, 같으면 빠른 쪽
    private fun lbRank(s: GameEngine.Score) = lbList().count { it.total > s.total || it.total == s.total && it.time < s.elapsed } + 1
    private fun lbAdd(r: Rec): Int { val l = lbList(); l += r; l.sortWith(lbCmp); val topL = l.take(10)
        prefs.edit().putString(lbKey(), topL.joinToString(";") { "%d|%s|%s|%.1f|%s".format(it.total, it.name, it.date, it.time, if (it.clean) "1" else "0") }).apply(); return topL.indexOf(r) + 1 }
    // ---- 줄 만드는 도구 ----
    /** 낱말 가운데에서 줄이 바뀌지 않게 글자 사이를 붙인다(웹 word-break: keep-all) */
    private fun keep(t: String) = t.replace(Regex("(?<=[가-힣A-Z0-9])(?=[가-힣.])"), "\u2060")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun txt(t: CharSequence, sp: Float, c: Int, bold: Boolean = false) = TextView(this).apply { text = t; textSize = sp; setTextColor(col(c)); includeFontPadding = false; if (bold) typeface = app.parkingcoach.render.Fonts.bold(this@MainActivity) }
    private fun img(id: Int, size: Int) = android.widget.ImageView(this).apply { setImageResource(id); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    /** 기록 줄: 두 명 이상일 때만, 세 명까지 이름과 점수(웹 renderLb) */
    private fun renderLb() { val l = lbList(); val body = v<LinearLayout>(R.id.lbBody); body.removeAllViews(); v<View>(R.id.lbBox).visibility = if (l.size < 2 || stageIdx == FREE) View.GONE else View.VISIBLE
        l.take(3).forEachIndexed { i, r -> val n = if (r.name.isBlank() || r.name == "이름 없음") "${i + 1}위" else r.name
            body.addView(txt("$n ", 30f, R.color.fg2).apply { maxLines = 1; if (i > 0) setPadding(dp(32), 0, 0, 0) }); body.addView(txt("${r.total}점", 30f, R.color.fg, true).apply { maxLines = 1 }) } }

    // ---- 홈 ----
    private fun KSHORT(st: StageOpt) = when (st.kind) { Kind.PERP_REV -> "후면 주차"; Kind.PERP_FWD -> "전면 주차"; Kind.PARALLEL -> "평행 주차"; Kind.ANGLED -> "사선 주차" }
    /** 같은 난이도 안에서 이름이 겹치는 줄에만 다른 점 한마디(웹 markOf 와 같다) */
    private fun markOf(st: StageOpt) = when (st.no) { 2 -> "옆 차"; 8 -> "돌발"; 11 -> "왼쪽"; 12 -> "기둥"; 15 -> "좁은 길"; else -> "" }
    private fun nameTxt(name: String, mark: String) = txt(if (mark.isEmpty()) name else android.text.SpannableString("$name  $mark").apply { val f = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        setSpan(android.text.style.ForegroundColorSpan(col(R.color.fg2)), name.length, length, f); if (android.os.Build.VERSION.SDK_INT >= 28) setSpan(android.text.style.TypefaceSpan(app.parkingcoach.render.Fonts.med(this@MainActivity)), name.length, length, f) }, 30f, R.color.fg, true).apply { maxLines = 1 }
    /** 이름 아래 설명: 옆 차 없음 · 양옆 차 … 6번과 8번처럼 이름이 같은 줄은 '· 돌발' 로 가른다(웹 subOf) */
    private fun subOf(st: StageOpt) = stripNo(st.title).split(", ").getOrElse(1) { "" } + (if (st.hazards > 0 && Stages.ALL.any { o -> o !== st && o.tier == st.tier && o.kind == st.kind && o.neighbors == st.neighbors && o.side == st.side && o.hazards == 0 }) ", 돌발" else "")
    /** 스테이지 줄: 위에서 본 그림 · 이름(번호와 설명은 읽어 주는 이름에만, PM 2026-12-28 글자 최소화) · 돌발 사람 · 점수나 체크(웹 .stg) */
    private fun stageBtn(no: String, name: String, sub: String, right: String, sel: Boolean, st: StageOpt? = null, haz: Int = st?.hazards ?: 0, tag: String = "", onClick: () -> Unit): View {
        val b = LinearLayout(this); b.gravity = android.view.Gravity.CENTER_VERTICAL; b.setBackgroundResource(if (sel) R.drawable.bg_row_sel else R.drawable.bg_row); b.setPadding(dp(24), 0, dp(20), 0); b.isSelected = sel
        if (st != null) b.addView(StageIconView(this, st, col(if (sel) R.color.fg else R.color.fg2), sel), LinearLayout.LayoutParams(dp(64), dp(44)).apply { rightMargin = dp(16) })
        b.addView(nameTxt(name, if (st == null || haz > 0 && markOf(st) == "돌발") "" else markOf(st)), LinearLayout.LayoutParams(0, -2, 1f)); if (tag.isNotEmpty()) b.addView(txt(tag, 30f, R.color.fg2)); val rc = LinearLayout(this); rc.orientation = LinearLayout.VERTICAL; rc.gravity = android.view.Gravity.END; b.addView(rc)   // 돌발 사람 위 · 점수나 체크 아래
        if (haz > 0) { val hr = LinearLayout(this); rc.addView(hr); repeat(haz) { hr.addView(img(R.drawable.ic_person, 32)) } }
        if (right == "✓") rc.addView(img(R.drawable.ic_check, 32).apply { if (sel) setColorFilter(col(R.color.accentSel)) }) else if (right.isNotEmpty()) rc.addView(txt(right, 30f, R.color.fg, true))
        b.contentDescription = listOf(no, name, sub, if (haz > 0) "돌발 ${haz}회" else "", if (right == "✓") "통과" else right).filter { it.isNotEmpty() }.joinToString(" "); b.setOnClickListener { onClick() }; return b
    }
    private fun best(key: String) = lbList(key).firstOrNull()?.let { "${it.total}점" } ?: ""
    /** 틀린 연습 기억: 못 들어갔거나 부딪히거나 비뚤면 그 단계를 적어 두고, 잘 끝내면 지운다. 가장 많이 틀린 단계를 "오늘" 탭 첫 줄에서 권한다. 웹 learn · weakOf 와 같다. 저장 꼴 = 번호|횟수|때 */
    private fun weakAll() = (prefs.getStringSet("weak", emptySet()) ?: emptySet()).mapNotNull { x -> x.split("|").takeIf { it.size == 3 } }
    private fun weakOf(): Int? = weakAll().maxWithOrNull(compareBy({ it[1].toInt() }, { it[2].toLong() }))?.let { w -> Stages.ALL.indexOfFirst { it.no.toString() == w[0] }.takeIf { it >= 0 } }
    private fun learn(eng: GameEngine) { if (stageIdx == FREE) return; val no = currentOpt().no.toString(); val sc = eng.score(); val hz = eng.hazStats; val all = weakAll()
        val bad = eng.hits + hz.hit > 0 || eng.phase == Phase.ENDED || hz.missed > 0 || sc.offCm > 25 || sc.angDeg > 5
        val out = all.filter { it[0] != no }.map { it.joinToString("|") }.toMutableSet(); if (bad) out += "$no|${(all.firstOrNull { it[0] == no }?.get(1)?.toInt() ?: 0) + 1}|${System.currentTimeMillis()}"; prefs.edit().putStringSet("weak", out).apply() }
    private var homeTab = 1   // 홈 탭: 0 오늘 · 1~3 초급·중급·고급 · 4 코스
    private fun tabOf(i: Int) = when (i) { DAILY, DAILY3 -> 0; COURSE, FREE -> 4; else -> 1 + Stages.ALL.map { it.tier }.distinct().indexOf(Stages.ALL[i].tier) }   // 난이도 끝을 넘으면 홈 탭도 같이 넘어간다(외부 평가 22차)
    private fun renderList() {
        val el = v<LinearLayout>(R.id.stageList); el.removeAllViews(); val cleared = prefs.getStringSet("cleared", emptySet()) ?: emptySet()
        fun pick(idx: Int) { if (idx == stageIdx) return; if (idx == COURSE || idx == DAILY3) course = newCourse(idx); stageIdx = idx; newSeed(); renderList(); renderSetupPane() }   // 고른 줄을 다시 눌러도 시작하지 않는다(시작은 아래 버튼)
        val tabs = v<LinearLayout>(R.id.homeTabs); tabs.removeAllViews(); val tierNames = Tier.ALL.map { it.name }; val names = listOf("오늘") + tierNames + listOf("코스")
        names.forEachIndexed { i, n -> val tb = Button(this); tb.text = n; tb.textSize = 30f; tb.typeface = app.parkingcoach.render.Fonts.bold(this@MainActivity); tb.minWidth = 0; tb.minimumWidth = 0; tb.setPadding(0, 0, 0, 0); tb.maxLines = 1; tb.isSelected = i == homeTab
            tb.setBackgroundResource(if (i == homeTab) R.drawable.bg_seg_on else android.R.color.transparent); tb.setTextColor(col(if (i == homeTab) R.color.fg else R.color.fg2))
            tb.setOnClickListener { homeTab = i; if (tabOf(stageIdx) != i) pick(if (i == 0) weakOf() ?: DAILY else if (i == names.size - 1) COURSE else Stages.ALL.indices.first { tabOf(it) == i }) else renderList() }; tabs.addView(tb, LinearLayout.LayoutParams(0, -1, 1f)) }
        val dy = daily()
        when (homeTab) {
            0 -> { val st = Stages.ALL[dy.idx]; weakOf()?.let { i -> val ws = Stages.ALL[i]; el.addView(stageBtn("추천", KSHORT(ws), subOf(ws), "", stageIdx == i, ws, tag = "추천") { pick(i) }) }
                el.addView(stageBtn("오늘", KSHORT(st), "오늘의 상황", best(lbKey(DAILY)), stageIdx == DAILY, st) { pick(DAILY) }); el.addView(stageBtn("연속", "오늘 3개", "난이도별 1개", best(lbKey(DAILY3)), stageIdx == DAILY3, Stages.ALL[pickDaily3().list[0]], 0) { pick(DAILY3) }) }
            names.size - 1 -> { el.addView(stageBtn("코스", "3개 연속", "난이도별 1개", best(lbKey(COURSE)), stageIdx == COURSE) { pick(COURSE) }); el.addView(stageBtn("자유", "자유 연습", "직접 고르기", "", stageIdx == FREE) { pick(FREE) }) }
            else -> Stages.ALL.forEachIndexed { i, st -> if (st.tier.name == tierNames[homeTab - 1]) el.addView(stageBtn("%02d".format(st.no), KSHORT(st), subOf(st), best(lbKey(i)).ifEmpty { if (cleared.contains(st.no.toString())) "✓" else "" }, stageIdx == i, st) { pick(i) }) }
        }
        // 정렬(PM 2026-12-04 캡처의 빨간 선): 줄들이 남는 높이를 똑같이 나눠 갖는다. 마지막 줄 아랫선이 오른쪽 버튼 줄 아랫선과 만난다
        val n = el.childCount; for (i in n until 5) el.addView(View(this)); for (i in 0 until 5) { val c = el.getChildAt(i); c.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = if (i == 4) 0 else dp(12) }; if (i < n) c.minimumHeight = dp(80) }
    }
    /** 옆 차 고르기: 기둥은 직각 주차에만, 평행은 이름이 '앞뒤 차'(웹 neighOpts) */
    private var neighO = emptyList<String>()
    private fun neighOpts() { val k = Kind.values()[max(0, v<Spinner>(R.id.fKind).selectedItemPosition)]; val sp = v<Spinner>(R.id.fNeigh); val q = if (k == Kind.PARALLEL) "앞뒤 차" else "옆 차"; val o = listOf("$q 없음", "$q 있음") + (if (k == Kind.PERP_REV || k == Kind.PERP_FWD) listOf("기둥 옆") else emptyList())
        if (o != neighO) { neighO = o; val p = sp.selectedItemPosition; sp.adapter = ArrayAdapter(this, R.layout.spin_item, android.R.id.text1, o).apply { setDropDownViewResource(R.layout.spin_drop) }; sp.setSelection(if (p in o.indices) p else 1) } }
    private fun renderSetupPane() {
        paintShow(false)
        val opt = currentOpt(); v<View>(R.id.freeOpts).visibility = if (stageIdx == FREE) View.VISIBLE else View.GONE; v<View>(R.id.startMistake).visibility = if (opt.kind == Kind.PERP_REV) View.VISIBLE else View.GONE
        setT(R.id.setupTitle, when (stageIdx) { FREE -> "자유 연습"; COURSE -> "3개 연속"; DAILY3 -> "오늘 3개"; else -> KSHORT(opt) })
        // 상황 번호는 화면 어디에도 안 보인다(PM 2026-10-27): seed 는 같은 상황 다시 · 기록에만
        for ((id, k) in listOf(R.id.carAvante to "AVANTE", R.id.carGrandeur to "GRANDEUR", R.id.carTucson to "TUCSON")) { val on = spec.key == k; v<Button>(id).let { it.setBackgroundResource(if (on) R.drawable.bg_seg_on else android.R.color.transparent); it.setTextColor(col(if (on) R.color.fg else R.color.fg2)); it.isSelected = on } }
        renderLb(); val pv = v<TopView>(R.id.preview); val sc = Scenario.build(spec, opt, seed); val pe = GameEngine(spec, seed = seed); pe.load(sc)
        pv.engine = pe; pv.snap = pe.tick(VehicleState(brake = true, gear = GearState.PARK, sourceName = "sim"), 0.0); pv.guide = false; pv.pdw = false; pv.ghost = true; pv.preview = true; pv.invalidate(); livePreview()   // 홈 미리보기에도 목표 자리 점선
    }

    // ---- 차 색(PM 2026-12-28) ---- 평소엔 색 점 하나, 누르면 차 이름 자리가 색 네 개로 바뀌고 고르면 돌아온다
    /** 도장 색 구슬(pleos.css #paintBtn i 와 같은 색): 흰색이 빈 동그라미로 보이지 않게 옅은 입체감 */
    private fun paintDot(k: String, c: Int, on: Boolean): android.graphics.drawable.Drawable { val d = resources.displayMetrics.density; fun oval() = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
        val (hi, lo) = when (k) { "white" -> 0xFFFFFFFF.toInt() to 0xFFBFC4CA.toInt(); "black" -> 0xFF6A6F77.toInt() to 0xFF0B0C0E.toInt(); "blue" -> 0xFF6E9BDB.toInt() to 0xFF12305C.toInt(); else -> 0xFFE0666D.toInt() to 0xFF6A0F15.toInt() }
        val dot = oval().apply { gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT; setGradientCenter(0.34f, 0.28f); gradientRadius = 31 * d; colors = intArrayOf(hi, c, lo); if (k == "white" || k == "black") setStroke((1.5f * d).toInt(), 0xFF80848C.toInt()) }
        val ring = oval().apply { setColor(0); setStroke((3 * d).toInt(), if (on) col(R.color.accent) else 0) }
        return android.graphics.drawable.LayerDrawable(arrayOf(ring, dot)).apply { val n = (46 * d).toInt(); val q = (7 * d).toInt(); setLayerSize(0, n, n); setLayerInset(1, q, q, q, q) } }
    private fun paintShow(open: Boolean) { v<View>(R.id.paintPal).visibility = if (open) View.VISIBLE else View.GONE; for (id in intArrayOf(R.id.paintBtn, R.id.carSeg)) v<View>(id).visibility = if (open) View.INVISIBLE else View.VISIBLE }
    private fun paintDraw() { val P = app.parkingcoach.render.ParkDraw; val pal = v<LinearLayout>(R.id.paintPal)
        P.PAINTS.forEachIndexed { i, (k, name, c) -> (pal.getChildAt(i) as android.widget.ImageButton).let { b -> b.setImageDrawable(paintDot(k, c, P.paint == k)); b.contentDescription = name; b.isSelected = P.paint == k } }
        v<android.widget.ImageButton>(R.id.paintBtn).setImageDrawable(P.PAINTS.first { it.first == P.paint }.let { paintDot(it.first, it.third, false) }) }
    private fun paintInit() { val P = app.parkingcoach.render.ParkDraw; val k0 = prefs.getString("paint", "white"); P.paint = P.PAINTS.firstOrNull { it.first == k0 }?.first ?: "white"; paintDraw()
        v<View>(R.id.paintBtn).setOnClickListener { paintShow(true) }; val pal = v<LinearLayout>(R.id.paintPal)
        P.PAINTS.forEachIndexed { i, (k, _, _) -> pal.getChildAt(i).setOnClickListener { P.paint = k; prefs.edit().putString("paint", k).apply(); paintDraw(); paintShow(false); renderSetupPane() } } }

    // ---- 로드 / 시작 / 홈 ----
    private var demoMistake: String? = null
    private fun load(keepSeed: Boolean, withDemo: Boolean = false, mistake: String? = null) {
        if (!withDemo && mode == "demo") mode = "guide"   // 시연이 아니면 늘 연습 아니면 점수다(외부 평가 24차)
        demoMistake = mistake; if (!keepSeed) newSeed()
        val opt = currentOpt(); var sc = Scenario.build(spec, opt, seed, noStartJitter = withDemo)
        sc = when (stageIdx) { FREE -> sc.copy(title = "자유 연습, " + StageOpt(opt.kind, opt.tier, opt.neighbors, opt.side, hazards = opt.hazards).title); DAILY -> sc.copy(title = "오늘의 상황 ${daily().label}, " + sc.title); COURSE -> sc.copy(title = "졸업 코스 ${course!!.i + 1}/3, " + sc.title); DAILY3 -> sc.copy(title = "오늘 3개 ${course!!.i + 1}/3, " + sc.title); else -> sc }
        engine = GameEngine(spec, seed = seed); engine.load(sc); engine.autoPark = withDemo   // 사람은 P 로 끝(PM 2026-10-27), 시연만 저절로
        cam.engine = engine; top.engine = engine; mir.engine = engine; top.stopMark = null
        mir.side = if (opt.side == Side.L) -1 else 1; mirAdj.clear(); mir.pitchDeg = null; mir.yawDeg = null; mirLabel()   // 칸 쪽 미러가 먼저(PM 2026-10-27)
        demo = if (withDemo) DemoDriver(sc, opt, mistake) else null; demoDone = false; demoSteer0 = vs.steeringDeg; demoHold = null; demoLast = null; demoCapShown = ""
        top.ghostPoses = if (!withDemo) ghostPoses() else emptyList()   // 실시간 고스트 차(연습 모드)
        demoCap = ""; demoArrived = false; cam.lookZero(); v<View>(R.id.ssokBox).visibility = View.GONE; v<View>(R.id.ssokDim).visibility = View.GONE; bumpMsg = ""; bumpUntil = 0; lastHits = 0
        saved = false; lastScore = null
        v<TextView>(R.id.stageName).text = sc.title
        done.visibility = View.GONE; if (running) v<View>(R.id.dock).visibility = View.GONE; v<View>(R.id.hazBanner).visibility = View.GONE
        coachMode = if (mode == "score") scoreCoach else if (prefs.getString("coach", "on") == "off") "off" else "on"; syncCoachUi(); hintUntil = 0; gd = Gd(); guideNow = null; modeChip()   // 코치 페이딩(리서치 2026-10-27): 연습 모드 중급·고급은 단계가 바뀔 때 2.5초 + [힌트], 점수 모드는 끔
        simSignal = Signal.OFF; simBrakeD = 1.0; simHaz = false; simSteer = 0.0; brake.set(1.0, true); wheel.steer = 0.0; syncHaz()
        wasParked = false; lastPhase = Phase.READY; lastHazTotal = 0; lastGear = null
        renderSetupPane()
    }
    private val help by lazy { v<View>(R.id.help) }
    private fun start() { running = true; menu(false); for (x in pages) x.visibility = View.GONE; setup.visibility = View.GONE; v<View>(R.id.dock).visibility = View.GONE }
    private fun goHome() { course = if (isCourse()) newCourse(stageIdx) else null; if (homeTab == 0 && tabOf(stageIdx) != 0 && weakOf() != stageIdx) homeTab = tabOf(stageIdx); running = false; demo = null; demoCap = ""; newSeed(); mode = "guide"; coachMode = if (prefs.getString("coach", "on") == "off") "off" else "on"; syncCoachUi(); menu(false); for (x in pages) x.visibility = View.GONE; done.visibility = View.GONE; v<View>(R.id.ssokBox).visibility = View.GONE; v<View>(R.id.ssokDim).visibility = View.GONE; coach.stop(); v<View>(R.id.dock).visibility = View.VISIBLE; setup.visibility = View.VISIBLE; setDock(R.id.dHome); renderList(); renderSetupPane() }
    // ---- 미러 하나(PM 2026-10-27): 탭 = 반대쪽, 각도는 쪽마다 ----
    private fun mirLabel() { setT(R.id.mirLabel, if (mir.side > 0) "오른쪽" else "왼쪽"); mir.contentDescription = if (mir.side > 0) "오른쪽 미러" else "왼쪽 미러"; v<View>(R.id.mirSw).contentDescription = if (mir.side > 0) "왼쪽 미러로" else "오른쪽 미러로" }
    private fun mirFlip() { mirAdj[mir.side] = mir.pitchDeg to mir.yawDeg; mir.side = -mir.side; val a = mirAdj[mir.side]; mir.pitchDeg = a?.first; mir.yawDeg = a?.second; mirLabel(); sfx.gear() }
    /** 두 번 누름 = 원위치: 첫 탭이 이미 반대쪽으로 넘겼으니 소리 없이 되돌리고, 끌어 둔 이쪽 각도를 지운다(종전엔 넘어간 쪽만 지워져 끌어 둔 각도가 남고 화면은 반대쪽에 머물렀다 — 2026-10-27) */
    private fun mirReset() { mir.side = -mir.side; mirAdj.remove(mir.side); mir.pitchDeg = null; mir.yawDeg = null; mirLabel(); toast("미러 원위치") }
    // ---- 모드 이름(화면에는 안 보이고 읽어 주기 · 시험용): 시연 · 연습 · 점수 ----
    private fun modeChip() { v<TextView>(R.id.modeChip).text = if (demo != null) "시연" else if (mode == "guide") "연습" else "점수" }
    /** 연습하기 모드: 한 단계씩 시키고 한 것을 확인하면 다음. 앞 2단계(비상등 · D) + 공식 단계(엔진 coach) + 마지막(멈추고 P). 시안 guideSteps 와 같다 */
    private var demoArrived = false; private var gearSc: Scenario? = null; private var litG = "P"
    private val rings = HashMap<Int, android.graphics.drawable.GradientDrawable>()
    private fun want(id: Int, on: Boolean) { val b = v<View>(id); val cur = rings[id]; if (!on) { if (cur != null) { b.overlay.remove(cur); rings.remove(id) }; return }; if (cur != null || b.width == 0) return
        val d = resources.displayMetrics.density; val r = android.graphics.drawable.GradientDrawable(); r.cornerRadius = 26 * d; r.setStroke((4 * d).toInt(), Part.RING); r.setBounds(0, 0, b.width, b.height); b.overlay.add(r); rings[id] = r }
    /** 지금 밟거나 뗄 때면 브레이크에 파란 테두리(웹 #brake.want 와 같은 규칙) */
    private fun wantBrake(t: String, s: GameSnapshot) { val on = brake.depth >= 0.6; val hz = s.hazard?.let { it.hitT < 0 && !it.wasStopped } == true
        val near = s.v > 0 && "초록 선" in t && if (t.startsWith("뒷바퀴")) -0.17 - engine.turnErr() < s.v * 1.3 else engine.scenario.formulaX - 0.14 - s.pose.x < s.v * 0.8
        want(R.id.brake, hz || near || "부딪혔어요. 멈춰요" in t || demo != null && t.startsWith("지금 멈춰요") || demo == null && (s.v != 0.0 && Regex("지금 멈춰요|닿았어요|멀리 왔어요").containsMatchIn(t) || running && (if (t.startsWith("브레이크를 떼")) on else t.startsWith("브레이크를 밟은") && !on))) }
    /** 결과 조언: 가장 먼저 고칠 것 하나만(없으면 된 것 하나). 문장마다 줄을 바꾼다 */
    /** 결과 한 줄: 고칠 것이 있으면 그것, 없으면 잘한 것 */
    private fun showReview(eng: GameEngine, all: List<String>) { setT(R.id.reviewTop, keep(all.firstOrNull { !eng.isGood(it) } ?: all.firstOrNull() ?: "").replace(Regex("([.!?]) (?=\\S)"), "$1\n")) }
    /** 첫 코치 문장은 할 일이 셋(비상등 · D · 자리)이라 하나씩 보인다(점수 모드 · 중급 · 고급). 웹 firstHint 와 같다 */
    private fun firstHint(s: GameSnapshot, hazOn: Boolean) = if (s.hint != engine.scenario.coach.firstOrNull()?.text && s.hint != engine.startHint) s.hint else if (!hazOn && s.elapsed < 0.4) "비상등을 켜 보세요" else if (s.gear != "D") "브레이크를 밟은 채 D에 넣어요" else if (s.elapsed < 0.4) "브레이크를 떼면 천천히 움직여요" else engine.scenario.coach.first().text
    private class GStep(val t: String, val say: String, val ok: String, val done: Boolean)
    /** 위 줄 = 목소리. 코치 끔이면 목표 한 줄만, 닿음 · 돌발 같은 알림은 그대로(웹 paint 와 같다) */
    private fun coachTxt(snap: GameSnapshot, hazOn: Boolean): String { val t = guideNow?.t ?: firstHint(snap, hazOn)
        return if (coachMode == "off" && snap.phase == Phase.DRIVING && !ALERT.containsMatchIn(t)) GOAL else t }
    private val ALERT = Regex("부딪|닿았|멀리|기다려|지나갔|잘 멈췄|천천히 가요|5분|^P를 눌러")
    private fun guideSteps(snap: GameSnapshot): List<GStep> { val c = engine.scenario.coach; val out = ArrayList<GStep>()
        fun add(t: String, ok: String, done: Boolean) { out += GStep(t, t, ok, done) }   // 화면 글 = 음성(한 동작 = 한 문장, 웹 guideSteps 와 같다)
        add("비상등을 켜 보세요", "비상등", gd.haz || snap.elapsed > 0.4); add("브레이크를 밟은 채 D에 넣어요", "D", gd.d); add("브레이크를 떼면 천천히 움직여요", "출발", gd.d && snap.elapsed > 0.4)
        c.forEachIndexed { i, st -> add(st.text, st.ok, gd.d && (snap.coachStep > i || (i == c.size - 1 && snap.inSlot))) }
        add("P를 눌러 주차를 끝내요", "P", snap.phase == Phase.PARKED || snap.phase == Phase.ENDED); return out }
    private fun setDock(id: Int) { for (k in listOf(R.id.dHome, R.id.dLb, R.id.dTips, R.id.dMir)) { val b = v<Button>(k); b.isSelected = k == id; b.setBackgroundResource(if (k == id) R.drawable.bg_dock_cur else R.drawable.bg_dock) } }
    private fun syncCoachUi() = sw(R.id.coachBtn, coachMode != "off")
    private val hazOnScreen get() = sim || !vs.hazardFromCar   // 차에서 비상등을 못 읽으면(에뮬레이터 2.1.0) 실차 모드에서도 화면 버튼(PC 실측 2026-10-26)
    private var lastCarHaz = false
    private fun syncHaz() { val on = if (hazOnScreen) simHaz else vs.hazardLights; val b = v<Button>(R.id.hazBtn); b.foregroundTintList = android.content.res.ColorStateList.valueOf(if (on) Color.rgb(255, 138, 0) else Part.WHITE); }   // 켜면 그림만 주황(웹과 같다)
    /** 알림 통로(PM 2026-10-27): 달리는 중엔 계기판 팝업 한 곳, 그 밖엔 카메라 가운데 토스트 */
    private fun toast(msg: String) { if (running) { clusterSay(msg, 1600); return }; val t = v<TextView>(R.id.toast); t.text = msg; t.visibility = View.VISIBLE; toastUntil = System.currentTimeMillis() + 1400 }
    private fun takeOver() { if (mode != "score") mode = "guide"; load(true) }   // 점수로 하다가 시연을 봤으면 점수로 돌아간다(웹과 같다)
    private fun userInput() { if (demo != null) takeOver() }   // 핸들·레버를 건드리면 시연이 끝나고 같은 상황을 직접
    private fun setSignal(s: Signal) { if (simSignal != s) sfx.gear(); simSignal = s }

    /** 코스를 다 끝냈나. 그 뒤 '다시' 는 같은 3개를 1/3 부터(웹과 같다) */
    private fun courseEnd() = isCourse() && (course?.i ?: 0) >= 2 && engine.phase != Phase.ENDED
    private fun courseAgain() { course = Course(course!!.list); load(false) }
    private fun nextStage() {
        val c = course
        if (isCourse() && c != null) { if (c.i < 2) { c.i++; load(false); return }; course = newCourse(stageIdx); load(false); return }
        if (stageIdx == DAILY) stageIdx = daily().idx
        if (stageIdx != FREE) stageIdx = (stageIdx + 1) % Stages.ALL.size
        homeTab = tabOf(stageIdx); renderList(); load(false)
    }

    // ---- 결과 ----
    /** 공식 경로의 자세(4틱마다 ≈ 4.8 cm) — 실시간 고스트 차용(sim.js ghostPoses 와 같다) */
    private fun ghostPoses(): List<Pose> = modelRun().filterIndexed { k, _ -> k % 4 == 0 }
    private fun ghostPath(): List<Vec> = modelRun().map { Vec(it.x, it.y) }
    /** 모범 길: 이 장면을 시연 운전자가 간 길. 비스듬히 출발해 부딪히는 드문 장면은 곧게 출발한 길로 대신한다(sim 웹 modelRun 과 같다) */
    private fun modelRun(): List<Pose> {
        for (straight in listOf(false, true)) try {
            val sc = if (straight) Scenario.build(spec, currentOpt(), seed, noStartJitter = true) else engine.scenario; val e = GameEngine(spec, seed = seed); e.load(sc.copy(hazards = 0)); val d = DemoDriver(sc, currentOpt()); val out = ArrayList<Pose>(); var t = 0.0
            while (t < 240) { t += 0.02; val inp = d.step(e, 0.02); val sn = e.tick(inp.copy(gear = GearState.PARK, sourceName = "demo"), 0.02); if (sn.v != 0.0) out += e.pose; if (sn.phase == Phase.PARKED) return out; if (sn.phase == Phase.HIT) break }
        } catch (_: Exception) { }
        return emptyList() }
    /** 결과 칸 셋: 이름 · 숫자와 단위(40). 나쁘면 숫자가 빨강 */
    private class Cell(val k: String, val v: String, val u: String, val bad: Boolean = false)
    private fun cells(a: List<Cell>) { val box = v<LinearLayout>(R.id.cells); box.removeAllViews(); box.visibility = if (a.isEmpty()) View.GONE else View.VISIBLE
        a.forEachIndexed { i, c -> val b = LinearLayout(this); b.orientation = LinearLayout.VERTICAL; b.gravity = android.view.Gravity.CENTER_VERTICAL; b.setBackgroundResource(R.drawable.bg_row); b.setPadding(dp(16), 0, dp(8), 0)
            b.addView(txt(c.k, 30f, R.color.fg2).apply { maxLines = 1 }); val n = txt("", 40f, if (c.bad) R.color.red else R.color.fg, true); n.maxLines = 1; n.text = c.v + c.u; b.addView(n)
            box.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, if (i == 3) 1.4f else 1f /* 시간은 세 자리까지 */).apply { if (i > 0) leftMargin = dp(12) }) } }
    private fun showDone() {
        val eng = engine; val hz = eng.hazStats; val sc0 = eng.score(); var sc = sc0; val c = course; learn(eng); val ended = eng.phase == Phase.ENDED   // P 를 눌렀지만 칸에 못 들어감: 기록 없음, 왜 아닌지만
        menu(false); done.visibility = View.VISIBLE; v<View>(R.id.dock).visibility = View.VISIBLE; setDock(R.id.dHome); val guide = mode == "guide"; val inCourse = isCourse() && c != null; val end = !ended && inCourse && c!!.i >= 2; val d3 = stageIdx == DAILY3
        fun show(id: Int, on: Boolean) { v<View>(id).visibility = if (on) View.VISIBLE else View.GONE }
        if (sound) coach.sayRecorded(if (ended) "아직이에요. 한 번 더 해 볼까요?" else if (eng.hits == 0) "쏙! 한 번도 부딪히지 않았어요." else "들어갔지만 부딪혔어요.", urgent = true)
        show(R.id.next, !ended); show(R.id.againPri, ended); show(R.id.again, !ended && !(end && d3)); setT(R.id.again, if (end) "처음부터" else "다시"); show(R.id.toScore, guide)
        show(R.id.againNew, !(isCourse() || stageIdx == DAILY || stageIdx == FREE && !ended))
        val title = v<TextView>(R.id.doneTitle); val rp = v<ReplayView>(R.id.replay); rp.gaps = if (!ended && eng.inSlot) eng.gaps() else null; setT(R.id.saveMsg, "")
        if (ended) { lastScore = null; title.text = "아직이에요"; title.setTextColor(col(R.color.fg)); show(R.id.nameRow, false)
            val dg = Regex("([\\d.]+)° 틀어져").find(eng.hint)?.groupValues?.get(1); val off = Regex("옆으로 ([\\d.]+) m").find(eng.hint)?.groupValues?.get(1)
            cells(listOfNotNull(off?.let { Cell("가운데", it, " m", true) }, dg?.let { Cell("나란함", it, "도", true) }, if (eng.hits > 0) Cell("충돌", "${eng.hits}", "회", true) else null))
            showReview(eng, listOf(if (" 뒤로 넣어" in eng.hint) "차 뒤쪽부터 파란 칸에 넣어요." else if (" 앞으로 넣어" in eng.hint) "차 앞쪽부터 파란 칸에 넣어요." else if (eng.lost) "다시를 눌러 처음부터 해요." else if (eng.over) "주차선 안에서 멈춘 뒤 P를 눌러요." else if ("틀어져" in eng.hint && listOf("옆으로", "칸에 다", "지나쳐").none { it in eng.hint }) "칸과 나란히 맞춘 뒤 P를 눌러요." else "파란 칸에 다 들어간 뒤 P를 눌러요."))
            rp.set(eng.model, eng.scenario, eng.trace.toList(), ghostPath(), eng.hitAt.toList()); return }
        sfx.parked()
        if (inCourse) { c!!.s[c.i] = sc0; c.hits[c.i] = eng.hits   // 같은 판을 다시 하면 그 판 점수만 바뀐다
            if (end) { val all = c.s.filterNotNull(); sc = sc0.copy(total = (all.sumOf { it.total } / 3.0).roundToInt(), elapsed = all.sumOf { it.elapsed }, clean = all.all { it.clean }) } }
        setT(R.id.next, if (inCourse) (if (end) (if (d3) "처음부터" else "새 코스") else "다음 ${c!!.i + 2}/3") else if (stageIdx == FREE) "새 상황" else "다음")
        lastScore = sc
        title.text = if (end) (if (d3) "오늘 3개 끝!" else "3개 연속 끝!") else if (inCourse) "${c!!.i + 1}/3 쏙" else if (guide) "쏙!" else "쏙! ${sc.total}점"; title.setTextColor(col(if (inCourse) R.color.fg else R.color.accentT))
        cells(if (guide && end) c!!.s.mapIndexed { i, s -> Cell("${i + 1}번째", "${s?.offCm ?: 0}", " cm", (s?.offCm ?: 0) > 25) }
            else if (guide) listOf(Cell("가운데", "${sc.offCm}", " cm", sc.offCm > 25), Cell("나란함", "${sc.angDeg}", "도", sc.angDeg > 5), if (hz.total > 0) Cell("돌발", "${hz.avoided}", "/${hz.total}", hz.avoided < hz.total) else Cell("충돌", "${eng.hits}", "회", eng.hits > 0), Cell("시간", "${Math.round(sc.elapsed)}", "초"))
            else if (end) listOf(Cell("평균", "${sc.total}", "점"), Cell("충돌", "${c!!.hits.sum()}", "회", c.hits.sum() > 0), Cell("시간", "${Math.round(sc.elapsed)}", "초"))
            else listOf(Cell("가운데", "${sc.center}", "", sc.center < 25), Cell("나란함", "${sc.align}", "", sc.align < 15), Cell("안전", "${sc.safe}", "", sc.safe < 15), Cell("시간", "${Math.round(sc.elapsed)}", "초")))
        show(R.id.nameRow, !guide && (!inCourse || end)); show(R.id.nameIn, true); show(R.id.saveRec, true); show(R.id.saveMsg, false); show(R.id.recRank, true)   // 연습과 코스 중간 판은 저장하지 않는다
        val rank = lbRank(sc); setT(R.id.recRank, if (rank == 1) "신기록" else "${rank}위"); v<EditText>(R.id.nameIn).setText(prefs.getString("name", ""))
        showReview(eng, eng.review()); rp.set(eng.model, eng.scenario, eng.trace.toList(), ghostPath(), eng.hitAt.toList())
        val cleanStage = if (inCourse) (if (sc0.clean) Stages.ALL[c!!.list[c.i]].no else null) else if (stageIdx != FREE && stageIdx != DAILY && sc.clean) Stages.ALL[stageIdx].no else null
        if (cleanStage != null) { val s = HashSet(prefs.getStringSet("cleared", emptySet()) ?: emptySet()); s += cleanStage.toString(); prefs.edit().putStringSet("cleared", s).apply() }
    }
    private fun saveRec() { val ls = lastScore ?: return; if (saved) return
        val name = v<EditText>(R.id.nameIn).text.toString().replace("|", "").replace(";", "").ifBlank { "이름 없음" }.take(8).uppercase(); prefs.edit().putString("name", name).apply()
        val cal = Calendar.getInstance(); val date = "%02d.%02d".format(cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)); val rank = lbAdd(Rec(ls.total, name, date, ls.elapsed, ls.clean)); saved = true
        setT(R.id.saveMsg, if (rank > 0) "${rank}위" else "10위 밖"); for (id in listOf(R.id.nameIn, R.id.saveRec, R.id.recRank)) v<View>(id).visibility = View.GONE; v<View>(R.id.saveMsg).visibility = View.VISIBLE
        (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(done.windowToken, 0); renderList(); renderLb() }

    // ---- 확인창(PM 2026-10-28 "하던 거 날아간다, 위험한 곳은 팝업"): 잃을 게 있을 때만 묻는다. 웹 lost · guard · redo 와 같다 ----
    private val askV by lazy { v<View>(R.id.ask) }; private var askYes: (() -> Unit)? = null; private var askNo: (() -> Unit)? = null
    private fun inRun(min: Double = 0.3) = done.visibility != View.VISIBLE && running && demo == null && engine.elapsed > min && engine.phase != Phase.PARKED && engine.phase != Phase.ENDED
    private fun lost(): String { val dn = done.visibility == View.VISIBLE; val c = course
        if (dn && mode == "score" && lastScore != null && !saved && v<View>(R.id.nameRow).visibility == View.VISIBLE) return "rec"   // 저장 안 한 기록
        if (running && isCourse() && c != null && (if (dn) c.i < 2 && engine.phase != Phase.ENDED else c.i > 0)) return "course"   // 코스 중간
        return if (inRun()) "run" else "" }
    private fun ask(t: String, d: String, yes: String, no: String, onYes: () -> Unit, onNo: (() -> Unit)? = null) { setT(R.id.askT, t); setT(R.id.askD, d); v<View>(R.id.askD).visibility = if (d.isEmpty()) View.GONE else View.VISIBLE; setT(R.id.askYes, yes); setT(R.id.askNo, no); askYes = onYes; askNo = onNo; val save = yes == "저장하기"
        for ((id, pri) in listOf(R.id.askYes to save, R.id.askNo to !save)) { v<Button>(id).setBackgroundResource(if (pri) R.drawable.bg_dv_pri else R.drawable.bg_act); v<Button>(id).setTextColor(col(if (pri) R.color.priFg else R.color.fg)) }; coach.stop(); askV.visibility = View.VISIBLE }
    private fun askClose(f: (() -> Unit)?) { askV.visibility = View.GONE; askYes = null; askNo = null; f?.invoke() }
    private fun guard(again: String = "", go: () -> Unit) { var k = lost(); val dn = done.visibility == View.VISIBLE; val c = course
        if (k == "course" && (again == "again" || again == "demo")) k = if (inRun()) "run" else ""   // 다시 · 새 상황 · 시연은 이번 판만 다시 한다(끝낸 판은 그대로)
        when { k == "" -> go()
            k == "run" && again == "demo" -> ask("시연을 볼까요?", "", "시연 보기", "계속하기", go)
            k == "rec" -> ask("기록을 저장할까요?", "저장하지 않으면 사라져요", "저장하기", "저장 안 함", { saveRec(); go() }, go)
            k == "course" -> ask("${if (stageIdx == DAILY3) "오늘 3개를" else "3개 연속을"} ${if (again != "") "처음부터 할까요?" else "그만할까요?"}", "끝낸 ${c!!.i + (if (dn && engine.phase != Phase.ENDED) 1 else 0)}개가 사라져요", if (again != "") "처음부터" else "그만하기", "계속하기", { if (again != "") { course = Course(c.list); mode = "score" } else course = null; go() })
            else -> ask(if (again == "") "연습을 그만할까요?" else if (isCourse() && c != null) "이번 판만 다시 할까요?" else "처음부터 다시 할까요?", "", if (again != "") "다시 하기" else "그만하기", "계속하기", go) } }
    private fun redo(same: Boolean) { if (courseEnd()) { if (lost() == "rec") guard { courseAgain() } else courseAgain() } else guard("again") { load(same) } }

    // ---- 메뉴 위의 화면(기록 · 팁 · 화면 가이드 · 준비 · 미러) · 설정 창: 하던 연습과 결과는 그대로 두고 덮는다 ----
    private val recs by lazy { v<View>(R.id.recs) }; private val pages by lazy { listOf(tips, help, recs, prep, mirprac) }
    private fun ovOpen() = pages.any { it.visibility == View.VISIBLE }
    private fun paused() = askV.visibility == View.VISIBLE || (if (done.visibility == View.VISIBLE) ovOpen() else running && (more || ovOpen()))
    private fun openPage(p: View?) { if (p === recs) renderRecs(); for (x in pages) x.visibility = if (x === p) View.VISIBLE else View.GONE; if (p != null) { v<View>(R.id.dock).visibility = View.VISIBLE; coach.stop() }
        setDock(when (p) { null -> R.id.dHome; recs -> R.id.dLb; mirprac -> R.id.dMir; else -> R.id.dTips }) }
    private fun menu(on: Boolean) { more = on; v<View>(R.id.moreMenu).visibility = if (on) View.VISIBLE else View.GONE }
    @Deprecated("Deprecated in Java") @Suppress("DEPRECATION", "MissingSuperCall") override fun onBackPressed() { when { askV.visibility == View.VISIBLE -> askClose(null); more -> menu(false); ovOpen() -> openPage(null); running -> guard { goHome() }; else -> super.onBackPressed() } }
    /** 켜고 끄는 칸(플레오스 스위치) */
    private fun sw(id: Int, on: Boolean) { val b = v<Button>(id); b.isActivated = on; b.contentDescription = "${b.text} ${if (on) "켜짐" else "꺼짐"}" }
    private fun syncSound() { sw(R.id.soundBtn, sound); val b = v<android.widget.ImageButton>(R.id.dSound); b.setImageResource(if (sound) R.drawable.ic_sound else R.drawable.ic_mute); b.contentDescription = if (sound) "소리 끄기" else "소리 켜기" }

    /** 기록: 연습마다 가장 좋은 점수(웹 recsDraw). 줄을 누르면 그 연습을 고른 홈으로 */
    private fun renderRecs() { val g = v<LinearLayout>(R.id.recGrid); g.removeAllViews(); v<TextView>(R.id.recsSub).text = v<Button>(when (spec.key) { "GRANDEUR" -> R.id.carGrandeur; "TUCSON" -> R.id.carTucson; else -> R.id.carAvante }).text
        fun best1(k: String) = lbList(k).firstOrNull()
        fun row(idx: Int, no: String, t: String, sub: String, r: Rec?, h: Int, st: StageOpt? = null): View { val b = LinearLayout(this); b.gravity = android.view.Gravity.CENTER_VERTICAL; b.setBackgroundResource(R.drawable.bg_card24); b.setPadding(dp(32), 0, dp(20), 0); b.minimumHeight = dp(h)
            if (st != null) b.addView(StageIconView(this, st, col(R.color.fg2), false), LinearLayout.LayoutParams(dp(64), dp(44)).apply { rightMargin = dp(20) })
            b.addView(nameTxt(t, st?.let { markOf(it) } ?: ""), LinearLayout.LayoutParams(0, -2, 1f)); if (r != null) b.addView(txt("${r.total}점", 30f, R.color.fg, true)); b.addView(img(R.drawable.ic_chev, 28), LinearLayout.LayoutParams(dp(28), dp(28)).apply { leftMargin = dp(16) })
            b.contentDescription = listOf(no, t, sub, if (r != null) "${r.total}점" else "기록 없음").filter { it.isNotEmpty() }.joinToString(" ")
            b.setOnClickListener { guard { if ((idx == COURSE || idx == DAILY3) && stageIdx != idx) course = newCourse(idx); stageIdx = idx; homeTab = tabOf(idx); goHome() } }; return b }
        val dl = daily().label; val ex = listOf(listOf(DAILY, "오늘의 상황", dl), listOf(DAILY3, "오늘 3개", dl), listOf(COURSE, "3개 연속", "평균 점수"), listOf(FREE, "자유 연습", "최고 점수")).map { r -> Triple(r[0] as Int, r[1] as String to r[2] as String, best1(lbKey(r[0] as Int))) }; val tabs = v<LinearLayout>(R.id.recTabs); tabs.visibility = View.GONE
        if (ex.all { it.third == null } && Stages.ALL.indices.none { best1(lbKey(it)) != null }) { g.gravity = android.view.Gravity.CENTER; g.addView(img(R.drawable.ic_flag88, 88)); g.addView(txt("아직 기록이 없어요", 40f, R.color.fg, true).apply { gravity = android.view.Gravity.CENTER; setPadding(0, dp(24), 0, dp(32)) })
            g.addView(Button(this).apply { text = "점수 모드"; textSize = 30f; typeface = app.parkingcoach.render.Fonts.bold(this@MainActivity); setTextColor(col(R.color.priFg)); setBackgroundResource(R.drawable.bg_dv_pri); setOnClickListener { guard { goHome(); v<View>(R.id.startBtn).performClick() } } }, LinearLayout.LayoutParams(dp(320), dp(100))); return }
        /* 난이도는 홈과 같은 탭으로 가른다(PM 2026-12-28): 한 번에 한 난이도만 */
        g.gravity = android.view.Gravity.TOP; tabs.visibility = View.VISIBLE; tabs.removeAllViews(); val names = listOf("오늘") + Tier.ALL.map { it.name } + listOf("코스")
        fun of(i: Int) = when (i) { 0 -> ex.take(2); names.size - 1 -> ex.drop(2); else -> Stages.ALL.indices.filter { tabOf(it) == i }.map { Triple(it, "" to "", best1(lbKey(it))) } }
        if (recTab < 0) { val h = tabOf(stageIdx); recTab = if (of(h).any { it.third != null }) h else names.indices.first { of(it).any { x -> x.third != null } } }
        names.forEachIndexed { i, n -> val tb = Button(this); tb.text = n; tb.textSize = 30f; tb.typeface = app.parkingcoach.render.Fonts.bold(this@MainActivity); tb.minWidth = 0; tb.minimumWidth = 0; tb.setPadding(0, 0, 0, 0); tb.maxLines = 1; tb.isSelected = i == recTab
            tb.setBackgroundResource(if (i == recTab) R.drawable.bg_seg_on else android.R.color.transparent); tb.setTextColor(col(if (i == recTab) R.color.fg else R.color.fg2)); tb.setOnClickListener { recTab = i; renderRecs() }; tabs.addView(tb, LinearLayout.LayoutParams(0, -1, 1f)) }
        of(recTab).forEach { (i, t, b) -> val st = if (recTab in 1..names.size - 2) Stages.ALL[i] else null
            g.addView(if (st != null) row(i, "%02d".format(st.no), KSHORT(st), subOf(st), b, 88, st) else row(i, "", t.first, t.second, b, 88), LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(12) }) }
        repeat(5 - of(recTab).size) { g.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f)) } }
    private var recTab = -1

    // ---- 위 줄 그림 · 핸들 알약 ----
    private var demoCap = ""; private var bumpMsg = ""; private var bumpUntil = 0L; private var lastHits = 0; private var icNow = 0; private var icFlip = false
    /** 지금 할 일 앞의 그림(웹 capPic 과 같은 규칙) */
    private fun stepIcon(t: String) { var flip = false
        fun h(r: String) = Regex(r).containsMatchIn(t)
        val id = when { h("파란 칸|맞춰요") -> R.drawable.ic_s_para
            h("^쏙|^시연이") -> R.drawable.ic_s_park
            h("부딪|닿았") -> R.drawable.ic_s_brake
            h("비상등") -> R.drawable.ic_s_haz
            h("!|멈춰요|멈춰서|기다려요") && !h("핸들|후진해") -> R.drawable.ic_s_brake
            h("핸들.*왼쪽") -> { flip = true; R.drawable.ic_s_turn }
            h("핸들.*오른쪽") -> R.drawable.ic_s_turn
            h("핸들.*(가운데|똑바로|풀)") -> R.drawable.ic_s_wheel
            h("들어왔|^P를") -> R.drawable.ic_s_park
            h("나란") -> R.drawable.ic_s_para
            h("핸들") -> R.drawable.ic_s_wheel
            h("기어를|에 넣") -> R.drawable.ic_s_gear
            h("빼요|후진해") -> R.drawable.ic_s_back
            h("비스듬|비뚤") -> R.drawable.ic_s_wheel; else -> if (engine.gear == "R") R.drawable.ic_s_back else R.drawable.ic_s_fwd }
        if (id == icNow && flip == icFlip) return; icNow = id; icFlip = flip; v<android.widget.ImageView>(R.id.stepIc).let { it.setImageResource(id); it.scaleX = if (flip) -1f else 1f } }
    /** 핸들 문장이 나올 때만: 얼마나 더 돌릴지(웹 .dv-turn) */
    private fun steerPill(t: String, steer: Double, show: Boolean = true) { val tg = if ("핸들" !in t) null else if ("오른쪽 끝까지" in t) 1 else if ("왼쪽 끝까지" in t) -1 else if (Regex("^(지금 )?핸들을 가운데로").containsMatchIn(t)) 0 else null; val p = v<TextView>(R.id.steerTxt); val w = if (tg == null || !show) View.GONE else View.VISIBLE; if (p.visibility != w) p.visibility = w; if (tg == null) { wheel.want = false; return }
        val ok = if (tg == 0) abs(steer) < 60 else tg * steer > 515; wheel.want = !ok; setT(R.id.steerTxt, if (ok) "됐어요" else if (tg == 0) "가운데로 더" else if (tg > 0) "오른쪽으로 더" else "왼쪽으로 더"); setBg(R.id.steerTxt, if (ok) R.drawable.bg_pill_ok else R.drawable.bg_dv_plate); val c = if (ok) Color.WHITE else col(R.color.fg); if (p.currentTextColor != c) p.setTextColor(c) }
    /** 화면 가이드의 카메라 그림: R 로 핸들을 꺾어 들어가는 순간(웹 drawHelpCam) */
    private fun helpCam() { try { val sp = CarSpec.AVANTE; val opt = Stages.ALL[1]; val sc = Scenario.build(sp, opt, 1L); val e = GameEngine(sp, seed = 1L); e.load(sc); val d = DemoDriver(sc, opt); var t = 0.0; var s: GameSnapshot? = null
        while (t < 240) { t += 0.02; val sn = e.tick(d.step(e, 0.02).copy(gear = GearState.PARK, sourceName = "demo"), 0.02); if (sn.gear == "R") { val dh = abs(sn.pose.heading - sc.start.heading); s = sn; if (dh > 0.7) break }; if (sn.phase == Phase.PARKED || sn.phase == Phase.HIT) break }
        v<CameraView>(R.id.helpCam).let { it.engine = e; it.snap = s; it.steer = 300.0; it.guide = true; it.invalidate() } } catch (_: Exception) { } }

    // ---- 타기 전 준비(PM 2026-10-27): 의자·핸들 · 룸미러 · 사이드미러. ✓ 넷은 prefs prep.* ----
    private fun prepOk(k: String) = prefs.getBoolean("prep.$k", false)
    private fun prepMark(k: String, v: Boolean) { if (prepOk(k) == v) return; prefs.edit().putBoolean("prep.$k", v).apply(); prepBadges() }
    private fun prepBadges() { for ((k, id) in listOf("seat" to R.id.pkSeat, "wheel" to R.id.pkWheel, "room" to R.id.pkRoom, "side" to R.id.pkSide)) { val ok = prepOk(k); val m = v<View>(id); m.visibility = if (ok) View.VISIBLE else View.GONE
        (m.parent as ViewGroup).let { it.getChildAt(it.childCount - 1).visibility = if (ok) View.GONE else View.VISIBLE } } }   // 맞춘 칸은 화살표 자리에 체크
    /** 확인 줄: 빈 동그라미가 통과하면 초록 ✓ 로(색만으로 알리지 않는다, R4) */
    private fun chk(id: Int, nId: Int, ok: Boolean) { setBg(nId, if (ok) R.drawable.bg_ok_ck else R.drawable.bg_num); val t = v<TextView>(id); val c = col(if (ok) R.color.fg else R.color.fg2); if (t.currentTextColor != c) t.setTextColor(c); val a = if (ok) "됐어요" else "아직"; val nv = v<View>(nId); if (nv.contentDescription != a) nv.contentDescription = a }
    private fun prepOpen(tab: String) {
        if (tab == "side") { mpOpen(); return }
        prepView.tab = tab; val T = PREP.getValue(tab)
        for ((id, k) in listOf(R.id.prepTabSeat to "seat", R.id.prepTabWheel to "wheel", R.id.prepTabRoom to "room")) { val on = k == tab; v<Button>(id).setBackgroundResource(if (on) R.drawable.bg_seg_on24 else android.R.color.transparent); v<Button>(id).setTextColor(col(if (on) R.color.fg else R.color.fg2)); v<Button>(id).isSelected = on }
        setT(R.id.pp1, T.p1); setT(R.id.pp2, T.p2); for (id in intArrayOf(R.id.pp2, R.id.pp2n)) v<View>(id).visibility = if (T.p2.isEmpty()) View.INVISIBLE else View.VISIBLE
        openPage(prep); prepUpdate()
    }
    /** 준비 화면 글(시안 PREPT 와 같다) */
    private class PrepText(val p1: String, val p2: String, val done: String, val say: List<String> = emptyList())
    private val PREP = mapOf(
        "seat" to PrepText("무릎이 살짝 굽어요", "손목이 핸들에 닿아요", "의자를 맞췄어요", listOf("의자를 뒤로 밀어요", "의자를 뒤로 밀어요", "", "의자를 앞으로 당겨요", "의자를 앞으로 당겨요")),
        "wheel" to PrepText("계기판이 다 보여요", "허벅지에 안 닿아요", "핸들을 맞췄어요", listOf("핸들을 위로 올려요", "", "핸들을 아래로 내려요")),
        "room" to PrepText("뒷유리가 한가운데예요", "", "룸미러를 맞췄어요"))
    /** 맨 위 한 줄(40)이 지금 할 일이다. 다 맞으면 파란 글 */
    private fun say2(id: Int, t: String, ok: Boolean) { setT(id, t); v<TextView>(id).setTextColor(col(if (ok) R.color.accentT else R.color.fg)) }
    /** 판정 글: 시안 drawPrep 과 같은 규칙 */
    private fun prepUpdate() {
        val T = PREP.getValue(prepView.tab); val a: Boolean; val b: Boolean; val say: String
        when (prepView.tab) { "room" -> { a = prepView.roomOk; b = a; say = if (a) "" else if (prepView.mx >= 9) "미러를 왼쪽으로 끌어요" else if (prepView.mx <= -9) "미러를 오른쪽으로 끌어요" else if (prepView.my > 0) "미러를 위로 끌어요" else "미러를 아래로 끌어요" }
            "wheel" -> { val n = prepView.wheelStep; a = n < 2; b = n > 0; say = T.say[n] }
            else -> { val n = prepView.seatStep; a = n == 2 || n == 3; b = n == 1 || n == 2; say = T.say[n] } }
        chk(R.id.pp1, R.id.pp1n, a); chk(R.id.pp2, R.id.pp2n, b)
        say2(R.id.prepTitle, if (a && b) T.done else say, a && b); prepMark(prepView.tab, a && b)
    }

    // ---- 거울 맞추기 ----
    private fun mpOpen() {
        if (mpEngine == null) { val opt = Stages.ALL[5]; val sc = Scenario.build(spec, opt, 77, noStartJitter = true); val e = GameEngine(spec, seed = 77); e.load(sc); mpEngine = e
            val pose = Pose(spec.minTurnRadius + 0.05, sc.lane / 2 + 0.2, 0.0); mpSnap = GameSnapshot(Phase.DRIVING, pose, e.model.body(pose), 0.0, 0.0, "", 0, 0.0, 0, 1, true, null, HazStats(), null) }
        val m = v<MirrorView>(R.id.mpMirror); m.engine = mpEngine; m.snap = mpSnap; m.housing = false; m.noBcw = true; m.side = 1
        openPage(mirprac); drawMp()
    }
    private fun drawMp() {
        val m = v<MirrorView>(R.id.mpMirror); m.pitchDeg = mpPitch; m.yawDeg = mpYaw; m.invalidate()
        val body = mpYaw in 14.0..22.0; val e = mpEngine; val mw = if (m.width > 0) m.width.toFloat() else 1216f; val mh = if (m.height > 0) m.height.toFloat() else 445f
        val (wheelOk, line) = if (e == null) false to false else app.parkingcoach.render.Scene.mirrorSees(mw, mh, e.model.spec, mpSnap!!.pose, e.scenario, 1, mpPitch, mpYaw); prepMark("side", body && wheelOk && line)
        chk(R.id.mp1, R.id.mp1n, body); chk(R.id.mp2, R.id.mp2n, wheelOk); chk(R.id.mp3, R.id.mp3n, line)
        val all = body && wheelOk && line
        say2(R.id.mpTitle, if (all) "주차 각도예요" else if (mpPitch == 0.0 && mpYaw == 18.0) "미러를 아래로 끌어요" else if (mpYaw > 22) "미러를 안쪽으로 끌어요" else if (mpYaw < 14) "미러를 바깥으로 끌어요" else if (!wheelOk) "미러를 더 아래로 끌어요" else "미러를 위로 끌어요", all)
    }

    // ---- 3D 장면(카메라 · 미러) ----
    private var live: LiveScene? = null; private var liveOn = 0; private val hidden = ArrayList<View>()
    /** 0 = 끔(종전 그림) · 1 = 운전 화면 · 2 = 미러 맞추기. 바뀔 때만 바탕을 비우고 채운다 */
    private fun liveMode(m: Int) { if (m == liveOn) return; liveOn = m; val on = m != 0; val mp = v<MirrorView>(R.id.mpMirror)
        cam.live = on; mir.live = on; mp.live = on; top.live = on
        val plate = { x: View, r: Int -> if (on) x.background = null else x.setBackgroundResource(r) }
        plate(cam.parent as View, R.color.sheet); plate(top.parent as View, R.drawable.bg_view32); plate(v(R.id.mirBox), R.drawable.bg_view32); plate(mp, R.drawable.bg_view32); plate(mirprac, R.color.bg); plate(v(R.id.drive), R.color.bg)
        hidden.forEach { it.alpha = 1f }; hidden.clear()
        if (m == 2) { val r = mirprac.parent as android.view.ViewGroup; for (i in 0 until r.indexOfChild(mirprac)) { val c = r.getChildAt(i); if (c is android.webkit.WebView || c.id == R.id.dock) continue; c.alpha = 0f; hidden += c } }   // 비친 바탕 아래로 다른 화면이 보이지 않게
        mp.invalidate(); cam.invalidate(); mir.invalidate(); top.invalidate() }
    /** 홈 미리보기도 3D 로(PM 2026-12-24): 그림 한 장을 받아 얹는다. 3D 가 없으면 종전 그림 */
    private var pvTurn = 0
    private fun livePreview() { val pv = v<TopView>(R.id.preview); val n = ++pvTurn; pv.post { val L = live; val e = pv.engine; if (n != pvTurn) return@post; if (L == null || !L.ready || e == null) { pv.still = null; pv.invalidate(); return@post }
        L.still(LiveScene.sceneJson(e.scenario, e.model.spec.key), null, 0.0, pv.width, pv.height, pv.light(), null) { b -> if (n == pvTurn) { pv.still = b; pv.invalidate() } } } }
    private fun liveFrame(snap: GameSnapshot, steer: Double, over: Boolean) { val L = live ?: return
        if (!L.ready) liveMode(0); if (!L.alive) return; if (!L.ready) L.forget()
        val e = mpEngine; val s = mpSnap
        if (mirprac.visibility == View.VISIBLE && e != null && s != null) { if (L.ready) liveMode(2); val m = v<MirrorView>(R.id.mpMirror); L.rects(null, m); L.scene(e.scenario, spec.key); L.frame(LiveScene.frameJson(s, 0.0, false, null, m), still = true) }
        else { if (L.ready) liveMode(1); if (!over || !L.ready) { L.rects(cam, mir, top); L.scene(engine.scenario, engine.model.spec.key); L.frame(LiveScene.frameJson(snap, steer, guide, cam.stopMark, mir, top, cam)) } } }

    // ---- 자동 시연(기본 꺼짐) ---- 1분 동안 아무도 만지지 않으면 시연을 단계마다 이어서 보여 준다. 만지면 홈으로, '직접 하기'를 누르면 그 상황을 바로 연습(웹 AUTO 와 같다)
    private var autoSet = false; private var autoOn = false; private var autoAt = 0L; private var autoI = -1; private var autoEnd = 0L; private var autoBack = 0; private var autoEat = false; private var autoSteer = 0f; private var autoBrake = false
    private fun autoNext() { do autoI = (autoI + 1) % Stages.ALL.size while (Stages.ALL[autoI].hazards > 0); autoEnd = 0; stageIdx = autoI; homeTab = tabOf(autoI); newSeed(); mode = "demo"; load(true, true); start() }
    private fun autoStop(home: Boolean) { autoOn = false; if (!home) return; stageIdx = autoBack; homeTab = tabOf(autoBack); goHome() }
    private fun autoStep(now: Long, blocked: Boolean) {
        if (!sim && (abs(vs.steeringDeg - autoSteer) > 5f || vs.brake != autoBrake)) { autoSteer = vs.steeringDeg; autoBrake = vs.brake; autoAt = now }
        if (autoOn && demo == null) autoOn = false
        if (autoOn) { if (demoDone && autoEnd == 0L) autoEnd = now; if (autoEnd > 0 && now - autoEnd > 5000) autoNext(); return }
        if (autoAt == 0L) autoAt = now
        if (!autoSet || blocked || now - autoAt < 60_000 || demo != null && !demoDone) return
        askV.visibility = View.GONE; autoBack = if (isCourse()) DAILY else stageIdx; goHome(); autoOn = true; autoNext() }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) { autoAt = System.currentTimeMillis(); autoEat = false
            if (autoOn) { val r = android.graphics.Rect(); val own = intArrayOf(R.id.demoBtn, R.id.ssokGo).any { id -> v<View>(id).let { it.isShown && it.getGlobalVisibleRect(r) && r.contains(e.rawX.toInt(), e.rawY.toInt()) } }; autoStop(!own); if (!own) autoEat = true } }
        return if (autoEat) true else super.dispatchTouchEvent(e) }

    // ---- 프레임 루프 ----
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(nowNs: Long) {
            val dt = if (lastFrameNs == 0L || paused()) 0.0 else ((nowNs - lastFrameNs) / 1e9).coerceAtMost(0.05); lastFrameNs = nowNs   // 확인창 · 설정 · 덮은 화면을 보는 동안은 멈춘다(웹 paused 와 같다)
            val now = System.currentTimeMillis()
            fun input() = if (sim) VehicleState(steeringDeg = simSteer.toFloat(), signal = if (running) simSignal else Signal.OFF, brake = simBrakeD >= GameEngine.BRAKE_STOP, brakeDepth = simBrakeD.toFloat(), hazardLights = simHaz, gear = GearState.PARK, sourceName = "sim")
                      else vs.copy(signal = if (running) simSignal else Signal.OFF, hazardLights = if (vs.hazardFromCar) vs.hazardLights else simHaz)   // 기어는 늘 화면 레버(PM 2026-11-03), 실차 깜빡이는 계기판 화살표에만
            var inp = input()
            if (!hazOnScreen && vs.hazardLights != lastCarHaz) { lastCarHaz = vs.hazardLights; syncHaz() }
            val d = demo
            if (d != null) { if (!sim && running && abs(vs.steeringDeg - demoSteer0) > 20f) { load(true); inp = input() }   // 실차에서 핸들을 돌리면(시연을 시작할 때 각도에서 20° 넘게 — 처음부터 돌아가 있던 핸들 때문에 시연이 바로 꺼지던 것, 본선 준비 2026-12-03) 시연 끝. 입력은 load 뒤에 다시(시연의 비상등·D 가 한 프레임 새어 연습이 3/7 에서 시작하던 것, 에뮬레이터 2026-11-03)
                // 시연은 말을 기다린다(PM 2026-12-03 "목소리와 자막 타이밍이 다르다"): 서 있는 동안 자막이 바뀌려는데 앞 문장을 아직 읽는 중이면 그 자리에서 말이 끝날 때까지(최대 5초). 자막 = 지금 읽는 문장. 시안과 같다
                else if (demoHold != null && coach.speakingNow && now < demoHoldUntil) inp = demoHold!!
                else { demoHold = null; val di = d.step(engine, dt); val ni = di.copy(signal = if (running) di.signal else Signal.OFF, gear = GearState.PARK); val was = demoLast
                    if (d.caption != demoCapShown && sound && coach.speakingNow && was != null && lastSpeed == 0.0) { demoHold = was; demoHoldUntil = now + 5000; inp = was } else { inp = ni; demoLast = ni; demoCapShown = d.caption
                    simSteer = di.steeringDeg.toDouble(); simSignal = di.signal; simBrakeD = if (di.brake) 1.0 else 0.0; simHaz = di.hazardLights; brake.set(simBrakeD, di.brake); syncHaz()
                    demoCap = d.caption; val end = d.done; val e = if (end) View.VISIBLE else View.GONE; if (v<View>(R.id.ssokBox).visibility != e) { v<TextView>(R.id.ssokT).let { it.text = if (d.mistake != null) "일찍 풀면 비뚤어져요" else "쏙!"; it.textSize = if (d.mistake != null) 40f else 72f }; v<View>(R.id.ssokBox).visibility = e; v<View>(R.id.ssokDim).visibility = e }   // 시연이 끝나면 가운데 판
                    if (d.done && !demoDone) { demoDone = true; if (d.mistake != null) sfx.hit() else sfx.parked() } } } }
            val snap = engine.tick(inp, dt); lastSpeed = snap.v
            if (snap.gearRefused && demo == null) { simSignal = GameEngine.sigOfGear(snap.gear); clusterMsg = "브레이크를 밟은 채 기어를 바꿔요"; clusterMsgUntil = now + 2000; sfx.gear(); coach.sayRecorded("브레이크를 밟은 채 기어를 바꿔요") }
            val steer = inp.steeringDeg.toDouble(); val blink = (now / 400) % 2 == 0L; val hazOn = inp.hazardLights
            cam.snap = snap; cam.steer = steer; cam.guide = guide; cam.invalidate()
            if (blink != blinkWas) { blinkWas = blink; if (hazOn && running && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED) { if (blink) sfx.tick() else sfx.tock() } }   // 비상등 틱·톡(조용히)
            top.snap = snap; top.steer = steer; top.guide = guide; top.blink = hazOn && blink; top.invalidate()
            mir.snap = snap; mir.blink = hazOn && blink; mir.invalidate()
            wheel.steer = steer
            if (!sim) { brake.set(if (inp.brake) 1.0 else 0.0, inp.brake); syncHaz() }
            if (snap.gear != lastGear) { if (snap.gear == "R" && lastGear != null && mir.dip != "off") clusterSay(if (mir.dip == "both") "후진이라 미러를 내렸어요" else "후진이라 오른쪽 미러를 내렸어요", 1500); lastGear = snap.gear }
            if (snap.gear != "N") gearSc = engine.scenario   // 이 판에서 P 를 한 번 벗어났다
            run { val fin = snap.phase == Phase.PARKED || snap.phase == Phase.ENDED || gearSc !== engine.scenario; litG = if (fin) "P" else snap.gear; stalk.set(litG); val b = v<Button>(R.id.pBtn); if (b.isActivated != fin) { b.isActivated = fin; b.background = PartDrawable("btn_n", resources.displayMetrics.density, lit = fin); b.setTextColor(if (fin) Part.INK else Part.WHITE) } }   // 출발 전과 P 로 끝낸 뒤에는 P 만 켜진다: 기어는 언제나 하나(웹 litG 와 같다)
            cam.lookStep(snap.reverse, snap.hazard != null, now)
            setT(R.id.camLabel, if (snap.reverse) "후방 카메라" else "전방 카메라"); run { val want = if (live?.ready == true && !snap.reverse) View.GONE else View.VISIBLE; val l = v<View>(R.id.camLabel); if (l.visibility != want) l.visibility = want }   // 3D 의 전진 화면은 카메라가 아니라 앞유리로 본 모습
            // 돌발 · 부딪힘 경고: 위 줄을 통째로 덮는 빨간 띠 한 곳(웹 .hazBanner)
            if (snap.hits > lastHits && snap.hazard == null) { bumpUntil = now + 1200; bumpMsg = Regex("^(.*닿았어요)").find(snap.hint)?.value ?: "부딪혔어요" }; lastHits = snap.hits
            run { val h = snap.hazard; val hz = snap.flash != null && h != null && h.hitT < 0 && !h.wasStopped; val bump = !hz && running && demo == null && done.visibility != View.VISIBLE && bumpMsg.isNotEmpty() && (now < bumpUntil || snap.v != 0.0 && snap.phase == Phase.HIT && engine.touching)
                val b = v<View>(R.id.hazBanner); if (hz) setT(R.id.hazBanner, "${snap.flash}! 멈춰요") else if (bump) setT(R.id.hazBanner, bumpMsg + if (snap.v != 0.0) ". 멈춰요" else ""); val w = if (hz || bump) View.VISIBLE else View.GONE; if (b.visibility != w) b.visibility = w }
            if (snap.hazStats.total != lastHazTotal) { lastHazTotal = snap.hazStats.total; if (snap.hazard != null) { sfx.hazard(); sfx.vibrate(longArrayOf(120, 60, 120, 60, 120)) } }
            if (snap.phase == Phase.HIT && lastPhase != Phase.HIT) { sfx.hit(); sfx.vibrate(longArrayOf(80, 40, 80)) }; lastPhase = snap.phase
            // 연습하기 모드: 한 단계씩, 한 것을 확인하면 ✓ 팝업 + 다음. 공식 자리 단계(k = 2)엔 어라운드뷰에 '여기서 멈춤' 점선
            if (demo == null && running) { if (hazOn) gd.haz = true; gd.d = snap.gear == "D" || gd.d && snap.elapsed > 0.4 }   // 안내를 끈 동안에도 센다
            if (coachMode == "on" && demo == null && running) {   // 점수 모드에서 안내를 켜도 초록 선 · 단계 · 테두리가 같이 켜진다(외부 평가 24차)
                val gs = guideSteps(snap); var k = gs.indexOfFirst { !it.done }; if (k < 0) k = gs.size - 1
                if (gd.lastStep >= 0 && k > gd.lastStep && (gd.lastStep > 0 || gd.haz)) { clusterSay("✓ " + gs[gd.lastStep].ok, 1400); sfx.gear() }
                if (k != gd.lastStep && coachMode == "hint") hintUntil = maxOf(hintUntil, now + 2500)   // 새 단계는 2.5초 보여 주고 사라진다
                val alert = snap.hazard != null || snap.phase == Phase.HIT; gd.lastStep = k; guideNow = GuideNow(k, gs.size, if (alert || k >= 3) snap.hint else gs[k].t, if (alert || k >= 3) snap.hint else gs[k].say) } else guideNow = null
            if (engine.pose.x >= engine.scenario.formulaX - 0.1 || snap.gear == "R") demoArrived = true
            // 뒷바퀴가 아니라 앞범퍼가 닿을 자리에 긋는다(보는 사람은 앞코를 선에 맞춘다) — 웹 dvStop 과 같은 식
            val gk = guideNow?.k; val revTurn = engine.scenario.kind == app.parkingcoach.sim.Kind.PERP_REV && (if (gk != null) gk > 3 && snap.coachStep == 3 else demoCap.startsWith("뒷바퀴"))   // 비스듬히 나가는 동안: 뒷바퀴가 설 자리
            val clear = snap.hazard == null && snap.phase != Phase.HIT && !engine.recovering
            val stop = if (clear && revTurn) Scenario.turnStop(engine.model.spec, engine.scenario.slot, snap.pose).let { app.parkingcoach.render.StopMark(it.x, it.y, it.heading) } else if (snap.hazard == null && snap.phase != Phase.HIT && !engine.recovering && (guideNow?.k == 2 || guideNow?.k == 3 || (demo != null && !demoArrived && snap.gear == "D"))) { val bp = engine.model.bumper(snap.pose, false); app.parkingcoach.render.StopMark(engine.scenario.formulaX - 0.15 + kotlin.math.hypot(bp.x - snap.pose.x, bp.y - snap.pose.y), engine.scenario.start.y) } else null
            top.stopMark = stop; cam.stopMark = stop
            // 지금 누를 것에 파란 테두리(웹 .want 와 같다)
            run { val gn = guideNow; val on = gn != null && coachMode == "on" && snap.hazard == null && v<View>(R.id.ssokDim).visibility != View.VISIBLE; val tx = gn?.t ?: ""; val last = gn != null && (gn.k == gn.n - 1 || tx.startsWith("P를"))
                val wg = if (!on || gn!!.k == 0 || last) "" else if (gn.k == 1 || "D에" in tx) "D" else if ("R에" in tx) "R" else ""
                // 단계 안내가 없을 때(시연 · 점수 모드)는 위 줄 문장이 말하는 부품에. 시연에서는 이미 켜졌어도 그 문장이 보이는 동안 켜 둔다(웹과 같다)
                val dm = demo != null; val q = if (gn == null && running && !demoDone && snap.hazard == null) lastText[R.id.hintTxt]?.toString() ?: "" else ""
                want(R.id.hazBtn, on && gn!!.k == 0 && !hazOn || q.startsWith("비상등을 켜") && (dm || !hazOn)); val qg = if ("D에 넣" in q) "D" else if ("R에 넣" in q) "R" else ""
                stalk.want = if (qg.isNotEmpty()) (if (dm || litG != qg) qg else "") else if (snap.gear == wg) "" else wg; want(R.id.pBtn, on && last && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED || q.startsWith("P를")) }
            top.ghostCar = if (coachMode == "on" && demo == null && engine.started && !snap.inSlot && snap.phase != Phase.PARKED) top.ghostCarNow(snap.pose) else null
            val sens = Scene.sensors(snap, engine.scenario); val near = sens.filter { if (snap.reverse) it.du <= 0 else it.du >= 0 }.minOfOrNull { it.d } ?: 9.0
            v<app.parkingcoach.render.PdwView>(R.id.pdw).set(Scene.pdwLevel(near))
            if (running && near < 1.2 && snap.v != 0.0 && now > pdwNext) { if (near < 0.3) sfx.pdwCont() else sfx.pdw(); sfx.vibrate(longArrayOf(if (near < 0.3) 60 else 25)); pdwNext = now + (if (near < 0.3) 130 else if (near < 0.6) 300 else 650) }
            if (running && snap.gear == "R" && revGear != "R") sfx.rev(); revGear = if (running) snap.gear else ""   // 후진 경고음은 R 에 넣을 때 한 번(PM 2026-12-03 — 내내 울리면 거리 경고음이 안 들린다. 종전 0.65초마다)
            if (running && sound && !paused()) { if (demo != null) coach.say(demoCap) else if (snap.hazard != null && snap.flash != null) coach.say("${snap.hazard.type.label}! 멈춰요", urgent = true) else coach.say(coachTxt(snap, hazOn)) }   // 화면에 보이는 문장을 그대로 읽는다
            music.parking = running && snap.gear != "N" && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED   // 주차 중엔 음악을 줄여 둔다(현대·기아 '주차 안전 우선')
            sfx.engine(running && sound && snap.phase != Phase.READY && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED, kotlin.math.abs(snap.v) * 3.6)
            val sigOn = if (sim) Signal.OFF else vs.signal   // 계기판 화살표 = 진짜 깜빡이(실차) · 비상등. 엔진의 signal 은 기어 통로라 쓰지 않는다
                        val realP = sim || vs.gear != GearState.OTHER
            // 클러스터 패널(시안 drawCluster 와 같은 값): 속도·가상 기어·깜빡이·브레이크·시간·핸들 각도
            v<ClusterView>(R.id.panel).set(ClusterData(kmh = abs(snap.v) * 3.6, gear = litG, realP = realP,
                sigL = (sigOn == Signal.LEFT || hazOn) && blink, sigR = (sigOn == Signal.RIGHT || hazOn) && blink, brakeD = snap.brakeDepth.toDouble(), latch = brake.latch,
                steer = steer, elapsed = snap.elapsed, hits = snap.hits, src = if (sim) "sim" else if (!vs.hazardFromCar) "pleos-haz" else "pleos", msg = if (now < clusterMsgUntil) clusterMsg else ""))
            // 위 메뉴: 운전 화면만 보일 때는 숨기고, 덮은 화면(홈 · 팁 · 화면 가이드 · 기록 · 준비 · 미러 · 결과)이 있으면 보인다
            run { val dn = done.visibility == View.VISIBLE; val ov = ovOpen(); val over = setup.visibility == View.VISIBLE || dn || ov
                val want = if (over) View.VISIBLE else View.GONE; val dk = v<View>(R.id.dock); if (dk.visibility != want) dk.visibility = want
                val b = v<Button>(R.id.dPlay); val w = if (ov && (dn || running && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED)) View.VISIBLE else View.GONE; if (b.visibility != w) b.visibility = w; setT(R.id.dPlay, if (dn) "결과 보기" else "이어 하기")
                liveFrame(snap, steer, over) }
            val gn = guideNow
            setT(R.id.step, if (demo != null) (if (demoDone) "" else if (demoMistake != null) "실수" else "시연") else if (coachMode == "off" || gn == null) "" else if (engine.rerouting && !gn.t.startsWith("P를 눌러 주차")) "" else "${if (gn.t.startsWith("P를 눌러 주차")) gn.n else gn.k + 1} / ${gn.n}")
            run { val dd = demo; val t = if (dd != null) (if (demoDone) "시연이 끝났어요" else demoCap) else if (snap.hazard == null) coachTxt(snap, hazOn) else lastText[R.id.hintTxt]?.toString() ?: ""; setT(R.id.hintTxt, t); stepIcon(t)
                run { val st = v<View>(R.id.step); val w = if (lastText[R.id.step].isNullOrEmpty()) View.GONE else View.VISIBLE; if (st.visibility != w) st.visibility = w }
                setT(R.id.demoBtn, if (dd != null) "직접 하기" else "시연 보기"); run { val b = v<View>(R.id.demoBtn); val w = if (dd != null && demoDone) View.INVISIBLE else View.VISIBLE; if (b.visibility != w) b.visibility = w }   // 다음 할 일은 가운데 창이 말한다
                wantBrake(t, snap); steerPill(if (!demoDone && snap.hazard == null) t else "", steer, dd == null) }
            run { val block = !sim && (vs.gear == GearState.OTHER || vs.driving); v<View>(R.id.gate).visibility = if (block) View.VISIBLE else View.GONE
                if (vs.driving != wasDriving) { wasDriving = vs.driving; if (vs.driving) { v<TextView>(R.id.gate).text = "주행 중에는 쓸 수 없어요.\n차를 세우고 P에 두면 이어서 할 수 있어요."; if (music.playing) music.toggle(); sfx.engine(false, 0.0); coach.stop(); if (sound) coach.sayRecorded("주행 중에는 쓸 수 없어요. 차를 세우고 P에 두면 이어서 할 수 있어요.") } else v<TextView>(R.id.gate).text = GATE_P } }
            autoStep(now, v<View>(R.id.gate).visibility == View.VISIBLE)
            if (toastUntil > 0 && now > toastUntil) { v<View>(R.id.toast).visibility = View.GONE; toastUntil = 0 }
            // 운전 중 안내 말은 카메라 위에(웹 .dv-msg): 계기판이 핸들 뒤로 가서 거기 두면 가려진다. ✓ 확인 표시는 띄우지 않는다(PM 2026-12-03)
            if (running && clusterMsg.isNotEmpty() && !clusterMsg.startsWith("✓") && now < clusterMsgUntil) { setT(R.id.toast, clusterMsg); v<View>(R.id.toast).visibility = View.VISIBLE; toastUntil = clusterMsgUntil }
            val parkedNow = snap.phase == Phase.PARKED || snap.phase == Phase.ENDED; if (parkedNow && !wasParked && demo == null) showDone(); wasParked = parkedNow
            if (done.visibility == View.VISIBLE) v<ReplayView>(R.id.replay).invalidate()
            if (mirprac.visibility == View.VISIBLE) drawMp()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(b: Bundle?) {
        applyLook(); super.onCreate(b)
        setContentView(R.layout.activity_main)
        coach = Coach(this); sfx = Sfx(this)
        sound = prefs.getBoolean("sound", true); sfx.enabled = sound
        spec = CarSpec.byKey(prefs.getString("car", "AVANTE")); stageIdx = prefs.getInt("stage", 0).coerceIn(0, Stages.ALL.size); homeTab = tabOf(stageIdx); weakOf()?.let { stageIdx = it; homeTab = 0 }   // 틀린 연습이 있으면 그것부터
        v<TextView>(R.id.gate).text = GATE_P
        fun spin(sp: Spinner, items: List<String>) { sp.adapter = ArrayAdapter(this, R.layout.spin_item, android.R.id.text1, items).apply { setDropDownViewResource(R.layout.spin_drop) } }
        spin(v(R.id.fKind), Kind.values().map { it.label }); spin(v(R.id.fTier), Tier.ALL.map { it.name }); spin(v(R.id.fSide), Side.values().map { it.label }); spin(v(R.id.fHaz), listOf("돌발 없음", "돌발 1회", "돌발 2회")); neighOpts()
        v<Spinner>(R.id.fTier).setSelection(1); v<Spinner>(R.id.fNeigh).setSelection(1)
        for (id in listOf(R.id.fKind, R.id.fTier, R.id.fNeigh, R.id.fSide, R.id.fHaz)) v<Spinner>(id).onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onItemSelected(p: AdapterView<*>?, vv: View?, pos: Int, i: Long) { if (id == R.id.fKind) neighOpts(); if (setup.visibility == View.VISIBLE && stageIdx == FREE) renderSetupPane() }; override fun onNothingSelected(p: AdapterView<*>?) {} }

        source = if (PleosVehicleSource.isAvailable(this)) PleosVehicleSource(this) else SimulatedVehicleSource()
        sim = source is SimulatedVehicleSource
        source.start { vs = it }
        wheel.interactive = sim; brake.interactive = sim

        engine = GameEngine(spec, seed = seed); newSeed(); load(true); renderList(); renderSetupPane(); setup.visibility = View.VISIBLE; setDock(R.id.dHome)

        // 클러스터 입력(시뮬 모드)
        wheel.onTouchStart = { userInput() }; wheel.onChange = { simSteer = it }; wheel.onLock = { sfx.lock() }
        brake.onTouchStart = { userInput() }; brake.onChange = { simBrakeD = it }
        // 컬럼 레버: 끌거나 눌러 D/N/R. 실차도 화면 레버(PM 2026-11-03: 깜빡이를 기어로 쓰면 사각지대 영상이 뜨고, 현대·기아는 비상등을 켜면 깜빡이가 듣지 않는다)
        stalk.onGear = { g -> userInput(); if (g == "N") gearSc = engine.scenario; setSignal(GameEngine.sigOfGear(g)) }
        for (id in listOf(R.id.pBtn, R.id.hazBtn)) { val b = v<Button>(id); Sprites.attach(b); b.background = PartDrawable("btn_n", resources.displayMetrics.density) }   // 조종칸 = 실제 부품 사진
        // P = 주차 끝(PM 2026-10-27): 멈춘 뒤 누르면 결과(칸 안이면 쏙, 아니면 '아직'), 움직이는 중이면 패널 안내
        v<View>(R.id.pBtn).setOnClickListener { if (demo != null) load(true); when (engine.finish()) { GameEngine.Finish.MOVING -> clusterSay("멈춘 뒤 P를 눌러요"); GameEngine.Finish.IDLE -> if (!engine.started) clusterSay("브레이크를 밟고 시작해요") else if (engine.phase == Phase.DRIVING || engine.phase == Phase.READY) clusterSay("아직 출발하지 않았어요"); GameEngine.Finish.OK -> { sfx.pclick(); sfx.vibrate(longArrayOf(30, 40, 30)) } } }
        // 음악(assets/music, PM SUNO 연주곡): 설정 창의 이전 · 재생 · 다음 + 더킹
        music = Music(this); music.onEmpty = { toast("재생할 음악이 없어요") }; music.onState = { on -> val pb = v<android.widget.ImageButton>(R.id.mPlay); pb.setImageResource(if (on) R.drawable.ic_mpause else R.drawable.ic_mplay); pb.contentDescription = if (on) "음악 멈춤" else "음악 재생"; setT(R.id.mTitle, music.title) }
        setT(R.id.mTitle, if (music.isEmpty) "음악 없음" else music.title)
        sfx.onDuck = { music.duck() }; coach.onDuck = { music.duck() }
        v<View>(R.id.mPlay).setOnClickListener { music.toggle() }; v<View>(R.id.mPrev).setOnClickListener { music.prev() }; v<View>(R.id.mNext).setOnClickListener { music.next() }
        val lookL = mapOf("light" to "밝게", "dark" to "어둡게", "auto" to "자동"); fun lookSync() { setT(R.id.lookVal, lookL.getValue(prefs.getString("look", "light") ?: "light")); v<View>(R.id.lookBtn).contentDescription = "화면 밝기 " + v<TextView>(R.id.lookVal).text }; lookSync()
        v<View>(R.id.lookBtn).setOnClickListener { val o = lookL.keys.toList(); prefs.edit().putString("look", o[(o.indexOf(prefs.getString("look", "light")) + 1) % 3]).apply(); lookSync(); applyLook() }
        v<View>(R.id.dSet).setOnClickListener { menu(true) }   // 홈에서도 같은 설정 창
        // R 연동 미러: 양쪽(기본) · 오른쪽 · 끔 (⋯ 안, PM 2026-10-27 "왼쪽은 안 되나")
        val dipL = mapOf("both" to "양쪽 내림", "right" to "오른쪽 내림", "off" to "안 내림"); var dip = prefs.getString("mirDip", "both") ?: "both"; fun dipSync() { mir.dip = dip; setT(R.id.dipVal, dipL[dip] ?: ""); v<View>(R.id.dipBtn).contentDescription = "후진 미러 " + dipL[dip] }; dipSync()
        v<View>(R.id.dipBtn).setOnClickListener { val o = listOf("both", "right", "off"); dip = o[(o.indexOf(dip) + 1) % 3]; prefs.edit().putString("mirDip", dip).apply(); dipSync() }
        // 미러 하나: 탭 = 반대쪽(오른쪽 위 단추도), 끌기 = 각도, 두 번 = 원위치
        cam.draggable = true; mir.adjustable = true; mir.onReset = { mirReset() }; mir.onTap = { mirFlip() }; v<View>(R.id.mirSw).setOnClickListener { mirFlip() }
        v<View>(R.id.hazBtn).setOnClickListener { if (!hazOnScreen) { toast("차의 비상등 버튼을 눌러 주세요"); return@setOnClickListener }; userInput(); simHaz = !simHaz; syncHaz() }
        v<View>(R.id.demoBtn).setOnClickListener { if (demo != null) takeOver() else guard("demo") { load(true, true); start() } }   // 시연 중에는 '직접 하기'
        v<View>(R.id.ssokGo).setOnClickListener { takeOver() }
        autoSet = prefs.getBoolean("auto", false); sw(R.id.autoBtn, autoSet); v<View>(R.id.autoBtn).setOnClickListener { autoSet = !autoSet; prefs.edit().putBoolean("auto", autoSet).apply(); sw(R.id.autoBtn, autoSet) }
        v<View>(R.id.coachBtn).setOnClickListener { coachMode = if (coachMode == "on") "off" else "on"; if (mode != "score") prefs.edit().putString("coach", coachMode).apply() else scoreCoach = coachMode; syncCoachUi() }
        v<View>(R.id.guideBtn).setOnClickListener { guide = !guide; sw(R.id.guideBtn, guide) }; sw(R.id.guideBtn, guide)
        // 설정 창: ⋯ · 홈의 설정 · 창 밖 · 닫기
        v<View>(R.id.moreBtn).setOnClickListener { menu(!more) }; v<View>(R.id.moreMenu).setOnClickListener { menu(false) }; v<View>(R.id.moreClose).setOnClickListener { menu(false) }
        v<View>(R.id.soundBtn).setOnClickListener { v<View>(R.id.dSound).performClick() }; syncSound()
        v<View>(R.id.resetBtn).setOnClickListener { if (demo != null) load(true, true, demoMistake) else guard("again") { load(true) } }
        // 카메라 화면을 끌어도 핸들(시뮬)
        if (use3d) live = LiveScene(this, v<View>(R.id.drive).parent as android.view.ViewGroup, { if (v<View>(R.id.setup).visibility == View.VISIBLE) livePreview() }) { if (live?.ready != true) liveMode(0); livePreview() }.also { it.start() }
        // 홈
        paintInit()
        for ((id, k) in listOf(R.id.carAvante to CarSpec.AVANTE, R.id.carGrandeur to CarSpec.GRANDEUR, R.id.carTucson to CarSpec.TUCSON)) v<Button>(id).setOnClickListener { spec = k; prefs.edit().putString("car", spec.key).apply(); renderList(); renderSetupPane() }
        v<View>(R.id.startBtn).setOnClickListener { prefs.edit().putInt("stage", min(stageIdx, Stages.ALL.size)).apply(); mode = "score"; load(true); start() }   // 미리보기에서 본 그 상황으로
        v<View>(R.id.startGuide).setOnClickListener { prefs.edit().putInt("stage", min(stageIdx, Stages.ALL.size)).apply(); mode = "guide"; load(true); start() }
        v<View>(R.id.startDemo).setOnClickListener { mode = "demo"; load(true, true); start() }
        v<View>(R.id.startMistake).setOnClickListener { mode = "demo"; load(true, true, "early"); start() }   // 실수 보기(오류 훈련)
        v<View>(R.id.toScore).setOnClickListener { guard("score") { mode = "score"; if (isCourse() && course != null) courseAgain() else load(true); start() } }
        // 결과
        v<View>(R.id.again).setOnClickListener { redo(true) }; v<View>(R.id.againPri).setOnClickListener { redo(true) }; v<View>(R.id.againNew).setOnClickListener { redo(false) }
        v<View>(R.id.next).setOnClickListener { if (lost() == "rec") guard { nextStage() } else nextStage() }
        v<ReplayView>(R.id.replay).let { r -> r.ask = { p, st, cb -> val L = live; if (L == null) cb(null) else L.still(null, p, st, r.width, r.height, !Scene.night(this), r.frame, cb) } }
        v<View>(R.id.rpPlay).setOnClickListener { v<ReplayView>(R.id.replay).play() }
        v<View>(R.id.saveRec).setOnClickListener { saveRec() }
        // 확인창: 창 밖 = 아무것도 안 함
        v<View>(R.id.askYes).setOnClickListener { askClose(askYes) }; v<View>(R.id.askNo).setOnClickListener { askClose(askNo) }; v<View>(R.id.ask).setOnClickListener { askClose(null) }
        // 독
        v<View>(R.id.dHome).setOnClickListener { if (running) guard { goHome() } else goHome() }; v<View>(R.id.backBtn).setOnClickListener { guard { goHome() } }   // 운전 화면에는 메뉴가 없다: ‹ 로 나간다
        v<View>(R.id.dLb).setOnClickListener { openPage(recs) }; v<View>(R.id.dTips).setOnClickListener { openPage(tips) }; v<View>(R.id.tabToHelp).setOnClickListener { openPage(help) }; v<View>(R.id.tabToTips).setOnClickListener { openPage(tips) }
        v<View>(R.id.dPlay).setOnClickListener { openPage(null) }   // 이어 하기 · 결과 보기: 덮은 화면만 걷는다
        v<View>(R.id.helpBtn).setOnClickListener { menu(false); openPage(help) }
        helpCam()
        // 타기 전 준비: 팁 카드 [해 보기] → 옆모습 운전석(의자·핸들) · 룸미러 · 사이드미러(거울 맞추기)
        for ((id, k) in listOf(R.id.prepSeatBtn to "seat", R.id.prepWheelBtn to "wheel", R.id.prepRoomBtn to "room", R.id.prepSideBtn to "side", R.id.prepTabSeat to "seat", R.id.prepTabWheel to "wheel", R.id.prepTabRoom to "room")) v<View>(id).setOnClickListener { prepOpen(k) }
        v<View>(R.id.prepShuffle).setOnClickListener { val p = prepView; when (p.tab) { "room" -> { p.mx = (if (Math.random() < 0.5) -1 else 1) * (14 + Math.random() * 24); p.my = (Math.random() - 0.5) * 50 }; "wheel" -> p.wheel = listOf(0.0, 2.0).filter { it != p.wheel }.random(); else -> p.seat = listOf(0.0, 1.0, 3.0, 4.0).filter { it != p.seat }.random() }; p.invalidate(); prepUpdate() }
        prepView.onChange = { prepUpdate() }; prepBadges()
        v<View>(R.id.dSound).setOnClickListener { sound = !sound; sfx.enabled = sound; prefs.edit().putBoolean("sound", sound).apply(); syncSound()
            if (sound) { sfx.gear(); if (musicMuted) { musicMuted = false; music.toggle() } } else { coach.stop(); if (music.playing) { musicMuted = true; music.toggle() } } }   // 무음 = 음악도 멈춤, 다시 켜면 이어서(PM 2026-10-28, 시안과 같다)
        // 거울 맞추기
        v<View>(R.id.dMir).setOnClickListener { if (mirprac.visibility != View.VISIBLE) mpOpen() }
        v<View>(R.id.mpUsual).setOnClickListener { mpPitch = 0.0; mpYaw = 18.0 }; v<View>(R.id.mpPark).setOnClickListener { mpPitch = 16.0; mpYaw = 18.0 }
        v<View>(R.id.mpReset).setOnClickListener { mpPitch = Math.random() * 3; mpYaw = 30 + Math.random() * 10 }
        v<MirrorView>(R.id.mpMirror).setOnTouchListener { vw, e -> when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { mpDrag = floatArrayOf(e.x, e.y, mpPitch.toFloat(), mpYaw.toFloat()); vw.parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> mpDrag?.let { mpYaw = (it[3] + (e.x - it[0]) * 0.12).toDouble().coerceIn(0.0, 45.0); mpPitch = (it[2] + (e.y - it[1]) * 0.12).toDouble().coerceIn(-5.0, 24.0) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { mpDrag = null; vw.performClick() } }; true }
        // 오프닝
        val opening = v<View>(R.id.opening)
        // 오프닝 '주차, 한 번에, 쏙.' → 홈이 뜨면 인사 한 번(녹음이 있을 때만, PM 2026-12-03)
        val greet = { if (opening.visibility != View.GONE) { opening.visibility = View.GONE; if (sound) { coach.then("안녕하세요. 쏙입니다."); opening.postDelayed({ if (sound && !running) coach.then("오늘은 어떤 주차를 연습할까요?") }, 400) } } }
        opening.setOnClickListener { greet() }; opening.postDelayed({ greet() }, 4200)
        restoreKeep()
        opening.postDelayed({ if (sound && opening.visibility != View.GONE) coach.sayRecorded("주차, 한 번에, 쏙.") }, 700)
    }

    // 프레임 루프는 보이는 동안(onStart~onStop). Pleos 는 깜빡이를 켜면 사각지대 카메라 창(CarEvsBlindSpotCameraPreviewActivity)을 띄워
    // 이 앱이 보이는 채로 onPause 된다(에뮬레이터 2.1.0 실측) — onResume/onPause 로 묶으면 D·R 을 넣는 순간 게임이 멈춘다.
    override fun onStart() { super.onStart(); live?.resume(); lastFrameNs = 0L; Choreographer.getInstance().postFrameCallback(frame) }
    override fun onStop() { super.onStop(); Choreographer.getInstance().removeFrameCallback(frame); sfx.engineStop(); live?.pause() }
    override fun onDestroy() { super.onDestroy(); live?.destroy(); source.stop(); coach.release(); music.release() }

    companion object {
        /** 테스트(웹뷰가 없는 곳)에서는 끈다 */ var use3d = true
        const val GATE_P = "주차 연습은 기어 P에서만 할 수 있어요.\n차를 세우고 P에 두면 이어서 할 수 있어요."
    }
}
