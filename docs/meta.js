// 롤체버블 웹 통계 보기 – 앱과 같은 data.json 을 읽어 브라우저에서 그림
"use strict";
const BASE = "https://raw.githubusercontent.com/freeworldtft/freeworld-tft/data/";
const qs = new URLSearchParams(location.search);
const DATA_URL = qs.get("data") || BASE + "data.json";
const RANK_ORDER = ["PLATINUM+", "EMERALD+", "DIAMOND+", "MASTER+"];
const RANK_KO = { "PLATINUM+": "플래티넘+", "EMERALD+": "에메랄드+", "DIAMOND+": "다이아몬드+", "MASTER+": "마스터+" };
const CAT_KO = [["all", "전체"], ["craft", "완성"], ["radiant", "찬란"], ["artifact", "유물"], ["emblem", "상징"], ["support", "서포트"], ["component", "재료"], ["etc", "기타"]];
const RAR_KO = { silver: "실버", gold: "골드", prismatic: "프리즘" };
const GRP_KO = { combat: "전투", econ: "경제", items: "아이템", scaling: "성장", trait: "특성", misc: "기타" };

let D = null, rank = "", view = "comps";
const st = { lv: "", pick: -1, selU: "", q: "", type: "all", situ: true, sort: "avg", unitCost: 0, unitQ: "", itemCat: "all", itemQ: "", augR: "all", augQ: "", augG: "all", rw: "", dtab: "over", pins: [], coAll: false, embPick: "", customLv: 0, coLv: 0 };
let conds = []; // 검색 조건 칩 (유닛·특성·아이템·글자)
try { Object.assign(st, JSON.parse(localStorage.getItem("fw.web") || "{}"), { q: "", unitQ: "", itemQ: "", augQ: "" }); } catch (e) {}
const save = () => { try { localStorage.setItem("fw.web", JSON.stringify(st)); localStorage.setItem("fw.rank", rank); } catch (e) {} };

// ---------- 작은 도구 ----------
const $ = (s) => document.querySelector(s);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const icon = (t, api) => api ? `${BASE}icons/${t}/${String(api).toLowerCase()}.webp` : "";
const img = (t, api, cls = "ic", title = "") => api ? `<img class="${cls}" src="${icon(t, api)}" alt="${esc(title)}"${title ? ` data-tip="${esc(title)}"` : ""} loading="lazy" onerror="this.style.visibility='hidden'">` : "";
const pct = (x, d = 1) => x == null ? "-" : (x * 100).toFixed(d) + "%";
const pickPct = (x) => x == null ? "-" : pct(x, x >= 0.1 ? 1 : 2);
const f2 = (x) => x == null ? "-" : Number(x).toFixed(2);
const num = (n) => n == null ? "-" : n >= 10000 ? (n / 10000).toFixed(n >= 100000 ? 0 : 1) + "만" : n.toLocaleString("ko-KR");
const avgCls = (a) => a < 4.25 ? "g1" : a < 4.5 ? "g2" : a < 4.75 ? "g3" : "g4";
const tierOf = (a) => a < 4.25 ? "S" : a < 4.5 ? "A" : a < 4.75 ? "B" : a < 5 ? "C" : "D";
const uName = (u) => D.units[u]?.n || u;
const uCost = (u) => D.units[u]?.c || 0;
const iName = (i) => D.items[i]?.n || i;
const tName = (t) => D.traits[t]?.n || t;
const aName = (a) => D.augs[a]?.n || a;
const lvlKo = (l) => !l ? "" : l.startsWith("lvl ") ? l.slice(4) + "레벨 리롤" : l === "Fast 8" ? "빠른 8레벨" : l === "Fast 9" ? "빠른 9레벨" : "표준";
const diffKo = (d) => d === "Easy" ? ["쉬움", "easy"] : d === "Hard" ? ["어려움", "hard"] : ["보통", "med"];
const CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
const cho = (s) => [...String(s)].map((ch) => { const c = ch.charCodeAt(0) - 0xac00; return c >= 0 && c < 11172 ? CHO[Math.floor(c / 588)] : ch; }).join("");
const norm = (s) => String(s).toLowerCase().replace(/\s+/g, "");
function match(text, q) {
  if (!q) return true;
  const t = norm(text), n = norm(q);
  if (t.includes(n)) return true;
  return /^[ㄱ-ㅎ]+$/.test(n) && cho(t).includes(n);
}
function toast(msg) { const t = $("#toast"); t.textContent = msg; t.hidden = false; clearTimeout(toast.h); toast.h = setTimeout(() => (t.hidden = true), 1800); }

function unitHtml(u, opt = {}) {
  const c = uCost(u), items = opt.items || [];
  return `<div class="u${opt.collab ? " co" : ""}${opt.pick ? " pk" : ""}" data-tip="${esc(uName(u))}${items.length ? " · " + esc(items.map(iName).join(", ")) : ""}">${opt.star ? '<span class="st">★★★</span>' : ""}${img("u", u, "pic cost" + c, uName(u))}` +
    (opt.items !== undefined ? `<div class="its">${items.slice(0, 3).map((i) => img("i", i, "", iName(i))).join("")}</div>` : "") +
    (opt.emb ? `<span class="embb">${img("t", opt.emb, "", "")}</span>` : "") + (opt.name ? `<div class="un">${esc(uName(u))}</div>` : "") + "</div>";
}
const augIcon = (a, cls = "") => img("a", a, cls + " r-" + (D.augs[a]?.r || ""), aName(a));

// 상황별 조합에 필요한 것: 영웅 증강 → 필요한 상징 → 프로가 S티어로 꼽은 핵심 증강
function situKey(c) {
  if (!c.situ) return null;
  if (c.heroAug && D.augs[c.heroAug]) return { html: augIcon(c.heroAug), label: "영웅 증강 · " + aName(c.heroAug) };
  if (c.emblems && c.emblems.length) return { html: img("i", c.emblems[0], "", iName(c.emblems[0])), label: iName(c.emblems[0]) + " 필요" };
  for (const p of c.pro || []) {
    const t = (p.tiers || [])[0];
    if (!t || t.l !== "S") continue;
    const a = (t.a || []).filter((x) => D.augs[x] && !x.includes("HeroAugment")).slice(0, 2);
    if (a.length) return { html: a.map((x) => augIcon(x)).join(""), label: "핵심 증강 · " + a.map(aName).join(", ") };
    break;
  }
  return { html: "", label: "상황별" };
}

// ---------- 불러오기 ----------
async function load() {
  try {
    const r = await fetch(DATA_URL, { cache: "no-cache" });
    if (!r.ok) throw new Error(r.status);
    D = await r.json();
  } catch (e) {
    $("#info").textContent = "데이터를 불러오지 못했습니다. 잠시 뒤 새로고침해 주세요.";
    return;
  }
  const ranks = RANK_ORDER.filter((k) => D.meta.ranks && D.meta.ranks[k]);
  let saved = ""; try { saved = localStorage.getItem("fw.rank") || ""; } catch (e) {}
  rank = ranks.includes(saved) ? saved : D.meta.rank;
  $("#rank").innerHTML = ranks.map((k) => `<option value="${k}"${k === rank ? " selected" : ""}>${RANK_KO[k]} · 덱 ${num(D.meta.ranks[k])}개</option>`).join("");
  $("#rank").onchange = (e) => { rank = e.target.value; save(); applyRank(); render(); };
  for (const c of D.comps) {
    c.base = [c.avg, c.pick, c.win, c.top4, c.n]; c.baseTier = c.tier;
    c.search = [c.name, ...c.units.map(uName), ...c.traits.map((t) => tName(t[0])), ...(c.emblems || []).map(iName), c.heroAug ? aName(c.heroAug) : "",
      ...Object.values(c.builds || {}).flatMap((b) => b.flatMap((x) => x.i.map(iName)))].join(" ");
  }
  applyRank();
  fetch(BASE + "version.json", { cache: "no-store" }).then((r) => r.json()).then((v) => {
    const nt = v.notice; if (nt && nt.text) { const b = $("#notice"); b.innerHTML = `<span class="nb">공지</span> ${esc(nt.text)}${nt.url ? " ›" : ""}`; if (nt.url) { b.href = nt.url; } b.hidden = false; }
    const cr = v.creator; if (cr && cr.text) { const f = $("#creator"); f.innerHTML = `<b>제작자 한마디</b> ${esc(cr.text)}${cr.url ? ` <a href="${esc(cr.url)}" target="_blank" rel="noopener">${esc(cr.link || "바로 가기")}</a>` : ""}`; f.hidden = false; }
  }).catch(() => {});
  window.addEventListener("hashchange", route);
  route();
}
function applyRank() {
  const isBase = rank === D.meta.rank;
  for (const c of D.comps) {
    const x = (!isBase && c.rk && c.rk[rank]) || c.base;
    [c.avg, c.pick, c.win, c.top4, c.n] = x;
    c.tier = isBase || !(c.rk && c.rk[rank]) ? c.baseTier : tierOf(c.avg);
  }
  const m = D.meta;
  $("#info").innerHTML = `패치 ${esc(m.patch)} · 데이터 ${esc(m.date)}${m.time ? " (" + esc(m.time) + ")" : ""} · <b>${RANK_KO[rank] || rank}</b> 최근 ${m.days}일 덱 ${num(m.ranks[rank] || m.games)}개 분석` +
    (isBase ? "" : ` <span class="muted2">(조합 통계만 티어별, 나머지는 ${RANK_KO[m.rank]} 기준)</span>`);
}

