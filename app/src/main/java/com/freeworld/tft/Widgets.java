package com.freeworld.tft;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 직접 그리는 가벼운 뷰들: 아이콘 줄, 헥스 보드, 줄바꿈 배치 */
final class Widgets {

    static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    static final TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    static { stroke.setStyle(Paint.Style.STROKE); }

    /** 유닛/아이템 아이콘을 한 줄(넘치면 줄바꿈)로 그립니다. */
    static final class IconRow extends View {
        static final class E {
            Bitmap b; String label; int border; int stars; Bitmap[] items; boolean hl; int hlColor; String sub; int subColor; Bitmap badge; String api; boolean lock;
        }
        final List<E> es = new ArrayList<>();
        final float base; float size; final boolean labels; int gap;
        /** true면 줄을 바꾸지 않고, 넘칠 때 아이콘을 줄여 한 줄에 모두 넣음 (덱 9개 등) */
        boolean oneLine = false;
        private int cols = 1;
        /** 아이콘 하나를 눌렀을 때 (없으면 누르기는 바깥 줄이 받음) */
        interface Pick { void on(String api); }
        Pick pick;
        private int down = -1;

        private int hit(float x, float y) {
            if (x < 0 || y < 0) return -1;
            int col = (int) (x / (size + gap)), i = (int) (y / rowH()) * cols + col;
            return col < cols && i < es.size() && es.get(i).api != null ? i : -1;
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (pick == null) return super.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: down = hit(e.getX(), e.getY()); return down >= 0;
                case android.view.MotionEvent.ACTION_UP: {
                    int i = hit(e.getX(), e.getY());
                    if (i >= 0 && i == down) { playSoundEffect(android.view.SoundEffectConstants.CLICK); pick.on(es.get(i).api); }
                    down = -1; return true;
                }
                case android.view.MotionEvent.ACTION_CANCEL: down = -1; return true;
                default: return down >= 0;
            }
        }
        private final RectF r = new RectF();
        private final Rect src = new Rect();

        IconRow(Context c, float sizeDp, boolean labels) {
            super(c);
            this.base = this.size = Ui.dp(sizeDp); this.labels = labels; this.gap = Ui.dp(4);
        }

        private boolean anyStars() { for (E e : es) if (e.stars > 1) return true; return false; }
        private boolean anyItems() { for (E e : es) if (e.items != null && e.items.length > 0) return true; return false; }
        /** 아이템 아이콘: 칸 너비를 3등분해서 최대한 크게 */
        private float itemSize() { return (size - Ui.dp(2)) / 3f; }
        private boolean anySub() { for (E e : es) if (e.sub != null) return true; return false; }

        private float rowH() {
            float h = size;
            if (anyStars()) h += Ui.dp(8);
            if (anyItems()) h += itemSize() + Ui.dp(2);
            if (labels) h += Ui.dp(13);
            if (anySub()) h += Ui.dp(13);
            return h + Ui.dp(4);
        }

        @Override protected void onMeasure(int ws, int hs) {
            // 아이템을 함께 그리면 유닛 사이를 더 띄워 묶음이 구분되게 함
            gap = anyItems() ? Ui.dp(8) : Ui.dp(4);
            size = base;
            int n = Math.max(1, es.size());
            if (oneLine && MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) {
                int avail = MeasureSpec.getSize(ws);
                if (n * (size + gap) - gap > avail) {
                    gap = anyItems() ? Ui.dp(5) : Ui.dp(3);
                    size = Math.min(base, (avail - gap * (n - 1f)) / n);
                }
            }
            float cell = size + gap;
            int want = (int) (n * cell - gap);
            int w = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? want : Math.min(want, MeasureSpec.getSize(ws));
            if (MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY) w = MeasureSpec.getSize(ws);
            cols = Math.max(1, (int) ((w + gap) / cell));
            int rows = (es.size() + cols - 1) / cols;
            setMeasuredDimension(Math.max(w, 1), (int) (Math.max(1, rows) * rowH()));
        }

