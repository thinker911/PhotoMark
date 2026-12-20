package com.thinker.photomark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** 用代码画图标，避免引入图片资源与第三方库；线宽统一 1.7/16 */
public class Icons {
    public static final int CAMERA = 0, GALLERY = 1, BACK = 2, UNDO = 3, REDO = 4,
            SAVE = 5, TRASH = 6, MORE = 7, SEARCH = 8, GRID = 9,
            T_ARROW = 10, T_DIM = 11, T_RECT = 12, T_CIRCLE = 13, T_TEXTBOX = 14,
            T_TEXT = 15, T_PEN = 16, T_MOSAIC = 17, PLUS = 18, PENCIL = 19, CHECK = 20, DRAG = 21, UPLOAD = 22, GEAR = 23, X = 24, DOWNLOAD = 25, REFRESH = 26, CHECK_ALL = 27, CIRCLE = 28, CIRCLE_CHECK = 29, RESTORE = 30;

    private static final android.util.LruCache<String, Bitmap> CACHE =
            new android.util.LruCache<>(64);

    /** 图标按 类型+颜色+尺寸 缓存，避免每次建页都重画一遍 */
    public static Bitmap make(Context c, int type, int color, int sizePx) {
        String key = type + "|" + color + "|" + sizePx;
        Bitmap hit = CACHE.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        Bitmap b = makeRaw(c, type, color, sizePx);
        if (b != null) {
            b = centerIcon(b);            // 按墨迹外框重新对中，五个顶栏图标同一水平线
            CACHE.put(key, b);
        }
        return b;
    }

