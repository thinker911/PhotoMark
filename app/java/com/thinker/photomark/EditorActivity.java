package com.thinker.photomark;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class EditorActivity extends Activity implements AnnoView.Listener {

    private Store.Photo photo;
    private AnnoView view;
    private ImageView undoIv, redoIv;
    private int color = 0xFF38C6F4;
    private float stroke = 0.006f;
    private final View[] toolViews = new View[8];
    private ImageView colorDot;
    private ImageView activeToolIcon;

    private static final int[] TOOL_ICONS = {Icons.T_ARROW, Icons.T_DIM, Icons.T_RECT,
            Icons.T_CIRCLE, Icons.T_TEXTBOX, Icons.T_TEXT, Icons.T_PEN, Icons.T_MOSAIC};
    private static final int[] TOOL_TYPES = {Anno.ARROW, Anno.DIM, Anno.RECT, Anno.CIRCLE,
            Anno.TEXT, Anno.TEXT, Anno.PEN, Anno.MOSAIC};
    private static final String[] TOOL_NAMES = {"箭头", "尺寸线", "矩形", "圆形",
            "文字框", "文字", "画笔", "马赛克"};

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
        Store.init(this);
        String id = getIntent().getStringExtra("id");
        for (Store.Photo p : Store.photos()) if (p.id.equals(id)) photo = p;
        if (photo == null) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0C0F14);

        view = new AnnoView(this);
        view.listener = this;
        Bitmap bmp = Store.decodeSampled(photo.file(), 2048);
        view.setBitmap(bmp);
        try {
            if (photo.anno().exists()) view.setAnnos(Anno.listFromJson(Store.readAll(photo.anno())));
        } catch (Exception ignored) { }
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        tlp.gravity = Gravity.TOP;
        root.addView(buildTopBar(), tlp);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(buildBottomBar(), blp);

        setContentView(root);
        selectTool(getSharedPreferences("pm", MODE_PRIVATE).getInt("tool", 0), false);
        syncButtons();
    }

    private View iconBtn(int icon, int tint, Runnable r) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.make(this, icon, tint, dp(24)));
        iv.setPadding(dp(10), dp(10), dp(10), dp(10));
        iv.setOnClickListener(v -> r.run());
        return iv;
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        bar.setBackgroundColor(0x8C000000);

        bar.addView(iconBtn(Icons.BACK, 0xFFF2F6F9, this::finish));

        ImageView u = new ImageView(this);
        u.setImageBitmap(Icons.make(this, Icons.UNDO, 0xFFF2F6F9, dp(24)));
        u.setPadding(dp(10), dp(10), dp(10), dp(10));
        u.setOnClickListener(v -> { view.undo(); syncButtons(); });
        undoIv = u;
        bar.addView(u);

        ImageView r = new ImageView(this);
        r.setImageBitmap(Icons.make(this, Icons.REDO, 0xFFF2F6F9, dp(24)));
        r.setPadding(dp(10), dp(10), dp(10), dp(10));
        r.setOnClickListener(v -> { view.redo(); syncButtons(); });
        redoIv = r;
        bar.addView(r);

        View sp = new View(this);
        bar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));

        bar.addView(iconBtn(Icons.TRASH, 0xFFF2F6F9, () ->
                new AlertDialog.Builder(this).setMessage("清空全部标注？")
                        .setPositiveButton("清空", (d, w) -> view.clearAll())
                        .setNegativeButton("取消", null).show()));
        bar.addView(iconBtn(Icons.SAVE, 0xFF38C6F4, this::save));
        return bar;
    }

    private View buildBottomBar() {
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0x8C000000);
        bottom.setPadding(dp(10), dp(10), dp(10), dp(16));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TOOL_ICONS.length; i++) {
            final int idx = i;
            FrameLayout wrap = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(46));
            lp.rightMargin = dp(8);
            wrap.setLayoutParams(lp);

            ImageView iv = new ImageView(this);
            iv.setImageBitmap(Icons.make(this, TOOL_ICONS[i], 0xFFC6D2DC, dp(24)));
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(24), dp(24));
            ilp.gravity = Gravity.CENTER;
            wrap.addView(iv, ilp);
            wrap.setOnClickListener(v -> selectTool(idx, true));
            toolViews[i] = wrap;
            tools.addView(wrap);
        }
        hs.addView(tools);
        bottom.addView(hs);

        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(0, dp(10), 0, 0);

        FrameLayout cur = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(52), dp(40));
        clp.rightMargin = dp(10);
        cur.setLayoutParams(clp);
        cur.setBackground(round(0xFF141A21, dp(12), dp(1), 0x1AFFFFFF));

        activeToolIcon = new ImageView(this);
        activeToolIcon.setImageBitmap(Icons.make(this, TOOL_ICONS[0], 0xFF38C6F4, dp(20)));
        FrameLayout.LayoutParams ailp = new FrameLayout.LayoutParams(dp(20), dp(20));
        ailp.leftMargin = dp(8);
        ailp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        cur.addView(activeToolIcon, ailp);

        TextView chev = new TextView(this);
        chev.setText("⌄");
        chev.setTextSize(11);
        chev.setTextColor(0xFF8A97A3);
        FrameLayout.LayoutParams chlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        chlp.rightMargin = dp(6);
        chev.setLayoutParams(chlp);
        cur.addView(chev);
        cur.setOnClickListener(v -> showToolList());
        row2.addView(cur);

        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(35);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                stroke = 0.002f + p / 100f * 0.016f;
                view.stroke = stroke;
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(34), 1);
        slp.leftMargin = dp(4);
        slp.rightMargin = dp(10);
        row2.addView(sb, slp);

        colorDot = new ImageView(this);
        colorDot.setBackground(dot(color));
        colorDot.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        colorDot.setOnClickListener(v -> showColorPicker());
        row2.addView(colorDot);

        bottom.addView(row2);
        return bottom;
    }

    private GradientDrawable dot(int c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        g.setStroke(dp(2), 0x66FFFFFF);
        return g;
    }

    private void showToolList() {
        new AlertDialog.Builder(this).setTitle("选择工具")
                .setItems(TOOL_NAMES, (d, w) -> selectTool(w, true)).show();
    }

    private void showColorPicker() {
        String[] names = {"天青蓝", "白", "红", "黄", "绿"};
        int[] cols = {0xFF38C6F4, 0xFFFFFFFF, 0xFFFF5D5D, 0xFFFFC93C, 0xFF7CF59B};
        new AlertDialog.Builder(this).setTitle("标注颜色")
                .setItems(names, (d, w) -> {
                    color = cols[w];
                    view.color = color;
                    colorDot.setBackground(dot(color));
                }).show();
    }

    private void selectTool(int idx, boolean toast) {
        view.tool = TOOL_TYPES[idx];
        view.boxTool = idx != 5;
        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("tool", idx).apply();          // 第 6 个是纯文字，其余文字框带框
        view.color = color;
        view.stroke = stroke;
        for (int i = 0; i < toolViews.length; i++) {
            boolean on = i == idx;
            toolViews[i].setBackground(on
                    ? round(0x2638C6F4, dp(12), dp(1), 0xFF38C6F4)
                    : round(0x14FFFFFF, dp(12), dp(1), 0x14FFFFFF));
        }
        activeToolIcon.setImageBitmap(Icons.make(this, TOOL_ICONS[idx], 0xFF38C6F4, dp(20)));
        if (toast) Toast.makeText(this, TOOL_NAMES[idx], Toast.LENGTH_SHORT).show();
    }

    private void syncButtons() {
        undoIv.setAlpha(view.canUndo() ? 1f : 0.3f);
        redoIv.setAlpha(view.canRedo() ? 1f : 0.3f);
    }

    private void save() {
        try {
            Store.write(photo.anno(), Anno.listToJson(view.annos()).toString());
            int[] tier = tierSize();
            Bitmap full = Store.decodeSampled(photo.file(), 4096);
            int w = full.getWidth(), h = full.getHeight();
            float s = Math.min(1f, (float) tier[1] / Math.max(w, h));
            Bitmap out = view.render(w, h);
            if (s < 1f) out = Bitmap.createScaledBitmap(out, Math.round(w * s), Math.round(h * s), true);
            File dir = new File(getFilesDir(), "pm/export");
            if (!dir.exists()) dir.mkdirs();
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, photo.id + ".jpg"))) {
                out.compress(Bitmap.CompressFormat.JPEG, tier[0], fo);
            }
            Export.save(this, out, "PM_" + photo.id + "_out.jpg", tier[0]);
            Toast.makeText(this, "已保存，并导出到相册 Pictures/PhotoMark", Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private int[] tierSize() {
        String t = getSharedPreferences("pm", MODE_PRIVATE).getString("tier", "mid");
        if (t.equals("high")) return new int[]{92, 4096};
        if (t.equals("low")) return new int[]{82, 1600};
        return new int[]{88, 2560};
    }

    @Override
    public void onChanged() { syncButtons(); }

    @Override
    public void onRequestText(Anno target) {
        EditText et = new EditText(this);
        et.setHint("输入文字");
        et.setTextColor(0xFF111111);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        new AlertDialog.Builder(this).setTitle("文字标注").setView(et)
                .setPositiveButton("确定", (d, w) -> {
                    target.text = et.getText().toString();
                    target.color = color;
                    target.stroke = stroke;
                    if (target.x2 - target.x1 < 0.16f) target.x2 = target.x1 + 0.28f;
                    if (target.y2 - target.y1 < 0.06f) target.y2 = target.y1 + 0.10f;
                    view.annos().add(target);
                    view.invalidate();
                })
                .setNegativeButton("取消", null).show();
    }
}
