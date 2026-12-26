// 조작판 원본(tools/console-pad/pad.js)과 Chrome 확장·북마크 사본이 같은 내용인지 본다. 원본을 고치면 사본도 다시 만든다.
import { readFileSync } from "node:fs";
const d = "tools/console-pad/", src = readFileSync(d + "pad.js", "utf8");
const ext = readFileSync(d + "extension/pad.js", "utf8"), bm = readFileSync(d + "pad-bookmarklet.txt", "utf8");
const ver = JSON.parse(readFileSync(d + "extension/manifest.json", "utf8")).version;
const bad = [];
if (ext !== src) bad.push("extension/pad.js 가 pad.js 와 다르다(복사해 맞춘다)");
if (bm !== "javascript:" + encodeURIComponent(src)) bad.push("pad-bookmarklet.txt 가 pad.js 와 다르다");
if (!src.includes(`SSOK PAD ${ver}<`)) bad.push(`manifest.json version ${ver} 이 pad.js 의 이름과 다르다`);
// 웹앱 코드 주소의 ?v= 는 캐시 버전과 같다: 배포마다 같이 올려야 옛 코드와 새 그림이 섞이지 않는다
const v = readFileSync("site/preview/sw.js", "utf8").match(/ssok-v(\d+)/)[1], tags = [...readFileSync("site/preview/index.html", "utf8").matchAll(/<script[^>]*src="[^"]*(?:sim|view3d|view)\.js(\?v=\d+)?"/g)].map(m => m[1]);
if (tags.length !== 3 || tags.some(t => t !== "?v=" + v)) bad.push(`index.html 의 ?v= (${tags}) 가 캐시 버전 ${v} 와 다르다`);
if (bad.length) { console.error(bad.join("\n")); process.exit(1); }
console.log("조작판 사본 일치");
