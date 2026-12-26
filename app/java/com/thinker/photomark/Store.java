package com.thinker.photomark;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** 数据与文件存储：照片、分组、标注工程，全部落在 App 私有目录 */
public class Store {

    public static class Photo {
        public String id;
        public String groupId = "";
        public long created;
        public File file() { return new File(dirPhotos2(), id + ".jpg"); }
        public File anno() { return new File(dirAnno(), id + ".json"); }
    }

    public static class Group {
        public String id;
        public String name;
        public int order;
    }

    private static File root(Context c) {
        File f = new File(c.getFilesDir(), "pm");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    static Context CTX;

    public static void init(Context c) { CTX = c.getApplicationContext(); }

    public static File dirPhotos2() {
        File f = new File(root(CTX), "photos");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static File dirThumbs() {
        File f = new File(root(CTX), "thumbs");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static File thumbFile(String id) { return new File(dirThumbs(), id + ".jpg"); }

    /** 哪些照片的缩略图被重画过了，首页要丢掉对应的内存缓存 */
    private static final java.util.Set<String> THUMB_DIRTY =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public static void markThumbDirty(String id) { THUMB_DIRTY.add(id); }

    public static java.util.List<String> takeDirtyThumbs() {
        java.util.List<String> out = new java.util.ArrayList<>(THUMB_DIRTY);
        THUMB_DIRTY.clear();
        return out;
    }

    public static File dirAnno() {
        File f = new File(root(CTX), "anno");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static File dirExport() {
        File f = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), "PhotoMark");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    // ---------- 照片索引 ----------
    private static File photoIndex() { return new File(root(CTX), "photos.json"); }
    private static File groupFile() { return new File(root(CTX), "groups.json"); }

    public static List<Photo> photos() {
        return photos(false);
    }

    /** verify=true 时逐张检查文件是否还在（会读盘，别放主线程） */
    public static List<Photo> photos(boolean verify) {
        List<Photo> out = new ArrayList<>();
        try {
            if (!photoIndex().exists()) return out;
            String s = readAll(photoIndex());
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Photo p = new Photo();
                p.id = o.getString("id");
                p.groupId = o.optString("group", "");
                p.created = o.optLong("created", 0);
                if (!verify || p.file().exists()) out.add(p);
            }
        } catch (Exception ignored) { }
        Collections.sort(out, new Comparator<Photo>() {
            public int compare(Photo a, Photo b) { return Long.compare(b.created, a.created); }
        });
        return out;
    }

    public static void savePhotos(List<Photo> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Photo p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("group", p.groupId);
                o.put("created", p.created);
                arr.put(o);
            }
            write(photoIndex(), arr.toString());
        } catch (Exception ignored) { }
    }

    public static Photo addPhoto(File src, String groupId) throws IOException {
        Photo p = new Photo();
        p.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        p.groupId = groupId == null ? "" : groupId;
        p.created = System.currentTimeMillis();
        normalizeInto(src, p.file());
        List<Photo> all = photos();
        all.add(0, p);
        savePhotos(all);
        return p;
    }

    public static void deletePhoto(Photo p) {
        List<Photo> all = photos();
        all.removeIf(x -> x.id.equals(p.id));
        savePhotos(all);
        p.file().delete();
        p.anno().delete();
        thumbFile(p.id).delete();
        new File(new File(root(CTX), "export"), p.id + ".jpg").delete();
    }

    /** 照片的分组已不存在（老数据 / 恢复备份）时，一律按未分组处理并落库 */
    public static void normalizeGroups() {
        try {
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (Group g : groups()) ids.add(g.id);
            List<Photo> all = photos();
            boolean changed = false;
            for (Photo p : all) {
                if (!p.groupId.isEmpty() && !ids.contains(p.groupId)) { p.groupId = ""; changed = true; }
            }
            if (changed) savePhotos(all);
        } catch (Exception ignored) { }
    }

