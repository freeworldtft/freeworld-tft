package com.freeworld.tft;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 게임 위에 뜨는 패널. 처음 열 때 만들고, 닫으면 화면에서만 내려 두었다가 다시 열 때 그대로 보여 줍니다. */
final class Panel {
    private final OverlayService svc;
    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Root root;
    private WindowManager.LayoutParams lp;
    private boolean focusable = false;
    private Data data;
    private int widthDp = 420;
    private int heightDp = 700;
    /** 세로가 낮은 패널 (가로로 든 휴대폰, 폴더블 바깥 화면): 위쪽 조작부를 줄여 내용이 보이게 */
    private boolean shortH() { return heightDp < 540; }

    Panel(OverlayService s) { svc = s; ctx = s; wm = s.wm; }

    // ================= 창 관리 =================

    /** 바깥 터치와 뒤로 가기를 받는 최상위 뷰 */
    private final class Root extends FrameLayout {
        Root(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                // 입력 중에는 키보드를 누르는 것도 '바깥 터치'로 오므로 무시
                if (focusable) return true;
                if (Prefs.keepOpen) return true; // 패널 유지: 게임 조작은 그대로 게임으로 가고 패널은 열어 둠
                svc.lastOutsideClose = System.currentTimeMillis();
                svc.closePanel();
                return true;
            }
            return super.dispatchTouchEvent(e);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                back();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
    }

    void open() {
        root = new Root(ctx);
        lp = new WindowManager.LayoutParams(100, 100, OverlayService.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        computeLayout();
        wm.addView(root, lp);
        if (Data.loaded()) { data = Data.get(ctx); render(); }
        else {
            setContent(Ui.text(ctx, "  데이터 불러오는 중...", 13, Ui.TX2, false));
            new Thread(() -> {
                Data d = Data.get(ctx.getApplicationContext());
                main.post(() -> { if (root != null) { data = d; render(); } });
            }).start();
        }
    }

    void close() {
        hideKeyboard();
        try { if (root != null && root.isAttachedToWindow()) wm.removeView(root); } catch (Exception ignored) {}
        root = null;
    }

    private float drawnDensity;

    /** 닫기: 만든 화면은 그대로 두고 창에서만 뗌 */
    void hide() {
        hideKeyboard(); closePop();
        try { if (root != null && root.isAttachedToWindow()) wm.removeView(root); } catch (Exception ignored) {}
    }

    /** 다시 열기: 버블 위치·화면 방향에 맞춰 붙이고, 바뀐 게 있을 때만 다시 그림 */
    void show() {
        if (root == null) { open(); return; }
        int old = widthDp; boolean oldShort = shortH();
        computeLayout();
        try { wm.addView(root, lp); } catch (Exception e) { root = null; open(); return; }
        Data cur = Data.peek();
        if (cur == null) { // 메모리 부족으로 내려졌거나 새 데이터를 받음: 다시 읽음
            setContent(Ui.text(ctx, "  데이터 불러오는 중...", 13, Ui.TX2, false));
            new Thread(() -> {
                Data d = Data.get(ctx.getApplicationContext());
                main.post(() -> { if (root != null) { data = d; dict = null; render(); } });
            }).start();
        } else if (cur != data) { data = cur; dict = null; render(); }
        else if (Math.abs(old - widthDp) > 20 || oldShort != shortH() || drawnDensity != Ui.density) render();
    }

    /** 패널이 열린 동안 새 데이터를 받았으면 바로 다시 그림 */
    void reloadData() {
        if (root == null) return;
        new Thread(() -> {
            Data d = Data.get(ctx.getApplicationContext());
            main.post(() -> { if (root != null) { data = d; dict = null; render(); } });
        }).start();
    }

    /** 화면 밀도가 바뀜 (폴더블 접기/펴기): 크기를 다시 계산하고 새로 그림 */
    void densityChanged() {
        if (root == null) return;
        computeLayout();
        try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
        if (data != null) render();
    }

    void relayout() {
        if (root == null) return;
        int old = widthDp; boolean oldShort = shortH();
        computeLayout();
        wm.updateViewLayout(root, lp);
        if ((Math.abs(old - widthDp) > 20 || oldShort != shortH()) && data != null) render();
    }

    private void computeLayout() {
        Point sc = svc.screen();
        int m = Ui.rawDp(6);
        boolean land = sc.x > sc.y;
        int[] bars = svc.verticalBars();
        int w, h;
        if (land) {
            float frac = Prefs.panelSize == 0 ? 0.45f : Prefs.panelSize == 2 ? 0.66f : 0.55f;
            w = Math.max(Ui.rawDp(360), (int) (sc.x * frac));
            w = Math.min(w, sc.x - 2 * m);
            h = sc.y - bars[0] - bars[1] - 2 * m;
            lp.y = m; // 창 좌표는 상태바 아래에서 시작
            // 버블이 어디에 있든, 버블을 가리지 않는 쪽에 펼침. 양쪽 다 좁으면 넓은 쪽에 맞춰 겹침
            int right = sc.x - svc.bubbleRightEdge() - 2 * m, left = svc.bubbleLeftEdge() - 2 * m;
            boolean preferRight = svc.bubbleOnLeft();
            if (preferRight ? w <= right : w > left && right > left) lp.x = svc.bubbleRightEdge() + m;
            else if (w <= left) lp.x = svc.bubbleLeftEdge() - w - m;
            else lp.x = right >= left ? svc.bubbleRightEdge() + m : svc.bubbleLeftEdge() - w - m;
            lp.x = Math.max(m, Math.min(sc.x - w - m, lp.x));
        } else {
            w = sc.x - 2 * m;
            float frac = Prefs.panelSize == 0 ? 0.55f : Prefs.panelSize == 2 ? 0.85f : 0.7f;
            h = Math.min((int) (sc.y * frac), sc.y - bars[0] - bars[1] - Ui.rawDp(48));
            lp.x = m;
            // 버블 위/아래 중 넓은 쪽에 펼침. 너무 좁으면 그 공간에 맞게 줄이고, 그래도 좁으면 겹침
            // 창 좌표(버블 포함)는 상태바 아래에서 시작
            int top = m, bottom = sc.y - bars[0] - bars[1] - m;
            int bt = svc.bubbleTop();
            int above = bt - m - top, below = bottom - (bt + svc.bubblePx() + m);
            boolean useBelow = below >= above;
            int room = Math.max(above, below);
            if (room < h && room >= (int) (sc.y * 0.42f)) h = room;
            if (room >= h) lp.y = useBelow ? bt + svc.bubblePx() + m : bt - m - h;
            else lp.y = useBelow ? bottom - h : top;
            lp.y = Math.max(top, Math.min(bottom - h, lp.y));
        }
        lp.width = w; lp.height = h;
        widthDp = (int) (w / (Ui.density * Ui.scale));
        heightDp = (int) (h / (Ui.density * Ui.scale));
    }

    private void setFocusable(boolean f) {
        if (root == null || focusable == f) return;
        focusable = f;
        if (f) lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        else lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        wm.updateViewLayout(root, lp);
    }

    private void hideKeyboard() {
        if (root == null) return;
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
        setFocusable(false);
    }

    // ---- 패널 안에 뜨는 작은 창 (아이템 조합법) ----

    private View pop;

    private void closePop() { if (pop != null && root != null) root.removeView(pop); pop = null; }

    private void showPop(View content) {
        closePop();
        FrameLayout scrim = new FrameLayout(ctx);
        scrim.setBackgroundColor(0xB0000000);
        scrim.setOnClickListener(x -> closePop());
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setBackground(Ui.roundStroke(Ui.CARD, Ui.LN, 12));
        sv.setClickable(true); // 창 안쪽을 눌러도 닫히지 않게
        sv.addView(content);
        int w = Math.min(Ui.dp(380), root.getWidth() > 0 ? root.getWidth() - Ui.dp(24) : Ui.dp(320));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, -2, Gravity.CENTER);
        p.topMargin = p.bottomMargin = Ui.dp(12);
        scrim.addView(sv, p);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        pop = scrim;
    }

    private View iconOf(String item, float size, boolean label) {
        Widgets.IconRow r = new Widgets.IconRow(ctx, size, label);
        r.es.add(Widgets.itemEntry(data, item, null));
        r.pick = this::itemPop;
        return r;
    }

