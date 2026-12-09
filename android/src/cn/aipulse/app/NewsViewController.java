package cn.aipulse.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

public final class NewsViewController {

    private static final String[][] CATEGORIES = {
            {"all", "全部"},
            {"digest", "每日汇总"},
            {"community", "X与社区"},
            {"labs", "大厂论文"},
            {"cn", "中文快讯"}
    };

    private final Activity activity;
    private final DataRepository repo;
    private final TranslatorClient translator;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private ThemePalette palette;
    private Models.NewsFeed feed = new Models.NewsFeed();
    private String selectedCategory = "all";
    private String searchQuery = "";
    private boolean globalTranslate;
    private final Map<String, Boolean> perCardTranslate = new HashMap<String, Boolean>();
    private final Set<String> translatingIds = new HashSet<String>();

    private ListView listView;
    private NewsAdapter adapter;
    private LinearLayout chipRow;
    private TextView globalTransBtn;
    private TextView emptyView;
    private final List<Models.NewsItem> filtered = new ArrayList<Models.NewsItem>();

    public NewsViewController(
            Activity activity,
            DataRepository repo,
            TranslatorClient translator,
            ExecutorService executor,
            Handler mainHandler
    ) {
        this.activity = activity;
        this.repo = repo;
        this.translator = translator;
        this.executor = executor;
        this.mainHandler = mainHandler;
        this.globalTranslate = repo.isGlobalTranslateOn();
    }

    public void setFeed(Models.NewsFeed newsFeed) {
        this.feed = newsFeed == null ? new Models.NewsFeed() : newsFeed;
        applyFilter();
    }

    public View buildView(ThemePalette p) {
        this.palette = p;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.bg);

