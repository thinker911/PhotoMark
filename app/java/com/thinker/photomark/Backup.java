package com.thinker.photomark;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** .pmbak 单文件备份：manifest + data.json + projects/ + originals/ + photos/ */
public class Backup {

    public static void export(Context ctx, Uri dest) throws Exception {
        try (OutputStream os = ctx.getContentResolver().openOutputStream(dest)) {
            zipAll(ctx, os);
        }
    }

    /** 打包到本地文件，供 WebDAV 上传使用 */
    public static void exportToFile(Context ctx, File out) throws Exception {
        File p = out.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        try (OutputStream os = new FileOutputStream(out)) {
            zipAll(ctx, os);
        }
    }

    private static void zipAll(Context ctx, OutputStream os) throws Exception {
        Store.init(ctx);
        File root = new File(ctx.getFilesDir(), "pm");
        try (ZipOutputStream zos = new ZipOutputStream(os)) {
            JSONObject mf = new JSONObject();
            mf.put("app", "PhotoMark");
            mf.put("version", 1);
            mf.put("time", System.currentTimeMillis());
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(mf.toString().getBytes("UTF-8"));
            zos.closeEntry();

            zipDir(root, "data.json", zos, null);
            zipDir(new File(root, "photos"), "originals/", zos, null);
            zipDir(new File(root, "anno"), "projects/", zos, null);
            File out = new File(root, "export");
            if (out.exists()) zipDir(out, "photos/", zos, null);
        }
    }

    private static void zipDir(File dir, String prefix, ZipOutputStream zos, String only) throws Exception {
        if (dir == null || !dir.exists()) return;
        if (dir.isFile()) {
            add(zos, prefix, dir);
            return;
        }
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) zipDir(f, prefix, zos, only);
            else add(zos, prefix + f.getName(), f);
        }
    }

    private static void add(ZipOutputStream zos, String name, File f) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) zos.write(buf, 0, r);
        }
        zos.closeEntry();
    }

    public static void restore(Context ctx, Uri src) throws Exception {
        Store.init(ctx);
        File root = new File(ctx.getFilesDir(), "pm");
        deleteTree(new File(root, "photos"));
        deleteTree(new File(root, "anno"));
        new File(root, "photos").mkdirs();
        new File(root, "anno").mkdirs();
        new File(root, "photos.json").delete();
        new File(root, "groups.json").delete();

        try (InputStream is = ctx.getContentResolver().openInputStream(src);
             ZipInputStream zis = new ZipInputStream(is)) {
            ZipEntry e;
            boolean manifestOk = false;
            while ((e = zis.getNextEntry()) != null) {
                String n = e.getName();
                if (n.equals("manifest.json")) {
                    byte[] b = readAll(zis);
                    manifestOk = new String(b, "UTF-8").contains("PhotoMark");
                    continue;
                }
                File target;
                if (n.startsWith("originals/")) target = new File(root, "photos/" + n.substring(10));
                else if (n.startsWith("projects/")) target = new File(root, "anno/" + n.substring(9));
                else if (n.equals("data.json")) target = new File(root, "photos.json");
                else if (n.startsWith("photos/")) target = new File(root, "export/" + n.substring(7));
                else continue;
                target.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = zis.read(buf)) > 0) out.write(buf, 0, r);
                }
            }
            if (!manifestOk) throw new Exception("备份文件无效");
        }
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
