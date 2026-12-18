package com.thinker.photomark;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class EditorActivity extends Activity implements AnnoView.Listener {

    private Store.Photo photo;
    private AnnoView view;
    private TextView undoBtn, redoBtn;
    private int tool = Anno.ARROW;
    private int color = 0xFF38C6F4;
    private float stroke = 0.006f;
    private TextView[] toolViews = new TextView[8];

    private static final String[] TOOL_NAMES = {"箭头", "尺寸", "矩形", "圆形", "文字框", "文字", "画笔", "马赛克"};
    private static final int[] TOOL_TYPES = {Anno.ARROW, Anno.DIM, Anno.RECT, Anno.CIRCLE,
            Anno.TEXT, Anno.TEXT, Anno.PEN, Anno.MOSAIC};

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
            if (photo.anno().exists()) {
                view.setAnnos(Anno.listFromJson(Store.readAll(photo.anno())));
            }
        } catch (Exception ignored) { }
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶部栏
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(12), dp(6), dp(6));
        top.setBackgroundColor(0x99000000);
        top.addView(iconBtn("←", this::finish));
        undoBtn = iconBtn("↶", () -> { view.undo(); syncButtons(); });
        redoBtn = iconBtn("↷", () -> { view.redo(); syncButtons(); });
        top.addView(undoBtn);
        top.addView(redoBtn);
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(iconBtn("清空", () -> {
            new AlertDialog.Builder(this).setMessage("清空全部标注？")
                    .setPositiveButton("清空", (d, w) -> view.clearAll())
                    .setNegativeButton("取消", null).show();
        }));
        top.addView(iconBtn("保存", this::save));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        root.addView(top, tlp);

        // 底部工具区
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0x99000000);
        bottom.setPadding(dp(10), dp(8), dp(10), dp(14));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TOOL_NAMES.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(TOOL_NAMES[i]);
            t.setTextSize(12);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(12), dp(9), dp(12), dp(9));
            t.setTextColor(0xFFC6D2DC);
            t.setBackground(round(0xFF1B222B, dp(12), dp(1), 0x1AFFFFFF));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            t.setLayoutParams(lp);
            t.setOnClickListener(v -> selectTool(idx));
            toolViews[i] = t;
            tools.addView(t);
        }
        hs.addView(tools);
        bottom.addView(hs);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(0, dp(10), 0, 0);

        String[] colors = {"#38C6F4", "#FFFFFF", "#FF5D5D", "#FFC93C", "#7CF59B"};
        for (String cs : colors) {
            View dot = new View(this);
            int c = Color.parseColor(cs);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            g.setStroke(dp(2), 0x66FFFFFF);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.rightMargin = dp(10);
            dot.setLayoutParams(lp);
            dot.setOnClickListener(v -> color = c);
            row2.addView(dot);
        }

        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(35);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                stroke = 0.002f + p / 100f * 0.016f;
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(34), 1);
        slp.leftMargin = dp(6);
        row2.addView(sb, slp);
        bottom.addView(row2);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);

        setContentView(root);
        selectTool(0);
        syncButtons();
    }

    private TextView iconBtn(String txt, Runnable r) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextColor(0xFFF2F6F9);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private void selectTool(int idx) {
        tool = TOOL_TYPES[idx];
        view.tool = tool;
        view.color = color;
        view.stroke = stroke;
        for (int i = 0; i < toolViews.length; i++) {
            boolean on = i == idx;
            toolViews[i].setTextColor(on ? 0xFF05222E : 0xFFC6D2DC);
            toolViews[i].setBackground(round(on ? 0xFF38C6F4 : 0xFF1B222B, dp(12),
                    dp(1), on ? 0x00000000 : 0x1AFFFFFF));
        }
    }

    private void syncButtons() {
        undoBtn.setAlpha(view.canUndo() ? 1f : 0.35f);
        redoBtn.setAlpha(view.canRedo() ? 1f : 0.35f);
    }

    private void save() {
        try {
            String json = Anno.listToJson(view.annos()).toString();
            Store.write(photo.anno(), json);
            int[] tier = tierSize();
            Bitmap full = Store.decodeSampled(photo.file(), 4096);
            int w = full.getWidth(), h = full.getHeight();
            float s = Math.min(1f, (float) tier[1] / Math.max(w, h));
            Bitmap out = view.render(w, h);
            if (s < 1f) {
                out = Bitmap.createScaledBitmap(out, Math.round(w * s), Math.round(h * s), true);
            }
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

    /** {质量, 长边} */
    private int[] tierSize() {
        SharedPreferences sp = getSharedPreferences("pm", MODE_PRIVATE);
        String t = sp.getString("tier", "mid");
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
