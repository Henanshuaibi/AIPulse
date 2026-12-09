package cn.aipulse.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

public final class Models {

    private Models() {}

    public static final class NewsItem {
        public String id = "";
        public String title = "";
        public String titleZh = "";
        public String summary = "";
        public String summaryZh = "";
        public String content = "";
        public String contentZh = "";
        public String url = "";
        public String sourceId = "";
        public String sourceName = "";
        public String category = "digest";
        public String lang = "en";
        public String publishedAt = "";
        public long publishedMs = 0L;
        public List<String> tags = new ArrayList<String>();

        public boolean isEnglish() {
            return "en".equalsIgnoreCase(lang);
        }
    }

    public static final class NewsFeed {
        public String updatedAt = "";
        public List<NewsItem> items = new ArrayList<NewsItem>();
    }

    public static final class CompositeModel {
        public int rank;
        public String canonicalId = "";
        public String displayName = "";
        public String vendor = "Other";
        public double compositeScore;
        public int coverage;
        public boolean deprecated;
        public boolean aaDeprecated;
        public String aaTier = "";
        public String releaseDate = "";
        public List<String> tags = new ArrayList<String>();

        public boolean hasAa;
        public double aaScore;
        public double aaNorm;
        public int aaRank;
        public double aaCoding = Double.NaN;
        public double aaAgentic = Double.NaN;
        public double aaHle = Double.NaN;
        public double aaGpqa = Double.NaN;
        public double aaTerminal = Double.NaN;
        public double aaMmmu = Double.NaN;
        public double aaTps = Double.NaN;
        public double aaPrice = Double.NaN;

        public boolean hasArena;
        public double arenaElo;
        public double arenaNorm;
        public int arenaRank;
        public double arenaCi = Double.NaN;
        public int arenaVotes;
        public double arenaCoding = Double.NaN;
        public double arenaHard = Double.NaN;
        public double arenaWebdev = Double.NaN;
        public double arenaVision = Double.NaN;

        public boolean hasLivebench;
        public double livebenchScore;
        public double livebenchNorm;
        public int livebenchRank;
        public Map<String, Double> livebenchCats = new LinkedHashMap<String, Double>();

        public boolean hasSwe;
        public double sweScore;
        public double sweNorm;
        public int sweRank;
        public String sweAgent = "";
        public String sweDate = "";
    }

    public static final class SingleBoardRow {
        public int rank;
        public String canonicalId = "";
        public String name = "";
        public String subTitle = "";
        public String vendor = "Other";
        public double primaryScore;
        public double coding = Double.NaN;
        public double agentic = Double.NaN;
        public double tps = Double.NaN;
        public double price = Double.NaN;
        public double ci = Double.NaN;
        public int votes;
        public boolean deprecated;
        public boolean openWeights;
        public boolean reasoning;
        public String date = "";
        public Map<String, Double> categories = new LinkedHashMap<String, Double>();
    }

    public static final class LeaderboardData {
        public String updatedAt = "";
        public String aaUpdated = "";
        public String arenaUpdated = "";
        public String livebenchUpdated = "";
        public String sweUpdated = "";
        public List<CompositeModel> composite = new ArrayList<CompositeModel>();
        public List<SingleBoardRow> aa = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> arenaText = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> arenaWebdev = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> arenaVision = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> livebench = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> sealMc = new ArrayList<SingleBoardRow>();
        public List<SingleBoardRow> swebench = new ArrayList<SingleBoardRow>();
    }

    public static final class SourceStatus {
        public String group = "";
        public String name = "";
        public String status = "";
        public int count;
        public String updatedAt = "";
        public String error = "";
    }

    public static final class SyncMeta {
        public String generatedAt = "";
        public int compositeModels;
        public int multiBoardModels;
        public int newsItems;
        public List<SourceStatus> sources = new ArrayList<SourceStatus>();
    }

