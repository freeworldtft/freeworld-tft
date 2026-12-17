// FreeWorld TFT - 라이엇 공식 API 시제품 수집기
//
// 하는 일: 한국 서버 상위 티어 플레이어 → 최근 랭크 경기 → 경기 상세를 받아 간단한 통계를 만든다.
// 사용법: node tools/riot/collect-riot.mjs [--players 30] [--per 10] [--tier MASTER+]
//
// API 키는 코드나 git에 넣지 않는다. 아래 둘 중 하나로 준다.
//   - 환경 변수 RIOT_API_KEY
//   - tools/riot.local 파일에 키 한 줄 (git에 올라가지 않음)
//
// 개발 키 한도(초당 20회, 2분에 100회)를 지키도록 천천히 요청하고, 받은 경기는 tools/riot-cache 에 저장해
// 다시 실행하면 이미 받은 경기는 건너뛴다.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const TOOLS = path.resolve(HERE, "..");
const CACHE = path.join(TOOLS, "riot-cache");
const OUT = path.join(TOOLS, "riot-out");

const args = process.argv.slice(2);
const arg = (k, d) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : d; };
const PLAYERS = +arg("--players", "30");      // 경기를 가져올 플레이어 수
const PER = +arg("--per", "10");              // 플레이어당 최근 경기 수
const TIER = arg("--tier", "MASTER+");        // MASTER+ = 챌린저·그랜드마스터·마스터
const PLATFORM = "https://kr.api.riotgames.com";     // 한국 서버 (리그 정보)
const REGION = "https://asia.api.riotgames.com";     // 아시아 지역 (경기 정보)
const RANKED_QUEUE = 1100;

const keyFile = path.join(TOOLS, "riot.local");
const KEY = (process.env.RIOT_API_KEY || (fs.existsSync(keyFile) ? fs.readFileSync(keyFile, "utf8") : "")).trim();
if (!KEY) {
  console.error("라이엇 API 키가 없습니다. tools/riot.local 파일에 키를 한 줄로 저장하거나 RIOT_API_KEY 환경 변수를 설정하세요.");
  process.exit(1);
}

// ---------- 요청 한도 (개발 키: 1초 20회, 120초 100회) ----------
const stamps = [];
async function waitTurn() {
  for (;;) {
    const now = Date.now();
    while (stamps.length && now - stamps[0] > 120000) stamps.shift();
    const lastSec = stamps.filter((t) => now - t < 1000).length;
    if (stamps.length < 95 && lastSec < 18) { stamps.push(now); return; }
    const wait = stamps.length >= 95 ? 120000 - (now - stamps[0]) + 50 : 1000;
    await new Promise((r) => setTimeout(r, wait));
  }
}

let calls = 0;
async function api(url) {
  for (let tries = 0; tries < 5; tries++) {
    await waitTurn();
    calls++;
    const r = await fetch(url, { headers: { "X-Riot-Token": KEY } });
    if (r.status === 429) {
      const sec = +(r.headers.get("retry-after") || 10);
      console.log(`  요청 한도 → ${sec}초 대기`);
      await new Promise((res) => setTimeout(res, sec * 1000));
      continue;
    }
    if (r.status === 401 || r.status === 403) { const msg = (await r.text()).slice(0, 200); throw new Error(`키 오류 (${r.status}) ${url.replace(/\?.*/, "")}: ${msg}`); }
    if (r.status >= 500) { await new Promise((res) => setTimeout(res, 2000)); continue; }
    if (!r.ok) throw new Error(`${r.status} ${url.replace(/\?.*/, "")}`);
    return r.json();
  }
  throw new Error("여러 번 실패: " + url.replace(/\?.*/, ""));
}

// ---------- 1. 플레이어 목록 ----------
async function players() {
  const tiers = TIER === "MASTER+" ? ["challenger", "grandmaster", "master"] : [TIER.toLowerCase()];
  const list = [];
  for (const t of tiers) {
    const lg = await api(`${PLATFORM}/tft/league/v1/${t}?queue=RANKED_TFT`);
    for (const e of lg.entries || []) if (e.puuid) list.push({ puuid: e.puuid, lp: e.leaguePoints, tier: t });
    console.log(`  ${t}: ${lg.entries?.length || 0}명`);
    if (list.length >= PLAYERS * 3) break;
  }
  list.sort((a, b) => b.lp - a.lp);
  return list.slice(0, PLAYERS);
}

