package com.thinker.photomark;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 设置：照片体积档位、自动备份、WebDAV */
public class SettingsActivity extends Activity {

    private SharedPreferences sp;
    private TextView tierVal;
    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int c, float r, int sw, int sc) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c); g.setCornerRadius(r);
        if (sw > 0) g.setStroke(sw, sc);
        return g;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("pm", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0C0F14);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(14), dp(12), dp(8));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(18);
        back.setTextColor(0xFFF2F6F9);
        back.setPadding(dp(8), dp(6), dp(14), dp(6));
        back.setOnClickListener(v -> finish());
        top.addView(back);
        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(0xFFF2F6F9);
        title.setTextSize(16);
        top.addView(title);
        root.addView(top);

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), dp(24));

        box.addView(section("照片体积"));
        tierVal = row(box, "导出质量", tierName(), v -> chooseTier());

        box.addView(section("自动备份"));
        row(box, "备份间隔", sp.getInt("days", 7) + " 天", v -> chooseDays());
        row(box, "保留备份数量", sp.getInt("keep", 30) + " 份", v -> chooseKeep());
        row(box, "仅 WiFi 上传", sp.getBoolean("wifi", true) ? "开" : "关", v -> {
            sp.edit().putBoolean("wifi", !sp.getBoolean("wifi", true)).apply();
            recreate();
        });

        box.addView(section("WebDAV"));
        row(box, "服务器地址", sp.getString("dav_url", "未设置"), v -> editText("dav_url", "WebDAV 地址", "https://"));
        row(box, "账号", sp.getString("dav_user", "未设置"), v -> editText("dav_user", "账号", ""));
        row(box, "密码", sp.getString("dav_pass", "").isEmpty() ? "未设置" : "已设置", v -> editText("dav_pass", "密码", ""));
        row(box, "测试连接", "点击测试", v -> testDav());

        box.addView(section("关于"));
        row(box, "版本", "1.0.0", null);
        row(box, "应用", "PhotoMark · 拍照标注", null);

        sc.addView(box);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    private String tierName() {
        String t = sp.getString("tier", "mid");
        if (t.equals("high")) return "高（长边 4096）";
        if (t.equals("low")) return "低（长边 1600）";
        return "中（长边 2560）";
    }

    private TextView section(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFF8A97A3);
        t.setTextSize(12);
        t.setPadding(dp(4), dp(18), dp(4), dp(8));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView row(LinearLayout parent, String k, String v, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(14), dp(14), dp(14));
        r.setBackground(round(0xFF161B22, dp(14), dp(1), 0x1AFFFFFF));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);

        TextView kt = new TextView(this);
        kt.setText(k);
        kt.setTextColor(0xFFF2F6F9);
        kt.setTextSize(14);
        r.addView(kt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView vt = new TextView(this);
        vt.setText(v);
        vt.setTextColor(0xFF8A97A3);
        vt.setTextSize(13);
        vt.setSingleLine();
        r.addView(vt);

        if (l != null) r.setOnClickListener(l);
        parent.addView(r);
        return vt;
    }

    private void chooseTier() {
        String[] items = {"高 · 长边 4096 / q92", "中 · 长边 2560 / q88", "低 · 长边 1600 / q82"};
        new android.app.AlertDialog.Builder(this).setTitle("导出质量")
                .setItems(items, (d, w) -> {
                    sp.edit().putString("tier", w == 0 ? "high" : w == 1 ? "mid" : "low").apply();
                    tierVal.setText(tierName());
                }).show();
    }

    private void chooseDays() {
        String[] items = {"每天", "3 天", "7 天", "14 天", "30 天"};
        int[] v = {1, 3, 7, 14, 30};
        new android.app.AlertDialog.Builder(this).setTitle("备份间隔")
                .setItems(items, (d, w) -> {
                    sp.edit().putInt("days", v[w]).apply();
                    recreate();
                }).show();
    }

    private void chooseKeep() {
        String[] items = {"10 份", "20 份", "30 份", "50 份"};
        int[] v = {10, 20, 30, 50};
        new android.app.AlertDialog.Builder(this).setTitle("保留备份数量")
                .setItems(items, (d, w) -> {
                    sp.edit().putInt("keep", v[w]).apply();
                    recreate();
                }).show();
    }

    private void editText(String key, String title, String hint) {
        EditText et = new EditText(this);
        et.setText(sp.getString(key, ""));
        et.setHint(hint);
        et.setTextColor(0xFF111111);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new android.app.AlertDialog.Builder(this).setTitle(title).setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    sp.edit().putString(key, et.getText().toString().trim()).apply();
                    recreate();
                })
                .setNegativeButton("取消", null).show();
    }

    private void testDav() {
        final String url = sp.getString("dav_url", "");
        if (url.isEmpty()) { Toast.makeText(this, "请先填写服务器地址", Toast.LENGTH_SHORT).show(); return; }
        Toast.makeText(this, "正在测试…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            long t0 = System.currentTimeMillis();
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                        new java.net.URL(url).openConnection();
                c.setRequestMethod("PROPFIND");
                String auth = sp.getString("dav_user", "") + ":" + sp.getString("dav_pass", "");
                c.setRequestProperty("Authorization", "Basic " +
                        android.util.Base64.encodeToString(auth.getBytes(), android.util.Base64.NO_WRAP));
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                int code = c.getResponseCode();
                long ms = System.currentTimeMillis() - t0;
                msg = (code == 207 || code == 200 || code == 301 || code == 302)
                        ? "连接正常 · " + ms + " ms" : "服务器返回 " + code;
            } catch (Exception e) {
                msg = "连接失败：" + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
        }).start();
    }
}
