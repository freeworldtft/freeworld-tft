// tools/riot-out/analysis.json → docs/stats.html (웹사이트의 시제품 통계 페이지)
// 사용법: node tools/riot/analyze-riot.mjs && node tools/riot/make-site-stats.mjs
// 집계된 숫자만 싣는다 (플레이어 이름·계정 같은 개인 정보는 없음)

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const a = JSON.parse(fs.readFileSync(path.join(ROOT, "tools/riot-out/analysis.json"), "utf8"));
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const pct = (x) => (x * 100).toFixed(0) + "%";
const num = (x) => x.toLocaleString("ko-KR");
const made = new Date(a.meta.made);
const day = `${made.getFullYear()}-${String(made.getMonth() + 1).padStart(2, "0")}-${String(made.getDate()).padStart(2, "0")}`;

const compRows = a.comps.filter((c) => c.n >= 20).slice(0, 25).map((c, i) => `<tr><td class="num">${i + 1}</td><td class="name"><b>${esc(c.name)}</b></td><td class="num ${c.avg < 4 ? "good" : ""}">${c.avg.toFixed(2)}</td><td class="num">${pct(c.top4)}</td><td class="num">${pct(c.win)}</td><td class="num">${num(c.n)}</td><td class="units">${c.core.slice(0, 8).map(esc).join(", ")}</td></tr>`).join("\n");
const unitRows = a.units.filter((u) => u.n >= 40).slice(0, 15).map((u) => `<tr><td>${esc(u.name)}</td><td class="num">${u.avg.toFixed(2)}</td><td class="num">${pct(u.top4)}</td><td class="num">${num(u.n)}</td></tr>`).join("\n");
const buildRows = a.builds.filter((b) => b.n >= 12).slice(0, 15).map((b) => `<tr><td><b>${esc(b.unit)}</b></td><td class="units" style="display:table-cell">${b.items.map(esc).join(" + ")}</td><td class="num">${b.avg.toFixed(2)}</td><td class="num">${num(b.n)}</td></tr>`).join("\n");

const html = `<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>FreeWorld TFT 통계 (Riot API 시제품)</title>
<link rel="icon" href="img/icon.png">
<link rel="stylesheet" href="style.css">
</head>
<body>
<header class="top"><div class="wrap">
  <img src="img/icon.png" alt=""><span class="name">FreeWorld TFT</span>
  <nav><a href="./">소개</a><a href="meta.html">통계</a><a class="on" href="stats.html">Riot 시제품</a><a href="terms.html">이용약관</a><a href="privacy.html">개인정보</a></nav>
</div></header>

<main class="wrap" style="padding-top:36px">
  <h1 style="margin:0 0 6px;font-size:1.7rem">TFT 메타 통계 <span class="muted" style="font-size:1rem">· Riot API 시제품</span></h1>
  <p class="muted">Riot Games API(TFT-LEAGUE-V1, TFT-MATCH-V1)로 모은 랭크 경기 기록을 직접 집계한 결과입니다. 유닛 구성이 비슷한 덱을 같은 조합으로 묶고, 이름은 대표 특성과 주력 유닛으로 붙였습니다.<br>
  <span lang="en">Prototype statistics aggregated by FreeWorld TFT from ranked match history via the Riot Games API. Only aggregated numbers are shown; no player names or accounts.</span></p>
  <div class="chips">
    <span class="chip">서버: 한국 (KR)</span><span class="chip">마스터 이상</span><span class="chip">세트 ${a.meta.set}</span>
    <span class="chip">랭크 경기 ${num(a.meta.matches)}판 · 덱 ${num(a.meta.boards)}개</span><span class="chip">최근 ${a.meta.days}일 · ${day} 집계</span>
  </div>

  <section>
    <h2>조합 <span class="muted" style="font-size:.95rem">20판 이상 · 평균 등수 순</span></h2>
    <div style="overflow-x:auto"><table>
      <tr><th>#</th><th>조합</th><th>평균 등수</th><th>순방</th><th>1등</th><th>판수</th><th class="units">주요 유닛</th></tr>
      ${compRows}
    </table></div>
  </section>

  <section class="two">
    <div>
      <h2>유닛 <span class="muted" style="font-size:.95rem">40판 이상</span></h2>
      <table><tr><th>유닛</th><th>평균 등수</th><th>순방</th><th>판수</th></tr>
      ${unitRows}
      </table>
    </div>
    <div>
      <h2>유닛 삼신기 <span class="muted" style="font-size:.95rem">12판 이상</span></h2>
      <table><tr><th>유닛</th><th>아이템 3개</th><th>평균</th><th>판수</th></tr>
      ${buildRows}
      </table>
    </div>
  </section>

  <p class="muted">증강별 승률·평균 등수는 Riot Games 정책에 따라 표시하지 않습니다. 표본이 작은 시제품이라 숫자는 참고용입니다.</p>
</main>

<footer><div class="wrap">
  <p><a href="terms.html">이용약관 / Terms</a> · <a href="privacy.html">개인정보처리방침 / Privacy</a></p>
  <p>FreeWorld TFT isn't endorsed by Riot Games and doesn't reflect the views or opinions of Riot Games or anyone officially involved in producing or managing Riot Games properties. Riot Games, and all associated properties are trademarks or registered trademarks of Riot Games, Inc.</p>
</div></footer>
</body>
</html>
`;
fs.writeFileSync(path.join(ROOT, "docs/stats.html"), html);
console.log("만듦: docs/stats.html (조합 " + a.comps.filter((c) => c.n >= 20).slice(0, 25).length + "개)");
