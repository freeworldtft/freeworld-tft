// 소개 페이지: 앱 화면 시연(화면 전환·카메라 확대·강조 상자·자막), 기능 칸이 나타나는 효과, 숫자는 실제 데이터로
(function () {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  // 좌표는 화면 캡처 안의 비율(0~1).
  // cam [배율, x, y]: 그 점을 중심으로 확대 · ring [x, y, 너비, 높이]: 강조 상자 · cap: 아래 자막
  const FULL = [1, .5, .5];
  const DEMOS = {
    // 첫 화면: 버블을 누르면 패널이 튀어나오고, 맨 위 조합을 짚어 줌
    hero: { base: "h0", seq: [
      ["wait", 600], ["ring", .035, .06, .055, .125], ["cap", "게임 위의 강아지 버블을 누르면"], ["wait", 900], ["tap", .061, .123], ["ring"],
      ["pop", "h1", .061, .123], ["cap", "메타 조합이 바로 열립니다"], ["wait", 900],
      ["cam", 1.25, .45, .42], ["ring", .105, .34, .69, .158], ["cap", "지금 1등 조합 · 평균 등수 · 순방 확률"], ["wait", 1900],
      ["ring"], ["cam", ...FULL], ["cap"], ["wait", 500], ["tap", .769, .094], ["img", "h0"], ["wait", 300],
    ] },
    // 01: 평균 등수 칸을 짚고, 조합표를 빠르게 넘김
    comps: { base: "list", strip: { src: "strip", box: [.013125, .36043, .9775, .61818], steps: 5 },
      intro: [["ring", .875, .355, .115, .6], ["cap", "평균 등수가 좋은 순서대로"]] },
    // 02: 조합을 누르고 → 배치 → 레벨업·리롤 → 공동 선택 → 레벨별 구성
    detail: { base: "list", seq: [
      ["wait", 500], ["ring", .01, .355, .975, .155], ["cap", "조합을 누르면"], ["wait", 500], ["tap", .366, .444], ["ring"], ["img", "d1"],
      ["cam", 1.7, .87, .44], ["ring", .585, .27, .35, .38], ["cap", "① 추천 배치"], ["wait", 1300],
      ["cam", 1.5, .95, .74], ["ring", .538, .652, .435, .178], ["cap", "② 몇 라운드에 레벨업 · 레벨별 리롤 횟수"], ["wait", 1700],
      ["cam", 1.5, .97, .99], ["ring", .538, .835, .435, .148], ["cap", "③ 공동 선택에서 먼저 집을 아이템"], ["wait", 1400],
      ["cam", 1.45, 0, .5], ["ring", .01, .255, .58, .085], ["cap", "④ 레벨을 바꾸면"], ["wait", 400], ["tap", .151, .288], ["img", "d2"], ["ring"], ["wait", 300],
      ["tap", .24, .85], ["img", "d3"], ["cam", 1.6, .85, .44], ["ring", .585, .27, .35, .38], ["cap", "배치가 그 구성으로 바로 바뀝니다"], ["wait", 1500],
      ["ring"], ["cam", ...FULL], ["cap"], ["wait", 300], ["tap", .043, .074], ["img", "list"], ["wait", 300],
    ] },
    // 03: 베인을 누르고 → 삼신기 1위 → 자주 드는 아이템·베인을 쓰는 덱
    unit: { base: "u0", seq: [
      ["wait", 400], ["ring", .335, .605, .058, .105], ["cap", "베인을 누르면"], ["wait", 800], ["tap", .364, .658], ["ring"], ["img", "u1"],
      ["cam", ...FULL], ["ring", .028, .395, .944, .158], ["cap", "삼신기 1위 · 평균 4.20등 · 3만 판"], ["wait", 1900],
      ["ring"], ["slide", "u2"], ["cam", 1.3, .02, .4], ["ring", .028, .265, .52, .25], ["cap", "자주 드는 아이템 순위"], ["wait", 1300],
      ["cam", ...FULL], ["ring", .028, .53, .944, .4], ["cap", "베인을 쓰는 덱으로 바로 이동"], ["wait", 1400],
      ["ring"], ["cam", ...FULL], ["cap"], ["wait", 300], ["tap", .043, .072], ["img", "u0"], ["wait", 300],
    ] },
    // 04: 콜라보 챔피언 고르기 → 묶음이 줄어듦 → 그 콜라보로 완성하는 최종 조합
    collab: { base: "c0", seq: [
      ["wait", 400], ["ring", .012, .09, .976, .255], ["cap", "① 이번 판에 나온 콜라보 챔피언을 고르면"], ["wait", 900],
      ["tap", .218, .277], ["img", "c1"], ["wait", 500], ["tap", .476, .277], ["img", "c2"], ["ring", .005, .38, .99, .3], ["cap", "고른 챔피언이 모두 들어간 묶음만 남고"], ["wait", 1200],
      ["tap", .49, .52], ["ring"], ["img", "c3"], ["wait", 400], ["slide", "c4"],
      ["cam", ...FULL], ["ring", .015, .32, .97, .46], ["cap", "② 그 콜라보로 완성하는 최종 조합을 레벨별로"], ["wait", 1700],
      ["tap", .39, .47], ["img", "c5"], ["cam", 1.3, .02, .62], ["ring", .015, .53, .66, .19], ["cap", "레벨 10 완성 조합 · 평균 2.76등"], ["wait", 2000],
      ["ring"], ["cam", ...FULL], ["cap"], ["wait", 300], ["tap", .043, .072], ["img", "c0"], ["wait", 300],
    ] },
    // 05: 보상표 4가지를 빠르게 넘김
    rewards: { base: "r0", seq: [
      ["cap", "보상을 주는 특성 4가지 · 단계별 확률"], ["ring", .005, .13, .37, .1], ["wait", 1200], ["ring"],
      ["tap", .275, .176], ["img", "r1"], ["wait", 1300], ["tap", .426, .176], ["img", "r2"], ["wait", 1300],
      ["tap", .616, .176], ["img", "r3"], ["wait", 1400], ["tap", .109, .176], ["img", "r0"], ["cap"], ["wait", 400],
    ] },
  };

  function build(el) {
    const d = DEMOS[el.dataset.demo]; if (!d) return;
    const stage = document.createElement("div"); stage.className = "stage";
    el.appendChild(stage);
    const layers = {};
    const layer = (name) => {
      if (layers[name]) return layers[name];
      const im = new Image(); im.src = `demo/${name}.webp`; im.alt = ""; im.decoding = "async"; im.className = "layer";
      stage.appendChild(im); return (layers[name] = im);
    };
    let cur = layer(d.base); cur.classList.add("on");
    const ring = document.createElement("i"); ring.className = "ring"; stage.appendChild(ring);
    const dot = document.createElement("i"); dot.className = "tapdot"; stage.appendChild(dot);
    const cap = document.createElement("div"); cap.className = "dcap"; el.appendChild(cap);
    let vis = false, wake = null;
    const visible = () => vis ? Promise.resolve() : new Promise((r) => (wake = r));
    new IntersectionObserver(([e]) => { vis = e.isIntersecting; if (vis && wake) { wake(); wake = null; } }, { threshold: .3 }).observe(el);
    if (d.seq) d.seq.forEach((s) => (s[0] === "img" || s[0] === "pop" || s[0] === "slide") && layer(s[1]));
    let camBusy = false;
    const cam = (s, x, y) => { stage.style.transformOrigin = `${x * 100}% ${y * 100}%`; stage.style.transform = `scale(${s})`; };
    const setRing = (a) => {
      if (!a || a.length < 4) { clearTimeout(ring._t); ring.classList.remove("on"); return; }
      const px = .007, py = .012, x0 = Math.max(.003, a[0] - px), y0 = Math.max(.004, a[1] - py), x1 = Math.min(.997, a[0] + a[2] + px), y1 = Math.min(.996, a[1] + a[3] + py);
      Object.assign(ring.style, { left: x0 * 100 + "%", top: y0 * 100 + "%", width: (x1 - x0) * 100 + "%", height: (y1 - y0) * 100 + "%" });
      ring.classList.remove("on"); void ring.offsetWidth;
      clearTimeout(ring._t); ring._t = setTimeout(() => { ring.classList.add("on"); placeCap(); }, camBusy ? 120 : 0);
    };
    // 자막이 강조 상자를 가리면 자막을 화면 위쪽으로
    const placeCap = () => {
      const er = el.getBoundingClientRect(), rr = ring.getBoundingClientRect(), on = ring.classList.contains("on");
      const capTop = er.bottom - er.height * .07 - 46;
      cap.classList.toggle("top", on && rr.bottom > capTop && rr.top < er.top + er.height * .5 ? false : on && rr.bottom > capTop);
    };
    const setCap = (t) => {
      if (!t) { cap.classList.remove("on"); return; }
      cap.classList.remove("on"); void cap.offsetWidth; cap.textContent = t; cap.classList.add("on"); placeCap();
    };
    const swap = (nx, cls) => {
      if (nx === cur) return;
      nx.classList.remove("popin", "slidein"); if (cls) { void nx.offsetWidth; nx.classList.add(cls); }
      nx.classList.add("on"); cur.classList.remove("on"); cur = nx;
    };
    const run = async (op, a, b, c, e) => {
      if (op === "wait") await sleep(a);
      else if (op === "cam") { ring.classList.remove("on"); camBusy = true; cam(a, b, c); await sleep(620); camBusy = false; }
      else if (op === "ring") setRing(a === undefined ? null : [a, b, c, e]);
      else if (op === "cap") setCap(a);
      else if (op === "tap") {
        dot.style.left = a * 100 + "%"; dot.style.top = b * 100 + "%";
        dot.classList.remove("go"); void dot.offsetWidth; dot.classList.add("go"); await sleep(300);
      } else if (op === "img") { swap(layer(a)); await sleep(200); }
      else if (op === "slide") { swap(layer(a), "slidein"); await sleep(450); }
      else if (op === "pop") { const nx = layer(a); nx.style.transformOrigin = `${b * 100}% ${c * 100}%`; swap(nx, "popin"); await sleep(420); }
    };

    if (d.strip) {
      // 조합표: 이어 붙인 긴 목록을 빠르게 넘김
      const b = d.strip.box, vp = document.createElement("div"); vp.className = "stripvp";
      Object.assign(vp.style, { left: b[0] * 100 + "%", top: b[1] * 100 + "%", width: b[2] * 100 + "%", height: b[3] * 100 + "%" });
      const st = new Image(); st.src = `demo/${d.strip.src}.webp`; st.alt = ""; vp.appendChild(st); stage.insertBefore(vp, ring);
      if (reduce) return;
      (async () => {
        await new Promise((r) => st.complete ? r() : (st.onload = r));
        for (;;) {
          await visible();
          for (const s of d.intro) await run(...s);
          await sleep(1300); setRing(null);
          const max = st.offsetHeight - vp.offsetHeight, n = d.strip.steps;
          setCap(`${document.getElementById("fComps")?.textContent || "60+"}개 메타 조합을 한눈에`);
          for (let i = 1; i <= n; i++) { await visible(); st.style.transform = `translateY(${-max * i / n}px)`; await sleep(950); }
          await sleep(500); setCap(null);
          st.style.transition = "opacity .3s"; st.style.opacity = 0; await sleep(300);
          st.style.transform = "translateY(0)"; await sleep(50); st.style.opacity = 1; await sleep(350); st.style.transition = "";
        }
      })();
      return;
    }
    if (reduce) return;
    (async () => { for (;;) for (const s of d.seq) { await visible(); await run(...s); } })();
  }
  document.querySelectorAll(".demo[data-demo]").forEach(build);

  const io2 = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add("in"); io2.unobserve(e.target); } }), { threshold: .2 });
  document.querySelectorAll(".feat, .mcard").forEach((s) => io2.observe(s));

  // 숫자: 데이터 파일의 조합 수·게임 수, GitHub 다운로드 수 (실패하면 적어 둔 값 그대로)
  const big = (n) => n >= 1e4 ? Math.floor(n / 1e4).toLocaleString("ko-KR") + "만+" : n.toLocaleString("ko-KR") + "+";
  fetch("https://raw.githubusercontent.com/freeworldtft/freeworld-tft/data/version.json", { cache: "no-store" }).then((r) => r.json()).then((v) => {
    if (v.comps) document.getElementById("fComps").textContent = v.comps;
    if (v.games) document.getElementById("fGames").textContent = big(v.games);
  }).catch(() => {});
  fetch("https://api.github.com/repos/freeworldtft/freeworld-tft/releases?per_page=50").then((r) => r.json()).then((rs) => {
    let n = 0; rs.forEach((r) => (r.assets || []).forEach((a) => { if (/\.apk$/i.test(a.name)) n += a.download_count; }));
    if (n > 0) document.getElementById("fDl").textContent = (Math.floor(n / 100) * 100).toLocaleString("ko-KR") + "+";
  }).catch(() => {});
})();
