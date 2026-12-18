package com.thinker.photomark;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** WebDAV 备份设置：地址、账号、密码、目录、保留数量、开关、测试连接 */
public class WebDavActivity extends Activity {

    private SharedPreferences sp;
    private TextView addrVal, userVal, passVal, dirVal, keepVal, status;
    private String oUrl, oUser, oPass, oDir;
    private int oKeep;

    private static final int[] KEEP = {10, 20, 30, 50};

    private int dp(float v) { return PmUi.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("pm", MODE_PRIVATE);
        oUrl = sp.getString("dav_url", "");
        oUser = sp.getString("dav_user", "");
        oPass = sp.getString("dav_pass", "");
        oDir = sp.getString("dav_dir", "PhotoMark");
        oKeep = sp.getInt("keep", 30);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0C0F14);
        root.setFitsSystemWindows(true);

        // 顶栏
        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(10), dp(12), dp(12), dp(6));
        ImageView back = new ImageView(this);
        back.setImageBitmap(Icons.make(this, Icons.BACK, 0xFFF2F6F9, dp(22)));
        back.setPadding(dp(6), dp(6), dp(6), dp(6));
        back.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
        top.addView(back, blp);

        TextView title = new TextView(this);
        title.setText("WebDAV 备份");
        title.setTextSize(17);
        title.setTextColor(0xFFF2F6F9);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.CENTER;
        top.addView(title, tlp);

        TextView test = PmUi.pill(this, "测试连接", 0xFF38C6F4, 76, 30);
        test.setOnClickListener(v -> testConn());
        FrameLayout.LayoutParams tstp = new FrameLayout.LayoutParams(
                dp(76), dp(30));
        tstp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        top.addView(test, tstp);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(16));

        LinearLayout c1 = PmUi.card(this);
        LinearLayout r1 = PmUi.row(this, "服务器地址", "", false);
        addrVal = PmUi.valueOf(r1);
        r1.setOnClickListener(v -> editValue("dav_url", "服务器地址", "https://dav.example.com/photo", addrVal));
        c1.addView(r1);
        c1.addView(PmUi.divider(this));

        LinearLayout r2 = PmUi.row(this, "账号", "", false);
        userVal = PmUi.valueOf(r2);
        r2.setOnClickListener(v -> editValue("dav_user", "账号", "", userVal));
        c1.addView(r2);
        c1.addView(PmUi.divider(this));

        LinearLayout r3 = PmUi.row(this, "密码", "", false);
        passVal = PmUi.valueOf(r3);
        r3.setOnClickListener(v -> editValue("dav_pass", "密码", "", passVal));
        c1.addView(r3);
        c1.addView(PmUi.divider(this));

        LinearLayout r4 = PmUi.row(this, "备份目录", "", false);
        dirVal = PmUi.valueOf(r4);
        dirVal.setOnClickListener(v -> editValue("dav_dir", "留空 = 根目录", "PhotoMark", dirVal));
        r4.setOnClickListener(v -> editValue("dav_dir", "留空 = 根目录", "PhotoMark", dirVal));
        c1.addView(r4);
        c1.addView(PmUi.divider(this));

        LinearLayout r5 = PmUi.row(this, "保留备份数量", "", false);
        keepVal = PmUi.valueOf(r5);
        keepVal.setText(sp.getInt("keep", 30) + " 份");
        keepVal.setTextColor(0xFF8A97A3);
        keepVal.setPadding(0, 0, dp(10), 0);
        keepVal.setOnClickListener(v -> editKeep());
        TextView minus = PmUi.circleBtn(this, "−");
        TextView plus = PmUi.circleBtn(this, "＋");
        LinearLayout step = new LinearLayout(this);
        step.setGravity(Gravity.CENTER_VERTICAL);
        step.addView(minus);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(26), dp(26));
        plp.leftMargin = dp(8);
        step.addView(plus, plp);
        r5.addView(step);
        minus.setOnClickListener(v -> stepKeep(-1));
        plus.setOnClickListener(v -> stepKeep(1));
        c1.addView(r5);
        box.addView(c1);

        LinearLayout c2 = PmUi.card(this);
        LinearLayout wifiRow = PmUi.row(this, "仅 WiFi 上传", "", false);
        wifiRow.addView(PmUi.toggle(this, sp.getBoolean("wifi", true),
                on -> sp.edit().putBoolean("wifi", on).apply()));
        c2.addView(wifiRow);
        c2.addView(PmUi.divider(this));
        LinearLayout autoRow = PmUi.row(this, "打开 App 时自动检查", "", false);
        autoRow.addView(PmUi.toggle(this, sp.getBoolean("auto", true),
                on -> sp.edit().putBoolean("auto", on).apply()));
        c2.addView(autoRow);
        box.addView(c2);

        status = new TextView(this);
        status.setTextSize(12);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(4), 0, dp(6));
        box.addView(status);

        sc.addView(box);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 底部按钮
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(16), dp(18));
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(15);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(0xFFC6D2DC);
        cancel.setBackground(PmUi.round(0x00000000, dp(12), dp(1), 0x33FFFFFF));
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1));
        cancel.setOnClickListener(v -> {
            sp.edit().putString("dav_url", oUrl).putString("dav_user", oUser)
                    .putString("dav_pass", oPass).putString("dav_dir", oDir)
                    .putInt("keep", oKeep).apply();
            finish();
        });
        TextView done = new TextView(this);
        done.setText("完成");
        done.setTextSize(15);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(0xFF0C0F14);
        done.setBackground(PmUi.round(0xFF38C6F4, dp(12), 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 1);
        dlp.leftMargin = dp(10);
        done.setLayoutParams(dlp);
        done.setOnClickListener(v -> finish());
        bar.addView(cancel);
        bar.addView(done);
        root.addView(bar);

        setContentView(root);
        refresh();
    }

    private void refresh() {
        String url = sp.getString("dav_url", "");
        String user = sp.getString("dav_user", "");
        String pass = sp.getString("dav_pass", "");
        String dir = sp.getString("dav_dir", "PhotoMark");
        addrVal.setText(url.isEmpty() ? "未设置" : url);
        userVal.setText(user.isEmpty() ? "未设置" : user);
        passVal.setText(pass.isEmpty() ? "未设置" : "••••••••");
        dirVal.setText(dir.isEmpty() ? "根目录" : dir);
        keepVal.setText(sp.getInt("keep", 30) + " 份");
        if (url.isEmpty()) {
            status.setText("● 未配置服务器地址");
            status.setTextColor(0xFF5C6B78);
        }
    }

    /** ± 每次 10 份，范围 1–999 */
    private void stepKeep(int dir) {
        int cur = sp.getInt("keep", 30) + dir * 10;
        cur = Math.max(1, Math.min(999, cur));
        sp.edit().putInt("keep", cur).apply();
        keepVal.setText(cur + " 份");
    }

    /** 手动输入保留份数 */
    private void editKeep() {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input(String.valueOf(sp.getInt("keep", 30)), "1–999")
                .ok("确定", () -> {
                    String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
                    if (v.isEmpty()) return;
                    int n;
                    try { n = Integer.parseInt(v); }
                    catch (Exception e) { PmToast.show(this, "请输入数字"); return; }
                    n = Math.max(1, Math.min(999, n));
                    sp.edit().putInt("keep", n).apply();
                    keepVal.setText(n + " 份");
                })
                .cancel("取消", null);
        h[0].show();
    }

    private void editValue(final String key, String title, String hint, final TextView show) {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input(sp.getString(key, ""), hint).ok("确定", () -> {
            String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
            sp.edit().putString(key, v).apply();
            refresh();
            status.setText("● 已修改，点右上角测试连接");
            status.setTextColor(0xFF8A97A3);
        }).cancel("取消", null);
        h[0].show();
    }

    private void testConn() {
        String root = sp.getString("dav_url", "").trim();
        if (root.isEmpty()) { PmToast.show(this, "请先填写服务器地址"); return; }
        while (root.endsWith("/")) root = root.substring(0, root.length() - 1);
        final String rootUrl = root;
        final String base = AutoBackup.base(sp);
        final String user = sp.getString("dav_user", "");
        final String pass = sp.getString("dav_pass", "");
        status.setText("● 正在连接…");
        status.setTextColor(0xFF8A97A3);
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            int c1 = WebDav.probe(rootUrl, user, pass);
            long ms = System.currentTimeMillis() - t0;
            int c2 = (c1 >= 200 && c1 < 300) ? WebDav.probe(base, user, pass) : 0;
            runOnUiThread(() -> {
                if (c1 == -1) {
                    fail("网络不通：地址写错、或当前网络访问不了这台服务器");
                } else if (c1 == 401 || c1 == 403) {
                    fail("认证失败：账号或密码不对。123 云盘要用网页端「WebDAV」生成的独立密码");
                } else if (c1 == 404) {
                    fail("路径不存在：检查地址，123 云盘应为 https://webdav.123pan.cn/webdav");
                } else if (c1 < 200 || c1 >= 300) {
                    fail("服务器返回 " + c1 + "，检查地址是否正确");
                } else if (!base.equals(rootUrl)) {
                    if (c2 == 404) {
                        ok("连接正常 · " + ms + " ms（目录 " + dirName() + " 还不存在，首次上传时自动创建）");
                    } else if (c2 >= 200 && c2 < 300) {
                        ok("连接正常 · " + ms + " ms（目录已存在）");
                    } else if (c2 == 401 || c2 == 403) {
                        fail("认证失败：目录没有访问权限");
                    } else {
                        fail("目录不可用：服务器返回 " + c2);
                    }
                } else {
                    ok("连接正常 · " + ms + " ms");
                }
            });
        }).start();
    }

    private String dirName() {
        String d = sp.getString("dav_dir", "PhotoMark").trim();
        return d.isEmpty() ? "根目录" : d;
    }

    private void ok(String msg) {
        status.setText("● " + msg);
        status.setTextColor(0xFF7CF59B);
    }

    private void fail(String msg) {
        status.setText("● " + msg);
        status.setTextColor(0xFFFF5D5D);
    }
}
