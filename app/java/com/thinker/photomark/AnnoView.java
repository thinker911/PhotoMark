package com.thinker.photomark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 标注画布：创建、选中、整体拖动、控制点调整、撤销重做 */
public class AnnoView extends View {

    public interface Listener {
        void onChanged();
        void onRequestText(Anno target, boolean edit);
        void onRequestValue(Anno target);   // 尺寸线数值可输入
        void onSelectionChanged(boolean has);
    }

    private Bitmap bmp;
    private final List<Anno> annos = new ArrayList<>();
    private final List<List<Anno>> undo = new ArrayList<>();
    private final List<List<Anno>> redo = new ArrayList<>();

    public int tool = Anno.ARROW;
    public int color = Theme.ACCENT;
    public float stroke = 0.006f;
    public boolean boxTool = true;
    public boolean textBoxTool = true;   // 当前文字工具是否带框（文字标注 vs 纯文字）
    // 文字标注默认三色（0 表示未设置，用 Anno 内置默认）
    public int textLine = 0, textColor = 0, textBg = 0;

    private Anno active;          // 正在创建的标注
    private Anno selected;        // 选中的标注
    private boolean moving;       // 拖动整体
    private int handleIdx = -1;   // 正在拖的控制点
    private float handleX2, handleY2;   // 拖大小前的终点（归一化），按下时记一份
    private float handleX1, handleY1;   // 拖起点前的位置
    private boolean movedFar;     // 本次手势是否超过阈值
    private boolean hitTextBody;  // 按下位置是否落在文字框本体上（连线/箭头不算）
    private boolean wasSelected;  // 按下时这个标注本来就已选中（再点一次才改文字）
    private float scaleStart, distStart;   // 文字缩放拖动起点
    // 尺寸线大小点拖动：控制点跟着手指走，倍数按竖直方向符号算
    private boolean scaleDrag;
    private float scaleDragDx, scaleDragDy;          // 相对基准位置的手指位移（图片像素）
    private float scaleBaseX, scaleBaseY;            // 按下瞬间控制点位置（图片像素）
    private boolean noDrag;       // 文字工具下：只认单击，任何滑动都不生效
    private boolean hitDimLabel;  // 按下位置是否正好在尺寸线数值框上
    private boolean activeVisible = true;   // 文字标注拖到阈值后才显示预览
    private float downX, downY, lastX, lastY;
    private float downRawX, downRawY;
    public Listener listener;

    // ── 双指缩放（1.0x ~ 5.0x）：只影响显示，不影响标注坐标与保存
    private float zoom = 1f, panX = 0f, panY = 0f;
    private boolean pinching, swallow;
    private boolean lifted;          // 本次拖动是否已经抬升（手指不挡视线）
    private static final float LIFT_DP = 50f;   // 抬升 0.8cm（50dp），屏幕尺寸恒定
    private static final float SIZE_EPS = 0.001f;  // 仅防坐标/方向除零，不构成可见尺寸兜底
    private float liftT = 0f;        // 抬升动画进度 0→1
    private float appliedLift = 0f;  // 已经施加到几何上的抬升（基准像素）
    private android.animation.ValueAnimator liftAnim;
    private float pinchStartDist, pinchStartZoom, pinchBaseX, pinchBaseY;
    private float lastPinchDist;
    private Bitmap displayBmp;          // 捏合用的降采样缓存图，导出仍用原图 bmp
    private final android.view.Choreographer choreographer = android.view.Choreographer.getInstance();
    private boolean refreshPending;
    private final RectF scratchRect = new RectF();

    private final Paint bg = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint selPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float dpx(float v) { return v * getResources().getDisplayMetrics().density; }

