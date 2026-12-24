package com.thinker.photomark;

import android.graphics.Canvas;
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
    public float x1, y1, x2, y2;      // 起点/终点 或 外接框；TEXT 用 x1,y1 表示框中心
    public int color = 0xFF38C6F4;
    public float stroke = 0.006f;      // 相对短边
    public String text = "";           // 文字标注内容
    public String value = "";          // 尺寸线数值
    public float scale = 1f;           // 文字字号倍数（拖大小点调整）
    public List<PointF> path;          // 画笔轨迹
    public float tipX = -1, tipY = -1;   // 文字标注箭头尖端（归一化，-1 表示未设置）

    // 文字标注三色：0 表示未设置（沿用单色 color）。注意不透明颜色是负数，
    // 不能用 -1 当哨兵，否则任何实色都会被判成“未设置”。
    public int lineColor = 0;   // 箭头 + 边框
    public int textColor = 0;   // 文字
    public int bgColor = 0;     // 框底色，0 表示未设置

    // 文字排版缓存：内容/字号/画布尺寸不变时复用测量结果，避免每帧 new Paint + measureText
    private String cachedBody;
    private String[] cachedLines;
    private float cacheSize, cacheW, cacheH, cacheMaxW;
    private Paint measurePaint;
    private Paint boxPaint, fillPaint, textPaint;

    /** 文字框字号（像素），随图片短边缩放 */
    public static float textSize(float w, float h) {
        return Math.max(11f, Math.min(w, h) * 0.045f);
    }

    /** 实际字号：基础字号 × 本标注的缩放倍数 */
    public float sizeOf(float w, float h) { return textSize(w, h) * scale; }

    private String[] textLines() {
        String body = text == null || text.isEmpty() ? "文字" : text;
        if (!body.equals(cachedBody)) { cachedBody = body; cachedLines = body.split("\n"); }
        return cachedLines;
    }

    /** 文字框矩形（像素），由文字内容自适应 */
    public RectF textRect(float w, float h) {
        String[] lines = textLines();
        float size = sizeOf(w, h);
        boolean measured = cacheRectValid(size, w, h);
        if (!measured) {
            if (measurePaint == null) measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            measurePaint.setTextSize(size);
            float maxW = 0;
            for (String ln : lines) maxW = Math.max(maxW, measurePaint.measureText(ln));
            cacheMaxW = maxW;
            cacheSize = size; cacheW = w; cacheH = h;
        }
        float pad = size * 1.24f;     // 上下左右留白（比早期版本加一倍）
        float bw = cacheMaxW + pad * 2;
        float bh = lines.length * size * 1.32f + pad * 1.15f;
        float cx = x1 * w, cy = y1 * h;
        return new RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
    }

    private boolean cacheRectValid(float size, float w, float h) {
        return cacheSize == size && cacheW == w && cacheH == h && cachedBody != null;
    }

    public int line() { return lineColor != 0 ? lineColor : color; }
    public int textCol() { return textColor != 0 ? textColor : color; }
    public int bg() { return bgColor != 0 ? bgColor : 0xE60C0F14; }

    /** 是否真的画底色（0 未设置、1 透明 都不画） */
    public boolean hasBg() { return bgColor != 0 && bgColor != 1; }

    /** 是否画边框（未设置过边框色就不画） */
    public boolean hasLine() { return lineColor != 0; }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("t", type);
            if (type == TEXT) {
                o.put("box", box);
                o.put("cx", 1);
                JSONArray c2 = new JSONArray();
                c2.put(line()); c2.put(textCol()); c2.put(bg());
                o.put("c2", c2);
            }
            o.put("x1", x1); o.put("y1", y1); o.put("x2", x2); o.put("y2", y2);
            o.put("c", color); o.put("s", stroke);
            o.put("tx", text == null ? "" : text); o.put("v", value == null ? "" : value);
            o.put("sc", scale);
            if (type == TEXT && tipX >= 0) { o.put("ax", tipX); o.put("ay", tipY); }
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
        a.scale = (float) o.optDouble("sc", 1);
        if (o.has("ax")) { a.tipX = (float) o.optDouble("ax"); a.tipY = (float) o.optDouble("ay"); }
        if (a.type == TEXT) {
            JSONArray c2 = o.optJSONArray("c2");
            if (c2 != null && c2.length() == 3) {
                a.lineColor = c2.optInt(0, a.color);
                a.textColor = c2.optInt(1, a.color);
                a.bgColor = c2.optInt(2, 0xE60C0F14);
            } else {
                // 旧工程：x1,y1~x2,y2 是框的两角，转成中心
                a.lineColor = a.color;
                a.textColor = a.color;
                a.bgColor = 0xE60C0F14;
            }
            if (o.optInt("cx", 0) != 1) {
                float cx = (a.x1 + a.x2) / 2f, cy = (a.y1 + a.y2) / 2f;
                if (a.tipX < 0) { a.tipX = a.x2; a.tipY = a.y1 - 0.06f; }
                a.x1 = cx; a.y1 = cy;
                a.x2 = 0; a.y2 = 0;
            }
        }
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
        if (type == TEXT) return textRect(w, h);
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

    /** 只判文字框本体（不含连线/箭头尖端），点框内才进改文字 */
    public boolean textBodyContains(float px, float py, float w, float h) {
        return type == TEXT && textRect(w, h).contains(px, py);
    }

    public boolean contains(float px, float py, float w, float h) {
        RectF r = bounds(w, h);
        if (type == TEXT) {
            if (r.contains(px, py)) return true;
            if (box && tipX >= 0) {
                if (Math.hypot(px - tipX * w, py - tipY * h) < dp(20)) return true;
                // 框到箭头尖端那段连线（含箭头三角）也要能点中
                PointF a = shaftStart(w, h);
                return distToSeg(px, py, a.x, a.y, tipX * w, tipY * h) < dp(22);
            }
            return false;
        }
        if (type == DIM && labelRect(w, h).contains(px, py)) return true;
        if (type == ARROW || type == DIM || type == PEN) {
            // 线条类：只判「从一端到另一端」这条带子，带宽 ＝ 箭头/笔画自身线宽，不外扩
            float tol = stroke * Math.min(w, h) * 0.5f + dp(6);
            if (type == PEN) {
                return nearLineTol(px, py, w, h, tol)
                        || (path != null && nearPath(px, py, w, h, tol));
            }
            return nearLineTol(px, py, w, h, tol);
        }
        return r.contains(px, py) || (r.width() < dp(28) && nearLine(px, py, w, h));
    }

    /** 文字框指向箭头尖端的连线起点（框边缘上的出框点） */
    public PointF shaftStart(float w, float h) {
        RectF r = textRect(w, h);
        float tx = tipX * w, ty = tipY * h;
        float cx = r.centerX(), cy = r.centerY();
        float dx = tx - cx, dy = ty - cy;
        float ex, ey;
        if (Math.abs(dx) * r.height() > Math.abs(dy) * r.width()) {
            ex = dx > 0 ? r.right : r.left;
            ey = cy + (dx == 0 ? 0 : dy * ((ex - cx) / dx));
        } else {
            ey = dy > 0 ? r.bottom : r.top;
            ex = cx + (dy == 0 ? 0 : dx * ((ey - cy) / dy));
        }
        ey = Math.max(r.top, Math.min(r.bottom, ey));
        ex = Math.max(r.left, Math.min(r.right, ex));
        return new PointF(ex, ey);
    }

    private float distToSeg(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float len2 = dx * dx + dy * dy;
        if (len2 == 0) return (float) Math.hypot(px - ax, py - ay);
        float t = ((px - ax) * dx + (py - ay) * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        return (float) Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    private boolean nearLineTol(float px, float py, float w, float h, float tol) {
        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        return distToSeg(px, py, ax, ay, bx, by) < tol;
    }

    /** 画笔：任意一段笔画离手指够近就算选中 */
    private boolean nearPath(float px, float py, float w, float h, float tol) {
        if (path == null || path.size() < 2) return false;
        for (int i = 1; i < path.size(); i++) {
            PointF a = path.get(i - 1), b = path.get(i);
            if (distToSeg(px, py, a.x * w, a.y * h, b.x * w, b.y * h) < tol) return true;
        }
        return false;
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

    /**
     * 可拖动控制点（像素，相对图片左上角）：
     * 普通标注 0..3 四角；文字标注 0 为框锚点、1 为箭头尖端；画笔没有
     */
    public List<PointF> handles(float w, float h) {
        List<PointF> out = new ArrayList<>();
        if (type == PEN) return out;
        if (type == TEXT) {
            RectF r = textRect(w, h);
            // 大小点：落在框的斜对角外侧；贴边时自动换到另一个斜对角
            float g = handleGap(w, h) * 0.72f;
            float mg = 12f;
            float[][] cand = {
                    {r.right + g, r.bottom + g},   // 右下
                    {r.left - g, r.top - g},       // 左上
                    {r.left - g, r.bottom + g},    // 左下
                    {r.right + g, r.top - g},      // 右上
            };
            float px = r.centerX(), py = Math.max(mg, r.top - handleGap(w, h));
            for (float[] q : cand) {
                if (q[0] >= mg && q[0] <= w - mg && q[1] >= mg && q[1] <= h - mg) {
                    px = q[0]; py = q[1];
                    break;
                }
            }
            out.add(new PointF(px, py));
            if (box && tipX >= 0) out.add(new PointF(tipX * w, tipY * h));
            return out;
        }
        if (type == ARROW || type == DIM) {
            float off = handleGap(w, h) * 0.8f;
            float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
            float dx = bx - ax, dy = by - ay;
            float len = (float) Math.hypot(dx, dy);
            float ux = len < 1f ? 0.707f : dx / len, uy = len < 1f ? 0.707f : dy / len;
            float m = Math.min(w, h) * 0.02f + 6f;
            float x1p = clampPx(ax - ux * off, m, w - m), y1p = clampPx(ay - uy * off, m, h - m);
            float x2p = clampPx(bx + ux * off, m, w - m), y2p = clampPx(by + uy * off, m, h - m);
            out.add(new PointF(x1p, y1p));
            out.add(new PointF(x2p, y2p));
            if (type == DIM) {
                RectF lr = labelRect(w, h);
                float hs = dimSize(w, h);
                out.add(new PointF(lr.centerX(),
                        clampPx(lr.top - hs * 1.15f, 12f, h - 12f)));
            }
            return out;
        }
        out.add(sizeHandle(w, h));
        return out;
    }

    private static float clampPx(float v, float lo, float hi) {
        return hi < lo ? (lo + hi) / 2f : Math.max(lo, Math.min(hi, v));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** 唯一的大小控制点：放在标注外侧（远离标注），按住拉动即改大小 */
    /** 控制点/红叉离标注的距离（像素），随图片尺寸走 */
    public static float handleGap(float w, float h) {
        return Math.max(52f, Math.min(w, h) * 0.07f);
    }

    public PointF sizeHandle(float w, float h) {
        float off = handleGap(w, h);
        if (type == TEXT) {
            RectF r = textRect(w, h);
            return new PointF(r.centerX(), r.top - textSize(w, h) * 1.15f);
        }
        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        float hx, hy;
        if (type == ARROW || type == DIM) {
            float dx = bx - ax, dy = by - ay;
            float len = (float) Math.hypot(dx, dy);
            if (len < 1f) { hx = bx + off; hy = by + off; }
            else { hx = bx + dx / len * off; hy = by + dy / len * off; }
        } else {
            // 矩形/圆形：大小点放在框的斜对角外侧；贴边自动换到另一个斜对角（与文字一致）
            RectF r = bounds(w, h);
            float g = off * 0.72f, mg = 12f;
            float[][] cand = {
                    {r.right + g, r.bottom + g},   // 右下
                    {r.left - g, r.top - g},       // 左上
                    {r.left - g, r.bottom + g},    // 左下
                    {r.right + g, r.top - g},      // 右上
            };
            for (float[] q : cand) {
                if (q[0] >= mg && q[0] <= w - mg && q[1] >= mg && q[1] <= h - mg) {
                    return new PointF(q[0], q[1]);
                }
            }
            return new PointF(Math.max(mg, Math.min(w - mg, r.right + g)),
                    Math.max(mg, Math.min(h - mg, r.bottom + g)));
        }
        float m = Math.min(w, h) * 0.02f + 6f;
        hx = Math.max(m, Math.min(w - m, hx));
        hy = Math.max(m, Math.min(h - m, hy));
        return new PointF(hx, hy);
    }

    /** 拖起点（箭头/尺寸线的另一端）；minPx 仅为防除零的 ε，不设可见长度兜底，固定在终点侧 */
    public void setStartTo(float nx, float ny, float w, float h, float minPx) {
        if (type != ARROW && type != DIM) return;
        float nx0 = clamp01(nx), ny0 = clamp01(ny);
        float dx = (nx0 - x2) * w, dy = (ny0 - y2) * h;
        float len = (float) Math.hypot(dx, dy);
        if (len < minPx) {
            if (len > 0.0001f) {
                float ux = dx / len, uy = dy / len;
                nx0 = x2 + ux * minPx / w;
                ny0 = y2 + uy * minPx / h;
            } else {
                nx0 = x2 - minPx / w;
            }
        }
        x1 = clamp01(nx0);
        y1 = clamp01(ny0);
    }

    /** 拖终点（箭头/尺寸线的另一端）；minPx 仅为防除零的 ε，不设可见长度兜底，固定在起点侧 */
    public void setEndTo(float nx, float ny, float w, float h, float minPx) {
        if (type != ARROW && type != DIM) return;
        float nx0 = clamp01(nx), ny0 = clamp01(ny);
        float dx = (nx0 - x1) * w, dy = (ny0 - y1) * h;
        float len = (float) Math.hypot(dx, dy);
        if (len < minPx) {
            if (len > 0.0001f) {
                float ux = dx / len, uy = dy / len;
                nx0 = x1 + ux * minPx / w;
                ny0 = y1 + uy * minPx / h;
            } else {
                nx0 = x1 + minPx / w;
            }
        }
        x2 = clamp01(nx0);
        y2 = clamp01(ny0);
    }

    /** 尺寸线文字胶囊倍数：0.1 ~ 3.0，默认 1 */
    private float dimScale() {
        return Math.max(0.1f, Math.min(3.0f, scale));
    }

    private float dimSize(float w, float h) {
        return Math.min(w, h) * 0.045f * dimScale();
    }

    /** 拖大小：把“终点/右下角”挪到新位置（归一化），另一头/对角保持不动；minPx 仅为防除零的 ε */
    public void setSizeTo(float nx, float ny, float w, float h, float minPx) {
        if (type == TEXT || type == PEN) return;
        float nx0 = clamp01(nx), ny0 = clamp01(ny);
        float minW = minPx / w, minH = minPx / h;
        if (Math.abs(nx0 - x1) < minW) nx0 = x1 + (nx0 >= x1 ? minW : -minW);
        if (Math.abs(ny0 - y1) < minH) ny0 = y1 + (ny0 >= y1 ? minH : -minH);
        x2 = clamp01(nx0);
        y2 = clamp01(ny0);
    }

    public void setHandle(int idx, float px, float py, float w, float h) {
        if (type == TEXT) {
            if (idx == 0) {
                x1 = px / w;
                y1 = (py + textSize(w, h) * 1.15f) / h;
            } else if (idx == 1) {
                tipX = px / w; tipY = py / h;
            }
            return;
        }
        float nx2 = px / w, ny2 = py / h;
        switch (idx) {
            case 0: x1 = nx2; y1 = ny2; break;
            case 1: x2 = nx2; y2 = ny2; break;
            case 2: x1 = nx2; y2 = ny2; break;
            case 3: x2 = nx2; y1 = ny2; break;
        }
    }

    public void move(float dxN, float dyN) {
        if (type == TEXT) { x1 += dxN; y1 += dyN; return; }   // 框整体移动，箭头不动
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

        float qx = x1 * w, qy = y1 * h, bx = x2 * w, by = y2 * h;
        switch (type) {
            case ARROW:
                shaft(c, p, qx, qy, bx, by);
                break;
            case DIM: {
                // 两头带箭头：线身两端都收进三角
                float ang = (float) Math.atan2(by - qy, bx - qx);
                float back = headLen(p) * 0.78f;
                c.drawLine(qx + back * (float) Math.cos(ang), qy + back * (float) Math.sin(ang),
                        bx - back * (float) Math.cos(ang), by - back * (float) Math.sin(ang), p);
                head(c, p, bx, by, qx, qy);
                head(c, p, qx, qy, bx, by);
                drawLabel(c, w, h);
                break;
            }
            case RECT:
                c.drawRoundRect(new RectF(Math.min(qx, bx), Math.min(qy, by),
                        Math.max(qx, bx), Math.max(qy, by)), 8, 8, p);
                break;
            case CIRCLE: {
                c.drawOval(new RectF(Math.min(qx, bx), Math.min(qy, by),
                        Math.max(qx, bx), Math.max(qy, by)), p);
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

    /** 箭头长度：5.2×线宽，细线时给个下限免得缩成一点 */
    private float headLen(Paint p) { return Math.max(p.getStrokeWidth() * 5.2f, p.getStrokeWidth() * 3f + 4f); }

    /** 直边实心三角箭头；线身由 shaft() 画，收到三角底边里侧，避免尖端糊住 */
    private void head(Canvas c, Paint p, float fx, float fy, float tx, float ty) {
        float ang = (float) Math.atan2(ty - fy, tx - fx);
        float len = headLen(p);
        float hw = len * 0.40f;
        float nx = (float) -Math.sin(ang), ny = (float) Math.cos(ang);
        float bx = tx - len * (float) Math.cos(ang), by = ty - len * (float) Math.sin(ang);
        Path pa = new Path();
        pa.moveTo(tx, ty);
        pa.lineTo(bx + hw * nx, by + hw * ny);
        pa.lineTo(bx - hw * nx, by - hw * ny);
        pa.close();
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.drawPath(pa, f);
    }

    /** 线身：从起点画到离尖端 0.78 个箭头长度处（探进三角 0.22），再画箭头 */
    private void shaft(Canvas c, Paint p, float fx, float fy, float tx, float ty) {
        float ang = (float) Math.atan2(ty - fy, tx - fx);
        float back = headLen(p) * 0.78f;
        float ex = tx - back * (float) Math.cos(ang), ey = ty - back * (float) Math.sin(ang);
        c.drawLine(fx, fy, ex, ey, p);
        head(c, p, fx, fy, tx, ty);
    }

    /** 只用于编辑时预览：空数值框里显示「请输入」，导出不画 */
    public boolean placeholder = false;

    /** 尺寸线数值文案（默认空：不显示任何数字） */
    public String labelText() {
        return value == null ? "" : value.trim();
    }

    /** 尺寸线数值底框（像素）：随文字长度自适应，居中显示 */
    public RectF labelRect(float w, float h) {
        float size = dimSize(w, h);
        if (measurePaint == null) measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint t = measurePaint;
        t.setTextSize(size);
        String txt = labelText();
        float tw = t.measureText(txt);
        float padX = size * 0.62f, padY = size * 0.44f;
        // 没数字时留一个小空框，点了能输
        float cw;
        if (txt.isEmpty()) {
            cw = t.measureText("请输入") + padX * 2;
        } else {
            cw = tw + padX * 2;
        }
        float ch = size + padY * 2;
        float ax = x1 * w, ay = y1 * h, bx = x2 * w, by = y2 * h;
        float mx = (ax + bx) / 2, my = (ay + by) / 2;
        float off = Math.min(w, h) * 0.035f;

        float dx = bx - ax, dy = by - ay;
        float len = (float) Math.hypot(dx, dy);
        float cx, cy;
        if (len < 1f) {
            cx = mx; cy = my;
        } else {
            // 沿尺寸线的法线往下方挪：水平时就是原来的正下方距离，
            // 斜线时框边贴着线走，越接近垂直越收向中点，垂直时与中点重合
            float nx0 = -dy / len, ny0 = dx / len;
            float nx = ny0 < 0 ? -nx0 : nx0;
            float ny = Math.abs(ny0);
            float hx = Math.abs(dx) / len;                      // 1＝水平，0＝垂直
            float k = Math.max(0f, Math.min(1f, (hx - 0.10f) / 0.28f));
            float sup = (Math.abs(nx) * cw + Math.abs(ny) * ch) / 2f;  // 轴对齐框在法线上的半宽
            // 平行/垂直保持原距离；斜线时把间隙收到约 0.1cm，框贴着线走
            float gap = (hx > 0.995f) ? off : dp(6.3f);   // 斜线间隙 0.1cm（6.3dp），水平保持原距离
            float d = k * (sup + gap);
            cx = mx + nx * d;
            cy = my + ny * d;
        }
        float cxMin = cw / 2f + size * 0.2f, cxMax = w - cw / 2f - size * 0.2f;
        if (cxMax < cxMin) cx = w / 2f; else cx = Math.max(cxMin, Math.min(cxMax, cx));
        cy = Math.max(ch / 2f + 2f, Math.min(h - ch / 2f - 2f, cy));
        return new RectF(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f);
    }

    private void drawLabel(Canvas c, float w, float h) {
        RectF lr = labelRect(w, h);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setStyle(Paint.Style.FILL);
        t.setColor(color);                       // 底色＝线的颜色
        c.drawRoundRect(lr, lr.height() * 0.38f, lr.height() * 0.38f, t);
        String txt = labelText();
        boolean hint = false;
        if (txt.isEmpty()) {
            if (!placeholder) return;
            txt = "请输入";
            hint = true;
        }
        t.setTextSize(dimSize(w, h));
        t.setTextAlign(Paint.Align.LEFT);
        t.setColor(contrastOn(color));           // 文字自动反差
        if (hint) t.setAlpha(0xD0);
        // 用真实墨迹框居中（ascent/descent 是中文字体的 em 框，数字会偏上）
        android.graphics.Rect tb = new android.graphics.Rect();
        t.getTextBounds(txt, 0, txt.length(), tb);
        float tx = lr.centerX() - (tb.left + tb.right) / 2f;
        float base = lr.centerY() - (tb.top + tb.bottom) / 2f;
        c.drawText(txt, tx, base, t);
    }

    /** 与给定底色反差最大的文字色 */
    public static int contrastOn(int bg) {
        int r = (bg >> 16) & 0xFF, g = (bg >> 8) & 0xFF, b = bg & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        return lum > 0.6 ? 0xFF0C0F14 : 0xFFFFFFFF;
    }

    /** 弧形圆角：四角用弧线过渡 */
    private void roundRectArc(Canvas c, RectF r, float rad, Paint p) {
        Path pa = new Path();
        pa.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.drawPath(pa, p);
    }

    private void drawTextBox(Canvas c, float w, float h) {
        drawArrow(c, w, h);
        drawBox(c, w, h);
    }

    /** 仅画指示箭头与连线（拖拽替身时箭头保留矢量） */
    public void drawArrow(Canvas c, float w, float h) {
        if (!box || tipX < 0) return;
        if (boxPaint == null) {
            boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            boxPaint.setStrokeCap(Paint.Cap.ROUND);
            boxPaint.setStrokeJoin(Paint.Join.ROUND);
        }
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setColor(line());
        boxPaint.setStrokeWidth(Math.max(2f, stroke * Math.min(w, h)));
        PointF st = shaftStart(w, h);
        shaft(c, boxPaint, st.x, st.y, tipX * w, tipY * h);
    }

    /** 仅画底框、边框与文字（拖拽时这部分离屏缓存成位图） */
    public void drawBox(Canvas c, float w, float h) {
        RectF r = textRect(w, h);
        float size = sizeOf(w, h);
        float rad = Math.max(7f, size * 0.62f);

        if (boxPaint == null) {
            boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            boxPaint.setStrokeCap(Paint.Cap.ROUND);
            boxPaint.setStrokeJoin(Paint.Join.ROUND);
        }
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setColor(line());
        boxPaint.setStrokeWidth(Math.max(2f, stroke * Math.min(w, h)));
        Paint s = boxPaint;

        if (box) {
            if (fillPaint == null) fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(bg());
            roundRectArc(c, r, rad, fillPaint);
            roundRectArc(c, r, rad, s);
        } else {
            // 无框文字：可单独加底色 / 边框，都贴着文字本身
            RectF br = new RectF(r.left + size * 0.52f, r.top + size * 0.16f,
                    r.right - size * 0.52f, r.bottom - size * 0.16f);
            float brRad = Math.max(4f, size * 0.34f);
            if (hasBg()) {
                if (fillPaint == null) fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                fillPaint.setStyle(Paint.Style.FILL);
                fillPaint.setColor(bg());
                roundRectArc(c, br, brRad, fillPaint);
            }
            if (hasLine()) roundRectArc(c, br, brRad, s);
        }

        if (textPaint == null) {
            textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTextAlign(Paint.Align.CENTER);
        }
        textPaint.setColor(textCol());
        textPaint.setTextSize(size);
        String[] lines = textLines();
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float lh = size * 1.32f;
        float total = lines.length * lh;
        float baseY = r.centerY() - total / 2f + lh / 2f - (fm.ascent + fm.descent) / 2f;
        for (int i = 0; i < lines.length; i++) {
            c.drawText(lines[i], r.centerX(), baseY + i * lh, textPaint);
        }
    }

    private void drawMosaic(Canvas c, float w, float h, android.graphics.Bitmap src) {
        if (src == null) return;
        float l = Math.min(x1, x2) * w, t = Math.min(y1, y2) * h;
        float r = Math.max(x1, x2) * w, b = Math.max(y1, y2) * h;
        if (r - l < 4 || b - t < 4) return;
        // 块更大：短边约 60 格（上一版 100 格偏碎）
        float base = Math.max(7f, Math.min(w, h) / 60f);
        Paint p = new Paint();
        p.setFilterBitmap(false);
        int srcW = src.getWidth(), srcH = src.getHeight();
        int gy = 0;
        for (float y = t; y < b; y += base) {
            int rh = mix(0, gy);
            // 每行整体横向错位，看起来更乱
            float rowShift = (((rh >> 4) & 7) - 3.5f) / 3.5f * base * 0.7f;
            int gx = 0;
            for (float x = l; x < r; ) {
                int hs = mix(gx, gy);
                float cw = Math.min(r - x, base * (0.6f + (hs & 7) * 0.17f));
                float ch = Math.min(b - y, base * (0.6f + ((hs >> 3) & 7) * 0.17f));
                float jx = (((hs >> 6) & 7) - 3.5f) / 3.5f * base * 0.6f + rowShift;
                float jy = (((hs >> 9) & 7) - 3.5f) / 3.5f * base * 0.6f;
                int px = (int) ((x + cw / 2f + jx) / w * srcW);
                int py = (int) ((y + ch / 2f + jy) / h * srcH);
                px = Math.max(0, Math.min(srcW - 1, px));
                py = Math.max(0, Math.min(srcH - 1, py));
                p.setColor(src.getPixel(px, py));
                c.drawRect(x, y, x + cw, y + ch, p);
                x += cw;
                gx++;
            }
            gy++;
        }
    }

    /** 坐标散列：同一格每次都得到同一个随机值，预览和导出结果一致 */
    private static int mix(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return h ^ (h >>> 16);
    }
}
