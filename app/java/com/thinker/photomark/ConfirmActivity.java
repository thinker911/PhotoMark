package com.thinker.photomark;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/** 拍完确认页：看照片、重拍、或点 ✓ 进编辑 */
public class ConfirmActivity extends Activity {

    public static final String EXTRA_PATH = "path";

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        Bitmap bmp = null;
        try {
            if (path != null) bmp = Store.decodeSampled(new File(path), 1600);
        } catch (Exception ignored) { }

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (bmp != null) iv.setImageBitmap(bmp);
        root.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(14), dp(14), dp(14));

        TextView retake = pill("重拍");
        retake.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        top.addView(retake);

        android.view.View sp = new android.view.View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));

        ImageView ok = new ImageView(this);
        ok.setImageBitmap(Icons.make(this, Icons.CHECK, 0xFF38C6F4, dp(26)));
        ok.setPadding(dp(10), dp(6), dp(4), dp(6));
        ok.setOnClickListener(v -> { setResult(RESULT_OK); finish(); });
        top.addView(ok);

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        root.addView(top, tlp);

        setContentView(root);
    }

    private TextView pill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(0xFFF2F6F9);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0x66000000);
        g.setCornerRadius(dp(16));
        t.setBackground(g);
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        return t;
    }
}
