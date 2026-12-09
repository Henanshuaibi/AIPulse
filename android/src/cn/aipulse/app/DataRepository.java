package cn.aipulse.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

public final class DataRepository {

    private static final String PREFS = "aipulse_prefs";
    private static final String KEY_READ_IDS = "read_ids";
    private static final String KEY_LAST_SYNC = "last_sync_ms";
    private static final String KEY_THEME_MODE = "theme_mode"; // 0=auto, 1=light, 2=dark
    private static final String KEY_GLOBAL_TRANS = "global_translate";

    private static final String[] BASE_URLS = {
            "https://henanshuaibi.github.io/AIPulse/data/",
            "https://raw.githubusercontent.com/Henanshuaibi/AIPulse/data/data/",
            "https://cdn.jsdelivr.net/gh/Henanshuaibi/AIPulse@data/data/"
    };

    private static final String FILE_NEWS = "news_cache.json";
    private static final String FILE_LB = "leaderboards_cache.json";
    private static final String FILE_META = "meta_cache.json";

    private final Context appContext;
    private final SharedPreferences prefs;

    public static final class RefreshResult {
        public boolean ok;
        public String sourceLabel = "";
        public String error = "";
        public Models.NewsFeed news;
        public Models.LeaderboardData leaderboards;
        public Models.SyncMeta meta;
    }

    public DataRepository(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public Models.NewsFeed loadCachedNews() {
        String raw = readDiskOrSeed(FILE_NEWS, "seed_news.json");
        return Models.parseNews(raw);
    }

    public Models.LeaderboardData loadCachedLeaderboards() {
        String raw = readDiskOrSeed(FILE_LB, "seed_leaderboards.json");
        return Models.parseLeaderboards(raw);
    }

    public Models.SyncMeta loadCachedMeta() {
        String raw = readDiskOrSeed(FILE_META, "seed_meta.json");
        return Models.parseMeta(raw);
    }

    public RefreshResult refreshAll(boolean forceNoCache) {
        RefreshResult res = new RefreshResult();
        String[] labels = {"GitHub Pages", "GitHub Raw", "jsDelivr CDN"};
        String lastErr = "网络不可达";

        for (int i = 0; i < BASE_URLS.length; i++) {
            String base = BASE_URLS[i];
            try {
                String newsRaw = fetchJsonStrict(base + "news.json", forceNoCache, "items");
                String lbRaw = fetchJsonStrict(base + "leaderboards.json", forceNoCache, "composite");
                String metaRaw = null;
                try {
                    metaRaw = fetchJsonStrict(base + "meta.json", forceNoCache, "generated_at");
                } catch (Throwable ignored) {
                }

                writeDisk(FILE_NEWS, newsRaw);
                writeDisk(FILE_LB, lbRaw);
                if (metaRaw != null) {
                    writeDisk(FILE_META, metaRaw);
                }
                prefs.edit().putLong(KEY_LAST_SYNC, System.currentTimeMillis()).apply();

                res.ok = true;
                res.sourceLabel = labels[i];
                res.news = Models.parseNews(newsRaw);
                res.leaderboards = Models.parseLeaderboards(lbRaw);
                res.meta = metaRaw != null ? Models.parseMeta(metaRaw) : loadCachedMeta();
                return res;
            } catch (Throwable t) {
                lastErr = labels[i] + ": " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            }
        }
        res.ok = false;
        res.error = lastErr;
        return res;
    }

    private String fetchJsonStrict(String baseUrl, boolean forceNoCache, String requiredKey) throws Exception {
        String target = forceNoCache
                ? baseUrl + (baseUrl.contains("?") ? "&" : "?") + "t=" + (System.currentTimeMillis() / 1000L)
                : baseUrl;
        HttpURLConnection conn = null;
        try {
            URL url = new URL(target);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(14000);
            conn.setRequestProperty("User-Agent", "AIPulse-Android/1.0");
            if (forceNoCache) {
                conn.setUseCaches(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
            }
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new RuntimeException("HTTP " + code);
            }
            String body = readStream(conn.getInputStream());
            JSONObject probe = new JSONObject(body);
            if (!probe.has(requiredKey)) {
                throw new RuntimeException("Missing key: " + requiredKey);
            }
            return body;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String readDiskOrSeed(String cacheName, String assetName) {
        File f = new File(appContext.getFilesDir(), cacheName);
        if (f.isFile() && f.length() > 10) {
            try (FileInputStream fis = new FileInputStream(f)) {
                return readStream(fis);
            } catch (Throwable ignored) {
            }
        }
        try (InputStream is = appContext.getAssets().open(assetName)) {
            return readStream(is);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void writeDisk(String cacheName, String content) {
        File tmp = new File(appContext.getFilesDir(), cacheName + ".tmp");
        File dst = new File(appContext.getFilesDir(), cacheName);
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(dst);
    }

    private static String readStream(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public long getLastSyncMs() {
        return prefs.getLong(KEY_LAST_SYNC, 0L);
    }

    public boolean isRead(String itemId) {
        if (itemId == null || itemId.isEmpty()) return false;
        Set<String> set = prefs.getStringSet(KEY_READ_IDS, null);
        return set != null && set.contains(itemId);
    }

    public void markRead(String itemId) {
        if (itemId == null || itemId.isEmpty()) return;
        Set<String> existing = prefs.getStringSet(KEY_READ_IDS, null);
        Set<String> next = existing == null ? new HashSet<String>() : new HashSet<String>(existing);
        if (next.size() > 400) {
            next.clear();
        }
        if (next.add(itemId)) {
            prefs.edit().putStringSet(KEY_READ_IDS, next).apply();
        }
    }

    public int getThemeMode() {
        return prefs.getInt(KEY_THEME_MODE, 0);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(KEY_THEME_MODE, mode).apply();
    }

    public boolean isGlobalTranslateOn() {
        return prefs.getBoolean(KEY_GLOBAL_TRANS, false);
    }

    public void setGlobalTranslateOn(boolean on) {
        prefs.edit().putBoolean(KEY_GLOBAL_TRANS, on).apply();
    }
}
