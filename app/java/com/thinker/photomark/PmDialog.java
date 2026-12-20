package com.thinker.photomark;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 统一弹窗：深色卡片、圆角 18、按钮「取消 / 确定」 */
public class PmDialog {

    public interface OnPick { void on(int index); }

    private final Activity act;
    private String title, message;
    private final java.util.List<String> accentParts = new java.util.ArrayList<>();
    private boolean centerText = true;   // 标题/正文/操作行默认居中；输入框与勾选列表保持左对齐
    private boolean centerChoices;       // 勾选列表文字也居中（无勾选项时用）
    private String headerLabel;          // 列表上方的一行操作（如「＋ 新建分组」）
    private Runnable onHeader;
    private int maxRows;                 // 列表超过这么多行就滚动（0 = 不限）
    private String footerLabel;          // 列表最底部的一行操作（如「取消」）
    private Runnable onFooter;
    private boolean footerDanger = true; // 底部操作是否用危险红
    private String inputText, inputHint;
    private boolean danger;
    private String[] actions;     // 竖排操作
    private int actionDefault = 0;
    private String[] choices;     // 单选列表
    private int choiceSelected = -1;
    private String okText, cancelText;
    private boolean okOnly;
    private Runnable onOk, onCancel;
    private OnPick onAction, onChoice;

    private PmDialog(Activity a) { act = a; }

    public static PmDialog of(Activity a) { return new PmDialog(a); }

    public static PmDialog alert(Activity a, String title, String message) {
        PmDialog d = new PmDialog(a);
        d.title = title; d.message = message;
        return d;
    }

    public PmDialog msg(String m) { message = m; return this; }

    /** 只留一个确认按钮（结果回执用，不出现「取消」） */
    public PmDialog okOnly() { okOnly = true; return this; }

    /** 正文里这段文字用主题色高亮（文件名、金额、条数等关键信息），可多次调用 */
    public PmDialog accent(String part) {
        if (part != null && !part.isEmpty()) accentParts.add(part);
        return this;
    }

    /** 正文与选项行文字水平居中 */
    public PmDialog centerText() { centerText = true; return this; }

    /** 勾选列表文字居中（列表没有勾选项时用） */
    public PmDialog choicesCenter() { centerChoices = true; return this; }

    /** 列表最多显示 maxRows 行，超出的滚动选择 */
    public PmDialog limitRows(int n) { maxRows = n; return this; }

    /** 列表最底部加一行操作（默认红色），如「取消」 */
    public PmDialog footer(String label, Runnable cb) {
        footerLabel = label; onFooter = cb; return this;
    }

    /** 列表上方加一行主题色操作，如「＋ 新建分组」；该行下方带分割线 */
    public PmDialog header(String label, Runnable cb) {
        headerLabel = label; onHeader = cb; return this;
    }
    public PmDialog danger() { danger = true; return this; }
    public PmDialog ok(String t, Runnable r) { okText = t; onOk = r; return this; }
    public PmDialog cancel(String t, Runnable r) { cancelText = t; onCancel = r; return this; }

    public PmDialog input(String prefill, String hint) {
        inputText = prefill == null ? "" : prefill;
        inputHint = hint == null ? "" : hint;
        return this;
    }

    public PmDialog actions(String[] items, int def, OnPick cb) {
        actions = items; actionDefault = def; onAction = cb; return this;
    }

    public PmDialog choices(String[] items, int sel, OnPick cb) {
        choices = items; choiceSelected = sel; onChoice = cb; return this;
    }

    public EditText editView;

    public void show() {
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = build(dlg);
        dlg.setContentView(card);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.setDimAmount(0.62f);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setLayout(width(), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            if (editView != null) {
                // 带输入框时：显示即弹键盘
                w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
            }
        }
        dlg.show();
        if (editView != null) {
            final EditText et = editView;
            et.requestFocus();
            et.setSelection(et.getText().length());
            et.postDelayed(() -> {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) act.getSystemService(
                                android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }, 120);
        }
    }

    private int dp(float v) { return (int) (v * act.getResources().getDisplayMetrics().density); }

