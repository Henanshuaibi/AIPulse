package cn.aipulse.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * On-demand free EN->ZH translator with persistent disk cache.
 * Primary: MyMemory (with de= contact param, China-accessible without proxy).
 * Fallback: Google Translate gtx endpoint.
 */
public final class TranslatorClient {

    private static final String CACHE_FILE = "translation_cache.json";
    private static final String MYMEMORY_CONTACT = "aipulse@users.noreply.github.com";
    private static final int MAX_CACHE_ENTRIES = 400;
    private static final int MAX_CHUNK_LEN = 450;

    private final File cacheFile;
    private final Map<String, String> cache = new LinkedHashMap<String, String>();

    public TranslatorClient(Context ctx) {
        this.cacheFile = new File(ctx.getApplicationContext().getFilesDir(), CACHE_FILE);
        loadCache();
    }

    public synchronized String getCached(String key) {
        return key == null ? null : cache.get(key);
    }

    public String translateToChinese(String cacheKey, String text) {
        if (text == null || text.trim().isEmpty()) return "";
        String cached = getCached(cacheKey);
        if (cached != null && !cached.isEmpty()) return cached;

        List<String> chunks = splitChunks(text.trim(), MAX_CHUNK_LEN);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            String ch = chunks.get(i);
            String translated = translateSingleChunk(ch);
            if (translated == null || translated.trim().isEmpty()) {
                return null;
            }
            if (i > 0) {
                out.append(text.contains("\n") ? "\n\n" : " ");
            }
            out.append(translated.trim());
        }
        String result = out.toString().trim();
        if (!result.isEmpty() && cacheKey != null && !cacheKey.isEmpty()) {
            putCache(cacheKey, result);
        }
        return result;
    }

    private String translateSingleChunk(String chunk) {
        String mm = tryMyMemory(chunk);
        if (mm != null) return mm;
        return tryGoogleGtx(chunk);
    }

    private String tryMyMemory(String chunk) {
        HttpURLConnection conn = null;
        try {
            String urlStr = "https://api.mymemory.translated.net/get?q="
                    + URLEncoder.encode(chunk, "UTF-8")
                    + "&langpair=en|zh-CN&de="
                    + URLEncoder.encode(MYMEMORY_CONTACT, "UTF-8");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6500);
            conn.setReadTimeout(9500);
            conn.setRequestProperty("User-Agent", "AIPulse-Android/1.0");
            if (conn.getResponseCode() != 200) return null;
            String body = readStream(conn.getInputStream());
            JSONObject root = new JSONObject(body);
            if (root.optInt("responseStatus", 0) != 200) return null;
            JSONObject rd = root.optJSONObject("responseData");
            if (rd == null) return null;
            String text = rd.optString("translatedText", "").trim();
            if (text.isEmpty()) return null;
            String up = text.toUpperCase();
            if (up.contains("MYMEMORY WARNING") || up.contains("QUERY LENGTH LIMIT")) {
                return null;
            }
            return text;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String tryGoogleGtx(String chunk) {
        HttpURLConnection conn = null;
        try {
            String urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=zh-CN&dt=t&q="
                    + URLEncoder.encode(chunk, "UTF-8");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8500);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)");
            if (conn.getResponseCode() != 200) return null;
            String body = readStream(conn.getInputStream());
            JSONArray root = new JSONArray(body);
            JSONArray segs = root.optJSONArray(0);
            if (segs == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < segs.length(); i++) {
                JSONArray seg = segs.optJSONArray(i);
                if (seg != null && !seg.isNull(0)) {
                    sb.append(seg.optString(0, ""));
                }
            }
            String res = sb.toString().trim();
            return res.isEmpty() ? null : res;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<String> splitChunks(String text, int maxLen) {
        List<String> out = new ArrayList<String>();
        if (text.length() <= maxLen) {
            out.add(text);
            return out;
        }
        String[] paras = text.split("\n+");
        StringBuilder buf = new StringBuilder();
        for (String p : paras) {
            String para = p.trim();
            if (para.isEmpty()) continue;
            if (para.length() <= maxLen) {
                if (buf.length() == 0) {
                    buf.append(para);
                } else if (buf.length() + 2 + para.length() <= maxLen) {
                    buf.append("\n\n").append(para);
                } else {
                    out.add(buf.toString());
                    buf.setLength(0);
                    buf.append(para);
                }
            } else {
                if (buf.length() > 0) {
                    out.add(buf.toString());
                    buf.setLength(0);
                }
                int start = 0;
                while (start < para.length()) {
                    int end = Math.min(para.length(), start + maxLen);
                    if (end < para.length()) {
                        int cut = para.lastIndexOf(". ", end);
                        if (cut <= start + maxLen / 2) cut = para.lastIndexOf(' ', end);
                        if (cut > start + maxLen / 3) end = cut + 1;
                    }
                    String piece = para.substring(start, end).trim();
                    if (!piece.isEmpty()) out.add(piece);
                    start = end;
                }
            }
        }
        if (buf.length() > 0) out.add(buf.toString());
        return out;
    }

    private synchronized void loadCache() {
        if (!cacheFile.isFile()) return;
        try (FileInputStream fis = new FileInputStream(cacheFile)) {
            JSONObject obj = new JSONObject(readStream(fis));
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = obj.optString(k, "");
                if (!v.isEmpty()) cache.put(k, v);
            }
        } catch (Throwable ignored) {
        }
    }

    private synchronized void putCache(String key, String value) {
        cache.put(key, value);
        while (cache.size() > MAX_CACHE_ENTRIES) {
            Iterator<String> it = cache.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            } else {
                break;
            }
        }
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, String> e : cache.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
            try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String readStream(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
