// FreeWorld TFT - 라이엇 경기 기록 분석기 (시제품)
//
// tools/riot-cache 에 모아 둔 경기로 조합·유닛·삼신기 통계를 만든다. API를 부르지 않으므로 몇 번이고 다시 돌려도 된다.
// 사용법: node tools/riot/analyze-riot.mjs [--days 3] [--min 8]
//
// 조합 묶기: 덱마다 유닛 구성(집합)을 보고, 비슷한 덱끼리 같은 조합으로 묶는다 (자카드 유사도).
// 이름: 그 조합에서 가장 많이 켜진 특성 + 아이템 3개를 가장 자주 든 주력 유닛 (예: "경호대 바이")
// 한국어 이름은 앱 데이터(app/src/main/assets/data.json)의 이름표를 쓴다.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, "../..");
const CACHE = path.join(ROOT, "tools/riot-cache");
const OUT = path.join(ROOT, "tools/riot-out");
const args = process.argv.slice(2);
const arg = (k, d) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : d; };
const DAYS = +arg("--days", "3");
const MIN = +arg("--min", "8");               // 표에 보여 줄 최소 판수
const JOIN = 0.5, MERGE = 0.4;                // 묶기 기준 유사도

const app = JSON.parse(fs.readFileSync(path.join(ROOT, "app/src/main/assets/data.json"), "utf8"));
const uName = (a) => app.units[a]?.n || a;
const iName = (a) => app.items[a]?.n || a;
const tName = (a) => app.traits[a]?.n || a;

// ---------- 경기 읽기 ----------
const files = fs.readdirSync(CACHE).filter((f) => f.endsWith(".json"));
const all = files.map((f) => JSON.parse(fs.readFileSync(path.join(CACHE, f), "utf8"))).filter((m) => m?.info?.queue_id === 1100);
const set = Math.max(...all.map((m) => m.info.tft_set_number));
const since = Date.now() - DAYS * 864e5;
const matches = all.filter((m) => m.info.tft_set_number === set && m.info.game_datetime >= since);

// 덱 하나 = 참가자 하나 (개인 정보는 쓰지 않음: 등수·레벨·유닛·특성만)
const boards = [];
for (const m of matches) for (const p of m.info.participants) {
  const units = (p.units || []).map((u) => ({ id: u.character_id, star: u.tier, items: (u.itemNames || []).slice().sort(), cost: u.rarity }));
  boards.push({
    place: p.placement, level: p.level, units,
    set: new Set(units.map((u) => u.id)),
    traits: (p.traits || []).filter((t) => t.style > 0).map((t) => ({ id: t.name, n: t.num_units, style: t.style })),
  });
}

// ---------- 조합 묶기 ----------
const jac = (a, b) => { let i = 0; for (const x of a) if (b.has(x)) i++; return i / (a.size + b.size - i || 1); };
function center(c) {                            // 묶음에서 자주 나온 유닛 8개
  if (c.boards.length < 3) return c.seed;
  const cnt = {};
  for (const b of c.boards) for (const id of b.set) cnt[id] = (cnt[id] || 0) + 1;
  return new Set(Object.entries(cnt).sort((a, b) => b[1] - a[1]).slice(0, 8).map(([k]) => k));
}
let clusters = [];
for (const b of boards.slice().sort((x, y) => y.level - x.level)) {
  let best = null, bs = 0;
  for (const c of clusters) { const s = jac(b.set, c.ctr); if (s > bs) { bs = s; best = c; } }
  if (best && bs >= JOIN) { best.boards.push(b); if (best.boards.length % 5 === 0) best.ctr = center(best); }
  else clusters.push({ seed: b.set, ctr: b.set, boards: [b] });
}
for (const c of clusters) c.ctr = center(c);
// 작은 묶음은 가장 비슷한 큰 묶음에 합침
clusters.sort((a, b) => b.boards.length - a.boards.length);
const big = clusters.filter((c) => c.boards.length >= MIN);
let merged = 0, dropped = 0;
for (const c of clusters.filter((c) => c.boards.length < MIN)) {
  let best = null, bs = 0;
  for (const k of big) { const s = jac(c.ctr, k.ctr); if (s > bs) { bs = s; best = k; } }
  if (best && bs >= MERGE) { best.boards.push(...c.boards); merged += c.boards.length; } else dropped += c.boards.length;
}

const stat = (bs) => {
  const n = bs.length, sum = bs.reduce((a, b) => a + b.place, 0);
  return { n, avg: +(sum / n).toFixed(2), top4: +(bs.filter((b) => b.place <= 4).length / n).toFixed(3), win: +(bs.filter((b) => b.place === 1).length / n).toFixed(3) };
};

