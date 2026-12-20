package com.thinker.photomark;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {

    private final int REQ_CAMERA = 101, REQ_PICK = 102, REQ_MEDIA_PERM = 103, REQ_GALLERY = 105, REQ_SHOT = 106, REQ_STILL = 107, REQ_DEL = 108;
    private File pendingFile;
    private android.net.Uri pendingMediaUri;
    private String filter = "";          // 空=全部，__none=未分组，否则=分组 id
    private String query = "";
    private GridView grid;
    private LinearLayout chipRow;
    private ImageView gridBtn;
    private LinearLayout root;
    private LinearLayout searchBox, topBar;
    private EditText searchField;
    private LinearLayout suggestPanel;
    private FrameLayout overlay;
    private View selectBar;
    private ImageView selectAllIcon;
    private final Set<String> selected = new HashSet<>();
    private TextView shotSub;
    private GridAdapter adapter;
    private List<Store.Photo> current = new ArrayList<>();
    private long lastBackTime;

    // 刷选：长按进入，滑过即加选/减选
    private boolean dragSelect, dragAdd, dragMoved;
    private float dragDownX, dragDownY, dragCurX, dragCurY;
    private int dragLastPos = -1, autoDy;
    private boolean autoScrollRunning;

    private final android.util.LruCache<String, Bitmap> thumbs =
            new android.util.LruCache<String, Bitmap>(64 * 1024 * 1024) {
                protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
            };
    private final java.util.concurrent.ExecutorService thumbPool =
            java.util.concurrent.Executors.newFixedThreadPool(4);
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    /** 同一张图可能同时被多个格子请求，解码完成后一次性回填所有在等的格子 */
    private final java.util.Map<String, java.util.List<java.lang.ref.WeakReference<ImageView>>> thumbWait =
            new java.util.HashMap<>();
    private final java.util.Set<String> thumbLoading =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);
        Theme.apply(this);
        Store.init(this);
        buildUI();
        Crash.check(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从设置页换了主题回来：整页重建一次，否则首页还是旧配色
        Theme.apply(this);
        if (uiDark != Theme.dark) { recreate(); return; }
        int c = getSharedPreferences("pm", MODE_PRIVATE).getInt("grid_cols", 4);
        if (c >= 2 && c <= 5 && c != cols && grid != null) {
            cols = c;
            grid.setNumColumns(cols);
            if (adapter != null) adapter.notifyDataSetChanged();
        }
        reload();
        verifyFilesOnce();
        flushPendingDelete();
        grabShotIfAny();
        ui.postDelayed(() -> AutoBackup.checkOnOpen(this, (ok, msg) -> {
            reload();
            PmToast.show(this, ok ? "自动备份成功" : ("自动备份失败：" + msg),
                    android.widget.Toast.LENGTH_SHORT);
        }), 1200);
        recoverCaptureIfAny();
        syncShotCard();
    }

    /** 首页「拍照标注」副标题跟着「调用系统相机」开关走 */
    private void syncShotCard() {
        if (shotSub == null) return;
        boolean sys = getSharedPreferences("pm", MODE_PRIVATE).getBoolean("sys_cam", true);
        shotSub.setText(sys ? "系统相机拍摄，返回后自动进入编辑" : "App 内置相机拍摄");
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    /** 首页一行几张（2~5，设置页可改，默认 4） */
    private int cols = 4;
    /** 格子圆角跟着列数走：2/3/4/5 列 = 18/14/12/10dp */
    private int cellRadius() { return cols == 2 ? 18 : cols == 3 ? 14 : cols == 4 ? 12 : 10; }

    private GradientDrawable round(int color, float radius, int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (strokeW > 0) g.setStroke(strokeW, strokeColor);
        return g;
    }

    private boolean uiDark = true;      // 当前界面是按哪套配色搭的

    private void buildUI() {
        uiDark = Theme.dark;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);
        root.setFitsSystemWindows(true);
        int pad = dp(16);

        // 顶部：搜索 + 三点
        LinearLayout top = new LinearLayout(this);
        topBar = top;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(pad, dp(10), dp(8), dp(6));

        searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(round(Theme.CARD, dp(14), dp(1), Theme.STROKE));
        ImageView sIcon = new ImageView(this);
        sIcon.setImageBitmap(Icons.make(this, Icons.SEARCH, Theme.HINT, dp(18)));
        searchBox.addView(sIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        ((LinearLayout.LayoutParams) sIcon.getLayoutParams()).leftMargin = dp(13);

        EditText search = new EditText(this);
        searchField = search;
        search.setHint("搜索分组");
        search.setHintTextColor(Theme.HINT);
        search.setTextColor(Theme.TEXT);
        search.setTextSize(14);
        search.setSingleLine();
        search.setBackgroundColor(0x00000000);
        search.setPadding(dp(9), dp(9), dp(12), dp(9));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                reload();
                showSuggestions(query);
            }
        });
        searchBox.addView(search, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(searchBox, new LinearLayout.LayoutParams(0, dp(44), 1));

        ImageView menu = new ImageView(this);
        menu.setImageBitmap(Icons.make(this, Icons.MORE, Theme.TEXT, dp(22)));
        menu.setPadding(dp(12), dp(11), dp(8), dp(11));
        menu.setOnClickListener(v -> showMenu(menu));
        top.addView(menu);
        root.addView(top);

        // 两张功能卡
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(pad, dp(6), pad, dp(10));
        cards.addView(actionCard(Icons.CAMERA, "拍照标注", "系统相机拍摄，返回后自动进入编辑", this::takePhoto),
                new LinearLayout.LayoutParams(0, dp(88), 1));
        View sp = new View(this);
        cards.addView(sp, new LinearLayout.LayoutParams(dp(12), 1));
        cards.addView(actionCard(Icons.GALLERY, "图片标注", "从相册导入", this::pickPhoto),
                new LinearLayout.LayoutParams(0, dp(88), 1));
        root.addView(cards);

        // 分类胶囊（可横向滚动）+ 右侧固定的分类管理入口
        LinearLayout chipBar = new LinearLayout(this);
        chipBar.setOrientation(LinearLayout.HORIZONTAL);
        chipBar.setGravity(Gravity.CENTER_VERTICAL);
        chipBar.setPadding(pad, 0, pad, dp(10));

        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chipRow);
        chipBar.addView(hs, new LinearLayout.LayoutParams(0, dp(40), 1));

        gridBtn = new ImageView(this);
        gridBtn.setImageBitmap(Icons.make(this, Icons.GRID, Theme.TEXT2, dp(17)));
        gridBtn.setPadding(dp(11), dp(7), dp(11), dp(7));
        gridBtn.setBackground(round(Theme.CARD2, dp(14), dp(1), Theme.STROKE));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(39), dp(39));
        glp.leftMargin = dp(8);
        gridBtn.setLayoutParams(glp);
        gridBtn.setOnClickListener(v -> startActivity(new Intent(this, CatActivity.class)));
        chipBar.addView(gridBtn);
        root.addView(chipBar);

        // 多选操作条（默认隐藏）
        selectBar = buildSelectBar();
        selectBar.setVisibility(View.GONE);
        root.addView(selectBar);

        grid = new GridView(this);
        cols = getSharedPreferences("pm", MODE_PRIVATE).getInt("grid_cols", 4);
        if (cols < 2 || cols > 5) cols = 4;
        grid.setNumColumns(cols);
        grid.setHorizontalSpacing(dp(7));
        grid.setVerticalSpacing(dp(7));
        grid.setPadding(pad, 0, pad, dp(20));
        grid.setClipToPadding(false);
        adapter = new GridAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> {
            if (dragSelect) return;
            Store.Photo ph = current.get(pos);
            if (selected.isEmpty()) openEditor(ph);
            else toggleSelect(ph);
        });
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= current.size()) return true;
            startBrush(pos);
            return true;
        });
        grid.setOnTouchListener((v, e) -> onGridTouch(e));
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        overlay = new FrameLayout(this);
        overlay.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        suggestPanel = new LinearLayout(this);
        suggestPanel.setOrientation(LinearLayout.VERTICAL);
        suggestPanel.setBackground(round(Theme.CARD, dp(14), dp(1), Theme.STROKE));
        suggestPanel.setPadding(dp(6), dp(6), dp(6), dp(6));
        suggestPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                dp(200), ViewGroup.LayoutParams.WRAP_CONTENT);
        overlay.addView(suggestPanel, plp);

        setContentView(overlay);
    }

    private View buildSelectBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(4), dp(16), dp(10));

        // 全选放最前
        FrameLayout allWrap = new FrameLayout(this);
        allWrap.setBackground(round(Theme.CARD2, dp(12), dp(1), Theme.STROKE));
        selectAllIcon = new ImageView(this);
        selectAllIcon.setImageBitmap(Icons.make(this, Icons.CIRCLE, Theme.TEXT, dp(20)));
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(20), dp(20));
        alp.gravity = Gravity.CENTER;
        allWrap.addView(selectAllIcon, alp);
        allWrap.setOnClickListener(v -> toggleSelectAll());
        bar.addView(allWrap, new LinearLayout.LayoutParams(dp(52), dp(40)));   // 全选只用图标，固定在最左

        View s0 = new View(this); bar.addView(s0, new LinearLayout.LayoutParams(dp(8), 1));
        bar.addView(smallBtn("移动到分组", () -> moveSelected(null)),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        View s1 = new View(this); bar.addView(s1, new LinearLayout.LayoutParams(dp(8), 1));
        bar.addView(smallBtn("导出到相册", this::exportSelected),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        View s2 = new View(this); bar.addView(s2, new LinearLayout.LayoutParams(dp(8), 1));
        // 删除改成红色图标，靠最右侧固定宽度
        FrameLayout delWrap = new FrameLayout(this);
        delWrap.setBackground(round(Theme.CARD2, dp(12), dp(1), Theme.STROKE));
        ImageView delIcon = new ImageView(this);
        delIcon.setImageBitmap(Icons.make(this, Icons.TRASH, Theme.DANGER, dp(20)));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(20), dp(20));
        dlp.gravity = Gravity.CENTER;
        delWrap.addView(delIcon, dlp);
        delWrap.setOnClickListener(v -> deleteSelected());
        bar.addView(delWrap, new LinearLayout.LayoutParams(dp(52), dp(40)));
        return bar;
    }

    private View smallBtn(String txt, Runnable r) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextSize(13);
        t.setTextColor(Theme.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(Theme.CARD2, dp(12), dp(1), Theme.STROKE));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private View actionCard(int icon, String title, String sub, Runnable r) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(14), 0, dp(12), 0);
        l.setBackground(round(Theme.CARD, dp(18), dp(1), Theme.STROKE));

        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(round(Theme.ACCENT_SOFT, dp(11), dp(1), Theme.ACCENT_SOFT));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.make(this, icon, Theme.ACCENT, dp(20)));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(20), dp(20));
        ilp.gravity = Gravity.CENTER;
        ic.addView(iv, ilp);
        l.addView(ic, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(11), 0, 0, 0);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Theme.TEXT);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(Theme.TEXT2);
        s.setTextSize(10.5f);
        s.setPadding(0, dp(3), 0, 0);
        if ("拍照标注".equals(title)) shotSub = s;
        col.addView(t);
        col.addView(s);
        l.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        l.setOnClickListener(v -> r.run());
        return l;
    }

    private void showMenu(View anchor) {
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(this);
        FrameLayout holder = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setPadding(0, 0, 0, 0);
        FrameLayout.LayoutParams clp2 = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp2.topMargin = dp(7);
        holder.addView(card, clp2);

        // 右上尖角
        View notch = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas cv) {
                android.graphics.Path pth = new android.graphics.Path();
                pth.moveTo(dp(66), getHeight());
                pth.lineTo(dp(78), 0);
                pth.lineTo(dp(88), getHeight());
                pth.close();
                android.graphics.Paint pp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                pp.setColor(Theme.CARD);
                cv.drawPath(pth, pp);
            }
        };
        FrameLayout.LayoutParams nlp2 = new FrameLayout.LayoutParams(dp(30), dp(8));
        nlp2.gravity = Gravity.TOP | Gravity.RIGHT;
        nlp2.rightMargin = dp(34);
        holder.addView(notch, nlp2);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Theme.CARD, dp(14), dp(1), Theme.STROKE));
        card.setPadding(0, dp(6), 0, dp(6));

        String[] items = {"清空数据", "导出数据", "恢复数据", "系统设置"};
        int[] icons = {Icons.TRASH, Icons.UPLOAD, Icons.DOWNLOAD, Icons.GEAR};
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean danger = i == 0;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            ImageView ic = new ImageView(this);
            ic.setImageBitmap(Icons.make(this, icons[i], danger ? Theme.DANGER : Theme.TEXT, dp(20)));
            row.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
            TextView t = new TextView(this);
            t.setText(items[i]);
            t.setTextSize(15);
            t.setTextColor(danger ? Theme.DANGER : Theme.TEXT);
            t.setPadding(dp(12), 0, 0, 0);
            row.addView(t);
            row.setOnClickListener(v -> {
                pw.dismiss();
                if (idx == 0) clearDataDialog();
                else if (idx == 1) doBackup();
                else if (idx == 2) doRestore();
                else startActivity(new Intent(this, SettingsActivity.class));
            });
            card.addView(row);
            if (i < items.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(Theme.STROKE_SOFT);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                llp.leftMargin = dp(12);
                llp.rightMargin = dp(12);
                card.addView(line, llp);
            }
        }

        pw.setContentView(holder);
        pw.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        pw.setBackgroundDrawable(new GradientDrawable());
        pw.setOutsideTouchable(true);
        pw.setFocusable(true);

        // 宽度按「图标 + 文字」自适应，右侧不再留白
        card.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int w = card.getMeasuredWidth() + dp(2);
        pw.setWidth(w);
        pw.showAsDropDown(anchor, -(w - dp(38)), dp(2));
    }

    private void clearDataDialog() {
        PmDialog.of(this).danger()
                .msg("App 内的照片、标注工程、分组、导出图以及全部设置（颜色、粗细、画质、WebDAV 配置、自动备份）都会被清除；相册 Pictures/PhotoMark 里的成品不受影响。此操作不可恢复。")
                .ok("确定", () -> {
                    Store.clearAllData();
                    selected.clear();
                    reload();
                    PmToast.show(this, "已清空");
                })
                .cancel("取消", null)
                .show();
    }


    private void doBackup() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "PhotoMark-" + System.currentTimeMillis() + ".pmbak");
        startActivityForResult(i, 301);
    }

    private void doRestore() {
        PmDialog.of(this).danger()
                .msg("会用这份数据覆盖 App 内现有的分组、照片与工程、颜色与各项设置（含 WebDAV），相册 Pictures/PhotoMark 里的成品不受影响。")
                .ok("确定", () -> {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "application/zip", "application/octet-stream", "*/*"});
                    startActivityForResult(i, 302);
                })
                .cancel("取消", null)
                .show();
    }

    private long pendingShootAt = 0;
    private android.net.Uri deleteFromGalleryLater = null;
    private boolean deleteOriginalWanted = false;   // 仅拍照链路为 true
    private boolean askedMediaPerm = false;

    private static final String OPEN_CAMERA_PKG = "net.sourceforge.opencamera";
    private File shotOut;      // 让相机写入的文件

    /**
     * 拍照三级回退：
     * 1) Open Camera：它真的支持 EXTRA_OUTPUT，点 ✓ 自动写进我们给的文件；
     * 2) 系统相机：带 ✓，但可能不给原图，回来后从相册找；
     * 3) App 内取景：前两者都拿不到图时兜底。
     */
    /** 拍照：直接拉起系统相机，拍完返回后从相册取刚拍的那张（这台机器上唯一可靠的链路） */
    private void takePhoto() {
        deleteOriginalWanted = true;
        // 设置里关掉「调用系统相机」时直接进内置相机
        if (!getSharedPreferences("pm", MODE_PRIVATE).getBoolean("sys_cam", true)) {
            startActivityForResult(new Intent(this, CameraActivity.class), REQ_CAMERA);
            return;
        }
        lastMediaId = maxImageId();
        pendingShootAt = System.currentTimeMillis();
        getSharedPreferences("pm", MODE_PRIVATE).edit()
                .putLong("pending_shoot_at", pendingShootAt).apply();
        // 不开新任务栈：相机压在我们上面，按一次返回就回到 App
        Intent i = new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        try {
            startActivityForResult(i, REQ_STILL);
        } catch (Exception e) {
            gettingShotDone();
            PmToast.show(this, "没有可用的相机应用，请从相册选图");
            pickPhoto();
        }
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void onShotBack(int res, Intent data) {
        long size = (shotOut != null && shotOut.exists()) ? shotOut.length() : -1;
        if (size > 0) {
            importShot(shotOut);
            return;
        }
        String info = "返回码 " + res
                + "\n输出文件：" + (shotOut == null ? "未设置" : shotOut.getAbsolutePath())
                + "\n文件字节：" + size
                + "\ndata：" + (data == null ? "null" : (data.getExtras() == null ? "无 extras" : "有 extras"))
                + "\n是否装了 Open Camera：" + installed(OPEN_CAMERA_PKG);
        new android.app.AlertDialog.Builder(this)
                .setTitle("相机没有交回照片")
                .setMessage(info)
                .setPositiveButton("从相册找", (d, w) -> {
                    pendingShootAt = System.currentTimeMillis();
                    grabShotIfAny();
                })
                .setNegativeButton("App 内相机", (d, w) -> startActivityForResult(
                        new Intent(MainActivity.this, CameraActivity.class), REQ_CAMERA))
                .show();
    }

    private void importShot(final File f) {
        new Thread(() -> {
            Store.Photo p = null;
            String err = null;
            try {
                p = Store.addPhoto(f, filter.startsWith("__") ? "" : filter);
                f.delete();
                Store.loadThumb(p, Store.THUMB_SIDE);
                int[] sz = Store.shownSize(p.file());
                if (sz[0] > 0) {
                    getSharedPreferences("pm", MODE_PRIVATE).edit()
                            .putFloat("photo_aspect", (float) sz[1] / (float) sz[0]).apply();
                }
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Store.Photo fp = p;
            final String fe = err;
            runOnUiThread(() -> {
                if (fp == null) { PmToast.show(this, "导入失败：" + fe); return; }
                openEditor(fp, true);
                reload();
            });
        }).start();
    }

    /** 相册兜底：直接打开系统相册（按时间倒序），点一张即可 */
    private void openGalleryRecent() {
        try {
            Intent i = new Intent(Intent.ACTION_PICK,
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            i.setType("image/*");
            startActivityForResult(i, REQ_GALLERY);
        } catch (Exception e) {
            pickPhoto();
        }
    }

    /** 回到前台后，从相册里找刚拍的照片并导入（最多重试 3 次，等系统写入完成） */
    private void grabShotIfAny() {
        long at = pendingShootAt;
        if (at <= 0) {
            at = getSharedPreferences("pm", MODE_PRIVATE).getLong("pending_shoot_at", 0);
        }
        if (at <= 0) return;
        if (System.currentTimeMillis() - at > 10 * 60 * 1000L) {   // 太久以前的不追
            clearPendingShot();
            return;
        }
        if (grabbing) return;
        grabbing = true;
        final long since = at;
        tryGrabShot(since, 0);
    }

    private boolean grabbing = false;
    private long lastMediaId = -1;

    private void clearPendingShot() {
        pendingShootAt = 0;
        gettingShotDone();
    }

    private void gettingShotDone() {
        grabbing = false;
        pendingShootAt = 0;
        getSharedPreferences("pm", MODE_PRIVATE).edit().remove("pending_shoot_at").apply();
    }

    private void tryGrabShot(final long since, final int attempt) {
        ui.postDelayed(() -> new Thread(() -> {
            android.net.Uri found = findNewestImage(since);
            if (found == null && attempt < 7) {   // 相册写入有延迟，最多等约 6 秒
                tryGrabShot(since, attempt + 1);
                return;
            }
            final android.net.Uri u = found;
            runOnUiThread(() -> {
                if (u == null) {
                    gettingShotDone();
                    PmToast.show(MainActivity.this, "没检测到新照片，请从相册点选刚拍的那张");
                    openGalleryRecent();   // 兜底：直接开系统相册
                    return;
                }
                deleteOriginalWanted = true;          // 来自相机：允许删这张原图
                importFromUri(u);
            });
        }).start(), 600L + attempt * 700L);
    }

    private long maxImageId() {
        try {
            android.net.Uri base = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            android.database.Cursor cur = getContentResolver().query(base,
                    new String[]{android.provider.MediaStore.Images.Media._ID}, null, null,
                    android.provider.MediaStore.Images.Media._ID + " DESC");
            if (cur == null) return -1;
            try {
                return cur.moveToFirst() ? cur.getLong(0) : -1;
            } finally { cur.close(); }
        } catch (Exception e) {
            return -1;
        }
    }

    /** 找新照片：优先按 _ID 增量（比时间戳可靠），拿不到再按时间窗口 */
    private android.net.Uri findNewestImage(long sinceMs) {
        android.net.Uri base = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        // 1) _ID 大于打开相机前的那张，一定是新拍的
        if (lastMediaId >= 0) {
            try {
                android.database.Cursor cur = getContentResolver().query(base,
                        new String[]{android.provider.MediaStore.Images.Media._ID},
                        android.provider.MediaStore.Images.Media._ID + ">?",
                        new String[]{String.valueOf(lastMediaId)},
                        android.provider.MediaStore.Images.Media._ID + " DESC");
                if (cur != null) {
                    try {
                        if (cur.moveToFirst()) {
                            return android.content.ContentUris.withAppendedId(base, cur.getLong(0));
                        }
                    } finally { cur.close(); }
                }
            } catch (Exception ignored) { }
        }
        // 2) 退回按添加时间
        try {
            String[] proj = {android.provider.MediaStore.Images.Media._ID};
            String sel = android.provider.MediaStore.Images.Media.DATE_ADDED + ">=?";
            String[] args = {String.valueOf(sinceMs / 1000L - 10)};
            android.database.Cursor cur = getContentResolver().query(base, proj, sel, args,
                    android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (cur == null) return null;
            try {
                if (!cur.moveToFirst()) return null;
                return android.content.ContentUris.withAppendedId(base, cur.getLong(0));
            } finally { cur.close(); }
        } catch (Exception e) {
            return null;
        }
    }

    /** 把相册里的图导入成 App 内照片并直接进编辑页 */
    private void importFromUri(final android.net.Uri u) {
        final boolean fromShot = deleteOriginalWanted;
        new Thread(() -> {
            String err = null;
            Store.Photo p = null;
            try {
                File tmp = new File(getCacheDir(), "shot.jpg");
                try (InputStream in = getContentResolver().openInputStream(u);
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new Exception("读取相册失败");
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
                if (tmp.length() == 0) throw new Exception("照片为空");
                p = Store.addPhoto(tmp, filter.startsWith("__") ? "" : filter);
                tmp.delete();
                Store.loadThumb(p, Store.THUMB_SIDE);   // 顺手生成缩略图缓存，首页立即能显示
                // 只有拍照进来的才登记删除；相册导入的永远不动原片
                if (fromShot) deleteFromGalleryLater = u;
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Store.Photo fp = p;
            final String fe = err;
            runOnUiThread(() -> {
                gettingShotDone();
                if (fp == null) { PmToast.show(this, "导入失败：" + fe); return; }
                requestDeleteOriginal();
                openEditor(fp, true);
                reload();
            });
        }).start();
    }

    /** 删相册原图：有“所有文件访问”权限时静默删，没有就引导开一次，之后不再弹系统框 */
    private void requestDeleteOriginal() {
        final android.net.Uri u = deleteFromGalleryLater;
        deleteFromGalleryLater = null;
        if (u == null) return;
        // 只删“刚刚这一次拍的那张”：时间对不上就不动，绝不误删
        if (!shotIsRecent(u, 10 * 60 * 1000L)) return;
        try {
            if (silentDelete(u)) return;
        } catch (Exception ignored) { }
        // 静默删失败：把这张记下来，等权限给了再删
        rememberPendingDelete(u);
        if (android.os.Build.VERSION.SDK_INT >= 30 && !hasAllFiles()) {
            if (!getSharedPreferences("pm", MODE_PRIVATE).getBoolean("asked_all_files", false)) {
                getSharedPreferences("pm", MODE_PRIVATE).edit().putBoolean("asked_all_files", true).apply();
                new android.app.AlertDialog.Builder(this)
                        .setTitle("给一次「所有文件访问」权限")
                        .setMessage("给过一次之后，拍完导入的原图会自动从相册删掉，不再每次弹“允许删除照片吗”。\n\n系统设置里找到 PhotoMark → 允许管理所有文件。")
                        .setPositiveButton("去开启", (d, w) -> {
                            try {
                                startActivity(new android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        android.net.Uri.parse("package:" + getPackageName())));
                            } catch (Exception ignored) { }
                        })
                        .setNegativeButton("以后再说", null)
                        .show();
            }
        }
    }

    /** 这张图的入库时间是否就在这次拍摄窗口内 */
    private boolean shotIsRecent(android.net.Uri u, long windowMs) {
        try {
            String[] proj = {android.provider.MediaStore.Images.Media.DATE_ADDED};
            android.database.Cursor c = getContentResolver().query(u, proj, null, null, null);
            if (c == null) return false;
            try {
                if (!c.moveToFirst()) return false;
                long added = c.getLong(0) * 1000L;
                long ref = pendingShootAt > 0 ? pendingShootAt : System.currentTimeMillis();
                return Math.abs(added - ref) <= windowMs;
            } finally {
                c.close();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasAllFiles() {
        try {
            return android.os.Build.VERSION.SDK_INT < 30
                    || android.os.Environment.isExternalStorageManager();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean silentDelete(android.net.Uri u) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30 && hasAllFiles()) {
                return getContentResolver().delete(u, null, null) > 0;
            }
            return getContentResolver().delete(u, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void rememberPendingDelete(android.net.Uri u) {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("pm", MODE_PRIVATE);
            String cur = sp.getString("pending_del", "");
            if (cur.contains(u.toString())) return;
            sp.edit().putString("pending_del", cur.isEmpty() ? u.toString() : cur + "|" + u.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** 回到前台时，把之前没删成的原图补删一次 */
    private void flushPendingDelete() {
        if (!hasAllFiles()) return;
        try {
            android.content.SharedPreferences sp = getSharedPreferences("pm", MODE_PRIVATE);
            String cur = sp.getString("pending_del", "");
            if (cur == null || cur.isEmpty()) return;
            StringBuilder left = new StringBuilder();
            for (String one : cur.split("\\|")) {
                if (one.isEmpty()) continue;
                if (!silentDelete(android.net.Uri.parse(one))) left.append(one).append('|');
            }
            sp.edit().putString("pending_del", left.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** 相机输出文件：优先外部私有目录，兼容性更好 */
    private File captureTarget(long ts) {
        File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
        if (dir == null) dir = Store.dirPhotos2();
        if (dir != null && !dir.exists()) dir.mkdirs();
        return new File(dir, "cap_" + ts + ".jpg");
    }

    /** 相机只回缩略图（data 里是 Bitmap）时接住 */
    private File bitmapFromData(Intent data) {
        if (data == null) return null;
        try {
            Object o = data.getParcelableExtra("data");
            android.graphics.Bitmap bm = o instanceof android.graphics.Bitmap
                    ? (android.graphics.Bitmap) o : null;
            if (bm == null) return null;
            File dst = new File(Store.dirPhotos2(), "cap_" + System.currentTimeMillis() + ".jpg");
            java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out);
            out.close();
            if (dst.length() == 0) { dst.delete(); return null; }
            return dst;
        } catch (Exception e) {
            return null;
        }
    }

    /** 拍照失败时给出人话原因，并落一份日志便于排查 */
    private String captureDiag(int res, Intent data) {
        StringBuilder sb = new StringBuilder();
        sb.append("返回码 ").append(res == RESULT_OK ? "OK" : String.valueOf(res));
        boolean hasData = data != null;
        sb.append("，data ").append(hasData ? "有" : "无");
        File pf = pendingFile;
        long sz = pf != null && pf.exists() ? pf.length() : -1;
        sb.append("，文件 ").append(sz >= 0 ? sz + " 字节" : "未生成");
        if (hasData) {
            sb.append("，keys ");
            android.os.Bundle ex = data.getExtras();
            if (ex != null && !ex.isEmpty()) {
                int i = 0;
                for (String k : ex.keySet()) {
                    if (i++ > 0) sb.append("/");
                    sb.append(k);
                    if (i >= 4) break;
                }
            } else sb.append("无");
            sb.append("，uri ").append(data.getData() == null ? "无" : "有");
        }
        try {
            File log = new File(getFilesDir(), "capture_debug.txt");
            java.io.FileWriter w = new java.io.FileWriter(log, false);
            w.write("time=" + new java.util.Date() + "\n" + sb + "\n");
            w.close();
        } catch (Exception ignored) { }
        return sb.toString();
    }

    private void pickPhoto() {
        deleteOriginalWanted = false;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == REQ_MEDIA_PERM) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) {
                takePhoto();
            } else if (askedMediaPerm) {
                askedMediaPerm = false;
                PmToast.show(this, "没有相册读取权限，改用相册手动选择");
                pickPhoto();
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SHOT) {
            onShotBack(res, data);
            return;
        }
        if (req == REQ_STILL) {
            grabShotIfAny();
            return;
        }
        if (req == REQ_CAMERA) {
            // 内置相机：直接拿它写好的文件进编辑，不再去相册兜底扫描
            String path = data == null ? null : data.getStringExtra("path");
            if (path != null) {
                File cf = new File(path);
                if (cf.exists() && cf.length() > 0) {
                    try {
                        Store.Photo p = Store.addPhoto(cf, filter.startsWith("__") ? "" : filter);
                        cf.delete();
                        openEditor(p, true);
                        reload();
                        return;
                    } catch (Exception e) {
                        toast("导入失败：" + e.getMessage());
                    }
                }
            }
            reload();
            return;
        } else if (req == REQ_GALLERY && res == RESULT_OK && data != null && data.getData() != null) {
            deleteOriginalWanted = false;               // 相册导入：不动原片
            importFromUri(data.getData());
        } else if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                File tmp = new File(getCacheDir(), "imp.jpg");
                try (InputStream in = getContentResolver().openInputStream(data.getData());
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
                Store.Photo p = Store.addPhoto(tmp, filter.startsWith("__") ? "" : filter);
                Store.loadThumb(p, Store.THUMB_SIDE);
                openEditor(p, true);
            } catch (Exception e) { toast("导入失败：" + e.getMessage()); }
        } else if (req == 301 && res == RESULT_OK && data != null) {
            try {
                Backup.export(this, data.getData());
                toast("数据已导出");
            } catch (Exception e) { toast("导出失败：" + e.getMessage()); }
        } else if (req == 302 && res == RESULT_OK && data != null) {
            final Uri src = data.getData();
            if (src != null) restoreAsync(src);
        }
        reload();
    }

    private void restoreAsync(final Uri src) {
        PmToast.show(this, "正在恢复…", Toast.LENGTH_SHORT);
        new Thread(() -> {
            boolean ok;
            String body;
            int[] r = null;
            int nSet = 0;
            boolean needPass = false;
            try {
                r = Backup.restore(this, src);
                nSet = r.length > 2 ? r[2] : 0;
                android.content.SharedPreferences p = getSharedPreferences("pm", MODE_PRIVATE);
                needPass = !p.getString("dav_url", "").isEmpty()
                        && p.getString("dav_pass", "").isEmpty();
                ok = true;
                body = "照片　" + r[0] + " 张\n"
                        + "分组　" + r[1] + " 个\n"
                        + "设置　" + (nSet > 0 ? "已一并恢复" : "旧备份不含设置")
                        + (needPass ? "\n密码　需重新填写（WebDAV）" : "");
            } catch (Exception e) {
                ok = false;
                body = String.valueOf(e.getMessage());
            }
            final boolean fOk = ok;
            final String fBody = body;
            final int[] fNum = r == null ? new int[]{0, 0, 0} : r;
            runOnUiThread(() -> {
                if (!fOk) {
                    PmToast.show(this, fBody, Toast.LENGTH_LONG);
                    return;
                }
                PmDialog d = PmDialog.alert(this, "恢复完成", fBody)
                        .centerText()
                        .okOnly()
                        .ok("好", () -> {
                            selected.clear();
                            filter = "";
                            // 设置（主题/颜色）可能被恢复成另一套：配色不同就整页重建，避免界面还是旧主题
                            Theme.apply(this);
                            if (uiDark != Theme.dark) { recreate(); return; }
                            reload();
                            rebuildChips();
                        });
                d.accent(String.valueOf(fNum[0]));
                d.accent(String.valueOf(fNum[1]));
                d.show();
            });
        }).start();
    }

    private boolean verified = false;

    /** 索引里的文件是否还在：只查一次，后台做，发现缺失才刷新列表 */
    private void verifyFilesOnce() {
        if (verified) return;
        verified = true;
        new Thread(() -> {
            List<Store.Photo> indexed = Store.photos();
            boolean missing = false;
            for (Store.Photo p : indexed) {
                if (!p.file().exists()) { missing = true; break; }
            }
            if (!missing) return;
            List<Store.Photo> alive = Store.photos(true);
            Store.savePhotos(alive);
            runOnUiThread(this::reload);
        }).start();
    }

    private void openEditor(Store.Photo p) { openEditor(p, false); }

    /** fresh=true：刚拍/刚导入进来的，还没在任何地方存过 */
    private void openEditor(Store.Photo p, boolean fresh) {
        Intent i = new Intent(this, EditorActivity.class);
        i.putExtra("id", p.id);
        i.putExtra("fresh", fresh);
        startActivity(i);
    }

    // ---------- 列表 ----------
    private void reload() {
        for (String id : Store.takeDirtyThumbs()) thumbs.remove(id);
        Store.normalizeGroups();   // 分组已删除的照片回到未分组
        List<Store.Photo> all = Store.photos();
        current = new ArrayList<>();
        for (Store.Photo p : all) {
            if (!filter.isEmpty()) {
                if (filter.equals("__none") && !p.groupId.isEmpty()) continue;
                if (!filter.equals("__none") && !filter.equals(p.groupId)) continue;
            }
            if (!query.isEmpty()) {
                String gname = groupName(p.groupId);
                if (!gname.contains(query) && !"全部".contains(query)) {
                    if (!gname.isEmpty()) continue;
                }
            }
            current.add(p);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        rebuildChips();
        warmFirstThumbs();
    }

    // ---------- 搜索建议 ----------
    private void showSuggestions(String q) {
        if (suggestPanel == null) return;
        if (q.isEmpty()) { suggestPanel.setVisibility(View.GONE); return; }

        final String lq = q.toLowerCase();
        List<Store.Group> gs = Store.groups();
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        ids.add("__all");    names.add("全部");
        ids.add("__none");   names.add("未分组");
        for (Store.Group g : gs) { ids.add(g.id); names.add(g.name); }

        // 照片数
        List<Store.Photo> all = Store.photos();
        int[] cnt = new int[ids.size()];
        for (Store.Photo p : all) {
            for (int i = 2; i < ids.size(); i++) if (ids.get(i).equals(p.groupId)) cnt[i]++;
            cnt[1] += p.groupId.isEmpty() ? 1 : 0;
        }
        cnt[0] = all.size();

        // 排序：精准优先 → 名称短优先 → 照片多优先
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i).toLowerCase();
            if (n.equals(lq) || n.contains(lq)) hits.add(i);
        }
        hits.sort((a, b2) -> {
            boolean ea = names.get(a).toLowerCase().equals(lq);
            boolean eb = names.get(b2).toLowerCase().equals(lq);
            if (ea != eb) return ea ? -1 : 1;
            if (names.get(a).length() != names.get(b2).length())
                return names.get(a).length() - names.get(b2).length();
            return cnt[b2] - cnt[a];
        });

        suggestPanel.removeAllViews();
        if (hits.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("没有匹配的分组");
            t.setTextColor(Theme.TEXT2);
            t.setTextSize(13);
            t.setPadding(dp(12), dp(12), dp(12), dp(12));
            suggestPanel.addView(t);
        } else {
            int n = Math.min(6, hits.size());
            for (int k = 0; k < n; k++) {
                final int idx = hits.get(k);
                boolean exact = names.get(idx).toLowerCase().equals(lq);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(11), dp(10), dp(11));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0x00000000);
                bg.setCornerRadius(dp(10));
                row.setBackground(bg);

                TextView nm = new TextView(this);
                String full = names.get(idx);
                int at = full.toLowerCase().indexOf(lq);
                if (at >= 0) {
                    SpannableString sp = new SpannableString(full);
                    sp.setSpan(new ForegroundColorSpan(Theme.ACCENT), at, at + lq.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    nm.setText(sp);
                } else {
                    nm.setText(full);
                }
                nm.setTextColor(Theme.TEXT);
                nm.setTextSize(14);
                nm.setSingleLine();
                row.addView(nm, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));

                TextView tag = new TextView(this);
                tag.setText(exact ? "精准" : "模糊");
                tag.setTextSize(10);
                tag.setTextColor(exact ? Theme.ACCENT : Theme.TEXT2);
                tag.setBackground(round(exact ? Theme.ACCENT_SOFT : 0x00000000, dp(6), 0, 0));
                tag.setPadding(dp(6), dp(2), dp(6), dp(2));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.rightMargin = dp(8);
                row.addView(tag, tlp);

                TextView c = new TextView(this);
                c.setText(cnt[idx] + " 张");
                c.setTextColor(Theme.HINT);
                c.setTextSize(11);
                row.addView(c);

                final int fi = idx;
                row.setOnClickListener(v -> jumpToGroup(ids.get(fi)));
                suggestPanel.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        // 贴住搜索框下沿
        suggestPanel.setVisibility(View.VISIBLE);
        suggestPanel.post(() -> {
            if (searchBox == null || topBar == null) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) suggestPanel.getLayoutParams();
            lp.width = searchBox.getWidth();
            lp.leftMargin = searchBox.getLeft();
            lp.topMargin = topBar.getBottom() + dp(2);
            suggestPanel.setLayoutParams(lp);
        });
    }

    private void jumpToGroup(String id) {
        filter = id.equals("__all") ? "" : id;
        query = "";
        if (searchField != null) {
            searchField.setText("");
            searchField.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        }
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
        selected.clear();
        reload();
        if (grid != null) grid.setSelection(0);
    }

    private String groupName(String id) {
        for (Store.Group g : Store.groups()) if (g.id.equals(id)) return g.name;
        return "";
    }

    private String chipSig = null;   // null 表示还没建过，首次必须建

    private void rebuildChips() {
        if (chipRow == null) return;
        List<Store.Group> gs = Store.groups();
        StringBuilder sb = new StringBuilder();
        for (Store.Group g : gs) sb.append(g.id).append('|');
        String sig = sb.toString();

        // 首次（chipSig 为 null）、分组列表变化、或视图被清空过，都要重建；
        // 之前初值是空串，分组为空时签名也是空串，导致「全部 / 未分组」一个都没建出来
        if (chipSig == null || !sig.equals(chipSig) || chipRow.getChildCount() == 0) {
            chipSig = sig;
            chipRow.removeAllViews();
            chipRow.addView(chipView("", "全部"));
            chipRow.addView(chipView("__none", "未分组"));
            for (Store.Group g : gs) {
                String nm = g.name.length() > 10 ? g.name.substring(0, 10) + "…" : g.name;
                chipRow.addView(chipView(g.id, nm));
            }
        }
        // 只更新选中态，避免每次切换都整排重建导致跳动
        for (int i = 0; i < chipRow.getChildCount(); i++) {
            View v = chipRow.getChildAt(i);
            if (!(v instanceof TextView)) continue;
            String id = v.getTag() == null ? "" : v.getTag().toString();
            boolean on = id.equals(filter);
            TextView t = (TextView) v;
            t.setTextColor(on ? Theme.ACCENT_INK : Theme.TEXT3);
            t.setBackground(round(on ? Theme.ACCENT : Theme.CARD, dp(15), dp(1),
                    on ? 0x00000000 : Theme.STROKE));
        }
    }

    private View chipView(String id, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(156));
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        t.setTag(id);
        t.setOnClickListener(v -> {
            filter = id;
            selected.clear();
            if (selectBar != null) selectBar.setVisibility(View.GONE);
            reload();
            if (grid != null) grid.setSelection(0);
        });
        return t;
    }

    /** 首屏前几张先解码，避免第一格要等最后一个任务排完才出来 */
    private void warmFirstThumbs() {
        int n = Math.min(60, current.size());
        for (int i = 0; i < n; i++) {
            final Store.Photo p = current.get(i);
            if (thumbs.get(p.id) != null || thumbLoading.contains(p.id)) continue;
            thumbLoading.add(p.id);
            thumbPool.execute(() -> {
                Bitmap b = null;
                try {
                    b = thumbs.get(p.id);
                    if (b == null) { b = Store.loadThumb(p, Store.THUMB_SIDE); if (b != null) thumbs.put(p.id, b); }
                } catch (Exception ignored) {
                } finally { thumbLoading.remove(p.id); }
                // 预热是这条线程解出来的：必须自己把等着的格子填上，
                // 否则格子会一直空着，直到切分组重新绑定
                deliverThumb(p.id, b);
            });
        }
    }

    /** 把解好的缩略图回填给等它的格子（主线程），并丢掉已经复用的 View */
    private void deliverThumb(final String id, final Bitmap b) {
        if (b == null) { synchronized (thumbWait) { thumbWait.remove(id); } return; }
        java.util.List<java.lang.ref.WeakReference<ImageView>> waiters;
        synchronized (thumbWait) { waiters = thumbWait.remove(id); }
        if (waiters == null || waiters.isEmpty()) return;
        ui.post(() -> {
            for (java.lang.ref.WeakReference<ImageView> w : waiters) {
                ImageView v = w.get();
                if (v != null && id.equals(v.getTag())) {
                    fitMode(v, b);
                    v.setImageBitmap(b);
                }
            }
        });
    }

    /** 缩略图后台解码，避免切换分组时主线程读盘造成卡顿 */
    /** 一律等比完整显示，不裁切任何一边（竖图刚好铺满 1:1.851 的格子） */
    private void fitMode(ImageView iv, Bitmap b) {
        if (b == null) return;
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }

    private void loadThumb(final ImageView iv, final Store.Photo p) {
        Bitmap hit = thumbs.get(p.id);
        if (hit != null) {
            fitMode(iv, hit);
            iv.setImageBitmap(hit);
            return;
        }
        // 先登记这个格子，解码完成后统一回填（不然只有第一个格子会显示）
        synchronized (thumbWait) {
            java.util.List<java.lang.ref.WeakReference<ImageView>> l = thumbWait.get(p.id);
            if (l == null) { l = new java.util.ArrayList<>(); thumbWait.put(p.id, l); }
            l.add(new java.lang.ref.WeakReference<>(iv));
        }
        if (thumbLoading.contains(p.id)) return;
        thumbLoading.add(p.id);
        thumbPool.execute(() -> {
            Bitmap b = thumbs.get(p.id);
            if (b == null) {
                try { b = Store.loadThumb(p, Store.THUMB_SIDE); } catch (Exception ignored) { }
                if (b != null) thumbs.put(p.id, b);
            }
            final Bitmap fb = b;
            thumbLoading.remove(p.id);
            deliverThumb(p.id, fb);
        });
    }

    /** 全选当前显示的所有照片；已全选则取消 */
    private void toggleSelectAll() {
        if (current.isEmpty()) return;
        if (selected.size() >= current.size()) {
            selected.clear();
        } else {
            for (Store.Photo p : current) selected.add(p.id);
        }
        syncSelectBar();
        adapter.notifyDataSetChanged();
    }

    private void syncSelectBar() {
        if (selectBar == null) return;
        if (dragSelect) return;          // 刷选期间不改操作条占位，免得网格在手势中变形
        boolean show = !selected.isEmpty();
        selectBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (selectAllIcon != null) {
            boolean all = !current.isEmpty() && selected.size() >= current.size();
            selectAllIcon.setImageBitmap(Icons.make(this,
                    all ? Icons.CIRCLE_CHECK : Icons.CIRCLE,
                    all ? Theme.ACCENT : Theme.TEXT, dp(20)));
        }
    }

    private void toggleSelect(Store.Photo p) {
        if (selected.contains(p.id)) selected.remove(p.id);
        else selected.add(p.id);
        syncSelectBar();
        adapter.notifyDataSetChanged();
    }

    /** 长按进入刷选：原未选中→加选刷；原已选中→反选刷（长按本身不再把它取消） */
    private void startBrush(int pos) {
        String id = current.get(pos).id;
        dragAdd = !selected.contains(id);
        dragSelect = true;
        dragMoved = false;
        dragLastPos = pos;
        if (dragAdd) {
            selected.add(id);
            applyMark(pos, true);
        }
        haptic();
    }

    private boolean onGridTouch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragDownX = e.getX();
                dragDownY = e.getY();
                dragMoved = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!dragSelect) return false;
                dragCurX = e.getX();
                dragCurY = e.getY();
                if (!dragMoved) {
                    if (Math.abs(dragCurX - dragDownX) < dp(8)
                            && Math.abs(dragCurY - dragDownY) < dp(8)) return true;
                    dragMoved = true;
                    dragLastPos = -1;            // 越过阈值：以当前落点重新起刷
                }
                paintBrush(dragCurX, dragCurY);
                updateEdgeScroll(dragCurY);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                stopEdgeScroll();
                if (dragSelect) {
                    dragSelect = false;
                    dragLastPos = -1;
                    syncSelectBar();
                    adapter.notifyDataSetChanged();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    /** 手指落点换算成格子，快滑时把跳过的格子补齐 */
    private void paintBrush(float x, float y) {
        int pos = grid.pointToPosition(Math.round(x), Math.round(y));
        if (pos == GridView.INVALID_POSITION) return;
        int from = dragLastPos;
        if (from < 0) {
            brushOne(pos);
            dragLastPos = pos;
            return;
        }
        if (pos == from) return;
        int step = pos > from ? 1 : -1;
        for (int i = from + step; ; i += step) {
            brushOne(i);
            if (i == pos) break;
        }
        dragLastPos = pos;
    }

    private void brushOne(int pos) {
        if (pos < 0 || pos >= current.size()) return;
        String id = current.get(pos).id;
        if (dragAdd) {
            if (selected.contains(id)) return;
            selected.add(id);
            applyMark(pos, true);
            haptic();
        } else {
            if (!selected.contains(id)) return;
            selected.remove(id);
            applyMark(pos, false);
            haptic();
        }
    }

    private void applyMark(int pos, boolean on) {
        View cell = grid.getChildAt(pos - grid.getFirstVisiblePosition());
        if (cell == null) { adapter.notifyDataSetChanged(); return; }
        decorate(cell, on);
    }

    /** 选中遮罩就地加/去：拖动中每帧都重建整屏既卡又会让缩略图闪 */
    private void decorate(View cell, boolean on) {
        if (!(cell instanceof FrameLayout)) return;
        FrameLayout f = (FrameLayout) cell;
        View mark = f.findViewWithTag("selmark");
        if (!on) {
            if (mark != null) f.removeView(mark);
            return;
        }
        if (mark != null) return;
        FrameLayout box = new FrameLayout(this);
        box.setTag("selmark");
        // 只留一圈细描边，不给照片压色
        View ov = new View(this);
        ov.setBackground(round(0x00000000, dp(cellRadius()), Math.max(2, dp(1.5f)), Theme.ACCENT));
        box.addView(ov, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 与分类管理多选同款：实心圆 + 矢量勾
        GradientDrawable cir = new GradientDrawable();
        cir.setShape(GradientDrawable.OVAL);
        cir.setColor(Theme.ACCENT);
        ImageView ck = new ImageView(this);
        ck.setBackground(cir);
        int cirDp = cellRadius() + 8;          // 圆圈随格子缩放：18/22/20/18 → 取 26/22/20/18
        ck.setImageBitmap(Icons.make(this, Icons.CHECK, Theme.ACCENT_INK, dp(cirDp - 8)));
        ck.setPadding(dp(4), dp(4), dp(4), dp(4));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(cirDp), dp(cirDp));
        clp.gravity = Gravity.TOP | Gravity.RIGHT;
        clp.setMargins(0, dp(cellRadius() / 2f), dp(cellRadius() / 2f), 0);
        box.addView(ck, clp);
        f.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 贴上下边缘时按帧滚动，滚完接着刷 */
    private void updateEdgeScroll(float y) {
        int h = grid.getHeight();
        int edge = dp(56);
        int dy = 0;
        if (y < edge) dy = -dp(9);
        else if (y > h - edge) dy = dp(9);
        autoDy = dy;
        if (dy == 0) { removeBrushScroll(); return; }
        if (autoScrollRunning) return;
        autoScrollRunning = true;
        ui.post(brushScroll);
    }

    private final Runnable brushScroll = new Runnable() {
        public void run() {
            if (!dragSelect || autoDy == 0) { autoScrollRunning = false; return; }
            grid.scrollListBy(autoDy);
            paintBrush(dragCurX, dragCurY);
            ui.postDelayed(this, 16);
        }
    };

    private void stopEdgeScroll() {
        autoDy = 0;
        removeBrushScroll();
    }

    private void removeBrushScroll() {
        autoScrollRunning = false;
        ui.removeCallbacks(brushScroll);
    }

    private void haptic() {
        try {
            grid.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        } catch (Exception ignored) { }
    }

    private void moveSelected(String ignored) {
        List<Store.Group> gs = Store.groups();
        String[] names = new String[gs.size() + 1];
        names[0] = "未分组";
        for (int i = 0; i < gs.size(); i++) names[i + 1] = gs.get(i).name;
        PmDialog.of(this)
                .header("＋ 新建分组", this::newGroupThenMove)
                .limitRows(11)          // 未分组 + 最多 10 个自定义分组，再多就滚动
                .footer("取消", null)
                .choicesCenter()
                .choices(names, -1, w -> {
                    String gid = w == 0 ? "" : gs.get(w - 1).id;
                    assignSelected(gid);
                }).show();
    }

    /** 把当前选中的照片塞进指定分组并收起选择态 */
    private void assignSelected(String gid) {
        List<Store.Photo> all = Store.photos();
        for (Store.Photo p : all) if (selected.contains(p.id)) p.groupId = gid;
        Store.savePhotos(all);
        selected.clear();
        selectBar.setVisibility(View.GONE);
        reload();
    }

    /** 弹窗里直接新建分组，建完即把选中的照片放进去 */
    private void newGroupThenMove() {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input("", "分组名，最多 30 字").ok("确定", () -> {
            String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
            if (v.isEmpty()) { toast("名称不能为空"); return; }
            if (v.length() > 30) v = v.substring(0, 30);
            for (Store.Group g : Store.groups())
                if (g.name.equals(v)) { toast("已有同名分组"); return; }
            Store.Group g = Store.addGroup(v);
            if (g != null) assignSelected(g.id);
            else reload();
        }).cancel("取消", null);
        h[0].show();
    }

    private void exportSelected() {
        int n = 0;
        for (Store.Photo p : Store.photos()) {
            if (selected.contains(p.id)) {
                try { Export.exportFinal(this, p); n++; } catch (Exception ignored) { }
            }
        }
        toast("已导出 " + n + " 张到 Pictures/PhotoMark");
        selected.clear();
        selectBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void deleteSelected() {
        PmDialog.of(this).danger()
                .msg("删除选中的 " + selected.size() + " 张照片？相册里的那份不受影响。")
                .ok("确定", () -> {
                    for (Store.Photo p : new ArrayList<>(Store.photos())) {
                        if (selected.contains(p.id)) Store.deletePhoto(p);
                    }
                    selected.clear();
                    selectBar.setVisibility(View.GONE);
                    reload();
                })
                .cancel("取消", null)
                .show();
    }

    private void toast(String s) { PmToast.show(this, s); }

    /** 相机没写进我们给的文件时，把它返回的 Uri 复制进来 */
    private File copyReturnedUri(Intent data) {
        if (data == null) return null;
        Uri src = data.getData();
        if (src == null) return null;
        File dst = new File(Store.dirPhotos2(), "cap_" + System.currentTimeMillis() + ".jpg");
        try (java.io.InputStream in = getContentResolver().openInputStream(src);
             java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
            if (in == null) return null;
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            if (dst.length() == 0) { dst.delete(); return null; }
            return dst;
        } catch (Exception e) {
            if (dst.exists()) dst.delete();
            return null;
        }
    }

    /** 找到相机待写入的文件：字段 → 偏好 → 最近 10 分钟内的 cap_*.jpg */
    private File pendingCaptureFile() {
        if (pendingFile != null && pendingFile.exists() && pendingFile.length() > 0) return pendingFile;
        String p = getSharedPreferences("pm", MODE_PRIVATE).getString("cap_path", "");
        if (!p.isEmpty()) {
            File f = new File(p);
            if (f.exists() && f.length() > 0) return f;
        }
        java.util.List<File> pool = new ArrayList<>();
        File[] fs = Store.dirPhotos2().listFiles();
        if (fs != null) java.util.Collections.addAll(pool, fs);
        File ext = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
        if (ext != null) {
            File[] fs2 = ext.listFiles();
            if (fs2 != null) java.util.Collections.addAll(pool, fs2);
        }
        if (pool.isEmpty()) return null;
        File best = null;
        long now = System.currentTimeMillis();
        for (File f : pool) {
            if (!f.getName().startsWith("cap_")) continue;
            if (f.length() == 0) continue;
            if (now - f.lastModified() > 10 * 60 * 1000L) continue;
            if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    /** 启动时清理内置相机可能遗留的临时文件（拍摄中被杀等） */
    private void recoverCaptureIfAny() {
        getSharedPreferences("pm", MODE_PRIVATE).edit()
                .remove("cap_uri").remove("cap_path").remove("cap_ts").apply();
        new Thread(() -> {
            File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES);
            if (dir == null) return;
            File[] fs = dir.listFiles();
            if (fs == null) return;
            long now = System.currentTimeMillis();
            for (File f : fs) {
                if (f.getName().startsWith("cap_") && now - f.lastModified() > 10 * 60 * 1000L) {
                    f.delete();
                }
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (!selected.isEmpty()) {
            selected.clear();
            selectBar.setVisibility(View.GONE);
            adapter.notifyDataSetChanged();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackTime < 1600) { super.onBackPressed(); }
        else { lastBackTime = now; toast("再按一次退出"); }
    }

    class GridAdapter extends BaseAdapter {
        public int getCount() { return current.size(); }
        public Object getItem(int i) { return current.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View cv, ViewGroup parent) {
            FrameLayout f = new FrameLayout(MainActivity.this);
            int side = (getResources().getDisplayMetrics().widthPixels - dp(16) * 2 - dp(7) * (cols - 1)) / cols;
            int hSide = Math.round(side * 1.851f);           // 跟拍摄竖屏比例 1:1.851 一致，不裁切
            f.setLayoutParams(new GridView.LayoutParams(side, hSide));

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setBackground(round(Theme.CARD2, dp(cellRadius()), 0, 0));
            iv.setClipToOutline(true);
            iv.setLayoutParams(new FrameLayout.LayoutParams(side, hSide));
            final Store.Photo p = current.get(i);
            iv.setTag(p.id);
            Bitmap cached = thumbs.get(p.id);
            if (cached != null) {
                fitMode(iv, cached);
                iv.setImageBitmap(cached);
            } else {
                iv.setImageBitmap(null);
                loadThumb(iv, p);
            }
            f.addView(iv);

            decorate(f, selected.contains(p.id));
            return f;
        }
    }
}
