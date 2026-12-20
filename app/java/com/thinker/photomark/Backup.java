package com.thinker.photomark;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** .pmbak 单文件备份：manifest + settings.json + data.json + projects/ + originals/ + photos/ */
public class Backup {

    private static final String PREFS = "pm";

    /** 不进备份：一次性标记、拍摄临时态、本机相机校准（WebDAV 地址/账号/密码随备份一起带走） */
    private static final String[] SKIP = {
            "pending_del", "pending_shoot_at", "cap_path",
            "asked_all_files", "cam_rot2",
            "dav_uploading", "dav_fail_msg"
    };

    private static boolean skip(String k) {
        for (String s : SKIP) if (s.equals(k)) return true;
        return false;
    }

    public static void export(Context ctx, Uri dest) throws Exception {
        try (OutputStream os = ctx.getContentResolver().openOutputStream(dest)) {
            zipAll(ctx, os, null);
        }
    }

    /** 打包到本地文件，供 WebDAV 上传使用 */
    /** 打包进度回调：已处理字节 / 总字节 */
    public interface ByteProgress { void onProgress(long done, long total); }

    public static void exportToFile(Context ctx, File out) throws Exception {
        exportToFile(ctx, out, null);
    }

    public static void exportToFile(Context ctx, File out, ByteProgress pr) throws Exception {
        File p = out.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        try (OutputStream os = new FileOutputStream(out)) {
            zipAll(ctx, os, pr);
        }
    }