// ---------- 주소(#) 로 화면 고르기 ----------
function route() {
  const h = decodeURIComponent(location.hash.slice(1));
  const [v, id] = h.split("/");
  view = ["comps", "collab", "units", "items", "augs", "rewards"].includes(v) ? v : "comps";
  document.querySelectorAll("#tabs a").forEach((a) => a.classList.toggle("on", a.dataset.v === view));
  closeSheet(true);
  if (view === "comps") { if (id) { expandComp(id); return; } openId = null; }
  render();
  if (id) openDetail(view, id);
}
function go(v, id) { location.hash = id ? `${v}/${encodeURIComponent(id)}` : v; }

function render() {
  if (!D) return;
  const el = $("#view");
  ({ comps: renderComps, collab: renderCollab, units: renderUnits, items: renderItems, augs: renderAugs, rewards: renderRewards })[view](el);
}
const chips = (list, cur, key) => list.map(([k, l]) => `<button class="chip${String(cur) === String(k) ? " on" : ""}" data-k="${key}" data-v="${esc(k)}">${esc(l)}</button>`).join("");
function bindChips(el, after) {
  el.querySelectorAll(".chip[data-k]").forEach((b) => b.onclick = () => {
    const k = b.dataset.k; let v = b.dataset.v;
    if (k === "situ") st.situ = !st.situ; else st[k] = typeof st[k] === "number" ? +v : v;
    save(); after ? after() : render();
  });
}
function bindSearch(el, key, rerender) {
  const inp = el.querySelector("input[type=search]");
  if (!inp) return;
  inp.value = st[key];
  inp.oninput = () => { st[key] = inp.value; rerender(); };
}

// ---------- 조합 ----------
// 목록 줄: 특성 칩 + 유닛(별·아이템·이름) + 4가지 통계. 누르면 그 줄 아래에서 바로 펼침 (앱과 같은 흐름)
const TRAIT_COL = ["#5a5e66", "#b0806a", "#9db1bb", "#e0bc55", "#a6e8f0", "#ff9e45", "#ff9e45"];
function traitChips(c) {
  const list = (c.traits || []).map(([t, lv]) => { const tr = D.traits[t]; if (!tr || !tr.bp) return null; const n = tr.bp[lv - 1], s = tr.st?.[lv - 1] || 1; return n > 1 ? { t, n, s } : null; })
    .filter(Boolean).sort((a, b) => b.s - a.s || b.n - a.n);
  return `<div class="tchips">${list.map((x) => `<span class="tchip" style="--tc:${TRAIT_COL[x.s] || TRAIT_COL[0]}" data-tip="${esc(tName(x.t))} ${x.n}">${img("t", x.t, "", "")}${x.n}</span>`).join("")}</div>`;
}
function optTraits(o) {
  return (o.t || []).map((v) => { const t = D.tL[Math.floor(v / 10)], lv = v % 10, tr = D.traits[t]; if (!tr || lv < 1 || !tr.bp || tr.bp[lv - 1] <= 1) return null; return { n: tr.bp[lv - 1], s: tr.st?.[lv - 1] || 1, name: tr.n }; })
    .filter(Boolean).sort((a, b) => b.s - a.s || b.n - a.n).map((x) => `${x.n} ${x.name}`).join(", ");
}
let openId = null;

