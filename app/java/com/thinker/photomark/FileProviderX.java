package com.thinker.photomark;

import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/** 极简 ContentProvider：把 App 内文件以 content:// 形式交给系统相机写图 */
public class FileProviderX extends android.content.ContentProvider {
    public static final String AUTH = "com.thinker.photomark.files";

    public static Uri uriFor(File f) {
        return Uri.parse("content://" + AUTH + "/" + f.getAbsolutePath());
    }

    @Override
    public boolean onCreate() { return true; }

    private File resolve(Uri uri) {
        String p = uri.getPath();
        if (p == null) return null;
        return new File(p);
    }

    /** 记录相机是否来访问过文件，便于排查「拍完没图」 */
    static void log(android.content.Context c, String s) {
        try {
            File dir = c.getExternalFilesDir(null);
            if (dir != null) new File(dir, "capture_provider.txt");
            java.io.FileWriter w = new java.io.FileWriter(
                    new File(dir, "capture_provider.txt"), true);
            w.write(new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date()) + "  " + s + "\n");
            w.close();
        } catch (Exception ignored) { }
    }

    @Override
    public android.content.res.AssetFileDescriptor openAssetFile(Uri uri, String mode)
            throws FileNotFoundException {
        log(getContext(), "openAssetFile " + uri + " mode=" + mode);
        ParcelFileDescriptor pfd = openFile(uri, mode);
        return new android.content.res.AssetFileDescriptor(pfd, 0,
                android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    @Override
    public android.content.res.AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter,
            android.os.Bundle opts) throws FileNotFoundException {
        log(getContext(), "openTypedAssetFile " + uri + " mime=" + mimeTypeFilter);
        ParcelFileDescriptor pfd = openFile(uri, "w");
        return new android.content.res.AssetFileDescriptor(pfd, 0,
                android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        log(getContext(), "openFile " + uri + " mode=" + mode);
        File f = resolve(uri);
        if (f == null) throw new FileNotFoundException("bad uri");
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        boolean write = mode != null && mode.contains("w");
        if (write) {
            // 相机常用 "w"/"rw"，不带 CREATE；文件不存在会直接抛异常，导致相机写入失败
            try { if (!f.exists()) f.createNewFile(); } catch (Exception ignored) { }
            int m = ParcelFileDescriptor.MODE_CREATE;
            if (mode.contains("r") && mode.contains("w")) m |= ParcelFileDescriptor.MODE_READ_WRITE;
            else m |= ParcelFileDescriptor.MODE_WRITE_ONLY;
            if (mode.contains("t")) m |= ParcelFileDescriptor.MODE_TRUNCATE;
            else m |= ParcelFileDescriptor.MODE_TRUNCATE;
            try {
                return ParcelFileDescriptor.open(f, m);
            } catch (Exception e) {
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
            }
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String getType(Uri uri) { return "image/jpeg"; }

    /** 相机常会查 _display_name / _size，回 null 会被判成不可写，这里给个最小实现 */
    @Override
    public android.database.Cursor query(Uri uri, String[] projection, String selection,
                                         String[] selectionArgs, String sortOrder) {
        File f = resolve(uri);
        if (f == null) return null;
        String[] cols = projection != null && projection.length > 0 ? projection
                : new String[]{android.provider.OpenableColumns.DISPLAY_NAME,
                android.provider.OpenableColumns.SIZE};
        android.database.MatrixCursor c = new android.database.MatrixCursor(cols);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            String col = cols[i];
            if (android.provider.OpenableColumns.DISPLAY_NAME.equals(col)) row[i] = f.getName();
            else if (android.provider.OpenableColumns.SIZE.equals(col)) row[i] = f.exists() ? f.length() : 0L;
            else row[i] = null;
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, android.content.ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override
    public int update(Uri uri, android.content.ContentValues values, String selection,
                      String[] selectionArgs) { return 0; }
}
