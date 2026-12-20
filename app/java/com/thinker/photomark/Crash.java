package com.thinker.photomark;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

/** 闪退捕获：把最后一次异常堆栈写到 App 私有目录，下次启动时弹出来（可复制） */
public final class Crash implements Thread.UncaughtExceptionHandler {

    private final Context app;
    private final Thread.UncaughtExceptionHandler prev;

    private Crash(Context c, Thread.UncaughtExceptionHandler p) {
        app = c;
        prev = p;
    }

    public static void install(Context c) {
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Crash(c.getApplicationContext(), prev));
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "crash.txt");
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            e.printStackTrace(pw);
            pw.flush();
            FileWriter w = new FileWriter(file(app), false);
            w.write(sw.toString());
            w.close();
        } catch (Throwable ignore) {
        }
        if (prev != null) prev.uncaughtException(t, e);
    }

    public static String lastDump(Context c) {
        File f = file(c);
        if (!f.exists() || f.length() <= 0) return null;
        try {
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    public static void clear(Context c) {
        File f = file(c);
        if (f.exists()) f.delete();
    }

    /** 主界面起来后调用：有上次的闪退记录就弹出来给用户复制 */
    public static void check(final Activity a) {
        final String d = lastDump(a);
        if (d == null || d.trim().isEmpty()) return;
        clear(a);
        String show = d.length() > 1400 ? d.substring(0, 1400) + "\n…" : d;
        PmDialog.alert(a, "上次闪退了", show)
                .ok("复制", () -> {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("crash", d));
                    PmToast.show(a, "已复制，发给我就行");
                })
                .cancel("关闭", null)
                .show();
    }
}