function renderComps(el) {
  el.innerHTML = `<div class="filters">
    <div class="grow csearch"><div class="condbox" id="condbox"><span id="condchips"></span><input type="search" id="cq" placeholder="유닛·특성·아이템 검색 (초성 OK)" aria-label="조합 검색" autocomplete="off"></div><div class="sugg" id="sugg" hidden></div></div>
    ${chips([["all", "전체"], ["reroll", "리롤"], ["fast", "빠른 레벨업"], ["std", "표준"], ["pinned", "📌 고정됨"]], st.type, "type")}
    <span class="sep"></span>
    <button class="chip${st.situ ? " on" : ""}" data-k="situ">${st.situ ? "☑" : "☐"} 상황별 조합</button><button class="chip qbtn" id="situHelp" aria-label="상황별 조합 설명">?</button>
    <select id="sort" aria-label="정렬">${[["avg", "정렬: 평균 등수"], ["win", "정렬: 1등 확률"], ["top4", "정렬: 순방 확률"], ["pick", "정렬: 많이 쓰는 순"]].map(([k, l]) => `<option value="${k}"${st.sort === k ? " selected" : ""}>${l}</option>`).join("")}</select>
  </div>
  <div class="helpbox" id="situBox" hidden>상황별 조합: 특정 증강·상징·아이템이 나왔을 때만 노려 볼 만한 조합입니다.<br>체크를 끄면 언제든 쓰기 좋은 기본 조합만 보입니다.</div>
  <p class="hint" id="clistInfo"></p>
  <div class="list" id="clist"></div>`;
  bindChips(el);
  $("#sort").onchange = (e) => { st.sort = e.target.value; save(); drawComps(); };
  bindCondSearch();
  $("#situHelp").onclick = () => { $("#situBox").hidden = !$("#situBox").hidden; };
  drawComps();
}
// 검색: 글자를 치면 유닛·특성·아이템 후보가 뜨고, 엔터나 클릭으로 조건 칩이 됨. 칩을 모두 만족하는 조합만
let candCache = null;
function cands() {
  if (candCache) return candCache;
  const used = { u: new Set(), t: new Set(), i: new Set() };
  for (const c of D.comps) { c.units.forEach((u) => used.u.add(u)); c.traits.forEach((t) => used.t.add(t[0])); Object.values(c.builds || {}).forEach((b) => b.forEach((x) => x.i.forEach((i) => used.i.add(i)))); (c.emblems || []).forEach((i) => used.i.add(i)); }
  candCache = [...[...used.u].map((a) => ({ k: "u", a, n: uName(a) })), ...[...used.t].map((a) => ({ k: "t", a, n: tName(a) })), ...[...used.i].map((a) => ({ k: "i", a, n: iName(a) }))];
  return candCache;
}
const KIND_KO = { u: "유닛", t: "특성", i: "아이템", q: "글자" };
function condOk(c, k) {
  if (k.k === "u") return c.units.includes(k.a);
  if (k.k === "t") return c.traits.some((t) => t[0] === k.a);
  if (k.k === "i") return (c.emblems || []).includes(k.a) || Object.values(c.builds || {}).some((b) => b.some((x) => x.i.includes(k.a)));
  return match(c.search, k.a);
}
function bindCondSearch() {
  const inp = $("#cq"), sg = $("#sugg"); let hits = [], sel = 0;
  const chipsHtml = () => { $("#condchips").innerHTML = conds.map((k, n) => `<span class="cond" data-n="${n}">${k.k === "u" ? img("u", k.a, "ic s", "") : k.k === "t" ? img("t", k.a, "ic s", "") : k.k === "i" ? img("i", k.a, "ic s", "") : ""}${esc(k.k === "q" ? '"' + k.n + '"' : k.n)} ✕</span>`).join(""); $("#condchips").querySelectorAll("[data-n]").forEach((x) => x.onclick = () => { conds.splice(+x.dataset.n, 1); chipsHtml(); drawComps(); }); inp.placeholder = conds.length ? "조건 추가" : "유닛·특성·아이템 검색 (초성 OK)"; };
  const add = (k) => { if (!conds.some((x) => x.k === k.k && x.a === k.a)) conds.push(k); inp.value = ""; st.q = ""; sg.hidden = true; chipsHtml(); drawComps(); inp.focus(); };
  const show = () => {
    const q = inp.value.trim(); st.q = "";
    if (!q) { sg.hidden = true; drawComps(); return; }
    hits = cands().filter((x) => match(x.n, q) && !conds.some((k) => k.k === x.k && k.a === x.a)).sort((a, b) => (norm(a.n).startsWith(norm(q)) ? 0 : 1) - (norm(b.n).startsWith(norm(q)) ? 0 : 1) || a.n.length - b.n.length).slice(0, 8);
    sel = 0;
    sg.innerHTML = hits.map((x, n) => `<button class="sg${n === sel ? " on" : ""}" data-n="${n}">${img(x.k, x.a, "ic s" + (x.k === "u" ? " cost" + uCost(x.a) : ""), "")}<b>${esc(x.n)}</b><span>${KIND_KO[x.k]}</span></button>`).join("") + `<button class="sg" data-q="1"><b>"${esc(q)}"</b><span>글자 그대로 찾기</span></button>`;
    sg.hidden = false;
    sg.querySelectorAll("[data-n]").forEach((b) => b.onmousedown = (e) => { e.preventDefault(); add(hits[+b.dataset.n]); });
    sg.querySelector("[data-q]").onmousedown = (e) => { e.preventDefault(); add({ k: "q", a: q, n: q }); };
    st.q = q; drawComps();
  };
  inp.oninput = show;
  inp.onkeydown = (e) => {
    if (e.key === "Enter") { e.preventDefault(); const q = inp.value.trim(); if (!q) return; add(hits[sel] || { k: "q", a: q, n: q }); }
    else if (e.key === "Backspace" && !inp.value && conds.length) { conds.pop(); chipsHtml(); drawComps(); }
    else if ((e.key === "ArrowDown" || e.key === "ArrowUp") && hits.length) { e.preventDefault(); sel = (sel + (e.key === "ArrowDown" ? 1 : hits.length - 1)) % hits.length; sg.querySelectorAll(".sg").forEach((b, n) => b.classList.toggle("on", n === sel)); }
    else if (e.key === "Escape") sg.hidden = true;
  };
  inp.onblur = () => setTimeout(() => (sg.hidden = true), 120);
  $("#condbox").onclick = () => inp.focus();
  chipsHtml();
}
function drawComps() {
  const box = $("#clist"); if (!box) return;
  let list = D.comps.filter((c) => {
    if (!st.situ && c.situ && c.id !== openId) return false;
    if (st.type === "reroll" && !(c.lvl || "").startsWith("lvl")) return false;
    if (st.type === "fast" && !(c.lvl || "").startsWith("Fast")) return false;
    if (st.type === "std" && c.lvl !== "Standard") return false;
    if (st.type === "pinned" && !st.pins.includes(c.id)) return false;
    return conds.every((k) => condOk(c, k)) && match(c.search, st.q);
  });
  const key = st.sort, pin = (c) => st.pins.includes(c.id) ? 0 : 1;
  list.sort((a, b) => pin(a) - pin(b) || (key === "avg" ? a.avg - b.avg : b[key] - a[key]));
  const ci = $("#clistInfo"); if (ci) ci.textContent = `${list.length}개 조합 · 누르면 바로 아래에 배치와 운영이 펼쳐집니다 · 📌로 고정`;
  if (!list.length) { box.innerHTML = `<div class="empty">${st.type === "pinned" ? "고정한 조합이 없습니다. 조합 줄의 📌를 누르면 고정됩니다." : "조건에 맞는 조합이 없습니다."}</div>`; return; }
  box.innerHTML = list.map((c) => {
    const k = situKey(c), stars = new Set(c.stars || []), [dk, dc] = diffKo(c.diff);
    return `<div class="comp t-b${c.tier}${c.id === openId ? " open" : ""}" id="c${c.id}"><div class="row" data-id="${c.id}" tabindex="0" aria-expanded="${c.id === openId}">
      <div class="badge t-${c.tier}">${c.tier}</div>
      <div class="nmcol"><div class="nm">${esc(c.name)}</div>
        <div class="tags">${st.pins.includes(c.id) ? '<span class="tag pin">📌 고정</span>' : ""}<span class="tag ac">${lvlKo(c.lvl)}</span><span class="tag ${dc}">${dk}</span>${k ? `<span class="key" data-tip="${esc(k.label)}">${k.html}${esc(k.label.length > 16 ? k.label.split(" · ")[0] : k.label)}</span>` : ""}</div></div>
      <div class="ucol">${traitChips(c)}<div class="units">${c.units.map((u) => unitHtml(u, { star: stars.has(u), items: (!c.rec || c.rec.includes(u)) && (c.builds[u] || [])[0]?.i || [], name: true })).join("")}</div></div>
      <div class="stats4"><div><b class="${avgCls(c.avg)}">${f2(c.avg)}</b><span>평균 등수</span></div><div><b>${pickPct(c.pick)}</b><span>픽률</span></div><div><b>${pct(c.win)}</b><span>1등</span></div><div><b>${pct(c.top4)}</b><span>순방</span></div></div>
      <div class="chev"><button class="pinbtn${st.pins.includes(c.id) ? " on" : ""}" data-pin="${c.id}" aria-label="고정" data-tip="${st.pins.includes(c.id) ? "고정 풀기" : "맨 위에 고정"}">📌</button>${c.id === openId ? "▲" : "▼"}</div>
    </div>${c.id === openId ? `<div class="cdet" id="cdet">${compPanel(c)}</div>` : ""}</div>`;
  }).join("");
  box.querySelectorAll("[data-pin]").forEach((b) => b.onclick = (e) => { e.stopPropagation(); const id = b.dataset.pin; st.pins = st.pins.includes(id) ? st.pins.filter((x) => x !== id) : [id, ...st.pins]; save(); toast(st.pins.includes(id) ? "맨 위에 고정했습니다" : "고정을 풀었습니다"); drawComps(); });
  box.querySelectorAll(".row").forEach((r) => {
    const t = () => { const id = r.dataset.id; if (openId === id) { openId = null; history.replaceState(null, "", "#comps"); drawComps(); } else go("comps", id); };
    r.onclick = t; r.onkeydown = (e) => { if (e.key === "Enter") t(); };
  });
  if (openId) bindPanel();
}
function expandComp(id) {
  const c = D.comps.find((x) => x.id === id); if (!c) return;
  if (openId !== id) { openId = id; st.pick = -1; st.lv = ""; st.selU = ""; st.dtab = "over"; }
  if (!$("#clist")) renderComps($("#view")); else drawComps();
  const el = document.getElementById("c" + id);
  if (el) { const top = el.getBoundingClientRect().top + scrollY - 70; if (Math.abs(el.getBoundingClientRect().top - 70) > 60) scrollTo({ top, behavior: "smooth" }); }
}

// 배치판 (앱과 같은 4줄 × 7칸 육각형)
function boardSvg(units, pos, stars) {
  const W = 750, hw = W / 7.5, hh = hw * 1.1547, H = hh + 3 * hh * 0.75 + 16;
  const at = {};
  for (const u of units) for (const cl of (pos && pos[u]) || []) if (!(cl in at)) { at[cl] = u; break; }
  const costCol = ["#6b707a", "#8a8f98", "#16a87e", "#2f7fd0", "#b43fd0", "#f0a92e", "#6b707a", "#ff6ad5"];
  let defs = "", body = "";
  for (let y = 0; y < 28; y++) {
    const b = Math.floor(y / 7), col = y % 7;
    const cx = hw / 2 + col * hw + (b % 2) * hw / 2, cy = 8 + hh / 2 + b * hh * 0.75;
    const rw = hw / 2 - 2, rh = hh / 2 - 2;
    const pts = [[cx, cy - rh], [cx + rw, cy - rh / 2], [cx + rw, cy + rh / 2], [cx, cy + rh], [cx - rw, cy + rh / 2], [cx - rw, cy - rh / 2]].map((p) => p.map((v) => v.toFixed(1)).join(",")).join(" ");
    const u = at[28 - (b * 7 + 6 - (y % 7))];
    if (!u) { body += `<polygon points="${pts}" fill="var(--bg3)"/>`; continue; }
    defs += `<clipPath id="h${y}"><polygon points="${pts}"/></clipPath>`;
    body += `<g data-tip="${esc(uName(u))}"><polygon points="${pts}" fill="var(--bg3)"/><image href="${icon("u", u)}" x="${(cx - rh).toFixed(1)}" y="${(cy - rh).toFixed(1)}" width="${(2 * rh).toFixed(1)}" height="${(2 * rh).toFixed(1)}" clip-path="url(#h${y})" preserveAspectRatio="xMidYMid slice"/>` +
      `<polygon points="${pts}" fill="none" stroke="${costCol[uCost(u)] || "#6b707a"}" stroke-width="4"/>` +
      (stars.has(u) ? `<text x="${cx.toFixed(1)}" y="${(cy - rh + 16).toFixed(1)}" text-anchor="middle" font-size="18" fill="var(--star)" stroke="#000" stroke-width=".6">★★★</text>` : "") +
      `<text x="${cx.toFixed(1)}" y="${(cy + rh - 6).toFixed(1)}" text-anchor="middle" font-size="13" font-weight="700" fill="#fff" stroke="#000" stroke-width="3" paint-order="stroke">${esc(uName(u).slice(0, 4))}</text></g>`;
  }
  return `<svg class="board" viewBox="0 0 ${W} ${H.toFixed(0)}" role="img" aria-label="추천 배치"><defs>${defs}</defs>${body}</svg>`;
}

