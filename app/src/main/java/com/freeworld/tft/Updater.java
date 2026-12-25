package com.freeworld.tft;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 하루 한 번, 앱(버블)을 켤 때만 최신 통계 데이터를 받아 옵니다.
 * - 매일 자정에 만들어 올려 둔 data.json(압축 전송 약 330KB)과 새 아이콘만 받음
 * - 패널을 열고 닫는 동안에는 통신하지 않음 (게임 중 통신 없음)
 * - 받은 데이터는 이전 것을 덮어써서 용량이 늘지 않음. 실패하면 기존 데이터를 그대로 씀
 */
final class Updater {
    /**
     * 데이터를 받는 주소. 위에서부터 차례로 시도하고, 한 곳이 막히거나 파일이 잘못됐으면 다음 주소로 넘어감.
     * 주소는 여기 한 곳만 고치면 됨. https로 시작하고 '/'로 끝나야 하며, 빈 칸("")은 건너뜀.
     * 바꾼 뒤에는 docs/meta.js, docs/home.js의 주소와 개인정보처리방침의 서비스 이름도 맞출 것.
     */
    static final String[] BASES = {
            "https://tft-data.freeworldtft.workers.dev/", // 1) 새 주소
            "", // 2) 예비 주소
            "https://raw.githubusercontent.com/freeworldtft/freeworld-tft/data/", // 3) GitHub
    };

    interface Done { void run(String msg, boolean changed); }

