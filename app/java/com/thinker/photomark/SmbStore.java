package com.thinker.photomark;

import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.TimeZone;

import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;
import jcifs.smb.SmbFileInputStream;
import jcifs.smb.SmbFileOutputStream;

/** SMB/CIFS 备份目标：列目录、上传、下载、写探测 */
public class SmbStore {

    public static String lastError = "";

    static String base(SharedPreferences sp) {
        String host = sp.getString("smb_host", "").trim();
        String share = sp.getString("smb_share", "").trim();
        String dir = sp.getString("smb_dir", "PhotoMark").trim();
        if (host.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("smb://").append(host.replace("\\", "/").replaceAll("/+$", ""));
        if (!share.isEmpty()) sb.append("/").append(seg(share));
        if (!dir.isEmpty()) sb.append("/").append(seg(dir));
        return sb.toString();
    }

    private static String seg(String raw) {
        StringBuilder sb = new StringBuilder();
        String[] parts = raw.replace("\\", "/").split("/");
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append('/');
            try { sb.append(URLEncoder.encode(p, "UTF-8").replace("+", "%20")); }
            catch (Exception e) { sb.append(p); }
        }
        return sb.toString();
    }

    private static String clean(String url) {
        String u = url == null ? "" : url.trim().replace("\\", "/");
        if (!u.toLowerCase(Locale.US).startsWith("smb://")) u = "smb://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    private static CIFSContext ctx(String user, String pass) throws Exception {
        Properties p = new Properties();
        p.setProperty("jcifs.smb.client.minVersion", "SMB1");
        p.setProperty("jcifs.smb.client.maxVersion", "SMB311");
        p.setProperty("jcifs.smb.client.responseTimeout", "20000");
        p.setProperty("jcifs.smb.client.soTimeout", "25000");
        p.setProperty("jcifs.netbios.cachePolicy", "60");
        BaseContext base = new BaseContext(new PropertyConfiguration(p));
        String u = user == null ? "" : user.trim();
        if (u.isEmpty()) return base;
        String domain = "";
        int i = u.indexOf('\\');
        if (i > 0) { domain = u.substring(0, i); u = u.substring(i + 1); }
        return base.withCredentials(new NtlmPasswordAuthenticator(domain, u, pass == null ? "" : pass));
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        if (e.getCause() != null && e.getCause().getMessage() != null
                && !m.contains(e.getCause().getMessage())) {
            m = m + "：" + e.getCause().getMessage();
        }
        if (e instanceof jcifs.smb.SmbException) {
            int st = ((jcifs.smb.SmbException) e).getNtStatus();
            String hint = ntHint(st);
            if (hint != null) return hint;
            if (st != 0) return m + "（0x" + Integer.toHexString(st).toUpperCase(Locale.US) + "）";
        }
        return m;
    }

    /** 把 NT 状态码翻成人话，否则用户只看到 Session setup failed */
    private static String ntHint(int st) {
        switch (st) {
            case 0xC000006D: return "登录被拒：用户名或密码不对";
            case 0xC000006A: return "登录被拒：密码不对";
            case 0xC0000064: return "登录被拒：这个账号不存在";
            case 0xC00000CC: return "共享文件夹不存在，检查名字是否写对";
            case 0xC0000022: return "没有权限访问这个共享";
            case 0xC00000DD: return "这个账号没有网络访问权限";
            case 0xC000015B: return "NAS 不允许该账号用这种方式登录";
            case 0xC00000A3: return "凭据被服务器拒绝，稍后重试";
            case 0xC0000380: return "NAS 要求 SMB 加密，暂不支持";
            case 0xC00000BB: return "NAS 不支持当前的 SMB 版本";
            default: return null;
        }
    }

    private static String rfc1123(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        return f.format(new Date(ms));
    }

    public static List<WebDav.Item> list(String url, String user, String pass) {
        try {
            CIFSContext c = ctx(user, pass);
            SmbFile dir = new SmbFile(clean(url) + "/", c);
            if (!dir.exists()) { lastError = "目录不存在：" + clean(url); return null; }
            SmbFile[] fs = dir.listFiles();
            List<WebDav.Item> out = new ArrayList<>();
            if (fs != null) {
                for (SmbFile f : fs) {
                    String n = f.getName();
                    if (n.endsWith("/")) n = n.substring(0, n.length() - 1);
                    if (f.isDirectory()) continue;
                    if (!n.toLowerCase(Locale.US).endsWith(".pmbak")) continue;
                    WebDav.Item it = new WebDav.Item();
                    it.name = n;
                    it.size = f.length();
                    it.date = rfc1123(f.lastModified());
                    out.add(it);
                }
            }
            Collections.sort(out, (a, b) -> b.name.compareTo(a.name));
            return out;
        } catch (Exception e) {
            lastError = msg(e);
            return null;
        }
    }

    public static String put(String url, String user, String pass, File file, String remoteName) {
        try {
            CIFSContext c = ctx(user, pass);
            SmbFile dir = new SmbFile(clean(url) + "/", c);
            if (!dir.exists()) dir.mkdirs();
            SmbFile target = new SmbFile(dir, remoteName);
            try (OutputStream os = new SmbFileOutputStream(target);
                 FileInputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            return null;
        } catch (Exception e) {
            return msg(e);
        }
    }

    public static String get(String url, String user, String pass, String remoteName, File out) {
        try {
            CIFSContext c = ctx(user, pass);
            SmbFile src = new SmbFile(new SmbFile(clean(url) + "/", c), remoteName);
            try (InputStream in = new SmbFileInputStream(src);
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            return null;
        } catch (Exception e) {
            return msg(e);
        }
    }

    /** 写探测：null=可写 */
    public static String probeWrite(String url, String user, String pass) {
        String probe = "pm-probe-" + System.currentTimeMillis() + ".txt";
        try {
            CIFSContext c = ctx(user, pass);
            SmbFile dir = new SmbFile(clean(url) + "/", c);
            if (!dir.exists()) dir.mkdirs();
            SmbFile f = new SmbFile(dir, probe);
            try (OutputStream os = new SmbFileOutputStream(f)) { os.write("PhotoMark".getBytes()); }
            try { f.delete(); } catch (Exception ignored) { }
            return null;
        } catch (Exception e) {
            String m = msg(e);
            lastError = m;
            return m;
        }
    }

    public static String parentUrl(String url) {
        String u = clean(url);
        int i = u.lastIndexOf('/');
        if (i <= 6) return null;   // smb://host 不再往上
        return u.substring(0, i);
    }
}