        // Search + Global translate bar
        LinearLayout topCtrl = new LinearLayout(activity);
        topCtrl.setOrientation(LinearLayout.HORIZONTAL);
        topCtrl.setGravity(Gravity.CENTER_VERTICAL);
        topCtrl.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 8),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4));

        EditText searchBox = new EditText(activity);
        searchBox.setHint("搜索快报标题、来源或关键词...");
        searchBox.setHintTextColor(p.textMuted);
        searchBox.setTextColor(p.textMain);
        searchBox.setTextSize(13.5f);
        searchBox.setSingleLine(true);
        searchBox.setText(searchQuery);
        searchBox.setBackground(ThemePalette.roundedStrokeBg(activity, p.surface, p.border, 0.8f, 20));
        searchBox.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 8),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 8));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim();
                applyFilter();
            }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sp.rightMargin = ThemePalette.dp(activity, 8);
        topCtrl.addView(searchBox, sp);

        globalTransBtn = new TextView(activity);
        styleGlobalTransBtn();
        globalTransBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                globalTranslate = !globalTranslate;
                repo.setGlobalTranslateOn(globalTranslate);
                perCardTranslate.clear();
                styleGlobalTransBtn();
                if (adapter != null) adapter.notifyDataSetChanged();
                Toast.makeText(activity, globalTranslate ? "英文快报切换为优先中文译文" : "英文快报恢复默认显示原文", Toast.LENGTH_SHORT).show();
            }
        });
        topCtrl.addView(globalTransBtn);
        root.addView(topCtrl);

        // Category chips
        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 6));
        chipRow = new LinearLayout(activity);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(chipRow);
        root.addView(hsv);
        rebuildChips();

        // Empty hint
        emptyView = new TextView(activity);
        emptyView.setText("当前筛选下暂无快报，可清空搜索或点击右上角刷新");
        emptyView.setTextColor(p.textMuted);
        emptyView.setTextSize(14);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(ThemePalette.dp(activity, 24), ThemePalette.dp(activity, 48),
                ThemePalette.dp(activity, 24), ThemePalette.dp(activity, 48));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);

        // Recycled ListView
        listView = new ListView(activity);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setClipToPadding(false);
        listView.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 14));
        adapter = new NewsAdapter();
        listView.setAdapter(adapter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(listView, lp);

        applyFilter();
        return root;
    }

    private void styleGlobalTransBtn() {
        if (globalTransBtn == null || palette == null) return;
        globalTransBtn.setText(globalTranslate ? "全译" : "原文");
        globalTransBtn.setTextSize(12.5f);
        globalTransBtn.setTypeface(null, Typeface.BOLD);
        globalTransBtn.setGravity(Gravity.CENTER);
        globalTransBtn.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 8),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 8));
        if (globalTranslate) {
            globalTransBtn.setTextColor(Color.WHITE);
            globalTransBtn.setBackground(ThemePalette.roundedBg(activity, palette.accent, 18));
        } else {
            globalTransBtn.setTextColor(palette.textSub);
            globalTransBtn.setBackground(ThemePalette.roundedStrokeBg(activity, palette.surface, palette.border, 0.8f, 18));
        }
    }

    private void rebuildChips() {
        if (chipRow == null || palette == null) return;
        chipRow.removeAllViews();
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (Models.NewsItem it : feed.items) {
            Integer c = counts.get(it.category);
            counts.put(it.category, c == null ? 1 : c + 1);
        }
        for (int i = 0; i < CATEGORIES.length; i++) {
            final String code = CATEGORIES[i][0];
            String label = CATEGORIES[i][1];
            int cnt = "all".equals(code) ? feed.items.size() : (counts.containsKey(code) ? counts.get(code) : 0);
            TextView chip = palette.makeChip(activity, label + " " + cnt, code.equals(selectedCategory));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) cp.leftMargin = ThemePalette.dp(activity, 8);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedCategory = code;
                    rebuildChips();
                    applyFilter();
                }
            });
            chipRow.addView(chip, cp);
        }
    }

    private void applyFilter() {
        filtered.clear();
        String q = searchQuery.toLowerCase(Locale.US);
        for (Models.NewsItem it : feed.items) {
            if (!"all".equals(selectedCategory) && !selectedCategory.equals(it.category)) {
                continue;
            }
            if (!q.isEmpty()) {
                String hay = (it.title + " " + it.titleZh + " " + it.summary + " " + it.summaryZh + " " + it.sourceName)
                        .toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            filtered.add(it);
        }
        if (chipRow != null) rebuildChips();
        if (emptyView != null) emptyView.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private boolean isCardTranslated(Models.NewsItem item) {
        if (!item.isEnglish()) return false;
        Boolean override = perCardTranslate.get(item.id);
        return override != null ? override : globalTranslate;
    }

    private String resolveTitleZh(Models.NewsItem item) {
        if (item.titleZh != null && !item.titleZh.isEmpty()) return item.titleZh;
        return translator.getCached("t:" + item.id);
    }

    private String resolveSummaryZh(Models.NewsItem item) {
        if (item.summaryZh != null && !item.summaryZh.isEmpty()) return item.summaryZh;
        return translator.getCached("s:" + item.id);
    }

    private String resolveContentZh(Models.NewsItem item) {
        if (item.contentZh != null && !item.contentZh.isEmpty()) return item.contentZh;
        return translator.getCached("c:" + item.id);
    }

    private void requestCardTranslation(final Models.NewsItem item) {
        if (translatingIds.contains(item.id)) return;
        translatingIds.add(item.id);
        if (adapter != null) adapter.notifyDataSetChanged();

        executor.execute(new Runnable() {
            @Override
            public void run() {
                String tz = resolveTitleZh(item);
                if (tz == null || tz.isEmpty()) {
                    tz = translator.translateToChinese("t:" + item.id, item.title);
                }
                String sz = resolveSummaryZh(item);
                if ((sz == null || sz.isEmpty()) && item.summary != null && !item.summary.isEmpty()) {
                    if (item.summary.equals(item.title) && tz != null) {
                        sz = tz;
                    } else {
                        sz = translator.translateToChinese("s:" + item.id, item.summary);
                    }
                }
                final boolean ok = (tz != null && !tz.isEmpty()) || (sz != null && !sz.isEmpty());
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        translatingIds.remove(item.id);
                        if (!ok) {
                            perCardTranslate.put(item.id, false);
                            Toast.makeText(activity, "免费翻译暂时不可用，已保留英文原文", Toast.LENGTH_SHORT).show();
                        }
                        if (adapter != null) adapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    private int[] categoryBadgeColors(String category) {
        if ("digest".equals(category)) return new int[]{palette.accentSoft, palette.accentText};
        if ("community".equals(category)) return new int[]{palette.amberSoft, palette.amber};
        if ("labs".equals(category)) return new int[]{palette.greenSoft, palette.green};
        return new int[]{palette.surfaceAlt, palette.textSub};
    }

    private void openReaderDialog(final Models.NewsItem item) {
        repo.markRead(item.id);
        if (adapter != null) adapter.notifyDataSetChanged();

        final boolean[] showZh = {isCardTranslated(item)};
        final boolean[] busy = {false};

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(palette.surface);
        container.setPadding(ThemePalette.dp(activity, 18), ThemePalette.dp(activity, 16),
                ThemePalette.dp(activity, 18), ThemePalette.dp(activity, 14));

        // Top meta row
        LinearLayout metaRow = new LinearLayout(activity);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        int[] cCols = categoryBadgeColors(item.category);
        metaRow.addView(palette.makePill(activity, item.sourceName, cCols[0], cCols[1], 11.5f));

        TextView timeTv = new TextView(activity);
        timeTv.setText("  " + Models.formatLocalDateTime(item.publishedMs, item.publishedAt));
        timeTv.setTextColor(palette.textMuted);
        timeTv.setTextSize(12);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        metaRow.addView(timeTv, tp);

        final TextView transToggle = new TextView(activity);
        if (item.isEnglish()) {
            metaRow.addView(transToggle);
        }
        container.addView(metaRow);

        // Scrollable content
        ScrollView sv = new ScrollView(activity);
        LinearLayout bodyWrap = new LinearLayout(activity);
        bodyWrap.setOrientation(LinearLayout.VERTICAL);
        bodyWrap.setPadding(0, ThemePalette.dp(activity, 12), 0, ThemePalette.dp(activity, 12));

        final TextView titleTv = new TextView(activity);
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(18);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setTextIsSelectable(true);
        bodyWrap.addView(titleTv);

        final TextView origSubTv = new TextView(activity);
        origSubTv.setTextColor(palette.textMuted);
        origSubTv.setTextSize(12.5f);
        origSubTv.setPadding(0, ThemePalette.dp(activity, 4), 0, 0);
        origSubTv.setText(item.title);
        bodyWrap.addView(origSubTv);

        final TextView bodyTv = new TextView(activity);
        bodyTv.setTextColor(palette.textSub);
        bodyTv.setTextSize(14.5f);
        bodyTv.setLineSpacing(0f, 1.45f);
        bodyTv.setTextIsSelectable(true);
        bodyTv.setPadding(0, ThemePalette.dp(activity, 12), 0, 0);
        bodyWrap.addView(bodyTv);

        sv.addView(bodyWrap);
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ThemePalette.dp(activity, 360));
        container.addView(sv, svp);

        final Runnable refreshReaderText = new Runnable() {
            @Override
            public void run() {
                String rawBody = (item.content != null && !item.content.isEmpty()) ? item.content : item.summary;
                if (item.isEnglish()) {
                    transToggle.setTextSize(12);
                    transToggle.setTypeface(null, Typeface.BOLD);
                    transToggle.setPadding(ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 5),
                            ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 5));
                    if (busy[0]) {
                        transToggle.setText("翻译中...");
                        transToggle.setTextColor(palette.amber);
                        transToggle.setBackground(ThemePalette.roundedBg(activity, palette.amberSoft, 14));
                    } else if (showZh[0]) {
                        transToggle.setText("看原文");
                        transToggle.setTextColor(Color.WHITE);
                        transToggle.setBackground(ThemePalette.roundedBg(activity, palette.accent, 14));
                    } else {
                        transToggle.setText("译成中文");
                        transToggle.setTextColor(palette.accentText);
                        transToggle.setBackground(ThemePalette.roundedBg(activity, palette.accentSoft, 14));
                    }
                }

                if (showZh[0] && item.isEnglish()) {
                    String tz = resolveTitleZh(item);
                    String cz = resolveContentZh(item);
                    if ((cz == null || cz.isEmpty()) && rawBody != null && rawBody.equals(item.summary)) {
                        cz = resolveSummaryZh(item);
                    }
                    titleTv.setText((tz != null && !tz.isEmpty()) ? tz : item.title);
                    origSubTv.setVisibility((tz != null && !tz.isEmpty()) ? View.VISIBLE : View.GONE);
                    if (cz != null && !cz.isEmpty()) {
                        bodyTv.setText(cz);
                    } else if (busy[0]) {
                        bodyTv.setText("正在机翻正文，请稍候...\n\n" + rawBody);
                    } else {
                        String sz = resolveSummaryZh(item);
                        bodyTv.setText((sz != null && !sz.isEmpty() ? sz + "\n\n---\n" : "") + rawBody);
                    }
                } else {
                    titleTv.setText(item.title);
                    origSubTv.setVisibility(View.GONE);
                    bodyTv.setText(rawBody);
                }
            }
        };

        final Runnable triggerBodyTranslate = new Runnable() {
            @Override
            public void run() {
                if (busy[0]) return;
                final String rawBody = (item.content != null && !item.content.isEmpty()) ? item.content : item.summary;
                boolean needT = resolveTitleZh(item) == null || resolveTitleZh(item).isEmpty();
                boolean needC = (resolveContentZh(item) == null || resolveContentZh(item).isEmpty())
                        && rawBody != null && !rawBody.isEmpty();
                if (!needT && !needC) {
                    refreshReaderText.run();
                    return;
                }
                busy[0] = true;
                refreshReaderText.run();
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (needT) {
                            translator.translateToChinese("t:" + item.id, item.title);
                        }
                        if (needC) {
                            translator.translateToChinese("c:" + item.id, rawBody);
                        }
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                busy[0] = false;
                                if (resolveTitleZh(item) == null && resolveContentZh(item) == null) {
                                    showZh[0] = false;
                                    Toast.makeText(activity, "机翻失败，已显示英文原文", Toast.LENGTH_SHORT).show();
                                }
                                refreshReaderText.run();
                                if (adapter != null) adapter.notifyDataSetChanged();
                            }
                        });
                    }
                });
            }
        };

        if (item.isEnglish()) {
            transToggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (busy[0]) return;
                    showZh[0] = !showZh[0];
                    perCardTranslate.put(item.id, showZh[0]);
                    if (adapter != null) adapter.notifyDataSetChanged();
                    if (showZh[0]) {
                        triggerBodyTranslate.run();
                    } else {
                        refreshReaderText.run();
                    }
                }
            });
            if (showZh[0]) {
                triggerBodyTranslate.run();
            }
        }
        refreshReaderText.run();

        // Bottom actions
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, ThemePalette.dp(activity, 10), 0, 0);

        TextView openBtn = new TextView(activity);
        openBtn.setText("浏览器打开原文 ↗");
        openBtn.setTextColor(Color.WHITE);
        openBtn.setTextSize(13.5f);
        openBtn.setTypeface(null, Typeface.BOLD);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 10),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 10));
        openBtn.setBackground(ThemePalette.roundedBg(activity, palette.accent, 12));
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (item.url == null || item.url.isEmpty()) return;
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.url)));
                } catch (Throwable t) {
                    Toast.makeText(activity, "无法打开链接", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f);
        op.rightMargin = ThemePalette.dp(activity, 8);
        actions.addView(openBtn, op);

        TextView copyBtn = new TextView(activity);
        copyBtn.setText("复制链接");
        copyBtn.setTextColor(palette.textMain);
        copyBtn.setTextSize(13.5f);
        copyBtn.setGravity(Gravity.CENTER);
        copyBtn.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 10),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 10));
        copyBtn.setBackground(ThemePalette.roundedStrokeBg(activity, palette.surfaceAlt, palette.border, 0.8f, 12));
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && item.url != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("url", item.url));
                    Toast.makeText(activity, "已复制原文链接", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        actions.addView(copyBtn, cp);
        container.addView(actions);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(container)
                .create();
        dialog.show();
    }

    private final class NewsAdapter extends BaseAdapter {
        @Override public int getCount() { return filtered.size(); }
        @Override public Object getItem(int position) { return filtered.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final Models.NewsItem item = filtered.get(position);

            LinearLayout wrapper = new LinearLayout(activity);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setPadding(0, ThemePalette.dp(activity, 4), 0, ThemePalette.dp(activity, 5));

            LinearLayout card = palette.makeCard(activity, 14, 12);

            // Row 1: source pill + tag + time + optional 译/原 pill
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            int[] cols = categoryBadgeColors(item.category);
            top.addView(palette.makePill(activity, item.sourceName, cols[0], cols[1], 11f));

            if (!item.tags.isEmpty()) {
                TextView tagTv = palette.makePill(activity, item.tags.get(0), palette.surfaceAlt, palette.textSub, 10.5f);
                LinearLayout.LayoutParams tgp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tgp.leftMargin = ThemePalette.dp(activity, 6);
                top.addView(tagTv, tgp);
            }

            TextView timeTv = new TextView(activity);
            timeTv.setText(Models.formatRelativeTime(item.publishedMs, item.publishedAt));
            timeTv.setTextColor(palette.textMuted);
            timeTv.setTextSize(11.5f);
            timeTv.setGravity(Gravity.END);
            LinearLayout.LayoutParams tmp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tmp.leftMargin = ThemePalette.dp(activity, 6);
            top.addView(timeTv, tmp);

            final boolean showZh = isCardTranslated(item);
            final boolean isBusy = translatingIds.contains(item.id);
            if (item.isEnglish()) {
                TextView trBtn = new TextView(activity);
                trBtn.setTextSize(11.5f);
                trBtn.setTypeface(null, Typeface.BOLD);
                trBtn.setPadding(ThemePalette.dp(activity, 9), ThemePalette.dp(activity, 3),
                        ThemePalette.dp(activity, 9), ThemePalette.dp(activity, 3));
                if (isBusy) {
                    trBtn.setText("译...");
                    trBtn.setTextColor(palette.amber);
                    trBtn.setBackground(ThemePalette.roundedBg(activity, palette.amberSoft, 12));
                } else if (showZh) {
                    trBtn.setText("原");
                    trBtn.setTextColor(Color.WHITE);
                    trBtn.setBackground(ThemePalette.roundedBg(activity, palette.accent, 12));
                } else {
                    trBtn.setText("译");
                    trBtn.setTextColor(palette.accentText);
                    trBtn.setBackground(ThemePalette.roundedBg(activity, palette.accentSoft, 12));
                }
                LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                trp.leftMargin = ThemePalette.dp(activity, 8);
                trBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean next = !isCardTranslated(item);
                        perCardTranslate.put(item.id, next);
                        if (next && (resolveTitleZh(item) == null || resolveTitleZh(item).isEmpty())) {
                            requestCardTranslation(item);
                        } else {
                            notifyDataSetChanged();
                        }
                    }
                });
                top.addView(trBtn, trp);
            }
            card.addView(top);

            // Title
            boolean read = repo.isRead(item.id);
            String titleText = item.title;
            String summaryText = item.summary;
            if (showZh) {
                String tz = resolveTitleZh(item);
                String sz = resolveSummaryZh(item);
                if (tz != null && !tz.isEmpty()) {
                    titleText = tz;
                } else if (!isBusy) {
                    requestCardTranslation(item);
                }
                if (sz != null && !sz.isEmpty()) {
                    summaryText = sz;
                }
            }

            TextView titleTv = new TextView(activity);
            titleTv.setText(titleText);
            titleTv.setTextColor(read ? palette.textMuted : palette.textMain);
            titleTv.setTextSize(15.5f);
            titleTv.setTypeface(null, read ? Typeface.NORMAL : Typeface.BOLD);
            titleTv.setLineSpacing(0f, 1.25f);
            titleTv.setPadding(0, ThemePalette.dp(activity, 8), 0, ThemePalette.dp(activity, 4));
            card.addView(titleTv);

            if (summaryText != null && !summaryText.isEmpty() && !summaryText.equals(titleText)) {
                TextView sumTv = new TextView(activity);
                sumTv.setText(summaryText);
                sumTv.setTextColor(read ? palette.textMuted : palette.textSub);
                sumTv.setTextSize(13f);
                sumTv.setMaxLines(3);
                sumTv.setEllipsize(TextUtils.TruncateAt.END);
                sumTv.setLineSpacing(0f, 1.3f);
                card.addView(sumTv);
            }

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openReaderDialog(item);
                }
            });

            wrapper.addView(card);
            return wrapper;
        }
    }
}
