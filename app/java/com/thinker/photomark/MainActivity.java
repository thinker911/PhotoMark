package com.thinker.photomark;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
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

    private final int REQ_CAMERA = 101, REQ_PICK = 102;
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
    private final Set<String> selected = new HashSet<>();
    private GridAdapter adapter;
    private List<Store.Photo> current = new ArrayList<>();
    private long lastBackTime;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.init(this);
        buildUI();
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
        AutoBackup.checkOnOpen(this, this::reload);
        recoverCaptureIfAny();
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, float radius, int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (strokeW > 0) g.setStroke(strokeW, strokeColor);
        return g;
    }

    private void buildUI() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0C0F14);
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
        searchBox.setBackground(round(0xFF161B22, dp(14), dp(1), 0x1AFFFFFF));
        ImageView sIcon = new ImageView(this);
        sIcon.setImageBitmap(Icons.make(this, Icons.SEARCH, 0xFF7A8794, dp(18)));
        searchBox.addView(sIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        ((LinearLayout.LayoutParams) sIcon.getLayoutParams()).leftMargin = dp(13);

        EditText search = new EditText(this);
        searchField = search;
        search.setHint("搜索分组");
        search.setHintTextColor(0xFF7A8794);
        search.setTextColor(0xFFF2F6F9);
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
        menu.setImageBitmap(Icons.make(this, Icons.MORE, 0xFFF2F6F9, dp(22)));
        menu.setPadding(dp(12), dp(11), dp(8), dp(11));
        menu.setOnClickListener(v -> showMenu(menu));
        top.addView(menu);
        root.addView(top);

        // 两张功能卡
        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(pad, dp(6), pad, dp(10));
        cards.addView(actionCard(Icons.CAMERA, "拍照标注", "调用系统相机", this::takePhoto),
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
        gridBtn.setImageBitmap(Icons.make(this, Icons.GRID, 0xFF8A97A3, dp(17)));
        gridBtn.setPadding(dp(11), dp(7), dp(11), dp(7));
        gridBtn.setBackground(round(0xFF141A21, dp(14), dp(1), 0x1AFFFFFF));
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
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(7));
        grid.setVerticalSpacing(dp(7));
        grid.setPadding(pad, 0, pad, dp(20));
        grid.setClipToPadding(false);
        adapter = new GridAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> {
            Store.Photo ph = current.get(pos);
            if (selected.isEmpty()) openEditor(ph);
            else toggleSelect(ph);
        });
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            toggleSelect(current.get(pos));
            return true;
        });
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        overlay = new FrameLayout(this);
        overlay.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        suggestPanel = new LinearLayout(this);
        suggestPanel.setOrientation(LinearLayout.VERTICAL);
        suggestPanel.setBackground(round(0xFF161B22, dp(14), dp(1), 0x1AFFFFFF));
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
        bar.addView(smallBtn("移动到分组", () -> moveSelected(null)),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        View s1 = new View(this); bar.addView(s1, new LinearLayout.LayoutParams(dp(8), 1));
        bar.addView(smallBtn("导出", this::exportSelected),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        View s2 = new View(this); bar.addView(s2, new LinearLayout.LayoutParams(dp(8), 1));
        bar.addView(smallBtn("删除", this::deleteSelected),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        return bar;
    }

    private View smallBtn(String txt, Runnable r) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextSize(13);
        t.setTextColor(0xFFF2F6F9);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(0xFF1B222B, dp(12), dp(1), 0x1AFFFFFF));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private View actionCard(int icon, String title, String sub, Runnable r) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(14), 0, dp(12), 0);
        l.setBackground(round(0xFF161B22, dp(18), dp(1), 0x1AFFFFFF));

        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(round(0x1F38C6F4, dp(11), dp(1), 0x3338C6F4));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.make(this, icon, 0xFF38C6F4, dp(20)));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(20), dp(20));
        ilp.gravity = Gravity.CENTER;
        ic.addView(iv, ilp);
        l.addView(ic, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(11), 0, 0, 0);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xFFF2F6F9);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(0xFF8A97A3);
        s.setTextSize(10.5f);
        s.setPadding(0, dp(3), 0, 0);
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
                pp.setColor(0xFF161B22);
                cv.drawPath(pth, pp);
            }
        };
        FrameLayout.LayoutParams nlp2 = new FrameLayout.LayoutParams(dp(30), dp(8));
        nlp2.gravity = Gravity.TOP | Gravity.RIGHT;
        nlp2.rightMargin = dp(34);
        holder.addView(notch, nlp2);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFF161B22, dp(14), dp(1), 0x26FFFFFF));
        card.setPadding(0, dp(6), 0, dp(6));

        String[] items = {"清空数据", "导出备份", "恢复备份", "系统设置"};
        int[] icons = {Icons.TRASH, Icons.UPLOAD, Icons.DOWNLOAD, Icons.GEAR};
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean danger = i == 0;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            ImageView ic = new ImageView(this);
            ic.setImageBitmap(Icons.make(this, icons[i], danger ? 0xFFFF5D5D : 0xFFF2F6F9, dp(20)));
            row.addView(ic, new LinearLayout.LayoutParams(dp(20), dp(20)));
            TextView t = new TextView(this);
            t.setText(items[i]);
            t.setTextSize(15);
            t.setTextColor(danger ? 0xFFFF5D5D : 0xFFF2F6F9);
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
                line.setBackgroundColor(0x14FFFFFF);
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
                .msg("App 内的照片、标注工程、分组与导出图都会被删除，相册 Pictures/PhotoMark 里的成品不受影响。此操作不可恢复。")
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
                .msg("会用备份覆盖 App 内现有的照片、工程与分组，相册 Pictures/PhotoMark 里的成品不受影响。")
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

    private void takePhoto() {
        try {
            long ts = System.currentTimeMillis();
            pendingFile = captureTarget(ts);
            getSharedPreferences("pm", MODE_PRIVATE).edit()
                    .putString("cap_path", pendingFile.getAbsolutePath()).apply();

            // 1) 主路径：App 内实体文件（先建空文件再交出去，小米相机最认这个）
            // 2) 备选：系统媒体库待定记录
            File parent = pendingFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (!pendingFile.exists()) pendingFile.createNewFile();
            Uri out = FileProviderX.uriFor(pendingFile);
            if (out == null) out = mediaCaptureUri(ts);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, out);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                i.setClipData(android.content.ClipData.newRawUri("", out));
            } catch (Exception ignored) { }
            startActivityForResult(i, REQ_CAMERA);
        } catch (Exception e) {
            toast("无法启动相机：" + e.getMessage());
        }
    }

    /** 在媒体库里预建一条图片记录，作为相机写入目标；不支持时返回 null */
    private Uri mediaCaptureUri(long ts) {
        if (android.os.Build.VERSION.SDK_INT < 29) return null;
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, "cap_" + ts + ".jpg");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/PhotoMark");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (u == null) return null;
            pendingMediaUri = u;
            getSharedPreferences("pm", MODE_PRIVATE).edit()
                    .putString("cap_uri", u.toString())
                    .putLong("cap_ts", ts).apply();
            return u;
        } catch (Exception e) {
            return null;
        }
    }

    /** 把相机写进媒体库的那张图复制到 App 目录，并删掉媒体库里的临时记录 */
    private File copyCapture() {
        if (pendingMediaUri == null) {
            String u = getSharedPreferences("pm", MODE_PRIVATE).getString("cap_uri", "");
            if (!u.isEmpty()) pendingMediaUri = Uri.parse(u);
        }
        if (pendingMediaUri == null) return null;
        File dst = new File(Store.dirPhotos2(), "cap_" + System.currentTimeMillis() + ".jpg");
        boolean ok = false;
        try (java.io.InputStream in = getContentResolver().openInputStream(pendingMediaUri);
             java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
            if (in != null) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                ok = dst.length() > 0;
            }
        } catch (Exception ignored) { }
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(pendingMediaUri, cv, null, null);
            getContentResolver().delete(pendingMediaUri, null, null);
        } catch (Exception ignored) { }
        pendingMediaUri = null;
        getSharedPreferences("pm", MODE_PRIVATE).edit().remove("cap_uri").apply();
        if (!ok) { dst.delete(); return null; }
        return dst;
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
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CAMERA) {
            // 以文件为准：部分 ROM 的相机确认后回传的 resultCode 不是 RESULT_OK
            File f = null;
            // 相机可能还没写完，等一会儿重试两次
            for (int attempt = 0; attempt < 3 && f == null; attempt++) {
                if (attempt > 0) {
                    try { Thread.sleep(400); } catch (Exception ignored) { }
                }
                f = copyCapture();
                if (f == null || !f.exists() || f.length() == 0) f = pendingCaptureFile();
            }
            if (f == null || !f.exists() || f.length() == 0) f = copyReturnedUri(data);
            if (f == null || !f.exists() || f.length() == 0) f = bitmapFromData(data);
            if (f == null || !f.exists() || f.length() == 0) {
                String why = captureDiag(res, data);
                toast("没拿到照片：" + why);
            } else {
                try {
                    Store.Photo p = Store.addPhoto(f, filter.startsWith("__") ? "" : filter);
                    f.delete();
                    getSharedPreferences("pm", MODE_PRIVATE).edit().remove("cap_path").apply();
                    pendingFile = null;
                    openEditor(p);
                } catch (Exception e) {
                    toast("导入失败：" + e.getMessage());
                }
            }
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
                openEditor(p);
            } catch (Exception e) { toast("导入失败：" + e.getMessage()); }
        } else if (req == 301 && res == RESULT_OK && data != null) {
            try {
                Backup.export(this, data.getData());
                toast("备份已导出");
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
            String msg;
            boolean ok;
            int[] r = null;
            try {
                r = Backup.restore(this, src);
                ok = true;
                msg = "已恢复 " + r[0] + " 张照片、" + r[1] + " 个分组";
            } catch (Exception e) {
                ok = false;
                msg = "恢复失败：" + e.getMessage();
            }
            final boolean fOk = ok;
            final String fMsg = msg;
            runOnUiThread(() -> {
                PmToast.show(this, fMsg, Toast.LENGTH_LONG);
                if (fOk) { selected.clear(); reload(); }
            });
        }).start();
    }

    private void openEditor(Store.Photo p) {
        Intent i = new Intent(this, EditorActivity.class);
        i.putExtra("id", p.id);
        startActivity(i);
    }

    // ---------- 列表 ----------
    private void reload() {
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
            t.setTextColor(0xFF8A97A3);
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
                    sp.setSpan(new ForegroundColorSpan(0xFF38C6F4), at, at + lq.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    nm.setText(sp);
                } else {
                    nm.setText(full);
                }
                nm.setTextColor(0xFFF2F6F9);
                nm.setTextSize(14);
                nm.setSingleLine();
                row.addView(nm, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));

                TextView tag = new TextView(this);
                tag.setText(exact ? "精准" : "模糊");
                tag.setTextSize(10);
                tag.setTextColor(exact ? 0xFF38C6F4 : 0xFF8A97A3);
                tag.setBackground(round(exact ? 0x1F38C6F4 : 0x00000000, dp(6), 0, 0));
                tag.setPadding(dp(6), dp(2), dp(6), dp(2));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.rightMargin = dp(8);
                row.addView(tag, tlp);

                TextView c = new TextView(this);
                c.setText(cnt[idx] + " 张");
                c.setTextColor(0xFF5C6B78);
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

    private void rebuildChips() {
        if (chipRow == null) return;
        chipRow.removeAllViews();
        chipRow.addView(chip("全部", filter.isEmpty(), () -> { filter = ""; selected.clear(); reload(); }));
        chipRow.addView(chip("未分组", filter.equals("__none"), () -> { filter = "__none"; selected.clear(); reload(); }));
        for (Store.Group g : Store.groups()) {
            String nm = g.name.length() > 10 ? g.name.substring(0, 10) + "…" : g.name;
            chipRow.addView(chip(nm, g.id.equals(filter), () -> {
                filter = g.id; selected.clear(); reload();
            }));
        }
    }

    private View chip(String text, boolean on, Runnable r) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setSingleLine();
        t.setMaxWidth(dp(156));
        t.setTextColor(on ? 0xFF05222E : 0xFFC6D2DC);
        t.setBackground(round(on ? 0xFF38C6F4 : 0xFF161B22, dp(15), dp(1), on ? 0x00000000 : 0x1AFFFFFF));
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private void toggleSelect(Store.Photo p) {
        if (selected.contains(p.id)) selected.remove(p.id);
        else selected.add(p.id);
        selectBar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
    }

    private void moveSelected(String ignored) {
        List<Store.Group> gs = Store.groups();
        String[] names = new String[gs.size() + 1];
        names[0] = "未分组";
        for (int i = 0; i < gs.size(); i++) names[i + 1] = gs.get(i).name;
        PmDialog.of(this).choices(names, -1, w -> {
            String gid = w == 0 ? "" : gs.get(w - 1).id;
            List<Store.Photo> all = Store.photos();
            for (Store.Photo p : all) if (selected.contains(p.id)) p.groupId = gid;
            Store.savePhotos(all);
            selected.clear();
            selectBar.setVisibility(View.GONE);
            reload();
        }).show();
    }

    private void exportSelected() {
        int n = 0;
        for (Store.Photo p : Store.photos()) {
            if (selected.contains(p.id)) {
                try { Export.exportPlain(this, p); n++; } catch (Exception ignored) { }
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

    /** Activity 被系统回收后回来，把相机拍的图补收进库并进编辑页 */
    private void recoverCaptureIfAny() {
        // 只在拍照后 10 分钟内补收，避免把很久以前的残留当新照片
        long ts = getSharedPreferences("pm", MODE_PRIVATE).getLong("cap_ts", 0);
        if (ts == 0 || System.currentTimeMillis() - ts > 10 * 60 * 1000L) {
            getSharedPreferences("pm", MODE_PRIVATE).edit()
                    .remove("cap_uri").remove("cap_path").apply();
            return;
        }
        File f = copyCapture();
        if (f == null || !f.exists() || f.length() == 0) f = pendingCaptureFile();
        if (f == null) return;
        try {
            Store.Photo p = Store.addPhoto(f, filter.startsWith("__") ? "" : filter);
            f.delete();
            getSharedPreferences("pm", MODE_PRIVATE).edit().remove("cap_path").apply();
            pendingFile = null;
            openEditor(p);
        } catch (Exception ignored) { }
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
            int side = (getResources().getDisplayMetrics().widthPixels - dp(16) * 2 - dp(8)) / 3;
            f.setLayoutParams(new GridView.LayoutParams(side, side));

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(round(0xFF161B22, dp(14), 0, 0));
            iv.setClipToOutline(true);
            iv.setLayoutParams(new FrameLayout.LayoutParams(side, side));
            Store.Photo p = current.get(i);
            iv.setImageBitmap(Store.decodeSampled(p.file(), 480));
            f.addView(iv);

            if (selected.contains(p.id)) {
                View ov = new View(MainActivity.this);
                ov.setBackground(round(0x6638C6F4, dp(14), dp(2), 0xFF38C6F4));
                ov.setLayoutParams(new FrameLayout.LayoutParams(side, side));
                f.addView(ov);
                TextView ck = new TextView(MainActivity.this);
                ck.setText("✓");
                ck.setTextColor(0xFF05222E);
                ck.setTextSize(14);
                ck.setGravity(Gravity.CENTER);
                ck.setBackground(round(0xFF38C6F4, dp(11), 0, 0));
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(22), dp(22));
                clp.gravity = Gravity.TOP | Gravity.RIGHT;
                clp.setMargins(0, dp(6), dp(6), 0);
                f.addView(ck, clp);
            }
            return f;
        }
    }
}
