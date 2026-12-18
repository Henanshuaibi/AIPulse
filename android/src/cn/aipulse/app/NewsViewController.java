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
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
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
        topCtrl.setPadding(ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 10),
                ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 4));

        LinearLayout searchField = p.makeSearchField(
                activity,
                "搜索快报标题、来源或关键词",
                searchQuery,
                new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        searchQuery = s == null ? "" : s.toString().trim();
                        applyFilter();
                    }
                }
        );
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sp.rightMargin = ThemePalette.dp(activity, 8);
        topCtrl.addView(searchField, sp);

        globalTransBtn = new TextView(activity);
        globalTransBtn.setMinimumHeight(ThemePalette.dp(activity, 40));
        ThemePalette.applyRipple(activity, globalTransBtn, false);
        styleGlobalTransBtn();
        globalTransBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                globalTranslate = !globalTranslate;
                repo.setGlobalTranslateOn(globalTranslate);
                perCardTranslate.clear();
                styleGlobalTransBtn();
                if (adapter != null) adapter.notifyDataSetChanged();
                Toast.makeText(activity,
                        globalTranslate ? "英文快报切换为优先中文译文" : "英文快报恢复默认显示原文",
                        Toast.LENGTH_SHORT).show();
            }
        });
        topCtrl.addView(globalTransBtn);
        root.addView(topCtrl);

        // Underline category tabs
        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(ThemePalette.dp(activity, 16), 0, ThemePalette.dp(activity, 16), 0);
        chipRow = new LinearLayout(activity);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(chipRow);
        root.addView(hsv);
        rebuildChips();

        root.addView(p.makeDivider(activity, p.border, 0.75f, 0));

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

        // Card-free hairline-divided ListView
        listView = new ListView(activity);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, ThemePalette.dp(activity, 16));
        adapter = new NewsAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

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
            globalTransBtn.setTextColor(palette.inkActiveFg);
            globalTransBtn.setBackground(ThemePalette.roundedBg(activity, palette.inkActiveBg, 8));
        } else {
            globalTransBtn.setTextColor(palette.textSub);
            globalTransBtn.setBackground(ThemePalette.roundedBg(activity, palette.surfaceAlt, 8));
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
            LinearLayout tab = palette.makeUnderlineTab(activity, label + " " + cnt, code.equals(selectedCategory), 13.5f);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) cp.leftMargin = ThemePalette.dp(activity, 18);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedCategory = code;
                    rebuildChips();
                    applyFilter();
                }
            });
            chipRow.addView(tab, cp);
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

    private CharSequence buildMetaText(String sourceName, String tag, String timeText, int sourceColor) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (sourceName != null && !sourceName.isEmpty()) {
            sb.append(sourceName);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sourceName.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(sourceColor), 0, sourceName.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        StringBuilder tail = new StringBuilder();
        if (tag != null && !tag.isEmpty()) {
            if (sb.length() > 0) tail.append(" · ");
            tail.append(tag);
        }
        if (timeText != null && !timeText.isEmpty()) {
            if (sb.length() > 0 || tail.length() > 0) tail.append(" · ");
            tail.append(timeText);
        }
        if (tail.length() > 0) {
            int start = sb.length();
            sb.append(tail.toString());
            sb.setSpan(new ForegroundColorSpan(palette.textMuted), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    private void openReaderDialog(final Models.NewsItem item) {
        repo.markRead(item.id);
        if (adapter != null) adapter.notifyDataSetChanged();

        final boolean[] showZh = {isCardTranslated(item)};
        final boolean[] busy = {false};

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(palette.surfaceElevated);
        container.setPadding(ThemePalette.dp(activity, 20), ThemePalette.dp(activity, 18),
                ThemePalette.dp(activity, 20), ThemePalette.dp(activity, 16));

        // Top meta row (editorial text line + compact toggle)
        LinearLayout metaRow = new LinearLayout(activity);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView metaTv = new TextView(activity);
        String localTime = Models.formatLocalDateTime(item.publishedMs, item.publishedAt);
        metaTv.setText(buildMetaText(item.sourceName, null, localTime, palette.accentText));
        metaTv.setTextSize(12f);
        metaTv.setMaxLines(2);
        metaTv.setEllipsize(TextUtils.TruncateAt.END);
        ThemePalette.applyTabular(metaTv);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        mp.rightMargin = ThemePalette.dp(activity, 8);
        metaRow.addView(metaTv, mp);

        final TextView transToggle = new TextView(activity);
        if (item.isEnglish()) {
            ThemePalette.applyRipple(activity, transToggle, false);
            metaRow.addView(transToggle);
        }
        container.addView(metaRow);

        // Scrollable content capped by screen height
        int maxScrollH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.56f);
        ScrollView sv = palette.makeMaxHeightScrollView(activity, maxScrollH);
        LinearLayout bodyWrap = new LinearLayout(activity);
        bodyWrap.setOrientation(LinearLayout.VERTICAL);
        bodyWrap.setPadding(0, ThemePalette.dp(activity, 14), 0, ThemePalette.dp(activity, 14));

        final TextView titleTv = new TextView(activity);
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(19f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setLineSpacing(0f, 1.3f);
        titleTv.setTextIsSelectable(true);
        bodyWrap.addView(titleTv);

        final TextView origSubTv = new TextView(activity);
        origSubTv.setTextColor(palette.textMuted);
        origSubTv.setTextSize(12.5f);
        origSubTv.setPadding(0, ThemePalette.dp(activity, 5), 0, 0);
        origSubTv.setText(item.title);
        bodyWrap.addView(origSubTv);

        final TextView bodyTv = new TextView(activity);
        bodyTv.setTextColor(palette.textSub);
        bodyTv.setTextSize(15f);
        bodyTv.setLineSpacing(0f, 1.55f);
        bodyTv.setTextIsSelectable(true);
        bodyTv.setPadding(0, ThemePalette.dp(activity, 12), 0, 0);
        bodyWrap.addView(bodyTv);

        sv.addView(bodyWrap);
        container.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final Runnable refreshReaderText = new Runnable() {
            @Override
            public void run() {
                String rawBody = (item.content != null && !item.content.isEmpty()) ? item.content : item.summary;
                if (item.isEnglish()) {
                    transToggle.setTextSize(12f);
                    transToggle.setTypeface(null, Typeface.BOLD);
                    transToggle.setPadding(ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 5),
                            ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 5));
                    if (busy[0]) {
                        transToggle.setText("翻译中...");
                        transToggle.setTextColor(palette.amber);
                        transToggle.setBackground(ThemePalette.roundedBg(activity, palette.amberSoft, 6));
                    } else if (showZh[0]) {
                        transToggle.setText("看原文");
                        transToggle.setTextColor(palette.accentText);
                        transToggle.setBackground(ThemePalette.roundedBg(activity, palette.accentSoft, 6));
                    } else {
                        transToggle.setText("译成中文");
                        transToggle.setTextColor(palette.textSub);
                        transToggle.setBackground(ThemePalette.roundedStrokeBg(
                                activity, Color.TRANSPARENT, palette.borderStrong, 0.8f, 6));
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

        container.addView(palette.makeDivider(activity, palette.border, 0.75f, 0));

        // Bottom actions
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, ThemePalette.dp(activity, 12), 0, 0);

        TextView openBtn = new TextView(activity);
        openBtn.setText("浏览器打开原文");
        openBtn.setTextColor(palette.inkActiveFg);
        openBtn.setTextSize(13.5f);
        openBtn.setTypeface(null, Typeface.BOLD);
        openBtn.setGravity(Gravity.CENTER);
        openBtn.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 10),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 10));
        openBtn.setBackground(ThemePalette.roundedBg(activity, palette.inkActiveBg, 8));
        ThemePalette.applyRipple(activity, openBtn, false);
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
        copyBtn.setBackground(ThemePalette.roundedStrokeBg(
                activity, Color.TRANSPARENT, palette.borderStrong, 0.8f, 8));
        ThemePalette.applyRipple(activity, copyBtn, false);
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
        actions.addView(copyBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f));
        container.addView(actions);

        AlertDialog dialog = palette.dialogBuilder(activity)
                .setView(container)
                .create();
        palette.showStyledDialog(activity, dialog);
    }

    private final class NewsAdapter extends BaseAdapter {
        @Override public int getCount() { return filtered.size(); }
        @Override public Object getItem(int position) { return filtered.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final Models.NewsItem item = filtered.get(position);
            boolean isLead = (position == 0 && "all".equals(selectedCategory) && searchQuery.isEmpty());
            boolean read = repo.isRead(item.id);

            LinearLayout wrapper = new LinearLayout(activity);
            wrapper.setOrientation(LinearLayout.VERTICAL);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(
                    ThemePalette.dp(activity, 16),
                    ThemePalette.dp(activity, isLead ? 18 : 14),
                    ThemePalette.dp(activity, 16),
                    ThemePalette.dp(activity, 14)
            );
            ThemePalette.applyRipple(activity, row, false);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openReaderDialog(item);
                }
            });

            // Meta line: source · tag · relative time + compact translate toggle
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            String tag = item.tags.isEmpty() ? null : item.tags.get(0);
            String relTime = Models.formatRelativeTime(item.publishedMs, item.publishedAt);
            TextView metaTv = new TextView(activity);
            metaTv.setText(buildMetaText(item.sourceName, tag, relTime, read ? palette.textMuted : palette.accentText));
            metaTv.setTextSize(12f);
            metaTv.setMaxLines(1);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            ThemePalette.applyTabular(metaTv);
            top.addView(metaTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            final boolean showZh = isCardTranslated(item);
            final boolean isBusy = translatingIds.contains(item.id);
            if (item.isEnglish()) {
                TextView trBtn = new TextView(activity);
                trBtn.setTextSize(11.5f);
                trBtn.setPadding(ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 4),
                        ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 4));
                ThemePalette.applyRipple(activity, trBtn, false);
                if (isBusy) {
                    trBtn.setText("译...");
                    trBtn.setTypeface(null, Typeface.BOLD);
                    trBtn.setTextColor(palette.amber);
                    trBtn.setBackground(ThemePalette.roundedBg(activity, palette.amberSoft, 6));
                } else if (showZh) {
                    trBtn.setText("原");
                    trBtn.setTypeface(null, Typeface.BOLD);
                    trBtn.setTextColor(palette.accentText);
                    trBtn.setBackground(ThemePalette.roundedBg(activity, palette.accentSoft, 6));
                } else {
                    trBtn.setText("译");
                    trBtn.setTypeface(null, Typeface.NORMAL);
                    trBtn.setTextColor(palette.textSub);
                    trBtn.setBackground(ThemePalette.roundedStrokeBg(
                            activity, Color.TRANSPARENT, palette.borderStrong, 0.8f, 6));
                }
                LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                trp.leftMargin = ThemePalette.dp(activity, 10);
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
            row.addView(top);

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
            titleTv.setTextSize(isLead ? 18.5f : 16f);
            titleTv.setTypeface(null, read ? Typeface.NORMAL : Typeface.BOLD);
            titleTv.setLineSpacing(0f, 1.28f);
            titleTv.setPadding(0, ThemePalette.dp(activity, 6), 0, ThemePalette.dp(activity, 5));
            row.addView(titleTv);

            if (summaryText != null && !summaryText.isEmpty() && !summaryText.equals(titleText)) {
                TextView sumTv = new TextView(activity);
                sumTv.setText(summaryText);
                sumTv.setTextColor(read ? palette.textMuted : palette.textSub);
                sumTv.setTextSize(13.5f);
                sumTv.setMaxLines(isLead ? 4 : 3);
                sumTv.setEllipsize(TextUtils.TruncateAt.END);
                sumTv.setLineSpacing(0f, 1.4f);
                row.addView(sumTv);
            }

            wrapper.addView(row);
            if (position < filtered.size() - 1) {
                wrapper.addView(palette.makeDivider(activity, palette.border, 0.75f, 16));
            }
            return wrapper;
        }
    }
}