// ---------- 2. 경기 ID → 3. 경기 상세 ----------
async function main() {
  fs.mkdirSync(CACHE, { recursive: true });
  fs.mkdirSync(OUT, { recursive: true });
  console.log(`[1/4] 플레이어 목록 (${TIER}, ${PLAYERS}명)`);
  const ps = await players();

  console.log(`[2/4] 최근 경기 목록 (1인당 ${PER}판)`);
  const ids = new Set();
  for (const p of ps) {
    const got = await api(`${REGION}/tft/match/v1/matches/by-puuid/${p.puuid}/ids?count=${PER}`);
    for (const id of got) ids.add(id);
  }
  console.log(`  서로 다른 경기 ${ids.size}개`);

  console.log("[3/4] 경기 상세 (이미 받은 경기는 건너뜀)");
  const matches = [];
  let fetched = 0;
  for (const id of ids) {
    const f = path.join(CACHE, id + ".json");
    let m;
    if (fs.existsSync(f)) m = JSON.parse(fs.readFileSync(f, "utf8"));
    else { m = await api(`${REGION}/tft/match/v1/matches/${id}`); fs.writeFileSync(f, JSON.stringify(m)); fetched++; }
    if (m?.info?.queue_id === RANKED_QUEUE) matches.push(m);
    if (fetched && fetched % 25 === 0) console.log(`  ${fetched}개 받음...`);
  }
  console.log(`  랭크 경기 ${matches.length}개 (새로 받은 것 ${fetched}개, API 호출 ${calls}회)`);

  console.log("[4/4] 집계");
  const report = aggregate(matches);
  fs.writeFileSync(path.join(OUT, "prototype-stats.json"), JSON.stringify(report, null, 1));
  printReport(report);
}

// ---------- 집계 (시제품: 유닛·아이템·조합) ----------
function aggregate(matches) {
  const set = matches[0]?.info?.tft_set_number;
  const unit = {}, build = {}, comp = {};
  let boards = 0;
  for (const m of matches) {
    if (m.info.tft_set_number !== set) continue;
    for (const p of m.info.participants) {
      boards++;
      const place = p.placement;
      const add = (o, k) => { const x = (o[k] ||= { n: 0, sum: 0, top4: 0, win: 0 }); x.n++; x.sum += place; if (place <= 4) x.top4++; if (place === 1) x.win++; };
      for (const u of p.units || []) {
        add(unit, u.character_id);
        const items = (u.itemNames || []).slice().sort();
        if (items.length === 3) add(build, u.character_id + " | " + items.join(" + "));
      }
      // 조합 이름(시제품): 유닛 수가 가장 많은 특성 2개 + 아이템 3개를 든 주력 유닛
      const traits = (p.traits || []).filter((t) => t.style > 0).sort((a, b) => b.num_units - a.num_units).slice(0, 2).map((t) => t.name).sort();
      const carry = (p.units || []).filter((u) => (u.itemNames || []).length === 3).sort((a, b) => (b.rarity - a.rarity) || (b.tier - a.tier))[0];
      add(comp, traits.join("+") + (carry ? " / " + carry.character_id : ""));
    }
  }
  const fin = (o, min) => Object.entries(o).filter(([, x]) => x.n >= min)
    .map(([k, x]) => ({ k, n: x.n, avg: +(x.sum / x.n).toFixed(2), top4: +(x.top4 / x.n).toFixed(3), win: +(x.win / x.n).toFixed(3) }))
    .sort((a, b) => a.avg - b.avg);
  return {
    meta: { made: new Date().toISOString(), set, matches: matches.length, boards, tier: TIER, platform: "KR" },
    units: fin(unit, 20),
    builds: fin(build, 8),
    comps: fin(comp, 8),
  };
}

function printReport(r) {
  console.log(`\n세트 ${r.meta.set} · 경기 ${r.meta.matches}개 · 덱 ${r.meta.boards}개`);
  const show = (title, list, n) => {
    console.log(`\n${title} (상위 ${Math.min(n, list.length)}개, 평균 등수 순)`);
    for (const x of list.slice(0, n)) console.log(`  ${x.avg.toFixed(2)}  순방 ${(x.top4 * 100).toFixed(0)}%  ${x.n}판  ${x.k}`);
  };
  show("조합", r.comps, 10);
  show("유닛", r.units, 10);
  show("유닛 삼신기", r.builds, 10);
  console.log(`\n저장: tools/riot-out/prototype-stats.json`);
}

main().catch((e) => { console.error("실패:", e.message); process.exit(1); });
