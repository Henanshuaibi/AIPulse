package cn.aipulse.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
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
    private TextView subtitleTv;
    private TextView refreshBtn;
    private FrameLayout contentContainer;
    private TextView[] navBtns = new TextView[2];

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

        // Top Header Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(palette.surface);
        header.setPadding(ThemePalette.dp(this, 16), ThemePalette.dp(this, 12),
                ThemePalette.dp(this, 12), ThemePalette.dp(this, 10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(this);
        titleTv.setText("AI Pulse");
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(19.5f);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleCol.addView(titleTv);

        subtitleTv = new TextView(this);
        subtitleTv.setTextColor(palette.textMuted);
        subtitleTv.setTextSize(11.5f);
        titleCol.addView(subtitleTv);
        updateSubtitle();

        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Status button
        TextView statusBtn = palette.makePill(this, "源状态", palette.surfaceAlt, palette.textSub, 11.5f);
        statusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSourceStatusDialog(); }
        });
        header.addView(statusBtn);

        // Theme button
        TextView themeBtn = palette.makePill(this, palette.dark ? "浅色" : "深色", palette.surfaceAlt, palette.textSub, 11.5f);
        LinearLayout.LayoutParams thp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        thp.leftMargin = ThemePalette.dp(this, 6);
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                repo.setThemeMode(palette.dark ? 1 : 2);
                rebuildShell();
            }
        });
        header.addView(themeBtn, thp);

        // Refresh button
        refreshBtn = palette.makePill(this, isRefreshing ? "同步中" : "刷新", palette.accentSoft, palette.accentText, 11.5f);
        LinearLayout.LayoutParams rfp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rfp.leftMargin = ThemePalette.dp(this, 6);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { triggerRefresh(true); }
        });
        header.addView(refreshBtn, rfp);

        rootLayout.addView(header);

        // Subtle divider
        View topDiv = new View(this);
        topDiv.setBackgroundColor(palette.border);
        rootLayout.addView(topDiv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ThemePalette.dp(this, 0.7f))));

        // Main content container
        contentContainer = new FrameLayout(this);
        rootLayout.addView(contentContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom divider
        View botDiv = new View(this);
        botDiv.setBackgroundColor(palette.border);
        rootLayout.addView(botDiv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ThemePalette.dp(this, 0.7f))));

        // Bottom Navigation (2 tabs: 每日快报 default Home + 综合榜单)
        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(palette.navBg);
        navBar.setPadding(ThemePalette.dp(this, 12), ThemePalette.dp(this, 6),
                ThemePalette.dp(this, 12), ThemePalette.dp(this, 8));

        String[] labels = {"每日快报", "综合榜单"};
        for (int i = 0; i < 2; i++) {
            final int tabIdx = i;
            TextView btn = new TextView(this);
            btn.setText(labels[i]);
            btn.setTextSize(14.5f);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(0, ThemePalette.dp(this, 9), 0, ThemePalette.dp(this, 9));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (activeTab != tabIdx) {
                        activeTab = tabIdx;
                        renderActiveTab();
                    }
                }
            });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i == 1) bp.leftMargin = ThemePalette.dp(this, 10);
            navBar.addView(btn, bp);
            navBtns[i] = btn;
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

    private void renderActiveTab() {
        for (int i = 0; i < 2; i++) {
            boolean active = (i == activeTab);
            navBtns[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            if (active) {
                navBtns[i].setTextColor(Color.WHITE);
                navBtns[i].setBackground(ThemePalette.roundedBg(this, palette.accent, 14));
            } else {
                navBtns[i].setTextColor(palette.textSub);
                navBtns[i].setBackground(ThemePalette.roundedBg(this, Color.TRANSPARENT, 14));
            }
        }
        contentContainer.removeAllViews();
        View tabView = activeTab == TAB_NEWS
                ? newsController.buildView(palette)
                : lbController.buildView(palette);
        contentContainer.addView(tabView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void updateSubtitle() {
        if (subtitleTv == null) return;
        String genAt = (syncMeta != null && !syncMeta.generatedAt.isEmpty())
                ? syncMeta.generatedAt
                : (newsFeed != null ? newsFeed.updatedAt : "");
        long ms = Models.parseIsoMillis(genAt);
        String rel = Models.formatRelativeTime(ms, genAt);
        String info = rel.isEmpty() ? "内置快照" : "数据更新于 " + rel;
        subtitleTv.setText(info);
    }

    private void triggerRefresh(final boolean userInitiated) {
        if (isRefreshing) return;
        isRefreshing = true;
        if (refreshBtn != null) refreshBtn.setText("同步中");

        executor.execute(new Runnable() {
            @Override
            public void run() {
                final DataRepository.RefreshResult res = repo.refreshAll(userInitiated);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        isRefreshing = false;
                        if (refreshBtn != null) refreshBtn.setText("刷新");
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
                        } else if (userInitiated) {
                            Toast.makeText(MainActivity.this,
                                    "同步失败，继续展示本地缓存 (" + res.error + ")",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private void showSourceStatusDialog() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(palette.surface);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ThemePalette.dp(this, 18), ThemePalette.dp(this, 16),
                ThemePalette.dp(this, 18), ThemePalette.dp(this, 16));

        TextView head = new TextView(this);
        head.setText("数据源健康状态");
        head.setTextColor(palette.textMain);
        head.setTextSize(17.5f);
        head.setTypeface(null, Typeface.BOLD);
        box.addView(head);

        TextView sub = new TextView(this);
        long genMs = Models.parseIsoMillis(syncMeta.generatedAt);
        sub.setText("云端生成时间：" + Models.formatLocalDateTime(genMs, syncMeta.generatedAt)
                + "\n跨榜模型：" + syncMeta.multiBoardModels + " / " + syncMeta.compositeModels
                + "   快报条数：" + syncMeta.newsItems);
        sub.setTextColor(palette.textSub);
        sub.setTextSize(12.5f);
        sub.setPadding(0, ThemePalette.dp(this, 6), 0, ThemePalette.dp(this, 12));
        box.addView(sub);

        for (Models.SourceStatus st : syncMeta.sources) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, ThemePalette.dp(this, 6), 0, ThemePalette.dp(this, 6));

            TextView nameTv = new TextView(this);
            nameTv.setText("[" + st.group + "] " + st.name);
            nameTv.setTextColor(palette.textMain);
            nameTv.setTextSize(13f);
            row.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            int bg;
            int fg;
            String label;
            if ("ok".equals(st.status)) {
                bg = palette.greenSoft;
                fg = palette.green;
                label = "正常 · " + st.count;
            } else if ("cached_fallback".equals(st.status)) {
                bg = palette.amberSoft;
                fg = palette.amber;
                label = "缓存兜底 · " + st.count;
            } else {
                bg = palette.redSoft;
                fg = palette.red;
                label = "异常";
            }
            row.addView(palette.makePill(this, label, bg, fg, 11f));
            box.addView(row);
        }

        sv.addView(box);
        new AlertDialog.Builder(this)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .show();
    }
}
