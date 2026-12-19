package com.thinker.photomark;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** 导出到相册 Pictures/PhotoMark */
public class Export {

    /** 当前画质档位：{JPEG 质量, 长边上限}，编辑页与批量导出共用 */
    public static int[] tierQuality(Context ctx) {
        String t = ctx.getSharedPreferences("pm", Context.MODE_PRIVATE).getString("tier", "mid");
        if (t.equals("high")) return new int[]{96, 4096};
        if (t.equals("low")) return new int[]{82, 1600};
        return new int[]{88, 2560};
    }

    /** 首页批量导出：优先用编辑保存过的成品（带标注），没保存过就按标注现渲染一版 */
    public static void exportFinal(Context ctx, Store.Photo p) throws Exception {
        int[] t = tierQuality(ctx);
        File done = new File(ctx.getFilesDir(), "pm/export/" + p.id + ".jpg");
        Bitmap b;
        if (done.exists() && done.length() > 0) {
            b = Store.decodeSampled(done, t[1]);
        } else {
            Bitmap base = Store.decodeSampled(p.file(), t[1]);
            if (base == null) throw new Exception("读不出图片");
            AnnoView v = new AnnoView(ctx);
            v.setBitmap(base);
            try {
                if (p.anno().exists()) v.setAnnos(Anno.listFromJson(Store.readAll(p.anno())));
            } catch (Exception ignored) { }
            b = v.render(base.getWidth(), base.getHeight());
        }
        if (b == null) throw new Exception("读不出图片");
        save(ctx, b, "PM_" + p.id + ".jpg", t[0]);
    }

    public static void save(Context ctx, Bitmap bmp, String name, int quality) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PhotoMark");
            Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("无法创建相册文件");
            try (OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "PhotoMark");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            try (FileOutputStream out = new FileOutputStream(f)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
            }
        }
    }
}