    // ---------- 分组 ----------
    public static List<Group> groups() {
        List<Group> out = new ArrayList<>();
        try {
            if (!groupFile().exists()) return out;
            JSONArray arr = new JSONArray(readAll(groupFile()));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Group g = new Group();
                g.id = o.getString("id");
                g.name = o.getString("name");
                g.order = o.optInt("order", i);
                out.add(g);
            }
        } catch (Exception ignored) { }
        Collections.sort(out, new Comparator<Group>() {
            public int compare(Group a, Group b) { return Integer.compare(a.order, b.order); }
        });
        return out;
    }

    /** 清空 App 内全部数据（相册里的成品不动） */
    public static void clearAllData() {
        deleteTree(new File(root(CTX), "photos"));
        deleteTree(new File(root(CTX), "thumbs"));
        deleteTree(new File(root(CTX), "anno"));
        deleteTree(new File(root(CTX), "export"));
        new File(root(CTX), "photos.json").delete();
        groupFile().delete();
        // 设置也一起清（颜色/粗细/画质/WebDAV/自动备份/授权标记…），回到全新安装状态
        CTX.getSharedPreferences("pm", android.content.Context.MODE_PRIVATE)
                .edit().clear().apply();
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) deleteTree(c);
        f.delete();
    }

    public static void saveGroups(List<Group> list) {
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < list.size(); i++) {
                Group g = list.get(i);
                g.order = i;
                JSONObject o = new JSONObject();
                o.put("id", g.id);
                o.put("name", g.name);
                o.put("order", g.order);
                arr.put(o);
            }
            write(groupFile(), arr.toString());
        } catch (Exception ignored) { }
    }

    public static Group addGroup(String name) {
        Group g = new Group();
        g.id = "g" + System.currentTimeMillis();
        g.name = name;
        List<Group> all = groups();
        // 新建分组默认排在最上面：插到列表首位，saveGroups 会按位置重排 order
        all.add(0, g);
        saveGroups(all);
        return g;
    }

    /** 删除分组；withPhotos 时连同照片文件一起删，返回实际删除的照片数 */
    public static int deleteGroup(String id, boolean withPhotos) {
        List<Photo> all = photos();
        List<Photo> keep = new ArrayList<>();
        int removed = 0;
        for (Photo p : all) {
            if (!p.groupId.equals(id)) { keep.add(p); continue; }
            if (withPhotos) {
                removed++;
                p.file().delete();
                p.anno().delete();
                thumbFile(p.id).delete();
                new File(new File(root(CTX), "export"), p.id + ".jpg").delete();
            } else {
                p.groupId = "";
                keep.add(p);
            }
        }
        // 无论文件删除是否成功，索引里都不再保留这批照片，避免删完还残留在首页
        savePhotos(keep);
        List<Group> gs = groups();
        gs.removeIf(g -> g.id.equals(id));
        saveGroups(gs);
        return removed;
    }

    /** 统计某分组下的照片数 */
    public static int countGroup(String id) {
        int n = 0;
        for (Photo p : photos()) if (p.groupId.equals(id)) n++;
        return n;
    }

    // ---------- 工具 ----------
    public static String readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            return new String(buf, 0, n, "UTF-8");
        }
    }

    public static void write(File f, String s) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes("UTF-8"));
        }
    }

    /** 入库统一规格：长边不超过 4096、质量 92（与「高」档一致）。已达标的小文件原样复制 */
    public static void normalizeInto(File src, File dst) throws IOException {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getAbsolutePath(), o);
            int maxSide = Math.max(o.outWidth, o.outHeight);
            if (maxSide <= 4096 && src.length() <= 4L * 1024 * 1024) {
                copy(src, dst);
                return;
            }
            Bitmap b = decodeSampled(src, 4096);       // 顺带按 EXIF 转正
            if (b == null) { copy(src, dst); return; }
            int m = Math.max(b.getWidth(), b.getHeight());
            if (m > 4096) {
                float k = 4096f / m;
                Bitmap s2 = Bitmap.createScaledBitmap(b,
                        Math.max(1, Math.round(b.getWidth() * k)),
                        Math.max(1, Math.round(b.getHeight() * k)), true);
                if (s2 != b) b = s2;
            }
            try (FileOutputStream fo = new FileOutputStream(dst)) {
                b.compress(Bitmap.CompressFormat.JPEG, 92, fo);
            }
            if (dst.length() == 0) copy(src, dst);
        } catch (Exception e) {
            copy(src, dst);
        }
    }

    public static void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    /** 缩略图：优先用磁盘缓存（小 JPEG，冷启动快），没有再解原图并回写缓存 */
    /** 首页格子 3 列，实际显示约 400px；按 512 超采样缓存，缩下去更锐 */
    public static final int THUMB_SIDE = 512;

    /**
     * 首页缩略图：优先吃缓存，缓存比标注文件旧（说明改过没进缓存）就重建。
     * 缓存按 ARGB_8888 解码并缩到目标尺寸，注意不要在每帧里调用。
     */
    public static Bitmap loadThumb(Photo p, int maxSide) {
        File t = thumbFile(p.id);
        if (t.exists() && t.length() > 0 && freshThumb(p, t)) {
            Bitmap b = decodeSampledThumb(t, maxSide);
            // 旧版本按 360 存的缓存偏小，直接重画（不然仍是糊的）
            boolean tooSmall = b != null
                    && Math.max(b.getWidth(), b.getHeight()) < maxSide * 0.95;
            // 全黑的缓存要区分"坏图"和"本来就是夜景"：原图也黑就当正常
            if (b != null && !tooSmall && (!nearlyBlack(b) || sourceAlsoDark(p))) return b;
            t.delete();
        }
        Bitmap b = renderThumb(p, maxSide);
        if (b != null) writeThumb(t, b);
        return b;
    }

    /** 标注工程比缩略图新 → 缓存过期 */
    private static boolean freshThumb(Photo p, File t) {
        File a = p.anno();
        if (!a.exists() || a.length() == 0) return true;
        return a.lastModified() <= t.lastModified();
    }

    /** 原图 + 标注重画一张缩略图（缩略图上也要是成品的样子） */
    public static Bitmap renderThumb(Photo p, int maxSide) {
        File src = p.file();
        if (!src.exists() || src.length() == 0) return null;
        Bitmap base = fitSide(decodeSampled(src, maxSide), maxSide);
        if (base == null) return null;
        File a = p.anno();
        if (!a.exists() || a.length() == 0) return base;
        try {
            List<Anno> annos = Anno.listFromJson(readAll(a));
            if (annos.isEmpty()) return base;
            int w = base.getWidth(), h = base.getHeight();
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(out);
            c.drawBitmap(base, null, new android.graphics.RectF(0, 0, w, h), null);
            for (Anno an : annos) an.draw(c, w, h, base);
            base.recycle();
            return out;
        } catch (Exception e) {
            return base;
        }
    }

    private static void writeThumb(File t, Bitmap b) {
        try (FileOutputStream o = new FileOutputStream(t)) {
            b.compress(Bitmap.CompressFormat.JPEG, 92, o);
        } catch (Exception ignored) { }
    }

    /** 保存编辑后覆写某张的缩略图缓存（首页直接读它） */
    public static void putThumb(String id, Bitmap b) {
        if (b == null) return;
        writeThumb(thumbFile(id), b);
    }

    /** 原图本身接近全黑（夜景/暗光），缓存黑是正常的 */
    private static boolean sourceAlsoDark(Photo p) {
        Bitmap s = null;
        try {
            s = decodeSampled(p.file(), 96);
            return nearlyBlack(s);
        } catch (Exception e) {
            return false;
        } finally {
            if (s != null) s.recycle();
        }
    }

    /** 整幅几乎全黑：渲染出问题时的兜底判据，采样 8×8 就够 */
    public static boolean nearlyBlack(Bitmap b) {
        if (b == null || b.getWidth() < 1 || b.getHeight() < 1) return true;
        long sum = 0;
        int n = 0;
        for (int y = 1; y <= 8; y++) {
            for (int x = 1; x <= 8; x++) {
                int px = b.getPixel(Math.min(b.getWidth() - 1, b.getWidth() * x / 9),
                        Math.min(b.getHeight() - 1, b.getHeight() * y / 9));
                int l = (((px >> 16) & 0xFF) * 30 + ((px >> 8) & 0xFF) * 59 + (px & 0xFF) * 11) / 100;
                sum += l;
                n++;
            }
        }
        return n > 0 && sum / n < 4;
    }

    /** 采样解码后长边超过目标就精确缩放（inSampleSize 只能是 2 的幂，尺寸会跳到 2 倍档） */
    private static Bitmap fitSide(Bitmap b, int maxSide) {
        if (b == null) return null;
        int m = Math.max(b.getWidth(), b.getHeight());
        if (m <= maxSide) return b;
        float s = maxSide / (float) m;
        Bitmap o = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)),
                Math.max(1, Math.round(b.getHeight() * s)), true);
        if (o != b) b.recycle();
        return o;
    }

    public static Bitmap decodeSampledThumb(File f, int maxSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > maxSide) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o2.inDither = false;
        Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        // 缩略图在保存前就转正过，不用再读 EXIF
        return fitSide(bmp, maxSide);
    }

    /** 照片实际显示尺寸（已按 EXIF 修正） */
    public static int[] shownSize(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int w = o.outWidth, h = o.outHeight;
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int or = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            boolean swap = or == android.media.ExifInterface.ORIENTATION_ROTATE_90
                    || or == android.media.ExifInterface.ORIENTATION_ROTATE_270
                    || or == android.media.ExifInterface.ORIENTATION_TRANSPOSE
                    || or == android.media.ExifInterface.ORIENTATION_TRANSVERSE;
            return swap ? new int[]{h, w} : new int[]{w, h};
        } catch (Exception e) {
            return new int[]{0, 0};
        }
    }

    public static Bitmap decodeSampled(File f, int maxSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > maxSide) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        return fixExif(f, bmp);
    }

    /** 按 EXIF 方向把图转正，避免竖拍照片被当成横图显示 */
    private static Bitmap fixExif(File f, Bitmap bmp) {
        if (bmp == null) return null;
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            if (o == android.media.ExifInterface.ORIENTATION_NORMAL
                    || o == android.media.ExifInterface.ORIENTATION_UNDEFINED) return bmp;
            android.graphics.Matrix m = new android.graphics.Matrix();
            switch (o) {
                case android.media.ExifInterface.ORIENTATION_ROTATE_90:
                    m.postRotate(90); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180:
                    m.postRotate(180); break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270:
                    m.postRotate(270); break;
                case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    m.postScale(-1, 1); break;
                case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    m.postScale(1, -1); break;
                case android.media.ExifInterface.ORIENTATION_TRANSPOSE:
                    m.postRotate(90); m.postScale(-1, 1); break;
                case android.media.ExifInterface.ORIENTATION_TRANSVERSE:
                    m.postRotate(270); m.postScale(-1, 1); break;
                default:
                    return bmp;
            }
            Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (r != bmp) bmp.recycle();
            return r;
        } catch (Exception e) {
            return bmp;
        }
    }

    public static final String[] GROUP_COLORS = {"#38C6F4"};
}