// 펼친 조합: 탭 5개. 첫 탭은 왼쪽(레벨별 구성)만 스크롤, 오른쪽(배치·레벨업·리롤·공동 선택)은 고정
const LV_RE = /^(early|custom|\d+)$/;
const codeBtn = (c) => c.code ? `<button class="codebtn" data-code="${esc(c.code)}" data-tip="게임 팀 빌더에 붙여 넣으면 이 조합이 그대로 들어갑니다">📋 팀 코드 복사</button>` : "";
function compPanel(c) {
  const tabs = [["over", "선택지 & 빠른 시작"], ["item", "유닛 & 아이템"], ["stat", "특성 & 통계"], ["pro", "프로 증강 & 팁"], ["ctr", "카운터"]];
  if (!tabs.some((t) => t[0] === st.dtab)) st.dtab = "over";
  // 좁은 화면에서는 탭 줄 끝의 단추가 화면 밖으로 밀려서, 탭 바로 아래(배치 위) 단추(.bcode)를 씀
  const head = `<div class="ptabs">${tabs.map(([t, l]) => `<button data-t="${t}" class="${st.dtab === t ? "on" : ""}">${l}</button>`).join("")}
    <button class="pinbtn2${st.pins.includes(c.id) ? " on" : ""}" data-pin2="${c.id}">${st.pins.includes(c.id) ? "📌 고정됨" : "📌 고정"}</button>${codeBtn(c)}</div>`;
  return head + (c.code ? `<div class="bcode">${codeBtn(c)}</div>` : "") + `<div class="pbody">${({ over: panelOver, item: panelItem, stat: panelStat, pro: panelPro, ctr: panelCtr })[st.dtab](c)}</div>`;
}
function panelOver(c) {
  const stars = new Set(c.stars || []);
  const levels = Object.keys(c.options || {}).sort((a, b) => a - b);
  const fl = Object.fromEntries((c.finalLevels || []).map((x) => [String(x.lv), x]));
  if (!LV_RE.test(st.lv || "") || (st.lv !== "early" && st.lv !== "custom" && !levels.includes(st.lv))) st.lv = (c.early && Object.keys(c.early).length) ? "early" : levels[0] || "early";
  const lvTabs = [["early", "초반", ""], ...levels.map((L) => [L, "Lv " + L, fl[L] ? pct(fl[L].pct) : ""]), ...((c.embl || []).some((e) => e.t) ? [["custom", "✦ 사용자 지정", "상징별"]] : [])];
  let rows = [], board = c.units;
  if (st.lv === "early") {
    rows = Object.keys(c.early || {}).sort((a, b) => a - b).map((L, i) => { const o = c.early[L][0]; return { i, head: `${L}레벨`, units: o.u, big: pct(o.win), small: "라운드 승률", cls: "" }; });
  } else if (st.lv === "custom") {
    // 사용자 지정: 레벨과 상징(+1 특성)을 고르면 그 상징을 낀 변형만 평균 등수순. 상징을 주로 드는 유닛에 표시
    if (!levels.includes(String(st.customLv))) st.customLv = levels.includes("8") ? 8 : +levels[0] || 0;
    const ep = st.embPick, hold = ep ? ((c.embl || []).find((e) => e.t === ep)?.u || []).map((x) => x.u) : [];
    rows = (c.options[st.customLv] || []).filter((o) => o.n >= 10 && (!ep || (o.e || []).some((x) => D.tL[x] === ep))).sort((a, b) => a.avg - b.avg).slice(0, 8)
      .map((o, i) => { const us = o.u.map((x) => D.uL[x]).filter(Boolean); return { i, head: optTraits(o), units: us, holder: us.find((u) => hold.includes(u)), big: f2(o.avg), small: `평균 등수 · ${num(o.n)}덱`, cls: avgCls(o.avg), emb: (o.e || []).map((x) => D.tL[x]) }; });
  } else {
    rows = (c.options[st.lv] || []).slice(0, 6).map((o, i) => ({ i, head: (o.e || []).map((x) => `+${D.traits[D.tL[x]]?.n || ""} 상징 · `).join("") + optTraits(o), units: o.u.map((x) => D.uL[x]).filter(Boolean), big: f2(o.avg), small: `평균 등수 · ${num(o.n)}덱`, cls: avgCls(o.avg), emb: (o.e || []).map((x) => D.tL[x]) }));
  }
  const pick = rows.find((r) => r.i === st.pick) || rows[0];
  if (pick && st.lv !== "early") board = pick.units;
  const embCols = st.lv === "custom" ? `<div class="embcols">${(c.embl || []).filter((e) => e.t).map((e) => `<button class="ecol${st.embPick === e.t ? " on" : ""}" data-emb="${e.t}" data-tip="${esc(tName(e.t))} 상징 · 낀 판 평균 ${f2(e.avg)}등 · ${pct(e.p)}가 낌">${img("t", e.t, "ic", "")}<b class="${avgCls(e.avg)}">${f2(e.avg)}</b><span>${pct(e.p, 0)}</span></button>`).join("")}</div>
      <div class="clvs">${levels.map((L) => `<button data-clv="${L}" class="${String(st.customLv) === L ? "on" : ""}">레벨 ${L}</button>`).join("")}</div>
      <p class="muted2 cnote">${st.embPick ? `${esc(tName(st.embPick))} 상징을 낀 구성 · 상징을 주로 드는 유닛에 ✦ 표시` : "위에서 상징 특성을 누르면 그 상징을 낀 덱만 보입니다."}</p>` : "";
  if (pick && st.lv === "early" && st.pick >= 0) board = pick.units;
  const emb = (c.embl || []).filter((e) => e.p >= 0.03 && e.n >= 100).sort((a, b) => a.avg - b.avg).slice(0, 4);
  const lu = (c.levelUp || []);
  const topAugs = (c.pro || []).map((p) => (p.tiers || [])[0]).find((t) => t && t.a && t.a.length);
  return `<div class="two">
    <div class="lcol">
      <div class="lvtabs">${lvTabs.map(([k, l, p]) => `<button data-lv="${k}" class="${st.lv === k ? "on" : ""}"${fl[k] ? ` data-tip="이 조합을 한 판의 ${pct(fl[k].pct)}가 ${k}레벨로 게임을 마쳤고, 평균 ${f2(fl[k].avg)}등"` : ""}><b>${l}</b><span>${p || "&nbsp;"}</span></button>`).join("")}</div>
      ${st.lv !== "early" && st.lv !== "custom" && emb.length ? `<div class="embrow"><span class="muted2">추천 상징 <small>누르면 상징 낀 구성</small></span>${emb.map((e) => `<span class="rw click" data-emb="${e.t}" data-tip="낀 판 평균 ${f2(e.avg)}등 · 많이 낀 유닛: ${esc((e.u || []).slice(0, 2).map((x) => uName(x.u)).join(", "))}">${img("i", e.i, "ic s", "")}${esc(tName(e.t))} <b class="${avgCls(e.avg)}">${f2(e.avg)}</b></span>`).join("")}</div>` : ""}
      ${embCols}<div class="lscroll">${rows.map((r) => `<div class="orow${pick && r.i === pick.i ? " on" : ""}" data-pick="${r.i}">
          <div class="olab">${st.lv === "early" ? `<span class="lvpill">${r.head}</span>` : `<span class="otr">${esc(r.head)}</span>`}</div>
          <div class="units">${r.units.map((u) => unitHtml(u, { star: stars.has(u), name: true, emb: r.holder === u ? st.embPick : "" })).join("")}</div>
          ${r.emb && r.emb.length ? `<div class="oemb muted2">상징: ${r.emb.map(tName).join(", ")}</div>` : ""}
          <div class="ostat"><b class="${r.cls}">${r.big}</b><span>${r.small}</span></div></div>`).join("") || `<div class="empty">${st.lv === "custom" && st.embPick ? "이 레벨에서 이 상징을 쓴 변형이 충분하지 않습니다. 다른 레벨을 골라 보세요." : "자료가 없습니다."}</div>`}</div>
    </div>
    <div class="rcol">
      <div class="rtitle">배치${st.lv !== "early" || st.pick >= 0 ? " <small>왼쪽에서 고른 구성</small>" : ""}</div>
      ${boardSvg(board, c.pos, stars)}
      <div class="rtitle">레벨업: <b>${lvlKo(c.lvl)}</b></div>
      <div class="lvgrid">${lu.map((x) => { const rr = (c.rerolls || {})[x.lv]; return `<div><span>${x.lv}레벨</span><b>${x.at && x.at !== "-" ? x.at : "–"}</b><i data-tip="${x.lv}레벨에서 한 판에 평균 ${rr == null ? 0 : rr}번 리롤"${rr >= 10 ? ' class="hot"' : ""}>${rr == null || rr < 0.5 ? "-" : "↻" + Math.round(rr) + "회"}</i></div>`; }).join("")}</div>
      ${topAugs ? `<div class="rtitle">추천 증강 <small>프로 S티어</small></div><div class="augline">${topAugs.a.slice(0, 6).map((a) => `<span data-tip="${esc(aName(a))}">${augIcon(a, "ic")}</span>`).join("")}</div>` : ""}
      <div class="rtitle">공동 선택 우선순위</div>
      <div class="carousel">${(c.carousel || []).slice(0, 9).map((x, i) => `${i ? '<span class="arr">›</span>' : ""}<span class="cit" data-tip="${esc(iName(x.i))} · 게임당 ${x.p.toFixed(1)}개">${img("i", x.i, "ic", "")}<em>×${Math.max(1, Math.round(x.p))}</em></span>`).join("")}</div>
    </div></div>`;
}
function panelItem(c) {
  const stars = new Set(c.stars || []);
  const us = c.unitStats || [];
  if (!st.selU || !us.some((x) => x.u === st.selU)) st.selU = Object.keys(c.builds || {})[0] || us[0]?.u;
  const u = st.selU, b = (c.builds || {})[u] || [], s = us.find((x) => x.u === u) || {};
  const maxI = Math.max(0.01, ...(c.topItems || []).map((x) => x.p));
  return `<div class="three">
    <div class="pcol"><div class="rtitle">챔피언 사용률 <small>누르면 추천 아이템</small></div><div class="lscroll">${us.map((x) => `<div class="brow click${x.u === u ? " on" : ""}" data-u="${x.u}">${img("u", x.u, "ic cost" + uCost(x.u), "")}<div class="bar"><i style="width:${(x.p * 100).toFixed(0)}%"></i><span>${esc(uName(x.u))}</span></div><b class="${avgCls(x.avg)}">${f2(x.avg)}</b><em>${pct(x.p, 0)}</em></div>`).join("")}</div></div>
    <div class="pcol mid"><div class="selu">${unitHtml(u, { star: stars.has(u) })}<div><b>${esc(uName(u))}</b><span class="muted2">이 조합에서 평균 <strong class="${avgCls(s.avg)}">${f2(s.avg)}</strong>등 · 사용 ${pct(s.p, 0)}</span></div></div>
      <div class="rtitle">추천 아이템 빌드</div>${b.length ? b.map((x, i) => `<div class="build${i === 0 ? " best" : ""}"><div>${x.i.map((it) => `<span data-tip="${esc(iName(it))}">${img("i", it, "ic", "")}</span>`).join("")}</div><span class="bn">${x.i.map(iName).join(" · ")}</span><b class="${avgCls(x.avg)}">${f2(x.avg)}</b><em>${num(x.n)}덱</em></div>`).join("") : `<p class="muted2">이 유닛은 보통 아이템 없이 씁니다.</p>`}
      ${(c.alts || []).length ? `<div class="rtitle">대체 기물 <small>넣었을 때 평균 등수</small></div><div class="alts">${c.alts.slice(0, 6).map((x) => `<span class="rw" data-tip="${pct(x.p, 0)}가 넣음">${img("u", x.u, "ic s cost" + uCost(x.u), "")}${esc(uName(x.u))} <b class="${avgCls(x.avg)}">${f2(x.avg)}</b></span>`).join("")}</div>` : ""}</div>
    <div class="pcol"><div class="rtitle">핵심 아이템 <small>게임당 개수 · 평균 등수</small></div><div class="lscroll">${(c.topItems || []).map((x) => `<div class="brow">${img("i", x.i, "ic", "")}<div class="bar"><i style="width:${(x.p / maxI * 100).toFixed(0)}%"></i><span>${esc(iName(x.i))}</span></div><b class="${avgCls(x.avg)}">${f2(x.avg)}</b><em>${x.p.toFixed(2)}</em></div>`).join("")}</div></div>
  </div>`;
}
function panelStat(c) {
  const fl = (c.finalLevels || []).filter((x) => x.pct > 0.003), maxP = Math.max(0.01, ...fl.map((x) => x.pct));
  const rr = Object.entries(c.rerolls || {}), maxR = Math.max(1, ...rr.map(([, v]) => v));
  return `<div class="three">
    <div class="pcol"><div class="rtitle">특성 단계별 평균 등수 <small>비율</small></div><div class="lscroll">${(c.traitStats || []).map((t) => { const tot = t.lv.reduce((s, l) => s + l.n, 0) || 1; return `<div class="trow">${img("t", t.t, "ic s", "")}<b>${esc(tName(t.t))}</b><div>${[...t.lv].sort((a, b) => a.l - b.l).map((l) => `<span class="tag" data-tip="${pct(l.n / tot, 0)}의 판">${D.traits[t.t]?.bp?.[l.l - 1] ?? l.l} → <b class="${avgCls(l.avg)}">${f2(l.avg)}</b></span>`).join("")}</div></div>`; }).join("")}</div></div>
    <div class="pcol"><div class="rtitle">최종 레벨 <small>비율 · 평균 등수</small></div><div class="bars">${fl.map((x) => `<div class="barrow"><span>${x.lv}레벨</span><div class="track"><div class="fill" style="width:${(x.pct / maxP * 100).toFixed(0)}%"></div></div><span class="n">${pct(x.pct, 0)} · <b class="${avgCls(x.avg)}">${f2(x.avg)}</b></span></div>`).join("")}</div>
      <div class="rtitle" style="margin-top:14px">레벨별 리롤 횟수 <small>한 판 평균</small></div><div class="bars">${rr.map(([l, v]) => `<div class="barrow"><span>${l}레벨</span><div class="track"><div class="fill" style="width:${(v / maxR * 100).toFixed(0)}%;background:var(--mid)"></div></div><span class="n">${v}회</span></div>`).join("")}</div></div>
    <div class="pcol"><div class="rtitle">통계 (${RANK_KO[rank] || rank})</div><div class="kgrid"><div><b class="${avgCls(c.avg)}">${f2(c.avg)}</b><span>평균 등수</span></div><div><b>${pct(c.top4)}</b><span>순방</span></div><div><b>${pct(c.win)}</b><span>1등</span></div><div><b>${pickPct(c.pick)}</b><span>픽률</span></div><div><b>${num(c.n)}</b><span>게임</span></div></div></div>
  </div>`;
}
function panelPro(c) {
  if (!(c.pro || []).length) return `<div class="empty">등록된 프로 공략이 없습니다.</div>`;
  return `<div class="lscroll" style="max-height:none">${c.pro.map((p) => `<div class="pro two"><div><b>${esc(p.title)}</b> <span class="by">${esc(p.by || "")}</span>${(p.tiers || []).length ? (p.tiers.map((t) => `<div class="tierline"><span class="tl t-${esc(t.l)}">${esc(t.l)}</span>${t.a.map((a) => `<span class="inline">${augIcon(a, "ic")}${esc(aName(a))}</span>`).join("")}</div>`).join("")) : `<p class="muted2">증강 티어 없음</p>`}</div><div>${p.notes ? `<pre>${esc(p.notes)}</pre>` : `<p class="muted2">팁 없음</p>`}</div></div>`).join("")}</div>`;
}
function panelCtr(c) {
  const rows = (c.counters || []).map((x) => ({ x, o: D.comps.find((z) => z.id === x.id) })).filter((r) => r.o);
  if (!rows.length) return `<div class="empty">자료가 없습니다.</div>`;
  return `<p class="muted2" style="margin:0 0 8px">같은 판에 있으면 이 조합의 등수가 떨어지는 조합입니다. 누르면 그 조합으로 이동합니다.</p>${rows.map(({ x, o }) => `<div class="orow click" data-go="${o.id}"><div class="olab"><span class="badge t-${o.tier}" style="display:inline-grid;width:24px;height:24px;font-size:.78rem">${o.tier}</span> <b>${esc(o.name)}</b></div><div class="units">${o.units.map((u) => unitHtml(u, { name: true })).join("")}</div><div class="ostat"><b class="g4">+${x.d.toFixed(2)}</b><span>등수 손해</span></div></div>`).join("")}`;
}
function bindPanel() {
  const p = $("#cdet"); if (!p) return;
  const c = D.comps.find((x) => x.id === openId);
  const redraw = () => { p.innerHTML = compPanel(c); bindPanel(); };
  p.querySelectorAll(".ptabs button[data-t]").forEach((b) => b.onclick = () => { st.dtab = b.dataset.t; save(); redraw(); });
  p.querySelectorAll("[data-lv]").forEach((b) => b.onclick = () => { st.lv = b.dataset.lv; st.pick = -1; redraw(); });
  p.querySelectorAll("[data-pick]").forEach((b) => b.onclick = () => { st.pick = +b.dataset.pick; const sc = p.querySelector(".lscroll").scrollTop; redraw(); p.querySelector(".lscroll").scrollTop = sc; });
  p.querySelectorAll("[data-u]").forEach((b) => b.onclick = () => { st.selU = b.dataset.u; const sc = p.querySelector(".lscroll").scrollTop; redraw(); p.querySelector(".lscroll").scrollTop = sc; });
  p.querySelectorAll("[data-go]").forEach((b) => b.onclick = () => go("comps", b.dataset.go));
  p.querySelectorAll("[data-pin2]").forEach((b) => b.onclick = () => { const id = b.dataset.pin2; st.pins = st.pins.includes(id) ? st.pins.filter((x) => x !== id) : [id, ...st.pins]; save(); drawComps(); });
  p.querySelectorAll("[data-emb]").forEach((b) => b.onclick = () => { const t = b.dataset.emb; st.lv = "custom"; st.embPick = st.embPick === t && b.closest(".embcols") ? "" : t; st.pick = -1; redraw(); });
  p.querySelectorAll("[data-clv]").forEach((b) => b.onclick = () => { st.customLv = +b.dataset.clv; st.pick = -1; redraw(); });
  for (const cb of p.querySelectorAll(".codebtn")) cb.onclick = async () => { try { await navigator.clipboard.writeText(cb.dataset.code); toast("팀 코드를 복사했습니다"); } catch (e) { prompt("팀 코드", cb.dataset.code); } };
}

