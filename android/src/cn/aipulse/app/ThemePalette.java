package cn.aipulse.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class ThemePalette {

    public final boolean dark;
    public final int bg;
    public final int surface;
    public final int surfaceElevated;
    public final int surfaceAlt;
    public final int navBg;
    public final int border;
    public final int borderStrong;
    public final int textMain;
    public final int textSub;
    public final int textMuted;
    public final int accent;
    public final int accentSoft;
    public final int accentText;
    public final int inkActiveBg;
    public final int inkActiveFg;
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
            bg = Color.parseColor("#131210");
            surface = Color.parseColor("#131210");
            surfaceElevated = Color.parseColor("#1B1916");
            surfaceAlt = Color.parseColor("#22201C");
            navBg = Color.parseColor("#131210");
            border = Color.parseColor("#2A2722");
            borderStrong = Color.parseColor("#3F3A32");
            textMain = Color.parseColor("#F2EFE9");
            textSub = Color.parseColor("#BDB7AC");
            textMuted = Color.parseColor("#857F74");
            accent = Color.parseColor("#DF6B52");
            accentSoft = Color.parseColor("#2F1D18");
            accentText = Color.parseColor("#EA8A74");
            inkActiveBg = Color.parseColor("#F2EFE9");
            inkActiveFg = Color.parseColor("#131210");
            green = Color.parseColor("#6FAF8B");
            greenSoft = Color.parseColor("#192920");
            amber = Color.parseColor("#D4A154");
            amberSoft = Color.parseColor("#2B2214");
            red = Color.parseColor("#D97777");
            redSoft = Color.parseColor("#2C1A1A");
            barTrack = Color.parseColor("#2B2823");
        } else {
            bg = Color.parseColor("#FAF8F4");
            surface = Color.parseColor("#FAF8F4");
            surfaceElevated = Color.parseColor("#FFFFFF");
            surfaceAlt = Color.parseColor("#EFECE4");
            navBg = Color.parseColor("#FAF8F4");
            border = Color.parseColor("#E4DFD5");
            borderStrong = Color.parseColor("#C9C2B5");
            textMain = Color.parseColor("#171614");
            textSub = Color.parseColor("#4D4942");
            textMuted = Color.parseColor("#6F6A61");
            accent = Color.parseColor("#B8432E");
            accentSoft = Color.parseColor("#F5E6E2");
            accentText = Color.parseColor("#9E3623");
            inkActiveBg = Color.parseColor("#171614");
            inkActiveFg = Color.parseColor("#FAF8F4");
            green = Color.parseColor("#2F6F4E");
            greenSoft = Color.parseColor("#E5EFE9");
            amber = Color.parseColor("#9A6318");
            amberSoft = Color.parseColor("#F4ECDC");
            red = Color.parseColor("#A63434");
            redSoft = Color.parseColor("#F4E4E4");
            barTrack = Color.parseColor("#E5E0D6");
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

    public static void applyTabular(TextView tv) {
        tv.setFontFeatureSettings("tnum");
    }

    public static void applyRipple(Context ctx, View view, boolean borderless) {
        TypedValue tv = new TypedValue();
        int attr = borderless
                ? android.R.attr.selectableItemBackgroundBorderless
                : android.R.attr.selectableItemBackground;
        if (ctx.getTheme().resolveAttribute(attr, tv, true) && tv.resourceId != 0) {
            Drawable d = ctx.getDrawable(tv.resourceId);
            if (d != null) {
                view.setForeground(d);
            }
        }
    }

    public View makeDivider(Context ctx, int color, float heightDp, int marginHDp) {
        View v = new View(ctx);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, heightDp)));
        if (marginHDp > 0) {
            int m = dp(ctx, marginHDp);
            lp.leftMargin = m;
            lp.rightMargin = m;
        }
        v.setLayoutParams(lp);
        return v;
    }

    public View makeDot(Context ctx, int sizeDp, int color) {
        View v = new View(ctx);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        v.setBackground(d);
        int px = dp(ctx, sizeDp);
        v.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return v;
    }

    public ImageView makeTintedIcon(Context ctx, int resId, int sizeDp, int color) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        int px = dp(ctx, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }

    public LinearLayout makeUnderlineTab(Context ctx, String text, boolean selected, float textSp) {
        LinearLayout tab = new LinearLayout(ctx);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER_HORIZONTAL);
        applyRipple(ctx, tab, false);

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(textSp);
        tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        tv.setTextColor(selected ? textMain : textMuted);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 2), dp(ctx, 10), dp(ctx, 2), dp(ctx, 8));
        applyTabular(tv);
        tab.addView(tv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View line = new View(ctx);
        line.setBackgroundColor(selected ? accent : Color.TRANSPARENT);
        tab.addView(line, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 2)));
        return tab;
    }

    public TextView makeSoftToggle(
            Context ctx, String text, boolean active, boolean useInk, float textSp, int padHDp, int padVDp
    ) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(textSp);
        tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, padHDp), dp(ctx, padVDp), dp(ctx, padHDp), dp(ctx, padVDp));
        applyTabular(tv);
        if (active) {
            tv.setTextColor(useInk ? inkActiveFg : accentText);
            tv.setBackground(roundedBg(ctx, useInk ? inkActiveBg : accentSoft, 6));
        } else {
            tv.setTextColor(textMuted);
            tv.setBackgroundColor(Color.TRANSPARENT);
        }
        applyRipple(ctx, tv, false);
        return tv;
    }

    public LinearLayout makeSearchField(Context ctx, String hint, String initialText, TextWatcher watcher) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.setMinimumHeight(dp(ctx, 40));
        wrap.setBackground(roundedBg(ctx, surfaceAlt, 8));
        wrap.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);

        ImageView icon = makeTintedIcon(ctx, R.drawable.ic_search, 16, textMuted);
        LinearLayout.LayoutParams ip = (LinearLayout.LayoutParams) icon.getLayoutParams();
        ip.rightMargin = dp(ctx, 8);
        wrap.addView(icon, ip);

        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(textMuted);
        et.setTextColor(textMain);
        et.setTextSize(13.5f);
        et.setSingleLine(true);
        et.setBackground(null);
        et.setPadding(0, dp(ctx, 8), 0, dp(ctx, 8));
        et.setText(initialText);
        if (watcher != null) {
            et.addTextChangedListener(watcher);
        }
        wrap.addView(et, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return wrap;
    }

    public View makeProgressBar(Context ctx, double pct, int fillColor, float heightDp) {
        double clamped = Math.max(0.0, Math.min(100.0, pct));
        float r = Math.max(1f, heightDp / 2f);
        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(roundedBg(ctx, barTrack, r));
        track.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(2, dp(ctx, heightDp))));

        if (clamped > 0.0) {
            View fill = new View(ctx);
            fill.setBackground(roundedBg(ctx, fillColor, r));
            track.addView(fill, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, (float) clamped));
        }
        if (clamped < 100.0) {
            View rem = new View(ctx);
            track.addView(rem, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, (float) (100.0 - clamped)));
        }
        return track;
    }

    public ScrollView makeMaxHeightScrollView(Context ctx, final int maxHeightPx) {
        return new ScrollView(ctx) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int capped = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, capped);
            }
        };
    }

    public AlertDialog.Builder dialogBuilder(Context ctx) {
        int themeRes = dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(ctx, themeRes);
    }

    public void showStyledDialog(Context ctx, AlertDialog dialog) {
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new InsetDrawable(
                    roundedStrokeBg(ctx, surfaceElevated, border, 0.8f, 14),
                    dp(ctx, 16)));
        }
        Button pos = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (pos != null) pos.setTextColor(accentText);
        Button neg = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
        if (neg != null) neg.setTextColor(textSub);
    }
}