    public static NewsFeed parseNews(String jsonStr) {
        NewsFeed feed = new NewsFeed();
        if (jsonStr == null || jsonStr.trim().isEmpty()) return feed;
        try {
            JSONObject root = new JSONObject(jsonStr);
            feed.updatedAt = root.optString("updated_at", "");
            JSONArray arr = root.optJSONArray("items");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    NewsItem it = new NewsItem();
                    it.id = o.optString("id", "");
                    it.title = o.optString("title", "");
                    it.titleZh = o.optString("title_zh", "");
                    it.summary = o.optString("summary", "");
                    it.summaryZh = o.optString("summary_zh", "");
                    it.content = o.optString("content", "");
                    it.contentZh = o.optString("content_zh", "");
                    it.url = o.optString("url", "");
                    it.sourceId = o.optString("source_id", "");
                    it.sourceName = o.optString("source_name", "");
                    it.category = o.optString("category", "digest");
                    it.lang = o.optString("lang", "en");
                    it.publishedAt = o.optString("published_at", "");
                    it.publishedMs = parseIsoMillis(it.publishedAt);
                    JSONArray tags = o.optJSONArray("tags");
                    if (tags != null) {
                        for (int j = 0; j < tags.length(); j++) {
                            String tg = tags.optString(j, "");
                            if (!tg.isEmpty()) it.tags.add(tg);
                        }
                    }
                    if (!it.title.isEmpty()) {
                        feed.items.add(it);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return feed;
    }

    public static LeaderboardData parseLeaderboards(String jsonStr) {
        LeaderboardData data = new LeaderboardData();
        if (jsonStr == null || jsonStr.trim().isEmpty()) return data;
        try {
            JSONObject root = new JSONObject(jsonStr);
            data.updatedAt = root.optString("updated_at", "");
            JSONObject bm = root.optJSONObject("boards_meta");
            if (bm != null) {
                data.aaUpdated = optNestedString(bm, "aa", "updated_at");
                data.arenaUpdated = optNestedString(bm, "lmarena", "updated_at");
                data.livebenchUpdated = optNestedString(bm, "seal_hle", "updated_at");
                if (data.livebenchUpdated.isEmpty()) data.livebenchUpdated = optNestedString(bm, "livebench", "updated_at");
                data.sweUpdated = optNestedString(bm, "swe_atlas", "updated_at");
                if (data.sweUpdated.isEmpty()) data.sweUpdated = optNestedString(bm, "swebench", "updated_at");
            }

            JSONArray compArr = root.optJSONArray("composite");
            if (compArr != null) {
                for (int i = 0; i < compArr.length(); i++) {
                    JSONObject o = compArr.optJSONObject(i);
                    if (o == null) continue;
                    CompositeModel m = new CompositeModel();
                    m.rank = o.optInt("rank", i + 1);
                    m.canonicalId = o.optString("canonical_id", "");
                    m.displayName = o.optString("display_name", "");
                    m.vendor = o.optString("vendor", "Other");
                    m.compositeScore = o.optDouble("composite_score", 0.0);
                    m.coverage = o.optInt("coverage", 1);
                    m.deprecated = o.optBoolean("deprecated", false);
                    m.aaDeprecated = o.optBoolean("aa_deprecated", false);
                    m.aaTier = o.optString("aa_tier", "");
                    m.releaseDate = o.optString("release_date", "");
                    JSONArray tags = o.optJSONArray("tags");
                    if (tags != null) {
                        for (int j = 0; j < tags.length(); j++) {
                            String tg = tags.optString(j, "");
                            if (!tg.isEmpty()) m.tags.add(tg);
                        }
                    }
                    JSONObject b = o.optJSONObject("boards");
                    if (b != null) {
                        JSONObject aa = b.optJSONObject("aa");
                        if (aa != null) {
                            m.hasAa = true;
                            m.aaScore = aa.optDouble("score", 0.0);
                            m.aaNorm = aa.optDouble("norm", 0.0);
                            m.aaRank = aa.optInt("rank", 0);
                            m.aaCoding = optNullableDouble(aa, "coding");
                            m.aaAgentic = optNullableDouble(aa, "agentic");
                            m.aaHle = optNullableDouble(aa, "hle");
                            m.aaGpqa = optNullableDouble(aa, "gpqa");
                            m.aaTerminal = optNullableDouble(aa, "terminal_bench");
                            m.aaMmmu = optNullableDouble(aa, "mmmu_pro");
                            m.aaTps = optNullableDouble(aa, "tps");
                            m.aaPrice = optNullableDouble(aa, "price_blended");
                        }
                        JSONObject ar = b.optJSONObject("lmarena");
                        if (ar != null) {
                            m.hasArena = true;
                            m.arenaElo = ar.optDouble("score", 0.0);
                            m.arenaNorm = ar.optDouble("norm", 0.0);
                            m.arenaRank = ar.optInt("rank", 0);
                            m.arenaCi = optNullableDouble(ar, "ci");
                            m.arenaVotes = ar.optInt("votes", 0);
                            m.arenaCoding = optNullableDouble(ar, "coding_elo");
                            m.arenaHard = optNullableDouble(ar, "hard_elo");
                            m.arenaWebdev = optNullableDouble(ar, "webdev_elo");
                            m.arenaVision = optNullableDouble(ar, "vision_elo");
                        }
                        JSONObject lb = b.optJSONObject("livebench");
                        if (lb != null) {
                            m.hasLivebench = true;
                            m.livebenchScore = lb.optDouble("score", 0.0);
                            m.livebenchNorm = lb.optDouble("norm", 0.0);
                            m.livebenchRank = lb.optInt("rank", 0);
                            m.livebenchCats = parseDoubleMap(lb.optJSONObject("categories"));
                        }
                        JSONObject sw = b.optJSONObject("swebench");
                        if (sw != null) {
                            m.hasSwe = true;
                            m.sweScore = sw.optDouble("score", 0.0);
                            m.sweNorm = sw.optDouble("norm", 0.0);
                            m.sweRank = sw.optInt("rank", 0);
                            m.sweAgent = sw.optString("agent_model", "");
                            m.sweDate = sw.optString("date", "");
                        }
                    }
                    if (!m.displayName.isEmpty()) {
                        data.composite.add(m);
                    }
                }
            }

            JSONObject boards = root.optJSONObject("boards");
            if (boards != null) {
                parseAaRows(boards.optJSONArray("aa"), data.aa);
                parseArenaRows(boards.optJSONArray("lmarena_text"), data.arenaText);
                parseArenaRows(boards.optJSONArray("lmarena_webdev"), data.arenaWebdev);
                parseArenaRows(boards.optJSONArray("lmarena_vision"), data.arenaVision);
                JSONArray hleArr = boards.optJSONArray("seal_hle");
                parseLivebenchRows(hleArr != null ? hleArr : boards.optJSONArray("livebench"), data.livebench);
                parseLivebenchRows(boards.optJSONArray("seal_mc"), data.sealMc);
                JSONArray sweArr = boards.optJSONArray("swe_atlas");
                parseSweRows(sweArr != null ? sweArr : boards.optJSONArray("swebench"), data.swebench);
            }
        } catch (Throwable ignored) {
        }
        return data;
    }

    public static SyncMeta parseMeta(String jsonStr) {
        SyncMeta meta = new SyncMeta();
        if (jsonStr == null || jsonStr.trim().isEmpty()) return meta;
        try {
            JSONObject root = new JSONObject(jsonStr);
            meta.generatedAt = root.optString("generated_at", "");
            JSONObject counts = root.optJSONObject("counts");
            if (counts != null) {
                meta.compositeModels = counts.optInt("composite_models", 0);
                meta.multiBoardModels = counts.optInt("multi_board_models", 0);
                meta.newsItems = counts.optInt("news_items", 0);
            }
            JSONObject lbs = root.optJSONObject("leaderboards");
            if (lbs != null) {
                Iterator<String> it = lbs.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    JSONObject o = lbs.optJSONObject(k);
                    if (o == null) continue;
                    SourceStatus st = new SourceStatus();
                    st.group = "榜单";
                    st.name = boardDisplayName(k);
                    st.status = o.optString("status", "");
                    st.count = o.optInt("count", 0);
                    st.updatedAt = o.optString("source_updated_at", "");
                    st.error = o.optString("error", "");
                    meta.sources.add(st);
                }
            }
            JSONObject ns = root.optJSONObject("news_sources");
            if (ns != null) {
                Iterator<String> it = ns.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    JSONObject o = ns.optJSONObject(k);
                    if (o == null) continue;
                    SourceStatus st = new SourceStatus();
                    st.group = "快报";
                    st.name = o.optString("name", k);
                    st.status = o.optString("status", "");
                    st.count = o.optInt("count", 0);
                    st.updatedAt = o.optString("source_updated_at", "");
                    st.error = o.optString("error", "");
                    meta.sources.add(st);
                }
            }
        } catch (Throwable ignored) {
        }
        return meta;
    }

