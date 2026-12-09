package cn.aipulse.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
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
    private LinearLayout contextCtrlRow;
    private TextView boardCaptionTv;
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

        // Primary 5-board strip
        HorizontalScrollView bScroll = new HorizontalScrollView(activity);
        bScroll.setHorizontalScrollBarEnabled(false);
        bScroll.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 8),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4));
        boardTabRow = new LinearLayout(activity);
        boardTabRow.setOrientation(LinearLayout.HORIZONTAL);
        bScroll.addView(boardTabRow);
        root.addView(bScroll);

        // Search input
        LinearLayout searchWrap = new LinearLayout(activity);
        searchWrap.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4));
        EditText searchBox = new EditText(activity);
        searchBox.setHint("搜索模型（如 Gemini / Claude / GPT / DeepSeek）");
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
                rebuildRows();
            }
        });
        searchWrap.addView(searchBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(searchWrap);

        // Vendor filter strip
        HorizontalScrollView vScroll = new HorizontalScrollView(activity);
        vScroll.setHorizontalScrollBarEnabled(false);
        vScroll.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4));
        vendorRow = new LinearLayout(activity);
        vendorRow.setOrientation(LinearLayout.HORIZONTAL);
        vScroll.addView(vendorRow);
        root.addView(vScroll);

        // Contextual controls (multi-board toggle / AA sort / LMArena sub-tabs)
        HorizontalScrollView cScroll = new HorizontalScrollView(activity);
        cScroll.setHorizontalScrollBarEnabled(false);
        cScroll.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 4));
        contextCtrlRow = new LinearLayout(activity);
        contextCtrlRow.setOrientation(LinearLayout.HORIZONTAL);
        contextCtrlRow.setGravity(Gravity.CENTER_VERTICAL);
        cScroll.addView(contextCtrlRow);
        root.addView(cScroll);

        boardCaptionTv = new TextView(activity);
        boardCaptionTv.setTextColor(p.textMuted);
        boardCaptionTv.setTextSize(11.5f);
        boardCaptionTv.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 4));
        root.addView(boardCaptionTv);

        listView = new ListView(activity);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setClipToPadding(false);
        listView.setPadding(ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 2),
                ThemePalette.dp(activity, 12), ThemePalette.dp(activity, 14));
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
            TextView chip = palette.makeChip(activity, BOARD_NAMES[i], activeBoard == idx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = ThemePalette.dp(activity, 8);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    activeBoard = idx;
                    rebuildAllBarsAndRows();
                }
            });
            boardTabRow.addView(chip, lp);
        }
    }

    private void rebuildVendorChips() {
        if (vendorRow == null || palette == null) return;
        vendorRow.removeAllViews();
        for (int i = 0; i < VENDORS.length; i++) {
            final String vName = VENDORS[i];
            boolean sel = vName.equals(selectedVendor);
            TextView chip = palette.makeChip(activity, vName, sel);
            chip.setTextSize(12f);
            chip.setPadding(ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 4),
                    ThemePalette.dp(activity, 10), ThemePalette.dp(activity, 4));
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
            addTogglePill(onlyMultiBoard ? "✓ 仅多榜交叉 (≥2)" : "显示全部 (含单榜)", onlyMultiBoard, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onlyMultiBoard = !onlyMultiBoard;
                    rebuildContextControls();
                    rebuildRows();
                }
            });
            addTogglePill(hideDeprecated ? "✓ 隐藏废弃" : "含废弃模型", hideDeprecated, new View.OnClickListener() {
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
                addTogglePill(sorts[i], aaSortMode == mode, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        aaSortMode = mode;
                        rebuildContextControls();
                        rebuildRows();
                    }
                });
            }
            addTogglePill(hideDeprecated ? "✓ 隐藏废弃" : "含废弃模型", hideDeprecated, new View.OnClickListener() {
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
                addTogglePill(subs[i], arenaSubTab == sub, new View.OnClickListener() {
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
                addTogglePill(subs[i], sealSubTab == sub, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        sealSubTab = sub;
                        rebuildContextControls();
                        rebuildRows();
                    }
                });
            }
        }
    }

    private void addTogglePill(String text, boolean active, View.OnClickListener listener) {
        TextView tv = palette.makePill(
                activity,
                text,
                active ? palette.accentSoft : palette.surfaceAlt,
                active ? palette.accentText : palette.textSub,
                11.5f
        );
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
            caption = "融合权重 AA 35% · Arena 30% · SEAL HLE 20% · SWE Atlas 15% | 共 " + displayedRows.size() + " 个模型";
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
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void showModelDetailDialog(Models.CompositeModel m) {
        ScrollView sv = new ScrollView(activity);
        sv.setBackgroundColor(palette.surface);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ThemePalette.dp(activity, 18), ThemePalette.dp(activity, 16),
                ThemePalette.dp(activity, 18), ThemePalette.dp(activity, 16));

        // Title & Vendor
        TextView titleTv = new TextView(activity);
        titleTv.setText(m.displayName);
        titleTv.setTextColor(palette.textMain);
        titleTv.setTextSize(19);
        titleTv.setTypeface(null, Typeface.BOLD);
        box.addView(titleTv);

        LinearLayout badgeRow = new LinearLayout(activity);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setPadding(0, ThemePalette.dp(activity, 8), 0, ThemePalette.dp(activity, 12));
        int[] vc = palette.vendorBadgeColors(m.vendor);
        badgeRow.addView(palette.makePill(activity, m.vendor, vc[0], vc[1], 11.5f));
        addSpacedPill(badgeRow, "覆盖 " + m.coverage + "/4 榜", palette.accentSoft, palette.accentText);
        for (String tg : m.tags) {
            addSpacedPill(badgeRow, tg, palette.surfaceAlt, palette.textSub);
        }
        if (m.releaseDate != null && !m.releaseDate.isEmpty()) {
            addSpacedPill(badgeRow, m.releaseDate, palette.surfaceAlt, palette.textMuted);
        }
        box.addView(badgeRow);

        // Composite Summary Banner
        LinearLayout compCard = new LinearLayout(activity);
        compCard.setOrientation(LinearLayout.VERTICAL);
        compCard.setBackground(ThemePalette.roundedBg(activity, palette.surfaceAlt, 12));
        compCard.setPadding(ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 12),
                ThemePalette.dp(activity, 14), ThemePalette.dp(activity, 12));
        TextView compVal = new TextView(activity);
        compVal.setText(String.format(Locale.US, "综合评分 %.1f / 100   （总榜 #%d）", m.compositeScore, m.rank));
        compVal.setTextColor(palette.accentText);
        compVal.setTextSize(15.5f);
        compVal.setTypeface(null, Typeface.BOLD);
        compCard.addView(compVal);
        if (m.aaTier != null && !m.aaTier.isEmpty()) {
            TextView tierTv = new TextView(activity);
            tierTv.setText("AA 融合采用档位：" + m.aaTier);
            tierTv.setTextColor(palette.textSub);
            tierTv.setTextSize(12);
            tierTv.setPadding(0, ThemePalette.dp(activity, 4), 0, 0);
            compCard.addView(tierTv);
        }
        box.addView(compCard);

        // 4-Board Breakdown
        addSectionTitle(box, "各榜单得分与排名");
        addBoardBar(box, "Artificial Analysis (AA)", m.hasAa,
                m.hasAa ? String.format(Locale.US, "智能 %.2f  (#%d)", m.aaScore, m.aaRank) : "暂未收录",
                m.aaNorm, palette.accent);
        addBoardBar(box, "LMArena 人类盲测", m.hasArena,
                m.hasArena ? String.format(Locale.US, "Elo %.1f  (#%d)", m.arenaElo, m.arenaRank) : "暂未收录",
                m.arenaNorm, palette.green);
        addBoardBar(box, "Scale SEAL HLE-Diamond", m.hasLivebench,
                m.hasLivebench ? String.format(Locale.US, "得分 %.1f  (#%d)", m.livebenchScore, m.livebenchRank) : "暂未收录",
                m.livebenchNorm, palette.amber);
        addBoardBar(box, "Scale SWE Atlas (代码工程)", m.hasSwe,
                m.hasSwe ? String.format(Locale.US, "得分 %.1f%%  (#%d)", m.sweScore, m.sweRank) : "暂未收录",
                m.sweNorm, Color.parseColor("#8B5CF6"));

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
                addSectionTitle(box, "LMArena 细分表现");
                addDetailText(box, sb.toString().trim());
            }
        }

        // LiveBench categories
        if (m.hasLivebench && !m.livebenchCats.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Double> e : m.livebenchCats.entrySet()) {
                if (sb.length() > 0) sb.append("  ·  ");
                sb.append(e.getKey()).append(" ").append(String.format(Locale.US, "%.1f", e.getValue()));
            }
            addSectionTitle(box, "Scale SEAL 前沿子分");
            addDetailText(box, sb.toString());
        }

        // SWE-bench agent info
        if (m.hasSwe && m.sweAgent != null && !m.sweAgent.isEmpty()) {
            addSectionTitle(box, "SWE Atlas 最佳评测条目");
            addDetailText(box, m.sweAgent + (m.sweDate.isEmpty() ? "" : "\n评测日期：" + m.sweDate));
        }

        sv.addView(box);
        new AlertDialog.Builder(activity)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void addSpacedPill(LinearLayout row, String text, int bg, int fg) {
        TextView tv = palette.makePill(activity, text, bg, fg, 11f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = ThemePalette.dp(activity, 6);
        row.addView(tv, lp);
    }

    private void addSectionTitle(LinearLayout parent, String title) {
        TextView tv = new TextView(activity);
        tv.setText(title);
        tv.setTextColor(palette.textMain);
        tv.setTextSize(14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, ThemePalette.dp(activity, 14), 0, ThemePalette.dp(activity, 6));
        parent.addView(tv);
    }

    private void addDetailText(LinearLayout parent, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(palette.textSub);
        tv.setTextSize(13);
        tv.setLineSpacing(0f, 1.4f);
        parent.addView(tv);
    }

    private void addBoardBar(LinearLayout parent, String label, boolean has, String rightText, double norm, int color) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, ThemePalette.dp(activity, 5), 0, ThemePalette.dp(activity, 3));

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
        row.addView(right);
        parent.addView(row);

        parent.addView(palette.makeProgressBar(activity, has ? norm : 0.0, has ? color : palette.barTrack));
    }

    private static void appendMetric(StringBuilder sb, String name, double val, String unit) {
        if (Double.isNaN(val)) return;
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append("  ·  ");
        sb.append(name).append(" ").append(String.format(Locale.US, "%.2f", val)).append(unit);
    }

    private int rankColor(int displayRank) {
        if (displayRank == 1) return Color.parseColor("#D97706");
        if (displayRank == 2) return Color.parseColor("#64748B");
        if (displayRank == 3) return Color.parseColor("#B45309");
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
            wrapper.setPadding(0, ThemePalette.dp(activity, 4), 0, ThemePalette.dp(activity, 4));

            LinearLayout card = palette.makeCard(activity, 13, 11);

            if (obj instanceof Models.CompositeModel) {
                final Models.CompositeModel m = (Models.CompositeModel) obj;
                bindCompositeCard(card, m, displayRank);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showModelDetailDialog(m); }
                });
            } else if (obj instanceof Models.SingleBoardRow) {
                final Models.SingleBoardRow r = (Models.SingleBoardRow) obj;
                bindSingleBoardCard(card, r, displayRank);
                final Models.CompositeModel linked = compositeByCid.get(r.canonicalId);
                if (linked != null) {
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { showModelDetailDialog(linked); }
                    });
                }
            }

            wrapper.addView(card);
            return wrapper;
        }

        private void bindCompositeCard(LinearLayout card, Models.CompositeModel m, int displayRank) {
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView rk = new TextView(activity);
            rk.setText("#" + displayRank);
            rk.setTextColor(rankColor(displayRank));
            rk.setTextSize(14.5f);
            rk.setTypeface(null, Typeface.BOLD);
            rk.setMinWidth(ThemePalette.dp(activity, 34));
            top.addView(rk);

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

            LinearLayout subPills = new LinearLayout(activity);
            subPills.setOrientation(LinearLayout.HORIZONTAL);
            subPills.setPadding(0, ThemePalette.dp(activity, 4), 0, 0);
            int[] vc = palette.vendorBadgeColors(m.vendor);
            subPills.addView(palette.makePill(activity, m.vendor, vc[0], vc[1], 10.5f));
            addSpacedPill(subPills, m.coverage + "/4榜",
                    m.coverage >= 2 ? palette.greenSoft : palette.amberSoft,
                    m.coverage >= 2 ? palette.green : palette.amber);
            for (int i = 0; i < Math.min(2, m.tags.size()); i++) {
                addSpacedPill(subPills, m.tags.get(i), palette.surfaceAlt, palette.textSub);
            }
            nameCol.addView(subPills);

            top.addView(nameCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView scoreTv = new TextView(activity);
            scoreTv.setText(String.format(Locale.US, "%.1f", m.compositeScore));
            scoreTv.setTextColor(palette.accentText);
            scoreTv.setTextSize(18f);
            scoreTv.setTypeface(null, Typeface.BOLD);
            scoreTv.setPadding(ThemePalette.dp(activity, 8), 0, 0, 0);
            top.addView(scoreTv);
            card.addView(top);

            // Inline cross-board score line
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
            TextView metricsTv = new TextView(activity);
            metricsTv.setText(line.toString());
            metricsTv.setTextColor(palette.textSub);
            metricsTv.setTextSize(12f);
            metricsTv.setPadding(ThemePalette.dp(activity, 34), ThemePalette.dp(activity, 6), 0, ThemePalette.dp(activity, 5));
            card.addView(metricsTv);

            LinearLayout barWrap = new LinearLayout(activity);
            barWrap.setPadding(ThemePalette.dp(activity, 34), 0, 0, 0);
            barWrap.addView(palette.makeProgressBar(activity, m.compositeScore, palette.accent));
            card.addView(barWrap);
        }

        private void bindSingleBoardCard(LinearLayout card, Models.SingleBoardRow r, int displayRank) {
            LinearLayout top = new LinearLayout(activity);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView rk = new TextView(activity);
            rk.setText("#" + displayRank);
            rk.setTextColor(rankColor(displayRank));
            rk.setTextSize(14.5f);
            rk.setTypeface(null, Typeface.BOLD);
            rk.setMinWidth(ThemePalette.dp(activity, 34));
            top.addView(rk);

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

            LinearLayout pills = new LinearLayout(activity);
            pills.setOrientation(LinearLayout.HORIZONTAL);
            pills.setPadding(0, ThemePalette.dp(activity, 4), 0, 0);
            int[] vc = palette.vendorBadgeColors(r.vendor);
            pills.addView(palette.makePill(activity, r.vendor, vc[0], vc[1], 10.5f));
            if (r.openWeights) addSpacedPill(pills, "开源", palette.greenSoft, palette.green);
            if (r.deprecated) addSpacedPill(pills, "旧版", palette.surfaceAlt, palette.textMuted);
            mid.addView(pills);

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
            scoreTv.setTextColor(palette.accentText);
            scoreTv.setTextSize(17f);
            scoreTv.setTypeface(null, Typeface.BOLD);
            scoreTv.setPadding(ThemePalette.dp(activity, 8), 0, 0, 0);
            top.addView(scoreTv);
            card.addView(top);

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
                subTv.setTextColor(palette.textSub);
                subTv.setTextSize(12f);
                subTv.setPadding(ThemePalette.dp(activity, 34), ThemePalette.dp(activity, 6), 0, 0);
                card.addView(subTv);
            }
        }
    }
}
