package com.thinker.photomark;

import android.app.Activity;
import android.app.AlertDialog;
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

import java.util.List;

/** 分类管理：拖动排序、重命名、删除、多选 */
public class CatActivity extends Activity {

    private LinearLayout list;
    private boolean multi;
    private final java.util.Set<String> checked = new java.util.HashSet<>();
    private TextView topDelete;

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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0C0F14);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(14), dp(12), dp(8));

        TextView back = icon("←");
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("分类管理");
        title.setTextColor(0xFFF2F6F9);
        title.setTextSize(16);
        title.setPadding(dp(10), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView add = icon("＋");
        add.setOnClickListener(v -> promptNew());
        top.addView(add);

        TextView sel = icon("☑");
        sel.setOnClickListener(v -> { multi = !multi; if (!multi) checked.clear(); render(); });
        top.addView(sel);

        topDelete = icon("🗑");
        topDelete.setOnClickListener(v -> batchDelete());
        top.addView(topDelete);
        root.addView(top);

        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(4), dp(14), dp(20));
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        setContentView(root);
        render();
    }

    private TextView icon(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFF2F6F9);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        return t;
    }

    private void render() {
        list.removeAllViews();
        topDelete.setAlpha(multi && !checked.isEmpty() ? 1f : 0.35f);
        if (Store.groups().isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有分组，点右上角 ＋ 新建");
            empty.setTextColor(0xFF8A97A3);
            empty.setTextSize(13);
            empty.setPadding(0, dp(24), 0, 0);
            list.addView(empty);
            return;
        }
        for (Store.Group g : Store.groups()) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(8), dp(12));
            row.setBackground(round(0xFF161B22, dp(14), dp(1), 0x1AFFFFFF));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);

            if (multi) {
                TextView cb = new TextView(this);
                cb.setText(checked.contains(g.id) ? "☑" : "☐");
                cb.setTextColor(checked.contains(g.id) ? 0xFF38C6F4 : 0xFF8A97A3);
                cb.setTextSize(18);
                cb.setPadding(0, 0, dp(10), 0);
                cb.setOnClickListener(v -> {
                    if (checked.contains(g.id)) checked.remove(g.id); else checked.add(g.id);
                    render();
                });
                row.addView(cb);
            }

            TextView handle = new TextView(this);
            handle.setText("≡");
            handle.setTextColor(0xFF5C6B78);
            handle.setTextSize(16);
            handle.setPadding(0, 0, dp(12), 0);
            row.addView(handle);

            TextView name = new TextView(this);
            String nm = g.name.length() > 12 ? g.name.substring(0, 12) + "…" : g.name;
            name.setText(nm);
            name.setTextColor(0xFFF2F6F9);
            name.setTextSize(14);
            name.setSingleLine();
            name.setOnClickListener(v -> Toast.makeText(this, g.name, Toast.LENGTH_SHORT).show());
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            TextView pencil = new TextView(this);
            pencil.setText("✎");
            pencil.setTextSize(15);
            pencil.setTextColor(0xFF8A97A3);
            pencil.setPadding(dp(10), 0, dp(10), 0);
            pencil.setOnClickListener(v -> promptRename(g));
            row.addView(pencil);

            TextView del = new TextView(this);
            del.setText("🗑");
            del.setTextSize(15);
            del.setTextColor(0xFF8A97A3);
            del.setPadding(dp(6), 0, dp(4), 0);
            del.setOnClickListener(v -> confirmDelete(g));
            row.addView(del);

            list.addView(row);
        }
    }

    private void promptNew() {
        EditText et = new EditText(this);
        et.setHint("分组名，最多 30 字");
        et.setTextColor(0xFF111111);
        et.setMaxEms(30);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this).setTitle("新建分组").setView(et)
                .setPositiveButton("创建", (d, w) -> {
                    String s = et.getText().toString().trim();
                    if (s.isEmpty()) { Toast.makeText(this, "名称不能为空", Toast.LENGTH_SHORT).show(); return; }
                    if (s.length() > 30) s = s.substring(0, 30);
                    for (Store.Group g : Store.groups())
                        if (g.name.equals(s)) { Toast.makeText(this, "已有同名分组", Toast.LENGTH_SHORT).show(); return; }
                    Store.addGroup(s);
                    render();
                })
                .setNegativeButton("取消", null).show();
    }

    private void promptRename(Store.Group g) {
        EditText et = new EditText(this);
        et.setText(g.name);
        et.setSelection(g.name.length());
        et.setTextColor(0xFF111111);
        new AlertDialog.Builder(this).setTitle("重命名").setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    String s = et.getText().toString().trim();
                    if (s.isEmpty()) { Toast.makeText(this, "名称不能为空", Toast.LENGTH_SHORT).show(); return; }
                    if (s.length() > 30) s = s.substring(0, 30);
                    List<Store.Group> all = Store.groups();
                    for (Store.Group x : all)
                        if (x.name.equals(s) && !x.id.equals(g.id)) {
                            Toast.makeText(this, "已有同名分组", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    for (Store.Group x : all) if (x.id.equals(g.id)) x.name = s;
                    Store.saveGroups(all);
                    render();
                })
                .setNegativeButton("取消", null).show();
    }

    private void confirmDelete(final Store.Group g) {
        int cnt = 0;
        for (Store.Photo p : Store.photos()) if (p.groupId.equals(g.id)) cnt++;
        final int n = cnt;
        new AlertDialog.Builder(this)
                .setTitle("删除分组「" + g.name + "」")
                .setMessage("共 " + n + " 张照片")
                .setPositiveButton("仅删除分组", (d, w) -> { Store.deleteGroup(g.id, false); render(); })
                .setNeutralButton("同时删除照片", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("将删除 " + n + " 张照片，无法恢复。确定？")
                        .setPositiveButton("确定删除", (d2, w2) -> { Store.deleteGroup(g.id, true); render(); })
                        .setNegativeButton("取消", null).show())
                .setNegativeButton("取消", null).show();
    }

    private void batchDelete() {
        if (checked.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setMessage("删除选中的 " + checked.size() + " 个分组？")
                .setPositiveButton("仅删除分组", (d, w) -> {
                    for (String id : checked) Store.deleteGroup(id, false);
                    checked.clear(); render();
                })
                .setNeutralButton("连照片一起删", (d, w) -> {
                    for (String id : checked) Store.deleteGroup(id, true);
                    checked.clear(); render();
                })
                .setNegativeButton("取消", null).show();
    }

    @Override
    public void onBackPressed() {
        if (multi) { multi = false; checked.clear(); render(); return; }
        super.onBackPressed();
    }
}