    private static String boardDisplayName(String key) {
        if ("aa".equals(key)) return "Artificial Analysis (官方)";
        if ("lmarena".equals(key)) return "LMArena (Arena AI)";
        if ("seal_hle".equals(key) || "livebench".equals(key)) return "Scale SEAL 前沿 (HLE/MC)";
        if ("swe_atlas".equals(key) || "swebench".equals(key)) return "Scale SWE Atlas (代码工程)";
        return key;
    }

    private static void parseAaRows(JSONArray arr, List<SingleBoardRow> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            SingleBoardRow r = new SingleBoardRow();
            r.rank = o.optInt("rank", i + 1);
            r.canonicalId = o.optString("canonical_id", "");
            r.name = o.optString("name", "");
            r.vendor = o.optString("vendor", "Other");
            r.primaryScore = o.optDouble("intelligence", 0.0);
            r.coding = optNullableDouble(o, "coding");
            r.agentic = optNullableDouble(o, "agentic");
            r.tps = optNullableDouble(o, "tps");
            r.price = optNullableDouble(o, "price_blended");
            r.deprecated = o.optBoolean("deprecated", false);
            r.openWeights = o.optBoolean("open_weights", false);
            r.reasoning = o.optBoolean("reasoning", false);
            r.date = o.optString("release_date", "");
            out.add(r);
        }
    }

    private static void parseArenaRows(JSONArray arr, List<SingleBoardRow> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            SingleBoardRow r = new SingleBoardRow();
            r.rank = o.optInt("rank", i + 1);
            r.canonicalId = o.optString("canonical_id", "");
            r.name = o.optString("name", "");
            r.vendor = o.optString("vendor", "Other");
            r.primaryScore = o.optDouble("elo", 0.0);
            r.ci = optNullableDouble(o, "ci");
            r.votes = o.optInt("votes", 0);
            r.date = o.optString("publish_date", "");
            out.add(r);
        }
    }

    private static void parseLivebenchRows(JSONArray arr, List<SingleBoardRow> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            SingleBoardRow r = new SingleBoardRow();
            r.rank = o.optInt("rank", i + 1);
            r.canonicalId = o.optString("canonical_id", "");
            r.name = o.optString("name", "");
            r.vendor = o.optString("vendor", "Other");
            r.primaryScore = o.optDouble("global_avg", 0.0);
            r.categories = parseDoubleMap(o.optJSONObject("categories"));
            out.add(r);
        }
    }

    private static void parseSweRows(JSONArray arr, List<SingleBoardRow> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            SingleBoardRow r = new SingleBoardRow();
            r.rank = o.optInt("rank", i + 1);
            r.canonicalId = o.optString("canonical_id", "");
            r.name = o.optString("base_model", "");
            r.subTitle = o.optString("agent_model", "");
            r.vendor = o.optString("vendor", "Other");
            r.primaryScore = o.optDouble("resolved", 0.0);
            r.date = o.optString("date", "");
            r.openWeights = o.optBoolean("open_weights", false);
            out.add(r);
        }
    }

    private static String optNestedString(JSONObject root, String k1, String k2) {
        JSONObject sub = root.optJSONObject(k1);
        return sub == null ? "" : sub.optString(k2, "");
    }

    private static double optNullableDouble(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return Double.NaN;
        double v = o.optDouble(key, Double.NaN);
        return Double.isNaN(v) || Double.isInfinite(v) ? Double.NaN : v;
    }

    private static Map<String, Double> parseDoubleMap(JSONObject o) {
        if (o == null) return Collections.emptyMap();
        Map<String, Double> map = new LinkedHashMap<String, Double>();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            double v = optNullableDouble(o, k);
            if (!Double.isNaN(v)) map.put(k, v);
        }
        return map;
    }

    public static long parseIsoMillis(String iso) {
        if (iso == null || iso.trim().isEmpty()) return 0L;
        String clean = iso.trim();
        if (clean.endsWith("Z")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        int dot = clean.indexOf('.');
        if (dot > 0) {
            clean = clean.substring(0, dot);
        }
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd"};
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                java.util.Date d = sdf.parse(clean);
                if (d != null) return d.getTime();
            } catch (ParseException ignored) {
            }
        }
        return 0L;
    }

    public static String formatRelativeTime(long epochMs, String rawFallback) {
        if (epochMs <= 0L) {
            if (rawFallback != null && rawFallback.length() >= 10) {
                return rawFallback.substring(0, 10);
            }
            return "";
        }
        long diffMin = (System.currentTimeMillis() - epochMs) / 60000L;
        if (diffMin < 1) return "刚刚";
        if (diffMin < 60) return diffMin + "分钟前";
        long diffHr = diffMin / 60L;
        if (diffHr < 24) return diffHr + "小时前";
        long diffDay = diffHr / 24L;
        if (diffDay == 1) return "昨天";
        if (diffDay < 7) return diffDay + "天前";
        SimpleDateFormat sdf = new SimpleDateFormat("MM-dd", Locale.US);
        return sdf.format(new java.util.Date(epochMs));
    }

    public static String formatLocalDateTime(long epochMs, String fallback) {
        if (epochMs <= 0L) return fallback == null ? "" : fallback;
        SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        return sdf.format(new java.util.Date(epochMs));
    }
}