    /** 把图标墨迹的几何中心挪到位图中心，避免各图标视觉高低不一 */
    private static Bitmap centerIcon(Bitmap src) {
        int s = src.getWidth();
        int minX = s, minY = s, maxX = -1, maxY = -1;
        int[] px = new int[s * s];
        src.getPixels(px, 0, s, 0, 0, s, s);
        for (int y = 0; y < s; y++) {
            int row = y * s;
            for (int x = 0; x < s; x++) {
                if ((px[row + x] >>> 24) > 6) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return src;
        float dx = s / 2f - (minX + maxX + 1) / 2f;
        float dy = s / 2f - (minY + maxY + 1) / 2f;
        if (Math.abs(dx) < 0.5f && Math.abs(dy) < 0.5f) return src;
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, dx, dy, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        return out;
    }

    private static Bitmap makeRaw(Context c, int type, int color, int sizePx) {
        int s = sizePx;
        Bitmap tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Bitmap b = drawIcon(tmp, type, color, s);
        return center(b);
    }

    /** 按真实墨迹外框把图标挪到画布正中心，保证一排图标的中心点在同一条水平线上 */
    private static Bitmap center(Bitmap src) {
        int s = src.getWidth();
        int[] px = new int[s * s];
        src.getPixels(px, 0, s, 0, 0, s, s);
        int minX = s, minY = s, maxX = -1, maxY = -1;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                if ((px[y * s + x] >>> 24) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0) return src;
        float dx = (s - 1) / 2f - (minX + maxX) / 2f;
        float dy = (s - 1) / 2f - (minY + maxY) / 2f;
        if (Math.abs(dx) < 0.5f && Math.abs(dy) < 0.5f) return src;
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawBitmap(src, dx, dy, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        return out;
    }

    private static Bitmap drawIcon(Bitmap b, int type, int color, int s) {
        Canvas cv = new Canvas(b);
        float u = s / 24f;                     // 以 24 网格设计
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f * u);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        RectF r;

        switch (type) {
            case CAMERA:
                r = new RectF(2.5f * u, 6.5f * u, 21.5f * u, 19.5f * u);
                cv.drawRoundRect(r, 3 * u, 3 * u, p);
                cv.drawCircle(12 * u, 13 * u, 3.6f * u, p);
                cv.drawLine(9 * u, 6.5f * u, 10 * u, 4 * u, p);
                cv.drawLine(10 * u, 4 * u, 14 * u, 4 * u, p);
                cv.drawLine(14 * u, 4 * u, 15 * u, 6.5f * u, p);
                break;
            case GALLERY:
                cv.drawRoundRect(new RectF(3 * u, 5 * u, 21 * u, 19 * u), 3 * u, 3 * u, p);
                cv.drawCircle(8.5f * u, 9.5f * u, 1.6f * u, f);
                {
                    Path pa = new Path();
                    pa.moveTo(4.5f * u, 17.5f * u);
                    pa.lineTo(10 * u, 11.5f * u);
                    pa.lineTo(14 * u, 15.5f * u);
                    pa.lineTo(16.5f * u, 13 * u);
                    pa.lineTo(20 * u, 17.5f * u);
                    cv.drawPath(pa, p);
                }
                break;
            case BACK:
                cv.drawLine(14.5f * u, 5 * u, 7.5f * u, 12 * u, p);
                cv.drawLine(7.5f * u, 12 * u, 14.5f * u, 19 * u, p);
                break;
            case UNDO:
                drawUndo(cv, p, u, false);
                break;
            case REDO:
                drawUndo(cv, p, u, true);
                break;
            case SAVE:
                cv.drawLine(4 * u, 12.5f * u, 9.5f * u, 18 * u, p);
                cv.drawLine(9.5f * u, 18 * u, 20 * u, 7 * u, p);
                break;
            case TRASH:
                cv.drawLine(4.5f * u, 7 * u, 19.5f * u, 7 * u, p);
                cv.drawLine(9.5f * u, 7 * u, 10.2f * u, 4.6f * u, p);
                cv.drawLine(10.2f * u, 4.6f * u, 13.8f * u, 4.6f * u, p);
                cv.drawLine(13.8f * u, 4.6f * u, 14.5f * u, 7 * u, p);
                cv.drawRoundRect(new RectF(6.5f * u, 7 * u, 17.5f * u, 19.5f * u), 2 * u, 2 * u, p);
                break;
            case MORE:
                cv.drawCircle(6 * u, 12 * u, 1.5f * u, f);
                cv.drawCircle(12 * u, 12 * u, 1.5f * u, f);
                cv.drawCircle(18 * u, 12 * u, 1.5f * u, f);
                break;
            case SEARCH:
                cv.drawCircle(10.5f * u, 10.5f * u, 5.5f * u, p);
                cv.drawLine(14.8f * u, 14.8f * u, 19.5f * u, 19.5f * u, p);
                break;
            case GRID:
                for (int i = 0; i < 2; i++)
                    for (int j = 0; j < 2; j++)
                        cv.drawRoundRect(new RectF((4 + i * 8.5f) * u, (4 + j * 8.5f) * u,
                                (11 + i * 8.5f) * u, (11 + j * 8.5f) * u), 2 * u, 2 * u, p);
                break;
            case T_ARROW:
                cv.drawLine(5 * u, 18 * u, 17.5f * u, 7 * u, p);
                cv.drawLine(17.5f * u, 7 * u, 12.5f * u, 7.4f * u, p);
                cv.drawLine(17.5f * u, 7 * u, 17 * u, 12 * u, p);
                break;
            case T_DIM:
                cv.drawLine(4 * u, 12 * u, 20 * u, 12 * u, p);
                cv.drawLine(4 * u, 8.5f * u, 4 * u, 15.5f * u, p);
                cv.drawLine(20 * u, 8.5f * u, 20 * u, 15.5f * u, p);
                cv.drawLine(4 * u, 12 * u, 7.5f * u, 10 * u, p);
                cv.drawLine(4 * u, 12 * u, 7.5f * u, 14 * u, p);
                cv.drawLine(20 * u, 12 * u, 16.5f * u, 10 * u, p);
                cv.drawLine(20 * u, 12 * u, 16.5f * u, 14 * u, p);
                break;
            case T_RECT:
                cv.drawRoundRect(new RectF(4 * u, 6 * u, 20 * u, 18 * u), 2 * u, 2 * u, p);
                break;
            case T_CIRCLE:
                cv.drawCircle(12 * u, 12 * u, 7.5f * u, p);
                break;
            case T_TEXTBOX:
                // 圆角文字框 + 两行文字 + 左上斜箭头指向框
                cv.drawRoundRect(new RectF(7.4f * u, 7.4f * u, 21.2f * u, 19.6f * u),
                        2.2f * u, 2.2f * u, p);
                cv.drawLine(10.8f * u, 11 * u, 16.6f * u, 11 * u, p);
                cv.drawLine(10.8f * u, 14.2f * u, 14.4f * u, 14.2f * u, p);
                cv.drawLine(3 * u, 3.4f * u, 7.2f * u, 7.6f * u, p);
                cv.drawLine(3 * u, 3.4f * u, 5.8f * u, 4.4f * u, p);
                cv.drawLine(3 * u, 3.4f * u, 4.4f * u, 6.2f * u, p);
                break;
            case T_TEXT:
                cv.drawLine(5 * u, 6.5f * u, 19 * u, 6.5f * u, p);
                cv.drawLine(12 * u, 6.5f * u, 12 * u, 18.5f * u, p);
                cv.drawLine(8.5f * u, 18.5f * u, 15.5f * u, 18.5f * u, p);
                break;
            case T_PEN:
                cv.drawLine(5 * u, 19 * u, 8 * u, 18 * u, p);
                cv.drawLine(8 * u, 18 * u, 18.5f * u, 7.5f * u, p);
                cv.drawLine(18.5f * u, 7.5f * u, 15.5f * u, 5 * u, p);
                cv.drawLine(15.5f * u, 5 * u, 5 * u, 15.5f * u, p);
                cv.drawLine(5 * u, 15.5f * u, 5 * u, 19 * u, p);
                break;
            case T_MOSAIC:
                for (int i = 0; i < 3; i++)
                    for (int j = 0; j < 3; j++)
                        if ((i + j) % 2 == 0)
                            cv.drawRect(new RectF((4 + i * 5.4f) * u, (4 + j * 5.4f) * u,
                                    (4 + i * 5.4f + 5.4f) * u, (4 + j * 5.4f + 5.4f) * u), f);
                break;
            case PLUS:
                cv.drawLine(12 * u, 5 * u, 12 * u, 19 * u, p);
                cv.drawLine(5 * u, 12 * u, 19 * u, 12 * u, p);
                break;
            case PENCIL:
                cv.drawLine(5 * u, 19 * u, 7.5f * u, 18.2f * u, p);
                cv.drawLine(7.5f * u, 18.2f * u, 18 * u, 7.7f * u, p);
                cv.drawLine(18 * u, 7.7f * u, 15.8f * u, 5.5f * u, p);
                cv.drawLine(15.8f * u, 5.5f * u, 5.3f * u, 16 * u, p);
                cv.drawLine(5.3f * u, 16 * u, 5 * u, 19 * u, p);
                break;
            case DRAG:
                cv.drawLine(7 * u, 8 * u, 17 * u, 8 * u, p);
                cv.drawLine(7 * u, 12 * u, 17 * u, 12 * u, p);
                cv.drawLine(7 * u, 16 * u, 17 * u, 16 * u, p);
                break;
            case UPLOAD:
                cv.drawLine(12 * u, 16 * u, 12 * u, 5 * u, p);
                cv.drawLine(8.6f * u, 8.4f * u, 12 * u, 5 * u, p);
                cv.drawLine(15.4f * u, 8.4f * u, 12 * u, 5 * u, p);
                cv.drawLine(5 * u, 15 * u, 5 * u, 19.5f * u, p);
                cv.drawLine(5 * u, 19.5f * u, 19 * u, 19.5f * u, p);
                cv.drawLine(19 * u, 19.5f * u, 19 * u, 15 * u, p);
                break;
            case GEAR: {
                Path gp = new Path();
                float[] angs = {-16f, -9f, 9f, 16f};
                float Ri = 7.0f * u, Ro = 9.7f * u;
                for (int i = 0; i < 8; i++) {
                    float base = i * 45f;
                    for (int k = 0; k < 4; k++) {
                        double a = Math.toRadians(base + angs[k]);
                        float rr = k == 1 || k == 2 ? Ro : Ri;
                        float xx = (float) (12 * u + rr * Math.cos(a));
                        float yy = (float) (12 * u + rr * Math.sin(a));
                        if (i == 0 && k == 0) gp.moveTo(xx, yy); else gp.lineTo(xx, yy);
                    }
                }
                gp.close();
                cv.drawPath(gp, p);
                cv.drawCircle(12 * u, 12 * u, 3.1f * u, p);
                break;
            }
            case DOWNLOAD:
                cv.drawLine(12 * u, 4 * u, 12 * u, 13.6f * u, p);
                cv.drawLine(8.5f * u, 10.1f * u, 12 * u, 13.6f * u, p);
                cv.drawLine(15.5f * u, 10.1f * u, 12 * u, 13.6f * u, p);
                cv.drawLine(5 * u, 15.6f * u, 5 * u, 19.5f * u, p);
                cv.drawLine(5 * u, 19.5f * u, 19 * u, 19.5f * u, p);
                cv.drawLine(19 * u, 19.5f * u, 19 * u, 15.6f * u, p);
                break;
            case REFRESH: {
                // 圆环 + 箭头：箭头两条边从圆弧终点按切线方向张开，确保贴在圆的端点上
                float cx = 12f * u, cy = 12f * u, rr = 6.4f * u;
                float a0 = 22f, a1 = 330f;
                RectF arcR = new RectF(cx - rr, cy - rr, cx + rr, cy + rr);
                Path rp = new Path();
                rp.addArc(arcR, a0, a1 - a0);
                cv.drawPath(rp, p);
                double th = Math.toRadians(a1);
                float ex = cx + rr * (float) Math.cos(th);
                float ey = cy + rr * (float) Math.sin(th);
                double tan = Math.atan2(Math.cos(th), -Math.sin(th));  // 顺时针切向
                float L = 3.4f * u;
                for (int k = -1; k <= 1; k += 2) {
                    double ang = tan + Math.PI + k * Math.toRadians(34);
                    cv.drawLine(ex, ey, ex + L * (float) Math.cos(ang),
                            ey + L * (float) Math.sin(ang), p);
                }
                break;
            }
            case RESTORE: {
                // 逆时针回环（留缺口）+ 实心三角箭头 + 钟表指针：恢复 = 回到某一时刻
                float cx = 12f * u, cy = 12f * u, rr = 7.0f * u;
                float a0 = 64f, a1 = 332f;
                Path rp = new Path();
                rp.addArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), a0, a1 - a0);
                cv.drawPath(rp, p);
                double th = Math.toRadians(a0);
                float ex = cx + rr * (float) Math.cos(th);
                float ey = cy + rr * (float) Math.sin(th);
                double tan = Math.atan2(-Math.cos(th), Math.sin(th));   // 逆时针切向
                float L = 3.0f * u, w = 1.7f * u;
                float tx = ex + L * (float) Math.cos(tan + Math.PI);
                float ty = ey + L * (float) Math.sin(tan + Math.PI);
                float nx = -(float) Math.sin(tan), ny = (float) Math.cos(tan);
                Path head = new Path();
                head.moveTo(tx, ty);
                head.lineTo(ex + nx * w, ey + ny * w);
                head.lineTo(ex - nx * w, ey - ny * w);
                head.close();
                Paint hp = new Paint(p);
                hp.setStyle(Paint.Style.FILL);
                cv.drawPath(head, hp);
                // 钟表指针：分针朝上 3.3u，时针朝右下 2.5u
                cv.drawLine(cx, cy, cx, cy - 3.3f * u, p);
                cv.drawLine(cx, cy, cx + 2.5f * u, cy + 1.0f * u, p);
                break;
            }
            case X:
                cv.drawLine(6.5f * u, 6.5f * u, 17.5f * u, 17.5f * u, p);
                cv.drawLine(17.5f * u, 6.5f * u, 6.5f * u, 17.5f * u, p);
                break;
            case CIRCLE:
                // 空心圆：全选入口
                cv.drawCircle(12f * u, 12f * u, 8.2f * u, p);
                break;
            case CIRCLE_CHECK: {
                // 实心圆 + 勾：已全选
                Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
                fp.setStyle(Paint.Style.FILL);
                fp.setColor(color);
                cv.drawCircle(12f * u, 12f * u, 8.6f * u, fp);
                Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
                cp.setStyle(Paint.Style.STROKE);
                cp.setStrokeWidth(p.getStrokeWidth());
                cp.setStrokeCap(Paint.Cap.ROUND);
                cp.setStrokeJoin(Paint.Join.ROUND);
                cp.setColor(0xFF05222E);
                cv.drawLine(7.8f * u, 12.2f * u, 10.8f * u, 15.2f * u, cp);
                cv.drawLine(10.8f * u, 15.2f * u, 16.4f * u, 8.8f * u, cp);
                break;
            }
            case CHECK_ALL:
                // 全选：左侧双勾 + 右侧两条列表线
                cv.drawLine(3f * u, 8.5f * u, 6f * u, 11.5f * u, p);
                cv.drawLine(6f * u, 11.5f * u, 10.5f * u, 5.5f * u, p);
                cv.drawLine(3f * u, 17f * u, 6f * u, 20f * u, p);
                cv.drawLine(6f * u, 20f * u, 10.5f * u, 14f * u, p);
                cv.drawLine(14f * u, 8f * u, 20.5f * u, 8f * u, p);
                cv.drawLine(14f * u, 16.5f * u, 20.5f * u, 16.5f * u, p);
                break;
            case CHECK:
                cv.drawLine(5 * u, 12.5f * u, 10 * u, 17.5f * u, p);
                cv.drawLine(10 * u, 17.5f * u, 19 * u, 6.5f * u, p);
                break;
        }
        return b;
    }

    /** 撤销/重做：折角 + 弯钩，left=true 为撤销 */
    private static void drawUndo(Canvas cv, Paint p, float u, boolean mirror) {
        int w = cv.getWidth();
        cv.save();
        if (mirror) {
            cv.translate(w, 0);
            cv.scale(-1, 1);
        }
        Path pa = new Path();
        pa.moveTo(9.4f * u, 3.6f * u);
        pa.lineTo(4.5f * u, 8.6f * u);
        pa.lineTo(9.4f * u, 13.6f * u);
        cv.drawPath(pa, p);
        cv.drawLine(4.5f * u, 8.6f * u, 13.4f * u, 8.6f * u, p);
        RectF arc = new RectF(13.4f * u - 5.7f * u, 14.3f * u - 5.7f * u,
                13.4f * u + 5.7f * u, 14.3f * u + 5.7f * u);
        Path ap = new Path();
        ap.addArc(arc, 270, 115);
        cv.drawPath(ap, p);
        cv.restore();
    }
}