// 같은 이름(대표 특성 + 주력 유닛)이 나오는 묶음은 구성이 조금 달라도 같은 조합으로 합침
function label(bs) {
  const carry = {}, tr = {};
  for (const b of bs) {
    for (const u of b.units) if (u.items.length === 3) carry[u.id] = (carry[u.id] || 0) + 1;
    for (const t of b.traits) tr[t.id] = (tr[t.id] || 0) + t.n;
  }
  return (Object.entries(tr).sort((a, b) => b[1] - a[1])[0]?.[0] || "") + "/" + (Object.entries(carry).sort((a, b) => b[1] - a[1])[0]?.[0] || "");
}
const byLabel = new Map();
for (const c of big.slice().sort((a, b) => b.boards.length - a.boards.length)) {
  const k = label(c.boards);
  const host = byLabel.get(k);
  if (host && jac(host.ctr, c.ctr) >= 0.3) { host.boards.push(...c.boards); host.ctr = center(host); c.gone = true; }
  else if (!host) byLabel.set(k, c);
}
const finalClusters = big.filter((c) => !c.gone);

const comps = finalClusters.map((c) => {
  const bs = c.boards, n = bs.length;
  const uc = {}, carry = {}, tr = {};
  for (const b of bs) {
    for (const u of b.units) { uc[u.id] = (uc[u.id] || 0) + 1; if (u.items.length === 3) carry[u.id] = (carry[u.id] || 0) + 1; }
    for (const t of b.traits) tr[t.id] = (tr[t.id] || 0) + t.n;
  }
  const core = Object.entries(uc).filter(([, v]) => v / n >= 0.5).sort((a, b) => b[1] - a[1]).map(([k]) => k);
  const mainCarry = Object.entries(carry).sort((a, b) => b[1] - a[1])[0]?.[0];
  const mainTrait = Object.entries(tr).sort((a, b) => b[1] - a[1])[0]?.[0];
  return {
    name: [mainTrait && tName(mainTrait), mainCarry && uName(mainCarry)].filter(Boolean).join(" "),
    ...stat(bs),
    core: core.map(uName),
    carry: mainCarry ? uName(mainCarry) : null,
  };
}).sort((a, b) => a.avg - b.avg);

// ---------- 유닛 · 삼신기 ----------
const byUnit = {}, byBuild = {};
for (const b of boards) for (const u of b.units) {
  (byUnit[u.id] ||= []).push(b);
  if (u.items.length === 3) (byBuild[u.id + "|" + u.items.join(",")] ||= []).push(b);
}
const units = Object.entries(byUnit).filter(([, v]) => v.length >= 20).map(([k, v]) => ({ name: uName(k), ...stat(v) })).sort((a, b) => a.avg - b.avg);
const builds = Object.entries(byBuild).filter(([, v]) => v.length >= MIN).map(([k, v]) => {
  const [u, items] = k.split("|");
  return { unit: uName(u), items: items.split(",").map(iName), ...stat(v) };
}).sort((a, b) => a.avg - b.avg);

const report = {
  meta: { made: new Date().toISOString(), set, days: DAYS, matches: matches.length, boards: boards.length, comps: comps.length, grouped: boards.length - dropped, ungrouped: dropped },
  comps, units, builds,
};
fs.mkdirSync(OUT, { recursive: true });
fs.writeFileSync(path.join(OUT, "analysis.json"), JSON.stringify(report, null, 1));

// ---------- 화면 출력 ----------
console.log(`세트 ${set} · 최근 ${DAYS}일 · 경기 ${matches.length}개 · 덱 ${boards.length}개`);
console.log(`조합 ${comps.length}개로 묶음 (묶인 덱 ${boards.length - dropped}개, 어디에도 안 맞은 덱 ${dropped}개)`);
const pct = (x) => (x * 100).toFixed(0) + "%";
console.log(`\n■ 조합 (${MIN}판 이상, 평균 등수 순)`);
for (const c of comps.slice(0, 15)) console.log(`  ${c.avg.toFixed(2)}  순방 ${pct(c.top4)}  1등 ${pct(c.win)}  ${String(c.n).padStart(4)}판  ${c.name}  [${c.core.slice(0, 8).join(", ")}]`);
console.log(`\n■ 유닛 (20판 이상)`);
for (const u of units.slice(0, 10)) console.log(`  ${u.avg.toFixed(2)}  순방 ${pct(u.top4)}  ${String(u.n).padStart(4)}판  ${u.name}`);
console.log(`\n■ 삼신기 (${MIN}판 이상)`);
for (const x of builds.slice(0, 10)) console.log(`  ${x.avg.toFixed(2)}  순방 ${pct(x.top4)}  ${String(x.n).padStart(4)}판  ${x.unit}: ${x.items.join(" + ")}`);
console.log("\n저장: tools/riot-out/analysis.json");
