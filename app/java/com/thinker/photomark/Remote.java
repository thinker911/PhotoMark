package com.thinker.photomark;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.List;

/** 备份目标的统一入口：按设置里的服务器类型走 WebDAV 或 SMB */
public class Remote {

    public static final String WEBDAV = "webdav";
    public static final String SMB = "smb";

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("pm", Context.MODE_PRIVATE);
    }

    public static boolean isSmb(Context c) {
        return SMB.equals(sp(c).getString("srv_type", WEBDAV));
    }

    public static String typeName(Context c) { return isSmb(c) ? "SMB" : "WebDAV"; }

    /** 当前类型的备份目录完整地址 */
    public static String dirUrl(Context c) {
        return isSmb(c) ? SmbStore.base(sp(c)) : AutoBackup.base(sp(c));
    }

    public static String parentUrl(Context c, String url) {
        return isSmb(c) ? SmbStore.parentUrl(url) : WebDav.parentUrl(url);
    }

    public static List<WebDav.Item> list(Context c, String url) {
        SharedPreferences p = sp(c);
        if (isSmb(c)) return SmbStore.list(url, p.getString("smb_user", ""), p.getString("smb_pass", ""));
        return WebDav.list(url, p.getString("dav_user", ""), p.getString("dav_pass", ""));
    }

    public static String lastError(Context c) {
        return isSmb(c) ? SmbStore.lastError : WebDav.lastError;
    }

    public static String put(Context c, File f, String name) {
        return put(c, f, name, null);
    }

    public static String put(Context c, File f, String name, Backup.ByteProgress pr) {
        SharedPreferences p = sp(c);
        if (isSmb(c)) {
            return SmbStore.put(SmbStore.base(p), p.getString("smb_user", ""), p.getString("smb_pass", ""), f, name, pr);
        }
        return WebDav.put(AutoBackup.base(p), p.getString("dav_user", ""), p.getString("dav_pass", ""), f, name, pr);
    }

    public static String get(Context c, String url, String name, File out) {
        SharedPreferences p = sp(c);
        if (isSmb(c)) return SmbStore.get(url, p.getString("smb_user", ""), p.getString("smb_pass", ""), name, out);
        return WebDav.get(url, p.getString("dav_user", ""), p.getString("dav_pass", ""), name, out);
    }

    public static String delete(Context c, String url, String name) {
        SharedPreferences p = sp(c);
        if (isSmb(c)) return SmbStore.delete(url, p.getString("smb_user", ""), p.getString("smb_pass", ""), name);
        return WebDav.delete(url, p.getString("dav_user", ""), p.getString("dav_pass", ""), name);
    }

    public static String test(Context c) {
        SharedPreferences p = sp(c);
        if (isSmb(c)) {
            String base = SmbStore.base(p);
            if (base.isEmpty()) return "请先填写服务器地址";
            return SmbStore.probeWrite(base, p.getString("smb_user", ""), p.getString("smb_pass", ""));
        }
        return WebDav.probeWrite(AutoBackup.base(p), p.getString("dav_user", ""), p.getString("dav_pass", ""));
    }
}
