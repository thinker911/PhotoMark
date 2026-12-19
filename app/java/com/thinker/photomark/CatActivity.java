package com.thinker.photomark;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 分类管理：拖动排序、重命名、删除、多选 */
public class CatActivity extends Activity {

    private LinearLayout list;
    private ScrollView sc;
    private boolean multi;
    private ImageView addIcon;      // 非多选＝＋新建；多选＝全选
    private final java.util.Set<String> checked = new java.util.HashSet<>();
    private ImageView topDelete;
    private ImageView multiIcon;

    private final List<Store.Group> order = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    private static class Row {
        LinearLayout view;
        ImageView cb, pencil, del, handle;
        TextView name;
        int slot;
        int dragBase;   // 拖动开始时这一行所在的子 View 座位
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int c, float r, int sw, int sc) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c); g.setCornerRadius(r);
        if (sw > 0) g.setStroke(sw, sc);
        return g;
    }

    /** 批量删除图标：有勾选实红，无勾选浅红 */
    private void syncTopDelete() {
        if (topDelete == null) return;
        topDelete.setImageBitmap(Icons.make(this, Icons.TRASH,
                checked.isEmpty() ? 0x8CFF5D5D : Theme.DANGER, dp(21)));
    }

    /** 顶栏最右前那个图标：多选时是全选，否则是新建 */
    private void syncAddIcon() {
        if (addIcon == null) return;
        if (multi) {
            // 多选态下这一格是「全选」：默认跟标题同色，全选完成后变主题色
            boolean all = !order.isEmpty() && checked.size() >= order.size();
            addIcon.setImageBitmap(Icons.make(this, Icons.CHECK_ALL,
                    all ? Theme.ACCENT : Theme.TEXT, dp(21)));
        } else {
            addIcon.setImageBitmap(Icons.make(this, Icons.PLUS, Theme.ACCENT, dp(21)));
        }
    }

    /** 全选 / 取消全选 */
    private void toggleAll() {
        if (order.isEmpty()) return;
        if (checked.size() >= order.size()) checked.clear();
        else for (Store.Group g : order) checked.add(g.id);
        render();
    }

    /** 多选图标：常态空心圆，进入多选后描边变天青 */
    private void syncMultiIcon() {
        if (multiIcon == null) return;
        // 只有「全选」时才用主题色，平时跟标题一样是常规文字色
        boolean all = multi && !order.isEmpty() && checked.size() >= order.size();
        multiIcon.setImageBitmap(Icons.make(this, Icons.CIRCLE,
                all ? Theme.ACCENT : Theme.TEXT, dp(21)));
    }

    private ImageView topIcon(int icon, Runnable r) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.make(this, icon, Theme.TEXT, dp(21)));
        iv.setPadding(dp(9), dp(9), dp(9), dp(9));
        iv.setOnClickListener(v -> r.run());
        return iv;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        Store.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(12), dp(10), dp(6));

        ImageView back = new ImageView(this);
        back.setImageBitmap(Icons.make(this, Icons.BACK, Theme.ACCENT, dp(22)));
        back.setPadding(dp(6), dp(6), dp(6), dp(6));
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("分组管理");
        title.setTextColor(Theme.TEXT);
        title.setTextSize(16);
        title.setPadding(dp(10), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        addIcon = topIcon(Icons.PLUS, this::promptNew);
        // 多选态下这个位置变成「全选」，点了全选/取消全选
        addIcon.setOnClickListener(v -> {
            if (multi) toggleAll();
            else promptNew();
        });
        top.addView(addIcon);
        multiIcon = topIcon(Icons.CIRCLE, () -> {
            multi = !multi;
            if (!multi) checked.clear();
            render();
        });
        top.addView(multiIcon);
        syncMultiIcon();
        topDelete = new ImageView(this);
        topDelete.setPadding(dp(9), dp(9), dp(9), dp(9));
        topDelete.setOnClickListener(v -> batchDelete());
        syncTopDelete();
        top.addView(topDelete);
        root.addView(top);

        sc = new ScrollView(this);
        // 多选态：双指同时在屏幕上滑动，滑过的分组直接勾上（双向、可边滑边滚）
        sc.setOnTouchListener((v, ev) -> {
            if (!multi) return false;
            int n = ev.getPointerCount();
            if (n < 2) return false;
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_POINTER_DOWN:
                case android.view.MotionEvent.ACTION_MOVE:
                    for (int i = 0; i < n; i++) markRowAt(ev.getX(i), ev.getY(i));
                    startEdgeScroll(ev.getY(0));
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                case android.view.MotionEvent.ACTION_POINTER_UP:
                    stopEdgeScroll();
                    break;
                default:
                    break;
            }
            return false;      // 不拦截，ScrollView 自己的滚动照旧
        });
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(2), dp(14), dp(20));
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        setContentView(root);
        render();
    }

    /** 双指滑过时：把某个触点所在行的分组勾上（坐标是 ScrollView 内的坐标） */
    private void markRowAt(float x, float y) {
        float listY = y + sc.getScrollY() - list.getTop();
        for (Row r : rows) {
            if (r.view == null || r.slot >= order.size()) continue;
            if (listY >= r.view.getTop() && listY <= r.view.getBottom()) {
                String id = order.get(r.slot).id;
                if (!checked.contains(id)) {
                    checked.add(id);
                    bindAll();
                    syncTopDelete();
                    syncAddIcon();
                    syncMultiIcon();
                    try { r.view.performHapticFeedback(
                            android.view.HapticFeedbackConstants.CLOCK_TICK); } catch (Throwable ignored) { }
                }
                return;
            }
        }
    }

    // ---- 双指滑选时的边缘自动滚动：停在下边界就一直滚，不设条数上限 ----
    private final android.os.Handler edgeHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private int edgeDy = 0;
    private boolean edgeRunning = false;
    private final Runnable edgeTick = new Runnable() {
        public void run() {
            if (!edgeRunning || edgeDy == 0) { edgeRunning = false; return; }
            sc.scrollBy(0, edgeDy);
            edgeHandler.postDelayed(this, 16);
        }
    };

    /** y 落在上/下感应区就按距离给一个滚动速度，并持续滚；离开感应区就停 */
    private void startEdgeScroll(float y) {
        int h = sc.getHeight();
        float edge = dp(72);
        if (h <= 0) { stopEdgeScroll(); return; }
        if (y < edge) edgeDy = -(int) ((edge - y) * 0.30f + 3);
        else if (y > h - edge) edgeDy = (int) ((y - (h - edge)) * 0.30f + 3);
        else { stopEdgeScroll(); return; }
        if (!edgeRunning) { edgeRunning = true; edgeHandler.post(edgeTick); }
    }

    private void stopEdgeScroll() {
        edgeRunning = false;
        edgeDy = 0;
        edgeHandler.removeCallbacks(edgeTick);
    }

    private void render() {
        list.removeAllViews();
        rows.clear();
        order.clear();
        order.addAll(Store.groups());
        syncTopDelete();
        syncMultiIcon();
        syncAddIcon();

        if (order.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有分组，点右上角 ＋ 新建");
            empty.setTextColor(Theme.TEXT2);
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
            row.setBackground(round(Theme.CARD, dp(14), dp(1), Theme.STROKE));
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
            handle.setImageBitmap(Icons.make(this, Icons.DRAG, Theme.HINT, dp(18)));
            handle.setPadding(dp(8), dp(6), dp(16), dp(6));
            row.addView(handle);
            r.handle = handle;
            // 手柄贴着屏幕左缘，系统「返回手势」容易把它抢走；申请把这块排除在手势区外
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                handle.addOnLayoutChangeListener((vv, l, t, rr2, bb, ol, ot, orr, ob) -> {
                    java.util.List<android.graphics.Rect> ex = new java.util.ArrayList<>();
                    ex.add(new android.graphics.Rect(0, 0, vv.getWidth() + dp(10), vv.getHeight()));
                    try { vv.setSystemGestureExclusionRects(ex); } catch (Exception ignored) { }
                });
            }
            attachDrag(r);

            TextView name = new TextView(this);
            name.setTextColor(Theme.TEXT);
            name.setTextSize(14);
            name.setSingleLine();
            name.setOnClickListener(v -> {
                if (multi) {
                    String id = order.get(r.slot).id;
                    if (checked.contains(id)) checked.remove(id); else checked.add(id);
                    render();
                } else {
                    PmToast.show(this, order.get(r.slot).name);
                }
            });
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            // 铅笔图标本身左右各 10dp 内边距，这里再补 2dp，让"文字→铅笔"的间距
            // 等于右侧"垃圾桶→卡片边"的间距（卡片内边距 8 + 图标内边距 4 = 12dp）
            nlp.rightMargin = dp(2);
            row.addView(name, nlp);
            r.name = name;

            ImageView pencil = new ImageView(this);
            pencil.setImageBitmap(Icons.make(this, Icons.PENCIL, Theme.TEXT2, dp(18)));
            pencil.setPadding(dp(10), 0, dp(10), 0);
            pencil.setOnClickListener(v -> promptRename(order.get(r.slot)));
            row.addView(pencil);

            ImageView del = new ImageView(this);
            del.setImageBitmap(Icons.make(this, Icons.TRASH, Theme.DANGER, dp(18)));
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
            // 不再按 12 个字硬截断：交给布局自适应到铅笔图标前，放不下才省略
            r.name.setText(full);
            r.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (r.cb != null) {
                boolean on = checked.contains(order.get(r.slot).id);
                GradientDrawable cir = new GradientDrawable();
                cir.setShape(GradientDrawable.OVAL);
                cir.setColor(on ? Theme.ACCENT : 0x00000000);
                cir.setStroke(dp(1.5f), on ? Theme.ACCENT : Theme.HINT);
                r.cb.setBackground(cir);
                r.cb.setImageBitmap(on ? Icons.make(this, Icons.CHECK, Theme.ACCENT_INK, dp(13)) : null);
            }
        }
    }

    /** 只有左侧手柄能拖动排序：拖动期间不增删 View（摘掉 View 会取消触摸），只改数据顺序 + 平移 */
    private void attachDrag(final Row r) {
        r.handle.setOnTouchListener(new View.OnTouchListener() {
            float grabDy;
            int listTopY;
            float wantTop;
            int slotH;
            int firstTop;
            int count;

            private void syncListTop() {
                int[] loc = new int[2];
                list.getLocationOnScreen(loc);
                listTopY = loc[1];
            }

            private void autoScroll(float rawY) {
                if (sc == null) return;
                int[] loc = new int[2];
                sc.getLocationOnScreen(loc);
                float top = loc[1], bottom = loc[1] + sc.getHeight(), edge = dp(56);
                if (rawY < top + edge) sc.scrollBy(0, -dp(10));
                else if (rawY > bottom - edge) sc.scrollBy(0, dp(10));
            }

            /** 按数据顺序把每一行平移到它的新槽位；被拖那行另外跟手指 */
            private void layoutRows() {
                for (int i = 0; i < rows.size(); i++) {
                    Row x = rows.get(i);
                    float base = firstTop + x.dragBase * slotH;
                    x.view.setTranslationY(firstTop + i * slotH - base);
                }
                Row me = r;
                float myBase = firstTop + me.dragBase * slotH;
                me.view.setTranslationY(wantTop - myBase);
            }

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        if (multi || rows.size() < 2) return false;
                        int[] loc = new int[2];
                        r.view.getLocationOnScreen(loc);
                        grabDy = e.getRawY() - loc[1];
                        syncListTop();
                        wantTop = r.view.getTop();
                        count = rows.size();
                        firstTop = rows.get(0).view.getTop();
                        slotH = count > 1 ? rows.get(1).view.getTop() - firstTop : 0;
                        if (slotH <= 0) slotH = r.view.getHeight() + dp(8);
                        for (int i = 0; i < count; i++) rows.get(i).dragBase = i;
                        r.view.setElevation(dp(10));
                        r.view.setAlpha(0.97f);
                        r.view.setTranslationZ(dp(4));
                        list.requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        try {
                            autoScroll(e.getRawY());
                            syncListTop();
                            wantTop = e.getRawY() - listTopY - grabDy;
                            float center = wantTop + r.view.getHeight() / 2f;
                            int to = 0;
                            for (int k = 0; k < count; k++) {
                                if (center > firstTop + k * slotH + slotH / 2f) to++;
                            }
                            to = Math.max(0, Math.min(count - 1, to));
                            int from = rows.indexOf(r);
                            if (to != from) {
                                Row row = rows.remove(from);
                                rows.add(to, row);
                                Store.Group g = order.remove(from);
                                order.add(to, g);
                                for (int i = 0; i < rows.size(); i++) rows.get(i).slot = i;
                            }
                            layoutRows();
                        } catch (Exception ignored) { }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        r.view.setElevation(0);
                        r.view.setTranslationZ(0);
                        r.view.setAlpha(1f);
                        // 不要在这里把位移清零：子 View 顺序还没变，清零会闪回旧布局（残影），
                        // 交给 post 里的 render() 用新顺序重建
                        try {
                            List<Store.Group> saved = new ArrayList<>(order);
                            for (int i = 0; i < saved.size(); i++) saved.get(i).order = i;
                            Store.saveGroups(saved);
                        } catch (Exception ignored) { }
                        list.requestDisallowInterceptTouchEvent(false);
                        // 等这次触摸分发结束再重建列表：在回调里 removeAllViews 会连同手势一起带崩
                        list.post(() -> { try { render(); } catch (Exception ignored) { } });
                        return true;
                    }
                }
                return false;
            }
        });
    }

    /** 数据与视图同时换位；失败返回 false 由上层重建 */
    private boolean moveRow(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= rows.size() || to >= rows.size()) return false;
        try {
            Row row = rows.remove(from);
            Store.Group g = order.remove(from);
            rows.add(to, row);
            order.add(to, g);
            list.removeView(row.view);
            int at = Math.min(to, list.getChildCount());
            list.addView(row.view, at);
            for (int i = 0; i < rows.size(); i++) rows.get(i).slot = i;
            return list.getChildCount() == rows.size();
        } catch (Exception e) {
            render();
            return false;
        }
    }

    private void promptNew() {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input("", "分组名，最多 30 字").ok("确定", () -> {
            String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
            if (v.isEmpty()) { PmToast.show(this, "名称不能为空"); return; }
            if (v.length() > 30) v = v.substring(0, 30);
            for (Store.Group g : Store.groups())
                if (g.name.equals(v)) { PmToast.show(this, "已有同名分组"); return; }
            Store.addGroup(v);
            render();
        }).cancel("取消", null);
        h[0].show();
    }

    private void promptRename(final Store.Group g) {
        final PmDialog[] h = new PmDialog[1];
        h[0] = PmDialog.of(this).input(g.name, "分组名").ok("确定", () -> {
            String v = h[0].editView == null ? "" : h[0].editView.getText().toString().trim();
            if (v.isEmpty()) { PmToast.show(this, "名称不能为空"); return; }
            if (v.length() > 30) v = v.substring(0, 30);
            List<Store.Group> all = Store.groups();
            for (Store.Group x : all)
                if (x.name.equals(v) && !x.id.equals(g.id)) {
                    PmToast.show(this, "已有同名分组");
                    return;
                }
            for (Store.Group x : all) if (x.id.equals(g.id)) x.name = v;
            Store.saveGroups(all);
            render();
        }).cancel("取消", null);
        h[0].show();
    }

    private void confirmDelete(final Store.Group g) {
        final int cnt = Store.countGroup(g.id);
        String head = cnt > 0 ? "「" + g.name + "」共 " + cnt + " 张照片" : "「" + g.name + "」里没有照片";
        PmDialog.of(this).danger().centerText()
                .msg(head)
                .actions(new String[]{"仅删除分组（照片移到未分组）", "!同时删除这些照片", "~取消"}, 0, idx -> {
                    if (idx == 0) {
                        Store.deleteGroup(g.id, false);
                        render();
                        PmToast.show(this, cnt > 0 ? "已删除分组，" + cnt + " 张照片移到未分组" : "已删除分组");
                    } else if (idx == 1) {
                        if (cnt == 0) {
                            PmToast.show(this, "该分组没有照片");
                            return;
                        }
                        PmDialog.of(this).danger().centerText()
                                .msg("将删除「" + g.name + "」的 " + cnt + " 张照片，无法恢复。")
                                .ok("确定", () -> {
                                    int n = Store.deleteGroup(g.id, true);
                                    render();
                                    PmToast.show(this, "已删除分组与 " + n + " 张照片");
                                })
                                .cancel("取消", null).show();
                    }
                }).show();
    }

    private void batchDelete() {
        if (checked.isEmpty()) return;
        final ArrayList<String> ids = new ArrayList<>(checked);
        final int n = ids.size();
        int photos = 0;
        for (String id : ids) photos += Store.countGroup(id);
        final int pc = photos;
        PmDialog.of(this).danger().centerText()
                .msg("已选 " + n + " 个分组" + (pc > 0 ? "，共 " + pc + " 张照片" : ""))
                .actions(new String[]{"仅删除分组（照片移到未分组）", "!连照片一起删除", "~取消"}, 0, idx -> {
                    if (idx == 0) {
                        int moved = 0;
                        for (String id : ids) moved += Store.deleteGroup(id, false);
                        checked.clear(); render();
                        PmToast.show(this, "已删除 " + n + " 个分组" + (moved > 0 ? "，" + moved + " 张照片移到未分组" : ""));
                    } else if (idx == 1) {
                        if (pc == 0) {
                            PmToast.show(this, "所选分组没有照片");
                            return;
                        }
                        PmDialog.of(this).danger().centerText()
                                .msg("将删除 " + n + " 个分组及 " + pc + " 张照片，无法恢复。")
                                .ok("确定", () -> {
                                    int removed = 0;
                                    for (String id : ids) removed += Store.deleteGroup(id, true);
                                    checked.clear(); render();
                                    PmToast.show(this, "已删除 " + n + " 个分组与 " + removed + " 张照片");
                                })
                                .cancel("取消", null).show();
                    }
                }).show();
    }

    @Override
    public void onBackPressed() {
        if (multi) { multi = false; checked.clear(); render(); return; }
        super.onBackPressed();
    }
}
