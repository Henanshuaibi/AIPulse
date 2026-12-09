package cn.aipulse.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class ThemePalette {

    public final boolean dark;
    public final int bg;
    public final int surface;
    public final int surfaceAlt;
    public final int navBg;
    public final int border;
    public final int textMain;
    public final int textSub;
    public final int textMuted;
    public final int accent;
    public final int accentSoft;
    public final int accentText;
    public final int green;
    public final int greenSoft;
    public final int amber;
    public final int amberSoft;
    public final int red;
    public final int redSoft;
    public final int barTrack;

    private ThemePalette(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = Color.parseColor("#0B1120");
            surface = Color.parseColor("#131C31");
            surfaceAlt = Color.parseColor("#1B263E");
            navBg = Color.parseColor("#0F172A");
            border = Color.parseColor("#24324D");
            textMain = Color.parseColor("#F1F5F9");
            textSub = Color.parseColor("#94A3B8");
            textMuted = Color.parseColor("#64748B");
            accent = Color.parseColor("#3B82F6");
            accentSoft = Color.parseColor("#1E3A5F");
            accentText = Color.parseColor("#93C5FD");
            green = Color.parseColor("#34D399");
            greenSoft = Color.parseColor("#064E3B");
            amber = Color.parseColor("#FBBF24");
            amberSoft = Color.parseColor("#451A03");
            red = Color.parseColor("#F87171");
            redSoft = Color.parseColor("#450A0A");
            barTrack = Color.parseColor("#24324D");
        } else {
            bg = Color.parseColor("#F4F6FB");
            surface = Color.parseColor("#FFFFFF");
            surfaceAlt = Color.parseColor("#EEF2F9");
            navBg = Color.parseColor("#FFFFFF");
            border = Color.parseColor("#E2E8F0");
            textMain = Color.parseColor("#0F172A");
            textSub = Color.parseColor("#475569");
            textMuted = Color.parseColor("#94A3B8");
            accent = Color.parseColor("#2563EB");
            accentSoft = Color.parseColor("#DBEAFE");
            accentText = Color.parseColor("#1D4ED8");
            green = Color.parseColor("#059669");
            greenSoft = Color.parseColor("#D1FAE5");
            amber = Color.parseColor("#B45309");
            amberSoft = Color.parseColor("#FEF3C7");
            red = Color.parseColor("#DC2626");
            redSoft = Color.parseColor("#FEE2E2");
            barTrack = Color.parseColor("#E2E8F0");
        }
    }

    public static ThemePalette of(boolean dark) {
        return new ThemePalette(dark);
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable roundedBg(Context ctx, int fillColor, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static GradientDrawable roundedStrokeBg(
            Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp
    ) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public int[] vendorBadgeColors(String vendor) {
        if ("Google".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#172E54"), Color.parseColor("#60A5FA")}
                    : new int[]{Color.parseColor("#DBEAFE"), Color.parseColor("#1D4ED8")};
        }
        if ("Anthropic".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#432515"), Color.parseColor("#FDBA74")}
                    : new int[]{Color.parseColor("#FFEDD5"), Color.parseColor("#C2410C")};
        }
        if ("OpenAI".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#0B3B2E"), Color.parseColor("#6EE7B7")}
                    : new int[]{Color.parseColor("#D1FAE5"), Color.parseColor("#047857")};
        }
        if ("DeepSeek".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#2E1A54"), Color.parseColor("#C4B5FD")}
                    : new int[]{Color.parseColor("#EDE9FE"), Color.parseColor("#6D28D9")};
        }
        if ("Meta".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#0E3247"), Color.parseColor("#7DD3FC")}
                    : new int[]{Color.parseColor("#E0F2FE"), Color.parseColor("#0369A1")};
        }
        if ("xAI".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#27272A"), Color.parseColor("#E4E4E7")}
                    : new int[]{Color.parseColor("#E4E4E7"), Color.parseColor("#18181B")};
        }
        if ("Qwen".equalsIgnoreCase(vendor)) {
            return dark
                    ? new int[]{Color.parseColor("#3B1B47"), Color.parseColor("#F0ABFC")}
                    : new int[]{Color.parseColor("#FAE8FF"), Color.parseColor("#A21CAF")};
        }
        return new int[]{surfaceAlt, textSub};
    }

    public LinearLayout makeCard(Context ctx, int padHDp, int padVDp) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedStrokeBg(ctx, surface, border, 0.8f, 14));
        card.setPadding(dp(ctx, padHDp), dp(ctx, padVDp), dp(ctx, padHDp), dp(ctx, padVDp));
        return card;
    }

    public TextView makePill(Context ctx, String text, int bgColor, int fgColor, float textSp) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(fgColor);
        tv.setTextSize(textSp);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
        tv.setBackground(roundedBg(ctx, bgColor, 16));
        return tv;
    }

    public TextView makeChip(Context ctx, String text, boolean selected) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6));
        if (selected) {
            tv.setTextColor(Color.WHITE);
            tv.setBackground(roundedBg(ctx, accent, 18));
        } else {
            tv.setTextColor(textSub);
            tv.setBackground(roundedStrokeBg(ctx, surface, border, 0.8f, 18));
        }
        return tv;
    }

    public View makeProgressBar(Context ctx, double pct, int fillColor) {
        double clamped = Math.max(0.0, Math.min(100.0, pct));
        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(roundedBg(ctx, barTrack, 4));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 7));
        track.setLayoutParams(tp);

        View fill = new View(ctx);
        fill.setBackground(roundedBg(ctx, fillColor, 4));
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, (float) clamped);
        track.addView(fill, fp);

        View rem = new View(ctx);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, (float) (100.0 - clamped));
        track.addView(rem, rp);
        return track;
    }
}
