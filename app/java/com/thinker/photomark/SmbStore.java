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
import jcifs.smb.SmbException;
import jcifs.smb.SmbFile;
import jcifs.smb.SmbFileInputStream;
import jcifs.smb.SmbFileOutputStream;

/** SMB/CIFS 备份目标：列目录、上传、下载、写探测 */
public class SmbStore {

    /** SMB 请求/事务/socket 缓冲与上传写块统一大小（字节） */
    private static final int IO_SIZE = 1024 * 1024;

    public static String lastError = "";
    /** 默认备份目录，UI 上灰字显示，用户不改就用它 */
    public static final String DEFAULT_DIR = "PhotoMark";

    public static String host(SharedPreferences sp) {
        return sp.getString("smb_host", "").trim().replace("\\", "/").replaceAll("/+$", "");
    }

    public static String share(SharedPreferences sp) {
        return sp.getString("smb_share", "").trim();
    }

    /** 目录留空 = 用默认的 PhotoMark */
    public static String dir(SharedPreferences sp) {
        String d = sp.getString("smb_dir", "").trim();
        return d.isEmpty() ? DEFAULT_DIR : d;
    }

    public static String base(SharedPreferences sp) {
        String h = host(sp);
        if (h.isEmpty()) return "";
        String s = share(sp);
        StringBuilder sb = new StringBuilder("smb://").append(h);
        if (!s.isEmpty()) sb.append('/').append(s);
        sb.append('/').append(dir(sp));
        return sb.toString();
    }

    /** 按需给路径逐段做百分号编码，中文共享名有些服务器只认其中一种写法 */
    static String encoded(String url) {
        String u = url == null ? "" : url.trim();
        if (!u.toLowerCase(Locale.US).startsWith("smb://")) return u;
        String rest = u.substring(6);
        int i = rest.indexOf('/');
        if (i < 0) return u;
        String hostPart = rest.substring(0, i);
        StringBuilder sb = new StringBuilder("smb://").append(hostPart);
        for (String p : rest.substring(i).split("/")) {
            if (p.isEmpty()) continue;
            try { sb.append('/').append(URLEncoder.encode(p, "UTF-8").replace("+", "%20")); }
            catch (Exception e) { sb.append('/').append(p); }
        }
        return sb.toString();
    }

    /** 原样与编码两种写法，去重后按顺序试 */
    private static String[] variants(String url) {
        String a = clean(url);
        String b = encoded(a);
        return a.equals(b) ? new String[]{a} : new String[]{a, b};
    }

