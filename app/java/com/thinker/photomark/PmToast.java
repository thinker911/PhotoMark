package com.thinker.photomark;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 深色胶囊提示条：直接浮在当前页面内，不走系统 Toast，点击后即时出现 */
public class PmToast {

    private static View current;

    public static void show(Context c, String msg) {
        show(c, msg, 1400);
    }

    public static void show(Context c, String msg, int len) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> show(c, msg, len));
            return;
        }
        if (!(c instanceof Activity)) {
            system(c, msg, len);
            return;
        }
        Activity a = (Activity) c;
        ViewGroup root = a.findViewById(android.R.id.content);
        if (root == null) { system(c, msg, len); return; }

        float d = a.getResources().getDisplayMetrics().density;
        if (current != null && current.getParent() instanceof ViewGroup) {
            ((ViewGroup) current.getParent()).removeView(current);
        }
        current = null;

        LinearLayout box = new LinearLayout(a);
        box.setPadding((int) (20 * d), (int) (11 * d), (int) (20 * d), (int) (11 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF0161B22);
        g.setCornerRadius(21 * d);
        g.setStroke((int) d, 0x1AFFFFFF);
        box.setBackground(g);
        box.setClickable(false);
        box.setFocusable(false);

        TextView t = new TextView(a);
        t.setText(msg);
        t.setTextSize(13);
        t.setTextColor(0xFFF2F6F9);
        t.setGravity(Gravity.CENTER);
        box.addView(t);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = (int) (110 * d);
        root.addView(box, lp);

        box.setAlpha(0f);
        box.setTranslationY(10 * d);
        box.animate().alpha(1f).translationY(0f).setDuration(110).start();

        current = box;
        final View target = box;
        final int delay = Math.max(800, len);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (target.getParent() == null) return;
            target.animate().alpha(0f).setDuration(150).withEndAction(() -> {
                if (target.getParent() instanceof ViewGroup) {
                    ((ViewGroup) target.getParent()).removeView(target);
                }
            }).start();
        }, delay);
    }

    private static void system(Context c, String msg, int len) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(c);
        box.setPadding((int) (20 * d), (int) (11 * d), (int) (20 * d), (int) (11 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF0161B22);
        g.setCornerRadius(21 * d);
        g.setStroke((int) d, 0x1AFFFFFF);
        box.setBackground(g);
        TextView t = new TextView(c);
        t.setText(msg);
        t.setTextSize(13);
        t.setTextColor(0xFFF2F6F9);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        try {
            Toast toast = new Toast(c);
            toast.setView(box);
            toast.setDuration(len > 2000 ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
            toast.setGravity(Gravity.BOTTOM, 0, (int) (110 * d));
            toast.show();
        } catch (Exception ignored) { }
    }
}
