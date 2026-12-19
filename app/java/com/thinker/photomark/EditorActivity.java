package com.thinker.photomark;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class EditorActivity extends Activity implements AnnoView.Listener {

    private Store.Photo photo;
    private AnnoView view;
    private ImageView undoIv, redoIv, trashIv, toolIcon, colorDot;
    private SeekBar thick;
    private boolean syncingThick = false;
    private int color = Theme.ACCENT;
    private float stroke = 0.006f;
    private int toolIdx = 0;
    private boolean hadAnnos = false;    // 进来时工程里本来就有标注
    private static final int TRASH_ON = 0xFFD02A2A;    // 有标注：深红
    private static final int TRASH_OFF = 0xFF7A4A4A;   // 没标注：灰红
    private boolean trashOn;             // 删除键当前是否为“深红可点”态
    private boolean fresh;               // 刚拍/刚导入，还没在 App 或相册里出现过
    private boolean annoFileExisted;     // 进来时就有标注工程文件（存过档＝App 里的老照片）

    private static final int[] TOOL_ICONS = {Icons.T_TEXTBOX, Icons.T_ARROW, Icons.T_DIM,
            Icons.T_RECT, Icons.T_CIRCLE, Icons.T_TEXT, Icons.T_PEN, Icons.T_MOSAIC};
    private static final int[] TOOL_TYPES = {Anno.TEXT, Anno.ARROW, Anno.DIM,
            Anno.RECT, Anno.CIRCLE, Anno.TEXT, Anno.PEN, Anno.MOSAIC};
    private static final boolean[] TOOL_BOX = {true, true, true, true, true, false, true, true};
    private static final String[] TOOL_NAMES = {"文字标注", "箭头", "尺寸线", "矩形",
            "圆形", "文字", "画笔", "马赛克"};
    private static final int[] PALETTE = {0xFFFFFFFF, 0xFF0C0F14, 0xFF38C6F4, 0xFFFF5D5D,
            0xFFFF8A3D, 0xFFFFC93C, 0xFF7CF59B, 0xFF2ED3B7,
            0xFF4C8DFF, 0xFFA78BFA, 0xFFFF7AB6, 0xFF8A97A3};
    private int defLine = 0xFF0C0F14, defText = 0xFF0C0F14, defBg = 0xFFFFFFFF;
    // 纯文字（无框）默认：红框 + 白底 + 红字
    private int defLineU = 0xFFFF5D5D, defTextU = 0xFFFF5D5D, defBgU = 0xFFFFFFFF;
    /** 每种标注各自记一份“最后用过的颜色”，下次新建自动用它 */
    private final java.util.HashMap<Integer, Integer> toolColor = new java.util.HashMap<>();

    private int colorOf(int type) {
        Integer c = toolColor.get(type);
        if (c != null) return c;
        return type == Anno.TEXT ? defText : Theme.ACCENT;
    }

    private void rememberColor(int type, int c) {
        toolColor.put(type, c);
        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("color_" + type, c).apply();
    }

    private void loadToolColors() {
        android.content.SharedPreferences sp = getSharedPreferences("pm", MODE_PRIVATE);
        for (int t : new int[]{Anno.ARROW, Anno.DIM, Anno.RECT, Anno.CIRCLE,
                Anno.TEXT, Anno.PEN, Anno.MOSAIC}) {
            int def = t == Anno.TEXT ? defText : Theme.ACCENT;
            toolColor.put(t, sp.getInt("color_" + t, def));
        }
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int c, float r, int sw, int sc) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c); g.setCornerRadius(r);
        if (sw > 0) g.setStroke(sw, sc);
        return g;
    }

    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        Store.init(this);
        // 记住上次用的粗细与颜色
        android.content.SharedPreferences sp = getSharedPreferences("pm", MODE_PRIVATE);
        stroke = sp.getFloat("stroke", stroke);
        color = sp.getInt("color", color);
        defLine = sp.getInt("def_line", defLine);
        defText = sp.getInt("def_text", defText);
        defBg = sp.getInt("def_bg", defBg);
        defLineU = sp.getInt("def_lineu", defLineU);
        defTextU = sp.getInt("def_textu", defTextU);
        defBgU = sp.getInt("def_bgu", defBgU);
        defLineU = sp.getInt("def_lineu", defLineU);
        defBgU = sp.getInt("def_bgu", defBgU);
        loadToolColors();
        fresh = getIntent().getBooleanExtra("fresh", false);
        String id = getIntent().getStringExtra("id");
        for (Store.Photo p : Store.photos()) if (p.id.equals(id)) photo = p;
        if (photo == null) { finish(); return; }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        view = new AnnoView(this);
        view.listener = this;
        Bitmap bmp = Store.decodeSampled(photo.file(), 4096);   // 与原片同分辨率，双指放大才看得清
        view.setBitmap(bmp);
        try {
            if (photo.anno().exists()) view.setAnnos(Anno.listFromJson(Store.readAll(photo.anno())));
        } catch (Exception ignored) { }
        hadAnnos = !view.annos().isEmpty();
        annoFileExisted = photo.anno().exists();
        root.addView(view, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        bar.setBackgroundColor(Theme.BG);

        if (fresh) bar.addView(iconBtn(Icons.X, Theme.DANGER, this::cancelOrExit));
        else bar.addView(iconBtn(Icons.BACK, Theme.TEXT, this::cancelOrExit));

        ImageView u = new ImageView(this);
        u.setImageBitmap(Icons.make(this, Icons.UNDO, Theme.TEXT, dp(24)));
        u.setPadding(dp(10), dp(10), dp(10), dp(10));
        u.setOnClickListener(v -> { view.undo(); syncButtons(); });
        undoIv = u;
        bar.addView(u);

        ImageView r = new ImageView(this);
        r.setImageBitmap(Icons.make(this, Icons.REDO, Theme.TEXT, dp(24)));
        r.setPadding(dp(10), dp(10), dp(10), dp(10));
        r.setOnClickListener(v -> { view.redo(); syncButtons(); });
        redoIv = r;
        bar.addView(r);

        View sp = new View(this);
        bar.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));

        trashIv = new ImageView(this);
        trashIv.setImageBitmap(Icons.make(this, Icons.TRASH, TRASH_OFF, dp(24)));
        trashIv.setPadding(dp(10), dp(10), dp(10), dp(10));
        trashIv.setOnClickListener(v -> {
            // 删除只用于清除标注，绝不删 App 里的照片
            if (view.selected() != null) {
                view.deleteSelected();
                syncButtons();
                return;
            }
            if (view.annos().isEmpty()) return;      // 没标注＝不可点
            PmDialog.of(this).danger()
                    .msg("将清空本图所有标注，此操作可用撤销恢复。")
                    .ok("确定", () -> { view.clearAll(); syncButtons(); })
                    .cancel("取消", null)
                    .show();
        });
        bar.addView(trashIv);

        bar.addView(iconBtn(Icons.SAVE, Theme.ACCENT, this::save));
        return bar;
    }

    private View buildBottomBar() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Theme.BG);
        row.setPadding(dp(10), dp(10), dp(10), dp(16));

        FrameLayout cur = new FrameLayout(this);
        cur.setBackground(round(Theme.CARD2, dp(12), dp(1), Theme.STROKE));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(54), dp(42));
        clp.rightMargin = dp(10);

        toolIcon = new ImageView(this);
        toolIcon.setImageBitmap(Icons.make(this, TOOL_ICONS[0], Theme.ACCENT, dp(22)));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(22), dp(22));
        ilp.leftMargin = dp(9);
        ilp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        cur.addView(toolIcon, ilp);

        TextView chev = new TextView(this);
        chev.setText("⌄");
        chev.setTextSize(11);
        chev.setTextColor(Theme.TEXT2);
        FrameLayout.LayoutParams chlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        chlp.rightMargin = dp(7);
        chev.setLayoutParams(chlp);
        cur.addView(chev);
        cur.setOnClickListener(v -> showToolPanel());
        row.addView(cur, clp);

        thick = new SeekBar(this);
        thick.setMax(100);
        thick.setProgress(strokeToProgress(stroke));
        thick.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (syncingThick) return;
                stroke = 0.002f + p / 100f * 0.016f;
                view.stroke = stroke;
                Anno sel = view.selected();
                if (sel != null) {
                    sel.stroke = stroke;
                    view.invalidate();
                }
            }
            public void onStartTrackingTouch(SeekBar s) {
                if (view.selected() != null) view.pushUndo();   // 拖一次只压一帧撤销
            }
            public void onStopTrackingTouch(SeekBar s) {
                getSharedPreferences("pm", MODE_PRIVATE).edit().putFloat("stroke", stroke).apply();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(34), 1);
        slp.leftMargin = dp(4);
        slp.rightMargin = dp(10);
        row.addView(thick, slp);

        colorDot = new ImageView(this);
        colorDot.setBackground(dot(color));
        colorDot.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        colorDot.setOnClickListener(v -> showColorPicker());
        row.addView(colorDot);
        return row;
    }

    private GradientDrawable dot(int c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(c);
        g.setStroke(dp(2), Theme.STROKE);
        return g;
    }

    /** 底部弹出 8 工具面板 */
    private void showToolPanel() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(20));
        card.setBackground(round(Theme.CARD, dp(18), dp(1), Theme.STROKE));

        TextView t = new TextView(this);
        t.setText("工具");
        t.setTextSize(12);
        t.setTextColor(Theme.TEXT2);
        t.setPadding(dp(2), 0, 0, dp(12));
        card.addView(t);

        for (int rowI = 0; rowI < 2; rowI++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 4; col++) {
                final int idx = rowI * 4 + col;
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1);
                lp.rightMargin = col < 3 ? dp(8) : 0;
                cell.setLayoutParams(lp);
                boolean on = idx == toolIdx;
                cell.setBackground(on ? round(Theme.ACCENT_SOFT, dp(14), dp(1), Theme.ACCENT)
                        : round(Theme.STROKE_SOFT, dp(14), dp(1), Theme.STROKE_SOFT));

                ImageView iv = new ImageView(this);
                iv.setImageBitmap(Icons.make(this, TOOL_ICONS[idx],
                        on ? Theme.ACCENT : Theme.TEXT3, dp(24)));
                FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(24), dp(24));
                ilp.gravity = Gravity.CENTER;
                cell.addView(iv, ilp);

                TextView nm = new TextView(this);
                nm.setText(TOOL_NAMES[idx]);
                nm.setTextSize(9);
                nm.setTextColor(on ? Theme.ACCENT : Theme.TEXT2);
                FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                nlp.bottomMargin = dp(5);
                cell.addView(nm, nlp);

                cell.setOnClickListener(v -> { selectTool(idx, true); dlg.dismiss(); });
                row.addView(cell);
            }
            if (rowI == 0) {
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(8);
                card.addView(row, rlp);
            } else {
                card.addView(row);
            }
        }

        dlg.setContentView(card);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setDimAmount(0.5f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(getResources().getDisplayMetrics().widthPixels - dp(32),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        dlg.show();
    }


    /** which: 0=箭头边框 1=文字 2=背景；把颜色落到“看得见的那一个”文字标注上 */
    private void applyTextColor(int which, int c) {
        Anno t = view.selected() != null && view.selected().type == Anno.TEXT ? view.selected() : null;
        if (t == null) t = view.activeAnno() != null && view.activeAnno().type == Anno.TEXT
                ? view.activeAnno() : null;
        if (t == null) {
            java.util.List<Anno> list = view.annos();
            for (int i = list.size() - 1; i >= 0; i--) {
                if (list.get(i).type == Anno.TEXT) { t = list.get(i); break; }
            }
        }
        if (t == null) return;
        if (which == 0) t.lineColor = c;
        else if (which == 1) t.textColor = c;
        else t.bgColor = c;
        view.invalidate();
    }

    /** 颜色面板：色块显示，文字标注分箭头/边框、文字、背景三项，底部「确定」 */
    private void showColorPicker() {
        final Anno sel = view.selected();
        final boolean textMode = sel != null ? sel.type == Anno.TEXT
                : TOOL_TYPES[toolIdx] == Anno.TEXT;
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(14));
        card.setBackground(round(Theme.CARD, dp(18), dp(1), Theme.STROKE));

        final boolean[] pushed = {false};
        final boolean unboxedText = sel != null ? (sel.type == Anno.TEXT && !sel.box)
                : (TOOL_TYPES[toolIdx] == Anno.TEXT && !TOOL_BOX[toolIdx]);
        if (unboxedText) {
            final Anno tgt = sel != null && sel.type == Anno.TEXT ? sel : null;
            addColorRow(card, "边框",
                    tgt != null ? tgt.lineColor : defLineU, c -> {
                        if (!pushed[0] && tgt != null) { view.pushUndo(); pushed[0] = true; }
                        defLineU = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_lineu", c).apply();
                        view.textLine = c;
                        if (tgt != null) { tgt.lineColor = c; view.invalidate(); }
                    });
            addColorRow(card, "文字",
                    tgt != null ? tgt.textCol() : defText, c -> {
                        if (!pushed[0] && tgt != null) { view.pushUndo(); pushed[0] = true; }
                        defText = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_text", c).apply();
                        rememberColor(Anno.TEXT, c);
                        view.textColor = c;
                        colorDot.setBackground(dot(c));
                        if (tgt != null) { tgt.textColor = c; view.invalidate(); }
                    });
            addColorRow(card, "背景",
                    tgt != null ? tgt.bg() : defBgU, c -> {
                        if (!pushed[0] && tgt != null) { view.pushUndo(); pushed[0] = true; }
                        defBgU = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_bgu", c).apply();
                        view.textBg = c;
                        if (tgt != null) { tgt.bgColor = c; view.invalidate(); }
                    });
        } else if (textMode) {
            // 文字标注：箭头与边框 / 文字 / 背景 三行（每行都是单行可滑动色板）
            final Anno tgt = sel != null && sel.type == Anno.TEXT ? sel : null;
            addColorRow(card, "箭头与边框",
                    tgt != null && tgt.lineColor != 0 ? tgt.lineColor : defLine, c -> {
                        if (!pushed[0]) { view.pushUndo(); pushed[0] = true; }
                        defLine = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_line", c).apply();
                        view.textLine = c;
                        if (tgt != null) { tgt.lineColor = c; view.invalidate(); }
                        applyTextColor(0, c);
                    });
            addColorRow(card, "文字",
                    tgt != null ? tgt.textCol() : defText, c -> {
                        if (!pushed[0]) { view.pushUndo(); pushed[0] = true; }
                        defText = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_text", c).apply();
                        rememberColor(Anno.TEXT, c);
                        view.textColor = c;
                        colorDot.setBackground(dot(c));
                        if (tgt != null) { tgt.textColor = c; view.invalidate(); }
                        applyTextColor(1, c);
                    });
            addColorRow(card, "背景",
                    tgt != null ? tgt.bg() : defBg, c -> {
                        if (!pushed[0]) { view.pushUndo(); pushed[0] = true; }
                        defBg = c;
                        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("def_bg", c).apply();
                        view.textBg = c;
                        if (tgt != null) { tgt.bgColor = c; view.invalidate(); }
                        applyTextColor(2, c);
                    });
        } else {
            final int tType = sel != null && sel.type != Anno.TEXT ? sel.type : TOOL_TYPES[toolIdx];
            addColorRow(card, "", sel != null && sel.type != Anno.TEXT ? sel.color : color, c -> {
                color = c;
                rememberColor(tType, c);
                view.color = color;
                colorDot.setBackground(dot(color));
                if (sel != null && sel.type != Anno.TEXT) {
                    if (!pushed[0]) { view.pushUndo(); pushed[0] = true; }
                    sel.color = c;
                    view.invalidate();
                }
            });
        }

        TextView done = new TextView(this);
        done.setText("确定");
        done.setTextSize(15);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(Theme.BG);
        done.setBackground(round(Theme.ACCENT, dp(12), 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        dlp.topMargin = dp(16);
        card.addView(done, dlp);
        done.setOnClickListener(v -> dlg.dismiss());

        dlg.setContentView(card);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setDimAmount(0.5f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(getResources().getDisplayMetrics().widthPixels - dp(32),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        dlg.show();
    }

    private void addColorRow(LinearLayout card, String label, final int current,
                             final java.util.function.IntConsumer pick) {
        if (!label.isEmpty()) {
            TextView t = new TextView(this);
            t.setText(label);
            t.setTextSize(12);
            t.setTextColor(Theme.TEXT2);
            t.setPadding(dp(2), dp(12), 0, dp(8));
            card.addView(t);
        }
        // 只占一行：色块横向排开，一行放不下就左右滑动
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFillViewport(true);
        hs.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);
        card.addView(hs);

        final java.util.List<View> cells = new java.util.ArrayList<>();
        for (int i = 0; i < PALETTE.length; i++) {
            final int col = PALETTE[i];
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(46));
            cell.setLayoutParams(lp);
            cell.setBackground(col == current ? round(Theme.ACCENT_SOFT, dp(10), dp(2), Theme.ACCENT)
                    : round(0x00FFFFFF, dp(10), 0, 0));
            View sw = new View(this);
            sw.setBackground(dot(col));
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(28), dp(28));
            slp.gravity = Gravity.CENTER;
            cell.addView(sw, slp);
            final java.util.List<View> all = cells;
            cell.setOnClickListener(v -> {
                pick.accept(col);
                for (int k = 0; k < all.size(); k++) {
                    all.get(k).setBackground(PALETTE[k] == col
                            ? round(Theme.ACCENT_SOFT, dp(10), dp(2), Theme.ACCENT)
                            : round(0x00FFFFFF, dp(10), 0, 0));
                }
            });
            cells.add(cell);
            row.addView(cell);
        }
    }

    /** 一条标注都没有：不落盘、不导相册，连原图一起从 App 里删掉 */
    /** 只有“刚拍/刚导入、从没存过档、现在也没标注”的才允许整张丢弃 */
    private boolean canDiscard() {
        return view.annos().isEmpty() && !hadAnnos && !annoFileExisted;
    }

    private void discard() {
        Store.deletePhoto(photo);
        PmToast.show(this, "已取消，未保存");
        finish();
    }

    /**
     * 新建照片（拍照/导入）：红叉＝取消，App 与相册都不留。
     * 已有项目照片：直接返回，不写标注、不导相册，照片仍留在 App 里。
     */
    private void cancelOrExit() {
        if (fresh) discard();
        else finish();
    }

    @Override
    public void onBackPressed() { cancelOrExit(); }

    private void selectTool(int idx, boolean toast) {
        toolIdx = idx;
        color = colorOf(TOOL_TYPES[idx]);
        view.tool = TOOL_TYPES[idx];
        view.boxTool = TOOL_BOX[idx];
        view.textBoxTool = TOOL_BOX[idx];
        view.color = color;
        view.stroke = stroke;
        // 无框「文字」默认白字，带框「文字标注」用设定三色
        view.textLine = TOOL_BOX[idx] ? defLine : defLineU;
        view.textColor = colorOf(Anno.TEXT);
        view.textBg = TOOL_BOX[idx] ? defBg : defBgU;
        getSharedPreferences("pm", MODE_PRIVATE).edit().putInt("tool", idx).apply();
        if (colorDot != null) colorDot.setBackground(dot(colorOf(TOOL_TYPES[idx])));
        toolIcon.setImageBitmap(Icons.make(this, TOOL_ICONS[idx], Theme.ACCENT, dp(22)));
        if (toast) PmToast.show(this, TOOL_NAMES[idx]);
    }

    private int strokeToProgress(float v) {
        int p = Math.round((v - 0.002f) / 0.016f * 100f);
        return Math.max(0, Math.min(100, p));
    }

    private void syncThick() {
        Anno sel = view.selected();
        if (sel == null) return;
        syncingThick = true;
        thick.setProgress(strokeToProgress(sel.stroke));
        syncingThick = false;
        stroke = sel.stroke;
    }

    /** 右下角颜色圆点＝当前选中标注的颜色（没选中就是当前工具的颜色） */
    private void syncColorDot() {
        if (colorDot == null || view == null) return;
        Anno sel = view.selected();
        int c;
        if (sel != null) c = sel.type == Anno.TEXT ? sel.textCol() : sel.color;
        else c = colorOf(TOOL_TYPES[toolIdx]);
        colorDot.setBackground(dot(c));
    }

    private void syncButtons() {
        syncColorDot();
        undoIv.setAlpha(view.canUndo() ? 1f : 0.3f);
        redoIv.setAlpha(view.canRedo() ? 1f : 0.3f);
        boolean canTrash = view.selected() != null || !view.annos().isEmpty();
        trashIv.setAlpha(canTrash ? 1f : 0.3f);
        trashIv.setEnabled(canTrash);
        trashIv.setClickable(canTrash);
        // 有标注＝深红可点，没标注＝淡掉
        if (trashOn != canTrash) {
            trashOn = canTrash;
            trashIv.setImageBitmap(Icons.make(this, Icons.TRASH,
                    canTrash ? TRASH_ON : TRASH_OFF, dp(24)));
        }
    }

    private void save() {
        try {
            Store.write(photo.anno(), Anno.listToJson(view.annos()).toString());
            int[] tier = tierSize();
            Bitmap full = Store.decodeSampled(photo.file(), 4096);
            if (full == null) throw new Exception("原图读不出来");
            int w = full.getWidth(), h = full.getHeight();
            float s = Math.min(1f, (float) tier[1] / Math.max(w, h));
            Bitmap out = view.render(w, h);
            // 渲染结果是整幅黑而原图不黑 → 底图没画进去，别把坏图存下来
            if (Store.nearlyBlack(out) && !Store.nearlyBlack(full)) {
                throw new Exception("渲染结果为空（整幅发黑），已取消保存，请重新进入编辑页再试");
            }
            if (s < 1f) out = Bitmap.createScaledBitmap(out, Math.round(w * s), Math.round(h * s), true);
            File dir = new File(getFilesDir(), "pm/export");
            if (!dir.exists()) dir.mkdirs();
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, photo.id + ".jpg"))) {
                out.compress(Bitmap.CompressFormat.JPEG, tier[0], fo);
            }
            // 首页缩略图缓存：直接存成品，进 App 不用再渲染一遍
            try {
                float ts = Store.THUMB_SIDE / (float) Math.max(out.getWidth(), out.getHeight());
                Bitmap th = out;
                if (ts < 1f) {
                    th = Bitmap.createScaledBitmap(out,
                            Math.max(1, Math.round(out.getWidth() * ts)),
                            Math.max(1, Math.round(out.getHeight() * ts)), true);
                }
                Store.putThumb(photo.id, th);
                if (th != out) th.recycle();
                Store.markThumbDirty(photo.id);
            } catch (Exception ignored) { }
            boolean toGallery = getSharedPreferences("pm", MODE_PRIVATE)
                    .getBoolean("save_gallery", true);
            if (toGallery) {
                Export.save(this, out, "PM_" + photo.id + "_out.jpg", tier[0]);
                PmToast.show(this, "已保存，并导出到相册 Pictures/PhotoMark", Toast.LENGTH_LONG);
            } else {
                PmToast.show(this, "已保存到 App 内（未写入相册）", Toast.LENGTH_LONG);
            }
            finish();
        } catch (Exception e) {
            PmToast.show(this, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG);
        }
    }

    private int[] tierSize() {
        String t = getSharedPreferences("pm", MODE_PRIVATE).getString("tier", "mid");
        if (t.equals("high")) return new int[]{96, 4096};
        if (t.equals("low")) return new int[]{82, 1600};
        return new int[]{88, 2560};
    }

    @Override
    public void onChanged() { syncButtons(); }

    @Override
    public void onSelectionChanged(boolean has) { syncButtons(); syncThick(); }

    @Override
    public void onRequestValue(final Anno target) {
        final PmDialog[] holder = new PmDialog[1];
        holder[0] = PmDialog.of(this)
                .input(target.value == null ? "" : target.value, "请输入数值，如 120")
                .ok("确定", () -> {
                    String v = holder[0].editView == null ? "" : holder[0].editView.getText().toString().trim();
                    view.pushUndo();
                    target.value = v;
                    view.invalidate();
                    syncButtons();
                })
                .cancel("取消", null);
        holder[0].show();
    }

    @Override
    public void onRequestText(final Anno target, final boolean edit) {
        final PmDialog[] holder = new PmDialog[1];
        final boolean creating = !edit;
        holder[0] = PmDialog.of(this)
                .input(edit ? target.text : "", "输入文字，可换行")
                .ok("确定", () -> {
                    String s = holder[0].editView == null ? "" : holder[0].editView.getText().toString();
                    if (s.trim().isEmpty()) return;
                    if (creating) {
                        target.text = s;
                        target.stroke = stroke;
                        if (target.lineColor == 0 && target.textColor == 0 && target.bgColor == 0) {
                            if (target.box) {
                                target.lineColor = defLine;
                                target.textColor = defText;
                                target.bgColor = defBg;
                            } else {
                                target.lineColor = defLineU;
                                target.textColor = defTextU;
                                target.bgColor = defBgU;
                            }
                        }
                        view.pushUndo();
                        view.annos().add(target);
                    } else {
                        view.pushUndo();
                        target.text = s;
                    }
                    view.invalidate();
                    syncButtons();      // 新建标注后删除键要立刻变深红
                })
                .cancel("取消", null);
        holder[0].show();
    }
}