// ---------- 유닛 ----------
function renderUnits(el) {
  el.innerHTML = `<div class="filters"><div class="grow"><input type="search" placeholder="챔피언 이름 검색 (초성 OK)" aria-label="유닛 검색"></div>${chips([[0, "전체"], [1, "1코"], [2, "2코"], [3, "3코"], [4, "4코"], [5, "5코"], [7, "7코"]], st.unitCost, "unitCost")}</div><div id="ulist"></div>`;
  bindChips(el); bindSearch(el, "unitQ", drawUnits); drawUnits();
}
function drawUnits() {
  const box = $("#ulist"); if (!box) return;
  const us = Object.keys(D.units).filter((u) => D.unitInfo[u] && (!st.unitCost || uCost(u) === st.unitCost) && match(uName(u), st.unitQ));
  const costs = [...new Set(us.map(uCost))].sort((a, b) => a - b);
  box.innerHTML = costs.map((c) => { const g = us.filter((u) => uCost(u) === c).sort((a, b) => D.unitInfo[a].avg - D.unitInfo[b].avg); return `<div class="group"><span class="tag cost${c}" style="border:2px solid">${c}코스트</span><span class="cnt">${g.length}명 · 평균 등수 좋은 순</span></div><div class="grid">${g.map((u) => { const i = D.unitInfo[u]; return `<div class="card click" data-u="${u}">${img("u", u, "pic cost" + c, uName(u))}<div class="tx"><b>${esc(uName(u))}</b><p><span class="${avgCls(i.avg)}" style="font-weight:700">${f2(i.avg)}</span> · 픽 ${pct(i.pick, 0)}</p><div style="margin-top:3px">${(i.items || []).slice(0, 4).map((x) => img("i", x, "ic s", iName(x))).join("")}</div></div></div>`; }).join("")}</div>`; }).join("") || `<div class="empty">검색 결과가 없습니다.</div>`;
  box.querySelectorAll("[data-u]").forEach((x) => x.onclick = () => go("units", x.dataset.u));
}
function unitDetail(u) {
  const i = D.unitInfo[u] || {}, du = D.units[u] || {};
  const comps = D.comps.filter((c) => c.units.includes(u)).sort((a, b) => a.avg - b.avg).slice(0, 10);
  return `<div class="dhead">${img("u", u, "pic cost" + du.c, uName(u)).replace('class="pic', 'style="width:64px;height:64px;border-radius:12px;border:3px solid" class="pic')}<div><h2>${esc(uName(u))}</h2><div class="tags"><span class="tag">${du.c}코스트</span>${(du.t || []).map((t) => `<span class="tag">${img("t", t, "ic s", tName(t))} ${esc(tName(t))}</span>`).join("")}</div></div></div>
    <div class="kpis"><div class="kpi"><b class="${avgCls(i.avg)}">${f2(i.avg)}</b><span>평균 등수</span></div><div class="kpi"><b>${pct(i.pick, 0)}</b><span>게임당 사용</span></div><div class="kpi"><b>${num(i.n)}</b><span>사용된 수</span></div></div>
    <div class="sec"><h3>자주 드는 아이템 <small>많이 쓰는 순</small></h3>${(i.items || []).map((x) => `<span class="inline" style="margin:3px 12px 3px 0">${img("i", x, "ic", iName(x))}${esc(iName(x))}</span>`).join("")}</div>
    <div class="sec"><h3>삼신기 <small>많이 쓰는 아이템 3개 조합 · 평균 등수 · 덱 수</small></h3><table class="t"><tbody>${(i.builds || []).slice(0, 10).map((b) => `<tr><td>${b.i.map((x) => img("i", x, "ic", iName(x))).join(" ")} <span class="muted2" style="font-size:.82rem">${b.i.map(iName).join(", ")}</span></td><td class="n ${avgCls(b.avg)}"><b>${f2(b.avg)}</b></td><td class="n muted2">${num(b.n)}</td></tr>`).join("")}</tbody></table></div>
    <div class="sec"><h3>이 챔피언이 들어가는 조합</h3><table class="t"><tbody>${comps.map((c) => `<tr class="click" data-go="${c.id}"><td><span class="badge t-${c.tier}" style="display:inline-grid;width:26px;height:26px;font-size:.8rem">${c.tier}</span> <b>${esc(c.name)}</b></td><td class="n ${avgCls(c.avg)}"><b>${f2(c.avg)}</b></td><td class="n muted2">${pct(c.pick, 2)}</td></tr>`).join("") || `<tr><td class="muted2">없음</td></tr>`}</tbody></table></div>`;
}

