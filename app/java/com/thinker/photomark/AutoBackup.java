package com.thinker.photomark;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 自动备份调度：打开 App 时检查是否到期，到期就在后台传一份 .pmbak */
public class AutoBackup {

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("pm", Context.MODE_PRIVATE);
    }

    /** 服务器上的备份目录（地址 + 目录名） */
    public static String base(SharedPreferences p) {
        String url = p.getString("dav_url", "").trim();
        String dir = p.getString("dav_dir", "PhotoMark").trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        while (dir.startsWith("/")) dir = dir.substring(1);
        while (dir.endsWith("/")) dir = dir.substring(0, dir.length() - 1);
        return dir.isEmpty() ? url : url + "/" + dir;
    }

    /** 是否到期 */
    public static boolean due(Context c) {
        SharedPreferences p = sp(c);
        String url = p.getString("dav_url", "");
        if (url == null || url.isEmpty()) return false;
        if (!p.getBoolean("auto", true)) return false;
        int days = p.getInt("days", 7);
        long last = p.getLong("dav_last", 0);
        if (last == 0) return true;
        return System.currentTimeMillis() - last >= days * 24L * 60L * 60L * 1000L;
    }

    private static boolean onWifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_WIFI;
        } catch (Exception e) {
            return false;
        }
    }

    public interface Callback { void done(boolean ok, String msg); }

    /** 立即备份一次（后台线程） */
    public static void run(final Context c, final Callback cb) {
        final SharedPreferences p = sp(c);
        final String url = base(p);
        final String user = p.getString("dav_user", "");
        final String pass = p.getString("dav_pass", "");
        if (url.isEmpty()) { if (cb != null) cb.done(false, "请先设置 WebDAV 地址"); return; }
        if (p.getBoolean("wifi", true) && !onWifi(c)) {
            if (cb != null) cb.done(false, "当前不是 WiFi，已跳过上传");
            return;
        }
        final File tmp = new File(c.getCacheDir(), "pmbak.tmp");
        new Thread(() -> {
            String name = "PhotoMark-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".pmbak";
            try {
                Backup.exportToFile(c, tmp);
                String err = WebDav.put(url, user, pass, tmp, name);
                final String note = "OK_PARENT".equals(err) ? "（填写的目录不可写，已传到上级目录）" : "";
                if (err == null || "OK_PARENT".equals(err)) {
                    p.edit().putLong("dav_last", System.currentTimeMillis()).apply();
                    new android.os.Handler(c.getMainLooper()).post(() -> { if (cb != null) cb.done(true, "已上传 " + name + note); });
                } else {
                    new android.os.Handler(c.getMainLooper()).post(() -> { if (cb != null) cb.done(false, err); });
                }
            } catch (Exception e) {
                new android.os.Handler(c.getMainLooper()).post(() -> { if (cb != null) cb.done(false, "打包失败：" + e.getMessage()); });
            } finally {
                if (tmp.exists()) tmp.delete();
            }
        }).start();
    }

    /** 打开 App 时调用：到期且条件满足就静默传一份 */
    public static void checkOnOpen(final Context c, final Runnable after) {
        if (!due(c)) return;   // 没到时间就别再触发一次刷新
        run(c, (ok, msg) -> { if (after != null) after.run(); });
    }

    /** 最近备份列表（后台取，回调在主线程） */
    public interface ListCallback { void done(List<WebDav.Item> items); }

    public static void list(final Context c, final ListCallback cb) {
        final SharedPreferences p = sp(c);
        final String url = base(p);
        final String user = p.getString("dav_user", "");
        final String pass = p.getString("dav_pass", "");
        if (url.isEmpty()) { cb.done(null); return; }
        new Thread(() -> {
            final List<WebDav.Item> items = WebDav.list(url, user, pass);
            new android.os.Handler(c.getMainLooper()).post(() -> cb.done(items));
        }).start();
    }
}
