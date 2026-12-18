package com.thinker.photomark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 标注画布：负责显示、手势创建/拖动、撤销重做 */
public class AnnoView extends View {

    public interface Listener {
        void onChanged();
        void onRequestText(Anno target);
    }

    private Bitmap bmp;
    private final List<Anno> annos = new ArrayList<>();
    private final List<List<Anno>> undo = new ArrayList<>();
    private final List<List<Anno>> redo = new ArrayList<>();

    public int tool = Anno.ARROW;
    public int color = 0xFF38C6F4;
    public float stroke = 0.006f;
    public boolean boxTool = true;

    private Anno active;
    private boolean moving;
    private float lastX, lastY;
    public Listener listener;

    private final Paint bg = new Paint(Paint.FILTER_BITMAP_FLAG);

    public AnnoView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setBitmap(Bitmap b) { bmp = b; invalidate(); }

    public Bitmap bitmap() { return bmp; }

    public List<Anno> annos() { return annos; }

    public void setAnnos(List<Anno> list) {
        annos.clear();
        if (list != null) annos.addAll(list);
        invalidate();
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
        invalidate();
        if (listener != null) listener.onChanged();
    }

    public void redo() {
        if (redo.isEmpty()) return;
        undo.add(snapshot());
        List<Anno> s = redo.remove(redo.size() - 1);
        annos.clear();
        annos.addAll(s);
        invalidate();
        if (listener != null) listener.onChanged();
    }

    private List<Anno> snapshot() {
        List<Anno> c = new ArrayList<>();
        for (Anno a : annos) c.add(clone(a));
        return c;
    }

    private Anno clone(Anno a) {
        Anno n = Anno.fromJson(a.toJson());
        return n;
    }

    public void clearAll() {
        pushUndo();
        annos.clear();
        invalidate();
    }

    private RectF imgRect() {
        if (bmp == null) return new RectF(0, 0, getWidth(), getHeight());
        float vw = getWidth(), vh = getHeight();
        float s = Math.min(vw / bmp.getWidth(), vh / bmp.getHeight());
        float w = bmp.getWidth() * s, h = bmp.getHeight() * s;
        float l = (vw - w) / 2, t = (vh - h) / 2;
        return new RectF(l, t, l + w, t + h);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xFF0C0F14);
        if (bmp == null) return;
        RectF r = imgRect();
        c.drawBitmap(bmp, null, r, bg);
        for (Anno a : annos) a.draw(c, r.width(), r.height(), bmp);
        if (active != null) active.draw(c, r.width(), r.height(), bmp);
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
        RectF r = imgRect();
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (x < r.left || x > r.right || y < r.top || y > r.bottom) return false;
                Anno hit = null;
                for (int i = annos.size() - 1; i >= 0; i--) {
                    if (annos.get(i).contains(x - r.left, y - r.top, r.width(), r.height())) {
                        hit = annos.get(i);
                        break;
                    }
                }
                pushUndo();
                if (hit != null) {
                    active = hit;
                    moving = true;
                } else {
                    active = new Anno();
                    active.type = tool;
                    active.color = color;
                    active.stroke = stroke;
                    active.box = boxTool;
                    active.x1 = nx(x); active.y1 = ny(y);
                    active.x2 = nx(x); active.y2 = ny(y);
                    if (tool == Anno.PEN) {
                        active.path = new ArrayList<>();
                        active.path.add(new PointF(nx(x), ny(y)));
                    }
                    if (tool == Anno.TEXT && listener != null) listener.onRequestText(active);
                    moving = false;
                }
                lastX = nx(x); lastY = ny(y);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (active == null) return true;
                float cx = nx(x), cy = ny(y);
                if (moving) {
                    active.move(cx - lastX, cy - lastY);
                    lastX = cx; lastY = cy;
                } else if (active.type == Anno.PEN) {
                    active.path.add(new PointF(cx, cy));
                } else if (active.type == Anno.MOSAIC || active.type == Anno.RECT
                        || active.type == Anno.CIRCLE) {
                    active.x2 = cx; active.y2 = cy;
                } else {
                    active.x2 = cx; active.y2 = cy;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (active != null && !moving) {
                    float dx = Math.abs(active.x2 - active.x1), dy = Math.abs(active.y2 - active.y1);
                    if (active.type != Anno.TEXT && dx < 0.01f && dy < 0.01f) {
                        active = null;
                        invalidate();
                        return true;
                    }
                    if (active.type != Anno.TEXT) {
                        annos.add(active);
                        if (active.type == Anno.DIM && (active.value == null || active.value.isEmpty())) {
                            active.value = String.format("%.0f", Math.hypot(dx, dy) * 100);
                        }
                    }
                }
                active = null;
                moving = false;
                invalidate();
                return true;
            }
        }
        return true;
    }

    /** 导出：把原图与标注渲染到 bitmap */
    public Bitmap render(int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(bmp, null, new RectF(0, 0, w, h), bg);
        for (Anno a : annos) a.draw(c, w, h, bmp);
        return out;
    }
}
