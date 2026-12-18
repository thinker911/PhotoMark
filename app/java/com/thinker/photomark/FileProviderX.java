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

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolve(uri);
        if (f == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String getType(Uri uri) { return "image/jpeg"; }

    @Override
    public android.database.Cursor query(Uri uri, String[] projection, String selection,
                                         String[] selectionArgs, String sortOrder) { return null; }

    @Override
    public Uri insert(Uri uri, android.content.ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override
    public int update(Uri uri, android.content.ContentValues values, String selection,
                      String[] selectionArgs) { return 0; }
}