    private static volatile boolean running = false;

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()); }

    static File dataFile(Context c) { return new File(c.getFilesDir(), "data.json"); }

    static File iconDir(Context c) { return new File(c.getFilesDir(), "icons"); }

    /** 앱에 들어 있는 기본 데이터 날짜 (= 버전 이름) */
    static String bundledDate(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    /** 내려받은 데이터가 앱 기본 데이터보다 새로우면 그걸 씀 */
    static boolean useDownloaded(Context c) {
        String d = sp(c).getString("fileDate", "");
        return dataFile(c).exists() && d.compareTo(bundledDate(c)) > 0;
    }

    /** 지금 쓰고 있는 데이터 날짜 */
    static String currentLabel(Context c) {
        return useDownloaded(c) ? sp(c).getString("fileDate", "") : bundledDate(c);
    }

    /** 설치된 앱의 버전 번호 (yyMMddHH) */
    static long myVersionCode(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    static SharedPreferences sp(Context c) { return c.getSharedPreferences("fw", Context.MODE_PRIVATE); }

    static void log(String m) { android.util.Log.i("FWUpdate", m); }

    static void check(Context c, boolean force, Done done) {
        log("check force=" + force);
        Context app = c.getApplicationContext();
        SharedPreferences sp = sp(app);
        if (!force) {
            if (!sp.getBoolean("autoUpdate", true)) return;
            // 새 데이터는 하루 한 번(자정) 만들어지므로, 앱을 켤 때 1시간에 한 번까지만 확인
            long last = sp.getLong("lastCheckMs", 0);
            if (System.currentTimeMillis() - last < 60 * 60 * 1000L) { log("skip: checked recently"); return; }
            if (sp.getBoolean("wifiOnly", false) && !onWifi(app)) return;
        }
        if (running) return;
        running = true;
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String msg = null; boolean changed = false;
            for (String base : BASES) {
                if (base.isEmpty()) continue;
                try {
                    Result r = update(app, sp, base);
                    msg = r.msg; changed = r.changed;
                    sp.edit().putLong("lastCheckMs", System.currentTimeMillis()).apply();
                    break;
                } catch (Exception e) {
                    log("fail " + base + " " + e); // 다음 주소로
                }
            }
            if (msg == null) msg = "새 통계를 받지 못했습니다. 저장된 통계(" + currentLabel(app) + ")를 보여 드립니다";
            sp.edit().putString("lastResult", msg).apply();
            log("done changed=" + changed + " " + msg);
            running = false;
            final String m = msg; final boolean ch = changed;
            if (done != null) main.post(() -> done.run(m, ch));
        }, "fw-update").start();
    }

    private static final class Result {
        final String msg; final boolean changed;
        Result(String msg, boolean changed) { this.msg = msg; this.changed = changed; }
    }

    /** 주소 한 곳에서 확인하고 받음. 하나라도 잘못되면 예외를 던지고 기존 데이터는 그대로 둠 */
    private static Result update(Context app, SharedPreferences sp, String base) throws Exception {
        JSONObject ver = new JSONObject(new String(get(base + "version.json"), StandardCharsets.UTF_8));
        String remote = ver.optString("date");
        if (!remote.matches("\\d{4}-\\d{2}-\\d{2}")) throw new Exception("데이터 날짜 없음"); // 차단 안내 화면 등 엉뚱한 응답을 거름
        // 새 버전 알림과 공지 (없으면 지움)
        JSONObject ap = ver.optJSONObject("app"), nt = ver.optJSONObject("notice");
        sp.edit()
                .putLong("appCode", ap == null ? 0 : ap.optLong("code")).putString("appUrl", ap == null ? "" : ap.optString("url"))
                .putString("appNotes", ap == null ? "" : ap.optString("notes"))
                .putString("noticeId", nt == null ? "" : nt.optString("id")).putString("noticeText", nt == null ? "" : nt.optString("text"))
                .putString("noticeUrl", nt == null ? "" : nt.optString("url"))
                .putString("creatorText", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("text"))
                .putString("creatorUrl", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("url"))
                .putString("creatorLink", ver.optJSONObject("creator") == null ? "" : ver.optJSONObject("creator").optString("link"))
                .apply();
        log("app=" + ap + " notice=" + (nt == null ? null : nt.optString("id")));
        String local = useDownloaded(app) ? sp.getString("fileDate", "") : bundledDate(app);
        log("remote=" + remote + " local=" + local);
        if (remote.compareTo(local) <= 0) {
            String tm = remote.equals(local) ? ver.optString("time") : "";
            return new Result("이미 최신 데이터입니다 (" + local + (tm.isEmpty() ? "" : " " + tm) + ")", false);
        }
        // 1) 데이터: 임시 파일로 받고 내용이 정상일 때만 교체
        byte[] body = get(base + "data.json");
        JSONObject test = new JSONObject(new String(body, StandardCharsets.UTF_8));
        if (!remote.equals(test.getJSONObject("meta").optString("date"))) throw new Exception("데이터 날짜 불일치");
        test = null;
        // 2) 아이콘: 앱에 없고 아직 안 받은 것만 받음. 더 이상 안 쓰는 아이콘은 지움
        JSONArray icons = ver.optJSONArray("icons");
        Set<String> need = new HashSet<>();
        AssetManager am = app.getAssets();
        int got = 0;
        for (int i = 0; icons != null && i < icons.length(); i++) {
            String p = icons.getString(i); // 예: u/da_ashe19
            need.add(p);
            File f = new File(iconDir(app), p + ".webp");
            if (f.exists() || inAssets(am, p)) continue;
            f.getParentFile().mkdirs();
            write(f, get(base + "icons/" + p + ".webp"));
            got++;
        }
        clean(iconDir(app), iconDir(app), need);
        File tmp = new File(app.getFilesDir(), "data.tmp");
        write(tmp, body);
        File dst = dataFile(app);
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) throw new Exception("저장 실패");
        sp.edit().putString("fileDate", remote).apply();
        Data.reset();
        return new Result("데이터를 최신으로 바꿨습니다 (" + ver.optString("patch") + " 패치 · " + remote + (got > 0 ? " · 새 아이콘 " + got + "개" : "") + ")", true);
    }

    private static Set<String> assetIndex;

    private static synchronized boolean inAssets(AssetManager am, String p) {
        if (assetIndex == null) {
            assetIndex = new HashSet<>();
            for (String t : new String[]{"u", "i", "t", "a"}) {
                try { for (String f : am.list("icons/" + t)) assetIndex.add(t + "/" + f.replace(".webp", "")); } catch (Exception ignored) {}
            }
        }
        return assetIndex.contains(p);
    }

    private static void clean(File root, File dir, Set<String> need) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { clean(root, f, need); continue; }
            String rel = f.getAbsolutePath().substring(root.getAbsolutePath().length() + 1).replace('\\', '/').replace(".webp", "");
            if (!need.contains(rel)) f.delete();
        }
    }

    private static boolean onWifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) { return false; }
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url + "?t=" + System.currentTimeMillis()).openConnection(); // 매번 새 주소로 물어 중간 서버(CDN)의 예전 응답을 피함
        h.setConnectTimeout(8000);
        h.setReadTimeout(15000);
        h.setRequestProperty("Accept-Encoding", "gzip");
        h.setRequestProperty("Cache-Control", "no-cache");
        h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            if ("gzip".equalsIgnoreCase(h.getContentEncoding())) in = new java.util.zip.GZIPInputStream(in);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 16);
            byte[] buf = new byte[1 << 15];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } finally { h.disconnect(); }
    }

    private static void write(File f, byte[] b) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
    }
}