        @Override protected void onDraw(Canvas c) {
            float cell = size + gap, rh = rowH();
            float top0 = anyStars() ? Ui.dp(8) : 0;
            for (int i = 0; i < es.size(); i++) {
                E e = es.get(i);
                float x = (i % cols) * cell, y = (i / cols) * rh + top0;
                r.set(x, y, x + size, y + size);
                float rad = Ui.dp(6);
                fill.setColor(e.border != 0 ? e.border : Ui.BG3);
                c.drawRoundRect(r, rad, rad, fill);
                float in = Ui.dp(1.8f);
                r.inset(in, in);
                if (e.b != null) {
                    src.set(0, 0, e.b.getWidth(), e.b.getHeight());
                    c.drawBitmap(e.b, src, r, bmp);
                } else if (e.label != null) {
                    txt.setColor(0xFFFFFFFF); txt.setTextSize(Ui.dp(11)); txt.setTextAlign(Paint.Align.CENTER);
                    c.drawText(e.label.length() > 2 ? e.label.substring(0, 2) : e.label, r.centerX(), r.centerY() + Ui.dp(3.5f), txt);
                }
                if (e.hl) {
                    stroke.setColor(e.hlColor != 0 ? e.hlColor : Ui.AC); stroke.setStrokeWidth(Ui.dp(e.hlColor != 0 ? 2.6f : 2));
                    r.inset(-in - Ui.dp(1), -in - Ui.dp(1));
                    c.drawRoundRect(r, rad, rad, stroke);
                }
                if (e.badge != null) {
                    // 상징 표시: 오른쪽 위 작은 원
                    float bs = size * 0.42f, bx = x + size - bs * 0.8f, by0 = y - bs * 0.2f;
                    fill.setColor(0xFF1B1D22);
                    c.drawCircle(bx + bs / 2, by0 + bs / 2, bs / 2 + Ui.dp(1), fill);
                    r.set(bx, by0, bx + bs, by0 + bs);
                    src.set(0, 0, e.badge.getWidth(), e.badge.getHeight());
                    c.drawBitmap(e.badge, src, r, bmp);
                }
                if (e.lock) { float lr = Math.max(Ui.dp(5), size * 0.19f); drawLock(c, x + lr * 1.1f, y + lr * 1.1f, lr); }
                if (e.stars > 1) {
                    txt.setColor(Ui.STAR); txt.setTextSize(Ui.dp(10)); txt.setTextAlign(Paint.Align.CENTER);
                    StringBuilder s = new StringBuilder(); for (int k = 0; k < e.stars; k++) s.append('★');
                    c.drawText(s.toString(), x + size / 2, y - Ui.dp(0.5f), txt);
                }
                float by = y + size;
                if (e.items != null && e.items.length > 0) {
                    float is = itemSize(), ig = Ui.dp(1);
                    float tw = is * e.items.length + ig * (e.items.length - 1);
                    float ix = x + (size - tw) / 2;
                    for (Bitmap ib : e.items) {
                        if (ib != null) {
                            r.set(ix, by + Ui.dp(2), ix + is, by + Ui.dp(2) + is);
                            src.set(0, 0, ib.getWidth(), ib.getHeight());
                            c.drawBitmap(ib, src, r, bmp);
                        }
                        ix += is + ig;
                    }
                }
                if (anyItems()) by += itemSize() + Ui.dp(2);
                if (labels && e.label != null) {
                    txt.setColor(Ui.TX2); txt.setTextSize(Ui.dp(10.5f)); txt.setTextAlign(Paint.Align.CENTER);
                    CharSequence s = TextUtils.ellipsize(e.label, txt, size + gap, TextUtils.TruncateAt.END);
                    by += Ui.dp(12);
                    c.drawText(s, 0, s.length(), x + size / 2, by, txt);
                }
                if (e.sub != null) {
                    txt.setColor(e.subColor != 0 ? e.subColor : Ui.TX); txt.setTextSize(Ui.dp(10.5f)); txt.setTextAlign(Paint.Align.CENTER);
                    txt.setFakeBoldText(true);
                    by += Ui.dp(13);
                    c.drawText(e.sub, x + size / 2, by, txt);
                    txt.setFakeBoldText(false);
                }
            }
        }
    }

    /** 해금해야 쓸 수 있는 챔피언 표시: 파란 원 안의 자물쇠 */
    static void drawLock(Canvas c, float cx, float cy, float r) {
        fill.setColor(0xFF1B2A52); c.drawCircle(cx, cy, r, fill);
        stroke.setColor(0xFFBFD0FF); stroke.setStrokeWidth(r * 0.2f); c.drawCircle(cx, cy, r, stroke);
        float w = r * 0.5f;
        fill.setColor(0xFFFFFFFF); c.drawRect(cx - w, cy - r * 0.05f, cx + w, cy + r * 0.55f, fill);
        stroke.setColor(0xFFFFFFFF); c.drawArc(cx - w * 0.65f, cy - r * 0.55f, cx + w * 0.65f, cy + r * 0.3f, 180, 180, false, stroke);
    }

    /** 아이템 조합표: 맨 윗줄과 맨 왼쪽은 재료, 만나는 칸이 완성 아이템 */
    static final class Recipes extends View {
        private final Bitmap[][] bm; private final String[][] api; private final int n; private final IconRow.Pick pick;
        private float cell; private int dr = -1, dc = -1;
        private final RectF r = new RectF(); private final Rect src = new Rect();

        Recipes(Context c, String[] parts, Map<String, String> made, IconRow.Pick p) {
            super(c); n = parts.length + 1; pick = p; bm = new Bitmap[n][n]; api = new String[n][n];
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                if (x == 0 && y == 0) continue;
                String a = y == 0 ? parts[x - 1] : x == 0 ? parts[y - 1] : made.get(key(parts[y - 1], parts[x - 1]));
                api[y][x] = a; if (a != null) bm[y][x] = Icons.get('i', a);
            }
        }
        static String key(String a, String b) { return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a; }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws); cell = Math.min(w / (float) n, Ui.dp(40));
            setMeasuredDimension((int) (cell * n), (int) (cell * n));
        }
        @Override protected void onDraw(Canvas c) {
            float in = Ui.dp(1.5f), rad = Ui.dp(5);
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                if (api[y][x] == null) continue;
                r.set(x * cell + in, y * cell + in, (x + 1) * cell - in, (y + 1) * cell - in);
                boolean head = x == 0 || y == 0;
                fill.setColor(head ? Ui.AC : (dr >= 0 && y == dr && x == dc) ? Ui.AC : Ui.BG3);
                c.drawRoundRect(r, rad, rad, fill);
                r.inset(Ui.dp(1.5f), Ui.dp(1.5f));
                Bitmap b = bm[y][x];
                if (b != null) { src.set(0, 0, b.getWidth(), b.getHeight()); c.drawBitmap(b, src, r, bmp); }
            }
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            int x = (int) (e.getX() / cell), y = (int) (e.getY() / cell);
            boolean ok = x >= 0 && y >= 0 && x < n && y < n && api[y][x] != null;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: if (!ok) return false; dr = y; dc = x; invalidate(); return true;
                case android.view.MotionEvent.ACTION_UP: { boolean same = ok && y == dr && x == dc; dr = dc = -1; invalidate(); if (same) pick.on(api[y][x]); return true; }
                case android.view.MotionEvent.ACTION_CANCEL: dr = dc = -1; invalidate(); return true;
                default: return true;
            }
        }
    }

    /** 4x7 헥스 배치 보드 (칸 번호: 1~7 맨 뒷줄, 22~28 맨 앞줄) */
    static final class Board extends View {
        String[] units = new String[0];
        Map<String, int[]> pos = new HashMap<>();
        Set<String> stars;
        Data data;
        private final Path[] hex = new Path[28];
        private final RectF[] box = new RectF[28];
        private final Rect src = new Rect();
        private final RectF r = new RectF();

        Board(Context c) { super(c); }

        void set(Data d, String[] u, Map<String, int[]> p, Set<String> s) {
            data = d; units = u == null ? new String[0] : u; pos = p; stars = s;
            invalidate();
        }

        /** 표시 칸(0~27, 위쪽 줄부터) → 데이터 칸 번호 */
        static int cellOf(int y) { int b = y / 7; return 28 - (b * 7 + 6 - y % 7); }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            if (MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED) w = Ui.dp(260);
            w = Math.min(w, Ui.dp(250)); // 넓은 패널에서도 보드가 화면을 다 차지하지 않게
            // 높이가 정해져 있으면 (낮은 가로 화면) 그 높이에 들어가게 폭을 줄임
            int hm = MeasureSpec.getMode(hs), hsz = MeasureSpec.getSize(hs);
            if (hm != MeasureSpec.UNSPECIFIED && hsz > Ui.dp(40)) w = Math.min(w, (int) ((hsz - Ui.dp(8)) / (1.1547f / 7.5f * 3.25f)));
            float hw = w / 7.5f, hh = hw * 1.1547f;
            setMeasuredDimension(w, (int) (hh + 3 * hh * 0.75f + Ui.dp(8)));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            float hw = w / 7.5f, hh = hw * 1.1547f, gap = Ui.dp(1.2f);
            for (int y = 0; y < 28; y++) {
                int b = y / 7, col = y % 7;
                float cx = hw / 2 + col * hw + (b % 2) * hw / 2;
                float cy = Ui.dp(7) + hh / 2 + b * hh * 0.75f;
                float rw = hw / 2 - gap, rh = hh / 2 - gap;
                Path p = new Path();
                p.moveTo(cx, cy - rh);
                p.lineTo(cx + rw, cy - rh / 2);
                p.lineTo(cx + rw, cy + rh / 2);
                p.lineTo(cx, cy + rh);
                p.lineTo(cx - rw, cy + rh / 2);
                p.lineTo(cx - rw, cy - rh / 2);
                p.close();
                hex[y] = p;
                box[y] = new RectF(cx - rw, cy - rh, cx + rw, cy + rh);
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (hex[0] == null) return;
            // 유닛마다 선호 칸 중 비어 있는 첫 칸에 배치
            Map<Integer, String> at = new HashMap<>();
            for (String u : units) {
                int[] cells = pos == null ? null : pos.get(u);
                boolean put = false;
                if (cells != null) for (int cl : cells) if (!at.containsKey(cl)) { at.put(cl, u); put = true; break; }
                // 선호 칸이 모두 찼거나 기록이 없어도 빠뜨리지 않고 가장 가까운 빈칸에 놓음
                if (!put) {
                    int want = (cells != null && cells.length > 0 ? cells[0] : 4) - 1, bestC = -1, bestD = 999;
                    for (int k = 0; k < 28; k++) {
                        if (at.containsKey(k + 1)) continue;
                        int dd = Math.abs(k / 7 - want / 7) * 10 + Math.abs(k % 7 - want % 7);
                        if (dd < bestD) { bestD = dd; bestC = k + 1; }
                    }
                    if (bestC > 0) at.put(bestC, u);
                }
            }
            for (int y = 0; y < 28; y++) {
                String u = at.get(cellOf(y));
                fill.setColor(Ui.BG3);
                c.drawPath(hex[y], fill);
                if (u == null) continue;
                Data.Unit du = data == null ? null : data.units.get(u);
                Bitmap b = Icons.get('u', u);
                c.save();
                c.clipPath(hex[y]);
                if (b != null) {
                    src.set(0, 0, b.getWidth(), b.getHeight());
                    r.set(box[y]);
                    float d = (r.height() - r.width()) / 2;
                    r.inset(-d, 0);
                    c.drawBitmap(b, src, r, bmp);
                }
                c.restore();
                stroke.setColor(du == null ? Ui.LN : Ui.costColor(du.cost));
                stroke.setStrokeWidth(Ui.dp(1.6f));
                c.drawPath(hex[y], stroke);
                if (stars != null && stars.contains(u)) {
                    txt.setColor(Ui.STAR); txt.setTextSize(Ui.dp(9)); txt.setTextAlign(Paint.Align.CENTER);
                    c.drawText("★★★", box[y].centerX(), box[y].top + Ui.dp(1), txt);
                }
            }
        }
    }

    /** 자식 뷰를 가로로 놓고 넘치면 줄을 바꿉니다 (칩 묶음용). */
    static final class Flow extends ViewGroup {
        final int hg, vg;

        Flow(Context c, int hgapDp, int vgapDp) { super(c); hg = Ui.dp(hgapDp); vg = Ui.dp(vgapDp); }

        @Override protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(ws);
            int x = 0, y = 0, lineH = 0, usedW = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                LayoutParams lp = v.getLayoutParams();
                int cw;
                if (lp != null && lp.width == LayoutParams.MATCH_PARENT) {
                    // 남은 너비를 모두 채움. 너무 좁으면 다음 줄 전체를 씀
                    int rem = max - x;
                    if (x > 0 && rem < Math.max(v.getMinimumWidth(), Ui.dp(100))) rem = max;
                    cw = MeasureSpec.makeMeasureSpec(Math.max(0, rem), MeasureSpec.EXACTLY);
                } else cw = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
                v.measure(cw, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) { x = 0; y += lineH + vg; lineH = 0; }
                x += w + hg; usedW = Math.max(usedW, x - hg); lineH = Math.max(lineH, h);
            }
            int w = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(ws) : Math.min(usedW, max);
            setMeasuredDimension(w, y + lineH);
        }

        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, lineH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) { x = 0; y += lineH + vg; lineH = 0; }
                lineH = Math.max(lineH, h);
                v.layout(x, y, x + w, y + h);
                x += w + hg;
            }
            // 세로 가운데 정렬은 하지 않음 (칩 높이가 같음)
        }
    }

    /** 동그란 버튼 안에 그리는 단순한 선 아이콘 (설정 톱니, 닫기, 뒤로) */
    static final class Glyph extends View {
        final char kind; // 'g' 설정, 'x' 닫기, '<' 뒤로
        private final Path p = new Path();
        Glyph(Context c, char kind) { super(c); this.kind = kind; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = Math.min(w, h) / 2;
            fill.setColor(Ui.BG2);
            c.drawCircle(cx, cy, r, fill);
            stroke.setColor(Ui.TX); stroke.setStrokeWidth(r * 0.11f); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            float s = r * 0.42f;
            if (kind == 'x') {
                c.drawLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, stroke);
                c.drawLine(cx + s * 0.8f, cy - s * 0.8f, cx - s * 0.8f, cy + s * 0.8f, stroke);
            } else if (kind == '<') {
                p.reset(); p.moveTo(cx + s * 0.35f, cy - s * 0.85f); p.lineTo(cx - s * 0.45f, cy); p.lineTo(cx + s * 0.35f, cy + s * 0.85f);
                c.drawPath(p, stroke);
            } else {
                // 톱니바퀴: 톱니 8개 + 가운데 구멍
                fill.setColor(Ui.TX);
                float ro = s * 1.05f, ri = s * 0.78f, tw = 0.22f;
                p.reset();
                for (int i = 0; i < 8; i++) {
                    double a0 = Math.PI * 2 * i / 8 - tw, a1 = Math.PI * 2 * i / 8 + tw;
                    double b0 = Math.PI * 2 * (i + 0.5) / 8 - tw, b1 = Math.PI * 2 * (i + 0.5) / 8 + tw;
                    float[][] pts = {{(float) Math.cos(a0) * ro, (float) Math.sin(a0) * ro}, {(float) Math.cos(a1) * ro, (float) Math.sin(a1) * ro},
                            {(float) Math.cos(b0) * ri, (float) Math.sin(b0) * ri}, {(float) Math.cos(b1) * ri, (float) Math.sin(b1) * ri}};
                    if (i == 0) p.moveTo(cx + pts[0][0], cy + pts[0][1]); else p.lineTo(cx + pts[0][0], cy + pts[0][1]);
                    p.lineTo(cx + pts[1][0], cy + pts[1][1]); p.lineTo(cx + pts[2][0], cy + pts[2][1]); p.lineTo(cx + pts[3][0], cy + pts[3][1]);
                }
                p.close();
                p.addCircle(cx, cy, s * 0.36f, Path.Direction.CCW);
                p.setFillType(Path.FillType.EVEN_ODD);
                c.drawPath(p, fill);
            }
        }
    }

    /** 유닛 목록 → 아이콘 줄 항목 */
    static IconRow units(Context c, Data d, String[] us, float sizeDp, boolean labels, Set<String> stars, Data.Comp itemsFrom, Set<String> highlight) {
        IconRow row = new IconRow(c, sizeDp, labels);
        row.oneLine = true;
        for (String u : us) row.es.add(unitEntry(d, u, stars, itemsFrom, highlight));
        return row;
    }

    static IconRow.E unitEntry(Data d, String u, Set<String> stars, Data.Comp itemsFrom, Set<String> highlight) {
        IconRow.E e = new IconRow.E();
        Data.Unit du = d.units.get(u);
        e.b = Icons.get('u', u);
        e.api = u;
        e.lock = du != null && du.unlock != null;
        e.label = du == null ? u : du.name;
        e.border = du == null ? Ui.LN : Ui.costColor(du.cost);
        e.stars = stars != null && stars.contains(u) ? 3 : 0;
        e.hl = highlight != null && highlight.contains(u);
        if (itemsFrom != null) {
            Data.Build[] bs = itemsFrom.builds.get(u);
            // 아이템 2개 이상을 드는 유닛만 표시 (게임의 3% 이상, 1개짜리 보조 아이템은 생략)
            // 새 데이터에는 추천 아이템을 보여 줄 챔피언 목록(rec)이 있음
            boolean show = bs != null && bs.length > 0 && (itemsFrom.rec != null ? itemsFrom.rec.contains(u) : bs[0].n >= itemsFrom.bn * 0.03f && bs[0].items.length >= 2);
            if (show) {
                e.items = new Bitmap[bs[0].items.length];
                for (int k = 0; k < e.items.length; k++) e.items[k] = Icons.get('i', bs[0].items[k]);
            }
        }
        return e;
    }

    static IconRow.E itemEntry(Data d, String i, String sub) {
        IconRow.E e = new IconRow.E();
        Data.Item di = d.items.get(i);
        e.b = Icons.get('i', i);
        e.api = i;
        e.label = di == null ? i : di.name;
        e.border = Ui.LN;
        e.sub = sub;
        return e;
    }
}
