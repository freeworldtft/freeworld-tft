// 소개 페이지: 앱 화면 시연(화면 전환·확대·누르는 표시), 기능 칸이 나타나는 효과, 숫자는 실제 데이터로
(function () {
  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  // 좌표는 화면 캡처(1600×935) 안의 비율. cam = [배율, x, y] 는 그 점을 중심으로 확대
  const BOARD = [1.75, .77, .44], OPS = [1.75, .77, .86], LEFT = [1.5, .2, .62], FULL = [1, .5, .5];
  const DEMOS = {
    hero: { base: "h0", seq: [
      ["wait", 1300], ["tap", .061, .123], ["img", "h1"], ["wait", 1600], ["cam", 1.4, .42, .55], ["wait", 2800],
      ["cam", ...FULL], ["wait", 1400], ["tap", .769, .094], ["img", "h0"], ["wait", 500],
    ] },
    comps: { base: "list", strip: { src: "strip", box: [.013125, .36043, .9775, .61818], steps: 6 } },
    detail: { base: "list", seq: [
      ["wait", 1400], ["tap", .366, .444], ["img", "d1"], ["wait", 900],
      ["cam", ...BOARD], ["wait", 2200], ["cam", ...OPS], ["wait", 2600],
      ["cam", ...LEFT], ["wait", 700], ["tap", .151, .288], ["img", "d2"], ["wait", 1400],
      ["tap", .24, .85], ["img", "d3"], ["wait", 900], ["cam", ...BOARD], ["wait", 2400],
      ["cam", ...FULL], ["wait", 1200], ["tap", .043, .074], ["img", "list"], ["wait", 600],
    ] },
    unit: { base: "u0", seq: [
      ["wait", 1300], ["tap", .364, .658], ["img", "u1"], ["wait", 700], ["cam", 1.4, .08, .42], ["wait", 3200],
      ["cam", ...FULL], ["wait", 300], ["img", "u2"], ["wait", 700], ["cam", 1.4, .08, .5], ["wait", 3000],
      ["cam", ...FULL], ["wait", 800], ["tap", .043, .072], ["img", "u0"], ["wait", 500],
    ] },
    collab: { base: "c0", seq: [
      ["wait", 1300], ["tap", .218, .277], ["img", "c1"], ["wait", 1800], ["tap", .476, .277], ["img", "c2"], ["wait", 1800],
      ["tap", .49, .52], ["img", "c3"], ["wait", 600], ["cam", 1.45, .08, .55], ["wait", 3000],
      ["cam", ...FULL], ["wait", 800], ["tap", .043, .072], ["img", "c0"], ["wait", 500],
    ] },
    rewards: { base: "r0", seq: [
      ["wait", 2200], ["tap", .275, .176], ["img", "r1"], ["wait", 2400], ["tap", .426, .176], ["img", "r2"], ["wait", 2400],
      ["tap", .616, .176], ["img", "r3"], ["wait", 2600], ["tap", .109, .176], ["img", "r0"], ["wait", 300],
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
    const dot = document.createElement("i"); dot.className = "tapdot"; stage.appendChild(dot);
    let vis = false, wake = null;
    const visible = () => vis ? Promise.resolve() : new Promise((r) => (wake = r));
    new IntersectionObserver(([e]) => { vis = e.isIntersecting; if (vis && wake) { wake(); wake = null; } }, { threshold: .3 }).observe(el);
    if (d.seq) d.seq.forEach((s) => s[0] === "img" && layer(s[1]));
    const cam = (s, x, y) => { stage.style.transformOrigin = `${x * 100}% ${y * 100}%`; stage.style.transform = `scale(${s})`; };

    if (d.strip) {
      // 조합표: 이어 붙인 긴 목록을 넘기듯 내림
      const b = d.strip.box, vp = document.createElement("div"); vp.className = "stripvp";
      Object.assign(vp.style, { left: b[0] * 100 + "%", top: b[1] * 100 + "%", width: b[2] * 100 + "%", height: b[3] * 100 + "%" });
      const st = new Image(); st.src = `demo/${d.strip.src}.webp`; st.alt = ""; vp.appendChild(st); stage.appendChild(vp);
      if (reduce) return;
      (async () => {
        await new Promise((r) => st.complete ? r() : (st.onload = r));
        for (;;) {
          await visible(); await sleep(1500);
          const max = st.offsetHeight - vp.offsetHeight, n = d.strip.steps;
          for (let i = 1; i <= n; i++) {
            await visible();
            st.style.transform = `translateY(${-max * i / n}px)`;
            await sleep(1700);
          }
          await sleep(900);
          st.style.transition = "opacity .4s"; st.style.opacity = 0; await sleep(400);
          st.style.transform = "translateY(0)"; await sleep(50); st.style.opacity = 1; await sleep(450); st.style.transition = "";
        }
      })();
      return;
    }
    if (reduce) return;
    (async () => {
      for (;;) {
        for (const [op, a, b2, c] of d.seq) {
          await visible();
          if (op === "wait") await sleep(a);
          else if (op === "cam") { cam(a, b2, c); await sleep(900); }
          else if (op === "tap") {
            dot.style.left = a * 100 + "%"; dot.style.top = b2 * 100 + "%";
            dot.classList.remove("go"); void dot.offsetWidth; dot.classList.add("go"); await sleep(420);
          } else if (op === "img") {
            const nx = layer(a); if (nx !== cur) { nx.classList.add("on"); cur.classList.remove("on"); cur = nx; } await sleep(300);
          }
        }
      }
    })();
  }
  document.querySelectorAll(".demo[data-demo]").forEach(build);

  const io2 = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { e.target.classList.add("in"); io2.unobserve(e.target); } }), { threshold: .2 });
  document.querySelectorAll(".feat").forEach((s) => io2.observe(s));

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
