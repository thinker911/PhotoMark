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
                if (p.file().exists()) out.add(p);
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
        copy(src, p.file());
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
        deleteTree(new File(root(CTX), "anno"));
        deleteTree(new File(root(CTX), "export"));
        new File(root(CTX), "photos.json").delete();
        groupFile().delete();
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
        g.order = all.size();
        all.add(g);
        saveGroups(all);
        return g;
    }

    public static void deleteGroup(String id, boolean withPhotos) {
        List<Photo> all = photos();
        for (Photo p : all) {
            if (p.groupId.equals(id)) {
                if (withPhotos) { p.file().delete(); p.anno().delete(); }
                else p.groupId = "";
            }
        }
        savePhotos(all);
        List<Group> gs = groups();
        gs.removeIf(g -> g.id.equals(id));
        saveGroups(gs);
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

    public static void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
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
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
    }

    public static final String[] GROUP_COLORS = {"#38C6F4"};
}
