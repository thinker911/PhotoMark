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

    /** 提示条整体旋转角度：横屏时由相机页设置为 90/270，文字随之为横向可读 */
    public static int rotation = 0;

    /** 居中结果卡片：标题 + 多行正文，文字全部居中，默认停留 3 秒，点击可立即关闭 */
    public static void showCenter(Context c, String title, String body, int ms) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> showCenter(c, title, body, ms));
            return;
        }
        // 相机页会把提示条旋转成竖排；离开相机页后必须复位，否则别的页面也竖着弹
        rotation = (int) rotFor(c);
        if (!(c instanceof Activity)) { system(c, title + "\n" + body, Math.max(ms, 3000)); return; }
        Activity a = (Activity) c;
        ViewGroup root = a.findViewById(android.R.id.content);
        if (root == null) { system(c, title + "\n" + body, Math.max(ms, 3000)); return; }

        float d = a.getResources().getDisplayMetrics().density;
        final int maxW = a.getResources().getDisplayMetrics().widthPixels - (int) (64 * d);
        if (current != null && current.getParent() instanceof ViewGroup) {
            ((ViewGroup) current.getParent()).removeView(current);
        }
        current = null;

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding((int) (26 * d), (int) (20 * d), (int) (26 * d), (int) (22 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.CARD);
        g.setCornerRadius(18 * d);
        g.setStroke((int) d, Theme.STROKE);
        box.setBackground(g);

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(Theme.TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMaxWidth(maxW - (int) (52 * d));
        box.addView(t);

        if (body != null && !body.isEmpty()) {
            TextView b = new TextView(a);
            b.setText(body);
            b.setTextSize(13);
            b.setTextColor(Theme.TEXT3);
            b.setGravity(Gravity.CENTER);
            b.setLineSpacing(6 * d, 1f);
            b.setMaxWidth(maxW - (int) (52 * d));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = (int) (12 * d);
            box.addView(b, blp);
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        box.setRotation(rotFor(c));
        root.addView(box, lp);

        box.setAlpha(0f);
        box.setScaleX(0.96f);
        box.setScaleY(0.96f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(130).start();

        current = box;
        final View target = box;
        target.setOnClickListener(v -> dismiss(target));
        new Handler(Looper.getMainLooper()).postDelayed(() -> dismiss(target),
                Math.max(1200, ms));
    }

    private static void dismiss(final View v) {
        if (v.getParent() == null) return;
        v.animate().alpha(0f).setDuration(140).withEndAction(() -> {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        }).start();
        if (current == v) current = null;
    }

    public static void show(Context c, String msg) {
        show(c, msg, 1400);
    }

    /** 只有相机页（横屏取景）才旋转提示条；其它页面一律水平 */
    private static float rotFor(Context c) {
        return c instanceof CameraActivity ? rotation : 0f;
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
        g.setColor(Theme.TOAST_BG);
        g.setCornerRadius(21 * d);
        g.setStroke((int) d, Theme.STROKE);
        box.setBackground(g);
        box.setClickable(false);
        box.setFocusable(false);

        TextView t = new TextView(a);
        t.setText(msg);
        t.setTextSize(13);
        t.setTextColor(Theme.TEXT);
        t.setGravity(Gravity.CENTER);
        box.addView(t);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = (int) (110 * d);
        box.setRotation(rotFor(c));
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
        g.setColor(Theme.TOAST_BG);
        g.setCornerRadius(21 * d);
        g.setStroke((int) d, Theme.STROKE);
        box.setBackground(g);
        TextView t = new TextView(c);
        t.setText(msg);
        t.setTextSize(13);
        t.setTextColor(Theme.TEXT);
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