    private int width() {
        int sw = act.getResources().getDisplayMetrics().widthPixels;
        return Math.min(sw - dp(48), dp(340));
    }

    private GradientDrawable round(int color, float r, int sw, int sc) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(r);
        if (sw > 0) g.setStroke(sw, sc);
        return g;
    }

    private LinearLayout build(final Dialog dlg) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Theme.CARD, dp(18), dp(1), Theme.STROKE));
        card.setPadding(dp(22), dp(20), dp(22), dp(14));

        if (title != null) {
            TextView t = new TextView(act);
            t.setText(title);
            t.setTextSize(16);
            t.setTextColor(danger ? Theme.DANGER : Theme.TEXT);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            if (centerText) t.setGravity(Gravity.CENTER);
            card.addView(t);
        }
        if (message != null) {
            TextView m = new TextView(act);
            boolean painted = false;
            android.text.SpannableString ss = new android.text.SpannableString(message);
            for (String part : accentParts) {
                int from = 0;
                while (true) {
                    int i0 = message.indexOf(part, from);
                    if (i0 < 0) break;
                    ss.setSpan(new android.text.style.ForegroundColorSpan(Theme.ACCENT),
                            i0, i0 + part.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    from = i0 + part.length();
                    painted = true;
                }
            }
            m.setText(painted ? ss : message);
            m.setTextSize(13);
            m.setTextColor(Theme.TEXT2);
            m.setLineSpacing(dp(4), 1f);
            m.setPadding(0, dp(8), 0, 0);
            if (centerText) m.setGravity(Gravity.CENTER);
            card.addView(m);
        }
        if (inputText != null || inputHint != null) {
            EditText et = new EditText(act);
            et.setText(inputText == null ? "" : inputText);
            et.setHint(inputHint == null ? "" : inputHint);
            et.setHintTextColor(Theme.HINT);
            et.setTextColor(Theme.TEXT);
            et.setTextSize(15);
            et.setSingleLine(false);
            et.setBackground(round(Theme.BG, dp(12), dp(1), Theme.STROKE));
            et.setPadding(dp(12), dp(11), dp(40), dp(11));
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(14);

            // 输入框右侧的清除按钮：有内容才出现，点一下清空
            FrameLayout holder = new FrameLayout(act);
            holder.addView(et, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final TextView clear = new TextView(act);
            clear.setText("✕");
            clear.setTextSize(12);
            clear.setTextColor(Theme.HINT);
            clear.setGravity(Gravity.CENTER);
            clear.setBackground(round(Theme.CARD2, dp(11), 0, 0));
            clear.setVisibility(et.getText().length() > 0 ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(22), dp(22));
            clp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
            clp.rightMargin = dp(9);
            holder.addView(clear, clp);
            clear.setOnClickListener(v -> {
                et.setText("");
                et.requestFocus();
            });
            et.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                }
            });
            card.addView(holder, lp);
            editView = et;
        }
        if (actions != null) {
            for (int i = 0; i < actions.length; i++) {
                final int idx = i;
                boolean muted = actions[i].startsWith("~");
                boolean red = !muted && actions[i].startsWith("!");
                String txt = muted ? actions[i].substring(1)
                        : (red ? actions[i].substring(1) : actions[i]);
                TextView r = new TextView(act);
                r.setText(txt);
                r.setTextSize(14);
                boolean hot = !red && i == actionDefault;
                r.setTextColor(red ? Theme.DANGER : (muted ? Theme.TEXT2 : (hot ? Theme.ACCENT : Theme.TEXT)));
                r.setPadding(0, dp(14), 0, dp(14));
                if (centerText) r.setGravity(Gravity.CENTER);
                if (i > 0) {
                    View line = new View(act);
                    line.setBackgroundColor(Theme.STROKE_SOFT);
                    card.addView(line, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                }
                r.setOnClickListener(v -> {
                    dlg.dismiss();
                    if (onAction != null) onAction.on(idx);
                });
                card.addView(r);
            }
        }
        if (headerLabel != null) {
            TextView hd = new TextView(act);
            hd.setText(headerLabel);
            hd.setTextSize(14);
            hd.setTextColor(Theme.ACCENT);
            hd.setGravity(Gravity.CENTER);
            hd.setPadding(0, dp(14), 0, dp(14));
            hd.setOnClickListener(v -> { dlg.dismiss(); if (onHeader != null) onHeader.run(); });
            card.addView(hd);
            View hline = new View(act);            // 分割线在「新建分组」下面
            hline.setBackgroundColor(Theme.STROKE_SOFT);
            card.addView(hline, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }
        if (choices != null) {
            LinearLayout box = new LinearLayout(act);
            box.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < choices.length; i++) {
                final int idx = i;
                LinearLayout row = new LinearLayout(act);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(13), 0, dp(13));
                if (i > 0) {
                    View line = new View(act);
                    line.setBackgroundColor(Theme.STROKE_SOFT);
                    box.addView(line, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                }
                TextView t = new TextView(act);
                t.setText(choices[i]);
                t.setTextSize(14);
                t.setTextColor(i == choiceSelected ? Theme.ACCENT : Theme.TEXT);
                if (centerChoices) t.setGravity(Gravity.CENTER);
                row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                if (i == choiceSelected) {
                    android.widget.ImageView ck = new android.widget.ImageView(act);
                    ck.setImageBitmap(Icons.make(act, Icons.CHECK, Theme.ACCENT, dp(16)));
                    row.addView(ck);
                }
                row.setOnClickListener(v -> {
                    dlg.dismiss();
                    if (onChoice != null) onChoice.on(idx);
                });
                box.addView(row);
            }
            if (maxRows > 0 && choices.length > maxRows) {
                // 超过限定行数：固定高度 + 可滚动
                android.widget.ScrollView sv = new android.widget.ScrollView(act);
                sv.setVerticalScrollBarEnabled(true);
                sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
                sv.addView(box);
                card.addView(sv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(46) * maxRows));
            } else {
                card.addView(box);
            }
        }

        if (footerLabel != null) {
            View fline = new View(act);
            fline.setBackgroundColor(Theme.STROKE_SOFT);
            card.addView(fline, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
            TextView ft = new TextView(act);
            ft.setText(footerLabel);
            ft.setTextSize(15);
            ft.setTextColor(footerDanger ? Theme.DANGER : Theme.TEXT);
            ft.setGravity(Gravity.CENTER);
            ft.setPadding(0, dp(14), 0, dp(14));
            ft.setOnClickListener(v -> { dlg.dismiss(); if (onFooter != null) onFooter.run(); });
            card.addView(ft);
        }

        boolean hasButtons = (okText != null || onOk != null || inputHint != null || inputText != null
                || cancelText != null || onCancel != null);
        if (hasButtons) {
            View line = new View(act);
            line.setBackgroundColor(Theme.STROKE_SOFT);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            llp.topMargin = dp(14);
            card.addView(line, llp);

            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(12), 0, 0);

            String ct = cancelText == null ? "取消" : cancelText;
            TextView c = new TextView(act);
            c.setText(ct);
            c.setTextSize(15);
            c.setGravity(Gravity.CENTER);
            c.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            c.setTextColor(Theme.TEXT2);
            c.setBackground(round(Theme.CARD2, dp(12), dp(1), Theme.STROKE));
            c.setOnClickListener(v -> {
                dlg.dismiss();
                if (onCancel != null) onCancel.run();
            });
            if (!okOnly) {
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(44), 1);
                clp.rightMargin = dp(12);
                row.addView(c, clp);
            }

            TextView o = new TextView(act);
            o.setText(okText == null ? "确定" : okText);
            o.setTextSize(15);
            o.setGravity(Gravity.CENTER);
            o.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            o.setTextColor(Theme.ACCENT_INK);
            o.setBackground(round(danger ? Theme.DANGER : Theme.ACCENT, dp(12), 0, 0));
            o.setOnClickListener(v -> {
                if (onOk != null) onOk.run();
                dlg.dismiss();
            });
            row.addView(o, new LinearLayout.LayoutParams(0, dp(44), 1));
            card.addView(row);
        }
        return card;
    }
}
