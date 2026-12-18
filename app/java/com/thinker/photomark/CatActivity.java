package com.thinker.photomark;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 分类管理：拖动排序、重命名、删除、多选 */
public class CatActivity extends Activity {

    private LinearLayout list;
    private boolean multi;
    private final java.util.Set<String> checked = new java.util.HashSet<>();
    private ImageView topDelete;

    private final List<Store.Group> order = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    private static class Row {
        LinearLayout view;
        ImageView cb, pencil, del, handle;
        TextView name;
        int slot;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int c, float r, int sw, int sc) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c); g.setCornerRadius(r);
        if (sw > 0) g.setStroke(sw, sc);
        return g;
    }

    private ImageView topIcon(int icon, Runnable r) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.make(this, icon, 0xFFF2F6F9, dp(21)));
        iv.setPadding(dp(9), dp(9), dp(9), dp(9));
        iv.setOnClickListener(v -> r.run());
        return iv;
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
        top.setPadding(dp(12), dp(12), dp(10), dp(6));

        ImageView back = new ImageView(this);
        back.setImageBitmap(Icons.make(this, Icons.BACK, 0xFFF2F6F9, dp(22)));
        back.setPadding(dp(6), dp(6), dp(6), dp(6));
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("分类管理");
        title.setTextColor(0xFFF2F6F9);
        title.setTextSize(16);
        title.setPadding(dp(10), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        top.addView(topIcon(Icons.PLUS, this::promptNew));
        top.addView(topIcon(Icons.CHECK, () -> { multi = !multi; if (!multi) checked.clear(); render(); }));
        topDelete = topIcon(Icons.TRASH, this::batchDelete);
        top.addView(topDelete);
        root.addView(top);

        ScrollView sc = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(2), dp(14), dp(20));
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        setContentView(root);
        render();
    }

    private void render() {
        list.removeAllViews();
        rows.clear();
        order.clear();
        order.addAll(Store.groups());
        topDelete.setAlpha(multi && !checked.isEmpty() ? 1f : 0.35f);

        if (order.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有分组，点右上角 ＋ 新建");
            empty.setTextColor(0xFF8A97A3);
            empty.setTextSize(13);
            empty.setPadding(0, dp(24), 0, 0);
            list.addView(empty);
            return;
        }

        for (int i = 0; i < order.size(); i++) {
            Row r = new Row();
            r.slot = i;

            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(8), dp(12));
            row.setBackground(round(0xFF161B22, dp(14), dp(1), 0x1AFFFFFF));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);
            r.view = row;

            if (multi) {
                ImageView cb = new ImageView(this);
                cb.setPadding(dp(5), dp(5), dp(5), dp(5));
                LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(dp(23), dp(23));
                cblp.rightMargin = dp(12);
                cb.setLayoutParams(cblp);
                cb.setOnClickListener(v -> {
                    String id = order.get(r.slot).id;
                    if (checked.contains(id)) checked.remove(id); else checked.add(id);
                    render();
                });
                row.addView(cb);
                r.cb = cb;
            }

            ImageView handle = new ImageView(this);
            handle.setImageBitmap(Icons.make(this, Icons.DRAG, 0xFF5C6B78, dp(18)));
            handle.setPadding(dp(2), dp(6), dp(12), dp(6));
            row.addView(handle);
            r.handle = handle;
            attachDrag(r);

            TextView name = new TextView(this);
            name.setTextColor(0xFFF2F6F9);
            name.setTextSize(14);
            name.setSingleLine();
            name.setOnClickListener(v -> Toast.makeText(this, order.get(r.slot).name, Toast.LENGTH_SHORT).show());
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.name = name;

            ImageView pencil = new ImageView(this);
            pencil.setImageBitmap(Icons.make(this, Icons.PENCIL, 0xFF8A97A3, dp(18)));
            pencil.setPadding(dp(10), 0, dp(10), 0);
            pencil.setOnClickListener(v -> promptRename(order.get(r.slot)));
            row.addView(pencil);

            ImageView del = new ImageView(this);
            del.setImageBitmap(Icons.make(this, Icons.TRASH, 0xFF8A97A3, dp(18)));
            del.setPadding(dp(6), 0, dp(4), 0);
            del.setOnClickListener(v -> confirmDelete(order.get(r.slot)));
            row.addView(del);

            rows.add(r);
            list.addView(row);
        }
        bindAll();
    }

    private void bindAll() {
        for (Row r : rows) {
            if (r.slot >= order.size()) continue;
            String full = order.get(r.slot).name;
            r.name.setText(full.length() > 12 ? full.substring(0, 12) + "…" : full);
            if (r.cb != null) {
                boolean on = checked.contains(order.get(r.slot).id);
                GradientDrawable cir = new GradientDrawable();
                cir.setShape(GradientDrawable.OVAL);
                cir.setColor(on ? 0xFF38C6F4 : 0x00000000);
                cir.setStroke(dp(1.5f), on ? 0xFF38C6F4 : 0xFF54626F);
                r.cb.setBackground(cir);
                r.cb.setImageBitmap(on ? Icons.make(this, Icons.CHECK, 0xFF04202B, dp(13)) : null);
            }
        }
    }

    /** 只有左侧手柄能拖动排序 */
    private void attachDrag(final Row r) {
        r.handle.setOnTouchListener(new View.OnTouchListener() {
            float startY;
            float pitch;

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (multi || rows.size() < 2) return false;
                        startY = e.getRawY();
                        pitch = r.view.getHeight() + dp(8);
                        r.view.setElevation(dp(8));
                        r.view.setAlpha(0.96f);
                        r.view.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - startY;
                        r.view.setTranslationY(dy);
                        int shift = Math.round(dy / pitch);
                        int target = Math.max(0, Math.min(order.size() - 1, r.slot + shift));
                        if (target != r.slot) {
                            Store.Group moved = order.remove(r.slot);
                            order.add(target, moved);
                            startY = e.getRawY();
                            r.view.setTranslationY(0);
                            bindAll();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        r.view.setTranslationY(0);
                        r.view.setElevation(0);
                        r.view.setAlpha(1f);
                        // 落位后把顺序写回存储
                        List<Store.Group> saved = new ArrayList<>(order);
                        for (int i = 0; i < saved.size(); i++) saved.get(i).order = i;
                        Store.saveGroups(saved);
                        return true;
                    }
                }
                return false;
            }
        });
    }

    private void promptNew() {
        EditText et = new EditText(this);
        et.setHint("分组名，最多 30 字");
        et.setTextColor(0xFF111111);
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

    private void promptRename(final Store.Group g) {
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
                    for (String id : new java.util.ArrayList<>(checked)) Store.deleteGroup(id, false);
                    checked.clear(); render();
                })
                .setNeutralButton("连照片一起删", (d, w) -> {
                    for (String id : new java.util.ArrayList<>(checked)) Store.deleteGroup(id, true);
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