// ---------- 아이템 ----------
function renderItems(el) {
  el.innerHTML = `<div class="filters"><div class="grow"><input type="search" placeholder="아이템 이름 검색 (초성 OK)" aria-label="아이템 검색"></div>${chips(CAT_KO, st.itemCat, "itemCat")}</div><p class="hint">티어는 평균 등수 기준입니다. 아이템을 누르면 많이 쓰는 챔피언과 조합을 봅니다.</p><div id="ilist"></div>`;
  bindChips(el); bindSearch(el, "itemQ", drawItems); drawItems();
}
function drawItems() {
  const box = $("#ilist"); if (!box) return;
  const list = (D.itemTier || []).filter((x) => (st.itemCat === "all" || x.c === st.itemCat) && match(iName(x.i), st.itemQ));
  box.innerHTML = list.length ? `<div class="sec" style="padding:4px 8px;overflow-x:auto"><table class="t"><thead><tr><th>티어</th><th>아이템</th><th class="n">평균 등수</th><th class="n">순방</th><th class="n">1등</th><th class="n">게임당</th><th>많이 쓰는 챔피언</th></tr></thead><tbody>${list.map((x) => `<tr class="click" data-i="${x.i}"><td><span class="tl t-${x.t}">${x.t}</span></td><td><span class="inline">${img("i", x.i, "ic", iName(x.i))}<b>${esc(iName(x.i))}</b></span></td><td class="n ${avgCls(x.avg)}"><b>${f2(x.avg)}</b></td><td class="n">${pct(x.top4, 0)}</td><td class="n">${pct(x.win)}</td><td class="n muted2">${x.f < 0.01 ? (x.f * 100).toFixed(2) : (x.f * 100).toFixed(1)}%</td><td>${(x.u || []).slice(0, 5).map((u) => img("u", u, "ic s cost" + uCost(u), uName(u))).join(" ")}</td></tr>`).join("")}</tbody></table></div>` : `<div class="empty">검색 결과가 없습니다.</div>`;
  box.querySelectorAll("[data-i]").forEach((x) => x.onclick = () => go("items", x.dataset.i));
}
function itemDetail(i) {
  const t = (D.itemTier || []).find((x) => x.i === i) || {}, it = D.items[i] || {};
  const comps = D.comps.filter((c) => Object.values(c.builds || {}).some((b) => b.some((x) => x.i.includes(i)))).sort((a, b) => a.avg - b.avg).slice(0, 10);
  const users = Object.keys(D.unitInfo).filter((u) => (D.unitInfo[u].items || []).includes(i)).sort((a, b) => D.unitInfo[a].items.indexOf(i) - D.unitInfo[b].items.indexOf(i)).slice(0, 12);
  return `<div class="dhead">${img("i", i, "ic l", iName(i))}<div><h2>${esc(iName(i))}</h2><div class="tags">${t.t ? `<span class="tl t-${t.t}">${t.t}</span>` : ""}${(it.cp || []).length ? `<span class="tag">재료: ${it.cp.map((x) => img("i", x, "ic s", iName(x)) + " " + esc(iName(x))).join(" + ")}</span>` : ""}</div></div></div>
    ${t.avg ? `<div class="kpis"><div class="kpi"><b class="${avgCls(t.avg)}">${f2(t.avg)}</b><span>평균 등수</span></div><div class="kpi"><b>${pct(t.top4)}</b><span>순방</span></div><div class="kpi"><b>${pct(t.win)}</b><span>1등</span></div><div class="kpi"><b>${num(t.n)}</b><span>사용된 수</span></div></div>` : ""}
    <div class="sec"><h3>이 아이템을 잘 쓰는 챔피언</h3><div class="units">${users.map((u) => unitHtml(u, { name: true })).join("") || '<span class="muted2">자료 없음</span>'}</div></div>
    <div class="sec"><h3>이 아이템이 추천 빌드에 있는 조합</h3><table class="t"><tbody>${comps.map((c) => `<tr class="click" data-go="${c.id}"><td><span class="badge t-${c.tier}" style="display:inline-grid;width:26px;height:26px;font-size:.8rem">${c.tier}</span> <b>${esc(c.name)}</b></td><td class="n ${avgCls(c.avg)}"><b>${f2(c.avg)}</b></td></tr>`).join("") || `<tr><td class="muted2">없음</td></tr>`}</tbody></table></div>`;
}