    public AnnoView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        selPaint.setStyle(Paint.Style.STROKE);
        selPaint.setStrokeWidth(dpx(1.4f));
        selPaint.setColor(Theme.ACCENT);
        selPaint.setPathEffect(new DashPathEffect(new float[]{dpx(5), dpx(4)}, 0));
        dotPaint.setStyle(Paint.Style.FILL);
    }

    public void setBitmap(Bitmap b) {
        bmp = b;
        buildDisplay();
        invalidate();
    }

    /** 生成捏合显示用的降采样缓存；原图保留给导出 */
    private void buildDisplay() {
        if (displayBmp != null && displayBmp != bmp) displayBmp.recycle();
        displayBmp = null;
        if (bmp == null) return;
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        int max = 2048;
        if (Math.max(bw, bh) <= max) { displayBmp = bmp; return; }
        float s = max / (float) Math.max(bw, bh);
        displayBmp = Bitmap.createScaledBitmap(bmp, Math.round(bw * s), Math.round(bh * s), true);
    }

    private void requestRefresh() {
        if (refreshPending) return;
        refreshPending = true;
        choreographer.postFrameCallback(time -> { refreshPending = false; invalidate(); });
    }
    public Bitmap bitmap() { return bmp; }

    /** 正在编辑、还没落到列表里的那一个标注 */
    public Anno activeAnno() { return active; }
    public List<Anno> annos() { return annos; }

    public Anno selected() { return selected; }

    public void clearSelection() {
        selected = null;
        scaleDrag = false;
        scaleDragDx = scaleDragDy = 0f;
        if (listener != null) listener.onSelectionChanged(false);
        invalidate();
    }

    public void deleteSelected() {
        if (selected == null) return;
        pushUndo();
        annos.remove(selected);
        selected = null;
        scaleDrag = false;
        scaleDragDx = scaleDragDy = 0f;
        if (listener != null) { listener.onSelectionChanged(false); listener.onChanged(); }
        invalidate();
    }

    private boolean fitted = false;   // 旧工程进入时是否已按照片边界回收过

    public void setAnnos(List<Anno> list) {
        annos.clear();
        if (list != null) annos.addAll(list);
        fitted = false;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (bmp != null && w > 0 && h > 0 && !fitted) {
            RectF r = imgRect();
            for (Anno a : annos) clampAnno(a, r);
            fitted = true;
            invalidate();
        }
    }

    public void pushUndo() {
        List<Anno> copy = new ArrayList<>();
        for (Anno a : annos) copy.add(clone(a));
        undo.add(copy);
        if (undo.size() > 60) undo.remove(0);
        redo.clear();
        if (listener != null) listener.onChanged();
    }

    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void undo() {
        if (undo.isEmpty()) return;
        redo.add(snapshot());
        List<Anno> s = undo.remove(undo.size() - 1);
        annos.clear();
        annos.addAll(s);
        selected = null;
        invalidate();
        if (listener != null) listener.onChanged();
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.add(snapshot());
        List<Anno> s = redo.remove(redo.size() - 1);
        annos.clear();
        annos.addAll(s);
        selected = null;
        invalidate();
        if (listener != null) listener.onChanged();
    }

    private List<Anno> snapshot() {
        List<Anno> c = new ArrayList<>();
        for (Anno a : annos) c.add(clone(a));
        return c;
    }

    private Anno clone(Anno a) { return Anno.fromJson(a.toJson()); }

    public void clearAll() {
        pushUndo();
        annos.clear();
        selected = null;
        if (listener != null) listener.onSelectionChanged(false);
        invalidate();
    }

    private RectF imgRect() {
        return imgRect(new RectF());
    }

    private RectF imgRect(RectF out) {
        if (bmp == null) { out.set(0, 0, getWidth(), getHeight()); return out; }
        float vw = getWidth(), vh = getHeight();
        float s = Math.min(vw / bmp.getWidth(), vh / bmp.getHeight());
        float w = bmp.getWidth() * s, h = bmp.getHeight() * s;
        float l = (vw - w) / 2, t = (vh - h) / 2;
        out.set(l, t, l + w, t + h);
        return out;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(Theme.BG);
        if (bmp == null) return;
        RectF r = imgRect(scratchRect);
        // 图片与标注一起跟随双指缩放，控制点另外按屏幕尺寸画
        c.save();
        if (zoom != 1f || panX != 0f || panY != 0f) {
            c.translate(getWidth() / 2f + panX, getHeight() / 2f + panY);
            c.scale(zoom, zoom);
            c.translate(-getWidth() / 2f, -getHeight() / 2f);
        }
        c.drawBitmap(displayBmp != null ? displayBmp : bmp, null, r, bg);
        // 标注坐标是相对图片的，横图留边时必须先平移到图片左上角
        c.save();
        c.translate(r.left, r.top);
        for (Anno a : annos) {
            // 尺寸线空的数值框在画布上显示「请输入」，方便知道能点
            a.placeholder = a.type == Anno.DIM && a.labelText().isEmpty();
            a.draw(c, r.width(), r.height(), bmp);
            a.placeholder = false;
        }
        if (active != null && !annos.contains(active) && activeVisible)
            active.draw(c, r.width(), r.height(), bmp);
        c.restore();
        c.restore();
        if (selected != null && annos.contains(selected)) drawSelection(c, r);
    }

    /** 选中态：控制点 + 顶部居中的红色 ✕（画在屏幕坐标里，放大后大小不变） */
    private void drawSelection(Canvas c, RectF r) {
        RectF b = selected.bounds(r.width(), r.height());
        List<PointF> hs = selected.handles(r.width(), r.height());
        RectF sb = new RectF(scrX(r.left + b.left), scrY(r.top + b.top),
                scrX(r.left + b.right), scrY(r.top + b.bottom));

        // 非文字：只有一个「大小」点，落在标注外侧，用细连线指出归属
        if (hs.size() == 1 && selected.type != Anno.TEXT) {
            PointF p = hs.get(0);
            float px = scrX(r.left + p.x), py = scrY(r.top + p.y);
            float fx = Math.max(sb.left, Math.min(sb.right, px));
            float fy = Math.max(sb.top, Math.min(sb.bottom, py));
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setStyle(Paint.Style.STROKE);
            lp.setStrokeWidth(dpx(1.2f));
            lp.setColor(0x8CFF9F43);
            c.drawLine(fx, fy, px, py, lp);
        }
        float rad = dpx(5.5f);
        float minX = scrX(r.left) + rad, maxX = scrX(r.right) - rad;
        float minY = scrY(r.top) + rad, maxY = scrY(r.bottom) - rad;
        for (int i = 0; i < hs.size(); i++) {
            PointF p = hs.get(i);
            float px = Math.max(minX, Math.min(maxX, scrX(r.left + p.x)));
            float py = Math.max(minY, Math.min(maxY, scrY(r.top + p.y)));
            // 缩放点拖动中：控制点跟手指走，不钉在原位（尺寸线的大小点、文字的大小点）
            if (scaleDrag && ((selected.type == Anno.DIM && i == 2)
                    || (selected.type == Anno.TEXT && i == 0))) {
                px = Math.max(minX, Math.min(maxX, scrX(scaleBaseX + scaleDragDx)));
                py = Math.max(minY, Math.min(maxY, scrY(scaleBaseY + scaleDragDy)));
            }
            boolean sizeHandle;
            if (selected.type == Anno.TEXT) sizeHandle = i == 0;
            else if (selected.type == Anno.DIM) sizeHandle = i == 2;
            else sizeHandle = selected.type != Anno.ARROW;
            dotPaint.setColor(sizeHandle ? Theme.WARN : Theme.ACCENT);
            c.drawCircle(px, py, rad, dotPaint);
            dotPaint.setColor(Theme.BG);
            c.drawCircle(px, py, dpx(2.6f), dotPaint);
        }

        // ✕ 角标：包围框上边中间，太靠顶或超出图片时一律收回图片内
        PointF cp = closePos(b, r);
        float cx = scrX(r.left + cp.x), cy = scrY(r.top + cp.y);
        dotPaint.setColor(Theme.DANGER);
        c.drawCircle(cx, cy, dpx(12), dotPaint);
        Paint xp = new Paint(Paint.ANTI_ALIAS_FLAG);
        xp.setColor(0xFFFFFFFF);
        xp.setStrokeWidth(dpx(2f));
        xp.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx - dpx(4.2f), cy - dpx(4.2f), cx + dpx(4.2f), cy + dpx(4.2f), xp);
        c.drawLine(cx + dpx(4.2f), cy - dpx(4.2f), cx - dpx(4.2f), cy + dpx(4.2f), xp);
    }

    /** ✕ 角标位置（图片坐标系），绘制与命中共用 */
    private PointF closePos(RectF b, RectF r) {
        float rr = dpx(12);
        float m = rr + dpx(2);
        float w = r.width(), h = r.height();
        float gap = Anno.handleGap(w, h);   // 与大小点同一档距离
        // 避让按命中圆半径之和留距：红叉命中 20dp、控制点命中 22dp，避免圆重叠抢触
        float minDist = dpx(20) + dpx(22) + dpx(4f);
        List<PointF> avoid = allHandlePoints(w, h);
        List<RectF> regions = new ArrayList<>();
        if (selected != null && selected.type == Anno.DIM) {
            // 尺寸线文字胶囊整块也要避开，不能只避开胶囊上的大小点
            regions.add(selected.labelRect(w, h));
        }
        List<float[]> cands = new ArrayList<>();
        if (selected != null && selected.type == Anno.DIM) {
            // 尺寸线：✕ 放到胶囊左右两侧、与胶囊同高，和上方大小点横向错开（不上下叠）
            RectF lr = selected.labelRect(w, h);
            float pad = rr + dpx(10f);              // 离胶囊边的水平间隙
            float cy = clamp(lr.centerY(), m, h - m);
            cands.add(new float[]{lr.right + pad, cy});          // 右侧优先
            cands.add(new float[]{lr.left - pad, cy});           // 左侧
            cands.add(new float[]{lr.right + pad + rr, cy});     // 右侧再外推一档
            cands.add(new float[]{lr.left - pad - rr, cy});      // 左侧再外推一档
        } else if (selected != null && selected.type != Anno.ARROW) {
            // 矩形/圆形/文字：优先斜角外侧
            float g = gap * 0.62f;
            cands.add(new float[]{b.right + g, b.top - g});
            cands.add(new float[]{b.left - g, b.top - g});
            cands.add(new float[]{b.right + g, b.bottom + g});
            cands.add(new float[]{b.left - g, b.bottom + g});
        }
        if (selected == null || selected.type != Anno.DIM) {
            // 上下左右外侧兜底（尺寸线不用这组，避免又跑回中线与大小点重叠）
            cands.add(new float[]{clamp(b.centerX(), m, w - m), b.top - gap});
            cands.add(new float[]{b.right + gap, clamp(b.centerY(), m, h - m)});
            cands.add(new float[]{b.left - gap, clamp(b.centerY(), m, h - m)});
            cands.add(new float[]{clamp(b.centerX(), m, w - m), b.bottom + gap});
        }

        float bestX = clamp(b.centerX(), m, w - m), bestY = Math.min(h - rr, b.bottom + gap);
        if (selected != null && selected.type == Anno.DIM) {
            // 尺寸线兜底也留在胶囊侧边，绝不回到中线与大小点上下重叠
            RectF lr = selected.labelRect(w, h);
            float pad = rr + dpx(10f);
            boolean rightFits = lr.right + pad + rr <= w;
            bestX = rightFits ? lr.right + pad : lr.left - pad;
            bestY = clamp(lr.centerY(), m, h - m);
        }
        float bestDist = -1f;
        for (float[] q : cands) {
            if (q[0] - rr < 0 || q[0] + rr > w || q[1] - rr < 0 || q[1] + rr > h) continue;
            boolean inRegion = inRegions(q[0], q[1], regions, rr + dpx(8f));
            boolean blocked = tooClose(q[0], q[1], avoid, minDist) || inRegion;
            if (!blocked) return new PointF(q[0], q[1]);
            float d = minDistance(q[0], q[1], avoid) - (inRegion ? w : 0);
            if (d > bestDist) { bestDist = d; bestX = q[0]; bestY = q[1]; }
        }
        return new PointF(clamp(bestX, m, w - m), clamp(bestY, m, h - m));
    }

    private boolean inRegions(float qx, float qy, List<RectF> regions, float pad) {
        for (RectF r : regions) {
            if (qx >= r.left - pad && qx <= r.right + pad && qy >= r.top - pad && qy <= r.bottom + pad) return true;
        }
        return false;
    }

    private float minDistance(float qx, float qy, List<PointF> avoid) {
        float min = Float.MAX_VALUE;
        for (PointF hp : avoid) min = (float) Math.min(min, Math.hypot(qx - hp.x, qy - hp.y));
        return avoid.isEmpty() ? Float.MAX_VALUE : min;
    }

    private boolean tooClose(float qx, float qy, List<PointF> avoid, float minDist) {
        for (PointF hp : avoid) {
            if (Math.hypot(qx - hp.x, qy - hp.y) < minDist) return true;
        }
        return false;
    }

    /** 选中标注的全部控制点（图片坐标系），删除 ✕ 需与它们都保持间距 */
    private List<PointF> allHandlePoints(float w, float h) {
        List<PointF> out = new ArrayList<>();
        if (selected == null) return out;
        List<PointF> hs = selected.handles(w, h);
        out.addAll(hs);
        return out;
    }

    private float clamp(float v, float lo, float hi) {
        return hi < lo ? (lo + hi) / 2f : Math.max(lo, Math.min(hi, v));
    }

    /** 四周 4dp 内边距：把标注整体/端点/箭头尖/画笔轨迹收回照片矩形内 */
    private void clampAnno(Anno a, RectF r) {
        if (bmp == null || r == null || r.width() <= 0 || r.height() <= 0) return;
        float w = r.width(), h = r.height();
        float mx = dpx(4f), my = dpx(4f);
        float lx = mx / w, ly = my / h, rx = 1f - mx / w, ry = 1f - my / h;

        if (a.tipX >= 0) {
            a.tipX = clamp(a.tipX, lx, rx);
            a.tipY = clamp(a.tipY, ly, ry);
        }
        if (a.path != null) {
            for (PointF p : a.path) {
                p.x = clamp(p.x, lx, rx);
                p.y = clamp(p.y, ly, ry);
            }
        }

        if (a.type == Anno.TEXT) {
            RectF b = a.textRect(w, h);
            float dx = 0, dy = 0;
            if (b.left < mx) dx = mx - b.left;
            else if (b.right > w - mx) dx = w - mx - b.right;
            if (b.top < my) dy = my - b.top;
            else if (b.bottom > h - my) dy = h - my - b.bottom;
            a.x1 += dx / w;
            a.y1 += dy / h;
            b = a.textRect(w, h);
            a.x1 = clamp(a.x1, (b.width() / 2f + mx) / w, 1f - (b.width() / 2f + mx) / w);
            a.y1 = clamp(a.y1, (b.height() / 2f + my) / h, 1f - (b.height() / 2f + my) / h);
            return;
        }

        RectF b = a.bounds(w, h);
        float dx = 0, dy = 0;
        if (b.left < mx) dx = mx - b.left;
        else if (b.right > w - mx) dx = w - mx - b.right;
        if (b.top < my) dy = my - b.top;
        else if (b.bottom > h - my) dy = h - my - b.bottom;
        if (dx != 0 || dy != 0) a.move(dx / w, dy / h);

        a.x1 = clamp(a.x1, lx, rx);
        a.y1 = clamp(a.y1, ly, ry);
        a.x2 = clamp(a.x2, lx, rx);
        a.y2 = clamp(a.y2, ly, ry);

        if (a.path != null && !a.path.isEmpty()) {
            a.x1 = a.x2 = a.path.get(0).x;
            a.y1 = a.y2 = a.path.get(0).y;
            for (PointF p : a.path) {
                a.x1 = Math.min(a.x1, p.x); a.x2 = Math.max(a.x2, p.x);
                a.y1 = Math.min(a.y1, p.y); a.y2 = Math.max(a.y2, p.y);
            }
        }
    }

    /** 基准坐标（未缩放的视图坐标）→ 屏幕坐标 */
    private float scrX(float bx) {
        float cx = getWidth() / 2f;
        return (bx - cx) * zoom + cx + panX;
    }

    private float scrY(float by) {
        float cy = getHeight() / 2f;
        return (by - cy) * zoom + cy + panY;
    }

    /** 屏幕坐标 → 基准坐标 */
    private float baseX(float sx) {
        float cx = getWidth() / 2f;
        return (sx - cx - panX) / zoom + cx;
    }

    private float baseY(float sy) {
        float cy = getHeight() / 2f;
        return (sy - cy - panY) / zoom + cy;
    }

    private float nx(float x) {
        RectF r = imgRect();
        return (x - r.left) / r.width();
    }

    private float ny(float y) {
        RectF r = imgRect();
        return (y - r.top) / r.height();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        int action = e.getActionMasked();

        // 双指：捏合缩放 + 平移；单指行为完全不变
        if (action == MotionEvent.ACTION_POINTER_DOWN) { startPinch(e); return true; }
        if (pinching) {
            if (action == MotionEvent.ACTION_MOVE) { movePinch(e); return true; }
            if (action == MotionEvent.ACTION_POINTER_UP) { finishPinch(false); return true; }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                finishPinch(true);
                return true;
            }
            return true;
        }
        // 捏合结束后剩的那根手指：忽略到抬起为止，避免顺手画出东西
        if (swallow) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallow = false;
            return true;
        }

        RectF r = imgRect();
        float x = baseX(e.getX()), y = baseY(e.getY());

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (x < r.left || x > r.right || y < r.top || y > r.bottom) return false;
                downX = lastX = nx(x); downY = lastY = ny(y);
                downRawX = x; downRawY = y;
                movedFar = false;
                lifted = false;
                resetLift();
                noDrag = (tool == Anno.TEXT && !textBoxTool);

                // 1) 控制点优先：与红叉压叠时先拖控制点，避免被删除角标抢触（断触保险）
                if (selected != null) {
                    int hi = hitHandle(x, y, r);
                    if (hi >= 0) {
                        pushUndo();
                        handleIdx = hi;
                        handleX2 = selected.x2;
                        handleY2 = selected.y2;
                        handleX1 = selected.x1;
                        handleY1 = selected.y1;
                        if (selected.type == Anno.TEXT && handleIdx == 0) {
                            scaleStart = selected.scale;
                            RectF br = selected.bounds(r.width(), r.height());
                            List<PointF> hs = selected.handles(r.width(), r.height());
                            PointF hp = hs.isEmpty() ? new PointF(br.centerX(), br.top) : hs.get(0);
                            scaleBaseX = r.left + hp.x;
                            scaleBaseY = r.top + hp.y;
                            scaleDrag = true;
                            scaleDragDx = 0f;
                            scaleDragDy = 0f;
                            distStart = Math.max(8f, (float) Math.hypot(
                                    scaleBaseX - (r.left + br.centerX()),
                                    scaleBaseY - (r.top + br.centerY())));
                        } else if (selected.type == Anno.DIM && handleIdx == 2) {
                            scaleStart = selected.scale;
                            RectF lr = selected.labelRect(r.width(), r.height());
                            List<PointF> hs = selected.handles(r.width(), r.height());
                            PointF hp = hs.size() > 2 ? hs.get(2) : new PointF(lr.centerX(), lr.top);
                            scaleBaseX = r.left + hp.x;
                            scaleBaseY = r.top + hp.y;
                            scaleDrag = true;
                            scaleDragDx = 0f;
                            scaleDragDy = 0f;
                            distStart = Math.max(8f, (float) Math.hypot(
                                    scaleBaseX - (r.left + lr.centerX()),
                                    scaleBaseY - (r.top + lr.centerY())));
                        }
                        return true;
                    }
                }
                // 2) ✕ 角标
                if (selected != null && hitClose(x, y, r)) {
                    deleteSelected();
                    return true;
                }
                // 3) 命中已有标注
                Anno hit = null;
                for (int i = annos.size() - 1; i >= 0; i--) {
                    if (annos.get(i).contains(x - r.left, y - r.top, r.width(), r.height())) {
                        hit = annos.get(i);
                        break;
                    }
                }
                if (hit != null) {
                    hitTextBody = hit.textBodyContains(x - r.left, y - r.top, r.width(), r.height());
                    hitDimLabel = hit.type == Anno.DIM
                            && hit.labelRect(r.width(), r.height())
                            .contains(x - r.left, y - r.top);
                    wasSelected = (selected == hit);
                    selected = hit;
                    if (listener != null) listener.onSelectionChanged(true);
                    pushUndo();
                    moving = true;
                    invalidate();
                    return true;
                }
                // 4) 空白处：有新工具就新建，没有就取消选中
                if (tool < 0) {
                    if (selected != null) clearSelection();
                    return true;
                }
                if (selected != null) clearSelection();
                active = new Anno();
                active.type = tool;
                active.color = color;
                active.stroke = stroke;
                active.box = boxTool;
                active.x1 = nx(x); active.y1 = ny(y);
                active.x2 = nx(x); active.y2 = ny(y);
                if (tool == Anno.TEXT) {
                    active.tipX = nx(x);
                    active.tipY = ny(y);
                    active.text = "";
                    activeVisible = false;
                    if (textLine != 0) active.lineColor = textLine;
                    if (textColor != 0) active.textColor = textColor;
                    if (textBg != 0) active.bgColor = textBg;
                }
                if (tool != Anno.TEXT) activeVisible = true;
                if (tool == Anno.PEN) {
                    active.path = new ArrayList<>();
                    active.path.add(new PointF(nx(x), ny(y)));
                }
                moving = false;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (Math.hypot(x - downRawX, y - downRawY) > dpx(12)) movedFar = true;
                if (handleIdx >= 0 && selected != null) {
                    RectF rr = imgRect();
                    // 移位点（箭头两端、文字标注的箭头尖）抬升到手指上方；
                    // 缩放点（矩形/圆形的大小点、文字的大小点）不抬，跟手指贴合才好控制倍数
                    boolean movePoint = selected.type == Anno.ARROW || selected.type == Anno.DIM
                            || (selected.type == Anno.TEXT && handleIdx == 1);
                    if (movePoint) {
                        if (movedFar && !lifted) { lifted = true; startLiftAnim(); }
                    } else {
                        resetLift();
                    }
                    float ty = y - (movePoint ? liftPx() : 0f);
                    if (selected.type == Anno.TEXT && handleIdx == 0) {
                        // 控制点跟手指走；倍数按径向距离：远离中心放大、靠近中心缩小
                        scaleDragDx = x - downRawX;
                        scaleDragDy = ty - downRawY;
                        RectF br = selected.bounds(rr.width(), rr.height());
                        float d = (float) Math.hypot(x - rr.left - br.centerX(), ty - rr.top - br.centerY());
                        selected.scale = Math.max(0.1f, Math.min(4.5f, scaleStart * d / distStart));
                    } else if (selected.type == Anno.DIM && handleIdx == 2) {
                        // 控制点跟手指走；倍数按径向距离：远离胶囊中心放大、靠近缩小
                        scaleDragDx = x - downRawX;
                        scaleDragDy = ty - downRawY;
                        RectF lr = selected.labelRect(rr.width(), rr.height());
                        float d = (float) Math.hypot(x - rr.left - lr.centerX(), ty - rr.top - lr.centerY());
                        selected.scale = Math.max(0.1f, Math.min(3.0f, scaleStart * d / distStart));
                    } else if (selected.type == Anno.PEN || selected.type == Anno.TEXT) {
                        selected.setHandle(handleIdx, x - rr.left, ty - rr.top, rr.width(), rr.height());
                    } else if ((selected.type == Anno.ARROW || selected.type == Anno.DIM)
                            && handleIdx == 0) {
                        selected.setStartTo(handleX1 + (x - downRawX) / rr.width(),
                                handleY1 + (ty - downRawY) / rr.height(),
                                rr.width(), rr.height(), SIZE_EPS);
                    } else if (selected.type == Anno.ARROW || selected.type == Anno.DIM) {
                        selected.setEndTo(handleX2 + (x - downRawX) / rr.width(),
                                handleY2 + (ty - downRawY) / rr.height(),
                                rr.width(), rr.height(), SIZE_EPS);
                    } else {
                        // 单个大小点：按位移改终点，起点/对角保持不动
                        selected.setSizeTo(handleX2 + (x - downRawX) / rr.width(),
                                handleY2 + (ty - downRawY) / rr.height(),
                                rr.width(), rr.height(), SIZE_EPS);
                    }
                    clampAnno(selected, rr);
                    requestRefresh();
                    return true;
                }
                if (moving && selected != null) {
                    if (movedFar) {
                        if (!lifted) { lifted = true; startLiftAnim(); }
                        RectF rr0 = imgRect();
                        float want = liftPx();                       // 随动画平滑增长
                        float dyLift = (want - appliedLift) / rr0.height();
                        appliedLift = want;
                        selected.move(nx(x) - lastX, ny(y) - lastY - dyLift);
                        clampAnno(selected, rr0);
                        lastX = nx(x); lastY = ny(y);
                    }
                    invalidate();
                    return true;
                }
                if (active == null) return true;
                if (noDrag) {       // 文字工具：空白处滑动不建任何东西（选中/拖动/缩放照常）
                    invalidate();
                    return true;
                }
                float cx = nx(x), cy = ny(y);
                if (active.type == Anno.TEXT) {
                    active.x1 = Math.max(0.02f, Math.min(0.98f, cx));
                    active.y1 = Math.max(0.02f, Math.min(0.98f, cy));
                    activeVisible = movedFar;
                    invalidate();
                    return true;
                }
                if (active.type == Anno.PEN) {
                    active.path.add(new PointF(cx, cy));
                } else {
                    active.x2 = cx; active.y2 = cy;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                lifted = false;
                resetLift();
                if (scaleDrag) {
                    scaleDrag = false;
                    scaleDragDx = scaleDragDy = 0f;
                }
                if (handleIdx >= 0) { handleIdx = -1; invalidate(); return true; }
                if (moving && selected != null) {
                    if (!movedFar) {
                        // 未移动 → 视为点击：文字标注进入改文字
                        if (!undo.isEmpty()) undo.remove(undo.size() - 1);  // 此次没改动，撤销栈不要留空壳
                        if (hitDimLabel && listener != null) {   // 点尺寸线数值 → 直接改数字
                            listener.onRequestValue(selected);
                        }
                        // 第一次点是选中，再点一次（且点在文字框本体上）才进改文字
                        if (selected.type == Anno.TEXT && hitTextBody
                                && (selected.box || wasSelected) && listener != null) {
                            listener.onRequestText(selected, true);
                        }
                    }
                    moving = false;
                    if (listener != null) listener.onChanged();
                    invalidate();
                    return true;
                }
                if (active != null) {
                    if (active.type == Anno.TEXT) {
                        Anno created = active;
                        if (created.box) {
                            // 文字标注（带框）：恢复老逻辑——拖出框才建，单击视为误触
                            if (!movedFar) {
                                active = null;
                                invalidate();
                                return true;
                            }
                        } else {
                            // 纯文字：单击即建，滑动视为误触
                            if (movedFar) {
                                active = null;
                                invalidate();
                                return true;
                            }
                            float off = Anno.textSize(r.width(), r.height()) * 2.4f;
                            created.y1 = Math.max(0.03f, created.tipY - off / r.height());
                        }
                        active = null;
                        activeVisible = true;
                        if (listener != null) listener.onRequestText(created, false);
                        invalidate();
                        return true;
                    }
                    if (active.type == Anno.PEN) {
                        // 画笔：轨迹太短才算误触，有轨迹就一定要留下
                        Anno created = active;
                        active = null;
                        if (created.path == null || created.path.size() < 2) {
                            invalidate();
                            return true;
                        }
                        float l = 0f;
                        created.x1 = created.x2 = created.path.get(0).x;
                        created.y1 = created.y2 = created.path.get(0).y;
                        for (PointF p : created.path) {
                            created.x1 = Math.min(created.x1, p.x); created.x2 = Math.max(created.x2, p.x);
                            created.y1 = Math.min(created.y1, p.y); created.y2 = Math.max(created.y2, p.y);
                            l += 1;
                        }
                        if (l < 2f) { invalidate(); return true; }
                        clampAnno(created, r);
                        pushUndo();
                        annos.add(created);
                        if (listener != null) listener.onChanged();
                        invalidate();
                        return true;
                    }
                    float dx = Math.abs(active.x2 - active.x1), dy = Math.abs(active.y2 - active.y1);
                    if (dx < 0.008f && dy < 0.008f) {
                        active = null;
                        invalidate();
                        return true;
                    }
                    clampAnno(active, r);
                    pushUndo();
                    annos.add(active);
                    active = null;
                    if (listener != null) listener.onChanged();
                }
                invalidate();
                return true;
            }
        }
        return true;
    }

    /** 双指落下：先了结单指那条线，再进入缩放 */
    private void startPinch(MotionEvent e) {
        if (moving) { revertLastUndo(); moving = false; }        // 拖动中的标注回原位
        if (handleIdx >= 0) { revertLastUndo(); handleIdx = -1; } // 拉控制点也回原位
        scaleDrag = false;
        scaleDragDx = scaleDragDy = 0f;
        if (active != null) {
            if (movedFar) commitActive();   // 已经画过阈值：这一笔留下
            else active = null;             // 还没动：判成误触，图上不留痕
            invalidate();
        }
        pinching = true;
        swallow = true;
        pinchStartDist = Math.max(1f, pinchDist(e));
        lastPinchDist = pinchStartDist;
        pinchStartZoom = zoom;
        float fx = (e.getX(0) + e.getX(1)) / 2f, fy = (e.getY(0) + e.getY(1)) / 2f;
        pinchBaseX = baseX(fx);
        pinchBaseY = baseY(fy);
    }

    private void movePinch(MotionEvent e) {
        float raw = Math.max(1f, pinchDist(e));
        float d = 0.75f * raw + 0.25f * lastPinchDist;   // 轻降噪，保持纯跟手，不加惯性
        lastPinchDist = raw;
        float z = Math.max(1f, Math.min(5f, pinchStartZoom * d / pinchStartDist));
        float fx = (e.getX(0) + e.getX(1)) / 2f, fy = (e.getY(0) + e.getY(1)) / 2f;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        zoom = z;
        panX = fx - cx - (pinchBaseX - cx) * z;
        panY = fy - cy - (pinchBaseY - cy) * z;
        clampPan();
        requestRefresh();
    }

    private void finishPinch(boolean lastFingerUp) {
        pinching = false;
        swallow = !lastFingerUp;
        if (zoom < 1.02f) { zoom = 1f; panX = 0f; panY = 0f; }
        else clampPan();
        invalidate();
    }

    /** 当前抬升量（基准像素）：屏幕恒定 50dp，缩放按 zoom 折算，带过渡 */
    private float liftPx() { return dpx(LIFT_DP) / zoom * liftT; }

    /** 抬升用 100ms 缓动过渡，避免按下时瞬跳 */
    private void startLiftAnim() {
        if (liftAnim != null) return;
        liftAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        liftAnim.setDuration(100);
        liftAnim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        liftAnim.addUpdateListener(a -> {
            liftT = (float) a.getAnimatedValue();
            if (moving || handleIdx >= 0) invalidate();
        });
        liftAnim.start();
    }

    private void resetLift() {
        if (liftAnim != null) { liftAnim.cancel(); liftAnim = null; }
        liftT = 0f;
        appliedLift = 0f;
    }

    private float pinchDist(MotionEvent e) {
        if (e.getPointerCount() < 2) return pinchStartDist;
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    /** 平移限制：图片比视图大时不许拖出空白，比视图小时一律居中 */
    private void clampPan() {
        RectF r = imgRect(scratchRect);
        float vw = getWidth(), vh = getHeight();
        float w = r.width() * zoom, h = r.height() * zoom;
        if (w <= vw) panX = 0f;
        else {
            float l = (r.left - vw / 2f) * zoom + vw / 2f + panX;
            float rr = l + w;
            if (l > 0f) panX -= l;
            else if (rr < vw) panX += vw - rr;
        }
        if (h <= vh) panY = 0f;
        else {
            float t = (r.top - vh / 2f) * zoom + vh / 2f + panY;
            float b = t + h;
            if (t > 0f) panY -= t;
            else if (b < vh) panY += vh - b;
        }
    }

    /** 把正在画的那一笔直接落到列表里（双指打断时用） */
    private void commitActive() {
        Anno created = active;
        active = null;
        if (created == null || created.type == Anno.TEXT) return;
        if (created.type == Anno.PEN) {
            if (created.path == null || created.path.size() < 2) return;
            created.x1 = created.x2 = created.path.get(0).x;
            created.y1 = created.y2 = created.path.get(0).y;
            for (PointF p : created.path) {
                created.x1 = Math.min(created.x1, p.x); created.x2 = Math.max(created.x2, p.x);
                created.y1 = Math.min(created.y1, p.y); created.y2 = Math.max(created.y2, p.y);
            }
        } else {
            float dx = Math.abs(created.x2 - created.x1), dy = Math.abs(created.y2 - created.y1);
            if (dx < 0.008f && dy < 0.008f) return;
        }
        clampAnno(created, imgRect());
        pushUndo();
        annos.add(created);
        if (listener != null) listener.onChanged();
    }

    /** 撤掉最近一次 pushUndo（拖动/拉点时被双指打断，回到原位） */
    private void revertLastUndo() {
        if (undo.isEmpty()) return;
        List<Anno> snap = undo.remove(undo.size() - 1);
        annos.clear();
        annos.addAll(snap);
        selected = null;
        if (listener != null) { listener.onSelectionChanged(false); listener.onChanged(); }
        invalidate();
    }

    private boolean hitClose(float x, float y, RectF r) {
        RectF b = selected.bounds(r.width(), r.height());
        PointF cp = closePos(b, r);
        return Math.hypot(x - (cp.x + r.left), y - (cp.y + r.top)) < dpx(20) / zoom;
    }

    private int hitHandle(float x, float y, RectF r) {
        List<PointF> hs = selected.handles(r.width(), r.height());
        for (int i = 0; i < hs.size(); i++) {
            float hx = r.left + hs.get(i).x;
            float hy = r.top + hs.get(i).y;
            if (Math.hypot(x - hx, y - hy) < dpx(22) / zoom) return i;
        }
        return -1;
    }

    /** 导出：把原图与标注渲染到 bitmap */
    public Bitmap render(int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(bmp, null, new RectF(0, 0, w, h), bg);
        for (Anno a : annos) {
            a.placeholder = false;                  // 导出的片子里不画「请输入」
            a.draw(c, w, h, bmp);
        }
        return out;
    }
}
