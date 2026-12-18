package com.thinker.photomark;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 一个标注对象：坐标全部归一化到 0~1，随图片尺寸缩放 */
public class Anno {
    public static final int ARROW = 0, DIM = 1, RECT = 2, CIRCLE = 3,
            TEXT = 4, PEN = 5, MOSAIC = 6;

    public int type;
    public boolean box = true;      // 文字是否带圆角框+指示箭头
    public float x1, y1, x2, y2;      // 起点/终点 或 外接框
    public int color = 0xFF38C6F4;
    public float stroke = 0.006f;      // 相对短边
    public String text = "";           // 文字标注内容
    public String value = "";          // 尺寸线数值
    public List<PointF> path;          // 画笔轨迹

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("t", type);
        if (type == TEXT) o.put("box", box);
            o.put("x1", x1); o.put("y1", y1); o.put("x2", x2); o.put("y2", y2);
            o.put("c", color); o.put("s", stroke);
            o.put("tx", text); o.put("v", value);
            if (path != null) {
                JSONArray a = new JSONArray();
                for (PointF p : path) { a.put(p.x); a.put(p.y); }
                o.put("p", a);
            }
            return o;
        } catch (Exception e) { return new JSONObject(); }
    }

    public static Anno fromJson(JSONObject o) {
        Anno a = new Anno();
        a.type = o.optInt("t");
        a.box = o.optBoolean("box", true);
        a.x1 = (float) o.optDouble("x1"); a.y1 = (float) o.optDouble("y1");
        a.x2 = (float) o.optDouble("x2"); a.y2 = (float) o.optDouble("y2");
        a.color = o.optInt("c", 0xFF38C6F4);
        a.stroke = (float) o.optDouble("s", 0.006);
        a.text = o.optString("tx");
        a.value = o.optString("v");
        JSONArray p = o.optJSONArray("p");
        if (p != null) {
            a.path = new ArrayList<>();
            for (int i = 0; i + 1 < p.length(); i += 2) {
                a.path.add(new PointF((float) p.optDouble(i), (float) p.optDouble(i + 1)));
            }
        }
        return a;
    }

    public static JSONArray listToJson(List<Anno> list) {
        JSONArray arr = new JSONArray();
        for (Anno a : list) arr.put(a.toJson());
        return arr;
    }

    public static List<Anno> listFromJson(String s) {
        List<Anno> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) out.add(fromJson(arr.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    public RectF bounds(float w, float h) {
        RectF r = new RectF(Math.min(x1, x2), Math.min(y1, y2),
                Math.max(x1, x2), Math.max(y1, y2));
        if (type == PEN && path != null && !path.isEmpty()) {
            r = new RectF(path.get(0).x, path.get(0).y, path.get(0).x, path.get(0).y);
            for (PointF p : path) {
                r.left = Math.min(r.left, p.x); r.top = Math.min(r.top, p.y);
                r.right = Math.max(r.right, p.x); r.bottom = Math.max(r.bottom, p.y);
            }
            return new RectF(r.left * w, r.top * h, r.right * w, r.bottom * h);
        }
        return new RectF(r.left * w, r.top * h, r.right * w, r.bottom * h);
    }

    public boolean contains(float px, float py, float w, float h) {
        RectF r = bounds(w, h);
        float pad = Math.max(r.width(), r.height()) * 0.08f + dp(18);
        return r.contains(px, py) || (r.width() < dp(28) && nearLine(px, py, w, h));
    }

    private boolean nearLine(float px, float py, float w, float h) {
        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        float dx = bx - ax, dy = by - ay;
        float len2 = dx * dx + dy * dy;
        if (len2 == 0) return false;
        float t = ((px - ax) * dx + (py - ay) * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        float cx = ax + t * dx, cy = ay + t * dy;
        return Math.hypot(px - cx, py - cy) < dp(26);
    }

    private float dp(float v) { return v * 3f; }

    public void move(float dxN, float dyN) {
        x1 += dxN; y1 += dyN; x2 += dxN; y2 += dyN;
        if (path != null) for (PointF p : path) { p.x += dxN; p.y += dyN; }
    }

    public void draw(Canvas c, float w, float h, android.graphics.Bitmap src) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        p.setStrokeWidth(stroke * Math.min(w, h));

        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        switch (type) {
            case ARROW:
                c.drawLine(ax, ay, bx, by, p);
                head(c, p, ax, ay, bx, by);
                break;
            case DIM: {
                c.drawLine(ax, ay, bx, by, p);
                head(c, p, bx, by, ax, ay);
                head(c, p, ax, ay, bx, by);
                int ticks = (int) (Math.min(w, h) / (stroke * Math.min(w, h) * 6));
                drawLabel(c, p, ax, ay, bx, by, w, h);
                break;
            }
            case RECT:
                c.drawRoundRect(new RectF(Math.min(ax, bx), Math.min(ay, by),
                        Math.max(ax, bx), Math.max(ay, by)), 8, 8, p);
                break;
            case CIRCLE: {
                float rx = Math.abs(bx - ax) / 2, ry = Math.abs(by - ay) / 2;
                c.drawOval(new RectF(Math.min(ax, bx), Math.min(ay, by),
                        Math.max(ax, bx), Math.max(ay, by)), p);
                break;
            }
            case TEXT: drawTextBox(c, w, h);
                break;
            case PEN:
                if (path != null && path.size() > 1) {
                    Path pa = new Path();
                    pa.moveTo(path.get(0).x * w, path.get(0).y * h);
                    for (int i = 1; i < path.size(); i++) pa.lineTo(path.get(i).x * w, path.get(i).y * h);
                    c.drawPath(pa, p);
                }
                break;
            case MOSAIC:
                drawMosaic(c, w, h, src);
                break;
        }
    }

    private void head(Canvas c, Paint p, float fx, float fy, float tx, float ty) {
        float ang = (float) Math.atan2(ty - fy, tx - fx);
        float len = p.getStrokeWidth() * 4.2f;
        float spread = (float) Math.toRadians(26);
        Path pa = new Path();
        pa.moveTo(tx, ty);
        pa.lineTo(tx - len * (float) Math.cos(ang - spread), ty - len * (float) Math.sin(ang - spread));
        pa.lineTo(tx - len * (float) Math.cos(ang + spread), ty - len * (float) Math.sin(ang + spread));
        pa.close();
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.drawPath(pa, f);
    }

    private void drawLabel(Canvas c, Paint p, float ax, float ay, float bx, float by, float w, float h) {
        if (value == null || value.isEmpty()) return;
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(color);
        t.setTextSize(Math.min(w, h) * 0.045f);
        t.setTextAlign(Paint.Align.CENTER);
        float mx = (ax + bx) / 2, my = (ay + by) / 2;
        float off = Math.min(w, h) * 0.035f;
        float tw = t.measureText(value);
        float th = t.getTextSize();
        boolean below = my + off + th > h;
        float ty = below ? my - off : my + off + th * 0.6f;
        float tx = Math.max(tw / 2 + 6, Math.min(w - tw / 2 - 6, mx));
        t.setStyle(Paint.Style.FILL);
        t.setColor(0xCC0C0F14);
        c.drawRoundRect(new RectF(tx - tw / 2 - th * 0.3f, ty - th * 0.95f,
                tx + tw / 2 + th * 0.3f, ty + th * 0.25f), th * 0.35f, th * 0.35f, t);
        t.setColor(color);
        c.drawText(value, tx, ty - th * 0.22f, t);
    }

    private void drawTextBox(Canvas c, float w, float h) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setStyle(Paint.Style.FILL);
        f.setColor(0xE60C0F14);
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setColor(color);
        s.setStrokeWidth(stroke * Math.min(w, h));
        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        RectF r = new RectF(Math.min(ax, bx), Math.min(ay, by), Math.max(ax, bx), Math.max(ay, by));
        float rad = Math.min(w, h) * 0.02f;
        if (box) c.drawRoundRect(r, rad, rad, f);
        if (box) c.drawRoundRect(r, rad, rad, s);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(color);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(Math.min(w, h) * 0.042f);
        String[] lines = text.split("\n");
        float lh = t.getTextSize() * 1.32f;
        float startY = r.centerY() - (lines.length - 1) * lh / 2 + t.getTextSize() * 0.35f;
        for (int i = 0; i < lines.length; i++) {
            c.drawText(lines[i], r.centerX(), startY + i * lh, t);
        }
        if (!box) return;
        // 指示箭头：从框边中点指向图片外
        float ex = r.centerX() + r.width() * 0.55f, ey = r.top - r.height() * 0.35f;
        Paint ap = new Paint(s);
        c.drawLine(r.centerX(), r.top, ex, ey, ap);
        head(c, ap, r.centerX(), r.top, ex, ey);
    }

    private void drawMosaic(Canvas c, float w, float h, android.graphics.Bitmap src) {
        if (src == null) return;
        float l = Math.min(x1, x2) * w, t = Math.min(y1, y2) * h;
        float r = Math.max(x1, x2) * w, b = Math.max(y1, y2) * h;
        if (r - l < 4 || b - t < 4) return;
        float cell = Math.max(10f, Math.min(w, h) / 42f);
        Paint p = new Paint();
        p.setFilterBitmap(false);
        for (float y = t; y < b; y += cell) {
            for (float x = l; x < r; x += cell) {
                int px = (int) (x / w * src.getWidth());
                int py = (int) (y / h * src.getHeight());
                px = Math.max(0, Math.min(src.getWidth() - 1, px));
                py = Math.max(0, Math.min(src.getHeight() - 1, py));
                p.setColor(src.getPixel(px, py));
                c.drawRect(x, y, Math.min(x + cell, r), Math.min(y + cell, b), p);
            }
        }
    }
}
