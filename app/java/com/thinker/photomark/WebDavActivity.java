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

/** 服务器配置：类型（WebDAV / SMB）、地址、账号、密码、目录、保留数量、开关、测试连接 */
public class WebDavActivity extends Activity {

    private SharedPreferences sp;
    private TextView typeVal, keepVal, status;
    private TextView davAddr, davUser, davPass, davDir;
    private TextView smbHost, smbShare, smbUser, smbPass, smbDir;
    private LinearLayout card1;

    private String oType, oUrl, oUser, oPass, oDir, oHost, oShare, oSUser, oSPass, oSDir;
    private int oKeep;

    private int dp(float v) { return PmUi.dp(this, v); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        sp = getSharedPreferences("pm", MODE_PRIVATE);
        oType = sp.getString("srv_type", Remote.WEBDAV);
        oUrl = sp.getString("dav_url", "");
        oUser = sp.getString("dav_user", "");
        oPass = sp.getString("dav_pass", "");
        oDir = sp.getString("dav_dir", "PhotoMark");
        oHost = sp.getString("smb_host", "");
        oShare = sp.getString("smb_share", "");
        oSUser = sp.getString("smb_user", "");
        oSPass = sp.getString("smb_pass", "");
        oSDir = sp.getString("smb_dir", "");
        oKeep = sp.getInt("keep", 30);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);
        root.setFitsSystemWindows(true);

        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(10), dp(12), dp(12), dp(6));
        ImageView back = new ImageView(this);
        back.setImageBitmap(Icons.make(this, Icons.BACK, Theme.TEXT, dp(22)));
        back.setPadding(dp(6), dp(6), dp(6), dp(6));
        back.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
        top.addView(back, blp);

        TextView title = new TextView(this);
        title.setText("服务器配置");
        title.setTextSize(17);
        title.setTextColor(Theme.TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.CENTER;
        top.addView(title, tlp);

        TextView test = PmUi.pill(this, "测试连接", Theme.ACCENT, 76, 30);
        test.setOnClickListener(v -> testConn());
        FrameLayout.LayoutParams tstp2 = new FrameLayout.LayoutParams(dp(76), dp(30));
        tstp2.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        top.addView(test, tstp2);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(16));

        card1 = PmUi.card(this);
        box.addView(card1);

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

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(16), dp(18));
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(15);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Theme.TEXT3);
        cancel.setBackground(PmUi.round(0x00000000, dp(12), dp(1), Theme.STROKE));
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1));
        cancel.setOnClickListener(v -> {
            sp.edit().putString("srv_type", oType)
                    .putString("dav_url", oUrl).putString("dav_user", oUser)
                    .putString("dav_pass", oPass).putString("dav_dir", oDir)
                    .putString("smb_host", oHost).putString("smb_share", oShare)
                    .putString("smb_user", oSUser).putString("smb_pass", oSPass)
                    .putString("smb_dir", oSDir)
                    .putInt("keep", oKeep).apply();
            finish();
        });
        TextView done = new TextView(this);
        done.setText("完成");
        done.setTextSize(15);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(Theme.BG);
        done.setBackground(PmUi.round(Theme.ACCENT, dp(12), 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 1);
        dlp.leftMargin = dp(10);
        done.setLayoutParams(dlp);
        done.setOnClickListener(v -> {
            // 配置改过就别再挂着上一次的失败提示
            sp.edit().remove("dav_fail_msg").apply();
            finish();
        });
        bar.addView(cancel);
        bar.addView(done);
        root.addView(bar);

        setContentView(root);
        buildServerCard();
        refresh();
    }

    /** 按当前类型重建配置区 */
    private void buildServerCard() {
        card1.removeAllViews();

        LinearLayout typeRow = PmUi.row(this, "服务器类型", "", false);
        typeVal = PmUi.valueOf(typeRow);
        typeVal.setTextColor(Theme.ACCENT);
        Chevron chev = new Chevron(this, 0x66FFFFFF, dp(16));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(16), dp(16));
        clp.leftMargin = dp(6);
        typeRow.addView(chev, clp);
        typeRow.setOnClickListener(v -> pickType());
        card1.addView(typeRow);
        card1.addView(PmUi.divider(this));

        if (!Remote.isSmb(this)) {
            LinearLayout r1 = PmUi.row(this, "服务器地址", "", false);
            davAddr = PmUi.valueOf(r1);
            r1.setOnClickListener(v -> editValue("dav_url", "服务器地址", "https://dav.example.com/photo", davAddr));
            card1.addView(r1);
            card1.addView(PmUi.divider(this));

            LinearLayout r2 = PmUi.row(this, "账号", "", false);
            davUser = PmUi.valueOf(r2);
            r2.setOnClickListener(v -> editValue("dav_user", "账号", "", davUser));
            card1.addView(r2);
            card1.addView(PmUi.divider(this));

            LinearLayout r3 = PmUi.row(this, "密码", "", false);
            davPass = PmUi.valueOf(r3);
            r3.setOnClickListener(v -> editValue("dav_pass", "密码", "", davPass));
            card1.addView(r3);
            card1.addView(PmUi.divider(this));

            LinearLayout r4 = PmUi.row(this, "备份目录", "", false);
            davDir = PmUi.valueOf(r4);
            r4.setOnClickListener(v -> editValue("dav_dir", "留空 = 根目录", "PhotoMark", davDir));
            card1.addView(r4);
            card1.addView(PmUi.divider(this));
        } else {
            LinearLayout r1 = PmUi.row(this, "服务器地址", "", false);
            smbHost = PmUi.valueOf(r1);
            r1.setOnClickListener(v -> editValue("smb_host", "服务器地址", "192.168.1.10 或 nas.local", smbHost));
            card1.addView(r1);
            card1.addView(PmUi.divider(this));

            LinearLayout r2 = PmUi.row(this, "共享文件夹", "", false);
            smbShare = PmUi.valueOf(r2);
            r2.setOnClickListener(v -> editValue("smb_share", "共享文件夹", "服务器上共享的名字，不是路径", smbShare));
            card1.addView(r2);
            card1.addView(note("NAS 上那个共享的名字，例如 photo、homes"));
            card1.addView(PmUi.divider(this));

            LinearLayout r3 = PmUi.row(this, "账号", "", false);
            smbUser = PmUi.valueOf(r3);
            r3.setOnClickListener(v -> editValue("smb_user", "账号", "留空 = 来宾访问", smbUser));
            card1.addView(r3);
            card1.addView(PmUi.divider(this));

            LinearLayout r4 = PmUi.row(this, "密码", "", false);
            smbPass = PmUi.valueOf(r4);
            r4.setOnClickListener(v -> editValue("smb_pass", "密码", "", smbPass));
            card1.addView(r4);
            card1.addView(PmUi.divider(this));

            LinearLayout r5 = PmUi.row(this, "备份目录", "", false);
            smbDir = PmUi.valueOf(r5);
            r5.setOnClickListener(v -> editValue("smb_dir", "留空 = " + SmbStore.DEFAULT_DIR, SmbStore.DEFAULT_DIR, smbDir));
            card1.addView(r5);
            card1.addView(PmUi.divider(this));
        }

        LinearLayout rk = PmUi.row(this, "保留备份数量", "", false);
        keepVal = PmUi.valueOf(rk);
        keepVal.setText(sp.getInt("keep", 30) + " 份");
        keepVal.setTextColor(Theme.TEXT2);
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
        rk.addView(step);
        minus.setOnClickListener(v -> stepKeep(-1));
        plus.setOnClickListener(v -> stepKeep(1));
        card1.addView(rk);
    }

    private void pickType() {
        boolean smb = Remote.isSmb(this);
        PmDialog.of(this)
                .choices(new String[]{"WebDAV", "SMB"}, smb ? 1 : 0, i -> {
                    sp.edit().putString("srv_type", i == 1 ? Remote.SMB : Remote.WEBDAV).apply();
                    buildServerCard();
                    refresh();
                    status.setText("● 已切换为 " + (i == 1 ? "SMB" : "WebDAV") + "，填好信息后点测试连接");
                    status.setTextColor(Theme.TEXT2);
                })
                .footer("取消", null)
                .show();
    }

    private void refresh() {
        boolean smb = Remote.isSmb(this);
        typeVal.setText(smb ? "SMB" : "WebDAV");
        if (!smb) {
            String url = sp.getString("dav_url", "");
            String user = sp.getString("dav_user", "");
            String pass = sp.getString("dav_pass", "");
            String dir = sp.getString("dav_dir", "PhotoMark");
            fill(davAddr, url, "未设置");
            fill(davUser, user, "未设置");
            fill(davPass, pass, "未设置");
            fill(davDir, dir, "根目录");
            if (url.isEmpty()) {
                status.setText("● 未配置服务器地址");
                status.setTextColor(Theme.HINT);
            }
        } else {
            String host = sp.getString("smb_host", "");
            String share = sp.getString("smb_share", "");
            String user = sp.getString("smb_user", "");
            String pass = sp.getString("smb_pass", "");
            String dir = sp.getString("smb_dir", "").trim();
            fill(smbHost, host, "未设置");
            fill(smbShare, share, "未设置");
            fill(smbUser, user, "来宾");
            fill(smbPass, pass, "未设置");
            // 目录留空 = 用默认 PhotoMark（灰字）；手动填过才用主题色
            smbDir.setText(dir.isEmpty() ? SmbStore.DEFAULT_DIR : dir);
            smbDir.setTextColor(dir.isEmpty() ? Theme.TEXT2 : Theme.ACCENT);
            if (host.isEmpty()) {
                status.setText("● 未配置服务器地址");
                status.setTextColor(Theme.HINT);
            }
        }
        keepVal.setText(sp.getInt("keep", 30) + " 份");
    }

    private void stepKeep(int dir) {
        int cur = sp.getInt("keep", 30) + dir * 10;
        cur = Math.max(1, Math.min(999, cur));
        sp.edit().putInt("keep", cur).apply();
        keepVal.setText(cur + " 份");
    }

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

    /** 有值用主题色，占位说明用灰字 */
    private void fill(TextView v, String value, String placeholder) {
        boolean has = value != null && !value.trim().isEmpty();
        v.setText(has ? (v == smbPass || v == davPass ? "••••••••" : value) : placeholder);
        v.setTextColor(has ? Theme.ACCENT : Theme.TEXT2);
    }

    /** 卡片内的一行灰色说明 */
    private TextView note(String t) {
        TextView n = new TextView(this);
        n.setText(t);
        n.setTextSize(12);
        n.setTextColor(Theme.TEXT2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        n.setLayoutParams(lp);
        return n;
    }

    private void editValue(final String key, String title, String hint, final TextView show) {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input(sp.getString(key, ""), hint).ok("确定", () -> {
            String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
            sp.edit().putString(key, v).apply();
            refresh();
            status.setText("● 已修改，点右上角测试连接");
            status.setTextColor(Theme.TEXT2);
        }).cancel("取消", null);
        h[0].show();
    }

    private void testConn() {
        if (!Remote.isSmb(this) && sp.getString("dav_url", "").trim().isEmpty()) {
            PmToast.show(this, "请先填写服务器地址");
            return;
        }
        if (Remote.isSmb(this)) {
            if (sp.getString("smb_host", "").trim().isEmpty()) { PmToast.show(this, "请先填写服务器地址"); return; }
            if (sp.getString("smb_share", "").trim().isEmpty()) { PmToast.show(this, "请先填写共享文件夹"); return; }
        }
        final String base = Remote.dirUrl(this);
        status.setText("● 正在连接…");
        status.setTextColor(Theme.TEXT2);
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            String err = Remote.test(WebDavActivity.this);
            long ms = System.currentTimeMillis() - t0;
            runOnUiThread(() -> {
                if (err == null) {
                    ok("连接正常 · " + ms + " ms（" + Remote.typeName(WebDavActivity.this) + " 目录可写）");
                    return;
                }
                if ("MKCOL_DENIED".equals(err)) {
                    fail("这台服务器不让 App 自动建目录：请先在服务端新建目录，或把备份目录留空\n" + WebDav.lastStep);
                    return;
                }
                if ("ROOT_ONLY".equals(err)) {
                    String step = Remote.isSmb(WebDavActivity.this) ? "" : WebDav.lastStep;
                    fail("上级目录可写，但目标目录写不进去"
                            + (step.isEmpty() ? "" : "\n" + step));
                    return;
                }
                fail(err);
            });
        }).start();
    }

    /** 右尖括号：16dp 网格、线宽 2、圆头 */
    private static class Chevron extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float w;
        Chevron(android.content.Context c, int color, float sizePx) {
            super(c);
            w = sizePx;
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            p.setStrokeWidth(sizePx * 0.125f);
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float h = w * 0.5f;
            float y = getHeight() / 2f;
            float x = (getWidth() - h * 0.55f) / 2f;
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, y - h * 0.5f);
            path.lineTo(x + h * 0.55f, y);
            path.lineTo(x, y + h * 0.5f);
            canvas.drawPath(path, p);
        }
    }

    private void ok(String msg) {
        status.setText("● " + msg);
        status.setTextColor(0xFF7CF59B);
    }

    private void fail(String msg) {
        status.setText("● " + msg);
        status.setTextColor(Theme.DANGER);
    }
}
