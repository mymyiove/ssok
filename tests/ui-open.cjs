// 실제 웹앱(site/preview/index.html)의 화면을 하나씩 열어 자바스크립트 오류가 0인지, 그림 칸이 비지 않았는지 본다.
// ui-rules.cjs 는 classic.html 을 재므로 여기서 새 화면을 맡는다(2026-12-24 룸미러 그림이 사라진 것을 놓쳤다).
const { chromium } = require("playwright"), http = require("http"), fs = require("fs"), path = require("path");
const ROOT = path.join(__dirname, "..", "site"), TYPES = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".json": "application/json" };
const srv = http.createServer((q, r) => { let f = path.join(ROOT, decodeURIComponent(q.url.split("?")[0])); if (!f.startsWith(ROOT)) { r.writeHead(403); return r.end(); } if (fs.existsSync(f) && fs.statSync(f).isDirectory()) f = path.join(f, "index.html"); if (!fs.existsSync(f)) { r.writeHead(404); return r.end(); } r.writeHead(200, { "content-type": TYPES[path.extname(f)] || "application/octet-stream" }); fs.createReadStream(f).pipe(r); });
(async () => {
  await new Promise(ok => srv.listen(0, "127.0.0.1", ok)); const b = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-webgl", "--ignore-gpu-blocklist"] }), p = await b.newPage({ viewport: { width: 1280, height: 912 } }), bad = []; let at = "열기";
  p.on("pageerror", e => bad.push(`[${at}] ${e.message}`)); await p.goto(`http://127.0.0.1:${srv.address().port}/preview/`); await p.waitForTimeout(600); await p.evaluate(() => document.getElementById("opening").click()); await p.waitForTimeout(1500);
  const go = async (name, sel, want, cv) => { at = name; await p.evaluate(q => document.querySelector(q).click(), sel); await p.waitForTimeout(500);
    const r = await p.evaluate(([w, c]) => { const shown = !w || document.getElementById(w).classList.contains("show"); let n = 99; if (c) { const e = document.getElementById(c), d = e.getContext("2d").getImageData(0, 0, e.width, e.height).data, s = new Set(); for (let i = 0; i < d.length; i += 404) s.add(d[i] << 16 | d[i + 1] << 8 | d[i + 2]); n = s.size; } return [shown, n]; }, [want, cv]);
    if (!r[0]) bad.push(`[${name}] 화면이 안 열린다(${want})`); if (r[1] < 4) bad.push(`[${name}] 그림이 비었다(${cv})`); };
  await go("팁", "#dTips", "tips", "stepsCv"); await go("도움말", ".seg2 button[data-tab=help]", "help"); await go("팁으로", ".seg2 button[data-tab=tips]", "tips");
  await go("의자", "button[data-prep=seat]", "prep", "prepCanvas"); await go("룸미러", "#prepTabRoom", "prep", "prepCanvas"); await go("룸미러 섞기", "#prepShuffle", "prep", "prepCanvas"); await go("준비에서 기록", "#dLb", "recs");
  await go("미러", "#dMir", "mirprac"); await go("미러에서 팁", "#dTips", "tips"); await go("홈", "#dHome"); await go("연습", "#startGuide"); await go("설정", "#dvMore"); await go("설정 닫기", "#dvMore"); await go("시연", "#dvDemo");
  await b.close(); srv.close(); if (bad.length) { console.log(bad.join("\n")); process.exit(1); } console.log("실제 화면 열기 통과");
})();