    /** 재료 A + 재료 B 줄 */
    private View recipeRow(Data.Item it) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
        r.setBackground(Ui.round(Ui.BG2, 8));
        for (int k = 0; k < 2; k++) {
            if (k == 1) r.addView(Ui.line(ctx, "＋", 15, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 6, 0, 6, 0));
            r.addView(iconOf(it.cp[k], 34, false));
            TextView t = Ui.text(ctx, itemName(it.cp[k]), 12, Ui.TX, true);
            r.addView(t, Ui.margins(Ui.lpw(0, -2, 1), 6, 0, 0, 0));
        }
        return r;
    }

    /** 아이템을 누르면: 조합법, 재료라면 만들 수 있는 아이템 전부, 성적과 많이 드는 챔피언 */
    private void itemPop(String api) {
        Data.Item it = data.items.get(api);
        if (it == null) return;
        LinearLayout b = Ui.col(ctx);
        b.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
        LinearLayout h = Ui.row(ctx);
        h.setGravity(Gravity.CENTER_VERTICAL);
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 40, false);
        ic.es.add(Widgets.itemEntry(data, api, null));
        h.addView(ic);
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(10), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(ctx, it.name, 15, Ui.TX, true));
        Data.ItemTier tier = null;
        for (Data.ItemTier x : data.itemTiers) if (x.item.equals(api)) { tier = x; break; }
        if (tier != null) {
            TextView s = Ui.line(ctx, "평균 " + Ui.f2(tier.avg) + "등 · 순방 " + Ui.pct0(tier.top4) + " · 1등 " + Ui.pct0(tier.win), 11.5f, Ui.TX2, false);
            s.setPadding(0, Ui.dp(3), 0, 0);
            nc.addView(s);
        }
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> closePop()));
        b.addView(h);
        if (it.component) {
            b.addView(popTitle("만들 수 있는 아이템"));
            for (String p : parts()) {
                String made = recipes().get(Widgets.Recipes.key(api, p));
                if (made == null) continue;
                LinearLayout r = Ui.row(ctx);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.addView(iconOf(p, 26, false));
                r.addView(Ui.line(ctx, "→", 13, Ui.TX3, false), Ui.margins(Ui.lp(-2, -2), 7, 0, 7, 0));
                r.addView(iconOf(made, 30, false));
                r.addView(Ui.line(ctx, itemName(made), 13, Ui.TX, true), Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                r.setOnClickListener(x -> itemPop(made));
                b.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4));
            }
        } else if (it.cp.length == 2) {
            b.addView(popTitle("조합법"));
            b.addView(recipeRow(it));
        } else {
            Data.Item base = api.endsWith("Radiant") ? data.items.get(api.substring(0, api.length() - 7)) : null;
            if (base != null && base.cp.length == 2) {
                b.addView(popTitle("찬란 아이템은 직접 만들 수 없습니다 · 기본 아이템 조합법"));
                b.addView(recipeRow(base));
            } else b.addView(popTitle("재료로 만들 수 없는 아이템입니다"));
        }
        if (tier != null && tier.units.length > 0) {
            b.addView(popTitle("많이 드는 챔피언"));
            Widgets.IconRow ur = new Widgets.IconRow(ctx, 34, true);
            ur.oneLine = true;
            for (String u : tier.units) ur.es.add(Widgets.unitEntry(data, u, null, null, null));
            ur.pick = this::openUnit;
            b.addView(ur);
        }
        showPop(b);
    }

    private View popTitle(String s) {
        TextView t = Ui.text(ctx, s, 11.5f, Ui.TX2, true);
        t.setPadding(0, Ui.dp(12), 0, Ui.dp(6));
        return t;
    }

    private Data recipeOf;
    private Map<String, String> recipeMap;
    private String[] partList;

    /** "재료|재료" → 완성 아이템 */
    private Map<String, String> recipes() {
        if (recipeOf == data) return recipeMap;
        recipeOf = data;
        recipeMap = new java.util.HashMap<>();
        for (Data.Item i : data.items.values()) if (i.cp.length == 2) recipeMap.put(Widgets.Recipes.key(i.cp[0], i.cp[1]), i.api);
        List<String> order = Arrays.asList("BFSword", "RecurveBow", "NeedlesslyLargeRod", "TearOfTheGoddess", "ChainVest", "NegatronCloak", "GiantsBelt", "SparringGloves", "Spatula", "FryingPan");
        List<String> ps = new ArrayList<>();
        for (Data.Item i : data.items.values()) if (i.component) ps.add(i.api);
        Collections.sort(ps, (x, y) -> {
            int a = order.indexOf(x.substring(x.lastIndexOf('_') + 1)), c = order.indexOf(y.substring(y.lastIndexOf('_') + 1));
            return (a < 0 ? 99 : a) - (c < 0 ? 99 : c);
        });
        partList = ps.toArray(new String[0]);
        return recipeMap;
    }

    private String[] parts() { recipes(); return partList; }

    /** 챔피언 정보 화면으로. 뒤로 가면 보던 화면으로 돌아옴 */
    private void openUnit(String u) {
        if (!data.units.containsKey(u)) return;
        if (!"unit".equals(Prefs.screen)) Prefs.unitBack = "detail".equals(Prefs.screen) ? "detail" : "list";
        Prefs.unitPick = u; Prefs.screen = "unit"; render();
    }

    private String unlockText(Data.Unit u) { return (u.unlockLv > 0 ? u.unlockLv + "레벨부터 · " : "") + u.unlock; }

    private void setContent(View v) {
        pop = null;
        root.removeAllViews();
        root.setBackground(Ui.roundStroke((Ui.BG & 0x00FFFFFF) | ((Prefs.opacity * 255 / 100) << 24), Ui.LN, 14));
        root.setClipToOutline(true);
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void back() {
        if (focusable) { hideKeyboard(); return; }
        if (pop != null) { closePop(); return; }
        if ("unit".equals(Prefs.screen)) { Prefs.screen = Prefs.unitBack; render(); return; }
        if ("list".equals(Prefs.screen)) { svc.closePanel(); return; }
        Prefs.screen = "list";
        render();
    }

    void render() {
        if (root == null || data == null) return;
        drawnDensity = Ui.density;
        long t0 = android.os.SystemClock.uptimeMillis();
        hideKeyboard();
        data.applyRank(Prefs.rank); // 고른 통계 티어 적용 (같으면 아무것도 안 함)
        if ("detail".equals(Prefs.screen) && Prefs.compId != null && data.byId.containsKey(Prefs.compId)) renderDetail();
        else if ("collab".equals(Prefs.screen) && Prefs.collabIdx >= 0 && Prefs.collabIdx < data.collabs.size()) renderCollab();
        else if ("unit".equals(Prefs.screen) && Prefs.unitPick != null && data.units.containsKey(Prefs.unitPick)) renderUnit();
        else if ("settings".equals(Prefs.screen)) renderSettings();
        else { Prefs.screen = "list"; renderList(); }
        android.util.Log.i("FWPerf", "render " + Prefs.screen + " " + (android.os.SystemClock.uptimeMillis() - t0) + "ms");
    }

    // ================= 공통 =================

    private View circleBtn(String s, View.OnClickListener l) {
        View t = Ui.circle(ctx, s);
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout header() {
        LinearLayout h = Ui.row(ctx);
        h.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(8), Ui.dp(7));
        return h;
    }

    private HorizontalScrollView hscroll(View v) {
        HorizontalScrollView s = new HorizontalScrollView(ctx);
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        s.addView(v);
        return s;
    }

    private Set<String> starSet(Data.Comp c) { return new HashSet<>(Arrays.asList(c.stars)); }

    private String unitName(String api) { Data.Unit u = data.units.get(api); return u == null ? api : u.name; }

    private String itemName(String api) { Data.Item i = data.items.get(api); return i == null ? api : i.name; }

    /** 카드를 만들어 부모에 붙이고 돌려줌 */
    /** 공지·새 버전 띠: 왼쪽 호박색 막대 + 옅은 바탕. 눈에 띄지만 눈부시지 않게 */
    private View noticeBar(String tag, String text, Runnable onTap, Runnable onClose) {
        int amber = Ui.MID;
        LinearLayout nr = Ui.row(ctx);
        nr.setGravity(Gravity.CENTER_VERTICAL);
        nr.setBackground(Ui.round((amber & 0x00FFFFFF) | (Prefs.dark ? 0x24000000 : 0x1C000000), 8));
        View bar = new View(ctx);
        bar.setBackground(Ui.round(amber, 2));
        nr.addView(bar, Ui.margins(Ui.lp(Ui.dp(3), Ui.dp(18)), 8, 0, 8, 0));
        TextView tg = Ui.line(ctx, tag, 11.5f, amber, true);
        nr.addView(tg, Ui.margins(Ui.lp(-2, -2), 0, 0, 7, 0));
        TextView nt = Ui.text(ctx, text, 12, Ui.TX, false);
        nt.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        nr.addView(nt, Ui.lpw(0, -2, 1));
        if (onTap != null) {
            nr.setOnClickListener(x -> onTap.run());
            TextView go = Ui.line(ctx, "›", 16, Ui.TX3, false);
            go.setPadding(Ui.dp(6), 0, Ui.dp(onClose == null ? 10 : 2), 0);
            nr.addView(go);
        }
        if (onClose != null) {
            TextView nx = Ui.line(ctx, "닫기", 11.5f, Ui.TX3, false);
            nx.setPadding(Ui.dp(8), Ui.dp(7), Ui.dp(10), Ui.dp(7));
            nx.setOnClickListener(x -> onClose.run());
            nr.addView(nx);
        }
        return nr;
    }

    private LinearLayout card(LinearLayout parent, String title, String hint) {
        LinearLayout c = Ui.card(ctx);
        if (title != null) c.addView(Ui.title(ctx, title, hint));
        parent.addView(c, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        return c;
    }

    private LinearLayout bodyCol() {
        LinearLayout v = Ui.col(ctx);
        v.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(4));
        return v;
    }

    private TextView note(String s) {
        TextView t = Ui.text(ctx, s, 12, Ui.TX2, false);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    /** 2단 선택 카드 (레벨 탭 등): 큰 글씨 + 작은 설명, 선택되면 파란 테두리 */
    private LinearLayout pickCard(String big, String small, boolean on, View.OnClickListener l) {
        LinearLayout c = Ui.col(ctx);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6));
        c.setMinimumWidth(Ui.dp(58));
        c.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 10) : Ui.roundStroke(Ui.BG2, Ui.BG2, 10));
        TextView a = Ui.line(ctx, big, 13.5f, on ? Ui.AC : Ui.TX, true);
        a.setGravity(Gravity.CENTER);
        c.addView(a);
        if (small != null) {
            TextView b = Ui.line(ctx, small, 10.5f, on ? Ui.AC : Ui.TX3, false);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, Ui.dp(3), 0, 0);
            c.addView(b);
        }
        c.setOnClickListener(l);
        return c;
    }

    /** 활성 특성 칩 줄 */
    private View traitChips(String[] api, int[] lv) {
        LinearLayout tr = Ui.row(ctx);
        List<int[]> tl = new ArrayList<>();
        for (int i = 0; i < api.length; i++) {
            Data.Trait t = data.traits.get(api[i]);
            int l = lv[i];
            if (t == null || l < 1 || l > t.bp.length || t.bp[l - 1] <= 1) continue;
            tl.add(new int[]{i, t.st[l - 1], t.bp[l - 1]});
        }
        Collections.sort(tl, (a, b) -> b[1] != a[1] ? b[1] - a[1] : b[2] - a[2]);
        for (int[] x : tl) {
            Data.Trait t = data.traits.get(api[x[0]]);
            TextView tv = Ui.line(ctx, x[2] + " " + t.name, 12, 0xFF15161A, true);
            tv.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            tv.setBackground(Ui.round(Ui.traitColor(x[1]), 6));
            tr.addView(tv, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return hscroll(tr);
    }

    /** 증강: 아이콘 + 전체 이름 + 등급을 칩으로 (이름이 잘리지 않게) */
    private View augRow(String[] augs, float size) {
        Widgets.Flow f = new Widgets.Flow(ctx, 6, 6);
        for (String a : augs) {
            Data.Aug da = data.augs.get(a);
            if (da == null) continue;
            LinearLayout chip = Ui.row(ctx);
            chip.setBackground(Ui.round(Ui.BG2, 8));
            chip.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(9), Ui.dp(4));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, size * 0.75f, false);
            Widgets.IconRow.E e = new Widgets.IconRow.E();
            e.b = augIcon(a);
            e.label = da.name;
            e.border = rarityColor(da.rarity);
            ic.es.add(e);
            chip.addView(ic);
            chip.addView(Ui.line(ctx, " " + da.name, 12.5f, Ui.TX, false));
            if (da.tier != null && !da.tier.isEmpty()) chip.addView(Ui.line(ctx, "  " + da.tier, 12.5f, Ui.tierColor(da.tier), true));
            f.addView(chip);
        }
        return f;
    }

    private View statCell(String big, String small, int color) {
        LinearLayout cell = Ui.col(ctx);
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(Ui.round(Ui.BG2, 10));
        cell.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        TextView a1 = Ui.line(ctx, big, 15.5f, color, true), a2 = Ui.line(ctx, small, 10.5f, Ui.TX2, false);
        a1.setGravity(Gravity.CENTER); a2.setGravity(Gravity.CENTER);
        a2.setPadding(0, Ui.dp(3), 0, 0);
        cell.addView(a1); cell.addView(a2);
        return cell;
    }

    private LinearLayout statStrip(String[][] cells, int[] colors) {
        LinearLayout grid = Ui.row(ctx);
        for (int i = 0; i < cells.length; i++)
            grid.addView(statCell(cells[i][0], cells[i][1], colors[i]), Ui.margins(Ui.lpw(0, -2, 1), 0, 0, i < cells.length - 1 ? 6 : 0, 0));
        return grid;
    }

    private Widgets.Board boardView(String[] units, Map<String, int[]> pos, Set<String> stars) {
        Widgets.Board b = new Widgets.Board(ctx);
        b.set(data, units, pos, stars);
        return b;
    }

    // ================= 목록 화면 =================

    private static final class Entry { String kind, api, name, cho; }
    private List<Entry> dict;
    private EditText edit;
    private Widgets.Flow chipBox;
    private LinearLayout sugBox, recentBox;
    private TextView countLine;
    private ListView list;
    private final List<Data.Comp> shown = new ArrayList<>();
    private final List<Entry> sugs = new ArrayList<>();
    private int sel = 0;
    private CompAdapter adapter;

    private void buildDict() {
        if (dict != null) return;
        dict = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        for (Data.Unit u : data.units.values()) add("유닛", u.api, u.name, seenNames);
        for (Data.Trait t : data.traits.values()) add("특성", t.api, t.name, seenNames);
        for (Data.Item i : data.items.values()) add("아이템", i.api, i.name, seenNames);
    }

    private void add(String k, String api, String name, Set<String> seen) {
        if (name == null || name.isEmpty() || !seen.add(k + name)) return;
        Entry e = new Entry(); e.kind = k; e.api = api; e.name = name; e.cho = Hangul.cho(name);
        dict.add(e);
    }

    /** 메타 조합 / 콜라보 전환 */
    private View modeSwitch() {
        LinearLayout seg = Ui.row(ctx);
        seg.setBackground(Ui.round(Ui.BG2, 10));
        seg.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        String[][] ms = {{"meta", "조합"}, {"collab", "콜라보"}, {"units", "유닛"}, {"items", "아이템"}, {"augs", "증강"}, {"rewards", "보상표"}};
        for (String[] m : ms) {
            boolean on = m[0].equals(Prefs.mode);
            TextView t = Ui.line(ctx, m[1], 12.5f, on ? Ui.TX : Ui.TX2, on);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(4), Ui.dp(7), Ui.dp(4), Ui.dp(7));
            if (on) t.setBackground(Ui.round(Ui.AC, 8));
            if (on) t.setTextColor(Ui.ON_AC);
            t.setOnClickListener(x -> { Prefs.mode = m[0]; Prefs.listPos = 0; Prefs.listTop = 0; Prefs.tierQuery = ""; render(); });
            seg.addView(t, Ui.lpw(0, -2, 1));
        }
        return seg;
    }

    private void renderList() {
        buildDict();
        LinearLayout v = Ui.col(ctx);

        // 머리줄: 이름 + 패치/갱신일
        LinearLayout h = header();
        LinearLayout tt = Ui.col(ctx);
        tt.addView(Ui.line(ctx, "롤체버블", 16, Ui.TX, true));
        String sub = (data.patch.isEmpty() ? "" : data.patch + " 패치 · ") + data.dateTime() + " 갱신";
        TextView st = Ui.line(ctx, sub, 11.5f, Ui.TX2, false);
        st.setPadding(0, Ui.dp(3), 0, 0);
        tt.addView(st);
        boolean roomy = widthDp >= 560 || (shortH() && widthDp >= 470); // 전환 버튼이 5개라 넉넉할 때만 머리줄에
        if (roomy && shortH()) st.setVisibility(View.GONE); // 낮은 화면: 패치·갱신일은 설정에서
        h.addView(tt, roomy ? Ui.lp(-2, -2) : Ui.lpw(0, -2, 1));
        // 넓으면 전환 버튼을 머리줄에 넣어 세로 공간을 아낌
        if (roomy) h.addView(modeSwitch(), Ui.margins(Ui.lpw(0, -2, 1), 12, 0, 8, 0));
        h.addView(circleBtn("⚙", x -> { Prefs.screen = "settings"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 6, 0));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        if (!roomy) {
            LinearLayout mw = Ui.col(ctx);
            mw.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(8));
            mw.addView(modeSwitch());
            v.addView(mw);
        }

        // 새 버전 알림 / 공지 (하루 한 번 받아 오는 작은 파일에 들어 있음)
        android.content.SharedPreferences usp = Updater.sp(ctx);
        long myCode = Updater.myVersionCode(ctx);
        if (usp.getLong("appCode", 0) > myCode && !usp.getString("appUrl", "").isEmpty()) {
            String url = usp.getString("appUrl", "");
            String notes = usp.getString("appNotes", "");
            v.addView(noticeBar("새 버전", (notes.isEmpty() ? "업데이트가 나왔습니다" : notes) + " · 눌러서 받기", () -> openUrl(url), null),
                    Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        String nid = usp.getString("noticeId", "");
        if (!nid.isEmpty() && !nid.equals(usp.getString("noticeSeen", ""))) {
            String nurl = usp.getString("noticeUrl", "");
            v.addView(noticeBar("공지", usp.getString("noticeText", ""), nurl.isEmpty() ? null : () -> openUrl(nurl),
                    () -> { usp.edit().putString("noticeSeen", nid).apply(); render(); }), Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        if (Prefs.banner != null) {
            TextView bn = Ui.line(ctx, "✓ " + Prefs.banner, 12, Ui.GOOD, true);
            bn.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            bn.setBackground(Ui.round((Ui.GOOD & 0x00FFFFFF) | 0x22000000, 8));
            bn.setOnClickListener(x -> { Prefs.banner = null; render(); });
            v.addView(bn, Ui.margins(Ui.lp(-1, -2), 10, 0, 10, 6));
        }
        if ("collab".equals(Prefs.mode)) { renderCollabList(v); return; }
        if ("items".equals(Prefs.mode)) { renderItemTiers(v); return; }
        if ("units".equals(Prefs.mode)) { renderUnits(v); return; }
        if ("augs".equals(Prefs.mode)) { renderAugTiers(v); return; }
        if ("rewards".equals(Prefs.mode)) { renderRewards(v); return; }

        // 검색창
        LinearLayout sb = Ui.row(ctx);
        sb.setBackground(Ui.round(Ui.BG2, 10));
        sb.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        sb.setMinimumHeight(Ui.dp(38));
        chipBox = new Widgets.Flow(ctx, 5, 5);
        edit = new EditText(ctx);
        edit.setSingleLine(true);
        edit.setBackground(null);
        edit.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14 * Ui.scale);
        edit.setTextColor(Ui.TX);
        edit.setHintTextColor(Ui.TX3);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setMinWidth(Ui.dp(120));
        edit.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        edit.setOnTouchListener((x, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) startTyping();
            return false;
        });
        edit.setOnEditorActionListener((x, a, e) -> {
            if (a == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) {
                if (!sugs.isEmpty()) pick(sugs.get(Math.min(sel, sugs.size() - 1)));
                else hideKeyboard();
                return true;
            }
            return false;
        });
        edit.setOnKeyListener((x, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DEL && edit.getText().length() == 0 && !Prefs.chips.isEmpty()) {
                Prefs.chips.remove(Prefs.chips.size() - 1); refreshChips(); refreshList(); return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && !sugs.isEmpty()) { sel = (sel + 1) % sugs.size(); drawSugs(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_UP && !sugs.isEmpty()) { sel = (sel - 1 + sugs.size()) % sugs.size(); drawSugs(); return true; }
            return false;
        });
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { suggest(s.toString()); }
        });
        TextView mag = Ui.line(ctx, "🔍", 13, Ui.TX2, false);
        mag.setPadding(0, 0, Ui.dp(8), 0);
        sb.addView(mag);
        sb.addView(chipBox, Ui.lpw(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView clr = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        clr.setOnClickListener(x -> { Prefs.chips.clear(); edit.setText(""); refreshChips(); refreshList(); });
        sb.addView(clr);
        sb.setOnClickListener(x -> startTyping());
        mag.setOnClickListener(x -> startTyping());
        LinearLayout sbWrap = shortH() ? Ui.row(ctx) : Ui.col(ctx);
        sbWrap.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        sbWrap.setGravity(Gravity.CENTER_VERTICAL);
        sbWrap.addView(sb, shortH() ? Ui.lpw(0, -2, 1) : Ui.lp(-1, -2));
        // 낮은 화면: 통계 티어는 검색창 옆 버튼 하나로 (누를 때마다 다음 티어)
        if (shortH() && data.ranks.size() > 1) {
            List<String> rks = new ArrayList<>(data.ranks.keySet());
            String cur = data.ranks.containsKey(Prefs.rank) ? Prefs.rank : data.rank;
            TextView rb = Ui.button(ctx, "통계: " + Data.rankName(cur) + " ⇅");
            rb.setOnClickListener(x -> { Prefs.rank = rks.get((rks.indexOf(cur) + 1) % rks.size()); Prefs.listPos = 0; Prefs.listTop = 0; Prefs.save(); render(); });
            sbWrap.addView(rb, Ui.margins(Ui.lp(-2, -2), 8, 0, 0, 0));
        }
        v.addView(sbWrap);

        sugBox = Ui.col(ctx);
        sugBox.setBackground(Ui.roundStroke(Ui.POP, Ui.LN, 10));
        sugBox.setVisibility(View.GONE);
        v.addView(sugBox, Ui.margins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10, 0, 10, 6));

        recentBox = Ui.row(ctx);
        recentBox.setVisibility(View.GONE);
        v.addView(recentBox, Ui.margins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10, 0, 10, 6));

        // 필터 줄
        LinearLayout fr = Ui.row(ctx);
        fr.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
        String[][] fs = {{"all", "전체"}, {"reroll", "리롤"}, {"fast", "빠른 레벨업"}, {"pinned", "📌 고정됨"}};
        for (String[] f : fs) {
            TextView c = Ui.chip(ctx, f[1], f[0].equals(Prefs.filter));
            c.setOnClickListener(x -> { Prefs.filter = f[0]; Prefs.listPos = 0; Prefs.listTop = 0; render(); });
            fr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        View sep = new View(ctx); sep.setBackgroundColor(Ui.LN);
        fr.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(20)), 4, 0, 9, 0));
        TextView situ = Ui.chip(ctx, (Prefs.situ ? "☑ " : "☐ ") + "상황별 조합", Prefs.situ);
        situ.setOnClickListener(x -> { Prefs.situ = !Prefs.situ; Prefs.save(); render(); });
        fr.addView(situ, Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        TextView sq = Ui.line(ctx, "?", 12, showSituHelp ? Ui.ON_AC : Ui.TX2, true);
        sq.setGravity(Gravity.CENTER);
        sq.setBackground(Ui.round(showSituHelp ? Ui.AC : Ui.BG2, 14));
        sq.setOnClickListener(x -> { showSituHelp = !showSituHelp; render(); });
        fr.addView(sq, Ui.margins(Ui.lp(Ui.dp(26), Ui.dp(26)), 0, 0, 8, 0));
        String[][] sorts = {{"avg", "평균 등수"}, {"top4", "순방 확률"}, {"win", "승률"}, {"pick", "선택률"}};
        String sortLabel = "평균 등수";
        for (String[] s : sorts) if (s[0].equals(Prefs.sort)) sortLabel = s[1];
        TextView sort = Ui.button(ctx, "정렬: " + sortLabel + " ⇅");
        sort.setOnClickListener(x -> {
            int i = 0;
            for (int k = 0; k < sorts.length; k++) if (sorts[k][0].equals(Prefs.sort)) i = k;
            Prefs.sort = sorts[(i + 1) % sorts.length][0];
            Prefs.listPos = 0; Prefs.listTop = 0;
            render();
        });
        fr.addView(sort);
        // 통계 티어 고르기 (티어별 통계가 있는 데이터일 때만). 낮은 화면에서는 필터 줄에 이어 붙임
        if (data.ranks.size() > 1 && !shortH()) {
            LinearLayout rr = Ui.row(ctx);
            rr.setPadding(Ui.dp(10), 0, Ui.dp(10), 0);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.addView(Ui.line(ctx, "통계", 12, Ui.TX2, true), Ui.margins(Ui.lp(-2, -2), 2, 0, 8, 0));
            String cur = data.ranks.containsKey(Prefs.rank) ? Prefs.rank : data.rank;
            for (String r : data.ranks.keySet()) {
                TextView c = Ui.chip(ctx, Data.rankName(r), r.equals(cur));
                c.setOnClickListener(x -> { Prefs.rank = r; Prefs.listPos = 0; Prefs.listTop = 0; Prefs.save(); render(); });
                rr.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            v.addView(hscroll(fr));
            v.addView(hscroll(rr), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        } else v.addView(hscroll(fr));

        if (showSituHelp) {
            TextView help = Ui.text(ctx, "상황별 조합: 특정 증강·상징·아이템이 나왔을 때만 노려 볼 만한 조합입니다.\n체크를 끄면 언제든 쓰기 좋은 기본 조합만 보입니다.", 12, Ui.TX2, false);
            help.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
            help.setBackground(Ui.round(Ui.BG2, 8));
            help.setOnClickListener(x -> { showSituHelp = false; render(); });
            v.addView(help, Ui.margins(Ui.lp(-1, -2), 10, 6, 10, 0));
        }

        countLine = Ui.line(ctx, "", 11.5f, Ui.TX3, false);
        countLine.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(4));
        if (!shortH()) v.addView(countLine); // 낮은 화면에서는 목록 머리에 넣어 함께 스크롤

        list = new ListView(ctx);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setVerticalScrollBarEnabled(true);
        list.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        list.setClipToPadding(false);
        adapter = new CompAdapter();
        if (shortH()) { countLine.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4)); list.addHeaderView(countLine, null, false); }
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, x, pos, id) -> { int i = pos - list.getHeaderViewsCount(); if (i >= 0 && i < shown.size()) openComp(shown.get(i).id); });
        list.setOnItemLongClickListener((p, x, pos, id) -> {
            int i = pos - list.getHeaderViewsCount();
            if (i < 0 || i >= shown.size()) return false;
            boolean on = Prefs.togglePin(shown.get(i).id);
            toast(on ? "상단에 고정했습니다" : "고정을 풀었습니다");
            refreshList();
            return true;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView a, int s) {}
            public void onScroll(AbsListView a, int first, int vis, int total) {
                if (vis > 0) { Prefs.listPos = first; View c0 = a.getChildAt(0); Prefs.listTop = c0 == null ? 0 : c0.getTop(); }
            }
        });
        v.addView(list, Ui.lpw(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContent(v);
        refreshChips();
        refreshList();
        list.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
    }

    private void startTyping() {
        setFocusable(true);
        main.post(() -> {
            if (edit == null) return;
            edit.requestFocus();
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT);
            showRecent();
        });
    }

    private void showRecent() {
        if (recentBox == null) return;
        recentBox.removeAllViews();
        boolean show = edit.getText().length() == 0 && !Prefs.recent.isEmpty();
        if (show) {
            recentBox.addView(Ui.line(ctx, "최근  ", 12, Ui.TX3, false));
            LinearLayout r = Ui.row(ctx);
            for (String s : Prefs.recent) {
                String[] p = s.split("\\|", 3);
                if (p.length < 3) continue;
                Prefs.Chip c = new Prefs.Chip(p[0], p[1], p[2]);
                if (Prefs.chips.contains(c)) continue;
                TextView t = Ui.chip(ctx, c.label, false);
                t.setOnClickListener(x -> addChip(c));
                r.addView(t, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            }
            recentBox.addView(hscroll(r));
        }
        recentBox.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void suggest(String q) {
        q = q.trim();
        sugs.clear(); sel = 0;
        if (!q.isEmpty()) {
            boolean ci = Hangul.isCho(q);
            String qn = q.replace(" ", "").toLowerCase(Locale.ROOT);
            List<Object[]> hits = new ArrayList<>();
            for (Entry e : dict) {
                boolean dup = false;
                for (Prefs.Chip c : Prefs.chips) if (c.kind.equals(e.kind) && c.api.equals(e.api)) dup = true;
                if (dup) continue;
                String hay = ci ? e.cho : e.name.replace(" ", "").toLowerCase(Locale.ROOT);
                int idx = hay.indexOf(ci ? q : qn);
                if (idx < 0) continue;
                int kindRank = "유닛".equals(e.kind) ? 0 : "특성".equals(e.kind) ? 1 : 2;
                hits.add(new Object[]{e, idx * 10 + kindRank, e.name.length()});
            }
            Collections.sort(hits, (a, b) -> (int) a[1] != (int) b[1] ? (int) a[1] - (int) b[1] : (int) a[2] - (int) b[2]);
            for (int i = 0; i < Math.min(6, hits.size()); i++) sugs.add((Entry) hits.get(i)[0]);
            Entry custom = new Entry(); custom.kind = "사용자 지정"; custom.api = q; custom.name = q;
            sugs.add(custom);
        }
        drawSugs();
        showRecent();
    }

    private void drawSugs() {
        sugBox.removeAllViews();
        for (int i = 0; i < sugs.size(); i++) {
            Entry e = sugs.get(i);
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(12), Ui.dp(7));
            if (i == sel) r.setBackground(Ui.round(Ui.AC_SOFT, 8));
            char t = "유닛".equals(e.kind) ? 'u' : "특성".equals(e.kind) ? 't' : "아이템".equals(e.kind) ? 'i' : 0;
            if (t != 0) {
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
                Widgets.IconRow.E en = new Widgets.IconRow.E();
                en.b = Icons.get(t, e.api); en.label = e.name;
                if (t == 'u') { Data.Unit du = data.units.get(e.api); en.border = du == null ? Ui.LN : Ui.costColor(du.cost); }
                ic.es.add(en);
                r.addView(ic);
                r.addView(Ui.space(ctx, 10, 1));
                r.addView(Ui.line(ctx, e.name, 14, Ui.TX, i == sel), Ui.lpw(0, -2, 1));
            } else {
                r.addView(Ui.line(ctx, "\"" + e.name + "\" 글자 그대로 찾기", 13.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
            }
            r.addView(Ui.tag(ctx, e.kind, Ui.TX2));
            r.setOnClickListener(x -> pick(e));
            sugBox.addView(r);
        }
        sugBox.setVisibility(sugs.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void pick(Entry e) { addChip(new Prefs.Chip(e.kind, e.api, e.name)); }

    private void addChip(Prefs.Chip c) {
        if (!Prefs.chips.contains(c)) Prefs.chips.add(c);
        Prefs.addRecent(c);
        edit.setText("");
        sugs.clear();
        drawSugs();
        refreshChips();
        refreshList();
        showRecent();
    }

    private void refreshChips() {
        chipBox.removeView(edit);
        chipBox.removeAllViews();
        for (Prefs.Chip c : Prefs.chips) {
            TextView t = Ui.line(ctx, ("사용자 지정".equals(c.kind) ? "\"" + c.label + "\"" : c.label) + "  ✕", 12.5f, Ui.ON_AC, true);
            t.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(8), Ui.dp(4));
            t.setBackground(Ui.round(Ui.AC, 14));
            t.setOnClickListener(x -> { Prefs.chips.remove(c); refreshChips(); refreshList(); });
            chipBox.addView(t);
        }
        edit.setHint(Prefs.chips.isEmpty() ? "유닛·특성·아이템 검색 (초성 OK)" : "조건 추가");
        chipBox.addView(edit);
    }

    private boolean matches(Data.Comp c, Prefs.Chip ch) {
        switch (ch.kind) {
            case "유닛": return c.sUnits.contains(ch.api);
            case "특성": return c.sTraits.contains(ch.api);
            case "아이템": return c.sItems.contains(ch.api);
            default:
                String q = ch.label.replace(" ", "");
                String t = c.sText.replace(" ", "");
                return t.contains(q) || (Hangul.isCho(q) && Hangul.cho(t).contains(q));
        }
    }

    private float sortKey(Data.Comp c) {
        switch (Prefs.sort) {
            case "top4": return -c.top4;
            case "win": return -c.win;
            case "pick": return -c.pick;
            default: return c.avg;
        }
    }

    private void refreshList() {
        shown.clear();
        for (Data.Comp c : data.comps) {
            boolean pinned = Prefs.pins.contains(c.id);
            if (c.situ && !Prefs.situ && !pinned) continue;
            if ("reroll".equals(Prefs.filter) && !c.lvl.startsWith("lvl")) continue;
            if ("fast".equals(Prefs.filter) && !c.lvl.startsWith("Fast")) continue;
            if ("pinned".equals(Prefs.filter) && !pinned) continue;
            boolean ok = true;
            for (Prefs.Chip ch : Prefs.chips) if (!matches(c, ch)) { ok = false; break; }
            if (ok) shown.add(c);
        }
        Collections.sort(shown, (a, b) -> {
            boolean pa = Prefs.pins.contains(a.id), pb = Prefs.pins.contains(b.id);
            if (pa != pb) return pa ? -1 : 1;
            return Float.compare(sortKey(a), sortKey(b));
        });
        countLine.setText(Prefs.chips.isEmpty()
                ? shown.size() + "개 조합 · " + Data.rankName(data.appliedRank) + " " + String.format(Locale.ROOT, "%,d", data.ranks.containsKey(data.appliedRank) ? data.ranks.get(data.appliedRank) : data.games) + "판 · 최근 " + data.days + "일 · 길게 눌러 고정"
                : "조건 " + Prefs.chips.size() + "개를 모두 포함하는 조합 " + shown.size() + "개");
        adapter.notifyDataSetChanged();
    }

    private Set<String> chipUnits() {
        Set<String> s = new HashSet<>();
        for (Prefs.Chip c : Prefs.chips) if ("유닛".equals(c.kind)) s.add(c.api);
        return s;
    }

    /** 목록 한 줄 (카드) */
    private final class CompAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View conv, ViewGroup parent) {
            Data.Comp c = shown.get(i);
            Holder h;
            boolean wideRow = widthDp >= 520;
            if (conv == null && wideRow) {
                // 넓으면 한 줄: [티어] 이름/태그 | 유닛 | 평균·순방·승률
                h = new Holder();
                LinearLayout r = Ui.row(ctx);
                r.setBackground(Ui.round(Ui.CARD, 10));
                r.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(10), Ui.dp(5));
                h.badge = Ui.badge(ctx, "S");
                r.addView(h.badge);
                LinearLayout nameCol = Ui.col(ctx);
                nameCol.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
                h.name = Ui.line(ctx, "", 13, Ui.TX, true);
                h.nameRow = Ui.row(ctx); h.nameRow.setGravity(Gravity.CENTER_VERTICAL);
                h.nameRow.addView(h.name);
                nameCol.addView(h.nameRow);
                h.tags = Ui.row(ctx);
                h.tags.setPadding(0, Ui.dp(3), 0, 0);
                nameCol.addView(h.tags);
                r.addView(nameCol, Ui.lp(Ui.dp(118), -2));
                h.units = new Widgets.IconRow(ctx, 28, false);
                h.units.oneLine = true;
                r.addView(h.units, Ui.lpw(0, -2, 1));
                LinearLayout st = Ui.col(ctx);
                st.setGravity(Gravity.END);
                h.avg = Ui.line(ctx, "", 16, Ui.GOOD, true);
                h.avg.setGravity(Gravity.END);
                h.stat = Ui.text(ctx, "", 10.5f, Ui.TX2, false);
                h.stat.setGravity(Gravity.END);
                h.stat.setPadding(0, Ui.dp(2), 0, 0);
                st.addView(h.avg); st.addView(h.stat);
                r.addView(st, Ui.margins(Ui.lp(Ui.dp(66), -2), 6, 0, 0, 0));
                FrameLayout wrap = new FrameLayout(ctx);
                wrap.setPadding(0, 0, 0, Ui.dp(5));
                wrap.addView(r);
                wrap.setTag(h);
                conv = wrap;
            } else if (conv == null) {
                h = new Holder();
                LinearLayout cardV = Ui.col(ctx);
                cardV.setBackground(Ui.round(Ui.CARD, 12));
                cardV.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(8));
                LinearLayout top = Ui.row(ctx);
                h.badge = Ui.badge(ctx, "S");
                top.addView(h.badge);
                LinearLayout nameCol = Ui.col(ctx);
                nameCol.setPadding(Ui.dp(9), 0, Ui.dp(6), 0);
                h.name = Ui.line(ctx, "", 15, Ui.TX, true);
                h.nameRow = Ui.row(ctx); h.nameRow.setGravity(Gravity.CENTER_VERTICAL);
                h.nameRow.addView(h.name);
                nameCol.addView(h.nameRow);
                h.tags = Ui.row(ctx);
                h.tags.setPadding(0, Ui.dp(4), 0, 0);
                nameCol.addView(h.tags);
                top.addView(nameCol, Ui.lpw(0, -2, 1));
                LinearLayout st = Ui.col(ctx);
                st.setGravity(Gravity.END);
                h.avg = Ui.line(ctx, "", 18, Ui.GOOD, true);
                h.avg.setGravity(Gravity.END);
                h.stat = Ui.line(ctx, "", 11, Ui.TX2, false);
                h.stat.setGravity(Gravity.END);
                h.stat.setEllipsize(null); // 목록 재사용 시 글자 길이가 바뀌어도 잘리지 않게
                h.stat.setPadding(0, Ui.dp(3), 0, 0);
                st.addView(h.avg); st.addView(h.stat);
                top.addView(st);
                cardV.addView(top);
                h.units = new Widgets.IconRow(ctx, 36, false);
                h.units.oneLine = true;
                cardV.addView(h.units, Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));
                FrameLayout wrap = new FrameLayout(ctx);
                wrap.setPadding(0, 0, 0, Ui.dp(8));
                wrap.addView(cardV);
                wrap.setTag(h);
                conv = wrap;
            } else h = (Holder) conv.getTag();

            boolean pinned = Prefs.pins.contains(c.id);
            h.badge.setText(c.tier);
            h.badge.setBackground(Ui.round(Ui.tierColor(c.tier), 7));
            h.name.setText(c.name);
            h.tags.removeAllViews();
            if (pinned) h.tags.addView(Ui.tag(ctx, "📌 고정", Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
            h.tags.addView(Ui.tag(ctx, Ui.levelling(c.lvl), Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
            h.tags.addView(Ui.tag(ctx, Ui.diff(c.diff), Ui.diffColor(c.diff)), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
            while (h.nameRow.getChildCount() > 1) h.nameRow.removeViewAt(0); // 이름은 늘 마지막
            View key = c.situ ? situKey(c, 18, false) : null;
            if (key != null) h.nameRow.addView(key, 0, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
            else if (c.situ && !wideRow) h.tags.addView(Ui.tag(ctx, "상황별", Ui.TX2));
            h.units.es.clear();
            Set<String> stars = starSet(c), hl = chipUnits();
            for (String u : c.units) { Widgets.IconRow.E ue = Widgets.unitEntry(data, u, stars, c, hl); ue.lock = false; h.units.es.add(ue); }
            h.units.requestLayout();
            h.units.invalidate();
            h.avg.setText(Ui.f2(c.avg));
            h.avg.setTextColor(Ui.avgColor(c.avg));
            h.stat.setText(wideRow ? "순방 " + Ui.pct0(c.top4) + "\n승률 " + Ui.pct(c.win) : "순방 " + Ui.pct0(c.top4) + " · 1등 " + Ui.pct(c.win));
            return conv;
        }
    }

    /**
     * 상황별 조합에 필요한 것을 아이콘으로: 영웅 증강 → 필요한 상징 → 프로가 S티어로 꼽은 핵심 증강(최대 2개)
     * 영웅 증강·상징은 데이터에 표시된 조건, 핵심 증강은 프로 증강 티어표 기준
     */
    private View situKey(Data.Comp c, float icon, boolean withLabel) {
        List<Widgets.IconRow.E> es = new ArrayList<>();
        String label = null;
        if (c.heroAug != null && data.augs.get(c.heroAug) != null) {
            Data.Aug a = data.augs.get(c.heroAug);
            Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = augIcon(c.heroAug); e.border = rarityColor(a.rarity); es.add(e);
            label = "영웅 · " + a.name;
        } else if (c.emblems != null && c.emblems.length > 0) {
            es.add(Widgets.itemEntry(data, c.emblems[0], null));
            label = itemName(c.emblems[0]) + " 필요";
        } else {
            for (Data.Pro p : c.pro) {
                if (p.tierLabel.length == 0 || !"S".equalsIgnoreCase(p.tierLabel[0])) continue;
                List<String> names = new ArrayList<>();
                for (String a : p.tierAugs[0]) {
                    Data.Aug da = data.augs.get(a);
                    if (da == null || a.contains("HeroAugment")) continue;
                    Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = augIcon(a); e.border = rarityColor(da.rarity); es.add(e);
                    names.add(da.name);
                    if (es.size() >= 2) break;
                }
                if (!names.isEmpty()) label = "핵심 · " + String.join(", ", names);
                break;
            }
        }
        if (es.isEmpty()) return null;
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(8), Ui.dp(2));
        r.setBackground(Ui.round((Ui.MID & 0x00FFFFFF) | 0x22000000, 6));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, icon, false);
        ic.es.addAll(es);
        r.addView(ic);
        if (withLabel) {
            TextView t = Ui.line(ctx, label, 11, Ui.MID, true);
            t.setPadding(Ui.dp(4), 0, 0, 0);
            r.addView(t);
        } else r.setPadding(Ui.dp(3), Ui.dp(2), Ui.dp(3), Ui.dp(2));
        return r;
    }

    private static final class Holder { TextView badge, name, avg, stat; LinearLayout tags, nameRow; Widgets.IconRow units; }


    // ================= 아이템 / 증강 티어 =================

    private Runnable tierRefresh;

    /** 이름 검색칸 (초성 가능). 글자가 바뀌면 목록만 다시 그림 */
    private View nameFilter(String hint) {
        LinearLayout sb = Ui.row(ctx);
        sb.setBackground(Ui.round(Ui.BG2, 10));
        sb.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(4), Ui.dp(2));
        TextView mag = Ui.line(ctx, "🔍", 12, Ui.TX2, false);
        mag.setPadding(0, 0, Ui.dp(8), 0);
        sb.addView(mag);
        edit = new EditText(ctx);
        edit.setSingleLine(true);
        edit.setBackground(null);
        edit.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * Ui.scale);
        edit.setTextColor(Ui.TX);
        edit.setHintTextColor(Ui.TX3);
        edit.setHint(hint);
        edit.setText(Prefs.tierQuery);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        edit.setOnTouchListener((x, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_UP) startTyping(); return false; });
        edit.setOnEditorActionListener((x, a, e) -> { hideKeyboard(); return true; });
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence q, int a, int b, int c) {}
            public void onTextChanged(CharSequence q, int a, int b, int c) {}
            public void afterTextChanged(Editable q) { Prefs.tierQuery = q.toString().trim(); if (tierRefresh != null) tierRefresh.run(); }
        });
        sb.addView(edit, Ui.lpw(0, -2, 1));
        TextView clr = Ui.line(ctx, "지우기", 12, Ui.TX2, false);
        clr.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
        clr.setOnClickListener(x -> edit.setText(""));
        sb.addView(clr);
        recentBox = null;
        return sb;
    }

    private boolean nameMatch(String name) {
        String q = Prefs.tierQuery.replace(" ", "");
        if (q.isEmpty()) return true;
        String n = name.replace(" ", "");
        return n.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)) || (Hangul.isCho(q) && Hangul.cho(n).contains(q));
    }

    private LinearLayout chipRow(String[][] opts, String cur, IntAction act) {
        LinearLayout r = Ui.row(ctx);
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            TextView c = Ui.chip(ctx, opts[i][1], opts[i][0].equals(cur));
            c.setOnClickListener(x -> { act.run(k); render(); });
            r.addView(c, Ui.margins(Ui.lp(-2, -2), 0, 0, 5, 0));
        }
        return r;
    }

    private void renderItemTiers(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        boolean hasTable = parts().length > 0; // 옛 형식 데이터에는 재료 정보가 없음
        if (!hasTable && "recipe".equals(Prefs.itemCat)) Prefs.itemCat = "all";
        boolean table = "recipe".equals(Prefs.itemCat);
        if (!table) top.addView(nameFilter("아이템 이름 검색 (초성 OK)"));
        String[][] all = {{"recipe", "조합표"}, {"all", "전체"}, {"craft", "완성"}, {"radiant", "찬란"}, {"artifact", "유물"}, {"emblem", "상징"}, {"support", "서포트"}, {"component", "재료"}, {"etc", "기타"}};
        String[][] cats = hasTable ? all : Arrays.copyOfRange(all, 1, all.length);
        top.addView(hscroll(chipRow(cats, Prefs.itemCat, i -> Prefs.itemCat = cats[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        TextView info = Ui.line(ctx, table ? "완성 아이템을 누르면 조합법 · 재료를 누르면 만들 수 있는 아이템" : "누르면 조합법 · 평균 등수 순 · 등급은 종류별 순위 (상위 15% S) · " + Data.rankName(data.rank) + " 최근 " + data.days + "일", 11, Ui.TX3, false);
        info.setPadding(Ui.dp(2), Ui.dp(6), 0, 0);
        top.addView(info);
        v.addView(top);
        if (table) {
            LinearLayout b = bodyCol();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.addView(new Widgets.Recipes(ctx, parts(), recipes(), this::itemPop), Ui.lp(-2, -2));
            StringBuilder no = new StringBuilder();
            for (Data.Item i : data.items.values()) if (i.emblem && i.cp.length == 0) no.append(no.length() > 0 ? " · " : "").append(i.name);
            if (no.length() > 0) b.addView(note("재료로 만들 수 없는 상징: " + no), Ui.margins(Ui.lp(-1, -2), 4, 10, 4, 4));
            ScrollView ts = new ScrollView(ctx);
            ts.setOverScrollMode(View.OVER_SCROLL_NEVER);
            ts.addView(b);
            v.addView(ts, Ui.lpw(-1, 0, 1));
            setContent(v);
            return;
        }

        List<Data.ItemTier> rows = new ArrayList<>();
        ListView lv = new ListView(ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        lv.setClipToPadding(false);
        BaseAdapter ad = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View conv, ViewGroup parent) {
                Data.ItemTier t = rows.get(i);
                LinearLayout r = Ui.row(ctx);
                r.setBackground(Ui.round(Ui.CARD, 10));
                r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(8), Ui.dp(4));
                TextView b = Ui.badge(ctx, t.tier);
                b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
                r.addView(b);
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 36, false);
                ic.es.add(Widgets.itemEntry(data, t.item, null));
                r.addView(ic, Ui.margins(Ui.lp(-2, -2), 6, 0, 8, 0));
                LinearLayout mid = Ui.col(ctx);
                Data.Item di = data.items.get(t.item);
                mid.addView(Ui.line(ctx, di == null ? t.item : di.name, 13.5f, Ui.TX, true));
                if (t.units.length > 0) {
                    // 이 아이템을 많이 드는 챔피언 (이름 포함)
                    Widgets.IconRow ur = new Widgets.IconRow(ctx, 28, true);
                    ur.oneLine = true;
                    for (String u : t.units) ur.es.add(Widgets.unitEntry(data, u, null, null, null));
                    mid.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 3, 0, 0));
                }
                r.addView(mid, Ui.lpw(0, -2, 1));
                LinearLayout st = Ui.col(ctx);
                st.setGravity(Gravity.END);
                TextView a = Ui.line(ctx, Ui.f2(t.avg), 15, Ui.avgColor(t.avg), true);
                a.setGravity(Gravity.END);
                st.addView(a);
                TextView s2 = Ui.line(ctx, "순방 " + Ui.pct0(t.top4) + " · 1등 " + Ui.pct0(t.win), 10.5f, Ui.TX2, false);
                s2.setGravity(Gravity.END);
                st.addView(s2);
                TextView s3 = Ui.line(ctx, String.format(Locale.ROOT, "%,d회", t.n), 10, Ui.TX3, false);
                s3.setGravity(Gravity.END);
                st.addView(s3);
                r.addView(st, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
                FrameLayout w = new FrameLayout(ctx);
                w.setPadding(0, 0, 0, Ui.dp(4));
                w.addView(r);
                r.setOnClickListener(x -> itemPop(t.item));
                return w;
            }
        };
        lv.setAdapter(ad);
        tierRefresh = () -> {
            rows.clear();
            for (Data.ItemTier t : data.itemTiers) {
                if (!"all".equals(Prefs.itemCat) && !Prefs.itemCat.equals(t.cat)) continue;
                Data.Item di = data.items.get(t.item);
                if (!nameMatch(di == null ? t.item : di.name)) continue;
                rows.add(t);
            }
            ad.notifyDataSetChanged();
        };
        tierRefresh.run();
        v.addView(lv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    private Bitmap augIcon(String api) {
        Data.Aug da = data.augs.get(api);
        return Icons.aug(api, da == null ? null : da.rarity);
    }

    private static int rarityColor(String r) {
        switch (r) {
            case "silver": return 0xFFAEB9C4;
            case "gold": return 0xFFE2B347;
            case "prismatic": return 0xFFC58BFF;
            default: return 0xFF6B707A;
        }
    }

    private static String tagName(String t) {
        switch (t) {
            case "combat": return "전투";
            case "econ": return "경제";
            case "items": return "아이템";
            case "scaling": return "성장";
            case "misc": return "기타";
            default: return t;
        }
    }

    private void renderAugTiers(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(nameFilter("증강 이름 검색 (초성 OK)"));
        String[][] rar = {{"all", "전체 등급"}, {"silver", "실버"}, {"gold", "골드"}, {"prismatic", "프리즘"}};
        String[][] rnd = {{"all", "전체 라운드"}, {"2-1", "2-1"}, {"3-2", "3-2"}, {"4-2", "4-2"}};
        String[][] tg = {{"all", "전체 유형"}, {"combat", "전투"}, {"econ", "경제"}, {"items", "아이템"}, {"scaling", "성장"}};
        LinearLayout f1 = chipRow(rar, Prefs.augRarity, i -> Prefs.augRarity = rar[i][0]);
        View sep = new View(ctx); sep.setBackgroundColor(Ui.LN);
        f1.addView(sep, Ui.margins(Ui.lp(Math.max(1, Ui.dp(1)), Ui.dp(18)), 3, 0, 8, 0));
        LinearLayout r2 = chipRow(rnd, Prefs.augRound, i -> Prefs.augRound = rnd[i][0]);
        while (r2.getChildCount() > 0) { View c = r2.getChildAt(0); r2.removeViewAt(0); f1.addView(c); }
        top.addView(hscroll(f1), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        top.addView(hscroll(chipRow(tg, Prefs.augTag, i -> Prefs.augTag = tg[i][0])), Ui.margins(Ui.lp(-1, -2), 0, 5, 0, 0));
        v.addView(top);

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(8), Ui.dp(2), Ui.dp(8), Ui.dp(8));
        sv.addView(body);
        tierRefresh = () -> {
            body.removeAllViews();
            Map<String, List<Data.AugTier>> by = new LinkedHashMap<>();
            for (String t : new String[]{"S", "A", "B", "C", "D"}) by.put(t, new ArrayList<>());
            int shownN = 0;
            for (Data.AugTier a : data.augTiers) {
                if (!"all".equals(Prefs.augRarity) && !Prefs.augRarity.equals(a.rarity)) continue;
                if (!"all".equals(Prefs.augRound) && !Arrays.asList(a.rounds).contains(Prefs.augRound)) continue;
                if (!"all".equals(Prefs.augTag) && !Arrays.asList(a.tags).contains(Prefs.augTag)) continue;
                Data.Aug da = data.augs.get(a.aug);
                if (da == null || !nameMatch(da.name)) continue;
                List<Data.AugTier> l = by.get(a.tier);
                if (l != null) { l.add(a); shownN++; }
            }
            for (Map.Entry<String, List<Data.AugTier>> e : by.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                LinearLayout row = Ui.row(ctx);
                row.setGravity(Gravity.TOP);
                row.setBackground(Ui.round(Ui.CARD, 10));
                row.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
                TextView b = Ui.badge(ctx, e.getKey());
                row.addView(b);
                Widgets.Flow fl = new Widgets.Flow(ctx, 5, 5);
                for (Data.AugTier a : e.getValue()) {
                    Data.Aug da = data.augs.get(a.aug);
                    LinearLayout chip = Ui.row(ctx);
                    int rc = rarityColor(a.rarity);
                    chip.setBackground(Ui.roundStroke((rc & 0x00FFFFFF) | 0x22000000, (rc & 0x00FFFFFF) | 0x99000000, 7));
                    chip.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
                    Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
                    Widgets.IconRow.E en = new Widgets.IconRow.E();
                    en.b = augIcon(a.aug); en.label = da.name; en.border = rarityColor(a.rarity);
                    ic.es.add(en);
                    chip.addView(ic);
                    chip.addView(Ui.line(ctx, " " + da.name, 12.5f, Ui.TX, false));
                    if (a.tags.length > 0) chip.addView(Ui.line(ctx, "  " + tagName(a.tags[0]), 10, Ui.TX3, false));
                    fl.addView(chip);
                }
                row.addView(fl, Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                body.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
            }
            if (shownN == 0) body.addView(note("조건에 맞는 증강이 없습니다."));
        };
        tierRefresh.run();
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    // ================= 콜라보 =================

    // ================= 유닛 (챔피언별 삼신기·덱) =================

    /** 보상표: 특성·기물별 무작위 보상 (위에서 표를 고름) */
    private void renderRewards(LinearLayout v) {
        org.json.JSONArray tables = data.rewardTables;
        if (tables == null || tables.length() == 0) {
            TextView t = note("보상표 자료가 아직 없습니다. 다음 데이터 갱신(자정) 뒤에 나옵니다.");
            t.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
            v.addView(t);
            setContent(v);
            return;
        }
        org.json.JSONObject cur = tables.optJSONObject(0);
        for (int i = 0; i < tables.length(); i++) if (tables.optJSONObject(i).optString("id").equals(Prefs.rewardTab)) cur = tables.optJSONObject(i);
        final String curId = cur.optString("id");

        // 표 고르기: 아이콘 + 이름
        LinearLayout pick = Ui.row(ctx);
        pick.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        for (int i = 0; i < tables.length(); i++) {
            org.json.JSONObject t = tables.optJSONObject(i);
            String id = t.optString("id");
            boolean on = id.equals(curId);
            LinearLayout b = Ui.row(ctx);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(12), Ui.dp(5));
            b.setBackground(on ? Ui.round(Ui.AC_SOFT, 999) : Ui.round(Ui.BG2, 999));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 24, false);
            org.json.JSONObject icn = t.optJSONObject("icon");
            if (icn != null && !icn.optString("t").isEmpty()) {
                Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = Icons.get('t', icn.optString("t")); ic.es.add(e);
            } else if (icn != null && !icn.optString("u").isEmpty()) ic.es.add(Widgets.unitEntry(data, icn.optString("u"), null, null, null));
            b.addView(ic);
            TextView n = Ui.line(ctx, t.optString("name"), 13, on ? Ui.AC : Ui.TX2, on);
            n.setPadding(Ui.dp(6), 0, 0, 0);
            b.addView(n);
            b.setOnClickListener(x -> { Prefs.rewardTab = id; render(); });
            pick.addView(b, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        }
        v.addView(hscroll(pick));

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(10), Ui.dp(2), Ui.dp(10), Ui.dp(14));
        sv.addView(body);
        org.json.JSONArray desc = cur.optJSONArray("desc");
        if (desc != null) for (int i = 0; i < desc.length(); i++) body.addView(note("· " + desc.optString(i)), Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 2));
        org.json.JSONArray groups = cur.optJSONArray("groups");
        for (int g = 0; groups != null && g < groups.length(); g++) {
            org.json.JSONObject grp = groups.optJSONObject(g);
            TextView gt = Ui.line(ctx, grp.optString("title"), 13.5f, Ui.TX, true);
            gt.setPadding(Ui.dp(2), Ui.dp(12), 0, Ui.dp(6));
            body.addView(gt);
            org.json.JSONArray tiers = grp.optJSONArray("tiers");
            for (int k = 0; tiers != null && k < tiers.length(); k++) body.addView(rewardTier(tiers.optJSONObject(k)), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    /** 보상표 한 단계: 왼쪽 단계 이름, 오른쪽 확률별 보상 */
    private View rewardTier(org.json.JSONObject tier) {
        LinearLayout card = Ui.row(ctx);
        card.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        card.setBackground(Ui.round(Ui.CARD, 10));
        LinearLayout left = Ui.col(ctx);
        left.addView(Ui.text(ctx, tier.optString("label"), 13.5f, Ui.MID, true));
        if (!tier.optString("sub").isEmpty()) left.addView(Ui.text(ctx, tier.optString("sub"), 11.5f, Ui.TX2, false));
        org.json.JSONArray cu = tier.optJSONArray("cu");
        if (cu != null) {
            Widgets.Flow f = new Widgets.Flow(ctx, 2, 2);
            for (int i = 0; i < cu.length(); i++) {
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
                ic.es.add(Widgets.unitEntry(data, cu.optString(i), null, null, null));
                f.addView(ic);
            }
            left.addView(f, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }
        card.addView(left, new LinearLayout.LayoutParams(Ui.dp(widthDp >= 520 ? 150 : 108), -2));
        LinearLayout right = Ui.col(ctx);
        org.json.JSONArray rows = tier.optJSONArray("rows");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            org.json.JSONObject row = rows.optJSONObject(i);
            LinearLayout line = Ui.row(ctx);
            line.setGravity(Gravity.CENTER_VERTICAL);
            String head = row.has("p") ? pctLabel(row.optDouble("p")) : row.optString("label");
            if (!head.isEmpty()) {
                TextView h = Ui.line(ctx, head, 12, row.has("p") ? Ui.AC : Ui.TX2, true);
                h.setMinWidth(Ui.dp(row.has("p") ? 46 : 0));
                h.setPadding(0, 0, Ui.dp(6), 0);
                line.addView(h);
            }
            Widgets.Flow f = new Widgets.Flow(ctx, 5, 4);
            org.json.JSONArray r = row.optJSONArray("r");
            for (int j = 0; r != null && j < r.length(); j++) f.addView(rewardChip(r.optJSONObject(j)));
            line.addView(f, Ui.lpw(0, -2, 1));
            right.addView(line, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : 4, 0, 0));
            if (!row.optString("note").isEmpty()) {
                TextView n = Ui.text(ctx, "※ " + row.optString("note"), 11, Ui.TX2, false);
                n.setPadding(Ui.dp(52), Ui.dp(2), 0, 0);
                right.addView(n);
            }
        }
        card.addView(right, Ui.lpw(0, -2, 1));
        return card;
    }

    private static String pctLabel(double p) {
        double x = p * 100;
        if (Math.abs(x - Math.round(x)) < 0.05) return Math.round(x) + "%";
        if (Math.abs(x - 33.3) < 0.1) return "33.3%";
        return String.format(java.util.Locale.ROOT, "%.1f%%", x);
    }

    /** 보상 한 칸: 아이콘 + 이름 (+ ×개수) */
    private View rewardChip(org.json.JSONObject o) {
        LinearLayout c = Ui.row(ctx);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        c.setBackground(Ui.round(Ui.BG2, 7));
        int n = o.optInt("n", 1);
        String name;
        if (o.has("g")) {
            name = o.optInt("g") + " 골드";
            TextView t = Ui.line(ctx, "● " + name, 12, Ui.MID, true);
            t.setPadding(Ui.dp(5), Ui.dp(2), 0, Ui.dp(2));
            c.addView(t);
            return c;
        }
        Widgets.IconRow ic = null;
        if (o.has("i")) {
            ic = new Widgets.IconRow(ctx, 22, false); ic.es.add(Widgets.itemEntry(data, o.optString("i"), null));
            name = itemName(o.optString("i"));
        } else if (o.has("u")) {
            ic = new Widgets.IconRow(ctx, 22, false); ic.es.add(Widgets.unitEntry(data, o.optString("u"), null, null, null));
            Data.Unit du = data.units.get(o.optString("u"));
            name = du == null ? o.optString("u") : du.name;
        } else name = o.optString("t");
        if (ic != null) c.addView(ic);
        TextView t = Ui.line(ctx, name + (n > 1 ? " ×" + n : ""), 12, Ui.TX, false);
        t.setPadding(Ui.dp(ic == null ? 5 : 4), Ui.dp(2), 0, Ui.dp(2));
        c.addView(t);
        org.json.JSONArray of = o.optJSONArray("of");
        if (of != null) {
            Widgets.IconRow us = new Widgets.IconRow(ctx, 20, false);
            for (int i = 0; i < of.length(); i++) us.es.add(Widgets.unitEntry(data, of.optString(i), null, null, null));
            TextView ch = Ui.line(ctx, " 중", 11, Ui.TX2, false);
            c.addView(us, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
            c.addView(ch);
        }
        return c;
    }

    private void renderUnits(LinearLayout v) {
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(4));
        top.addView(nameFilter("챔피언 이름 검색 (초성 OK)"));
        String[][] costs = {{"0", "전체"}, {"1", "1코"}, {"2", "2코"}, {"3", "3코"}, {"4", "4코"}, {"5", "5코"}};
        top.addView(hscroll(chipRow(costs, String.valueOf(Prefs.unitCost), i -> Prefs.unitCost = Integer.parseInt(costs[i][0]))), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        v.addView(top);
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = Ui.col(ctx);
        body.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(10));
        sv.addView(body);
        tierRefresh = () -> {
            body.removeAllViews();
            List<String> us = new ArrayList<>(data.unitInfo.keySet());
            Collections.sort(us, (x, y) -> {
                Data.Unit ux = data.units.get(x), uy = data.units.get(y);
                int cx = ux == null ? 0 : ux.cost, cy = uy == null ? 0 : uy.cost;
                return cx != cy ? cx - cy : unitName(x).compareTo(unitName(y));
            });
            int lastCost = -1, shown = 0;
            Widgets.Flow fl = null;
            for (String u : us) {
                Data.Unit du = data.units.get(u);
                if (du == null || (Prefs.unitCost != 0 && du.cost != Prefs.unitCost) || !nameMatch(du.name)) continue;
                if (du.cost != lastCost) {
                    lastCost = du.cost;
                    TextView h = Ui.line(ctx, du.cost + "코스트", 12, Ui.costColor(du.cost), true);
                    h.setPadding(0, Ui.dp(shown == 0 ? 2 : 10), 0, Ui.dp(4));
                    body.addView(h);
                    fl = new Widgets.Flow(ctx, 6, 6);
                    body.addView(fl);
                }
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 38, true);
                ic.es.add(Widgets.unitEntry(data, u, null, null, null));
                ic.setOnClickListener(x -> openUnit(u));
                fl.addView(ic);
                shown++;
            }
            if (shown == 0) body.addView(note("조건에 맞는 챔피언이 없습니다."));
        };
        tierRefresh.run();
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    private void renderUnit() {
        String u = Prefs.unitPick;
        Data.Unit du = data.units.get(u);
        Data.UnitInfo ui = data.unitInfo.get(u);
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> { Prefs.screen = Prefs.unitBack; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 34, false);
        ic.es.add(Widgets.unitEntry(data, u, null, null, null));
        h.addView(ic);
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(ctx, du.name, 16, Ui.TX, true));
        StringBuilder tr = new StringBuilder(du.cost + "코스트");
        for (String t : du.traits) { Data.Trait dt = data.traits.get(t); if (dt != null) tr.append(" · ").append(dt.name); }
        TextView tt = Ui.line(ctx, tr, 11, Ui.TX2, false);
        tt.setPadding(0, Ui.dp(3), 0, 0);
        nc.addView(tt);
        h.addView(nc, Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        LinearLayout b = bodyCol();
        if (du.unlock != null) {
            LinearLayout uc = card(b, "해금 조건", null);
            TextView ut = Ui.text(ctx, unlockText(du), 13, Ui.TX, false);
            uc.addView(ut);
        }
        if (ui != null) {
            b.addView(statStrip(new String[][]{{Ui.f2(ui.avg), "평균 등수"}, {Ui.pct(ui.pick), "게임당 등장"}, {String.format(Locale.ROOT, "%,d", ui.n), "분석 판수"}},
                    new int[]{Ui.avgColor(ui.avg), Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
            LinearLayout bc = card(b, "삼신기", "많이 쓰는 아이템 3개 조합 · 오른쪽 = 평균 등수");
            if (ui.builds.length == 0) bc.addView(note("아이템 3개 조합 통계가 아직 부족합니다."));
            int total = 0;
            for (Data.Build bd : ui.builds) total += bd.n;
            for (int i = 0; i < ui.builds.length; i++) {
                Data.Build bd = ui.builds[i];
                LinearLayout r = Ui.row(ctx);
                r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
                if (i == 0) r.setBackground(Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8));
                // 아이콘 + 아래에 아이템 이름 전체 (아이콘 밑 이름은 잘려서 한 줄로 따로 표시)
                LinearLayout lc = Ui.col(ctx);
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 30, false);
                ir.pick = this::itemPop;
                StringBuilder names = new StringBuilder();
                for (String it : bd.items) { ir.es.add(Widgets.itemEntry(data, it, null)); names.append(names.length() > 0 ? " · " : "").append(itemName(it)); }
                lc.addView(ir);
                TextView nm = Ui.text(ctx, names, 11, Ui.TX2, false);
                nm.setPadding(0, Ui.dp(3), 0, 0);
                lc.addView(nm);
                r.addView(lc, Ui.lpw(0, -2, 1));
                LinearLayout st = Ui.col(ctx);
                st.setGravity(Gravity.END);
                TextView a1 = Ui.line(ctx, Ui.f2(bd.avg), 16, Ui.avgColor(bd.avg), true);
                a1.setGravity(Gravity.END);
                st.addView(a1);
                TextView a2 = Ui.line(ctx, String.format(Locale.ROOT, "%,d판", bd.n), 10.5f, Ui.TX3, false);
                a2.setGravity(Gravity.END);
                st.addView(a2);
                r.addView(st);
                bc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4));
            }
            if (ui.single != null && ui.single.length > 0) {
                LinearLayout ic2 = card(b, "아이템 하나씩 보기", "왼쪽일수록 많이 씀 · 숫자 = 평균 등수");
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 34, true);
                for (Data.Build bd : ui.single) { Widgets.IconRow.E e = Widgets.itemEntry(data, bd.items[0], Ui.f2(bd.avg)); e.subColor = Ui.avgColor(bd.avg); ir.es.add(e); }
                ir.pick = this::itemPop;
                ic2.addView(ir);
            } else if (ui.items.length > 0) {
                LinearLayout ic2 = card(b, "자주 드는 아이템", "왼쪽일수록 많이 씀");
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 30, true);
                for (String it : ui.items) ir.es.add(Widgets.itemEntry(data, it, null));
                ic2.addView(ir);
            }
        }
        // 이 챔피언을 쓰는 덱
        List<Data.Comp> cs = new ArrayList<>();
        for (Data.Comp c : data.comps) if (Arrays.asList(c.units).contains(u)) cs.add(c);
        Collections.sort(cs, (x, y) -> Float.compare(x.avg, y.avg));
        LinearLayout dc = card(b, "이 챔피언을 쓰는 덱", cs.size() + "개 · 누르면 이동");
        if (cs.isEmpty()) dc.addView(note("메타 덱의 최종 구성에 들어가지 않는 챔피언입니다."));
        Set<String> hl = new HashSet<>(Collections.singletonList(u));
        for (Data.Comp c : cs) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
            r.setBackground(Ui.round(Ui.BG2, 8));
            r.addView(Ui.badge(ctx, c.tier));
            LinearLayout mc = Ui.col(ctx);
            mc.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
            mc.addView(Ui.line(ctx, c.name, 13, Ui.TX, true));
            Widgets.IconRow ur = new Widgets.IconRow(ctx, 24, false);
            ur.oneLine = true;
            for (String x : c.units) ur.es.add(Widgets.unitEntry(data, x, starSet(c), null, hl));
            mc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            r.addView(mc, Ui.lpw(0, -2, 1));
            r.addView(Ui.line(ctx, Ui.f2(c.avg), 15, Ui.avgColor(c.avg), true));
            r.setOnClickListener(x -> openComp(c.id));
            dc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 5));
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    private boolean collabGrid = false; // 콜라보 챔피언 고르기 판을 펼쳤는지

    private View collabCell(String u) {
        boolean on = Prefs.collabPick.contains(u);
        LinearLayout cell = Ui.col(ctx);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, Ui.dp(5), 0, Ui.dp(4));
        if (on) cell.setBackground(Ui.round((COLLAB & 0x00FFFFFF) | 0x2E000000, 9));
        Widgets.IconRow ic = new Widgets.IconRow(ctx, 38, true);
        Widgets.IconRow.E e = Widgets.unitEntry(data, u, null, null, null);
        if (on) { e.hl = true; e.hlColor = COLLAB; }
        ic.es.add(e);
        cell.addView(ic);
        cell.setOnClickListener(x -> { if (!Prefs.collabPick.remove(u)) Prefs.collabPick.add(u); render(); }); // 스크롤 위치는 그대로
        return cell;
    }

    static final int COLLAB = 0xFFFF5FA2; // 콜라보 유닛 표시색 (유닛 가격 색과 겹치지 않는 분홍)

    private void renderCollabList(LinearLayout v) {
        // 내 게임의 콜라보 챔피언을 고르면 그 챔피언이 들어간 묶음만 보여줌 (여러 명 선택 가능)
        List<String> champs = new ArrayList<>();
        for (Data.Collab c : data.collabs) for (String u : c.units) if (!champs.contains(u)) champs.add(u);
        Collections.sort(champs, (x, y) -> {
            Data.Unit ux = data.units.get(x), uy = data.units.get(y);
            int cx = ux == null ? 0 : ux.cost, cy = uy == null ? 0 : uy.cost;
            return cx != cy ? cx - cy : unitName(x).compareTo(unitName(y));
        });
        // 고른 챔피언이 있으면: 고른 챔피언과 같은 묶음에 들어가는 챔피언만 남김 (고른 챔피언은 맨 앞)
        if (!Prefs.collabPick.isEmpty()) {
            Set<String> ok = new HashSet<>();
            for (Data.Collab c : data.collabs) if (Arrays.asList(c.units).containsAll(Prefs.collabPick)) ok.addAll(Arrays.asList(c.units));
            List<String> kept = new ArrayList<>();
            for (String u : champs) if (Prefs.collabPick.contains(u)) kept.add(u);
            for (String u : champs) if (!Prefs.collabPick.contains(u) && ok.contains(u)) kept.add(u);
            champs = kept;
        }
        // 고르기 판은 목록 머리에 넣어 목록과 함께 스크롤 (판이 커져도 목록이 좁아지지 않음)
        LinearLayout top = Ui.col(ctx);
        top.setPadding(Ui.dp(2), 0, Ui.dp(2), Ui.dp(6));
        LinearLayout hr = Ui.row(ctx);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        hr.setPadding(Ui.dp(2), 0, 0, Ui.dp(2));
        hr.addView(Ui.line(ctx, Prefs.collabPick.isEmpty() ? "내 게임의 콜라보 챔피언 고르기" : "고른 챔피언 " + Prefs.collabPick.size() + "명", 12.5f, Ui.TX, true), Ui.lpw(0, -2, 1));
        TextView tog = Ui.line(ctx, collabGrid ? "접기 ▴" : "전체 보기 ▾", 12, Ui.TX2, true);
        tog.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(6), Ui.dp(6));
        tog.setOnClickListener(x -> { collabGrid = !collabGrid; Prefs.listPos = 0; Prefs.listTop = 0; render(); });
        if (!Prefs.collabPick.isEmpty()) {
            TextView clr = Ui.line(ctx, "선택 해제", 12, Ui.AC, true);
            clr.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(6), Ui.dp(6));
            clr.setOnClickListener(x -> { Prefs.collabPick.clear(); Prefs.listPos = 0; Prefs.listTop = 0; render(); });
            hr.addView(clr);
        }
        hr.addView(tog);
        top.addView(hr);
        // 같은 너비 칸으로 채운 격자: 칸 전체가 눌리는 곳이라 손가락으로 누르기 쉬움
        if (collabGrid) {
            int cols = Math.max(5, Math.min(10, (widthDp - 20) / 58));
            LinearLayout grid = Ui.col(ctx);
            LinearLayout rowL = null;
            for (int i = 0; i < champs.size(); i++) {
                if (i % cols == 0) { rowL = Ui.row(ctx); grid.addView(rowL, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 4)); }
                rowL.addView(collabCell(champs.get(i)), Ui.margins(Ui.lpw(0, -2, 1), 2, 0, 2, 0));
            }
            if (rowL != null) for (int k = champs.size() % cols; k > 0 && k < cols; k++) rowL.addView(new View(ctx), Ui.margins(Ui.lpw(0, 1, 1), 2, 0, 2, 0));
            top.addView(grid, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        } else {
            // 접힌 상태: 가로로 넘기는 한 줄. 고른 챔피언을 맨 앞에
            List<String> order = new ArrayList<>();
            for (String u : champs) if (Prefs.collabPick.contains(u)) order.add(u);
            for (String u : champs) if (!Prefs.collabPick.contains(u)) order.add(u);
            LinearLayout strip = Ui.row(ctx);
            for (String u : order) strip.addView(collabCell(u), Ui.margins(Ui.lp(Ui.dp(56), -2), 0, 0, 4, 0));
            top.addView(hscroll(strip), Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        }

        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < data.collabs.size(); i++) if (Arrays.asList(data.collabs.get(i).units).containsAll(Prefs.collabPick)) rows.add(i);
        TextView cnt = Ui.line(ctx, Prefs.collabPick.isEmpty() ? "콜라보 묶음 " + rows.size() + "개" : "고른 챔피언이 모두 들어간 묶음 " + rows.size() + "개", 11.5f, Ui.TX3, false);
        cnt.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(2));
        top.addView(cnt);

        ListView lv = new ListView(ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lv.setPadding(Ui.dp(8), 0, Ui.dp(8), Ui.dp(8));
        lv.setClipToPadding(false);
        lv.addHeaderView(top, null, false);
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return data.collabs.get(rows.get(i)); }
            public long getItemId(int i) { return rows.get(i); }
            public View getView(int i, View conv, ViewGroup parent) {
                int idx = rows.get(i);
                Data.Collab c = data.collabs.get(idx);
                FrameLayout wrap = new FrameLayout(ctx);
                wrap.setPadding(0, 0, 0, Ui.dp(6));
                LinearLayout cardV = Ui.col(ctx);
                cardV.setBackground(Ui.round(Ui.CARD, 12));
                cardV.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(6));
                LinearLayout topr = Ui.row(ctx);
                topr.addView(Ui.badge(ctx, c.tier));
                LinearLayout nc = Ui.col(ctx);
                nc.setPadding(Ui.dp(9), 0, Ui.dp(6), 0);
                nc.addView(Ui.line(ctx, "콜라보 " + (idx + 1), 14, Ui.TX, true));
                TextView st = Ui.line(ctx, "활성 시 등장 " + Ui.pct(c.f) + " · " + String.format(Locale.ROOT, "%,d", c.n) + "판", 10.5f, Ui.TX2, false);
                st.setPadding(0, Ui.dp(3), 0, 0);
                nc.addView(st);
                topr.addView(nc, Ui.lpw(0, -2, 1));
                LinearLayout stc = Ui.col(ctx);
                stc.setGravity(Gravity.END);
                TextView av = Ui.line(ctx, Ui.f2(c.avg), 17, Ui.avgColor(c.avg), true);
                av.setGravity(Gravity.END);
                stc.addView(av);
                if (c.bpTop4.length > 0) {
                    TextView t4 = Ui.line(ctx, "순방 " + Ui.pct0(c.bpTop4[0]), 10.5f, Ui.TX2, false);
                    t4.setGravity(Gravity.END);
                    stc.addView(t4);
                }
                topr.addView(stc);
                cardV.addView(topr);
                Widgets.IconRow ur = Widgets.units(ctx, data, c.units, 32, true, null, null, Prefs.collabPick);
                for (Widgets.IconRow.E e : ur.es) if (e.hl) e.hlColor = COLLAB;
                cardV.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
                wrap.addView(cardV);
                return wrap;
            }
        });
        lv.setOnItemClickListener((p, x, pos, id) -> { if (pos < lv.getHeaderViewsCount()) return; Prefs.collabIdx = rows.get(pos - lv.getHeaderViewsCount()); Prefs.collabLv = -1; Prefs.screen = "collab"; render(); });
        v.addView(lv, Ui.lpw(-1, 0, 1));
        setContent(v);
        if (Prefs.listPos <= rows.size()) lv.setSelectionFromTop(Prefs.listPos, Prefs.listTop);
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView a2, int st) {}
            public void onScroll(AbsListView a2, int first, int vis, int total) { if (vis > 0) { Prefs.listPos = first; View c0 = a2.getChildAt(0); Prefs.listTop = c0 == null ? 0 : c0.getTop() - a2.getPaddingTop(); } }
        });
    }

    private void renderCollab() {
        Data.Collab c = data.collabs.get(Prefs.collabIdx);
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> { Prefs.screen = "list"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.badge(ctx, c.tier));
        TextView name = Ui.line(ctx, "콜라보 " + (Prefs.collabIdx + 1), 16, Ui.TX, true);
        name.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        h.addView(name, Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        LinearLayout b = bodyCol();
        float t4 = c.bpTop4.length > 0 ? c.bpTop4[0] : 0;
        b.addView(statStrip(new String[][]{{Ui.f2(c.avg), "평균 등수"}, {Ui.pct0(t4), "순방 확률"}, {Ui.pct(c.f), "활성 비율"}},
                new int[]{Ui.avgColor(c.avg), Ui.TX, Ui.TX}), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));

        LinearLayout cu = card(b, "콜라보 유닛", "이 묶음의 유닛이 콜라보 특성을 얻음 (분홍 테두리)");
        Widgets.IconRow cur = Widgets.units(ctx, data, c.units, 42, true, null, null, new HashSet<>(Arrays.asList(c.units)));
        for (Widgets.IconRow.E e : cur.es) e.hlColor = COLLAB;
        cu.addView(cur);

        LinearLayout bp = card(b, "몇 명 모아야 할까", null);
        for (int i = 0; i < c.bpM.length; i++) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            r.addView(Ui.line(ctx, c.bpM[i] + "명 이상", 14, Ui.TX, true), Ui.lpw(0, -2, 1));
            r.addView(Ui.line(ctx, "평균 ", 12, Ui.TX2, false));
            r.addView(Ui.line(ctx, Ui.f2(c.bpAvg[i]), 14, Ui.avgColor(c.bpAvg[i]), true));
            r.addView(Ui.line(ctx, "   순방 " + Ui.pct0(c.bpTop4[i]) + "   비율 " + Ui.pct(c.bpF[i]), 12, Ui.TX2, false));
            bp.addView(r);
        }

        if (c.lv.length > 0) {
            LinearLayout lc = card(b, "레벨별 대표 구성", "숫자 = 그 레벨에서 쓰는 비율");
            int sel = Prefs.collabLv;
            boolean ok = false;
            for (Data.CollabLv l : c.lv) if (l.lv == sel) ok = true;
            if (!ok) { sel = c.lv[0].lv; for (Data.CollabLv l : c.lv) if (l.lv == 8) sel = 8; }
            LinearLayout tabs = Ui.row(ctx);
            for (Data.CollabLv l : c.lv) {
                final int L = l.lv;
                tabs.addView(pickCard("Lv " + l.lv, "평균 " + Ui.f2(l.avg), l.lv == sel, x -> { Prefs.collabLv = L; render(); }), Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
            }
            lc.addView(hscroll(tabs));
            for (Data.CollabLv l : c.lv) {
                if (l.lv != sel) continue;
                Set<String> col = new HashSet<>(Arrays.asList(c.units));
                Widgets.IconRow r = new Widgets.IconRow(ctx, 40, true);
                for (int i = 0; i < l.u.length; i++) {
                    Widgets.IconRow.E e = Widgets.unitEntry(data, l.u[i], null, null, col);
                    if (e.hl) e.hlColor = COLLAB;
                    e.sub = Ui.pct0(l.f[i]);
                    r.es.add(e);
                }
                lc.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 10, 0, 0));
                lc.addView(note("분홍 테두리 = 콜라보 유닛 · " + String.format(Locale.ROOT, "%,d", l.n) + "판 기준"));
            }
        }

        LinearLayout pc = card(b, "함께 많이 쓰는 유닛", "위: 채용률 · 아래: 평균 등수");
        Set<String> col = new HashSet<>(Arrays.asList(c.units));
        Widgets.IconRow pr = new Widgets.IconRow(ctx, 38, true);
        for (Data.Stat s : c.play) {
            Widgets.IconRow.E e = Widgets.unitEntry(data, s.api, null, null, col);
            if (e.hl) e.hlColor = COLLAB;
            e.label = Ui.pct0(s.p);
            e.sub = Ui.f2(s.avg);
            e.subColor = Ui.avgColor(s.avg);
            pr.es.add(e);
        }
        pc.addView(pr);

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    // ================= 상세 화면 =================

    private void openComp(String id) {
        if (!id.equals(Prefs.compId)) { Prefs.level = "early"; Prefs.tab = "options"; Prefs.boardPick = -1; Prefs.embPick = null; }
        Prefs.compId = id;
        Prefs.screen = "detail";
        render();
    }

    /** 작은 통계 칸 (큰 숫자 + 설명) */
    private View statMini(String big, String small, int color) {
        LinearLayout c = Ui.col(ctx);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Ui.line(ctx, big, 14.5f, color, true);
        TextView s = Ui.line(ctx, small, 10, Ui.TX2, false);
        s.setPadding(0, Ui.dp(2), 0, 0);
        c.addView(a); c.addView(s);
        c.setPadding(Ui.dp(6), 0, Ui.dp(6), 0);
        return c;
    }

    private void renderDetail() {
        Data.Comp c = data.byId.get(Prefs.compId);
        Set<String> stars = starSet(c);
        boolean wide = widthDp >= 460;
        LinearLayout v = Ui.col(ctx);

        // 머리줄: ‹ [S] 이름·태그 … 고정 · 팀코드 · ✕
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> { Prefs.screen = "list"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.badge(ctx, c.tier));
        LinearLayout nc = Ui.col(ctx);
        nc.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        nc.addView(Ui.line(ctx, c.name, 15, Ui.TX, true));
        LinearLayout tags = Ui.row(ctx);
        tags.setPadding(0, Ui.dp(3), 0, 0);
        tags.addView(Ui.tag(ctx, Ui.levelling(c.lvl), Ui.AC), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        tags.addView(Ui.tag(ctx, Ui.diff(c.diff), Ui.diffColor(c.diff)), Ui.margins(Ui.lp(-2, -2), 0, 0, 4, 0));
        if (c.situ) { View key = situKey(c, 18, true); tags.addView(key != null ? key : Ui.tag(ctx, "상황별", Ui.TX2)); }
        if (shortH()) {
            TextView sm = Ui.line(ctx, "평균 " + Ui.f2(c.avg) + " · 순방 " + Ui.pct0(c.top4) + " · 1등 " + Ui.pct(c.win), 11.5f, Ui.TX2, false);
            tags.addView(sm, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        }
        nc.addView(hscroll(tags));
        h.addView(nc, Ui.lpw(0, -2, 1));
        boolean pinned = Prefs.pins.contains(c.id);
        TextView pin = pinned ? Ui.primary(ctx, "📌 고정됨") : Ui.button(ctx, "📌 고정");
        pin.setOnClickListener(x -> { Prefs.togglePin(c.id); render(); });
        h.addView(pin, Ui.margins(Ui.lp(-2, -2), 0, 0, 6, 0));
        TextView code = Ui.primary(ctx, "📋 팀코드");
        code.setOnClickListener(x -> {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("TFT team code", c.code));
            code.setText("✓ 복사됨");
            toast("팀 코드를 복사했습니다. 게임 팀 플래너에 붙여넣으세요");
        });
        h.addView(code, Ui.margins(Ui.lp(-2, -2), 0, 0, 8, 0));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);

        // 최종 덱 (별·아이템 포함) + 통계
        LinearLayout deck = wide ? Ui.row(ctx) : Ui.col(ctx);
        deck.setPadding(Ui.dp(10), 0, Ui.dp(10), Ui.dp(6));
        Widgets.IconRow deckRow = Widgets.units(ctx, data, c.units, 30, true, stars, c, null);
        deckRow.pick = this::openUnit;
        deck.addView(deckRow, wide ? Ui.lpw(0, -2, 1) : Ui.lp(-1, -2));
        LinearLayout st = Ui.row(ctx);
        st.addView(statMini(Ui.f2(c.avg), "평균 등수", Ui.avgColor(c.avg)));
        st.addView(statMini(Ui.f2(c.pick), "선택률", Ui.TX));
        st.addView(statMini(Ui.pct(c.win), "승률", Ui.TX));
        st.addView(statMini(Ui.pct(c.top4), "순방 확률", Ui.TX));
        deck.addView(st, wide ? Ui.lp(-2, -2) : Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 0));
        if (!shortH()) v.addView(deck); // 낮은 화면: 선택지 탭 목록 맨 위에 넣음 (tabOptions)

        // 탭 (밑줄 강조)
        LinearLayout tabs = Ui.row(ctx);
        tabs.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        String[][] ts = {{"options", "선택지 & 빠른 시작"}, {"items", "유닛 & 아이템"}, {"traits", "특성 & 통계"},
                {"pro", "증강 · 해금 · 팁"}, {"counters", "카운터"}};
        boolean valid = false;
        for (String[] t : ts) if (t[0].equals(Prefs.tab)) valid = true;
        if (!valid) Prefs.tab = "options";
        for (String[] t : ts) {
            boolean on = t[0].equals(Prefs.tab);
            TextView tv = Ui.line(ctx, t[1], 12.5f, on ? Ui.AC : Ui.TX2, on);
            tv.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(10), Ui.dp(9));
            if (on) tv.setBackground(Ui.underline(Ui.AC));
            tv.setOnClickListener(x -> { Prefs.tab = t[0]; Prefs.boardPick = -1; render(); });
            tabs.addView(tv);
        }
        v.addView(hscroll(tabs));
        v.addView(Ui.divider(ctx));

        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setFillViewport(true);
        View body;
        switch (Prefs.tab) {
            case "items": body = tabItems(c); break;
            case "traits": body = tabTraits(c); break;
            case "pro": body = tabPro(c); break;
            case "counters": body = tabCounters(c); break;
            default: body = tabOptions(c);
        }
        if ("options".equals(Prefs.tab)) v.addView(body, Ui.lpw(-1, 0, 1)); // 선택지 탭은 안에서 따로 스크롤 (배치 고정)
        else { sv.addView(body); v.addView(sv, Ui.lpw(-1, 0, 1)); }
        setContent(v);
    }

    // 선택지 탭 왼쪽 목록의 스크롤 위치 (선택을 바꿔 다시 그려도 그 자리에 머물게)
    private String optScrollKey = "";
    private int optScrollY = 0;

    private ScrollView keptScroll(View content, String key) {
        ScrollView sv = new ScrollView(ctx);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        if (!key.equals(optScrollKey)) { optScrollKey = key; optScrollY = 0; }
        int y = optScrollY;
        if (y > 0) sv.post(() -> sv.scrollTo(0, y));
        sv.setOnScrollChangeListener((vv, x, ny, ox, oy) -> optScrollY = ny);
        return sv;
    }

    private View levelUpRow(Data.Comp c) {
        LinearLayout lvl = Ui.row(ctx);
        lvl.setBaselineAligned(false); lvl.setGravity(Gravity.TOP); // ↻ 기호는 다른 글꼴이라 줄 높이가 달라서, 칸을 위에 맞춤
        for (int i = 0; i < c.levelUpLv.length; i++) {
            int L = c.levelUpLv[i];
            LinearLayout cell = Ui.col(ctx);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView lt = Ui.line(ctx, "Lv " + L, 10.5f, Ui.TX2, true);
            cell.addView(lt);
            TextView at = Ui.line(ctx, c.levelUpAt[i], 12.5f, Ui.AC, true);
            at.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            cell.addView(at);
            Float rr = c.rerolls.get(L);
            String rs = rr == null || rr < 0.5f ? "-" : "↻" + Math.round(rr) + "회"; // 그 레벨에서 한 판에 리롤한 평균 횟수
            boolean hot = rr != null && rr >= 10;
            cell.addView(Ui.line(ctx, rs, 11.5f, hot ? 0xFFFF9E45 : Ui.TX2, true));
            lvl.addView(cell, Ui.lpw(0, -2, 1));
        }
        return lvl;
    }

    /** 초밥집: 필요한 재료 아이템과 개수 */
    private View carouselRow(Data.Comp c, float size) {
        Widgets.IconRow car = new Widgets.IconRow(ctx, size, false);
        for (Data.ItemP p : c.carousel) car.es.add(Widgets.itemEntry(data, p.item, "×" + Math.max(1, Math.round(p.p))));
        car.pick = this::itemPop;
        return car;
    }

    /** 레벨 탭: 위 "레벨 8", 아래 "40.0%" (그 레벨로 끝낸 비율). 선택되면 파란 글씨 + 밑줄 */
    private View levelTab(String big, String small, boolean on, View.OnClickListener l) {
        LinearLayout t = Ui.col(ctx);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(Ui.dp(7), Ui.dp(5), Ui.dp(7), Ui.dp(8));
        t.addView(Ui.line(ctx, big, 12.5f, on ? Ui.AC : Ui.TX, true));
        if (small != null) {
            TextView s = Ui.line(ctx, small, 10, on ? Ui.AC : Ui.TX3, false);
            s.setPadding(0, Ui.dp(2), 0, 0);
            t.addView(s);
        }
        if (on) t.setBackground(Ui.underline(Ui.AC));
        t.setOnClickListener(l);
        return t;
    }

    private View smallTitle(String s) {
        TextView t = Ui.line(ctx, s, 11.5f, Ui.TX2, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(8), 0, Ui.dp(4));
        return t;
    }

    // ---- 선택지 & 빠른 시작 ----

    private View tabOptions(Data.Comp c) {
        Set<String> stars = starSet(c);
        boolean wide = widthDp >= 460;
        LinearLayout two = wide ? Ui.row(ctx) : Ui.col(ctx);
        two.setGravity(Gravity.TOP);
        two.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(6), 0);
        LinearLayout leftHead = Ui.col(ctx); // 레벨 탭 (고정)
        LinearLayout left = Ui.col(ctx);     // 조합 목록 (스크롤)
        left.setPadding(0, 0, 0, Ui.dp(6));

        LinearLayout lv = Ui.row(ctx);
        List<String[]> lvTabs = new ArrayList<>();
        lvTabs.add(new String[]{"early", "초반", null});
        for (int L : c.options.keySet()) {
            if (L > 10) continue; // 10레벨까지만
            String pct = "-";
            for (int i = 0; i < c.finalLv.length; i++) if (c.finalLv[i] == L) pct = Ui.pct(c.finalPct[i]);
            lvTabs.add(new String[]{String.valueOf(L), "Lv " + L, pct});
        }
        lvTabs.add(new String[]{"custom", "✦ 사용자 지정", null});
        boolean valid = false;
        for (String[] t : lvTabs) if (t[0].equals(Prefs.level)) valid = true;
        if (!valid) Prefs.level = "early";
        for (String[] t : lvTabs)
            lv.addView(levelTab(t[1], t[2], t[0].equals(Prefs.level), x -> { Prefs.level = t[0]; Prefs.boardPick = -1; render(); }));
        leftHead.addView(hscroll(lv));
        leftHead.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 0, 0, 4));

        if (shortH() && !"custom".equals(Prefs.level)) {
            // 가로로 든 휴대폰: 위쪽 덱 줄이 없으므로 추천 아이템을 목록 맨 위에 보여 줌
            left.addView(Ui.line(ctx, "최종 덱 · 추천 아이템", 11.5f, Ui.TX, true), Ui.margins(Ui.lp(-1, -2), 6, 2, 0, 2));
            Widgets.IconRow dr = Widgets.units(ctx, data, c.units, 30, true, stars, c, null);
            dr.pick = this::openUnit;
            left.addView(dr, Ui.margins(Ui.lp(-1, -2), 6, 0, 6, 6));
        }
        if (!"custom".equals(Prefs.level)) { View er = embRecommend(c); if (er != null) left.addView(er); }

        String[] boardUnits = c.units;
        if ("early".equals(Prefs.level)) {
            int idx = 0;
            for (Map.Entry<Integer, Data.Early[]> e : c.early.entrySet()) {
                if (e.getValue().length == 0) continue;
                Data.Early best = e.getValue()[0];
                final int myIdx = idx;
                boolean on = Prefs.boardPick == idx;
                LinearLayout r = optionRow("레벨 " + e.getKey(), Widgets.units(ctx, data, best.u, 28, true, stars, null, null),
                        Ui.pct(best.win), "라운드 승률", on, Ui.TX);
                r.setOnClickListener(x -> { Prefs.boardPick = myIdx; render(); });
                left.addView(r);
                if (on) boardUnits = best.u;
                idx++;
            }
            if (idx == 0) left.addView(note("초반 데이터가 없습니다."));
        } else if ("custom".equals(Prefs.level)) {
            boardUnits = customView(c, left, stars, boardUnits);
        } else {
            int L = Integer.parseInt(Prefs.level);
            Data.Opt[] os = c.options.get(L);
            if (os != null) for (int i = 0; i < os.length && i < 6; i++) {
                Data.Opt o = os[i];
                final int k = i;
                boolean on = Prefs.boardPick == i || (Prefs.boardPick < 0 && i == 0);
                Widgets.IconRow ur = Widgets.units(ctx, data, o.u, 28, true, stars, null, null);
                StringBuilder title = new StringBuilder();
                for (String t : o.e) { // 상징을 낀 구성: 이름을 앞에 쓰고, 주로 드는 챔피언에 표시
                    Data.Trait dt = data.traits.get(t);
                    if (dt != null) title.append("+").append(dt.name).append(" 상징 · ");
                    markHolder(c, o, ur, t);
                }
                title.append(data.optTraits(o));
                if (Arrays.asList(o.u).contains("DA_BaronNashor19")) title.append(" · 남작은 2칸");
                LinearLayout r = optionRow(title.toString(), ur, Ui.f2(o.avg), String.format(Locale.ROOT, "%,d판", o.n), on, Ui.avgColor(o.avg));
                r.setOnClickListener(x -> { Prefs.boardPick = k; render(); });
                left.addView(r);
                if (on) boardUnits = o.u;
            }
        }

        // 배치 (고정) · 그 밖의 정보 (추천 증강 · 레벨업 · 초밥집)
        LinearLayout boardBox = Ui.col(ctx);
        boardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        boardBox.addView(smallTitle("배치"));
        boardBox.addView(boardView(boardUnits, c.pos, stars), Ui.lp(-1, -2));
        LinearLayout right = Ui.col(ctx);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        right.setPadding(0, 0, 0, Ui.dp(6));
        right.addView(smallTitle("레벨업: " + Ui.levelling(c.lvl)));
        right.addView(levelUpRow(c), Ui.lp(-1, -2));
        right.addView(smallTitle("공동 선택 우선순위"));
        right.addView(carouselRow(c, 24));
        LinkedHashSet<String> need = new LinkedHashSet<>(Arrays.asList(boardUnits));
        need.addAll(Arrays.asList(c.units));
        boolean first = true;
        for (String u : need) {
            Data.Unit du = data.units.get(u);
            if (du == null || du.unlock == null) continue;
            if (first) { right.addView(smallTitle("챔피언 해금 조건")); first = false; }
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.CENTER_VERTICAL);
            Widgets.IconRow ui1 = new Widgets.IconRow(ctx, 26, false);
            ui1.es.add(Widgets.unitEntry(data, u, null, null, null));
            r.addView(ui1);
            r.addView(Ui.text(ctx, du.name + " · " + unlockText(du), 11.5f, Ui.TX, false), Ui.margins(Ui.lpw(0, -2, 1), 7, 0, 0, 0));
            r.setOnClickListener(x -> openUnit(u));
            right.addView(r, Ui.margins(Ui.lp(-1, -2), 4, 0, 4, 5));
        }
        String[] topAugs = null;
        for (Data.Pro p : c.pro) if (p.tierLabel.length > 0 && p.tierAugs[0].length > 0) { topAugs = p.tierAugs[0]; break; }
        if (topAugs != null) {
            right.addView(smallTitle("추천 증강 (프로)"));
            Widgets.IconRow ar = new Widgets.IconRow(ctx, 26, true);
            for (String a : topAugs) {
                Data.Aug da = data.augs.get(a);
                Widgets.IconRow.E e = new Widgets.IconRow.E();
                e.b = augIcon(a); e.label = da == null ? a : da.name; e.border = da == null ? Ui.BG3 : rarityColor(da.rarity);
                ar.es.add(e);
            }
            right.addView(ar);
        }

        String key = c.id + "|" + Prefs.level + "|" + Prefs.embPick + "|" + Prefs.customLv;
        if (wide) {
            // 왼쪽: 레벨 탭 고정 + 조합 목록만 스크롤 / 오른쪽: 배치는 맨 위에 고정, 나머지는 그 아래에서 스크롤
            LinearLayout lc = Ui.col(ctx);
            lc.addView(leftHead);
            lc.addView(keptScroll(left, key), Ui.lpw(-1, 0, 1));
            two.addView(lc, Ui.margins(Ui.lpw(0, -1, 1.2f), 0, 0, 8, 0));
            View d = new View(ctx); d.setBackgroundColor(Ui.LN);
            two.addView(d, Ui.lp(Math.max(1, Ui.dp(1)), -1));
            LinearLayout rc = Ui.col(ctx);
            if (shortH()) {
                // 짧은 화면: 배치를 줄여 위에 두고, 바로 아래에 레벨업·리롤·공동 선택
                boardBox.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                rc.addView(boardBox); // 배치는 폭에 맞춘 높이만 쓰고(높이가 모자라면 배치가 알아서 작아짐), 남는 곳은 정보
                ScrollView rs = new ScrollView(ctx);
                rs.setOverScrollMode(View.OVER_SCROLL_NEVER);
                rs.setVerticalScrollBarEnabled(false);
                rs.addView(right);
                rc.addView(rs, Ui.lpw(-1, 0, 1));
            } else {
                rc.addView(boardBox);
                ScrollView rs = new ScrollView(ctx);
                rs.setOverScrollMode(View.OVER_SCROLL_NEVER);
                rs.setVerticalScrollBarEnabled(false);
                rs.addView(right);
                rc.addView(rs, Ui.lpw(-1, 0, 1));
            }
            two.addView(rc, Ui.margins(Ui.lpw(0, -1, 1), 8, 0, 0, 0));
        } else {
            // 좁은 화면: 배치와 레벨 탭을 위에 고정, 아래 조합 목록(+ 나머지 정보)만 스크롤
            two.addView(boardBox);
            two.addView(leftHead, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
            LinearLayout body = Ui.col(ctx);
            body.addView(left);
            body.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 0));
            body.addView(right);
            two.addView(keptScroll(body, key), Ui.lpw(-1, 0, 1));
        }
        return two;
    }

    /** 추천 상징: 이 조합에서 자주 쓰이고(3% 이상) 평균 등수가 좋은 상징 최대 4개. 누르면 사용자 지정 화면에서 그 상징으로 보기 */
    /** 이 상징을 낀 구성이 있는 레벨. keep 레벨에 있으면 그대로, 없으면 가장 많이 쓴 레벨 (-1 = 어디에도 없음) */
    private int embLevel(Data.Comp c, String trait, int keep) {
        int best = -1, bestN = 0;
        for (Map.Entry<Integer, Data.Opt[]> en : c.options.entrySet()) {
            int n = 0;
            for (Data.Opt o : en.getValue()) for (String t : o.e) if (t.equalsIgnoreCase(trait) && o.n >= 10) n += o.n;
            if (n > 0 && en.getKey() == keep) return keep;
            if (n > bestN) { bestN = n; best = en.getKey(); }
        }
        return best;
    }

    /** 구성을 따로 모을 수 없는 상징: 이유와, 이 덱에서 누가 들었을 때 어땠는지를 보여 줌 */
    private View embHolders(Data.Comp c, String trait, Data.Trait dt) {
        LinearLayout b = Ui.col(ctx);
        String name = dt == null ? "이" : dt.name;
        b.addView(note(dt != null && dt.byStar
                ? name + " 특성은 챔피언 수가 아니라 별 레벨 합으로 켜집니다. 상징을 낀 판과 3성이 많은 판을 기록에서 구분할 수 없어, 구성 대신 상징을 든 챔피언별 성적을 보여 드립니다."
                : name + " 상징을 낀 구성은 기록이 적어서, 상징을 든 챔피언별 성적을 보여 드립니다."), Ui.margins(Ui.lp(-1, -2), 4, 0, 4, 6));
        for (Data.Emb e : c.embl) {
            if (!trait.equalsIgnoreCase(e.trait)) continue;
            for (Data.Stat h : e.holders) {
                if (!data.units.containsKey(h.api)) continue;
                LinearLayout r = Ui.row(ctx);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(Ui.dp(6), Ui.dp(4), Ui.dp(8), Ui.dp(4));
                r.setBackground(Ui.round(Ui.BG2, 8));
                Widgets.IconRow ic = new Widgets.IconRow(ctx, 30, false);
                Widgets.IconRow.E en = Widgets.unitEntry(data, h.api, null, null, null);
                en.badge = Icons.get('t', e.trait);
                ic.es.add(en);
                r.addView(ic);
                r.addView(Ui.line(ctx, unitName(h.api), 13, Ui.TX, true), Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                r.addView(Ui.line(ctx, "사용 " + Ui.pct0(h.p), 11, Ui.TX2, false), Ui.margins(Ui.lp(-2, -2), 0, 0, 10, 0));
                r.addView(Ui.line(ctx, "평균 " + Ui.f2(h.avg), 13, Ui.avgColor(h.avg), true));
                r.setOnClickListener(x -> openUnit(h.api));
                b.addView(r, Ui.margins(Ui.lp(-1, -2), 2, 0, 2, 4));
            }
            if (data.items.containsKey(e.item)) {
                TextView how = Ui.button(ctx, "상징 조합법 보기");
                how.setOnClickListener(x -> itemPop(e.item));
                b.addView(how, Ui.margins(Ui.lp(-2, -2), 2, 4, 0, 4));
            }
        }
        return b;
    }

    private View embRecommend(Data.Comp c) {
        if (c.embl == null || c.embl.length == 0) return null;
        List<Data.Emb> list = new ArrayList<>();
        for (Data.Emb e : c.embl) if (e.trait != null && e.p >= 0.03f && e.n >= 100) list.add(e);
        if (list.isEmpty()) return null;
        Collections.sort(list, (a, b) -> Float.compare(a.avg, b.avg));
        LinearLayout box = Ui.col(ctx);
        box.setPadding(Ui.dp(4), Ui.dp(2), Ui.dp(4), Ui.dp(8));
        LinearLayout hd = Ui.row(ctx);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Ui.line(ctx, "추천 상징", 12, Ui.TX, true));
        hd.addView(Ui.line(ctx, "  평균 등수 · 누르면 상징 낀 구성 보기", 10.5f, Ui.TX3, false));
        box.addView(hd);
        LinearLayout row = Ui.row(ctx);
        for (int i = 0; i < list.size() && i < 4; i++) {
            Data.Emb e = list.get(i);
            LinearLayout cell = Ui.row(ctx);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(10), Ui.dp(5));
            cell.setBackground(Ui.round(Ui.BG2, 8));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 26, false);
            ic.es.add(Widgets.itemEntry(data, e.item, null));
            cell.addView(ic);
            LinearLayout tx = Ui.col(ctx);
            tx.setPadding(Ui.dp(6), 0, 0, 0);
            Data.Trait dt = data.traits.get(e.trait);
            tx.addView(Ui.line(ctx, dt == null ? e.trait : dt.name, 11.5f, Ui.TX, true));
            String holder = e.holders != null && e.holders.length > 0 ? " · " + unitName(e.holders[0].api) : "";
            TextView sub = Ui.line(ctx, Ui.f2(e.avg) + holder, 11, Ui.avgColor(e.avg), false);
            tx.addView(sub);
            cell.addView(tx);
            cell.setOnClickListener(x -> {
                int L = embLevel(c, e.trait, -1);
                if (L > 0) Prefs.customLv = L;
                Prefs.level = "custom"; Prefs.embPick = e.trait; Prefs.boardPick = -1; render();
            });
            row.addView(cell, Ui.margins(Ui.lp(-2, -2), 0, 6, 6, 0));
        }
        box.addView(hscroll(row));
        return box;
    }

    private LinearLayout optionRow(String title, View units, String big, String small, boolean on, int bigColor) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(Ui.dp(6), Ui.dp(5), Ui.dp(6), Ui.dp(5));
        r.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 8) : null);
        LinearLayout l = Ui.col(ctx);
        if (title != null && !title.isEmpty()) l.addView(Ui.line(ctx, title, 11.5f, on ? Ui.AC : Ui.TX, true));
        l.addView(units, Ui.margins(Ui.lp(-1, -2), 0, 4, 0, 0));
        r.addView(l, Ui.lpw(0, -2, 1));
        LinearLayout s = Ui.col(ctx);
        s.setGravity(Gravity.END);
        TextView bt = Ui.line(ctx, big, 16, bigColor, true);
        bt.setGravity(Gravity.END);
        s.addView(bt);
        TextView st = Ui.line(ctx, small, 10, Ui.TX3, false);
        st.setGravity(Gravity.END);
        st.setPadding(0, Ui.dp(2), 0, 0);
        s.addView(st);
        r.addView(s, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        // 줄 사이 간격을 주려고 한 겹 감쌈. 누르기는 바깥 겹에서 받음
        LinearLayout wrap = Ui.col(ctx);
        wrap.addView(r);
        wrap.setPadding(0, 0, 0, Ui.dp(3));
        return wrap;
    }

    /**
     * 사용자 지정: 레벨과 +1 특성(상징)을 고르면
     * 그 상징을 낀 변형만 평균 등수순으로 보여줌. 상징을 든 유닛에는 특성 아이콘을 붙임.
     */
    private String[] customView(Data.Comp c, LinearLayout left, Set<String> stars, String[] boardUnits) {
        if (!c.options.containsKey(Prefs.customLv) && !c.options.isEmpty()) Prefs.customLv = c.options.containsKey(8) ? 8 : c.options.firstKey();
        LinearLayout top = Ui.row(ctx);
        top.setGravity(Gravity.TOP);
        // 왼쪽 머리칸
        LinearLayout head = Ui.col(ctx);
        head.setGravity(Gravity.END);
        String[] hl = {"+1 특성", "평균 등수", "빈도"};
        int[] hh = {26, 16, 16};
        for (int i = 0; i < 3; i++) {
            TextView t = Ui.line(ctx, hl[i], 10.5f, Ui.TX2, false);
            t.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            head.addView(t, Ui.lp(-2, Ui.dp(hh[i])));
        }
        head.setPadding(0, Ui.dp(3), Ui.dp(6), 0);
        top.addView(head);
        // 상징 특성 열
        LinearLayout cols = Ui.row(ctx);
        cols.setGravity(Gravity.TOP);
        for (Data.Emb e : c.embl) {
            if (e.trait == null) continue;
            boolean on = e.trait.equalsIgnoreCase(Prefs.embPick == null ? "" : Prefs.embPick);
            LinearLayout col = Ui.col(ctx);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(Ui.dp(4), Ui.dp(3), Ui.dp(4), Ui.dp(3));
            col.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 6) : null);
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 22, false);
            Widgets.IconRow.E en = new Widgets.IconRow.E();
            Data.Trait dt = data.traits.get(e.trait);
            en.b = Icons.get('t', e.trait); en.label = dt == null ? "" : dt.name; en.border = on ? Ui.AC : Ui.BG3;
            ic.es.add(en);
            col.addView(ic, Ui.lp(-2, Ui.dp(26)));
            TextView a = Ui.line(ctx, Ui.f2(e.avg), 11.5f, Ui.avgColor(e.avg), true);
            a.setGravity(Gravity.CENTER);
            col.addView(a, Ui.lp(-2, Ui.dp(16)));
            TextView f = Ui.line(ctx, Ui.pct(e.p), 10.5f, Ui.TX2, false);
            f.setGravity(Gravity.CENTER);
            col.addView(f, Ui.lp(-2, Ui.dp(16)));
            col.setOnClickListener(x -> { 
                Prefs.embPick = on ? null : e.trait; Prefs.boardPick = -1;
                int L = on ? -1 : embLevel(c, e.trait, Prefs.customLv);
                if (L > 0) Prefs.customLv = L;
                render();
            });
            cols.addView(col);
        }
        top.addView(hscroll(cols), Ui.lpw(0, -2, 1));
        // 오른쪽 레벨 선택
        LinearLayout lvs = Ui.col(ctx);
        for (int L : c.options.keySet()) {
            boolean on = L == Prefs.customLv;
            TextView t = Ui.line(ctx, "레벨 " + L, 10.5f, on ? Ui.AC : Ui.TX2, on);
            t.setPadding(Ui.dp(6), Ui.dp(1), Ui.dp(6), Ui.dp(1));
            t.setBackground(on ? Ui.roundStroke(Ui.AC_SOFT, Ui.AC, 4) : Ui.roundStroke(0, Ui.BG3, 4));
            t.setOnClickListener(x -> { Prefs.customLv = L; Prefs.boardPick = -1; render(); });
            lvs.addView(t, Ui.margins(Ui.lp(-2, -2), 0, 0, 0, 3));
        }
        top.addView(lvs, Ui.margins(Ui.lp(-2, -2), 6, 0, 0, 0));
        left.addView(top, Ui.margins(Ui.lp(-1, -2), 0, 2, 0, 6));

        Data.Opt[] os = c.options.get(Prefs.customLv);
        if (os == null) { left.addView(note("이 레벨의 데이터가 없습니다.")); return boardUnits; }
        String pick = Prefs.embPick;
        List<Data.Opt> res = new ArrayList<>();
        for (Data.Opt o : os) {
            if (o.n < 10) continue;
            if (pick != null) { boolean has = false; for (String t : o.e) if (t.equalsIgnoreCase(pick)) has = true; if (!has) continue; }
            res.add(o);
        }
        Collections.sort(res, (a, b) -> Float.compare(a.avg, b.avg));
        // 상징을 주로 드는 유닛 (이 덱 기준)
        List<String> holders = new ArrayList<>();
        if (pick != null) for (Data.Emb e : c.embl) if (pick.equalsIgnoreCase(e.trait)) for (Data.Stat s : e.holders) holders.add(s.api);
        if (pick == null && !res.isEmpty()) left.addView(note("위에서 상징 특성을 누르면 그 상징을 낀 덱만 보입니다."), Ui.margins(Ui.lp(-1, -2), 2, 0, 0, 4));
        for (int i = 0; i < Math.min(8, res.size()); i++) {
            Data.Opt o = res.get(i);
            final int k = i;
            boolean on = Prefs.boardPick == i || (Prefs.boardPick < 0 && i == 0);
            Widgets.IconRow ur = Widgets.units(ctx, data, o.u, 28, true, stars, null, null);
            if (pick != null) {
                String holder = null;
                for (String hu : holders) if (Arrays.asList(o.u).contains(hu)) { holder = hu; break; }
                for (Widgets.IconRow.E e : ur.es) if (holder != null && holder.equals(apiOf(e, o, ur))) e.badge = Icons.get('t', pick);
            }
            LinearLayout r = optionRow(data.optTraits(o), ur, Ui.f2(o.avg), o.n + "판", on, Ui.avgColor(o.avg));
            r.setOnClickListener(x -> { Prefs.boardPick = k; render(); });
            left.addView(r);
            if (on) boardUnits = o.u;
        }
        Data.Trait pt = pick == null ? null : data.traits.get(pick);
        if (res.isEmpty() && pick != null && embLevel(c, pick, -1) < 0) left.addView(embHolders(c, pick, pt));
        else if (res.isEmpty()) left.addView(note(pick == null ? "이 레벨의 데이터가 없습니다." : "이 레벨에는 이 상징을 낀 구성이 적습니다. 다른 레벨을 골라 보세요."));
        return boardUnits;
    }

    /** 상징을 주로 드는 챔피언에 특성 아이콘을 붙임 */
    private void markHolder(Data.Comp c, Data.Opt o, Widgets.IconRow row, String trait) {
        for (Data.Emb e : c.embl) if (trait.equalsIgnoreCase(e.trait)) for (Data.Stat s : e.holders)
            for (Widgets.IconRow.E x : row.es) if (s.api.equals(x.api)) { if (x.badge == null) x.badge = Icons.get('t', e.trait); return; }
    }

    /** 아이콘 줄의 항목이 어떤 유닛인지 (순서가 같음) */
    private static String apiOf(Widgets.IconRow.E e, Data.Opt o, Widgets.IconRow row) {
        int i = row.es.indexOf(e);
        return i >= 0 && i < o.u.length ? o.u[i] : null;
    }

    // ---- 유닛 & 아이템 ----

    private View tabItems(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout cd = card(b, "유닛별 아이템", "숫자 = 평균 등수 · 사용 비율 · 아이템을 누르면 조합법");
        List<String> order = new ArrayList<>(Arrays.asList(c.units));
        for (String u : c.builds.keySet()) if (!order.contains(u)) order.add(u);
        Set<String> stars = starSet(c);
        int rows = 0;
        for (String u : order) {
            Data.Build[] bs = c.builds.get(u);
            if (bs == null || bs.length == 0 || rows >= 14) continue;
            if (rows > 0) cd.addView(Ui.divider(ctx), Ui.margins(Ui.lp(-1, Math.max(1, Ui.dp(1))), 0, 6, 0, 6));
            rows++;
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP);
            Widgets.IconRow ur = new Widgets.IconRow(ctx, 32, true);
            ur.es.add(Widgets.unitEntry(data, u, stars, null, null));
            ur.pick = this::openUnit;
            r.addView(ur, Ui.lp(Ui.dp(48), -2));
            boolean isRec = c.rec != null && c.rec.contains(u);
            Widgets.Flow f = new Widgets.Flow(ctx, 12, 6);
            for (Data.Build bd : bs) {
                LinearLayout one = Ui.col(ctx);
                Widgets.IconRow ir = new Widgets.IconRow(ctx, 24, false);
                for (String it : bd.items) ir.es.add(Widgets.itemEntry(data, it, null));
                ir.pick = this::itemPop;
                one.addView(ir);
                TextView t = Ui.line(ctx, (isRec && bd == bs[0] ? "추천 " : "") + Ui.f2(bd.avg) + " · " + ((float) bd.n / c.bn < 0.01f ? Ui.pct((float) bd.n / c.bn) : Ui.pct0((float) bd.n / c.bn)), 11, Ui.avgColor(bd.avg), true);
                t.setPadding(0, Ui.dp(2), 0, 0);
                one.addView(t);
                f.addView(one);
            }
            r.addView(f, Ui.lpw(0, -2, 1));
            cd.addView(r);
        }
        LinearLayout ti = card(b, "핵심 아이템", "숫자 = 게임당 개수");
        Widgets.IconRow top = new Widgets.IconRow(ctx, 28, true);
        for (Data.ItemP p : c.topItems) top.es.add(Widgets.itemEntry(data, p.item, String.format(Locale.ROOT, "%.2f", p.p)));
        top.pick = this::itemPop;
        ti.addView(top);
        LinearLayout car = card(b, "초밥집 우선순위", "×개수 = 필요한 재료 수");
        car.addView(carouselRow(c, 28));
        if (c.alts.length > 0) {
            LinearLayout al = card(b, "대체 기물", "위: 채용률 · 아래: 평균 등수");
            Widgets.IconRow r = new Widgets.IconRow(ctx, 30, true);
            for (Data.Stat st : c.alts) {
                Widgets.IconRow.E e = Widgets.unitEntry(data, st.api, null, null, null);
                e.label = unitName(st.api) + " " + Ui.pct0(st.p);
                e.sub = Ui.f2(st.avg);
                e.subColor = Ui.avgColor(st.avg);
                r.es.add(e);
            }
            al.addView(r);
        }
        return b;
    }

    // ---- 특성 & 통계 ----

    private View tabTraits(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout tc = card(b, "특성 단계별 평균 등수", "괄호 = 비율");
        for (Data.TraitStat ts : c.traitStats) {
            Data.Trait t = data.traits.get(ts.trait);
            if (t == null) continue;
            int total = 0;
            for (int n : ts.n) total += n;
            LinearLayout r = Ui.row(ctx);
            r.setGravity(Gravity.TOP);
            r.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 24, false);
            Widgets.IconRow.E e = new Widgets.IconRow.E(); e.b = Icons.get('t', t.api); e.label = t.name; e.border = Ui.BG3;
            ic.es.add(e);
            r.addView(ic);
            r.addView(Ui.line(ctx, " " + t.name, 12.5f, Ui.TX, true), Ui.lp(Ui.dp(96), -2));
            Widgets.Flow f = new Widgets.Flow(ctx, 10, 4);
            for (int i = 0; i < ts.lv.length; i++) {
                int l = ts.lv[i];
                String cnt = l == 0 ? "미활성" : (l <= t.bp.length ? t.bp[l - 1] + "명" : l + "단계");
                f.addView(Ui.line(ctx, cnt + " " + Ui.f2(ts.avg[i]) + " (" + Math.round(100f * ts.n[i] / Math.max(1, total)) + "%)", 12, Ui.avgColor(ts.avg[i]), false));
            }
            r.addView(f, Ui.lpw(0, -2, 1));
            tc.addView(r);
        }
        LinearLayout uc = card(b, "유닛 등장률 · 평균 등수", null);
        Widgets.IconRow us = new Widgets.IconRow(ctx, 30, true);
        for (Data.Stat s : c.unitStats) {
            Widgets.IconRow.E e = Widgets.unitEntry(data, s.api, null, null, null);
            e.label = Ui.pct0(s.p);
            e.sub = Ui.f2(s.avg);
            e.subColor = Ui.avgColor(s.avg);
            us.es.add(e);
        }
        uc.addView(us);
        if (c.finalLv.length > 0) {
            LinearLayout fc = card(b, "최종 레벨 분포", null);
            Widgets.Flow f = new Widgets.Flow(ctx, 6, 6);
            for (int i = 0; i < c.finalLv.length; i++) {
                LinearLayout cell = Ui.col(ctx);
                cell.setGravity(Gravity.CENTER);
                cell.setBackground(Ui.round(Ui.BG2, 8));
                cell.setPadding(Ui.dp(10), Ui.dp(5), Ui.dp(10), Ui.dp(5));
                cell.addView(Ui.line(ctx, "Lv" + c.finalLv[i] + "  " + Math.round(c.finalPct[i] * 100) + "%", 12.5f, Ui.TX, true));
                cell.addView(Ui.line(ctx, "평균 " + Ui.f2(c.finalAvg[i]), 11, Ui.avgColor(c.finalAvg[i]), false));
                f.addView(cell);
            }
            fc.addView(f);
        }
        return b;
    }

    // ---- 프로 증강 & 팁 ----

    /** 팁 글의 "- 해금: 케일 (레벨 7)" 줄. 해금 조건 칸에서 자세히 보여 주므로 글에서는 뺌 */
    private static boolean unlockLine(String l) {
        String x = l.trim().replaceFirst("^-\\s*", "");
        return x.startsWith("해금:");
    }

    /** 이 덱에서 해금이 필요한 챔피언: 최종 덱 + 추천 아이템 챔피언 + 프로 팁에 적힌 챔피언 */
    private List<String> unlockUnits(Data.Comp c) {
        LinkedHashSet<String> all = new LinkedHashSet<>(Arrays.asList(c.units));
        if (c.rec != null) all.addAll(c.rec);
        List<String> out = new ArrayList<>();
        Set<String> names = new java.util.HashSet<>();
        for (String u : all) { Data.Unit du = data.units.get(u); if (du != null && du.unlock != null && names.add(du.name)) out.add(u); }
        for (Data.Pro p : c.pro) for (String l : p.notes.split("\n")) {
            if (!l.trim().replaceFirst("^-\\s*", "").startsWith("해금:")) continue;
            for (Data.Unit du : data.units.values()) {
                if (du.unlock == null || names.contains(du.name) || !l.contains(du.name)) continue;
                // 이름이 같은 챔피언(예: 아칼리)이 둘이면 이 덱에서 실제로 쓰는 쪽
                Data.Unit best = du;
                for (Data.Unit o : data.units.values()) if (o.unlock != null && o.name.equals(du.name) && c.builds.containsKey(o.api)) best = o;
                names.add(du.name); out.add(best.api);
            }
        }
        return out;
    }

    private View tabPro(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout two = Ui.row(ctx);
        two.setGravity(Gravity.TOP);
        // 왼쪽 위: 추천 증강 (비어 있는 등급은 생략)
        LinearLayout l = Ui.col(ctx);
        LinearLayout ac = card(l, "추천 증강", null);
        boolean any = false;
        for (Data.Pro p : c.pro) {
            boolean head = false;
            for (int t = 0; t < p.tierLabel.length; t++) {
                if (p.tierAugs[t].length == 0) continue;
                if (!head && c.pro.length > 1) {
                    ac.addView(Ui.text(ctx, p.title.isEmpty() ? "프로 추천" : p.title, 11.5f, Ui.TX2, true), Ui.margins(Ui.lp(-1, -2), 0, any ? 8 : 0, 0, 2));
                }
                head = true; any = true;
                LinearLayout tr = Ui.row(ctx);
                tr.setGravity(Gravity.TOP);
                tr.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
                tr.addView(Ui.badge(ctx, p.tierLabel[t]));
                tr.addView(augRow(p.tierAugs[t], 26), Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
                ac.addView(tr);
            }
        }
        if (!any) ac.addView(note("이 조합에 연결된 추천 증강이 없습니다."));
        // 오른쪽 위: 챔피언마다 해금 조건
        LinearLayout r = Ui.col(ctx);
        LinearLayout uc = card(r, "해금 조건", null);
        List<String> need = unlockUnits(c);
        boolean known = false; // 예전 형식 데이터에는 해금 정보가 없음
        for (Data.Unit du : data.units.values()) if (du.unlock != null) { known = true; break; }
        if (need.isEmpty()) uc.addView(note(known ? "해금이 필요한 챔피언이 없습니다." : "다음 데이터 업데이트 때 표시됩니다."));
        for (String u : need) {
            Data.Unit du = data.units.get(u);
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.TOP);
            Widgets.IconRow ic = new Widgets.IconRow(ctx, 30, false);
            Widgets.IconRow.E en = Widgets.unitEntry(data, u, null, null, null);
            en.lock = false;
            ic.es.add(en);
            row.addView(ic);
            LinearLayout tx = Ui.col(ctx);
            tx.addView(Ui.line(ctx, du.name + (du.unlockLv > 0 ? " · " + du.unlockLv + "레벨부터" : ""), 12.5f, Ui.TX, true));
            TextView cond = Ui.text(ctx, du.unlock, 12, Ui.TX2, false);
            cond.setPadding(0, Ui.dp(1), 0, 0);
            tx.addView(cond);
            row.addView(tx, Ui.margins(Ui.lpw(0, -2, 1), 8, 0, 0, 0));
            row.setOnClickListener(x -> openUnit(u));
            uc.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 8));
        }
        two.addView(l, Ui.margins(Ui.lpw(0, -2, 1), 0, 0, 6, 0));
        two.addView(r, Ui.lpw(0, -2, 1));
        b.addView(two);
        // 아래: 프로 팁
        for (Data.Pro p : c.pro) {
            StringBuilder t = new StringBuilder();
            for (String x : p.notes.split("\n")) if (!(known && unlockLine(x)) && !x.trim().isEmpty()) t.append(t.length() > 0 ? "\n" : "").append(x);
            if (t.length() == 0) continue;
            LinearLayout cd = card(b, p.title.isEmpty() ? "프로 팁" : "프로 팁 · " + p.title, p.by.isEmpty() ? null : "by " + p.by);
            TextView n = Ui.text(ctx, t.toString(), 12, Ui.TX, false);
            n.setLineSpacing(0, 1.3f);
            cd.addView(n);
        }
        return b;
    }

    // ---- 카운터 ----

    private View tabCounters(Data.Comp c) {
        LinearLayout b = bodyCol();
        LinearLayout cd = card(b, "이 덱을 힘들게 하는 조합", "누르면 이동");
        cd.addView(note("같은 로비에 있으면 이 덱의 평균 등수가 나빠집니다."), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        for (int i = 0; i < c.counterId.length; i++) {
            Data.Comp o = data.byId.get(c.counterId[i]);
            if (o == null) continue;
            LinearLayout r = Ui.row(ctx);
            r.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
            r.setBackground(Ui.round(Ui.BG2, 10));
            r.addView(Ui.badge(ctx, o.tier));
            TextView n = Ui.line(ctx, "  " + o.name, 13.5f, Ui.TX, true);
            r.addView(n, Ui.lpw(0, -2, 1));
            float d = c.counterD[i];
            r.addView(Ui.line(ctx, (d >= 0 ? "+" : "") + Ui.f2(d) + "등", 13.5f, d > 0 ? Ui.BAD : Ui.GOOD, true));
            r.addView(Ui.line(ctx, "  ›", 15, Ui.TX3, false));
            r.setOnClickListener(x -> openComp(o.id));
            cd.addView(r, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, 6));
        }
        return b;
    }

    // ================= 설정 화면 =================

    private void renderSettings() {
        LinearLayout v = Ui.col(ctx);
        LinearLayout h = header();
        h.addView(circleBtn("‹", x -> { Prefs.screen = "list"; render(); }), Ui.margins(Ui.lp(Ui.dp(34), Ui.dp(34)), 0, 0, 8, 0));
        h.addView(Ui.line(ctx, "설정", 16, Ui.TX, true), Ui.lpw(0, -2, 1));
        h.addView(circleBtn("✕", x -> svc.closePanel()));
        v.addView(h);
        LinearLayout b = bodyCol();

        LinearLayout look = card(b, "화면", null);
        look.addView(settingRow("테마", new String[]{"다크", "화이트"}, Prefs.dark ? 0 : 1, i -> { Prefs.dark = i == 0; Ui.setTheme(Prefs.dark); }));
        look.addView(settingRow("글자·아이콘", new String[]{"보통", "크게", "아주 크게"}, Prefs.uiScale, i -> { Prefs.uiScale = i; Ui.setScale(i); relayout(); }));
        look.addView(settingRow("패널 크기", new String[]{"작게", "보통", "크게"}, Prefs.panelSize, i -> { Prefs.panelSize = i; relayout(); }));
        int[] ops = {80, 88, 94, 100};
        int oi = 3;
        for (int i = 0; i < ops.length; i++) if (ops[i] == Prefs.opacity) oi = i;
        look.addView(settingRow("불투명도", new String[]{"80%", "88%", "94%", "100%"}, oi, i -> Prefs.opacity = ops[i]));
        look.addView(settingRow("버블 크기", new String[]{"작게", "보통", "크게"}, Prefs.bubbleSize, i -> { Prefs.bubbleSize = i; svc.resizeBubble(); relayout(); }));
        look.addView(settingRow("외부 화면 클릭 시", new String[]{"패널 닫기", "패널 유지"}, Prefs.keepOpen ? 1 : 0, i -> { Prefs.keepOpen = i == 1; Prefs.save(); }));
        look.addView(rowHint("패널 유지: 게임을 조작해도 패널이 열려 있음 (폴더블 추천)"));
        if (OverlayService.customBubble(ctx).exists()) {
            // 예전에 고른 사진은 계속 쓸 수 있음. 새 사진 고르기는 후원 팩 기능으로 옮길 예정이라 설정에서 뺌
            LinearLayout pr = Ui.row(ctx);
            pr.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
            pr.setGravity(Gravity.CENTER_VERTICAL);
            pr.addView(Ui.line(ctx, "버블 사진", 13.5f, Ui.TX, false), Ui.lp(Ui.dp(LABEL_W), -2));
            TextView def = Ui.button(ctx, "기본 강아지로");
            def.setOnClickListener(x -> { OverlayService.customBubble(ctx).delete(); svc.reloadBubble(); toast("기본 사진으로 바꿨습니다"); pr.setVisibility(View.GONE); });
            pr.addView(def);
            look.addView(pr);
        }
        look.addView(bullets("버블은 끌어서 원하는 곳에 둘 수 있습니다",
                "버블을 길게 누르면 종료 버튼이 나옵니다",
                "버블을 화면 아래 ✕로 끌어도 종료됩니다"), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 0));

        LinearLayout dc = card(b, "데이터", null);
        // 항목: 값 표 형태로 한 줄씩
        dc.addView(infoRow("패치", data.patch.isEmpty() ? "-" : data.patch));
        dc.addView(infoRow("갱신일", data.dateTime()));
        dc.addView(infoRow("기본 통계", Data.rankName(data.rank).replace("+", "") + " 이상 · 최근 " + data.days + "일"));
        dc.addView(infoRow("분석된 덱", String.format(Locale.ROOT, "%,d", data.games)));
        dc.addView(infoRow("조합 통계", "목록 위 '통계'에서 티어 변경 (플래티넘+ ~ 마스터+)"));
        dc.addView(infoRow("조합 수", "메타 " + data.comps.size() + "개 · 콜라보 " + data.collabs.size() + "개"));
        int bt = ctx.getResources().getIdentifier("build_time", "string", ctx.getPackageName());
        dc.addView(infoRow("앱 버전", bt != 0 ? ctx.getString(bt) : String.valueOf(Updater.myVersionCode(ctx))));
        dc.addView(bullets("매일 자정에 통계 데이터가 새로 만들어집니다",
                "앱을 켤 때 새 데이터가 있으면 받아 옵니다 (1시간에 한 번 확인)",
                "게임 중에는 통신하지 않습니다"), Ui.margins(Ui.lp(-1, -2), 0, 8, 0, 2));
        android.content.SharedPreferences usp = Updater.sp(ctx);
        dc.addView(settingRow("자동 업데이트", new String[]{"켜기", "끄기"}, usp.getBoolean("autoUpdate", true) ? 0 : 1,
                i -> usp.edit().putBoolean("autoUpdate", i == 0).apply()), Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));
        dc.addView(settingRow("받는 조건", new String[]{"항상", "Wi-Fi만"}, usp.getBoolean("wifiOnly", false) ? 1 : 0,
                i -> usp.edit().putBoolean("wifiOnly", i == 1).apply()));
        LinearLayout ur = Ui.row(ctx);
        TextView now = Ui.primary(ctx, "지금 확인");
        TextView res = Ui.text(ctx, usp.getString("lastResult", "아직 확인하지 않았습니다"), 12.5f, Ui.TX2, false);
        now.setOnClickListener(x -> {
            res.setText("확인 중...");
            Updater.check(ctx, true, (msg, changed) -> {
                res.setText(msg);
                if (changed) { toast("최신 데이터를 적용했습니다"); data = Data.get(ctx.getApplicationContext()); render(); }
            });
        });
        ur.setGravity(Gravity.CENTER_VERTICAL);
        ur.addView(now);
        ur.addView(res, Ui.margins(Ui.lpw(0, -2, 1), 10, 0, 0, 0));
        dc.addView(ur, Ui.margins(Ui.lp(-1, -2), 0, 6, 0, 0));

        TextView quit = Ui.button(ctx, "위젯 종료");
        quit.setTextColor(Ui.BAD);
        quit.setOnClickListener(x -> svc.stopSelf());
        b.addView(quit, Ui.margins(Ui.lp(-2, -2), 0, 4, 0, 14));

        // 제작자 한마디: 데이터 갱신 때 서버(creator.json)에서 바뀜. 나중에 후원 안내 등을 넣을 자리
        String cm = usp.getString("creatorText", "");
        if (cm.isEmpty()) cm = "롤체버블을 써 주셔서 고맙습니다.\n불편한 점이나 바라는 기능은 커뮤니티 글 댓글로 알려 주세요.";
        LinearLayout fq = card(b, "자주 묻는 질문", null);
        fq.addView(faq("데이터는 언제 바뀌나요?", "매일 자정(한국 시간)에 새 통계가 만들어지고, 앱을 켤 때 새 데이터가 있으면 자동으로 받아 옵니다. 바로 받고 싶으면 위의 '지금 확인'을 누르세요."));
        fq.addView(faq("게임 중에 데이터를 쓰나요?", "아니요. 앱을 켤 때만 통계 파일 하나를 받고, 게임 중에는 통신하지 않습니다."));
        fq.addView(faq("어떤 권한을 쓰나요?", "'다른 앱 위에 표시'(버블과 패널)와 알림(앱이 꺼지지 않게 유지)만 씁니다. 연락처·사진 등은 보지 않습니다."));
        fq.addView(faq("상황별 조합이 뭔가요?", "특정 증강·상징·아이템이 나왔을 때만 노려 볼 만한 조합입니다. 조합 목록의 체크로 켜고 끌 수 있습니다."));
        fq.addView(faq("아이폰은 안 되나요?", "iOS는 다른 앱 위에 화면을 띄우는 기능을 막아 두어서 같은 방식으로 만들 수 없습니다."));
        LinearLayout cc = card(b, "제작자 한마디", null);
        TextView ct = Ui.text(ctx, cm, 13.5f, Ui.TX, false);
        ct.setLineSpacing(0, 1.4f);
        ct.setTextIsSelectable(false);
        cc.addView(ct);
        String curl = usp.getString("creatorUrl", "");
        if (!curl.isEmpty()) {
            TextView cl = Ui.button(ctx, usp.getString("creatorLink", "").isEmpty() ? "바로 가기" : usp.getString("creatorLink", ""));
            cl.setOnClickListener(x -> openUrl(curl));
            cc.addView(cl, Ui.margins(Ui.lp(-2, -2), 0, 8, 0, 0));
        }
        // 플레이 정책: 앱 안에도 개인정보처리방침 링크가 있어야 함
        TextView pp = Ui.text(ctx, "개인정보처리방침", 13, Ui.TX2, false);
        pp.setPaintFlags(pp.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        pp.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
        pp.setOnClickListener(x -> openUrl("https://freeworld-korea.tistory.com/pages/rolche-bubble-privacy"));
        b.addView(pp, Ui.lp(-2, -2));
        View bottomGap = new View(ctx);
        b.addView(bottomGap, Ui.lp(-1, Ui.dp(12)));
        ScrollView sv = new ScrollView(ctx);
        sv.addView(b);
        v.addView(sv, Ui.lpw(-1, 0, 1));
        setContent(v);
    }

    private interface IntAction { void run(int i); }

    private boolean showSituHelp = false; // 상황별 조합 설명 펼침

    private static final int LABEL_W = 118; // 설정 왼쪽 이름 칸 폭 (dp)

    /** 설정 줄 바로 아래의 짧은 설명 (선택지와 같은 줄 시작) */
    private View rowHint(String s) {
        TextView t = Ui.text(ctx, s, 12, Ui.TX3, false);
        t.setPadding(Ui.dp(LABEL_W), 0, 0, Ui.dp(4));
        return t;
    }

    /** 자주 묻는 질문 한 항목: 질문(굵게) + 답 */
    private View faq(String q, String a) {
        LinearLayout c = Ui.col(ctx);
        c.setPadding(0, Ui.dp(4), 0, Ui.dp(8));
        c.addView(Ui.text(ctx, q, 13.5f, Ui.TX, true));
        TextView t = Ui.text(ctx, a, 13, Ui.TX2, false);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(0, Ui.dp(3), 0, 0);
        c.addView(t);
        return c;
    }

    /** 안내 글을 '·' 한 줄씩 */
    private View bullets(String... lines) {
        LinearLayout c = Ui.col(ctx);
        for (String l : lines) {
            LinearLayout r = Ui.row(ctx);
            r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
            r.addView(Ui.line(ctx, "·", 13, Ui.TX3, true), Ui.lp(Ui.dp(14), -2));
            TextView t = Ui.text(ctx, l, 13, Ui.TX2, false);
            t.setLineSpacing(0, 1.25f);
            r.addView(t, Ui.lpw(0, -2, 1));
            c.addView(r);
        }
        return c;
    }

    /** 데이터 정보: 이름 | 값 */
    private View infoRow(String k, String val) {
        LinearLayout r = Ui.row(ctx);
        r.setPadding(0, Ui.dp(4), 0, Ui.dp(4));
        r.addView(Ui.line(ctx, k, 13, Ui.TX3, false), Ui.lp(Ui.dp(LABEL_W), -2));
        r.addView(Ui.text(ctx, val, 13.5f, Ui.TX, false), Ui.lpw(0, -2, 1));
        return r;
    }

    private View settingRow(String label, String[] opts, int on, IntAction act) {
        LinearLayout r = Ui.row(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        r.addView(Ui.line(ctx, label, 13.5f, Ui.TX, false), Ui.lp(Ui.dp(LABEL_W), -2));
        LinearLayout seg = Ui.row(ctx);
        seg.setBackground(Ui.round(Ui.BG2, 9));
        seg.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            boolean sel = i == on;
            TextView c = Ui.line(ctx, opts[i], 12.5f, sel ? Ui.ON_AC : Ui.TX2, sel);
            c.setGravity(Gravity.CENTER);
            c.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6));
            if (sel) c.setBackground(Ui.round(Ui.AC, 7));
            c.setOnClickListener(x -> { act.run(k); Prefs.save(); render(); });
            seg.addView(c);
        }
        r.addView(hscroll(seg), Ui.lpw(0, -2, 1));
        return r;
    }

    private void openUrl(String url) {
        // 구글 플레이 앱 주소면 플레이 스토어 앱으로 바로 (없으면 아래에서 브라우저로)
        android.net.Uri u = android.net.Uri.parse(url);
        if ("play.google.com".equals(u.getHost()) && u.getQueryParameter("id") != null) {
            try {
                ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + u.getQueryParameter("id")))
                        .setPackage("com.android.vending").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                svc.closePanel();
                return;
            } catch (Exception ignored) {}
        }
        try {
            ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            svc.closePanel();
        } catch (Exception e) { toast("브라우저를 열 수 없습니다"); }
    }

    private void toast(String s) { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show(); }
}
