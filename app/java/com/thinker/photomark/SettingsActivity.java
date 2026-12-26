package com.thinker.photomark;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 设置：照片保存档位、自动备份、最近备份 */
public class SettingsActivity extends Activity {

    private SharedPreferences sp;
    private TextView hint, tierHigh, tierMid, tierLow, davStatus;
    private LinearLayout backupBox;
    private ScrollView backupListScroll;
    private TextView countTv;
    private LinearLayout progBox;
    private TextView progLabel, progPct, lastTv;
    private View progFill, progRest;
    private boolean listExpanded = false;
    private TextView upStatus;
    private String listBase = null;
    private long lastDavLoad = 0;
    private String lastCfg = "";
    private boolean firstResume = true;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final List<WebDav.Item> allBackups = new java.util.ArrayList<>();

    private int dp(float v) { return PmUi.dp(this, v); }

    /** 递归统计目录占用 */
    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        File[] list = f.listFiles();
        if (list == null) return 0;
        long n = 0;
        for (File c : list) n += dirSize(c);
        return n;
    }

    /** 不到 1G 用 M（保留一位），超过就换 G（保留两位） */
    private static String humanSize(long bytes) {
        double mb = bytes / 1024.0 / 1024.0;
        if (mb < 1024) {
            return (mb < 10 ? String.format(Locale.US, "%.1f", mb)
                    : String.format(Locale.US, "%.0f", mb)) + " M";
        }
        return String.format(Locale.US, "%.2f", mb / 1024.0) + " G";
    }


    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        sp = getSharedPreferences("pm", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);
        root.setFitsSystemWindows(true);

        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(10), dp(12), dp(10), dp(6));
        ImageView back = new ImageView(this);
        back.setImageBitmap(Icons.make(this, Icons.BACK, Theme.TEXT, dp(22)));
        back.setPadding(dp(6), dp(6), dp(6), dp(6));
        back.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
        top.addView(back, blp);
        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextSize(17);
        title.setTextColor(Theme.TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.CENTER;
        top.addView(title, tlp);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(24));

        // ── 拍摄
        // ── 主题（置顶）：跟随系统 / 深色 / 浅色
        LinearLayout ct = PmUi.card(this);
        LinearLayout themeRow = PmUi.row(this, "主题颜色", Theme.modeName(this), true);
        final TextView themeVal = PmUi.valueOf(themeRow);
        themeRow.setOnClickListener(v -> PmDialog.of(this)
                .choices(new String[]{"跟随系统", "深色主题", "浅色主题"}, Theme.mode(this), i -> {
                    Theme.setMode(this, i);
                    recreate();               // 换主题后整页重建
                }).show());
        ct.addView(themeRow);
        box.addView(ct);

        // ── 首页列数（跟主题同款一行：左边标题，右边 2/3/4/5 胶囊）
        LinearLayout cg = PmUi.card(this);
        LinearLayout colsRow = PmUi.row(this, "首页列数", "", false);
        LinearLayout colSeg = new LinearLayout(this);
        colSeg.setOrientation(LinearLayout.HORIZONTAL);
        colSeg.setGravity(Gravity.CENTER_VERTICAL);
        final TextView[] colCells = new TextView[4];
        int curCols = sp.getInt("grid_cols", 4);
        if (curCols < 2 || curCols > 5) curCols = 4;
        for (int i = 0; i < 4; i++) {
            final int n = i + 2;
            TextView t2 = new TextView(this);
            t2.setText(String.valueOf(n));
            t2.setGravity(Gravity.CENTER);
            t2.setTextSize(13);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(28));
            if (i > 0) lp.leftMargin = dp(6);
            t2.setLayoutParams(lp);
            t2.setOnClickListener(v -> {
                sp.edit().putInt("grid_cols", n).apply();
                applyColsUi(colCells, n);
            });
            colCells[i] = t2;
            colSeg.addView(t2);
        }
        colsRow.addView(colSeg);
        cg.addView(colsRow);
        box.addView(cg);
        applyColsUi(colCells, curCols);

        // ── 调用系统相机（只保留开关行，不要标题）
        LinearLayout c0 = PmUi.card(this);
        LinearLayout camRow = PmUi.row(this, "调用系统相机", "", false);
        camRow.addView(PmUi.toggle(this, sp.getBoolean("sys_cam", false),
                on -> sp.edit().putBoolean("sys_cam", on).apply()));
        c0.addView(camRow);

        TextView camHint = new TextView(this);
        camHint.setText("开：用系统相机拍，画质最好；关：用 App 内置相机（系统相机打不开时备用）");
        camHint.setTextSize(12);
        camHint.setTextColor(Theme.HINT);
        camHint.setPadding(dp(2), dp(10), 0, dp(2));
        c0.addView(camHint);
        box.addView(c0);

        // ── 保存（是否另存到手机相册）
        LinearLayout cs = PmUi.card(this);
        LinearLayout galRow = PmUi.row(this, "保存到手机相册", "", false);
        galRow.addView(PmUi.toggle(this, sp.getBoolean("save_gallery", true),
                on -> sp.edit().putBoolean("save_gallery", on).apply()));
        cs.addView(galRow);

        TextView galHint = new TextView(this);
        galHint.setText("开：另存一份到 Pictures/PhotoMark；关：只留在 App 里");
        galHint.setTextSize(12);
        galHint.setTextColor(Theme.HINT);
        galHint.setPadding(dp(2), dp(10), 0, dp(2));
        cs.addView(galHint);
        box.addView(cs);

        // ── 照片保存
        LinearLayout c1 = PmUi.card(this);
        c1.addView(PmUi.title(this, "照片保存"));
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        segLp.topMargin = dp(14);
        seg.setLayoutParams(segLp);
        tierHigh = segCell("高", 0);
        tierMid = segCell("中", 1);
        tierLow = segCell("低", 2);
        seg.addView(tierHigh);
        seg.addView(tierMid);
        seg.addView(tierLow);
        c1.addView(seg);

        hint = new TextView(this);
        hint.setTextSize(12);
        hint.setTextColor(Theme.HINT);
        hint.setPadding(dp(2), dp(10), 0, dp(2));
        c1.addView(hint);
        box.addView(c1);

        // ── 自动备份
        LinearLayout c2 = PmUi.card(this);
        c2.addView(PmUi.title(this, "自动备份"));

        LinearLayout davRow = PmUi.row(this, "服务器", "", true);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(14);
        davRow.setLayoutParams(drLp);
        davStatus = PmUi.valueOf(davRow);
        davRow.setOnClickListener(v -> startActivity(new Intent(this, WebDavActivity.class)));
        c2.addView(davRow);

        c2.addView(PmUi.divider(this));

        LinearLayout autoRow = PmUi.row(this, "自动备份", "", false);
        autoRow.addView(PmUi.toggle(this, sp.getBoolean("auto", true),
                on -> sp.edit().putBoolean("auto", on).apply()));
        c2.addView(autoRow);

        c2.addView(PmUi.divider(this));

        LinearLayout daysRow = PmUi.row(this, "备份间隔", "", true);
        final TextView daysVal = PmUi.valueOf(daysRow);
        daysVal.setText("每 " + sp.getInt("days", 7) + " 天");
        daysRow.setOnClickListener(v -> chooseDays(daysVal));
        c2.addView(daysRow);

        LinearLayout nowBtn = new LinearLayout(this);
        nowBtn.setGravity(Gravity.CENTER);
        nowBtn.setBackground(PmUi.round(Theme.ACCENT_FILL, dp(12), dp(1), Theme.ACCENT));
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        nbLp.topMargin = dp(16);
        nowBtn.setLayoutParams(nbLp);
        ImageView ic = new ImageView(this);
        ic.setImageBitmap(Icons.make(this, Icons.REFRESH, Theme.ACCENT, dp(18)));
        nowBtn.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView nt = new TextView(this);
        nt.setText("立即备份");
        nt.setTextSize(14);
        nt.setTextColor(Theme.ACCENT);
        nt.setPadding(dp(8), 0, 0, 0);
        nowBtn.addView(nt);
        nowBtn.setOnClickListener(v -> backupNow());
        c2.addView(nowBtn);
        box.addView(c2);

        // ── 最近备份
        LinearLayout c3 = PmUi.card(this);
        // 标题与小字按基线对齐：小字底部贴着「最近备份」的底部
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setBaselineAligned(true);
        TextView titleTv = PmUi.title(this, "最近备份");
        titleTv.setIncludeFontPadding(false);
        titleRow.addView(titleTv);
        TextView tip = new TextView(this);
        tip.setText("点击恢复图标即可恢复备份");
        tip.setTextSize(11);
        tip.setTextColor(Theme.TEXT2);
        tip.setIncludeFontPadding(false);
        tip.setPadding(dp(8), 0, 0, 0);
        titleRow.addView(tip);
        titleRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        countTv = new TextView(this);
        countTv.setTextSize(11);
        countTv.setTextColor(Theme.ACCENT);
        countTv.setIncludeFontPadding(false);
        countTv.setGravity(Gravity.END);                  // 靠右，位数变多往左长
        countTv.setPadding(0, 0, dp(2), 0);               // 右边缘对齐下方垃圾桶图标的右边
        titleRow.addView(countTv);
        c3.addView(titleRow);
        // ── 最近一次备份成功的时间
        lastTv = new TextView(this);
        lastTv.setTextSize(12);
        lastTv.setTextColor(Theme.TEXT2);
        lastTv.setIncludeFontPadding(false);
        lastTv.setPadding(0, dp(8), 0, 0);
        c3.addView(lastTv);

        // ── 备份进度：打包中 → 上传中，只在这一行显示，不弹提示条
        progBox = new LinearLayout(this);
        progBox.setOrientation(LinearLayout.VERTICAL);
        progBox.setPadding(0, dp(10), 0, 0);
        LinearLayout progHead = new LinearLayout(this);
        progHead.setGravity(Gravity.CENTER_VERTICAL);
        progLabel = new TextView(this);
        progLabel.setTextSize(12);
        progLabel.setTextColor(Theme.TEXT2);
        progLabel.setIncludeFontPadding(false);
        progHead.addView(progLabel);
        progHead.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        progPct = new TextView(this);
        progPct.setTextSize(12);
        progPct.setTextColor(Theme.ACCENT);
        progPct.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        progPct.setIncludeFontPadding(false);
        progHead.addView(progPct);
        progBox.addView(progHead);

        LinearLayout progBar = new LinearLayout(this);
        progBar.setBackground(PmUi.round(Theme.STROKE_SOFT, dp(1), 0, 0));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        pblp.topMargin = dp(6);
        progBar.setLayoutParams(pblp);
        progFill = new View(this);
        progFill.setBackground(PmUi.round(Theme.ACCENT, dp(1), 0, 0));
        progRest = new View(this);
        progBar.addView(progFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.01f));
        progBar.addView(progRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100f));
        progBox.addView(progBar);
        progBox.setVisibility(View.GONE);
        c3.addView(progBox);

        upStatus = new TextView(this);
        upStatus.setTextSize(12);
        upStatus.setPadding(0, dp(4), 0, 0);
        upStatus.setVisibility(View.GONE);
        c3.addView(upStatus);
        backupBox = new LinearLayout(this);
        backupBox.setOrientation(LinearLayout.VERTICAL);
        backupBox.setPadding(0, dp(6), 0, 0);
        backupListScroll = new ScrollView(this);
        backupListScroll.setVerticalScrollBarEnabled(false);
        // 整页本身是 ScrollView，内层要能自己滚：按下时若内层还有余量，先拦住外层
        backupListScroll.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                boolean scrollable = v.canScrollVertically(-1) || v.canScrollVertically(1);
                android.view.ViewParent par = v.getParent();
                if (par != null) par.requestDisallowInterceptTouchEvent(scrollable);
            }
            return false;
        });
        backupListScroll.addView(backupBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        c3.addView(backupListScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(c3);

        // ── 存储占用（一行：左边名称，右边容量，主题色）
        LinearLayout c4 = PmUi.card(this);
        LinearLayout usedRow = PmUi.row(this, "存储占用", "计算中…", false);
        usedRow.setPadding(0, dp(2), 0, 0);
        final TextView usedVal = PmUi.valueOf(usedRow);
        usedVal.setTextSize(18);
        usedVal.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        usedVal.setTextColor(Theme.ACCENT);
        TextView usedLabel = (TextView) usedRow.getChildAt(0);
        usedLabel.setTextSize(15);
        usedLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        c4.addView(usedRow);
        TextView usedSub = new TextView(this);
        usedSub.setText("正在统计本机占用…");
        usedSub.setTextSize(12.5f);
        usedSub.setTextColor(Theme.HINT);
        usedSub.setPadding(0, dp(6), 0, dp(2));
        c4.addView(usedSub);
        box.addView(c4);
        new Thread(() -> {
            final long bytes = dirSize(getFilesDir());
            final int n = Store.photos().size();
            runOnUiThread(() -> {
                usedVal.setText(humanSize(bytes));
                usedSub.setText(n + " 张照片 · 含原图、标注与导出成品，不含相册副本");
            });
        }).start();

        LinearLayout about = new LinearLayout(this);
        about.setGravity(Gravity.CENTER);
        TextView ver = new TextView(this);
        String vname = "1.0.0";
        try {
            vname = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        ver.setText("PhotoMark · " + vname);
        ver.setTextSize(11);
        ver.setTextColor(Theme.HINT2);
        about.addView(ver);
        box.addView(about);

        sc.addView(box);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        applyTierUi();
        applyDavStatus();
        loadBackups();
    }

    /** 列数胶囊：选中的用主题色实心，未选描边灰底 */
    private void applyColsUi(TextView[] cells, int cur) {
        for (int i = 0; i < cells.length; i++) {
            boolean on = (i + 2) == cur;
            cells[i].setBackground(on ? PmUi.round(Theme.ACCENT, dp(14), 0, 0)
                    : PmUi.round(Theme.CARD2, dp(14), 0, 0));
            cells[i].setTextColor(on ? Theme.BG : Theme.TEXT2);
            cells[i].setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
        }
    }

    private TextView segCell(String label, final int idx) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.rightMargin = idx < 2 ? dp(8) : 0;
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> {
            sp.edit().putString("tier", idx == 0 ? "high" : idx == 1 ? "mid" : "low").apply();
            applyTierUi();
        });
        return t;
    }

    private int tierIndex() {
        String t = sp.getString("tier", "mid");
        return t.equals("high") ? 0 : t.equals("low") ? 2 : 1;
    }

    private void applyTierUi() {
        int idx = tierIndex();
        TextView[] all = {tierHigh, tierMid, tierLow};
        for (int i = 0; i < all.length; i++) {
            boolean on = i == idx;
            all[i].setBackground(on ? PmUi.round(Theme.ACCENT, dp(20), 0, 0)
                    : PmUi.round(Theme.CARD2, dp(20), 0, 0));
            all[i].setTextColor(on ? Theme.BG : Theme.TEXT2);
        }
        hint.setText(idx == 0 ? "长边 4096 · 约 3 MB / 张"
                : idx == 1 ? "长边 2560 · 约 1 MB / 张" : "长边 1600 · 约 400 KB / 张");
    }

    private void applyDavStatus() {
        boolean ok = Remote.isSmb(this)
                ? !sp.getString("smb_host", "").trim().isEmpty()
                : !sp.getString("dav_url", "").trim().isEmpty();
        davStatus.setText(ok ? Remote.typeName(this) : "未配置");
        davStatus.setTextColor(ok ? Theme.ACCENT : Theme.TEXT2);
    }

    private void chooseDays(final TextView show) {
        String[] items = {"每天", "每 3 天", "每 7 天", "每 14 天", "每 30 天"};
        int[] v = {1, 3, 7, 14, 30};
        int cur = 2;
        for (int i = 0; i < v.length; i++) if (v[i] == sp.getInt("days", 7)) cur = i;
        PmDialog.of(this).choices(items, cur, w -> {
            sp.edit().putInt("days", v[w]).apply();
            show.setText("每 " + v[w] + " 天");
        }).show();
    }

    private void backupNow() {
        AutoBackup.run(this, (ok, msg) -> {
            refreshUpStatus();
            if (ok) loadBackups();
        });
        ui.removeCallbacks(statusTick);
        ui.postDelayed(statusTick, 300);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyDavStatus();
        refreshUpStatus();
        String cfg = Remote.typeName(this) + "|" + Remote.dirUrl(this);
        if (!cfg.equals(lastCfg)) {
            lastCfg = cfg;
            loadBackups();
        }
        if (sp.getBoolean("dav_uploading", false)) {
            ui.removeCallbacks(statusTick);
            ui.postDelayed(statusTick, 500);
        }
        if (firstResume) { firstResume = false; return; }
        // 1 分钟内刚读过就不重复打服务器
        if (System.currentTimeMillis() - lastDavLoad > 60000) loadBackups();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(statusTick);
    }

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            refreshUpStatus();
            if (!isFinishing() && (AutoBackup.running || sp.getBoolean("dav_uploading", false))) {
                ui.postDelayed(this, 250);
            }
        }
    };

    /** 上次备份成功的时间 */
    private void refreshLastTime() {
        if (lastTv == null) return;
        long t = sp.getLong(AutoBackup.lastKey(this), sp.getLong("dav_last", 0));
        if (t <= 0) {
            lastTv.setText("还没有成功备份过");
            lastTv.setTextColor(Theme.TEXT2);
        } else {
            lastTv.setText("上次成功备份　" + new java.text.SimpleDateFormat(
                    "yyyy/MM/dd HH:mm", Locale.CHINA).format(new java.util.Date(t)));
            lastTv.setTextColor(Theme.WARN);
        }
    }

    /** 备份进度行：打包中/上传中 + 百分比，跑完就收起来 */
    private void refreshProgress() {
        if (progBox == null) return;
        boolean run = AutoBackup.running;
        progBox.setVisibility(run ? View.VISIBLE : View.GONE);
        if (!run) return;
        progLabel.setText(AutoBackup.stage);
        progPct.setText(AutoBackup.pct + "%");
        int p = Math.max(1, Math.min(100, AutoBackup.pct));
        LinearLayout.LayoutParams a = (LinearLayout.LayoutParams) progFill.getLayoutParams();
        a.weight = p;
        progFill.setLayoutParams(a);
        LinearLayout.LayoutParams b = (LinearLayout.LayoutParams) progRest.getLayoutParams();
        b.weight = Math.max(1, 100 - p);
        progRest.setLayoutParams(b);
    }

    /** 标题下方那行：上传中 / 备份失败 / 不显示 */
    private void refreshUpStatus() {
        if (upStatus == null) return;
        refreshLastTime();
        refreshProgress();
        boolean up = sp.getBoolean("dav_uploading", false);
        String fail = Remote.dirUrl(this).isEmpty() ? "" : sp.getString("dav_fail_msg", "");
        if (up) {
            upStatus.setVisibility(AutoBackup.running ? View.GONE : View.VISIBLE);
            upStatus.setText("最新备份正在上传中……");
            upStatus.setTextColor(Theme.ACCENT);
        } else if (fail != null && !fail.isEmpty()) {
            String f = fail.length() > 60 ? fail.substring(0, 60) + "…" : fail;
            upStatus.setVisibility(View.VISIBLE);
            upStatus.setText("备份失败：" + f);
            upStatus.setTextColor(Theme.DANGER);
        } else {
            upStatus.setVisibility(View.GONE);
        }
    }

    private void loadBackups() {
        listExpanded = false;
        lastDavLoad = System.currentTimeMillis();
        lastCfg = Remote.typeName(this) + "|" + Remote.dirUrl(this);
        backupBox.removeAllViews();
        TextView loading = new TextView(this);
        loading.setText("读取中…");
        loading.setTextColor(Theme.HINT);
        loading.setTextSize(12);
        loading.setPadding(0, dp(6), 0, dp(4));
        backupBox.addView(loading);

        final String base = Remote.dirUrl(this);
        AutoBackup.list(this, items -> {
            if (items == null) {
                backupBox.removeAllViews();
                String e = Remote.lastError(this);
                addHint("读取失败：" + (e == null || e.isEmpty() ? "未连接或地址为空" : e));
                return;
            }
            if (!items.isEmpty()) { renderList(items, base, null); return; }
            // 备份目录空：旧版本可能把文件传到了上级目录
            String parent = Remote.parentUrl(this, base);
            if (parent == null || parent.equals(base)) {
                backupBox.removeAllViews();
                addHint("服务器上还没有备份文件（目录：" + shortUrl(base) + "）");
                return;
            }
            AutoBackup.listUrl(this, parent, items2 -> {
                backupBox.removeAllViews();
                if (items2 == null || items2.isEmpty()) {
                    addHint("服务器上还没有备份文件（" + shortUrl(base) + "，上级 " + shortUrl(parent) + " 也是空的）");
                    return;
                }
                renderList(items2, parent, "备份目录里还没有文件，以下是上级目录里的 " + items2.size() + " 份");
            });
        });
    }

    /** 默认 5 条；点底部「展开全部」后放到 8 条，超过 8 条就在卡片内滚动 */
    private void renderList(List<WebDav.Item> items, String base, String note) {
        listBase = base;
        allBackups.clear();
        allBackups.addAll(items);
        backupBox.removeAllViews();
        if (note != null) addHint(note);
        if (countTv != null) countTv.setText("共 " + items.size() + " 份");

        // 展开后要全量塞进滚动区，靠可视高度限制在 8 行
        final int n = listExpanded ? items.size() : Math.min(5, items.size());
        for (int i = 0; i < n; i++) {
            backupBox.addView(backupRow(items.get(i)));
            if (i < n - 1) backupBox.addView(thinDivider());
        }

        // 展开后按前 8 行的真实高度收紧，露满第 8 行
        backupListScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (listExpanded && items.size() > 8) {
            backupBox.post(() -> {
                int h = 0, rows = 0;
                for (int i = 0; i < backupBox.getChildCount() && rows < 8; i++) {
                    View ch = backupBox.getChildAt(i);
                    h += ch.getMeasuredHeight() + ((LinearLayout.LayoutParams)
                            ch.getLayoutParams()).topMargin
                            + ((LinearLayout.LayoutParams) ch.getLayoutParams()).bottomMargin;
                    if (ch instanceof android.widget.LinearLayout) rows++;
                }
                if (h > 0) {
                    backupListScroll.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, h));
                }
            });
        }

        if (!listExpanded && items.size() > 5) {
            TextView more = new TextView(this);
            more.setText("展开全部");
            more.setTextColor(Theme.ACCENT);
            more.setTextSize(12);
            more.setGravity(Gravity.CENTER);
            more.setPadding(0, dp(10), 0, dp(4));
            more.setOnClickListener(v -> {
                listExpanded = true;
                renderList(new java.util.ArrayList<>(allBackups), listBase, null);
            });
            backupBox.addView(more);
        }
    }

    /** 备份文件大小：不到 1G 用 MB，超过就换 G */
    private static String sizeText(long bytes) {
        double mb = bytes / 1048576.0;
        if (mb >= 1024) return String.format(Locale.US, "%.2f G", mb / 1024.0);
        if (mb >= 100) return String.format(Locale.US, "%.0f MB", mb);
        if (mb >= 10) return String.format(Locale.US, "%.1f MB", mb);
        if (mb >= 1) return String.format(Locale.US, "%.1f MB", mb);
        return Math.max(1, bytes / 1024) + " KB";
    }

    private View backupRow(final WebDav.Item it) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(9), 0, dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        r.setLayoutParams(lp);

        // 文件名 + 大小连在一起靠左
        TextView n = new TextView(this);
        n.setText(prettyName(it.name));
        n.setTextColor(Theme.TEXT);
        n.setTextSize(13);
        n.setSingleLine();
        n.setIncludeFontPadding(false);
        r.addView(n, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (it.size > 0) {
            TextView sz = new TextView(this);
            sz.setText(sizeText(it.size));
            sz.setTextColor(Theme.TEXT2);
            sz.setTextSize(12);
            sz.setSingleLine();
            sz.setPadding(dp(6), 0, 0, 0);
            r.addView(sz, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // 弹性空隙，把两个图标推到右边
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        // 中文没有西文的下伸部，按字形中心校正：图标上移半个 descent，视觉才和文字居中
        android.graphics.Paint.FontMetrics fm = n.getPaint().getFontMetrics();
        final float lift = fm.descent * 0.5f - dp(2);

        ImageView rs = new ImageView(this);
        rs.setImageBitmap(Icons.make(this, Icons.RESTORE, Theme.WARN, dp(20)));
        rs.setPadding(dp(8), 0, dp(4), 0);
        rs.setTranslationY(-lift);
        rs.setOnClickListener(v -> restoreItem(it));
        r.addView(rs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView tr = new ImageView(this);
        tr.setImageBitmap(Icons.make(this, Icons.TRASH, Theme.DANGER, dp(20)));
        tr.setPadding(dp(4), 0, 0, 0);
        tr.setTranslationY(-lift);
        tr.setOnClickListener(v -> deleteItem(it));
        r.addView(tr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    /** 弹窗里显示的一行「文件名 · 大小」 */
    private String lineOf(WebDav.Item it) {
        return prettyName(it.name) + "  ·  " + (it.size > 0 ? sizeText(it.size) : "大小未知");
    }

    /** 备份文件名在列表里显示成 PhotoMark_2026/12/20-14:05（服务器上的真实文件名不变） */
    private String prettyName(String raw) {
        String base = raw.endsWith(".pmbak") ? raw.substring(0, raw.length() - 6) : raw;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^PhotoMark-(\\d{4})(\\d{2})(\\d{2})-(\\d{2})(\\d{2})$").matcher(base);
        if (m.matches()) {
            return "PhotoMark_" + m.group(1) + "/" + m.group(2) + "/" + m.group(3)
                    + "-" + m.group(4) + ":" + m.group(5);
        }
        java.util.regex.Matcher m2 = java.util.regex.Pattern
                .compile("^PhotoMark_(\\d{4})-(\\d{2})-(\\d{2})[_-](\\d{2})-(\\d{2})$").matcher(base);
        if (m2.matches()) {
            return "PhotoMark_" + m2.group(1) + "/" + m2.group(2) + "/" + m2.group(3)
                    + "-" + m2.group(4) + ":" + m2.group(5);
        }
        return base;
    }

    /** WebDAV 返回的日期字符串压成 MM-dd HH:mm */
    private String shortDate(String raw) {
        try {
            String s2 = raw.trim();
            String[] pats = {"EEE, dd MMM yyyy HH:mm:ss zzz", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd HH:mm:ss"};
            for (String pat : pats) {
                try {
                    SimpleDateFormat in = new SimpleDateFormat(pat, Locale.US);
                    in.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                    Date d = in.parse(s2);
                    if (d != null) {
                        java.util.Calendar now = java.util.Calendar.getInstance();
                        java.util.Calendar then = java.util.Calendar.getInstance();
                        then.setTime(d);
                        boolean sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR);
                        SimpleDateFormat out = new SimpleDateFormat(sameYear ? "MM-dd HH:mm" : "yyyy-MM-dd HH:mm", Locale.US);
                        out.setTimeZone(java.util.TimeZone.getDefault());
                        return out.format(d);
                    }
                } catch (Exception ignored) { }
            }
            String t = s2.replace("T", " ").replace("Z", "");
            return t.length() >= 16 ? t.substring(5, 16) : t;
        } catch (Exception e) { return ""; }
    }

    private String shortUrl(String u) {
        if (u == null) return "";
        return u.replaceFirst("(?i)^https?://", "").replaceAll("/+$", "");
    }

    private void addHint(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Theme.HINT);
        t.setTextSize(12);
        t.setPadding(0, dp(6), 0, dp(4));
        backupBox.addView(t);
    }

    /** 把服务器上的备份下载到手机 Download/PhotoMark */
    /** 列表里用的细分隔线：上下 8dp，比全局 divider 紧 */
    private View thinDivider() {
        View v = new View(this);
        v.setBackgroundColor(Theme.STROKE_SOFT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.7f)));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    /** 点恢复图标：先弹覆盖确认，红按钮，确认后才下载+恢复 */
    private void restoreItem(final WebDav.Item it) {
        String line = lineOf(it);
        PmDialog.alert(this, "恢复备份",
                "将用这一份备份覆盖当前全部数据：\n照片、标注工程、分组\n覆盖后不能撤销，确定继续？\n"
                        + line + "\n下载后自动恢复，期间请别退出")
                .accent(line)
                .centerText()
                .danger()
                .ok("覆盖恢复", () -> startRestore(it))
                .cancel("取消", null)
                .show();
    }

    /** 点垃圾桶：确认后删掉服务器上的这一份备份 */
    private void deleteItem(final WebDav.Item it) {
        String line = lineOf(it);
        PmDialog.alert(this, "删除备份",
                "确定删除这一份备份？\n只删服务器上的这一份，本机照片与工程不受影响。\n"
                        + line + "\n删除后无法找回")
                .accent(line)
                .centerText()
                .danger()
                .ok("删除", () -> startDelete(it))
                .cancel("取消", null)
                .show();
    }

    private void startDelete(final WebDav.Item it) {
        final String url = listBase != null ? listBase : Remote.dirUrl(this);
        new Thread(() -> {
            String err = Remote.delete(this, url, it.name);
            runOnUiThread(() -> {
                if (err == null) {
                    PmToast.show(this, "已删除", Toast.LENGTH_SHORT);
                    loadBackups();
                } else {
                    PmToast.show(this, "删除失败：" + err, Toast.LENGTH_LONG);
                }
            });
        }).start();
    }

    private void startRestore(final WebDav.Item it) {
        PmToast.show(this, "开始下载…", Toast.LENGTH_SHORT);
        final String url = listBase != null ? listBase : Remote.dirUrl(this);
        final File tmp = new File(getCacheDir(), "restore.pmbak");
        new Thread(() -> {
            String err = Remote.get(this, url, it.name, tmp);
            String body;
            boolean ok = false;
            int[] res = null;
            if (err == null) {
                try {
                    res = Backup.restore(this, android.net.Uri.fromFile(tmp));
                    ok = true;
                    body = null;
                } catch (Exception e) {
                    body = "恢复失败：" + e.getMessage();
                }
            } else {
                body = "下载失败：" + err;
            }
            final boolean fok = ok;
            final String msg = body;
            final int[] r = res;
            runOnUiThread(() -> {
                if (tmp.exists()) tmp.delete();
                if (fok && r != null) {
                    // 恢复完要停在页面上给个明确回执，再回首页
                    PmDialog d = PmDialog.alert(this, "恢复完成",
                            "照片　" + r[0] + " 张\n分组　" + r[1] + " 个\n"
                                    + "设置　" + (r.length > 2 && r[2] > 0 ? "已一并恢复" : "旧备份不含设置"))
                            .centerText()
                            .okOnly()
                            .ok("好", this::finish);
                    d.accent(String.valueOf(r[0]));
                    d.accent(String.valueOf(r[1]));
                    d.show();
                } else {
                    PmToast.show(this, msg, Toast.LENGTH_LONG);
                    loadBackups();
                }
            });
        }).start();
    }

    private void downloadItem(final WebDav.Item it) {
        PmToast.show(this, "开始下载…");
        final String url = listBase != null ? listBase : Remote.dirUrl(this);
        final String user = sp.getString("dav_user", "");
        final String pass = sp.getString("dav_pass", "");
        final File tmp = new File(getCacheDir(), "dl.pmbak");
        new Thread(() -> {
            final String err = Remote.get(this, url, it.name, tmp);
            String out = null;
            if (err == null) {
                try { out = saveToDownloads(it.name, tmp); }
                catch (Exception e) { out = null; }
            }
            final String fOut = out;
            final String fErr = err;
            runOnUiThread(() -> {
                if (tmp.exists()) tmp.delete();
                if (fErr != null) PmToast.show(this, fErr, Toast.LENGTH_LONG);
                else if (fOut == null) PmToast.show(this, "保存到 Download 失败", Toast.LENGTH_LONG);
                else PmToast.show(this, "已保存到 " + fOut, Toast.LENGTH_LONG);
            });
        }).start();
    }

    private String saveToDownloads(String name, File src) throws Exception {
        String display = "PhotoMark/" + name;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
            cv.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PhotoMark");
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
            try (OutputStream os = getContentResolver().openOutputStream(uri);
                 java.io.FileInputStream in = new java.io.FileInputStream(src)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            return display;
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), "PhotoMark");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, name);
        try (FileOutputStream os = new FileOutputStream(out);
             java.io.FileInputStream in = new java.io.FileInputStream(src)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
        }
        return display;
    }
}
