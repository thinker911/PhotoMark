package com.thinker.photomark;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** 通用小控件：圆角底、开关、分隔线、行 */
public class PmUi {

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(int color, float radius, int strokeW, int strokeC) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (strokeW > 0) g.setStroke(strokeW, strokeC);
        return g;
    }

    /** 卡片容器：深底 + 细描边 + 圆角 18 */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Theme.CARD, dp(c, 18), dp(c, 1), Theme.STROKE));
        int p = dp(c, 16);
        card.setPadding(p, dp(c, 16), p, dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 14);
        card.setLayoutParams(lp);
        return card;
    }

    public static TextView title(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(Theme.TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.STROKE_SOFT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.7f)));
        lp.topMargin = dp(c, 12);
        lp.bottomMargin = dp(c, 12);
        v.setLayoutParams(lp);
        return v;
    }

    /** 一行：左标题，右值（可带箭头） */
    public static LinearLayout row(Context c, String label, String value, boolean arrow) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);

        TextView l = new TextView(c);
        l.setText(label);
        l.setTextSize(14);
        l.setTextColor(Theme.TEXT);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(13);
        v.setTextColor(Theme.TEXT2);
        v.setTag("value");
        r.addView(v);

        if (arrow) {
            TextView a = new TextView(c);
            a.setText("›");
            a.setTextSize(17);
            a.setTextColor(Theme.HINT);
            a.setPadding(dp(c, 7), 0, 0, 0);
            r.addView(a);
        }
        return r;
    }

    public static TextView valueOf(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            if ("value".equals(v.getTag())) return (TextView) v;
        }
        return null;
    }

    /** 胶囊开关 */
    public static View toggle(Context c, final boolean on0, final Consumer<Boolean> cb) {
        final boolean[] on = {on0};
        final FrameLayout box = new FrameLayout(c);
        final int w = dp(c, 44), h = dp(c, 26);
        box.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        box.setBackground(round(on[0] ? Theme.ACCENT : Theme.TOGGLE_OFF, h / 2f, 0, 0));

        final View knob = new View(c);
        final int kd = dp(c, 20);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(kd, kd);
        klp.gravity = Gravity.CENTER_VERTICAL;
        klp.leftMargin = on[0] ? w - kd - dp(c, 3) : dp(c, 3);
        knob.setLayoutParams(klp);
        knob.setBackground(round(0xFFFFFFFF, kd / 2f, 0, 0));
        box.addView(knob);

        box.setOnClickListener(v -> {
            on[0] = !on[0];
            box.setBackground(round(on[0] ? Theme.ACCENT : Theme.TOGGLE_OFF, h / 2f, 0, 0));
            FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) knob.getLayoutParams();
            l.leftMargin = on[0] ? w - kd - dp(c, 3) : dp(c, 3);
            knob.setLayoutParams(l);
            cb.accept(on[0]);
        });
        return box;
    }

    /** 描边小胶囊按钮 */
    public static TextView pill(Context c, String text, int color, int wDp, int hDp) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(0x00000000, dp(c, hDp) / 2f, dp(c, 1), color));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp)));
        return t;
    }

    /** 圆形描边小按钮（+ / −） */
    public static TextView circleBtn(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(Theme.TEXT3);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(0x00000000, dp(c, 13), dp(c, 1), 0x66FFFFFF));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
        return t;
    }
}