    /** 目录里所有文件字节数（用于算打包百分比） */
    private static long bytesOf(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) sum += bytesOf(c);
        return sum;
    }

    private static void zipAll(Context ctx, OutputStream os, ByteProgress pr) throws Exception {
        Store.init(ctx);
        File root = new File(ctx.getFilesDir(), "pm");
        final long[] done = {0};
        final long total = bytesOf(new File(root, "photos")) + bytesOf(new File(root, "anno"))
                + bytesOf(new File(root, "export")) + 64 * 1024;
        try (ZipOutputStream zos = new ZipOutputStream(os)) {
            // 内容是照片，deflate 基本压不动，直接存储能省掉大量 CPU
            zos.setLevel(java.util.zip.Deflater.NO_COMPRESSION);
            JSONObject mf = new JSONObject();
            mf.put("app", "PhotoMark");
            mf.put("version", 2);
            mf.put("time", System.currentTimeMillis());
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(mf.toString().getBytes("UTF-8"));
            zos.closeEntry();

            addSettings(zos, ctx);
            addIfExists(zos, "data.json", new File(root, "photos.json"));
            addIfExists(zos, "groups.json", new File(root, "groups.json"));
            zipDir(new File(root, "photos"), "originals/", zos, null, done, total, pr);
            zipDir(new File(root, "anno"), "projects/", zos, null, done, total, pr);
            File out = new File(root, "export");
            if (out.exists()) zipDir(out, "photos/", zos, null, done, total, pr);
        }
    }

    /** 把 pm 偏好导出成 settings.json（不含密码等 SKIP 项） */
    private static void addSettings(ZipOutputStream zos, Context ctx) throws Exception {
        android.content.SharedPreferences sp =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject o = new JSONObject();
        for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            String k = e.getKey();
            if (skip(k)) continue;
            Object v = e.getValue();
            if (v instanceof Boolean || v instanceof Integer || v instanceof Long
                    || v instanceof Float || v instanceof String) o.put(k, v);
        }
        if (o.length() == 0) return;
        zos.putNextEntry(new ZipEntry("settings.json"));
        zos.write(o.toString().getBytes("UTF-8"));
        zos.closeEntry();
    }

    /** 把备份里的设置写回偏好；返回成功写入的项数。备份里没有的键保持原值 */
    private static int applySettings(Context ctx, File f) {
        int n = 0;
        try {
            JSONObject o = new JSONObject(readAllStr(f));
            android.content.SharedPreferences.Editor ed =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (skip(k)) continue;
                Object v = o.opt(k);
                if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                else if (v instanceof Long) ed.putLong(k, (Long) v);
                else if (v instanceof Double) ed.putFloat(k, ((Double) v).floatValue());
                else if (v instanceof String) ed.putString(k, (String) v);
                else continue;
                n++;
            }
            ed.apply();
        } catch (Exception ignored) { }
        return n;
    }

    private static void addIfExists(ZipOutputStream zos, String name, File f) throws Exception {        if (f != null && f.isFile() && f.length() > 0) add(zos, name, f);
    }

    private static void zipDir(File dir, String prefix, ZipOutputStream zos, String only,
                               long[] done, long total, ByteProgress pr) throws Exception {
        if (dir == null || !dir.exists()) return;
        if (dir.isFile()) {
            add(zos, prefix, dir, done, total, pr);
            return;
        }
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) zipDir(f, prefix, zos, only, done, total, pr);
            else add(zos, prefix + f.getName(), f, done, total, pr);
        }
    }

    private static void add(ZipOutputStream zos, String name, File f) throws Exception {
        add(zos, name, f, null, 0, null);
    }

    private static void add(ZipOutputStream zos, String name, File f,
                            long[] done, long total, ByteProgress pr) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                zos.write(buf, 0, r);
                if (done != null) {
                    done[0] += r;
                    if (pr != null && total > 0) pr.onProgress(done[0], total);
                }
            }
        }
        zos.closeEntry();
    }

    /** 恢复备份：先解到临时目录校验，通过后才替换现有数据；返回 {照片数, 分组数, 设置项数} */
    public static int[] restore(Context ctx, Uri src) throws Exception {
        Store.init(ctx);
        File root = new File(ctx.getFilesDir(), "pm");
        File tmp = new File(ctx.getCacheDir(), "restore_" + System.currentTimeMillis());
        deleteTree(tmp);
        if (!tmp.mkdirs()) throw new Exception("无法创建临时目录");

        boolean manifestOk = false;
        int payload = 0;
        try (InputStream is = ctx.getContentResolver().openInputStream(src)) {
            if (is == null) throw new Exception("打不开这个文件");
            try (ZipInputStream zis = new ZipInputStream(is)) {
                ZipEntry e;
                byte[] buf = new byte[64 * 1024];
                while ((e = zis.getNextEntry()) != null) {
                    String n = e.getName();
                    if (e.isDirectory()) continue;
                    if (n.equals("manifest.json")) {
                        String md = readAllStr(zis);
                        manifestOk = md.contains("PhotoMark");
                        continue;
                    }
                    File target = null;
                    if (n.equals("data.json")) target = new File(tmp, "photos.json");
                    else if (n.equals("groups.json")) target = new File(tmp, "groups.json");
                    else if (n.equals("settings.json")) target = new File(tmp, "settings.json");
                    else if (n.startsWith("originals/")) target = new File(tmp, "photos/" + n.substring(10));
                    else if (n.startsWith("projects/")) target = new File(tmp, "anno/" + n.substring(9));
                    else if (n.startsWith("photos/")) target = new File(tmp, "export/" + n.substring(7));
                    if (target == null) continue;          // 未知条目（含旧版 data.json 前缀垃圾）直接跳过
                    target.getParentFile().mkdirs();
                    try (OutputStream out = new FileOutputStream(target)) {
                        int r;
                        while ((r = zis.read(buf)) > 0) out.write(buf, 0, r);
                    }
                    payload++;
                }
            }
        } catch (Exception ex) {
            deleteTree(tmp);
            throw new Exception("不是有效的备份文件（" + ex.getMessage() + "）");
        }
        if (!manifestOk) {
            deleteTree(tmp);
            throw new Exception("这不是 PhotoMark 的备份文件");
        }

        if (payload == 0) {
            deleteTree(tmp);
            throw new Exception("备份文件是空的");
        }
        File idx = new File(tmp, "photos.json");
        File photosDir = new File(tmp, "photos");
        // 旧包没有索引时，按 originals 里的文件重建
        if (!idx.exists() || idx.length() == 0) rebuildIndex(photosDir, idx);
        if (!idx.exists()) {                       // 纯设置/分组备份：写一个空索引
            try (FileOutputStream out = new FileOutputStream(idx)) {
                out.write("[]".getBytes("UTF-8"));
            }
        }

        int nPhotos = 0;
        try {
            nPhotos = new JSONArray(readAllStr(idx)).length();
        } catch (Exception ignored) { }
        // 允许「没有照片」的数据（只有分组/设置），不再当成无效备份

        // 校验通过，开始替换
        deleteTree(new File(root, "photos"));
        deleteTree(new File(root, "anno"));
        deleteTree(new File(root, "export"));
        deleteTree(new File(root, "thumbs"));      // 缩略图缓存按新数据重建，避免串到旧图
        new File(root, "photos.json").delete();
        new File(root, "groups.json").delete();
        new File(root, "photos").mkdirs();
        new File(root, "anno").mkdirs();

        moveInto(new File(tmp, "photos"), new File(root, "photos"));
        moveInto(new File(tmp, "anno"), new File(root, "anno"));
        moveInto(new File(tmp, "export"), new File(root, "export"));
        if (idx.exists()) copyFile(idx, new File(root, "photos.json"));
        File g = new File(tmp, "groups.json");
        if (g.exists()) copyFile(g, new File(root, "groups.json"));

        int nGroups = 0;
        try {
            if (g.exists()) nGroups = new JSONArray(readAllStr(new File(root, "groups.json"))).length();
        } catch (Exception ignored) { }

        // 数据替换成功后，才回写设置（含 WebDAV 地址/账号/密码）
        File st = new File(tmp, "settings.json");
        int nSet = st.exists() ? applySettings(ctx, st) : 0;
        deleteTree(tmp);
        return new int[]{nPhotos, nGroups, nSet};
    }

    /** 旧备份没有索引：按 originals 目录里的文件重建一条 */
    private static void rebuildIndex(File photosDir, File idx) {
        try {
            File[] fs = photosDir.listFiles();
            if (fs == null) return;
            JSONArray arr = new JSONArray();
            for (File f : fs) {
                if (!f.getName().toLowerCase().endsWith(".jpg")) continue;
                JSONObject o = new JSONObject();
                o.put("id", f.getName().substring(0, f.getName().length() - 4));
                o.put("group", "");
                o.put("created", f.lastModified());
                arr.put(o);
            }
            try (FileOutputStream out = new FileOutputStream(idx)) {
                out.write(arr.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) { }
    }

    private static void moveInto(File from, File toDir) {
        if (from == null || !from.exists()) return;
        File[] fs = from.listFiles();
        if (fs == null) return;
        if (!toDir.exists()) toDir.mkdirs();
        for (File f : fs) {
            File dst = new File(toDir, f.getName());
            if (!f.renameTo(dst)) {
                try { copyFile(f, dst); } catch (Exception ignored) { }
            }
        }
    }

    private static void copyFile(File from, File to) throws Exception {
        to.getParentFile().mkdirs();
        try (InputStream in = new FileInputStream(from);
             OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    private static String readAllStr(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) { return readAllStr(in); }
    }

    private static String readAllStr(InputStream in) throws Exception {
        return new String(readAll(in), "UTF-8");
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) deleteTree(c);
        f.delete();
    }
}
