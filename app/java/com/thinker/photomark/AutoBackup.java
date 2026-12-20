package com.thinker.photomark;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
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

    /** 上次备份时间按服务器类型分开记，切换类型不会互相耽误 */
    private static String lastKey(Context c) {
        return Remote.isSmb(c) ? "last_smb" : "last_dav";
    }

    /** 是否到期 */
    public static boolean due(Context c) {
        SharedPreferences p = sp(c);
        String url = Remote.isSmb(c) ? p.getString("smb_host", "") : p.getString("dav_url", "");
        if (url == null || url.isEmpty()) return false;
        if (!p.getBoolean("auto", true)) return false;
        int days = p.getInt("days", 7);
        long last = p.getLong(lastKey(c), p.getLong("dav_last", 0));
        if (last == 0) return true;
        return System.currentTimeMillis() - last >= days * 24L * 60L * 60L * 1000L;
    }

    /**
     * 是否在「不心疼流量」的网络上：WiFi、有线，或系统标记为不计量的网络。
     * 早先用 getActiveNetworkInfo().getType()==WIFI 判断，双卡 + VoWiFi / 强制门户 / 热点场景下
     * 常把 WiFi 报成移动网络，导致明明连着 WiFi 也被跳过。
     */
    private static boolean onWifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc == null) continue;
                    if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                            || nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
                        return true;
                    }
                }
                return false;
            }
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
        final String url = Remote.dirUrl(c);
        if (url.isEmpty()) { if (cb != null) cb.done(false, "请先在服务器配置里填好地址"); return; }
        if (p.getBoolean("wifi", true) && !onWifi(c)) {
            if (cb != null) cb.done(false, "当前网络按流量计费，已跳过上传（可关掉「仅 WiFi」）");
            return;
        }
        final File tmp = new File(c.getCacheDir(), "pmbak.tmp");
        PmToast.show(c, "备份上传中……");
        p.edit().putBoolean("dav_uploading", true).remove("dav_fail_msg").apply();
        new Thread(() -> {
            String name = "PhotoMark-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".pmbak";
            try {
                Backup.exportToFile(c, tmp);
                String err = Remote.put(c, tmp, name);
                final String note = "OK_PARENT".equals(err) ? "（填写的目录不可写，已传到上级目录）" : "";
                if (err == null || "OK_PARENT".equals(err)) {
                    p.edit().putLong(lastKey(c), System.currentTimeMillis())
                            .putLong("dav_last", System.currentTimeMillis())
                            .putBoolean("dav_uploading", false).remove("dav_fail_msg").apply();
                    new android.os.Handler(c.getMainLooper()).post(() -> { if (cb != null) cb.done(true, "已上传 " + name + note); });
                } else {
                    p.edit().putBoolean("dav_uploading", false).putString("dav_fail_msg", err).apply();
                    new android.os.Handler(c.getMainLooper()).post(() -> { if (cb != null) cb.done(false, err); });
                }
            } catch (Exception e) {
                p.edit().putBoolean("dav_uploading", false)
                        .putString("dav_fail_msg", "打包失败：" + e.getMessage()).apply();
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

    /** 到期自动备份，并把结果交给调用方（用于失败提示） */
    public static void checkOnOpen(final Context c, final Callback cb) {
        if (!due(c)) return;
        run(c, cb);
    }

    /** 最近备份列表（后台取，回调在主线程） */
    public interface ListCallback { void done(List<WebDav.Item> items); }

    public static void list(final Context c, final ListCallback cb) {
        listUrl(c, Remote.dirUrl(c), cb);
    }

    /** 列指定目录（不一定是配置里的备份目录） */
    public static void listUrl(final Context c, final String dir, final ListCallback cb) {
        final SharedPreferences p = sp(c);
        final String url = dir;
        final String user = p.getString("dav_user", "");
        final String pass = p.getString("dav_pass", "");
        if (url == null || url.isEmpty()) { cb.done(null); return; }
        new Thread(() -> {
            final List<WebDav.Item> items = Remote.list(c, url);
            new android.os.Handler(c.getMainLooper()).post(() -> cb.done(items));
        }).start();
    }
}
