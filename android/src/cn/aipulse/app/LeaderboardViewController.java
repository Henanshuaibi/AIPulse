package cn.aipulse.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class LeaderboardViewController {

    private static final int BOARD_COMPOSITE = 0;
    private static final int BOARD_AA = 1;
    private static final int BOARD_ARENA = 2;
    private static final int BOARD_LIVEBENCH = 3;
    private static final int BOARD_SWEBENCH = 4;

    private static final String[] BOARD_NAMES = {"综合总榜", "AA 榜", "LMArena", "SEAL 前沿", "SWE Atlas"};
    private static final String[] VENDORS = {"全部", "Google", "Anthropic", "OpenAI", "DeepSeek", "Meta", "xAI", "Qwen", "其他"};

    private final Activity activity;
    private ThemePalette palette;
    private Models.LeaderboardData data = new Models.LeaderboardData();
    private final Map<String, Models.CompositeModel> compositeByCid = new HashMap<String, Models.CompositeModel>();

    private int activeBoard = BOARD_COMPOSITE;
    private int aaSortMode = 0; // 0=intel, 1=coding, 2=agentic
    private int arenaSubTab = 0; // 0=text, 1=webdev, 2=vision
    private int sealSubTab = 0; // 0=hle-diamond, 1=multichallenge
    private String selectedVendor = "全部";
    private String searchQuery = "";
    private boolean onlyMultiBoard = true;
    private boolean hideDeprecated = true;

    private LinearLayout boardTabRow;
    private LinearLayout vendorRow;
    private HorizontalScrollView contextScroll;
    private LinearLayout contextCtrlRow;
    private TextView boardCaptionTv;
    private TextView emptyView;
    private ListView listView;
    private BoardAdapter adapter;

    private final List<Object> displayedRows = new ArrayList<Object>();

    public LeaderboardViewController(Activity activity) {
        this.activity = activity;
    }

    public void setData(Models.LeaderboardData lbData) {
        this.data = lbData == null ? new Models.LeaderboardData() : lbData;
        compositeByCid.clear();
        for (Models.CompositeModel m : this.data.composite) {
            if (m.canonicalId != null && !m.canonicalId.isEmpty()) {
                compositeByCid.put(m.canonicalId, m);
            }
        }
        rebuildRows();
    }

    public View buildView(ThemePalette p) {
        this.palette = p;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.bg);

        // Primary 5-board underline tab strip
        HorizontalScrollView bScroll = new HorizontalScrollView(activity);
        bScroll.setHorizontalScrollBarEnabled(false);
        bScroll.setClipToPadding(false);
        bScroll.setPadding(ThemePalette.dp(activity, 16), 0, ThemePalette.dp(activity, 16), 0);
        boardTabRow = new LinearLayout(activity);
        boardTabRow.setOrientation(LinearLayout.HORIZONTAL);
        bScroll.addView(boardTabRow);
        root.addView(bScroll);

        root.addView(p.makeDivider(activity, p.border, 0.75f, 0));

        // Search input
        LinearLayout searchWrap = new LinearLayout(activity);
        searchWrap.setPadding(ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 10),
                ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 6));
        LinearLayout searchField = p.makeSearchField(
                activity,
                "搜索模型（如 Gemini / Claude / GPT）",
                searchQuery,
                new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        searchQuery = s == null ? "" : s.toString().trim();
                        rebuildRows();
                    }
                }
        );
        searchWrap.addView(searchField, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(searchWrap);

        // Vendor filter strip (quiet text + ink active toggle)
        HorizontalScrollView vScroll = new HorizontalScrollView(activity);
        vScroll.setHorizontalScrollBarEnabled(false);
        vScroll.setClipToPadding(false);
        vScroll.setPadding(ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 2));
        vendorRow = new LinearLayout(activity);
        vendorRow.setOrientation(LinearLayout.HORIZONTAL);
        vScroll.addView(vendorRow);
        root.addView(vScroll);

        // Contextual controls (multi-board toggle / AA sort / LMArena sub-tabs)
        contextScroll = new HorizontalScrollView(activity);
        contextScroll.setHorizontalScrollBarEnabled(false);
        contextScroll.setClipToPadding(false);
        contextScroll.setPadding(ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 4),
                ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 2));
        contextCtrlRow = new LinearLayout(activity);
        contextCtrlRow.setOrientation(LinearLayout.HORIZONTAL);
        contextCtrlRow.setGravity(Gravity.CENTER_VERTICAL);
        contextScroll.addView(contextCtrlRow);
        root.addView(contextScroll);

        boardCaptionTv = new TextView(activity);
        boardCaptionTv.setTextColor(p.textMuted);
        boardCaptionTv.setTextSize(11.5f);
        boardCaptionTv.setPadding(ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 4),
                ThemePalette.dp(activity, 16), ThemePalette.dp(activity, 8));
        ThemePalette.applyTabular(boardCaptionTv);
        root.addView(boardCaptionTv);

        root.addView(p.makeDivider(activity, p.border, 0.75f, 0));

        emptyView = new TextView(activity);
        emptyView.setText("当前筛选下暂无模型，可调整筛选条件");
        emptyView.setTextColor(p.textMuted);
        emptyView.setTextSize(14f);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(ThemePalette.dp(activity, 24), ThemePalette.dp(activity, 48),
                ThemePalette.dp(activity, 24), ThemePalette.dp(activity, 48));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);

        listView = new ListView(activity);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, ThemePalette.dp(activity, 16));
        adapter = new BoardAdapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        rebuildAllBarsAndRows();
        return root;
    }

    private void rebuildAllBarsAndRows() {
        rebuildBoardTabs();
        rebuildVendorChips();
        rebuildContextControls();
        rebuildRows();
    }

    private void rebuildBoardTabs() {
        if (boardTabRow == null || palette == null) return;
        boardTabRow.removeAllViews();
        for (int i = 0; i < BOARD_NAMES.length; i++) {
            final int idx = i;
            LinearLayout tab = palette.makeUnderlineTab(activity, BOARD_NAMES[i], activeBoard == idx, 13.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = ThemePalette.dp(activity, 18);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    activeBoard = idx;
                    rebuildAllBarsAndRows();
                }
            });
            boardTabRow.addView(tab, lp);
        }
    }

    private void rebuildVendorChips() {
        if (vendorRow == null || palette == null) return;
        vendorRow.removeAllViews();
        for (int i = 0; i < VENDORS.length; i++) {
            final String vName = VENDORS[i];
            boolean sel = vName.equals(selectedVendor);
            TextView chip = palette.makeSoftToggle(activity, vName, sel, true, 12f, 10, 5);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = ThemePalette.dp(activity, 6);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedVendor = vName;
                    rebuildVendorChips();
                    rebuildRows();
                }
            });
            vendorRow.addView(chip, lp);
        }
    }

    private void rebuildContextControls() {
        if (contextCtrlRow == null || palette == null) return;
        contextCtrlRow.removeAllViews();
        if (activeBoard == BOARD_COMPOSITE) {
            addToggleItem(onlyMultiBoard ? "✓ 仅多榜交叉 (≥2)" : "显示全部 (含单榜)", onlyMultiBoard, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onlyMultiBoard = !onlyMultiBoard;
                    rebuildContextControls();
                    rebuildRows();
                }
            });
            addToggleItem(hideDeprecated ? "✓ 隐藏废弃" : "含废弃模型", hideDeprecated, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideDeprecated = !hideDeprecated;
                    rebuildContextControls();
                    rebuildRows();
                }
            });
        } else if (activeBoard == BOARD_AA) {
            String[] sorts = {"智能分", "编程分", "Agent分"};
            for (int i = 0; i < sorts.length; i++) {
                final int mode = i;
                addToggleItem(sorts[i], aaSortMode == mode, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        aaSortMode = mode;
                        rebuildContextControls();
                        rebuildRows();
                    }
                });
            }
            addToggleItem(hideDeprecated ? "✓ 隐藏废弃" : "含废弃模型", hideDeprecated, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideDeprecated = !hideDeprecated;
                    rebuildContextControls();
                    rebuildRows();
                }
            });
        } else if (activeBoard == BOARD_ARENA) {
            String[] subs = {"综合 Text", "WebDev 代码", "视觉 Vision"};
            for (int i = 0; i < subs.length; i++) {
                final int sub = i;
                addToggleItem(subs[i], arenaSubTab == sub, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        arenaSubTab = sub;
                        rebuildContextControls();
                        rebuildRows();
                    }
                });
            }
        } else if (activeBoard == BOARD_LIVEBENCH) {
            String[] subs = {"HLE-Diamond 推理", "MultiChallenge 多轮"};
            for (int i = 0; i < subs.length; i++) {
                final int sub = i;
                addToggleItem(subs[i], sealSubTab == sub, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        sealSubTab = sub;
                        rebuildContextControls();
                        rebuildRows();
                    }
                });
            }
        }
        if (contextScroll != null) {
            contextScroll.setVisibility(contextCtrlRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void addToggleItem(String text, boolean active, View.OnClickListener listener) {
        TextView tv = palette.makeSoftToggle(activity, text, active, false, 11.5f, 9, 4);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (contextCtrlRow.getChildCount() > 0) lp.leftMargin = ThemePalette.dp(activity, 8);
        tv.setOnClickListener(listener);
        contextCtrlRow.addView(tv, lp);
    }

    private boolean matchesVendorAndSearch(String name, String vendor, String extra) {
        if (!"全部".equals(selectedVendor)) {
            if ("其他".equals(selectedVendor)) {
                if ("Google".equalsIgnoreCase(vendor) || "Anthropic".equalsIgnoreCase(vendor)
                        || "OpenAI".equalsIgnoreCase(vendor) || "DeepSeek".equalsIgnoreCase(vendor)
                        || "Meta".equalsIgnoreCase(vendor) || "xAI".equalsIgnoreCase(vendor)
                        || "Qwen".equalsIgnoreCase(vendor)) {
                    return false;
                }
            } else if (!selectedVendor.equalsIgnoreCase(vendor)) {
                return false;
            }
        }
        if (!searchQuery.isEmpty()) {
            String hay = (name + " " + vendor + " " + (extra == null ? "" : extra)).toLowerCase(Locale.US);
            return hay.contains(searchQuery.toLowerCase(Locale.US));
        }
        return true;
    }

    private void rebuildRows() {
        displayedRows.clear();
        String caption = "";

        if (activeBoard == BOARD_COMPOSITE) {
            for (Models.CompositeModel m : data.composite) {
                if (onlyMultiBoard && m.coverage < 2) continue;
                if (hideDeprecated && m.deprecated) continue;
                if (!matchesVendorAndSearch(m.displayName, m.vendor, m.canonicalId)) continue;
                displayedRows.add(m);
            }
            caption = "融合权重 AA 35% · Arena 30% · SEAL HLE 20% · SWE Atlas 15%  |  共 " + displayedRows.size() + " 个模型";
        } else if (activeBoard == BOARD_AA) {
            List<Models.SingleBoardRow> tmp = new ArrayList<Models.SingleBoardRow>();
            for (Models.SingleBoardRow r : data.aa) {
                if (hideDeprecated && r.deprecated) continue;
                if (!matchesVendorAndSearch(r.name, r.vendor, r.canonicalId)) continue;
                if (aaSortMode == 1 && Double.isNaN(r.coding)) continue;
                if (aaSortMode == 2 && Double.isNaN(r.agentic)) continue;
                tmp.add(r);
            }
            Collections.sort(tmp, new Comparator<Models.SingleBoardRow>() {
                @Override
                public int compare(Models.SingleBoardRow a, Models.SingleBoardRow b) {
                    double va = aaSortMode == 1 ? a.coding : (aaSortMode == 2 ? a.agentic : a.primaryScore);
                    double vb = aaSortMode == 1 ? b.coding : (aaSortMode == 2 ? b.agentic : b.primaryScore);
                    return Double.compare(vb, va);
                }
            });
            displayedRows.addAll(tmp);
            caption = "Artificial Analysis (" + data.aaUpdated + ") · 显示 " + displayedRows.size() + " 条";
        } else if (activeBoard == BOARD_ARENA) {
            List<Models.SingleBoardRow> src = arenaSubTab == 1 ? data.arenaWebdev
                    : (arenaSubTab == 2 ? data.arenaVision : data.arenaText);
            for (Models.SingleBoardRow r : src) {
                if (!matchesVendorAndSearch(r.name, r.vendor, r.canonicalId)) continue;
                displayedRows.add(r);
            }
            caption = "LMArena 官方数据集 (" + data.arenaUpdated + ") · 显示 " + displayedRows.size() + " 条";
        } else if (activeBoard == BOARD_LIVEBENCH) {
            List<Models.SingleBoardRow> src = (sealSubTab == 1 && !data.sealMc.isEmpty()) ? data.sealMc : data.livebench;
            for (Models.SingleBoardRow r : src) {
                if (!matchesVendorAndSearch(r.name, r.vendor, r.canonicalId)) continue;
                displayedRows.add(r);
            }
            String subName = sealSubTab == 1 ? "Scale SEAL MultiChallenge" : "Scale SEAL HLE-Diamond";
            caption = subName + " (" + data.livebenchUpdated + ") · 显示 " + displayedRows.size() + " 条";
        } else if (activeBoard == BOARD_SWEBENCH) {
            for (Models.SingleBoardRow r : data.swebench) {
                if (!matchesVendorAndSearch(r.name, r.vendor, r.subTitle)) continue;
                displayedRows.add(r);
            }
            caption = "Scale SWE Atlas 真实软件工程 (" + data.sweUpdated + ") · 显示 " + displayedRows.size() + " 条";
        }

        if (boardCaptionTv != null) boardCaptionTv.setText(caption);
        if (emptyView != null) emptyView.setVisibility(displayedRows.isEmpty() ? View.VISIBLE : View.GONE);
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void showModelDetailDialog(Models.CompositeModel m) {
        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.68f);
        ScrollView sv = palette.makeMaxHeightScrollView(activity, maxH);
        sv.setBackgroundColor(palette.surfaceElevated);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ThemePalette.dp(activity, 20), ThemePalette.dp(activity, 18),
                ThemePalette.dp(activity, 20), ThemePalette.dp(activity, 12));

        // Title & wrapping plain metadata line (never overflows on narrow phones)
        TextView titleTv = new TextView(activity);
        titleTv.setText(m.displayName);
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(20f);
        titleTv.setTypeface(null, Typeface.BOLD);
        box.addView(titleTv);

        StringBuilder metaSb = new StringBuilder();
        metaSb.append(m.vendor).append("  ·  覆盖 ").append(m.coverage).append("/4 榜");
        for (String tg : m.tags) {
            if (tg != null && !tg.isEmpty()) metaSb.append("  ·  ").append(tg);
        }
        if (m.releaseDate != null && !m.releaseDate.isEmpty()) {
            metaSb.append("  ·  ").append(m.releaseDate);
        }
        TextView metaTv = new TextView(activity);
        metaTv.setText(metaSb.toString());
        metaTv.setTextColor(palette.textMuted);
        metaTv.setTextSize(12.5f);
        metaTv.setLineSpacing(0f, 1.3f);
        metaTv.setPadding(0, ThemePalette.dp(activity, 4), 0, ThemePalette.dp(activity, 12));
        ThemePalette.applyTabular(metaTv);
        box.addView(metaTv);

        // Composite Summary Block
        LinearLayout compCard = new LinearLayout(activity);
        compCard.setOrientation(LinearLayout.VERTICAL);
        compCard.setBackground(ThemePalette.roundedBg(activity, palette.surfaceAlt, 8));
        compCard.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 12),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 12));

        LinearLayout scoreLine = new LinearLayout(activity);
        scoreLine.setOrientation(LinearLayout.HORIZONTAL);
        scoreLine.setGravity(Gravity.BOTTOM);

        TextView bigScore = new TextView(activity);
        bigScore.setText(String.format(Locale.US, "%.1f", m.compositeScore));
        bigScore.setTextColor(palette.accentText);
        bigScore.setTextSize(26f);
        bigScore.setTypeface(null, Typeface.BOLD);
        ThemePalette.applyTabular(bigScore);
        scoreLine.addView(bigScore);

        TextView rankMeta = new TextView(activity);
        rankMeta.setText(String.format(Locale.US, " / 100   ·   总榜 #%d", m.rank));
        rankMeta.setTextColor(palette.textSub);
        rankMeta.setTextSize(13f);
        rankMeta.setPadding(ThemePalette.dp(activity, 4), 0, 0, ThemePalette.dp(activity, 3));
        ThemePalette.applyTabular(rankMeta);
        scoreLine.addView(rankMeta);
        compCard.addView(scoreLine);

        if (m.aaTier != null && !m.aaTier.isEmpty()) {
            TextView tierTv = new TextView(activity);
            tierTv.setText("AA 融合采用档位：" + m.aaTier);
            tierTv.setTextColor(palette.textSub);
            tierTv.setTextSize(12f);
            tierTv.setPadding(0, ThemePalette.dp(activity, 4), 0, 0);
            compCard.addView(tierTv);
        }
        box.addView(compCard);

        // 4-Board Breakdown (uniform restrained accent bar)
        addSectionTitle(box, "各榜单得分与排名");
        addBoardBar(box, "Artificial Analysis (AA)", m.hasAa,
                m.hasAa ? String.format(Locale.US, "智能 %.2f  (#%d)", m.aaScore, m.aaRank) : "暂未收录",
                m.aaNorm);
        addBoardBar(box, "LMArena 人类盲测", m.hasArena,
                m.hasArena ? String.format(Locale.US, "Elo %.1f  (#%d)", m.arenaElo, m.arenaRank) : "暂未收录",
                m.arenaNorm);
        addBoardBar(box, "Scale SEAL HLE-Diamond", m.hasLivebench,
                m.hasLivebench ? String.format(Locale.US, "得分 %.1f  (#%d)", m.livebenchScore, m.livebenchRank) : "暂未收录",
                m.livebenchNorm);
        addBoardBar(box, "Scale SWE Atlas (代码工程)", m.hasSwe,
                m.hasSwe ? String.format(Locale.US, "得分 %.1f%%  (#%d)", m.sweScore, m.sweRank) : "暂未收录",
                m.sweNorm);

        // AA Sub-metrics
        if (m.hasAa) {
            StringBuilder sb = new StringBuilder();
            appendMetric(sb, "FrontierCode", m.aaCoding, "%");
            appendMetric(sb, "Terminal-Bench", m.aaAgentic, "%");
            appendMetric(sb, "HLE", m.aaHle, "%");
            appendMetric(sb, "GPQA", m.aaGpqa, "%");
            appendMetric(sb, "Omniscience", m.aaMmmu, "");
            appendMetric(sb, "速度", m.aaTps, " tok/s");
            appendMetric(sb, "综合价格", m.aaPrice, " $/1M");
            if (sb.length() > 0) {
                addSectionDivider(box);
                addSectionTitle(box, "AA 官方细分维度");
                addDetailText(box, sb.toString());
            }
        }

        // Arena Sub-metrics
        if (m.hasArena) {
            StringBuilder sb = new StringBuilder();
            if (!Double.isNaN(m.arenaCi)) sb.append(String.format(Locale.US, "置信区间：±%.1f   ", m.arenaCi));
            if (m.arenaVotes > 0) sb.append("投票数：").append(m.arenaVotes).append("\n");
            appendMetric(sb, "Coding Elo", m.arenaCoding, "");
            appendMetric(sb, "Hard Prompts", m.arenaHard, "");
            appendMetric(sb, "WebDev Elo", m.arenaWebdev, "");
            appendMetric(sb, "Vision Elo", m.arenaVision, "");
            if (sb.length() > 0) {
                addSectionDivider(box);
                addSectionTitle(box, "LMArena 细分表现");
                addDetailText(box, sb.toString().trim());
            }
        }

        // SEAL categories
        if (m.hasLivebench && !m.livebenchCats.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Double> e : m.livebenchCats.entrySet()) {
                if (sb.length() > 0) sb.append("  ·  ");
                sb.append(e.getKey()).append(" ").append(String.format(Locale.US, "%.1f", e.getValue()));
            }
            addSectionDivider(box);
            addSectionTitle(box, "Scale SEAL 前沿子分");
            addDetailText(box, sb.toString());
        }

        // SWE-bench agent info
        if (m.hasSwe && m.sweAgent != null && !m.sweAgent.isEmpty()) {
            addSectionDivider(box);
            addSectionTitle(box, "SWE Atlas 最佳评测条目");
            addDetailText(box, m.sweAgent + (m.sweDate.isEmpty() ? "" : "\n评测日期：" + m.sweDate));
        }

        sv.addView(box);
        AlertDialog dialog = palette.dialogBuilder(activity)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .create();
        palette.showStyledDialog(activity, dialog);
    }

    private void addSectionDivider(LinearLayout parent) {
        View div = palette.makeDivider(activity, palette.border, 0.75f, 0);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) div.getLayoutParams();
        lp.topMargin = ThemePalette.dp(activity, 14);
        parent.addView(div, lp);
    }

    private void addSectionTitle(LinearLayout parent, String title) {
        TextView tv = new TextView(activity);
        tv.setText(title);
        tv.setTextColor(palette.textMain);
        tv.setTextSize(14f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, ThemePalette.dp(activity, 14), 0, ThemePalette.dp(activity, 6));
        parent.addView(tv);
    }

    private void addDetailText(LinearLayout parent, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(palette.textSub);
        tv.setTextSize(13f);
        tv.setLineSpacing(0f, 1.45f);
        ThemePalette.applyTabular(tv);
        parent.addView(tv);
    }

    private void addBoardBar(LinearLayout parent, String label, boolean has, String rightText, double norm) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, ThemePalette.dp(activity, 7), 0, ThemePalette.dp(activity, 4));

        TextView left = new TextView(activity);
        left.setText(label);
        left.setTextColor(palette.textSub);
        left.setTextSize(12.5f);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView right = new TextView(activity);
        right.setText(rightText);
        right.setTextColor(has ? palette.textMain : palette.textMuted);
        right.setTextSize(12.5f);
        right.setTypeface(null, has ? Typeface.BOLD : Typeface.NORMAL);
        ThemePalette.applyTabular(right);
        row.addView(right);
        parent.addView(row);

        parent.addView(palette.makeProgressBar(activity, has ? norm : 0.0,
                has ? palette.accent : palette.barTrack, 3f));
    }

    private static void appendMetric(StringBuilder sb, String name, double val, String unit) {
        if (Double.isNaN(val)) return;
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append("  ·  ");
        sb.append(name).append(" ").append(String.format(Locale.US, "%.2f", val)).append(unit);
    }

    private int rankColor(int displayRank) {
        if (displayRank == 1) return palette.accentText;
        if (displayRank <= 3) return palette.textMain;
        return palette.textMuted;
    }

    private final class BoardAdapter extends BaseAdapter {
        @Override public int getCount() { return displayedRows.size(); }
        @Override public Object getItem(int position) { return displayedRows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Object obj = displayedRows.get(position);
            int displayRank = position + 1;

            LinearLayout wrapper = new LinearLayout(activity);
            wrapper.setOrientation(LinearLayout.VERTICAL);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(
                    ThemePalette.dp(activity, 16),
                    ThemePalette.dp(activity, 13),
                    ThemePalette.dp(activity, 16),
                    ThemePalette.dp(activity, 13)
            );
            ThemePalette.applyRipple(activity, row, false);

            if (obj instanceof Models.CompositeModel) {
                final Models.CompositeModel m = (Models.CompositeModel) obj;
                bindCompositeRow(row, m, displayRank);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showModelDetailDialog(m); }
                });
            } else if (obj instanceof Models.SingleBoardRow) {
                final Models.SingleBoardRow r = (Models.SingleBoardRow) obj;
                bindSingleBoardRow(row, r, displayRank);
                final Models.CompositeModel linked = compositeByCid.get(r.canonicalId);
                if (linked != null) {
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { showModelDetailDialog(linked); }
                    });
                }
            }

            wrapper.addView(row);
            if (position < displayedRows.size() - 1) {
                wrapper.addView(palette.makeDivider(activity, palette.border, 0.75f, 16));
            }
            return wrapper;
        }

        private TextView makeRankView(int displayRank) {
            TextView rk = new TextView(activity);
            rk.setText(String.valueOf(displayRank));
            rk.setTextColor(rankColor(displayRank));
            rk.setTextSize(displayRank == 1 ? 16f : 14.5f);
            rk.setTypeface(null, displayRank <= 3 ? Typeface.BOLD : Typeface.NORMAL);
            rk.setMinWidth(ThemePalette.dp(activity, 30));
            ThemePalette.applyTabular(rk);
            return rk;
        }

        private void bindCompositeRow(LinearLayout row, Models.CompositeModel m, int displayRank) {
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            top.addView(makeRankView(displayRank));

            LinearLayout nameCol = new LinearLayout(activity);
            nameCol.setOrientation(LinearLayout.VERTICAL);
            TextView nameTv = new TextView(activity);
            nameTv.setText(m.displayName);
            nameTv.setTextColor(palette.textMain);
            nameTv.setTextSize(15f);
            nameTv.setTypeface(null, Typeface.BOLD);
            nameTv.setMaxLines(1);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameCol.addView(nameTv);

            SpannableStringBuilder metaSb = new SpannableStringBuilder();
            metaSb.append(m.vendor);
            metaSb.setSpan(new ForegroundColorSpan(palette.textSub), 0, m.vendor.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            StringBuilder tail = new StringBuilder(" · " + m.coverage + "/4 榜");
            for (int i = 0; i < Math.min(2, m.tags.size()); i++) {
                String tg = m.tags.get(i);
                if (tg != null && !tg.isEmpty()) tail.append(" · ").append(tg);
            }
            int tailStart = metaSb.length();
            metaSb.append(tail.toString());
            metaSb.setSpan(new ForegroundColorSpan(palette.textMuted), tailStart, metaSb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

            TextView metaTv = new TextView(activity);
            metaTv.setText(metaSb);
            metaTv.setTextSize(12f);
            metaTv.setMaxLines(1);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            metaTv.setPadding(0, ThemePalette.dp(activity, 2), 0, 0);
            ThemePalette.applyTabular(metaTv);
            nameCol.addView(metaTv);

            top.addView(nameCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView scoreTv = new TextView(activity);
            scoreTv.setText(String.format(Locale.US, "%.1f", m.compositeScore));
            scoreTv.setTextColor(displayRank == 1 ? palette.accentText : palette.textMain);
            scoreTv.setTextSize(19f);
            scoreTv.setTypeface(null, Typeface.BOLD);
            scoreTv.setPadding(ThemePalette.dp(activity, 10), 0, 0, 0);
            ThemePalette.applyTabular(scoreTv);
            top.addView(scoreTv);
            row.addView(top);

            StringBuilder line = new StringBuilder();
            if (m.hasAa) line.append(String.format(Locale.US, "AA %.1f", m.aaScore));
            if (m.hasArena) {
                if (line.length() > 0) line.append("  ·  ");
                line.append(String.format(Locale.US, "Arena %.0f", m.arenaElo));
            }
            if (m.hasLivebench) {
                if (line.length() > 0) line.append("  ·  ");
                line.append(String.format(Locale.US, "HLE %.1f", m.livebenchScore));
            }
            if (m.hasSwe) {
                if (line.length() > 0) line.append("  ·  ");
                line.append(String.format(Locale.US, "SWE %.1f", m.sweScore));
            }
            if (line.length() > 0) {
                TextView metricsTv = new TextView(activity);
                metricsTv.setText(line.toString());
                metricsTv.setTextColor(palette.textMuted);
                metricsTv.setTextSize(11.5f);
                metricsTv.setPadding(ThemePalette.dp(activity, 30), ThemePalette.dp(activity, 5), 0, ThemePalette.dp(activity, 6));
                ThemePalette.applyTabular(metricsTv);
                row.addView(metricsTv);
            }

            LinearLayout barWrap = new LinearLayout(activity);
            barWrap.setPadding(ThemePalette.dp(activity, 30), line.length() > 0 ? 0 : ThemePalette.dp(activity, 6), 0, 0);
            barWrap.addView(palette.makeProgressBar(
                    activity,
                    m.compositeScore,
                    displayRank == 1 ? palette.accent : palette.textSub,
                    2.5f));
            row.addView(barWrap);
        }

        private void bindSingleBoardRow(LinearLayout row, Models.SingleBoardRow r, int displayRank) {
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            top.addView(makeRankView(displayRank));

            LinearLayout mid = new LinearLayout(activity);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView nameTv = new TextView(activity);
            nameTv.setText(r.name);
            nameTv.setTextColor(palette.textMain);
            nameTv.setTextSize(14.5f);
            nameTv.setTypeface(null, Typeface.BOLD);
            nameTv.setMaxLines(2);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            mid.addView(nameTv);

            SpannableStringBuilder metaSb = new SpannableStringBuilder();
            metaSb.append(r.vendor);
            metaSb.setSpan(new ForegroundColorSpan(palette.textSub), 0, r.vendor.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (r.openWeights) {
                int s = metaSb.length();
                metaSb.append(" · 开源");
                metaSb.setSpan(new ForegroundColorSpan(palette.green), s, metaSb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (r.deprecated) {
                int s = metaSb.length();
                metaSb.append(" · 旧版");
                metaSb.setSpan(new ForegroundColorSpan(palette.textMuted), s, metaSb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            TextView metaTv = new TextView(activity);
            metaTv.setText(metaSb);
            metaTv.setTextSize(12f);
            metaTv.setMaxLines(1);
            metaTv.setEllipsize(TextUtils.TruncateAt.END);
            metaTv.setPadding(0, ThemePalette.dp(activity, 2), 0, 0);
            mid.addView(metaTv);

            top.addView(mid, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            double val = r.primaryScore;
            String fmt = "%.1f";
            if (activeBoard == BOARD_AA) {
                val = aaSortMode == 1 ? r.coding : (aaSortMode == 2 ? r.agentic : r.primaryScore);
                fmt = "%.1f";
            } else if (activeBoard == BOARD_ARENA) {
                fmt = "%.0f";
            } else if (activeBoard == BOARD_SWEBENCH) {
                fmt = "%.1f%%";
            }
            TextView scoreTv = new TextView(activity);
            scoreTv.setText(String.format(Locale.US, fmt, val));
            scoreTv.setTextColor(displayRank == 1 ? palette.accentText : palette.textMain);
            scoreTv.setTextSize(17.5f);
            scoreTv.setTypeface(null, Typeface.BOLD);
            scoreTv.setPadding(ThemePalette.dp(activity, 10), 0, 0, 0);
            ThemePalette.applyTabular(scoreTv);
            top.addView(scoreTv);
            row.addView(top);

            String sub = "";
            if (activeBoard == BOARD_AA) {
                StringBuilder sb = new StringBuilder();
                if (!Double.isNaN(r.coding)) sb.append(String.format(Locale.US, "编程 %.1f", r.coding));
                if (!Double.isNaN(r.agentic)) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(String.format(Locale.US, "Agent %.1f", r.agentic));
                }
                if (!Double.isNaN(r.tps)) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(String.format(Locale.US, "%.0f tok/s", r.tps));
                }
                if (!Double.isNaN(r.price)) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(String.format(Locale.US, "$%.2f/1M", r.price));
                }
                sub = sb.toString();
            } else if (activeBoard == BOARD_ARENA) {
                String ciStr = Double.isNaN(r.ci) ? "" : String.format(Locale.US, "±%.1f  ", r.ci);
                sub = ciStr + (r.votes > 0 ? r.votes + " 票" : "") + (r.date.isEmpty() ? "" : " · " + r.date);
            } else if (activeBoard == BOARD_LIVEBENCH && !r.categories.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                int shown = 0;
                for (Map.Entry<String, Double> e : r.categories.entrySet()) {
                    if (shown++ >= 4) break;
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(e.getKey()).append(" ").append(String.format(Locale.US, "%.1f", e.getValue()));
                }
                sub = sb.toString();
            } else if (activeBoard == BOARD_SWEBENCH) {
                sub = r.subTitle + (r.date.isEmpty() ? "" : " · " + r.date);
            }

            if (!sub.isEmpty()) {
                TextView subTv = new TextView(activity);
                subTv.setText(sub);
                subTv.setTextColor(palette.textMuted);
                subTv.setTextSize(11.5f);
                subTv.setPadding(ThemePalette.dp(activity, 30), ThemePalette.dp(activity, 4), 0, 0);
                ThemePalette.applyTabular(subTv);
                row.addView(subTv);
            }
        }
    }
}
