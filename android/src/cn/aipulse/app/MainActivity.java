package cn.aipulse.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int TAB_NEWS = 0;
    private static final int TAB_LEADERBOARD = 1;
    private static final long AUTO_REFRESH_INTERVAL_MS = 30L * 60L * 1000L;

    private DataRepository repo;
    private TranslatorClient translator;
    private ExecutorService executor;
    private Handler mainHandler;

    private NewsViewController newsController;
    private LeaderboardViewController lbController;

    private Models.NewsFeed newsFeed;
    private Models.LeaderboardData lbData;
    private Models.SyncMeta syncMeta;

    private int activeTab = TAB_NEWS;
    private boolean isRefreshing = false;

    private ThemePalette palette;
    private LinearLayout rootLayout;
    private View statusDot;
    private TextView subtitleTv;
    private FrameLayout refreshBtn;
    private FrameLayout contentContainer;
    private final View[] navIndicators = new View[2];
    private final ImageView[] navIcons = new ImageView[2];
    private final TextView[] navLabels = new TextView[2];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new DataRepository(this);
        translator = new TranslatorClient(this);
        executor = Executors.newFixedThreadPool(3);
        mainHandler = new Handler(Looper.getMainLooper());

        newsController = new NewsViewController(this, repo, translator, executor, mainHandler);
        lbController = new LeaderboardViewController(this);

        // Cold-start immediately from disk cache or bundled assets seed
        newsFeed = repo.loadCachedNews();
        lbData = repo.loadCachedLeaderboards();
        syncMeta = repo.loadCachedMeta();
        newsController.setFeed(newsFeed);
        lbController.setData(lbData);

        rebuildShell();

        long age = System.currentTimeMillis() - repo.getLastSyncMs();
        if (repo.getLastSyncMs() == 0L || age > AUTO_REFRESH_INTERVAL_MS) {
            triggerRefresh(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private boolean isDarkThemeActive() {
        int mode = repo.getThemeMode();
        if (mode == 1) return false;
        if (mode == 2) return true;
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applySystemBars(ThemePalette p) {
        Window w = getWindow();
        if (w == null) return;
        w.setStatusBarColor(p.surface);
        w.setNavigationBarColor(p.navBg);
        View decor = w.getDecorView();
        if (decor != null && Build.VERSION.SDK_INT >= 26) {
            int flags = decor.getSystemUiVisibility();
            if (p.dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private void rebuildShell() {
        palette = ThemePalette.of(isDarkThemeActive());
        applySystemBars(palette);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(palette.bg);
        rootLayout.setFitsSystemWindows(true);

        // Editorial Masthead Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(palette.surface);
        header.setPadding(ThemePalette.dp(this, 16), ThemePalette.dp(this, 12),
                ThemePalette.dp(this, 8), ThemePalette.dp(this, 10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(0, ThemePalette.dp(this, 2), ThemePalette.dp(this, 8), ThemePalette.dp(this, 2));
        ThemePalette.applyRipple(this, titleCol, false);
        titleCol.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSourceStatusDialog(); }
        });

        TextView titleTv = new TextView(this);
        titleTv.setText("AI Pulse");
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(22f);
        titleTv.setTypeface(Typeface.SERIF, Typeface.BOLD);
        titleTv.setLetterSpacing(-0.02f);
        titleCol.addView(titleTv);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        subRow.setPadding(0, ThemePalette.dp(this, 3), 0, 0);

        statusDot = palette.makeDot(this, 6, palette.textMuted);
        LinearLayout.LayoutParams sdp = (LinearLayout.LayoutParams) statusDot.getLayoutParams();
        sdp.rightMargin = ThemePalette.dp(this, 6);
        subRow.addView(statusDot, sdp);

        subtitleTv = new TextView(this);
        subtitleTv.setTextColor(palette.textMuted);
        subtitleTv.setTextSize(11.5f);
        ThemePalette.applyTabular(subtitleTv);
        subRow.addView(subtitleTv);
        titleCol.addView(subRow);
        updateSubtitle();

        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Theme toggle icon button (40dp target)
        FrameLayout themeBtn = makeHeaderIconBtn(
                R.drawable.ic_theme,
                palette.dark ? "切换浅色主题" : "切换深色主题",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        repo.setThemeMode(palette.dark ? 1 : 2);
                        rebuildShell();
                    }
                }
        );
        header.addView(themeBtn);

        // Refresh icon button (40dp target)
        refreshBtn = makeHeaderIconBtn(
                R.drawable.ic_refresh,
                "刷新数据",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { triggerRefresh(true); }
                }
        );
        LinearLayout.LayoutParams rfp = (LinearLayout.LayoutParams) refreshBtn.getLayoutParams();
        rfp.leftMargin = ThemePalette.dp(this, 2);
        header.addView(refreshBtn, rfp);
        updateRefreshButtonState();

        rootLayout.addView(header);
        rootLayout.addView(palette.makeDivider(this, palette.borderStrong, 1f, 0));

        // Main content container
        contentContainer = new FrameLayout(this);
        rootLayout.addView(contentContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom hairline + minimal icon+label navigation bar
        rootLayout.addView(palette.makeDivider(this, palette.border, 0.75f, 0));

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(palette.navBg);
        navBar.setMinimumHeight(ThemePalette.dp(this, 56));

        String[] labels = {"每日快报", "综合榜单"};
        int[] iconRes = {R.drawable.ic_tab_news, R.drawable.ic_tab_board};
        for (int i = 0; i < 2; i++) {
            final int tabIdx = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setPadding(0, ThemePalette.dp(this, 6), 0, ThemePalette.dp(this, 8));
            ThemePalette.applyRipple(this, tab, false);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (activeTab != tabIdx) {
                        activeTab = tabIdx;
                        renderActiveTab();
                    }
                }
            });

            View indicator = new View(this);
            LinearLayout.LayoutParams indP = new LinearLayout.LayoutParams(
                    ThemePalette.dp(this, 28), ThemePalette.dp(this, 2));
            indP.bottomMargin = ThemePalette.dp(this, 5);
            tab.addView(indicator, indP);
            navIndicators[i] = indicator;

            ImageView icon = palette.makeTintedIcon(this, iconRes[i], 20, palette.textMuted);
            tab.addView(icon);
            navIcons[i] = icon;

            TextView lbl = new TextView(this);
            lbl.setText(labels[i]);
            lbl.setTextSize(11.5f);
            lbl.setGravity(Gravity.CENTER);
            lbl.setPadding(0, ThemePalette.dp(this, 2), 0, 0);
            tab.addView(lbl);
            navLabels[i] = lbl;

            navBar.addView(tab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        rootLayout.addView(navBar);

        rootLayout.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom()
                );
                return insets.consumeSystemWindowInsets();
            }
        });

        setContentView(rootLayout);
        renderActiveTab();
    }

    private FrameLayout makeHeaderIconBtn(int resId, String desc, View.OnClickListener listener) {
        int size = ThemePalette.dp(this, 40);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        wrap.setContentDescription(desc);
        wrap.setTooltipText(desc);
        ThemePalette.applyRipple(this, wrap, true);
        wrap.setOnClickListener(listener);

        ImageView iv = palette.makeTintedIcon(this, resId, 20, palette.textMain);
        int iconPx = ThemePalette.dp(this, 20);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER);
        wrap.addView(iv, fp);
        return wrap;
    }

    private void renderActiveTab() {
        for (int i = 0; i < 2; i++) {
            boolean active = (i == activeTab);
            navIndicators[i].setBackground(ThemePalette.roundedBg(
                    this, active ? palette.accent : Color.TRANSPARENT, 1f));
            navIcons[i].setColorFilter(active ? palette.textMain : palette.textMuted, PorterDuff.Mode.SRC_IN);
            navLabels[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            navLabels[i].setTextColor(active ? palette.textMain : palette.textMuted);
        }
        contentContainer.removeAllViews();
        View tabView = activeTab == TAB_NEWS
                ? newsController.buildView(palette)
                : lbController.buildView(palette);
        contentContainer.addView(tabView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void updateRefreshButtonState() {
        if (refreshBtn == null) return;
        refreshBtn.setAlpha(isRefreshing ? 0.38f : 1.0f);
        refreshBtn.setEnabled(!isRefreshing);
    }

    private int resolveOverallSourceDotColor() {
        if (syncMeta == null || syncMeta.sources.isEmpty()) return palette.textMuted;
        boolean hasFallback = false;
        for (Models.SourceStatus st : syncMeta.sources) {
            if ("cached_fallback".equals(st.status)) {
                hasFallback = true;
            } else if (!"ok".equals(st.status)) {
                return palette.red;
            }
        }
        return hasFallback ? palette.amber : palette.green;
    }

    private void updateSubtitle() {
        if (subtitleTv == null) return;
        if (statusDot != null && statusDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) statusDot.getBackground()).setColor(
                    isRefreshing ? palette.accent : resolveOverallSourceDotColor());
        }
        if (isRefreshing) {
            subtitleTv.setText("正在同步云端数据...");
            return;
        }
        String genAt = (syncMeta != null && !syncMeta.generatedAt.isEmpty())
                ? syncMeta.generatedAt
                : (newsFeed != null ? newsFeed.updatedAt : "");
        long ms = Models.parseIsoMillis(genAt);
        String rel = Models.formatRelativeTime(ms, genAt);
        subtitleTv.setText(rel.isEmpty() ? "内置快照 · 源状态" : "更新于 " + rel + " · 源状态");
    }

    private void triggerRefresh(final boolean userInitiated) {
        if (isRefreshing) return;
        isRefreshing = true;
        updateRefreshButtonState();
        updateSubtitle();

        executor.execute(new Runnable() {
            @Override
            public void run() {
                final DataRepository.RefreshResult res = repo.refreshAll(userInitiated);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        isRefreshing = false;
                        updateRefreshButtonState();
                        if (res.ok) {
                            newsFeed = res.news;
                            lbData = res.leaderboards;
                            syncMeta = res.meta;
                            newsController.setFeed(newsFeed);
                            lbController.setData(lbData);
                            updateSubtitle();
                            if (userInitiated) {
                                Toast.makeText(MainActivity.this,
                                        "已从 " + res.sourceLabel + " 同步最新数据",
                                        Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            updateSubtitle();
                            if (userInitiated) {
                                Toast.makeText(MainActivity.this,
                                        "同步失败，继续展示本地缓存 (" + res.error + ")",
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    }
                });
            }
        });
    }

    private void showSourceStatusDialog() {
        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.65f);
        ScrollView sv = palette.makeMaxHeightScrollView(this, maxH);
        sv.setBackgroundColor(palette.surfaceElevated);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ThemePalette.dp(this, 20), ThemePalette.dp(this, 18),
                ThemePalette.dp(this, 20), ThemePalette.dp(this, 10));

        TextView head = new TextView(this);
        head.setText("数据源状态");
        head.setTextColor(palette.textMain);
        head.setTextSize(17.5f);
        head.setTypeface(null, Typeface.BOLD);
        box.addView(head);

        TextView sub = new TextView(this);
        if (syncMeta == null) {
            sub.setText("暂无同步元数据");
        } else {
            long genMs = Models.parseIsoMillis(syncMeta.generatedAt);
            sub.setText("云端生成：" + Models.formatLocalDateTime(genMs, syncMeta.generatedAt)
                    + "\n跨榜模型：" + syncMeta.multiBoardModels + " / " + syncMeta.compositeModels
                    + "   快报条数：" + syncMeta.newsItems);
        }
        sub.setTextColor(palette.textSub);
        sub.setTextSize(12.5f);
        sub.setLineSpacing(0f, 1.35f);
        sub.setPadding(0, ThemePalette.dp(this, 6), 0, ThemePalette.dp(this, 12));
        ThemePalette.applyTabular(sub);
        box.addView(sub);

        box.addView(palette.makeDivider(this, palette.border, 0.75f, 0));

        if (syncMeta != null) {
            for (int i = 0; i < syncMeta.sources.size(); i++) {
                Models.SourceStatus st = syncMeta.sources.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, ThemePalette.dp(this, 10), 0, ThemePalette.dp(this, 10));

                TextView nameTv = new TextView(this);
                nameTv.setText("[" + st.group + "] " + st.name);
                nameTv.setTextColor(palette.textMain);
                nameTv.setTextSize(13f);
                row.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                int dotColor;
                int textColor;
                String label;
                if ("ok".equals(st.status)) {
                    dotColor = palette.green;
                    textColor = palette.green;
                    label = "正常 · " + st.count;
                } else if ("cached_fallback".equals(st.status)) {
                    dotColor = palette.amber;
                    textColor = palette.amber;
                    label = "缓存兜底 · " + st.count;
                } else {
                    dotColor = palette.red;
                    textColor = palette.red;
                    label = "异常";
                }

                View dot = palette.makeDot(this, 6, dotColor);
                LinearLayout.LayoutParams dp = (LinearLayout.LayoutParams) dot.getLayoutParams();
                dp.rightMargin = ThemePalette.dp(this, 6);
                row.addView(dot, dp);

                TextView statusTv = new TextView(this);
                statusTv.setText(label);
                statusTv.setTextColor(textColor);
                statusTv.setTextSize(12f);
                ThemePalette.applyTabular(statusTv);
                row.addView(statusTv);

                box.addView(row);
                if (i < syncMeta.sources.size() - 1) {
                    box.addView(palette.makeDivider(this, palette.border, 0.75f, 0));
                }
            }
        }

        sv.addView(box);
        AlertDialog dialog = palette.dialogBuilder(this)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .create();
        palette.showStyledDialog(this, dialog);
    }
}
