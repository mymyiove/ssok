package app.parkingcoach

import kotlin.math.roundToInt
import android.graphics.Color
import android.os.Bundle
import android.text.Html
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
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
        simSteer = k.steer; wheel.steer = k.steer; brake.set(k.brake, k.latch); simBrakeD = k.brake; simHaz = k.haz; simSignal = k.signal; syncHaz(); if (k.more && !more) v<Button>(R.id.moreBtn).performClick(); if (k.music) music.toggle() }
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
    private var mpPitch = 2.0; private var mpYaw = 32.0; private var mpEngine: GameEngine? = null; private var mpSnap: GameSnapshot? = null; private var mpDrag: FloatArray? = null

    private class Course(val list: List<Int>, var i: Int = 0, val s: Array<GameEngine.Score?> = arrayOfNulls(3))
    private val FREE = Stages.ALL.size; private val DAILY = FREE + 1; private val COURSE = FREE + 2; private val DAILY3 = FREE + 3
    private fun isCourse() = stageIdx == COURSE || stageIdx == DAILY3   // 3개 연속(졸업 코스 · 오늘 3개)
    private val COACH_LABEL = mapOf("on" to "안내 켬", "off" to "안내 끔"); private val GOAL = "파란 칸에 차를 넣어요"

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
    private fun setT(id: Int, t: CharSequence) { val prev = lastText[id]; if (prev != null && prev.toString() == t.toString()) return; lastText[id] = t; val tv = v<TextView>(id); if (id == R.id.hintTxt || id == R.id.demoCap) fitLine(tv, t); tv.text = t }
    /** 지금 할 일 줄은 자르지 않는다: 자리(maxWidth)에 안 들어가면 글자를 34 → 24sp 까지 줄인다 */
    private fun fitLine(tv: TextView, t: CharSequence) { var sp = 34f; tv.textSize = sp; while (sp > 24f && tv.paint.measureText(t.toString()) > tv.maxWidth - 2) { sp -= 1f; tv.textSize = sp } }
    /** 낱말 안에서 줄이 바뀌지 않게(굽어/요): 글자 사이에 폭 없는 붙임표(U+2060) */
    private fun keep(t: String) = t.split(" ").joinToString(" ") { w -> w.toList().joinToString("\u2060") }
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
    private fun stripNo(t: String) = t.replace(Regex("^\\d+\\. "), "").replace(Regex("^\\[[^]]*] "), "")
    private fun stripTier(t: String) = t.replace(Regex("^\\d+\\. \\[[^\\]]+\\] "), "")

    // ---- 리더보드(이 기기): 키 lb.<스테이지>.<차종>, 값 "total|name|date|pen|clean;..." ----
    private data class Rec(val total: Int, val name: String, val date: String, val time: Double, val clean: Boolean)
    private fun lbKey(idx: Int = stageIdx) = "pt." + (when (idx) { FREE -> "free"; DAILY -> "daily." + daily().key; COURSE -> "course"; DAILY3 -> "daily3." + daily().key; else -> Stages.ALL[idx].no.toString() }) + "." + spec.key
    private fun lbList(key: String = lbKey()): MutableList<Rec> = prefs.getString(key, "")!!.split(";").filter { it.isNotBlank() }.mapNotNull { val f = it.split("|"); if (f.size < 5) null else Rec(f[0].toInt(), f[1], f[2], f[3].toDouble(), f[4] == "1") }.sortedWith(lbCmp).toMutableList()
    private val lbCmp = compareByDescending<Rec> { it.total }.thenBy { it.time }   // 점수가 높은 쪽, 같으면 빠른 쪽
    private fun lbRank(s: GameEngine.Score) = lbList().count { it.total > s.total || it.total == s.total && it.time < s.elapsed } + 1
    private fun lbAdd(r: Rec): Int { val l = lbList(); l += r; l.sortWith(lbCmp); val topL = l.take(10)
        prefs.edit().putString(lbKey(), topL.joinToString(";") { "%d|%s|%s|%.1f|%s".format(it.total, it.name, it.date, it.time, if (it.clean) "1" else "0") }).apply(); return topL.indexOf(r) + 1 }
    private fun renderLb() { val l = lbList()
        v<TextView>(R.id.lbTitle).text = "TOP 5 · ${spec.name}"   // 스테이지는 오른쪽 제목이 말한다(PM 2026-10-28)
        v<TextView>(R.id.lbBody).typeface = if (l.isEmpty()) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.MONOSPACE; v<android.widget.LinearLayout>(R.id.lbBox).gravity = if (l.isEmpty()) android.view.Gravity.CENTER else android.view.Gravity.TOP; v<View>(R.id.lbTitle).visibility = if (l.isEmpty()) View.GONE else View.VISIBLE; v<View>(R.id.lbIcon).visibility = if (l.isEmpty()) View.VISIBLE else View.GONE; v<TextView>(R.id.lbBody).gravity = if (l.isEmpty()) android.view.Gravity.CENTER else android.view.Gravity.START; v<TextView>(R.id.lbBody).textSize = if (l.isEmpty()) 32f else 24f; v<View>(R.id.lbEmpty).visibility = if (l.isEmpty()) View.VISIBLE else View.GONE; v<TextView>(R.id.lbBody).text = if (l.isEmpty()) "아직 기록이 없어요" else l.take(5).mapIndexed { i, r -> "%d. %-8s %3d점  %5.1f초  %s".format(i + 1, r.name, r.total, r.time, r.date) }.joinToString("\n") }

    // ---- 홈 ----
    // 스테이지 줄(PM 2026-10-28 "글뿐이라 싫다"): 번호 · 위에서 본 그림(방식·옆 차·기둥) · 짧은 이름 · 돌발 사람 아이콘 · 기록 — 시안 renderList 와 같다
    private fun KSHORT(st: StageOpt) = when (st.kind) { Kind.PERP_REV -> "후면 주차"; Kind.PERP_FWD -> "전면 주차"; Kind.PARALLEL -> "평행 주차"; Kind.ANGLED -> "사선 주차" }
    private fun stageBtn(title: String, sub: String, right: String, sel: Boolean, st: StageOpt? = null, onClick: () -> Unit): View {
        val b = LinearLayout(this); b.orientation = LinearLayout.HORIZONTAL; b.gravity = android.view.Gravity.CENTER_VERTICAL; b.setBackgroundResource(if (sel) R.drawable.bg_row_sel else R.drawable.bg_row)
        val d = resources.displayMetrics.density; b.setPadding((24 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt()); b.minimumHeight = (124 * d).toInt()   // 다섯 줄이 실제 앱 높이(약 912dp)에 스크롤 없이 들어가게(에뮬레이터 캡처에서 다섯째 줄이 잘렸다)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT); lp.bottomMargin = (12 * d).toInt(); b.layoutParams = lp
        val no = TextView(this); no.text = title; no.setTextColor(col(if (sel) R.color.fg else R.color.fg3)); no.textSize = 24f; no.typeface = android.graphics.Typeface.DEFAULT_BOLD; no.minWidth = (64 * d).toInt()
        b.addView(no)
        if (st != null) { val ic = StageIconView(this, st, col(if (sel) R.color.fg else R.color.fg2), sel); val ilp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); ilp.leftMargin = (22 * d).toInt(); ilp.rightMargin = (40 * d).toInt(); ic.layoutParams = ilp; ic.scaleX = 2.3f; ic.scaleY = 2.3f; b.addView(ic) }
        val tc = LinearLayout(this); tc.orientation = LinearLayout.VERTICAL; tc.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val t = TextView(this); t.text = sub; t.textSize = 30f; t.typeface = android.graphics.Typeface.DEFAULT_BOLD; t.setTextColor(col(R.color.fg)); tc.addView(t)
        val sub2 = st?.title?.substringAfter("·", "")?.substringBefore(" · 돌발")?.trim().orEmpty()   // 아래 작은 글: 옆 차 없음 · 양옆 차 …
        if (sub2.isNotEmpty()) { val t2 = TextView(this); t2.text = sub2; t2.textSize = 24f; t2.setTextColor(col(R.color.fg2)); tc.addView(t2) }
        b.addView(tc)
        // 오른쪽: 돌발 사람 그림 위 · 기록이나 체크 아래(웹 .stg .hzs 와 같다. 나란히 두면 이름이 두 줄로 깨진다)
        val rc = LinearLayout(this); rc.orientation = LinearLayout.VERTICAL; rc.gravity = android.view.Gravity.END; b.addView(rc)
        if (st != null && st.hazards > 0) { val hr = LinearLayout(this); rc.addView(hr); repeat(st.hazards) { val p = android.widget.ImageView(this); p.setImageResource(R.drawable.ic_person); p.contentDescription = "돌발"; p.layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), (32 * d).toInt()); hr.addView(p) } }
        if (right == "✓") { val ck = android.widget.ImageView(this); ck.setImageResource(R.drawable.ic_check); if (sel) ck.setColorFilter(col(R.color.accentSel)); ck.contentDescription = "통과"; ck.layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), (32 * d).toInt()); rc.addView(ck) }
        else if (right.isNotEmpty()) { val r = TextView(this); r.text = right; r.setTextColor(col(if (sel) R.color.accentSel else R.color.accentT)); r.textSize = 24f; r.typeface = android.graphics.Typeface.DEFAULT_BOLD; rc.addView(r) }
        b.setOnClickListener { onClick() }; return b
    }
    // 로고 · 쏙 SSOK · 오른쪽 제목이 한 줄(로고 가운데)에 오게: 독 paddingTop 12 + 로고 30 = 리스트 paddingTop 12 + 머리 30
    private fun brandHead(): View { val tv = TextView(this); val d = resources.displayMetrics.density
        tv.text = Html.fromHtml("쏙 <font color='${hex(R.color.accent)}'>SSOK</font>", Html.FROM_HTML_MODE_LEGACY); tv.textSize = 24f; tv.typeface = android.graphics.Typeface.DEFAULT_BOLD; tv.setTextColor(col(R.color.fg)); tv.gravity = android.view.Gravity.CENTER_VERTICAL
        tv.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (30 * d).toInt()); return tv }
    private fun tierHead(t: String): View { val tv = TextView(this); tv.text = t; tv.setTextColor(col(R.color.fg2)); tv.textSize = 24f; val d = resources.displayMetrics.density; tv.setPadding(0, (10 * d).toInt(), 0, (6 * d).toInt()); return tv }
    private fun best(key: String) = lbList(key).firstOrNull()?.let { "${it.total}점" } ?: ""
    private var homeTab = 1   // 홈 탭: 0 오늘 · 1~3 초급·중급·고급 · 4 코스
    private fun tabOf(i: Int) = when (i) { DAILY, DAILY3 -> 0; COURSE, FREE -> 4; else -> 1 + Stages.ALL.map { it.tier }.distinct().indexOf(Stages.ALL[i].tier) }   // 난이도 끝을 넘으면 홈 탭도 같이 넘어간다(외부 평가 22차)
    private fun renderList() {
        val el = v<LinearLayout>(R.id.stageList); el.removeAllViews(); val cleared = prefs.getStringSet("cleared", emptySet()) ?: emptySet()
        fun pick(idx: Int) { if ((idx == COURSE || idx == DAILY3) && stageIdx != idx) course = newCourse(idx)
            if (idx == stageIdx && idx != FREE) { if (idx == COURSE || idx == DAILY3) course = newCourse(idx); load(true); start(); return }
            stageIdx = idx; newSeed(); renderList(); renderSetupPane(); v<ScrollView>(R.id.paneScroll).scrollTo(0, 0) }
        // 탭(새 디자인): 오늘 · 초급 · 중급 · 고급 · 코스 — 한 탭에 큰 줄 다섯 이하
        val d = resources.displayMetrics.density; val tabs = v<LinearLayout>(R.id.homeTabs); tabs.removeAllViews()
        val tierNames = Stages.ALL.map { it.tier.name }.distinct()
        val names = listOf("오늘") + tierNames + listOf("코스")
        names.forEachIndexed { i, n -> val tb = Button(this); tb.text = n; tb.textSize = 24f; tb.typeface = android.graphics.Typeface.DEFAULT_BOLD; tb.minWidth = 0; tb.minimumWidth = 0; tb.setPadding(0, 0, 0, 0)
            tb.setBackgroundResource(if (i == homeTab) R.drawable.bg_seg_on else android.R.color.transparent); tb.setTextColor(col(if (i == homeTab) R.color.fg else R.color.fg2))
            tb.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f); tb.setOnClickListener { homeTab = i; if (tabOf(stageIdx) != i) pick(if (i == 0) DAILY else if (i == names.size - 1) COURSE else Stages.ALL.indices.first { tabOf(it) == i }) else renderList() }; tabs.addView(tb) }
        val dy = daily()
        when {
            homeTab == 0 -> { el.addView(stageBtn("오늘", KSHORT(Stages.ALL[dy.idx]), best(lbKey(DAILY)), stageIdx == DAILY, Stages.ALL[dy.idx]) { pick(DAILY) })
                el.addView(stageBtn("오늘 3개", "난이도별 1개", best(lbKey(DAILY3)), stageIdx == DAILY3) { pick(DAILY3) }) }
            homeTab == names.size - 1 -> { el.addView(stageBtn("3개 연속", "난이도별 1개", best(lbKey(COURSE)), stageIdx == COURSE) { pick(COURSE) })
                el.addView(stageBtn("자유", "자유 연습", "", stageIdx == FREE) { pick(FREE) }) }
            else -> Stages.ALL.forEachIndexed { i, st -> if (st.tier.name == tierNames[homeTab - 1]) { val bst = best(lbKey(i))
                el.addView(stageBtn("%02d".format(st.no), KSHORT(st), if (bst.isNotEmpty()) bst else if (cleared.contains(st.no.toString())) "✓" else "", stageIdx == i, st) { pick(i) }) } }
        }
        // 정렬(PM 2026-12-04 캡처의 빨간 선): 줄들이 남는 높이를 똑같이 나눠 갖는다 → 마지막 줄 아랫선이 오른쪽 버튼 줄 아랫선과 만난다. 줄이 다섯보다 적은 탭은 빈 칸으로 채워 줄 높이를 같게
        val n = el.childCount; for (i in 0 until n) { val c = el.getChildAt(i); val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f); lp.bottomMargin = if (i == 4) 0 else (12 * d).toInt(); c.layoutParams = lp; c.minimumHeight = (96 * d).toInt() }
        for (i in n until 5) { val sp = View(this); val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f); lp.bottomMargin = if (i == 4) 0 else (12 * d).toInt(); sp.layoutParams = lp; el.addView(sp) }
    }
    private fun renderSetupPane() {
        val opt = currentOpt(); val T = opt.tier
        v<View>(R.id.freeOpts).visibility = if (stageIdx == FREE) View.VISIBLE else View.GONE
        v<View>(R.id.startMistake).visibility = if (opt.kind == Kind.PERP_REV) View.VISIBLE else View.GONE
        v<TextView>(R.id.setupTitle).text = when (stageIdx) { FREE -> "자유 연습"; COURSE -> "3개 연속"; DAILY3 -> "오늘 3개"; DAILY -> "오늘의 상황 ${daily().label} · " + stripNo(opt.title); else -> stripNo(opt.title) }
        val what = when (opt.kind) { Kind.PERP_REV -> "R로 넣어요"; Kind.PERP_FWD -> if (opt.neighbors == Neigh.NONE) "D로 넣어요" else "한 번 빼서 맞춰요"; Kind.PARALLEL -> "앞차 옆에서 R로 넣어요"; Kind.ANGLED -> "D로 비스듬히 넣어요" }   // ≤ 34자
        v<TextView>(R.id.setupNote).text = what   // 한 줄만(PM 2026-10-28 글자 최소화)
        // 상황 번호는 화면 어디에도 안 보인다(PM 2026-10-27) — seed 는 같은 상황 다시·기록에만
        for ((id, k) in listOf(R.id.carAvante to "AVANTE", R.id.carGrandeur to "GRANDEUR", R.id.carTucson to "TUCSON")) { v<Button>(id).setBackgroundResource(if (spec.key == k) R.drawable.bg_seg_on else android.R.color.transparent); v<Button>(id).setTextColor(col(if (spec.key == k) R.color.fg else R.color.fg2)) }
        val pv = v<TopView>(R.id.preview); val sc = Scenario.build(spec, opt, seed); val pe = GameEngine(spec, seed = seed); pe.load(sc)
        pv.engine = pe; pv.snap = pe.tick(VehicleState(brake = true, gear = GearState.PARK, sourceName = "sim"), 0.0); pv.guide = false; pv.pdw = false; pv.ghost = true; pv.preview = true; pv.invalidate(); livePreview()   // 홈 미리보기에도 목표 자리 점선
        renderLb()
    }

    // ---- 로드 / 시작 / 홈 ----
    private var demoMistake: String? = null
    private fun load(keepSeed: Boolean, withDemo: Boolean = false, mistake: String? = null) {
        if (!withDemo && mode == "demo") mode = "guide"   // 시연이 아니면 늘 연습 아니면 점수다(외부 평가 24차)
        demoMistake = mistake; if (!keepSeed) newSeed()
        val opt = currentOpt(); var sc = Scenario.build(spec, opt, seed, noStartJitter = withDemo)
        sc = when (stageIdx) { FREE -> sc.copy(title = "자유 연습 · " + StageOpt(opt.kind, opt.tier, opt.neighbors, opt.side, hazards = opt.hazards).title); DAILY -> sc.copy(title = "오늘의 상황 ${daily().label} · " + sc.title); COURSE -> sc.copy(title = "졸업 코스 ${course!!.i + 1}/3 · " + sc.title); DAILY3 -> sc.copy(title = "오늘 3개 ${course!!.i + 1}/3 · " + sc.title); else -> sc }
        engine = GameEngine(spec, seed = seed); engine.load(sc); engine.autoPark = withDemo   // 사람은 P 로 끝(PM 2026-10-27), 시연만 저절로
        cam.engine = engine; top.engine = engine; mir.engine = engine; top.stopMark = null
        mir.side = if (opt.side == Side.L) -1 else 1; mirAdj.clear(); mir.pitchDeg = null; mir.yawDeg = null; mirLabel()   // 칸 쪽 미러가 먼저(PM 2026-10-27)
        demo = if (withDemo) DemoDriver(sc, opt, mistake) else null; demoDone = false; demoSteer0 = vs.steeringDeg; demoHold = null; demoLast = null; demoCapShown = ""
        top.ghostPoses = if (!withDemo) ghostPoses() else emptyList()   // 실시간 고스트 차(연습 모드)
        v<View>(R.id.demoBar).visibility = if (withDemo) View.VISIBLE else View.GONE; setT(R.id.demoCap, ""); demoArrived = false; v<View>(R.id.ssokBox).visibility = View.GONE; v<View>(R.id.ssokDim).visibility = View.GONE
        saved = false; lastScore = null
        v<TextView>(R.id.stageName).text = sc.title
        done.visibility = View.GONE; if (running) v<View>(R.id.dock).visibility = View.GONE; v<View>(R.id.hazBanner).visibility = View.GONE
        coachMode = if (mode == "score") scoreCoach else if (prefs.getString("coach", "on") == "off") "off" else "on"; syncCoachUi(); hintUntil = 0; gd = Gd(); guideNow = null; modeChip()   // 코치 페이딩(리서치 2026-10-27): 연습 모드 중급·고급은 단계가 바뀔 때 2.5초 + [힌트], 점수 모드는 끔
        simSignal = Signal.OFF; simBrakeD = 1.0; simHaz = false; simSteer = 0.0; brake.set(1.0, true); wheel.steer = 0.0; syncHaz()
        wasParked = false; lastPhase = Phase.READY; lastHazTotal = 0; lastGear = null
        renderSetupPane()
    }
    private fun envLabel(e: String) = when (e) { "underground" -> "지하"; "outdoor" -> "지상"; "night" -> "밤"; "rain" -> "비"; else -> e }
    private val help by lazy { v<View>(R.id.help) }; private val tour by lazy { v<View>(R.id.tour) }
    private fun start() { running = true; v<View>(R.id.dock).visibility = View.GONE; setup.visibility = View.GONE; tips.visibility = View.GONE; help.visibility = View.GONE; setDock(R.id.dPlay) }   // 화면 안내는 저절로 뜨지 않는다(PM 2026-10-28) — ⋯ › 화면 안내
    /** 첫 진입 화면 안내(PM 2026-10-27): 번호 표식 10개 + 설명 카드. 닫으면 다시 안 뜨고 ⋯ › 화면 안내 · 도움말에서 다시 */
    /** 첫 진입 화면 안내(PM 2026-10-27 '한 단계씩'): 시안 TOUR 와 같은 여섯 단계. 구멍이 대상으로 미끄러지고 말풍선은 아래 → 위 → 옆 순으로 들어가는 자리에. */
    private val TOUR = listOf(Triple(R.id.cam, "카메라", "노란 선은 갈 길, 빨간 선은 차 뒤 0.5 m예요"), Triple(R.id.topView, "어라운드뷰", "위에서 본 내 차예요"), Triple(R.id.mirBox, "사이드미러", "누르면 반대쪽, 끌면 각도가 바뀌어요"), Triple(R.id.wheel, "핸들", "끌어서 돌려요"), Triple(R.id.stalk, "기어", "브레이크를 밟고, 위는 D, 아래는 R이에요"), Triple(R.id.brake, "브레이크", "누를 때마다 서거나 가요"), Triple(R.id.pBtn, "P", "다 되면 멈추고 P를 눌러요"))   // 말풍선 ≤ 36자
    private var tourI = 0
    private fun tourOpen() { v<app.parkingcoach.render.SpotlightView>(R.id.tourSpot).reset(); tour.visibility = View.VISIBLE; tour.post { tourStep(0) } }
    private fun tourStep(i: Int) { tourI = i; val (id, t, d) = TOUR[i]; if (sound && coach.has("P · 다 되면 멈추고 P를 눌러요")) coach.sayRecorded("$t · $d", urgent = true);   // 일곱 단계 녹음이 다 있을 때만
        val target = v<View>(id); val spot = v<app.parkingcoach.render.SpotlightView>(R.id.tourSpot); spot.show(target)
        setT(R.id.tourT, t); setT(R.id.tourD, d); setT(R.id.tourDots, TOUR.indices.joinToString("") { if (it == i) "●" else "○" }); v<Button>(R.id.tourNext).text = if (i == TOUR.size - 1) "시작하기" else "다음"
        val bubble = v<View>(R.id.tourBubble); val dp = resources.displayMetrics.density; val gap = 12 * dp
        bubble.measure(View.MeasureSpec.makeMeasureSpec((300 * dp).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val bw = bubble.measuredWidth.toFloat(); val bh = bubble.measuredHeight.toFloat(); val W = tour.width.toFloat(); val H = tour.height.toFloat()
        val r = app.parkingcoach.render.SpotlightView.rectIn(tour, target); val x = r.left; val y = r.top; val w = r.width(); val h = r.height()
        var bx: Float; var by: Float
        if (y + h + gap + bh < H) { by = y + h + gap; bx = x + w / 2 - bw / 2 } else if (y - gap - bh > 0) { by = y - gap - bh; bx = x + w / 2 - bw / 2 } else { by = max(gap, min(H - bh - gap, y)); bx = if (x + w + gap < W - bw) x + w + gap else x - bw - gap }
        bx = max(gap, min(W - bw - gap, bx))
        (bubble.layoutParams as android.widget.FrameLayout.LayoutParams).apply { leftMargin = bx.toInt(); topMargin = by.toInt() }; bubble.requestLayout() }
    private fun tourClose() { coach.stop(); tour.visibility = View.GONE; prefs.edit().putBoolean("tourSeen", true).apply() }
    private fun goHome() { course = null; running = false; demo = null; newSeed(); mode = "guide"; coachMode = if (prefs.getString("coach", "on") == "off") "off" else "on"; syncCoachUi(); v<View>(R.id.dock).visibility = View.VISIBLE; v<View>(R.id.lbBox).visibility = View.GONE; v<View>(R.id.preview).visibility = View.VISIBLE; v<View>(R.id.demoBar).visibility = View.GONE; done.visibility = View.GONE; tips.visibility = View.GONE; mirprac.visibility = View.GONE; prep.visibility = View.GONE; setup.visibility = View.VISIBLE; setDock(R.id.dHome); renderList(); renderSetupPane() }
    // ---- 미러 하나(PM 2026-10-27): 탭 = 반대쪽, 각도는 쪽마다 ----
    private fun mirLabel() { setT(R.id.mirLabel, if (mir.side > 0) "오른쪽 미러" else "왼쪽 미러"); v<Button>(R.id.mirSw).contentDescription = if (mir.side > 0) "왼쪽 미러로" else "오른쪽 미러로" }
    private fun mirFlip() { mirAdj[mir.side] = mir.pitchDeg to mir.yawDeg; mir.side = -mir.side; val a = mirAdj[mir.side]; mir.pitchDeg = a?.first; mir.yawDeg = a?.second; mirLabel(); sfx.gear() }
    /** 두 번 누름 = 원위치: 첫 탭이 이미 반대쪽으로 넘겼으니 소리 없이 되돌리고, 끌어 둔 이쪽 각도를 지운다(종전엔 넘어간 쪽만 지워져 끌어 둔 각도가 남고 화면은 반대쪽에 머물렀다 — 2026-10-27) */
    private fun mirReset() { mir.side = -mir.side; mirAdj.remove(mir.side); mir.pitchDeg = null; mir.yawDeg = null; mirLabel(); toast("미러 원위치") }
    // ---- 모드 칩(상단 바): 시연 · 연습 · 점수 ----
    private fun modeChip() { val c = v<TextView>(R.id.modeChip); val d = demo != null; c.text = if (d) "시연" else if (mode == "guide") "연습" else "점수"
        c.backgroundTintList = android.content.res.ColorStateList.valueOf(if (d) col(R.color.panel) else if (mode == "guide") col(R.color.accent) else col(R.color.ink)); c.setTextColor(if (d) col(R.color.fg2) else if (mode == "guide") Color.WHITE else col(R.color.inkFg)) }
    /** 연습하기 모드: 한 단계씩 시키고 한 것을 확인하면 다음. 앞 2단계(비상등 · D) + 공식 단계(엔진 coach) + 마지막(멈추고 P). 시안 guideSteps 와 같다 */
    private var demoArrived = false
    private val rings = HashMap<Int, android.graphics.drawable.GradientDrawable>()
    private fun want(id: Int, on: Boolean) { val b = v<View>(id); val cur = rings[id]; if (!on) { if (cur != null) { b.overlay.remove(cur); rings.remove(id) }; return }; if (cur != null || b.width == 0) return
        val d = resources.displayMetrics.density; val r = android.graphics.drawable.GradientDrawable(); r.cornerRadius = 26 * d; r.setStroke((4 * d).toInt(), Part.RING); r.setBounds(0, 0, b.width, b.height); b.overlay.add(r); rings[id] = r }
    /** 결과 피드백: 가장 먼저 고칠 것 하나를 크게, 나머지는 작게, 된 것은 ✓ 로 */
    private fun showReview(eng: GameEngine, all: List<String>) { val (good, fix) = all.partition { eng.isGood(it) }; val top = v<TextView>(R.id.reviewTop); top.visibility = if (fix.isEmpty()) View.GONE else View.VISIBLE; if (fix.isNotEmpty()) top.text = keep(fix[0])
        v<TextView>(R.id.reviewHead).text = (if (courseEnd()) "3번째 판: " else "") + (if (fix.isEmpty()) "이번에 된 것" else "다음엔 이렇게"); v<Button>(R.id.rpPlay).text = if (courseEnd()) "3번째 판 다시 보기" else "다시 보기"; v<TextView>(R.id.review).text = (fix.drop(1).map { "• " + keep(it) } + good.map { "• " + keep(it) }).joinToString("\n") }
    /** 첫 코치 문장은 할 일이 셋(비상등 · D · 자리)이라 하나씩 보인다(점수 모드 · 중급 · 고급). 웹 firstHint 와 같다 */
    private fun firstHint(s: GameSnapshot, hazOn: Boolean) = if (s.hint != engine.scenario.coach.firstOrNull()?.text && s.hint != engine.startHint) s.hint else if (!hazOn && s.elapsed < 0.4) "비상등을 켜 보세요" else if (s.gear != "D") "브레이크를 밟은 채 D에 넣어요" else if (s.elapsed < 0.4) "브레이크를 떼면 천천히 움직여요" else engine.scenario.coach.first().text
    private fun dipTxt(s: String?) = Html.fromHtml("후진 미러<br><small><small>$s</small></small>", Html.FROM_HTML_MODE_LEGACY)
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
    private fun setDock(id: Int) { for (k in listOf(R.id.dHome, R.id.dPlay, R.id.dLb, R.id.dTips, R.id.dMir)) { val b = v<Button>(k); b.isSelected = k == id; b.setBackgroundResource(if (k == id) R.drawable.bg_dock_cur else R.drawable.bg_dock) } }
    /** 설정 창의 소리 칸: 켜진 것은 흰 면(다른 칸과 같은 규칙) */
    private fun syncSoundBtn() { val b = v<Button>(R.id.soundBtn); b.text = if (sound) "소리 켬" else "소리 끔"; b.setBackgroundResource(if (sound) R.drawable.bg_btn_on else R.drawable.bg_chip); b.setTextColor(col(if (sound) R.color.inkFg else R.color.fg)) }
    private fun syncCoachUi() { v<Button>(R.id.coachBtn).text = COACH_LABEL.getValue(coachMode); v<Button>(R.id.coachBtn).setBackgroundResource(if (coachMode == "off") R.drawable.bg_chip else R.drawable.bg_btn_on); v<Button>(R.id.coachBtn).setTextColor(col(if (coachMode == "off") R.color.fg else R.color.inkFg));   /* 켜진 것은 흰 면 */ v<View>(R.id.hintBtn).visibility = if (coachMode == "hint") View.VISIBLE else View.GONE }
    private val hazOnScreen get() = sim || !vs.hazardFromCar   // 차에서 비상등을 못 읽으면(에뮬레이터 2.1.0) 실차 모드에서도 화면 버튼(PC 실측 2026-10-26)
    private var lastCarHaz = false
    private fun syncHaz() { val on = if (hazOnScreen) simHaz else vs.hazardLights; val b = v<Button>(R.id.hazBtn); b.foregroundTintList = android.content.res.ColorStateList.valueOf(if (on) Color.rgb(255, 138, 0) else Part.DIM); }   // 켜면 그림만 주황(웹과 같다)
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
    private fun showDone() {
        val eng = engine; val hz = eng.hazStats; val sc0 = eng.score(); var sc = sc0; done.visibility = View.VISIBLE; v<View>(R.id.dock).visibility = View.VISIBLE   // 결과 화면은 독 옆에 뜬다
        val guide = mode == "guide"; v<View>(R.id.toScore).visibility = if (guide) View.VISIBLE else View.GONE; v<View>(R.id.recRow).visibility = if (guide) View.GONE else View.VISIBLE   // 연습 모드는 기록 없음(PM 2026-10-27)
        v<View>(R.id.againNew).visibility = if (isCourse() || stageIdx == DAILY || stageIdx == FREE && eng.phase != Phase.ENDED) View.GONE else View.VISIBLE; v<Button>(R.id.again).run { visibility = if (courseEnd() && stageIdx == DAILY3) View.GONE else View.VISIBLE; text = if (courseEnd()) "처음부터" else "다시" }
        val ended = eng.phase == Phase.ENDED   // P 를 눌렀지만 칸에 못 들어감 — 기록 없음, 왜 아닌지만
        if (sound) coach.sayRecorded(if (ended) "아직이에요. 한 번 더 해 볼까요?" else if (eng.hits == 0) "쏙! 한 번도 부딪히지 않았어요." else "들어갔지만 부딪혔어요.", urgent = true)
        v<TextView>(R.id.gapsTxt).visibility = if (eng.inSlot) View.VISIBLE else View.GONE   // 칸 밖이면 간격이 뜻이 없다(검수 2026-10-27)
        if (eng.inSlot) run { val g = eng.gaps(); v<TextView>(R.id.gapsTxt).text = Html.fromHtml("<small><font color='${hex(R.color.fg2)}'>내려서 보면</font></small><br><b>왼쪽 ${g.left.cm} cm</b> <font color='${hex(R.color.fg2)}'>${g.left.what}</font> · <b>오른쪽 ${g.right.cm} cm</b> <font color='${hex(R.color.fg2)}'>${g.right.what}</font> · <b>${g.endLabel} ${g.end.cm} cm</b> <font color='${hex(R.color.fg2)}'>${g.end.what}</font>", Html.FROM_HTML_MODE_LEGACY) }
        for (id in listOf(R.id.nameRow, R.id.recClean, R.id.recRank, R.id.recPen, R.id.next)) v<View>(id).visibility = if (ended) View.GONE else View.VISIBLE
        if (ended) { v<View>(R.id.statRow).visibility = View.GONE; lastScore = null; v<TextView>(R.id.doneTitle).text = "아직이에요"; v<TextView>(R.id.doneTxt).text = eng.hint.removePrefix("아직이에요. ") + " · %.1f초".format(eng.elapsed); v<TextView>(R.id.recBig).text = "%.1f초".format(eng.elapsed)
            showReview(eng, listOf(if (" 뒤로 넣어" in eng.hint) "차 뒤쪽부터 파란 칸에 넣어요" else if (" 앞으로 넣어" in eng.hint) "차 앞쪽부터 파란 칸에 넣어요" else if (eng.lost) "다시를 눌러 처음부터 해요" else if (eng.over) "주차선 안에서 멈춘 뒤 P를 눌러요" else if ("틀어져" in eng.hint && listOf("옆으로", "칸에 다", "지나쳐").none { it in eng.hint }) "칸과 나란히 맞춘 뒤 P를 눌러요" else "파란 칸에 다 들어간 뒤 P를 눌러요") + eng.review()); v<ReplayView>(R.id.replay).set(eng.model, eng.scenario, eng.trace.toList(), ghostPath()); return }
        sfx.parked()
        val next = v<Button>(R.id.next); val c = course
        if (isCourse() && c != null) { c.s[c.i] = sc0; val last = c.i >= 2   // 같은 판을 다시 하면 그 판 점수만 바뀐다
            if (last) { val all = c.s.filterNotNull(); sc = GameEngine.Score((all.sumOf { it.total } / 3.0).roundToInt(), all.sumOf { it.elapsed }, sc0.corrections, sc0.noHazLights, all.all { it.clean }) }
            next.text = if (last) (if (stageIdx == DAILY3) "처음부터" else "새 코스") else "다음 ${c.i + 2}/3"; v<View>(R.id.nameRow).visibility = if (last) View.VISIBLE else View.GONE }
        else { next.text = if (stageIdx == FREE) "새 상황" else "다음"; v<View>(R.id.nameRow).visibility = View.VISIBLE }
        if (guide) v<View>(R.id.nameRow).visibility = View.GONE
        lastScore = sc
        val T = eng.trace; val rev = T.count { it.v < 0 }
        v<TextView>(R.id.doneTitle).text = if (isCourse() && c != null && c.i >= 2) (if (sc.clean) (if (stageIdx == DAILY3) "오늘 3개 끝!" else "3개 연속 끝!") else (if (stageIdx == DAILY3) "오늘 3개 끝!" else "3개 연속 끝!")) else if (isCourse() && c != null) "${c.i + 1}/3 쏙" else if (sc.clean) "쏙!" else if (eng.hits == 0 && hz.hit == 0) "쏙!" else "쏙! 들어갔지만 부딪혔어요"
        v<View>(R.id.statRow).visibility = if (guide) View.VISIBLE else View.GONE; setT(R.id.statTime, "${sc.offCm} cm"); setT(R.id.statHit, "${sc.angDeg}도"); setT(R.id.statHaz, "${eng.hits}회")
        v<TextView>(R.id.doneTxt).text = stripNo(eng.scenario.title) + (if (guide) "" else " · 충돌 ${eng.hits}회") + (if (hz.total > 0) " · 돌발 때 멈춤 ${hz.avoided}/${hz.total} · 사고 ${hz.hit}" else "") + (if (sc.corrections > 0) " · 고쳐 넣기 ${sc.corrections}회" else "")
        v<TextView>(R.id.recBig).text = "${sc.total}점"
        v<TextView>(R.id.recPen).text = if (isCourse() && c != null && c.i >= 2) "3개 평균 · %.1f초".format(sc.elapsed) else "가운데 ${sc.center}/50 · 나란함 ${sc.align}/30 · 안전 ${sc.safe}/20 · %.1f초".format(sc.elapsed)
        v<View>(R.id.recClean).visibility = if (sc.clean) View.VISIBLE else View.GONE
        val rank = lbRank(sc); v<TextView>(R.id.recRank).text = "이 기기 ${rank}위${if (rank == 1) " · 신기록" else ""}"
        v<EditText>(R.id.nameIn).setText(prefs.getString("name", "")); v<TextView>(R.id.saveMsg).text = ""; v<Button>(R.id.saveRec).isEnabled = true
        showReview(eng, eng.review())
        v<ReplayView>(R.id.replay).set(eng.model, eng.scenario, T.toList(), ghostPath())
        val cleanStage = if (isCourse() && c != null) (if (sc0.clean) Stages.ALL[c.list[c.i]].no else null) else if (stageIdx != FREE && stageIdx != DAILY && sc.clean) Stages.ALL[stageIdx].no else null
        if (cleanStage != null) { val s = HashSet(prefs.getStringSet("cleared", emptySet()) ?: emptySet()); s += cleanStage.toString(); prefs.edit().putStringSet("cleared", s).apply() }
    }

    // ---- 타기 전 준비(PM 2026-10-27): 의자·핸들 · 룸미러 · 사이드미러. ✓ 넷은 prefs prep.* ----
    private fun prepOk(k: String) = prefs.getBoolean("prep.$k", false)
    private fun prepMark(k: String, v: Boolean) { if (prepOk(k) == v) return; prefs.edit().putBoolean("prep.$k", v).apply(); prepBadges() }
    private fun prepBadges() { for ((k, id) in listOf("seat" to R.id.pkSeat, "wheel" to R.id.pkWheel, "room" to R.id.pkRoom, "side" to R.id.pkSide)) { val on = prepOk(k); val t = v<TextView>(id)
        t.visibility = if (on) View.VISIBLE else View.INVISIBLE; t.backgroundTintList = android.content.res.ColorStateList.valueOf(if (on) col(R.color.accent) else col(R.color.panel)); t.setTextColor(if (on) Color.WHITE else col(R.color.muted)) } }
    private fun prepOpen(tab: String) {
        if (tab == "side") { tips.visibility = View.GONE; prep.visibility = View.GONE; mpOpen(); return }
        prepView.tab = tab; val T = PREP.getValue(tab)
        for ((id, k) in listOf(R.id.prepTabSeat to "seat", R.id.prepTabWheel to "wheel", R.id.prepTabRoom to "room")) { val on = k == tab; v<Button>(id).setBackgroundResource(if (on) R.drawable.bg_btn_on else R.drawable.bg_btn); v<Button>(id).setTextColor(col(if (on) R.color.inkFg else R.color.fg)) }
        setT(R.id.prepTitle, T.title); setT(R.id.prepSub, T.sub); setT(R.id.prepHand, T.sub); setT(R.id.pp1, "1  " + T.p1); setT(R.id.pp2, "2  " + T.p2)
        tips.visibility = View.GONE; prep.visibility = View.VISIBLE; setDock(R.id.dTips); prepUpdate()
    }
    /** 준비 화면 글(시안 PREPT 와 같다) */
    private class PrepText(val title: String, val sub: String, val p1: String, val p2: String, val done: String, val say: List<String> = emptyList())
    private val PREP = mapOf(
        "seat" to PrepText("의자 위치", "의자를 앞뒤로 끌어 보세요", "브레이크를 밟아도 무릎이 살짝 굽어요", "등을 붙인 채 손목이 핸들에 닿아요", "의자를 맞췄어요", listOf("무릎이 핸들에 닿아요. 의자를 뒤로 밀어요", "무릎이 많이 굽었어요. 의자를 뒤로 밀어요", "", "핸들이 조금 멀어요. 의자를 앞으로 당겨요", "다리가 다 펴졌어요. 의자를 앞으로 당겨요")),
        "wheel" to PrepText("핸들 높이", "핸들을 위아래로 끌어 보세요", "계기판이 핸들에 가리지 않아요", "허벅지와 핸들 사이가 비어요", "핸들을 맞췄어요", listOf("핸들이 허벅지에 닿아요. 핸들을 위로 올려요", "", "계기판이 가려요. 핸들을 아래로 내려요")),
        "room" to PrepText("룸미러", "뒷유리가 한가운데 오게 끌어 보세요", "뒷유리가 미러 한가운데에 보여요", "머리를 안 움직여도 뒤가 보여요", "룸미러를 맞췄어요"))
    /** 판정 글: 시안 drawPrep 과 같은 규칙 */
    private fun prepUpdate() {
        val T = PREP.getValue(prepView.tab); val a: Boolean; val b: Boolean; val say: String
        when (prepView.tab) { "room" -> { a = prepView.roomOk; b = a; say = if (a) "" else if (prepView.mx >= 9) "미러를 왼쪽으로 끌어요" else if (prepView.mx <= -9) "미러를 오른쪽으로 끌어요" else if (prepView.my > 0) "미러를 위로 끌어요" else "미러를 아래로 끌어요" }
            "wheel" -> { val n = prepView.wheelStep; a = n < 2; b = n > 0; say = T.say[n] }
            else -> { val n = prepView.seatStep; a = n == 2 || n == 3; b = n == 1 || n == 2; say = T.say[n] } }
        for ((id, ok) in listOf(R.id.pp1 to a, R.id.pp2 to b)) v<TextView>(id).setTextColor(col(if (ok) R.color.green else R.color.fg2))
        setT(R.id.prepAngle, say); setT(R.id.prepPass, if (a && b) T.done else ""); prepMark(prepView.tab, a && b)
    }

    // ---- 거울 맞추기 ----
    private fun mpOpen() {
        if (mpEngine == null) { val opt = Stages.ALL[5]; val sc = Scenario.build(spec, opt, 77, noStartJitter = true); val e = GameEngine(spec, seed = 77); e.load(sc); mpEngine = e
            val pose = Pose(sc.formulaX, sc.start.y, 0.0); mpSnap = GameSnapshot(Phase.DRIVING, pose, e.model.body(pose), 0.0, 0.0, "", 0, 0.0, 0, 1, true, null, HazStats(), null) }
        val m = v<MirrorView>(R.id.mpMirror); m.engine = mpEngine; m.snap = mpSnap; m.housing = false; m.noBcw = true; m.side = 1
        mirprac.visibility = View.VISIBLE; setDock(R.id.dMir); drawMp()
    }
    private fun drawMp() {
        val m = v<MirrorView>(R.id.mpMirror); m.pitchDeg = mpPitch; m.yawDeg = mpYaw; m.invalidate()
        val body = mpYaw in 14.0..22.0; val e = mpEngine; val mw = if (m.width > 0) m.width.toFloat() else 1216f; val mh = if (m.height > 0) m.height.toFloat() else 445f
        val (wheelOk, line) = if (e == null) false to false else app.parkingcoach.render.Scene.mirrorSees(mw, mh, e.model.spec, mpSnap!!.pose, e.scenario, 1, mpPitch, mpYaw); prepMark("side", body && wheelOk && line)
        for ((id, ok) in listOf(R.id.mp1 to body, R.id.mp2 to wheelOk, R.id.mp3 to line)) v<TextView>(id).setTextColor(col(if (ok) R.color.green else R.color.fg2))
        v<TextView>(R.id.mpAngle).text = "%s %.0f° · 바깥으로 %.0f°".format(if (mpPitch <= -0.5) "위로" else "아래로", kotlin.math.abs(mpPitch), mpYaw)
        v<TextView>(R.id.mpPass).text = if (body && wheelOk && line) "주차 각도 완성. 뒷바퀴와 주차선이 같이 보여요" else if (mpYaw > 22) "미러를 안쪽으로 끌어요. 차체가 보여야 거리감이 생겨요" else if (mpYaw < 14) "미러를 바깥으로 끌어요. 차체가 너무 많이 보여요" else if (!wheelOk) "미러를 더 아래로 끌어요" else "미러를 위로 끌어요"
    }

    // ---- 3D 장면(카메라 · 미러) ----
    private var live: LiveScene? = null; private var liveOn = 0; private val hidden = ArrayList<View>()
    /** 0 = 끔(종전 그림) · 1 = 운전 화면 · 2 = 미러 맞추기. 바뀔 때만 바탕을 비우고 채운다 */
    private fun liveMode(m: Int) { if (m == liveOn) return; liveOn = m; val on = m != 0; val mp = v<MirrorView>(R.id.mpMirror)
        cam.live = on; mir.live = on; mp.live = on; top.live = on
        val plate = { x: View, r: Int -> if (on) x.background = null else x.setBackgroundResource(r) }
        plate(cam.parent as View, R.drawable.bg_dv_plate24); plate(top.parent as View, R.drawable.bg_dv_plate24); plate(v(R.id.mirBox), R.drawable.bg_dv_plate24); plate(mp, R.drawable.bg_dv_plate24); plate(mirprac, R.color.bg); plate(v(R.id.drive), R.color.bg)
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
        else { if (L.ready) liveMode(1); if (!over || !L.ready) { L.rects(cam, mir, top); L.scene(engine.scenario, engine.model.spec.key); L.frame(LiveScene.frameJson(snap, steer, guide, cam.stopMark, mir, top)) } } }

    // ---- 프레임 루프 ----
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(nowNs: Long) {
            val dt = if (lastFrameNs == 0L) 0.0 else ((nowNs - lastFrameNs) / 1e9).coerceAtMost(0.05).let { if (running && listOf(tips, help, prep, mirprac).any { o -> o.visibility == View.VISIBLE }) 0.0 else it }; lastFrameNs = nowNs   // 팁 · 화면 보는 법 · 준비를 보는 동안은 멈춘다(웹 paused 와 같다)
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
                    setT(R.id.demoCap, d.caption); v<View>(R.id.ssokBox).visibility = if (d.done && d.mistake == null) View.VISIBLE else View.GONE; v<View>(R.id.ssokDim).visibility = v<View>(R.id.ssokBox).visibility   // 쏙 순간: 시연이 끝나면 가운데 판
                    if (d.done && !demoDone) { demoDone = true; if (d.mistake != null) sfx.hit() else { sfx.parked(); v<TextView>(R.id.demoCap).postDelayed({ if (demo != null) setT(R.id.demoCap, "이제 직접 해 보세요") }, 1200) } } } } }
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
            stalk.set(snap.gear)
            run { val fin = snap.phase == Phase.PARKED || snap.phase == Phase.ENDED; val b = v<Button>(R.id.pBtn); if (b.isActivated != fin) { b.isActivated = fin; if (fin) b.setBackgroundResource(R.drawable.bg_pbtn_on) else b.background = PartDrawable("btn", resources.displayMetrics.density); b.setTextColor(if (fin) Part.INK else Part.WHITE) } }   // P 는 눌러 끝낸 뒤 켜진 채
            setT(R.id.camLabel, if (snap.reverse) "후방 카메라" else "전방 카메라"); run { val want = if (live?.ready == true && !snap.reverse) View.GONE else View.VISIBLE; val l = v<View>(R.id.camLabel); if (l.visibility != want) l.visibility = want }   // 3D 의 전진 화면은 카메라가 아니라 앞유리로 본 모습
            setT(R.id.kindLabel, when (engine.scenario.kind) { Kind.PARALLEL -> "평행 주차"; Kind.ANGLED -> "사선 주차"; else -> if (engine.scenario.forward) "전면 주차" else "후면 주차" })
            val banner = v<TextView>(R.id.hazBanner)
            if (snap.flash != null && snap.hazard != null && snap.hazard!!.hitT < 0 && !snap.hazard!!.wasStopped) { banner.text = "${snap.flash}! 멈춰요"   /* 위 줄 · 목소리와 같은 말(검수 2026-12-03: 한쪽은 브레이크, 한쪽은 멈춰요였다) */; banner.visibility = View.VISIBLE }
            if (snap.hazard == null || snap.hazard!!.hitT >= 0 || snap.hazard!!.wasStopped) banner.visibility = View.GONE
            if (snap.hazStats.total != lastHazTotal) { lastHazTotal = snap.hazStats.total; if (snap.hazard != null) { sfx.hazard(); sfx.vibrate(longArrayOf(120, 60, 120, 60, 120)) } }
            if (snap.phase == Phase.HIT && lastPhase != Phase.HIT) { sfx.hit(); sfx.vibrate(longArrayOf(80, 40, 80)) }; lastPhase = snap.phase
            val showCoach = demo == null
            // 연습하기 모드: 한 단계씩, 한 것을 확인하면 ✓ 팝업 + 다음. 공식 자리 단계(k = 2)엔 어라운드뷰에 '여기서 멈춤' 점선
            if (demo == null && running) { if (hazOn) gd.haz = true; gd.d = snap.gear == "D" || gd.d && snap.elapsed > 0.4 }   // 안내를 끈 동안에도 센다
            if (coachMode == "on" && demo == null && running) {   // 점수 모드에서 안내를 켜도 초록 선 · 단계 · 테두리가 같이 켜진다(외부 평가 24차)
                val gs = guideSteps(snap); var k = gs.indexOfFirst { !it.done }; if (k < 0) k = gs.size - 1
                if (gd.lastStep >= 0 && k > gd.lastStep && (gd.lastStep > 0 || gd.haz)) { clusterSay("✓ " + gs[gd.lastStep].ok, 1400); sfx.gear() }
                if (k != gd.lastStep && coachMode == "hint") hintUntil = maxOf(hintUntil, now + 2500)   // 새 단계는 2.5초 보여 주고 사라진다
                val alert = snap.hazard != null || snap.phase == Phase.HIT; gd.lastStep = k; guideNow = GuideNow(k, gs.size, if (alert || k >= 3) snap.hint else gs[k].t, if (alert || k >= 3) snap.hint else gs[k].say) } else guideNow = null
            if (engine.pose.x >= engine.scenario.formulaX - 0.1 || snap.gear == "R") demoArrived = true
            // 뒷바퀴가 아니라 앞범퍼가 닿을 자리에 긋는다(보는 사람은 앞코를 선에 맞춘다) — 웹 dvStop 과 같은 식
            val stop = if (snap.hazard == null && snap.phase != Phase.HIT && !engine.recovering && (guideNow?.k == 2 || guideNow?.k == 3 || (demo != null && !demoArrived && snap.gear == "D"))) { val bp = engine.model.bumper(snap.pose, false); Vec(engine.scenario.formulaX - 0.15 + kotlin.math.hypot(bp.x - snap.pose.x, bp.y - snap.pose.y), engine.scenario.start.y) } else null
            top.stopMark = stop; cam.stopMark = stop
            v<View>(R.id.coach).alpha = if (v<View>(R.id.ssokDim).visibility == View.VISIBLE) 0.25f else 1f
            // 지금 누를 것에 파란 테두리(웹 .want 와 같다)
            run { val gn = guideNow; val on = gn != null && coachMode == "on" && snap.hazard == null && v<View>(R.id.ssokDim).visibility != View.VISIBLE; val tx = gn?.t ?: ""; val last = gn != null && (gn.k == gn.n - 1 || tx.startsWith("P를"))
                val wg = if (!on || gn!!.k == 0 || last) "" else if (gn.k == 1 || "D에" in tx) "D" else if ("R에" in tx) "R" else ""
                want(R.id.hazBtn, on && gn!!.k == 0 && !hazOn); stalk.want = if (snap.gear == wg) "" else wg; want(R.id.pBtn, on && last && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED) }
            top.ghostCar = if (coachMode == "on" && demo == null && engine.started && !snap.inSlot && snap.phase != Phase.PARKED) top.ghostCarNow(snap.pose) else null
            val sens = Scene.sensors(snap, engine.scenario); val near = sens.filter { if (snap.reverse) it.du <= 0 else it.du >= 0 }.minOfOrNull { it.d } ?: 9.0
            v<app.parkingcoach.render.PdwView>(R.id.pdw).set(Scene.pdwLevel(near))
            if (running && near < 1.2 && snap.v != 0.0 && now > pdwNext) { if (near < 0.3) sfx.pdwCont() else sfx.pdw(); sfx.vibrate(longArrayOf(if (near < 0.3) 60 else 25)); pdwNext = now + (if (near < 0.3) 130 else if (near < 0.6) 300 else 650) }
            if (running && snap.gear == "R" && revGear != "R") sfx.rev(); revGear = if (running) snap.gear else ""   // 후진 경고음은 R 에 넣을 때 한 번(PM 2026-12-03 — 내내 울리면 거리 경고음이 안 들린다. 종전 0.65초마다)
            if (running && sound) { if (demo != null) coach.say(v<TextView>(R.id.demoCap).text.toString()) else if (snap.hazard != null && snap.flash != null) coach.say("${snap.hazard.type.label}! 멈춰요", urgent = true) else coach.say(coachTxt(snap, hazOn)) }   // 화면에 보이는 문장을 그대로 읽는다
            music.parking = running && snap.gear != "N" && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED   // 주차 중엔 음악을 줄여 둔다(현대·기아 '주차 안전 우선')
            sfx.engine(running && sound && snap.phase != Phase.READY && snap.phase != Phase.PARKED && snap.phase != Phase.ENDED, kotlin.math.abs(snap.v) * 3.6)
            val sigOn = if (sim) Signal.OFF else vs.signal   // 계기판 화살표 = 진짜 깜빡이(실차) · 비상등. 엔진의 signal 은 기어 통로라 쓰지 않는다
                        val realP = sim || vs.gear != GearState.OTHER
            // 클러스터 패널(시안 drawCluster 와 같은 값): 속도·가상 기어·깜빡이·브레이크·시간·핸들 각도
            v<ClusterView>(R.id.panel).set(ClusterData(kmh = abs(snap.v) * 3.6, gear = if (realP && snap.gear == "N" && !engine.started) "P" else snap.gear, realP = realP,
                sigL = (sigOn == Signal.LEFT || hazOn) && blink, sigR = (sigOn == Signal.RIGHT || hazOn) && blink, brakeD = snap.brakeDepth.toDouble(), latch = brake.latch,
                steer = steer, elapsed = snap.elapsed, hits = snap.hits, src = if (sim) "sim" else if (!vs.hazardFromCar) "pleos-haz" else "pleos", msg = if (now < clusterMsgUntil) clusterMsg else ""))
            v<View>(R.id.coach).visibility = if (showCoach) View.VISIBLE else View.GONE
            // 왼쪽 메뉴: 운전 화면만 보일 때는 숨기고, 메뉴 옆에 뜨는 화면(홈 · 팁 · 화면 보는 법 · 타기 전 준비 · 거울 · 결과)이 하나라도 떠 있으면 보인다 — 숨긴 채 그 화면이 뜨면 왼쪽 80 에 운전 화면이 비친다(검수 2026-12-03)
            run { val over = setup.visibility == View.VISIBLE || tips.visibility == View.VISIBLE || help.visibility == View.VISIBLE || prep.visibility == View.VISIBLE || mirprac.visibility == View.VISIBLE || done.visibility == View.VISIBLE
                val want = if (over) View.VISIBLE else View.GONE; val dk = v<View>(R.id.dock); if (dk.visibility != want) dk.visibility = want; run { val b = v<View>(R.id.dPlay); val w = if (running && done.visibility != View.VISIBLE) View.VISIBLE else View.GONE; if (b.visibility != w) b.visibility = w }; liveFrame(snap, steer, over) }   // 위 줄 안이라 자리를 비운다(종전: 투명)
            val gn = guideNow
            setT(R.id.step, if (gn != null && engine.rerouting && !gn.t.startsWith("P를 눌러 주차")) "" else if (gn != null) "${if (gn.t.startsWith("P를 눌러 주차")) gn.n else gn.k + 1}/${gn.n}" else if (snap.phase == Phase.PARKED || snap.inSlot) "${snap.coachCount}/${snap.coachCount}" else "${min(snap.coachStep, snap.coachCount - 1) + 1}/${snap.coachCount}")   // 점수 모드도 숫자로(종전 S Signal · K Keep 은 뜻을 알 수 없었다, PM 2026-12-04)
            if (snap.hazard == null) setT(R.id.hintTxt, coachTxt(snap, hazOn)); val hc = col(R.color.fg);   /* 돌발 경고는 카메라 위 빨간 판 한 곳에서만(PM 2026-12-04) — 그동안 위 줄은 하던 일을 그대로 보인다 */   /* 위 줄은 늘 어두운 판: 흰 글자(돌발은 연한 빨강) */ if (v<TextView>(R.id.hintTxt).currentTextColor != hc) v<TextView>(R.id.hintTxt).setTextColor(hc)
            val cal = Calendar.getInstance(); setT(R.id.clock, "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)))
            run { val block = !sim && (vs.gear == GearState.OTHER || vs.driving); v<View>(R.id.gate).visibility = if (block) View.VISIBLE else View.GONE
                if (vs.driving != wasDriving) { wasDriving = vs.driving; if (vs.driving) { v<TextView>(R.id.gate).text = "주행 중에는 쓸 수 없어요.\n차를 세우고 P에 두면 이어서 할 수 있어요."; if (music.playing) music.toggle(); sfx.engine(false, 0.0); coach.stop(); if (sound) coach.sayRecorded("주행 중에는 쓸 수 없어요. 차를 세우고 P에 두면 이어서 할 수 있어요.") } else v<TextView>(R.id.gate).text = GATE_P } }
            if (toastUntil > 0 && now > toastUntil) { v<View>(R.id.toast).visibility = View.GONE; toastUntil = 0 }
            val parkedNow = snap.phase == Phase.PARKED || snap.phase == Phase.ENDED; if (parkedNow && !wasParked && demo == null) showDone(); wasParked = parkedNow
            if (done.visibility == View.VISIBLE) v<ReplayView>(R.id.replay).invalidate()
            if (mirprac.visibility == View.VISIBLE) drawMp()
            if (demo != null && v<TextView>(R.id.modeChip).text != "시연") modeChip()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(b: Bundle?) {
        applyLook(); super.onCreate(b)
        setContentView(R.layout.activity_main)
        coach = Coach(this); sfx = Sfx(this)
        sound = prefs.getBoolean("sound", true); sfx.enabled = sound; v<View>(R.id.dSound).alpha = if (sound) 1f else 0.45f
        spec = CarSpec.byKey(prefs.getString("car", "AVANTE")); stageIdx = prefs.getInt("stage", 0).coerceIn(0, Stages.ALL.size); homeTab = tabOf(stageIdx)
        v<TextView>(R.id.gate).text = GATE_P
        fun <T> spin(sp: Spinner, items: List<T>, label: (T) -> String) { sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items.map(label)); sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onItemSelected(p: AdapterView<*>?, vv: View?, pos: Int, id: Long) { if (setup.visibility == View.VISIBLE) renderSetupPane() }; override fun onNothingSelected(p: AdapterView<*>?) {} } }
        spin(v(R.id.fKind), Kind.values().toList()) { it.label }; spin(v(R.id.fTier), Tier.ALL) { it.name }; spin(v(R.id.fNeigh), Neigh.values().toList()) { it.label }
        v<Spinner>(R.id.fKind).let { sp -> val old = sp.onItemSelectedListener; sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener { override fun onItemSelected(p: AdapterView<*>?, vv: View?, pos: Int, id: Long) { v<Spinner>(R.id.fNeigh).setSelection(Neigh.values().indexOf(freeNeigh())); old?.onItemSelected(p, vv, pos, id) }; override fun onNothingSelected(p: AdapterView<*>?) {} } }
        spin(v(R.id.fSide), Side.values().toList()) { it.label }; spin(v(R.id.fHaz), listOf(0, 1, 2)) { if (it == 0) "돌발 없음" else "돌발 ${it}회" }
        v<Spinner>(R.id.fTier).setSelection(1); v<Spinner>(R.id.fNeigh).setSelection(1)

        source = if (PleosVehicleSource.isAvailable(this)) PleosVehicleSource(this) else SimulatedVehicleSource()
        sim = source is SimulatedVehicleSource
        source.start { vs = it }
        wheel.interactive = sim; brake.interactive = sim

        engine = GameEngine(spec, seed = seed); newSeed(); load(true); renderList(); renderSetupPane(); setup.visibility = View.VISIBLE; setDock(R.id.dHome)

        // 클러스터 입력(시뮬 모드)
        wheel.onTouchStart = { userInput() }; wheel.onChange = { simSteer = it }; wheel.onLock = { sfx.lock() }
        brake.onTouchStart = { userInput() }; brake.onChange = { simBrakeD = it }
        // 컬럼 레버: 끌거나 눌러 D/N/R. 실차도 화면 레버(PM 2026-11-03: 깜빡이를 기어로 쓰면 사각지대 영상이 뜨고, 현대·기아는 비상등을 켜면 깜빡이가 듣지 않는다)
        stalk.onGear = { g -> userInput(); setSignal(GameEngine.sigOfGear(g)) }
        for (id in listOf(R.id.pBtn, R.id.hazBtn)) { val b = v<Button>(id); Sprites.attach(b); b.background = PartDrawable("btn", resources.displayMetrics.density) }   // 조종칸 = 실제 부품 사진
        // P = 주차 끝(PM 2026-10-27): 멈춘 뒤 누르면 결과(칸 안이면 쏙, 아니면 '아직'), 움직이는 중이면 패널 안내
        v<Button>(R.id.pBtn).setOnClickListener { if (demo != null) load(true); when (engine.finish()) { GameEngine.Finish.MOVING -> clusterSay("멈춘 뒤 P를 눌러요"); GameEngine.Finish.IDLE -> if (!engine.started) clusterSay("브레이크를 밟고 시작해요") else if (engine.phase == Phase.DRIVING || engine.phase == Phase.READY) clusterSay("아직 출발하지 않았어요"); GameEngine.Finish.OK -> { sfx.pclick(); sfx.vibrate(longArrayOf(30, 40, 30)) } } }
        // 음악(assets/music, PM SUNO 연주곡): ⏮ ▶/⏸ ⏭ + 더킹
        music = Music(this); music.onEmpty = { toast("재생할 음악이 없어요") }; music.onState = { on -> val pb = v<Button>(R.id.mPlay); pb.text = if (on) "⏸" else "▶"; pb.isSelected = on; pb.setTextColor(col(R.color.fg)); val t = v<TextView>(R.id.mTitle); t.text = "♪ " + (if (on) music.title else "일시정지 · " + music.title); t.setCompoundDrawablesWithIntrinsicBounds(if (on) R.drawable.ic_dot_on else 0, 0, 0, 0) }   // ♪ = 노래라는 표시, 재생 중은 초록 ▶(PM 2026-10-27)
        if (!music.isEmpty) v<TextView>(R.id.mTitle).text = "♪ " + music.title
        sfx.onDuck = { music.duck() }; coach.onDuck = { music.duck() }
        v<Button>(R.id.mPlay).setOnClickListener { music.toggle() }; v<Button>(R.id.mPrev).setOnClickListener { music.prev() }; v<Button>(R.id.mNext).setOnClickListener { music.next() }
        val lookL = mapOf("light" to "밝게", "dark" to "어둡게", "auto" to "자동")
        fun lookTxt(): CharSequence = Html.fromHtml("화면 밝기<br><small><small>${lookL[prefs.getString("look", "light")]}</small></small>", Html.FROM_HTML_MODE_LEGACY)
        v<Button>(R.id.lookBtn).text = lookTxt()
        v<Button>(R.id.lookBtn).setOnClickListener { val o = lookL.keys.toList(); prefs.edit().putString("look", o[(o.indexOf(prefs.getString("look", "light")) + 1) % 3]).apply(); v<Button>(R.id.lookBtn).text = lookTxt(); applyLook() }
        v<View>(R.id.dSet).setOnClickListener { v<Button>(R.id.moreBtn).performClick() }   // 홈에서도 같은 설정 창
        // R 연동 미러: 양쪽(기본) · 오른쪽 · 끔 (⋯ 안, PM 2026-10-27 "왼쪽은 안 되나")
        val dipL = mapOf("both" to "양쪽 내림", "right" to "오른쪽 내림", "off" to "안 내림"); var dip = prefs.getString("mirDip", "both") ?: "both"; mir.dip = dip; v<Button>(R.id.dipBtn).text = dipTxt(dipL[dip])
        v<Button>(R.id.dipBtn).setOnClickListener { val o = listOf("both", "right", "off"); dip = o[(o.indexOf(dip) + 1) % 3]; prefs.edit().putString("mirDip", dip).apply(); mir.dip = dip; v<Button>(R.id.dipBtn).text = dipTxt(dipL[dip]) }
        // 미러 하나: 탭 = 반대쪽(라벨 옆 칩도), 끌기 = 각도, 두 번 = 원위치
        mir.adjustable = true; mir.onReset = { mirReset() }; mir.onTap = { mirFlip() }; v<Button>(R.id.mirSw).setOnClickListener { mirFlip() }
        v<Button>(R.id.hazBtn).setOnClickListener { if (!hazOnScreen) { toast("차의 비상등 버튼을 눌러 주세요"); return@setOnClickListener }; userInput(); simHaz = !simHaz; syncHaz() }
        v<Button>(R.id.demoBtn).setOnClickListener { load(true, true); start() }
        v<Button>(R.id.demoStop).setOnClickListener { takeOver() }; v<Button>(R.id.ssokGo).setOnClickListener { v<Button>(R.id.demoStop).performClick() }
        v<Button>(R.id.tabToHelp).setOnClickListener { v<Button>(R.id.dHelp).performClick() }; v<Button>(R.id.tabToTips).setOnClickListener { help.visibility = View.GONE; tips.visibility = View.VISIBLE }   // 초보 팁 안의 탭: 주차 요령 | 화면 보는 법   // 시연 → 직접 하기 = 연습하기(검수 2026-10-27)
        v<Button>(R.id.hintBtn).setOnClickListener { hintUntil = System.currentTimeMillis() + 3000 }
        v<Button>(R.id.coachBtn).setOnClickListener { coachMode = if (coachMode == "on") "off" else "on"; if (mode != "score") prefs.edit().putString("coach", coachMode).apply() else scoreCoach = coachMode; syncCoachUi() }
        v<Button>(R.id.guideBtn).setOnClickListener { guide = !guide; v<Button>(R.id.guideBtn).text = if (guide) "안내선 켬" else "안내선 끔"; v<Button>(R.id.guideBtn).setBackgroundResource(if (guide) R.drawable.bg_btn_on else R.drawable.bg_chip); v<Button>(R.id.guideBtn).setTextColor(col(if (guide) R.color.inkFg else R.color.fg)) }
        // ⋯ = 자주 안 쓰는 버튼(코치 모드·가이드라인)을 펼친다(시안 #btns.open)
        v<View>(R.id.moreMenu).setOnClickListener { if (more) v<Button>(R.id.moreBtn).performClick() }; v<Button>(R.id.moreClose).setOnClickListener { if (more) v<Button>(R.id.moreBtn).performClick() }   // 창 밖 · ✕ = 닫기
        v<Button>(R.id.soundBtn).setOnClickListener { v<View>(R.id.dSound).performClick(); syncSoundBtn() }; syncSoundBtn()
        v<Button>(R.id.moreBtn).setOnClickListener { more = !more; v<View>(R.id.moreMenu).visibility = if (more) View.VISIBLE else View.GONE; for (id in listOf(R.id.guideBtn, R.id.dipBtn, R.id.tourBtn)) v<View>(id).visibility = if (more) View.VISIBLE else View.GONE; v<Button>(R.id.moreBtn).setBackgroundResource(if (more) R.drawable.bg_btn_on else R.drawable.bg_btn); v<Button>(R.id.moreBtn).setTextColor(col(if (more) R.color.inkFg else R.color.fg)) }
        v<Button>(R.id.resetBtn).setOnClickListener { if (demo != null) load(true, true, demoMistake) else load(true) }
        // 카메라 화면을 끌어도 핸들(시뮬)
        var camDrag: FloatArray? = null
        if (use3d) live = LiveScene(this, v<View>(R.id.drive).parent as android.view.ViewGroup) { if (live?.ready != true) liveMode(0); livePreview() }.also { it.start() }
        cam.setOnTouchListener { vw, e -> if (!sim) return@setOnTouchListener false
            when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { userInput(); camDrag = floatArrayOf(e.x, simSteer.toFloat()); vw.parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> camDrag?.let { simSteer = (it[1] + (e.x - it[0]) * 2.2).toDouble().coerceIn(-540.0, 540.0) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { camDrag = null; vw.performClick() } }
            true }
        // 홈
        for ((id, k) in listOf(R.id.carAvante to CarSpec.AVANTE, R.id.carGrandeur to CarSpec.GRANDEUR, R.id.carTucson to CarSpec.TUCSON)) v<Button>(id).setOnClickListener { spec = k; prefs.edit().putString("car", spec.key).apply(); renderList(); renderSetupPane() }
        v<Button>(R.id.startBtn).setOnClickListener { prefs.edit().putInt("stage", min(stageIdx, Stages.ALL.size)).apply(); mode = "score"; load(true); start() }   // 미리보기에서 본 그 상황으로
        v<Button>(R.id.startGuide).setOnClickListener { prefs.edit().putInt("stage", min(stageIdx, Stages.ALL.size)).apply(); mode = "guide"; load(true); start() }
        v<Button>(R.id.startDemo).setOnClickListener { mode = "demo"; load(true, true); start() }
        v<Button>(R.id.startMistake).setOnClickListener { mode = "demo"; load(true, true, "early"); start() }   // 실수 보기(오류 훈련)
        v<Button>(R.id.toScore).setOnClickListener { mode = "score"; if (isCourse() && course != null) courseAgain() else load(true); start() }
        // 결과
        v<Button>(R.id.again).setOnClickListener { if (courseEnd()) courseAgain() else load(true) }; v<Button>(R.id.againNew).setOnClickListener { load(false) }
        v<Button>(R.id.next).setOnClickListener { nextStage() }; v<Button>(R.id.toMenu).setOnClickListener { goHome() }
        v<ReplayView>(R.id.replay).let { r -> r.ask = { p, st, cb -> val L = live; if (L == null) cb(null) else L.still(null, p, st, r.width, r.height, !Scene.night(this), r.frame, cb) } }
        v<Button>(R.id.rpPlay).setOnClickListener { v<ReplayView>(R.id.replay).play() }
        v<Button>(R.id.saveRec).setOnClickListener { val ls = lastScore ?: return@setOnClickListener; if (saved) return@setOnClickListener
            val name = v<EditText>(R.id.nameIn).text.toString().ifBlank { "이름 없음" }.take(8).uppercase(); prefs.edit().putString("name", name).apply()
            val cal = Calendar.getInstance(); val date = "%02d.%02d".format(cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
            val rank = lbAdd(Rec(ls.total, name, date, ls.elapsed, ls.clean)); saved = true; v<Button>(R.id.saveRec).isEnabled = false
            v<TextView>(R.id.saveMsg).text = if (rank > 0) "${rank}위로 저장했어요" else "10위 밖이라 저장하지 않았어요"; renderList(); renderLb() }
        // 독
        v<Button>(R.id.dHome).setOnClickListener { goHome() }; v<Button>(R.id.backBtn).setOnClickListener { goHome() }   // 운전 화면에는 독이 없다: ‹ 로 나간다
        v<Button>(R.id.dLb).setOnClickListener { goHome(); setDock(R.id.dLb); v<View>(R.id.lbBox).visibility = View.VISIBLE; v<View>(R.id.preview).visibility = View.GONE }   // 기록: 상황 그림 자리에 TOP 5
        v<Button>(R.id.dPlay).setOnClickListener { if (setup.visibility == View.VISIBLE) { load(false); start() } else { tips.visibility = View.GONE; help.visibility = View.GONE; mirprac.visibility = View.GONE; prep.visibility = View.GONE; setDock(R.id.dPlay) } }
        v<Button>(R.id.dTips).setOnClickListener { val show = tips.visibility != View.VISIBLE; tips.visibility = if (show) View.VISIBLE else View.GONE; prep.visibility = View.GONE; mirprac.visibility = View.GONE; setDock(if (show) R.id.dTips else if (running) R.id.dPlay else R.id.dHome) }
        v<Button>(R.id.tipsClose).setOnClickListener { tips.visibility = View.GONE; setDock(if (running) R.id.dPlay else R.id.dHome) }
        // 도움말 페이지 · 화면 안내
        v<TextView>(R.id.helpTxt).text = Html.fromHtml(HELP_HTML, Html.FROM_HTML_MODE_LEGACY)
        v<Button>(R.id.dHelp).setOnClickListener { val show = help.visibility != View.VISIBLE; help.visibility = if (show) View.VISIBLE else View.GONE; tips.visibility = View.GONE }
        v<Button>(R.id.helpClose).setOnClickListener { help.visibility = View.GONE }
        v<Button>(R.id.tourX).setOnClickListener { tourClose() }; v<Button>(R.id.tourNext).setOnClickListener { if (tourI >= TOUR.size - 1) tourClose() else tourStep(tourI + 1) }
        v<Button>(R.id.tourBtn).setOnClickListener { if (more) v<Button>(R.id.moreBtn).performClick(); tourOpen() }   // 설정 창을 닫고 안내를 연다
        v<TextView>(R.id.tipsHead).text = Html.fromHtml(TIPS_HEAD_HTML, Html.FROM_HTML_MODE_LEGACY); v<TextView>(R.id.tipsTxt).text = Html.fromHtml(TIPS_HTML, Html.FROM_HTML_MODE_LEGACY)
        // 타기 전 준비: 팁 카드 [해 보기] → 옆모습 운전석(의자·핸들) · 룸미러 · 사이드미러(거울 맞추기)
        for ((id, k) in listOf(R.id.prepSeatBtn to "seat", R.id.prepWheelBtn to "wheel", R.id.prepRoomBtn to "room", R.id.prepSideBtn to "side")) v<Button>(id).setOnClickListener { prepOpen(k) }
        v<Button>(R.id.prepTabSeat).setOnClickListener { prepOpen("seat") }; v<Button>(R.id.prepTabWheel).setOnClickListener { prepOpen("wheel") }; v<Button>(R.id.prepTabRoom).setOnClickListener { prepOpen("room") }; v<Button>(R.id.prepTabSide).setOnClickListener { prepOpen("side") }
        v<Button>(R.id.prepShuffle).setOnClickListener { val p = prepView; when (p.tab) { "room" -> { p.mx = (if (Math.random() < 0.5) -1 else 1) * (14 + Math.random() * 24); p.my = (Math.random() - 0.5) * 50 }; "wheel" -> p.wheel = listOf(0.0, 2.0).filter { it != p.wheel }.random(); else -> p.seat = listOf(0.0, 1.0, 3.0, 4.0).filter { it != p.seat }.random() }; p.invalidate(); prepUpdate() }
        v<Button>(R.id.prepClose).setOnClickListener { prep.visibility = View.GONE; tips.visibility = View.VISIBLE; setDock(R.id.dTips) }
        prepView.onChange = { prepUpdate() }; prepBadges()
        v<TextView>(R.id.hpCam).text = Html.fromHtml("<font color='#E0A400'>━</font> 노란 선 갈 길 · <font color='#FF4D4D'>━</font> 빨간 선 0.5 m · <font color='#02C265'>━</font> 초록 선 멈출 자리", Html.FROM_HTML_MODE_LEGACY)
        v<View>(R.id.dSound).setOnClickListener { sound = !sound; sfx.enabled = sound; prefs.edit().putBoolean("sound", sound).apply(); v<View>(R.id.dSound).alpha = if (sound) 1f else 0.45f
            if (sound) { sfx.gear(); if (musicMuted) { musicMuted = false; music.toggle() } } else { coach.stop(); if (music.playing) { musicMuted = true; music.toggle() } } }   // 무음 = 음악도 멈춤, 다시 켜면 이어서(PM 2026-10-28, 시안과 같다)
        // 거울 맞추기
        v<Button>(R.id.dMir).setOnClickListener { if (mirprac.visibility == View.VISIBLE) v<Button>(R.id.mpClose).performClick() else mpOpen() }
        v<Button>(R.id.mpClose).setOnClickListener { mirprac.visibility = View.GONE; tips.visibility = View.VISIBLE; setDock(R.id.dTips) }   // 팁 › 타기 전 준비로 돌아간다
        v<Button>(R.id.mpUsual).setOnClickListener { mpPitch = 0.0; mpYaw = 18.0 }; v<Button>(R.id.mpPark).setOnClickListener { mpPitch = 16.0; mpYaw = 18.0 }
        v<Button>(R.id.mpReset).setOnClickListener { mpPitch = Math.random() * 3; mpYaw = 30 + Math.random() * 10 }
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
        const val HELP_HTML = """<b><font color='#2F7BF5'>1 카메라</font></b><br><b>노란 선</b> 갈 길 · <b>빨간 선</b> 0.5 m<br><br>
<b><font color='#2F7BF5'>2 어라운드뷰</font></b><br><b>점선</b> 들어갈 자리 · <b>삼각</b> 앞코<br><br>
<b><font color='#2F7BF5'>3 사이드미러</font></b><br>누르면 반대쪽 · 끌면 각도<br><br>
<b><font color='#2F7BF5'>4 계기판</font></b><br>속도 · 기어 · 핸들 각도<br><br>
<b><font color='#2F7BF5'>5 핸들</font></b><br>끌어서 돌리기 · 두 번 누르면 가운데<br><br>
<b><font color='#2F7BF5'>6 기어</font></b><br><b>브레이크 밟고</b> ▲ D · ▼ R<br><br>
<b><font color='#2F7BF5'>7 P</font></b><br>다 되면 <b>멈추고 P</b><br><br>
<b><font color='#2F7BF5'>8 비상등 · 음악</font></b><br>주차 전 비상등 켜기<br><br>
<b><font color='#2F7BF5'>9 브레이크</font></b><br>누를 때마다 서거나 가요<br><br>
<b><font color='#2F7BF5'>10 위 줄 버튼</font></b><br>시연 · 다시 · ⋯ 설정<br><br>
<b><font color='#2F7BF5'>11 세 모드</font></b><br>시연 · 연습 · 점수<br><br>
<b><font color='#2F7BF5'>12 타기 전 준비</font></b><br>의자 → 핸들 → 미러<br><br><b><font color='#2F7BF5'>13 기록</font></b><br>시간 ÷ 2 + 실수<br><br>"""
        const val TIPS_HEAD_HTML = """<b><font color='#2F7BF5'>00 쏙 공식 S · S · O · K</font></b><br>SSOK 네 글자가 곧 주차 순서.<br>
<b>S Signal</b> — 비상등을 켜서 주차할 것임을 주변에 알립니다.<br>
<b>S Stop</b> — 핸들을 돌릴 자리에 멈춥니다.<br>
<b>O Orbit</b> — 천천히 선회합니다.<br>
<b>K Keep</b> — 유지하며 선을 맞춰 정지합니다.<br>
<b>쏙하고 들어오면 주차 끝!</b><br><font color='#7A8290'>정답은 없어요. 내 방법을 찾아요.</font>"""
        const val TIPS_HTML = """<b><font color='#2F7BF5'>05 후방카메라 선 읽기</font></b><br>• <b>노란 선</b> 갈 길<br>• <b>파란 점선</b> 핸들 가운데<br>• <b>빨간 선</b> 0.5 m에서 정지<br><br>
<b><font color='#2F7BF5'>06 주차 전 순서</font></b><br>• <b>비상등</b><br>• D로 <b>지나치기</b><br>• 멈추고 R, <b>핸들 끝까지</b><br>• 노란 선이 칸 안 → 풀기<br>• 사람 보이면 <b>브레이크</b>"""
    }
}