// ---------- 증강 (티어만, 승률은 보여 주지 않음) ----------
function renderAugs(el) {
  el.innerHTML = `<div class="filters"><div class="grow"><input type="search" placeholder="증강 이름 검색 (초성 OK)" aria-label="증강 검색"></div>${chips([["all", "전체"], ["silver", "실버"], ["gold", "골드"], ["prismatic", "프리즘"]], st.augR, "augR")}<span class="sep"></span>${chips([["all", "모든 종류"], ...Object.entries(GRP_KO)], st.augG, "augG")}</div><div id="alist"></div>`;
  bindChips(el); bindSearch(el, "augQ", drawAugs); drawAugs();
}
function drawAugs() {
  const box = $("#alist"); if (!box) return;
  const list = (D.augTier || []).filter((x) => (st.augR === "all" || x.r === st.augR) && (st.augG === "all" || (x.g || []).includes(st.augG)) && match(aName(x.a), st.augQ));
  box.innerHTML = ["S", "A", "B", "C", "D"].map((t) => { const g = list.filter((x) => x.t === t); return g.length ? `<div class="tierrow"><span class="tl t-${t}">${t}</span><div class="augs">${g.map((x) => `<div class="aug" title="${esc(D.augs[x.a]?.d || "")}">${augIcon(x.a)}<div><b>${esc(aName(x.a))}</b><span>${RAR_KO[x.r] || ""}${(x.rd || []).length ? " · " + x.rd.join(", ") : ""}</span></div></div>`).join("")}</div></div>` : ""; }).join("") || `<div class="empty">검색 결과가 없습니다.</div>`;
}

// ---------- 콜라보 ----------
let coPick = [];
function renderCollab(el) {
  el.innerHTML = `<p class="hint">내 게임에 나온 콜라보 챔피언을 고르면, 그 챔피언이 모두 들어간 묶음만 남습니다. 묶음을 누르면 몇 명 모아야 하는지와 함께 쓰는 챔피언을 봅니다.</p><div class="copick" id="copick"></div><p class="cnt" id="cocnt"></p><div class="list" id="colist"></div>`;
  drawCollab();
}
function drawCollab() {
  const all = D.collab || [];
  let champs = [...new Set(all.flatMap((x) => x.u))].sort((x, y) => uCost(x) - uCost(y) || uName(x).localeCompare(uName(y), "ko"));
  coPick = coPick.filter((u) => champs.includes(u));
  const rows = all.map((x, n) => ({ x, n })).filter(({ x }) => coPick.every((u) => x.u.includes(u)));
  if (coPick.length) { const ok = new Set(rows.flatMap(({ x }) => x.u)); champs = [...coPick, ...champs.filter((u) => !coPick.includes(u) && ok.has(u))]; }
  $("#copick").innerHTML = `<div class="cohead"><b>${coPick.length ? "고른 챔피언 " + coPick.length + "명" : "내 게임의 콜라보 챔피언 고르기"}</b>${coPick.length ? '<button class="ghostbtn" id="coclr">선택 해제</button>' : ""}<button class="ghostbtn" id="coall">${st.coAll ? "접기 ▴" : "전체 보기 ▾"}</button></div><div class="cogrid${st.coAll ? "" : " strip"}">${champs.map((u) => `<button class="cocell${coPick.includes(u) ? " on" : ""}" data-cu="${u}" title="${esc(uName(u))}">${img("u", u, "ic cost" + uCost(u), "")}<span>${esc(uName(u))}</span></button>`).join("")}</div>`;
  $("#cocnt").textContent = coPick.length ? `고른 챔피언이 모두 들어간 묶음 ${rows.length}개` : `콜라보 묶음 ${rows.length}개`;
  $("#colist").innerHTML = rows.map(({ x, n }) => `<div class="row" data-n="${n}" style="grid-template-columns:40px 1fr 150px"><div class="badge t-${x.tier}">${x.tier}</div><div class="units">${x.u.map((u) => unitHtml(u, { name: true, collab: true, pick: coPick.includes(u) })).join("")}</div><div class="stats"><div class="avg ${avgCls(x.avg)}">${f2(x.avg)}</div><div class="sub">픽 ${pct(x.f, 1)} · ${num(x.n)}덱</div></div></div>`).join("") || `<div class="empty">고른 챔피언이 모두 들어간 묶음이 없습니다.</div>`;
  $("#copick").querySelectorAll("[data-cu]").forEach((b) => b.onclick = () => { const u = b.dataset.cu; coPick = coPick.includes(u) ? coPick.filter((x) => x !== u) : [...coPick, u]; drawCollab(); });
  const clr = $("#coclr"); if (clr) clr.onclick = () => { coPick = []; drawCollab(); };
  $("#coall").onclick = () => { st.coAll = !st.coAll; save(); drawCollab(); };
  $("#colist").querySelectorAll("[data-n]").forEach((r) => r.onclick = () => go("collab", r.dataset.n));
}
function collabDetail(n) {
  const x = (D.collab || [])[+n]; if (!x) return "";
  return `<div class="dhead"><div class="badge t-${x.tier}">${x.tier}</div><div><h2>콜라보 ${x.u.map(uName).join(" · ")}</h2></div></div>
    <div class="kpis"><div class="kpi"><b class="${avgCls(x.avg)}">${f2(x.avg)}</b><span>평균 등수</span></div><div class="kpi"><b>${pct(x.f)}</b><span>픽률</span></div><div class="kpi"><b>${num(x.n)}</b><span>분석한 덱</span></div></div>
    <div class="sec"><h3>콜라보 유닛 <small>이 묶음의 유닛이 콜라보 특성을 얻음 (분홍 테두리)</small></h3><div class="units">${x.u.map((u) => unitHtml(u, { name: true, collab: true })).join("")}</div></div>
    <div class="sec"><h3>몇 명 모아야 할까 <small>모인 수별 성적</small></h3><table class="t"><thead><tr><th>모인 수</th><th class="n">평균</th><th class="n">순방</th><th class="n">1등</th><th class="n">비율</th></tr></thead><tbody>${(x.bp || []).map((b) => `<tr><td>${b.m}명</td><td class="n ${avgCls(b.avg)}"><b>${f2(b.avg)}</b></td><td class="n">${pct(b.top4, 0)}</td><td class="n">${pct(b.win)}</td><td class="n muted2">${pct(b.f)}</td></tr>`).join("")}</tbody></table></div>
    ${(x.lv || []).length ? `<div class="sec"><h3>레벨별 대표 구성 <small>숫자 = 그 레벨에서 쓰는 비율</small></h3><div class="clvs">${x.lv.map((l, k) => `<button data-colv="${k}" class="${k === (st.coLv < x.lv.length ? st.coLv : 0) ? "on" : ""}">레벨 ${l.l}</button>`).join("")}</div>${(() => { const l = x.lv[st.coLv < x.lv.length ? st.coLv : 0]; return `<p class="muted2" style="margin:4px 0 8px">${num(l.n)}덱 · 평균 <b class="${avgCls(l.avg)}">${f2(l.avg)}</b>등</p><div class="units">${l.b.map((b) => `<div class="ub">${unitHtml(b.u, { name: true, collab: x.u.includes(b.u) })}<em>${pct(b.f, 0)}</em></div>`).join("")}</div>`; })()}</div>` : ""}
    <div class="sec"><h3>함께 많이 쓰는 유닛 <small>사용률 · 평균 등수</small></h3><table class="t"><tbody>${(x.play || []).map((p) => `<tr><td><span class="inline">${img("u", p.u, "ic cost" + uCost(p.u), uName(p.u))}${esc(uName(p.u))}${p.c ? ' <span class="tag ac">콜라보</span>' : ""}</span></td><td class="n">${pct(p.f, 0)}</td><td class="n ${avgCls(p.avg)}">${f2(p.avg)}</td></tr>`).join("")}</tbody></table></div>`;
}