    private static String clean(String url) {
        String u = url == null ? "" : url.trim().replace("\\", "/");
        if (!u.toLowerCase(Locale.US).startsWith("smb://")) u = "smb://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    private static CIFSContext ctx(String user, String pass) throws Exception {
        Properties p = new Properties();
        // 现代 NAS 均支持 SMB2/3；不再保留 SMB1 下限，避免服务器/协商异常时降级到小窗口旧方言
        p.setProperty("jcifs.smb.client.minVersion", "SMB202");
        p.setProperty("jcifs.smb.client.maxVersion", "SMB311");
        p.setProperty("jcifs.smb.client.responseTimeout", "20000");
        p.setProperty("jcifs.smb.client.soTimeout", "25000");
        // 大文件备份：请求/事务缓冲与 socket 收发缓冲统一到 1MB，匹配上传写块，减少单流等待
        p.setProperty("jcifs.smb.client.maxRequestSize", String.valueOf(IO_SIZE));
        p.setProperty("jcifs.smb.client.transactionBufSize", String.valueOf(IO_SIZE));
        p.setProperty("jcifs.smb.client.snd_buf_size", String.valueOf(IO_SIZE));
        p.setProperty("jcifs.smb.client.rcv_buf_size", String.valueOf(IO_SIZE));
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
        if (e instanceof SmbException) {
            int st = ((SmbException) e).getNtStatus();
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

    /** 服务器上能看到的共享名，用来提示“是不是名字写错了” */
    public static List<String> shares(String hostPart, String user, String pass) {
        List<String> out = new ArrayList<>();
        try {
            SmbFile root = new SmbFile("smb://" + hostPart.replaceAll("/+$", "") + "/", ctx(user, pass));
            SmbFile[] fs = root.listFiles();
            if (fs != null) {
                for (SmbFile f : fs) {
                    String n = f.getName();
                    if (n.endsWith("/")) n = n.substring(0, n.length() - 1);
                    out.add(n);
                }
                Collections.sort(out);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<WebDav.Item> list(String url, String user, String pass) {
        Exception last = null;
        for (String u : variants(url)) {
            try {
                return listOnce(u, user, pass);
            } catch (SmbException e) {
                last = e;
                if (e.getNtStatus() != 0xC00000CC) break;
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        lastError = msg(last);
        return null;
    }

    private static List<WebDav.Item> listOnce(String url, String user, String pass) throws Exception {
        SmbFile dir = new SmbFile(url + "/", ctx(user, pass));
        if (!dir.exists()) { lastError = "目录不存在：" + url; return null; }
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
    }

    public static String put(String url, String user, String pass, File file, String remoteName) {
        return put(url, user, pass, file, remoteName, null);
    }

    public static String put(String url, String user, String pass, File file, String remoteName,
                             Backup.ByteProgress pr) {
        Exception last = null;
        for (String u : variants(url)) {
            try {
                return putOnce(u, user, pass, file, remoteName, pr);
            } catch (SmbException e) {
                last = e;
                if (e.getNtStatus() != 0xC00000CC) break;
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        return last == null ? "上传失败" : msg(last);
    }

    private static String putOnce(String url, String user, String pass, File file, String remoteName,
                                  Backup.ByteProgress pr) throws Exception {
        CIFSContext c = ctx(user, pass);
        SmbFile dir = new SmbFile(url + "/", c);
        if (!dir.exists()) dir.mkdirs();
        SmbFile target = new SmbFile(dir, remoteName);
        try (SmbFileOutputStream os = new SmbFileOutputStream(target);
             FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[IO_SIZE];
            long total = file.length(), done = 0;
            int r;
            while ((r = in.read(buf)) > 0) {
                // 直接下发，跳过内部 64K 缓冲的二次拷贝
                try { os.writeDirect(buf, 0, r, 0); }
                catch (Exception e) { os.write(buf, 0, r); }
                done += r;
                if (pr != null) pr.onProgress(done, total);
            }
        }
        return null;
    }

    public static String get(String url, String user, String pass, String remoteName, File out) {
        Exception last = null;
        for (String u : variants(url)) {
            try {
                return getOnce(u, user, pass, remoteName, out);
            } catch (SmbException e) {
                last = e;
                if (e.getNtStatus() != 0xC00000CC) break;
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        return last == null ? "下载失败" : msg(last);
    }

    public static String delete(String url, String user, String pass, String remoteName) {
        Exception last = null;
        for (String u : variants(url)) {
            try {
                deleteOnce(u, user, pass, remoteName);
                return null;
            } catch (SmbException e) {
                last = e;
                if (e.getNtStatus() != 0xC00000CC) break;
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        return last == null ? "删除失败" : msg(last);
    }

    private static void deleteOnce(String url, String user, String pass, String remoteName) throws Exception {
        CIFSContext c = ctx(user, pass);
        SmbFile f = new SmbFile(new SmbFile(url + "/", c), remoteName);
        f.delete();
    }

    private static String getOnce(String url, String user, String pass, String remoteName, File out) throws Exception {
        CIFSContext c = ctx(user, pass);
        SmbFile src = new SmbFile(new SmbFile(url + "/", c), remoteName);
        try (InputStream in = new SmbFileInputStream(src);
             OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
        }
        return null;
    }

    /** 写探测：null=可写 */
    public static String probeWrite(String url, String user, String pass) {
        String probe = "pm-probe-" + System.currentTimeMillis() + ".txt";
        Exception last = null;
        for (String u : variants(url)) {
            try {
                return probeOnce(u, user, pass, probe);
            } catch (SmbException e) {
                last = e;
                if (e.getNtStatus() != 0xC00000CC) break;
            } catch (Exception e) {
                last = e;
                break;
            }
        }
        String m = last == null ? "写入失败" : msg(last);
        if (m.startsWith("共享文件夹不存在")) {
            List<String> shareList = shares(url.replaceFirst("(?i)^smb://", "").split("/")[0], user, pass);
            if (!shareList.isEmpty()) {
                StringBuilder sb = new StringBuilder(m).append("。服务器上能看到的：");
                for (int i = 0; i < shareList.size() && i < 6; i++) {
                    if (i > 0) sb.append("、");
                    sb.append(shareList.get(i));
                }
                m = sb.toString();
            }
        }
        lastError = m;
        return m;
    }

    private static String probeOnce(String url, String user, String pass, String probe) throws Exception {
        CIFSContext c = ctx(user, pass);
        SmbFile dir = new SmbFile(url + "/", c);
        if (!dir.exists()) dir.mkdirs();
        SmbFile f = new SmbFile(dir, probe);
        try (OutputStream os = new SmbFileOutputStream(f)) { os.write("PhotoMark".getBytes()); }
        try { f.delete(); } catch (Exception ignored) { }
        return null;
    }

    public static String parentUrl(String url) {
        String u = clean(url);
        int i = u.lastIndexOf('/');
        if (i <= 6) return null;   // smb://host 不再往上
        return u.substring(0, i);
    }
}
