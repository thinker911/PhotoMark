package com.thinker.photomark;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 深色胶囊提示条，替代系统 Toast */
public class PmToast {

    public static void show(Context c, String msg) {
        show(c, msg, Toast.LENGTH_SHORT);
    }

    public static void show(Context c, String msg, int len) {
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

        Toast toast = new Toast(c);
        toast.setView(box);
        toast.setDuration(len);
        toast.setGravity(Gravity.BOTTOM, 0, (int) (110 * d));
        toast.show();
    }
}