// ---------- 보상표 (특성·기물별 무작위 보상) ----------
const pctL = (p) => { const x = p * 100; return Math.abs(x - Math.round(x)) < 0.05 ? Math.round(x) + "%" : Math.abs(x - 33.3) < 0.1 ? "33.3%" : x.toFixed(1) + "%"; };
function rewardChip(o) {
  const n = o.n > 1 ? ` <b>×${o.n}</b>` : "";
  if (o.g != null) return `<span class="rw gold">● ${o.g} 골드</span>`;
  if (o.i) return `<span class="rw">${img("i", o.i, "ic s", iName(o.i))}${esc(iName(o.i))}${n}</span>`;
  if (o.u) return `<span class="rw">${img("u", o.u, "ic s cost" + uCost(o.u), uName(o.u))}${esc(uName(o.u))}${n}</span>`;
  return `<span class="rw txt">${esc(o.t)}${n}${(o.of || []).length ? ` <span class="of">${o.of.map((u) => img("u", u, "ic s cost" + uCost(u), uName(u))).join("")} 중</span>` : ""}</span>`;
}
function renderRewards(el) {
  const tables = D.rewards?.tables || [];
  if (!tables.length) { el.innerHTML = `<div class="empty">보상표 자료는 다음 데이터 갱신(자정) 뒤에 나옵니다.</div>`; return; }
  const cur = tables.find((t) => t.id === st.rw) || tables[0];
  const tIcon = (t) => t.icon?.t ? img("t", t.icon.t, "ic s", t.name) : t.icon?.u ? img("u", t.icon.u, "ic s", t.name) : "";
  el.innerHTML = `<div class="filters">${tables.map((t) => `<button class="chip${t.id === cur.id ? " on" : ""}" data-k="rw" data-v="${esc(t.id)}"><span class="inline">${tIcon(t)}${esc(t.name)}</span></button>`).join("")}</div>
    <div class="sec"><h3>${tIcon(cur)} ${esc(cur.name)}</h3>${(cur.desc || []).map((d) => `<p class="muted2" style="margin:2px 0">${esc(d)}</p>`).join("")}</div>
    ${cur.groups.map((g) => `<div class="group">${esc(g.title)}</div>${g.tiers.map((t) => `<div class="rtier"><div class="rlab"><b>${esc(t.label)}</b>${t.sub ? `<span>${esc(t.sub)}</span>` : ""}${(t.cu || []).length ? `<div class="cu">${t.cu.map((u) => img("u", u, "ic s cost" + uCost(u), uName(u))).join("")}</div>` : ""}</div><div class="rrows">${t.rows.map((r) => `<div class="rrow">${r.p != null ? `<span class="rp">${pctL(r.p)}</span>` : r.label ? `<span class="rp lab">${esc(r.label)}</span>` : ""}<div class="rchips">${r.r.map(rewardChip).join("")}</div></div>${r.note ? `<div class="rnote">※ ${esc(r.note)}</div>` : ""}`).join("")}</div></div>`).join("")}`).join("")}
    <p class="hint" style="margin-top:14px">보상표 기준일 ${esc(D.rewards.updated || "")}. 패치로 보상이 바뀌면 고쳐 올립니다.</p>`;
  bindChips(el);
}

// ---------- 상세 시트 ----------
let sheetFor = "";
function openDetail(v, id) {
  let html = "";
  if (v === "units") html = D.units[id] ? unitDetail(id) : "";
  else if (v === "items") html = D.items[id] ? itemDetail(id) : "";
  else if (v === "collab") html = collabDetail(id);
  if (!html) { closeSheet(true); return; }
  const fresh = sheetFor !== v + "/" + id;
  sheetFor = v + "/" + id;
  $("#sheetBody").innerHTML = html;
  $("#sheet").hidden = false;
  document.body.style.overflow = "hidden";
  if (fresh) $(".sheetbox").scrollTop = 0;
  $("#sheetBody").querySelectorAll("[data-go]").forEach((r) => r.onclick = () => go("comps", r.dataset.go));
  $("#sheetBody").querySelectorAll("[data-colv]").forEach((b) => b.onclick = () => { st.coLv = +b.dataset.colv; save(); openDetail(v, id); });
}
function closeSheet(silent) {
  $("#sheet").hidden = true; document.body.style.overflow = ""; sheetFor = "";
  if (!silent) { const v = location.hash.slice(1).split("/")[0] || "comps"; history.pushState(null, "", "#" + v); route(); }
}
$("#sheetClose").onclick = () => closeSheet();
$("#sheet").onclick = (e) => { if (e.target.id === "sheet") closeSheet(); };
document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !$("#sheet").hidden) closeSheet(); });
$("#theme").onclick = () => { const l = document.documentElement.classList.toggle("light"); try { localStorage.setItem("fw.theme", l ? "light" : "dark"); } catch (e) {} };

// 마우스를 올리면 이름·설명 (data-tip)
const tip = document.createElement("div"); tip.className = "tip"; tip.hidden = true; document.body.appendChild(tip);
document.addEventListener("mouseover", (e) => { const t = e.target.closest && e.target.closest("[data-tip]"); if (!t || !t.dataset.tip) { tip.hidden = true; return; } tip.textContent = t.dataset.tip; tip.hidden = false; const r = t.getBoundingClientRect(); const w = tip.offsetWidth; tip.style.left = Math.max(6, Math.min(innerWidth - w - 6, r.left + r.width / 2 - w / 2)) + "px"; tip.style.top = (r.top - tip.offsetHeight - 6 < 0 ? r.bottom + 6 : r.top - tip.offsetHeight - 6) + "px"; });
document.addEventListener("scroll", () => (tip.hidden = true), true);

load();
