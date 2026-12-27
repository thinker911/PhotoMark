package com.thinker.photomark;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通用 WebDAV 客户端：Basic + Digest 认证、自动跟随重定向、路径自动编码，
 * 支持 PROPFIND 列目录 / MKCOL 建目录 / PUT 上传 / GET 下载 / DELETE 删除。
 * 只用 HttpURLConnection，不引第三方依赖。
 */
public class WebDav {

    public static class Item {
        public String name;
        public long size;
        public String date;
    }

    public static String lastError = "";
    /** 最近一次连接测试的分步状态，便于定位是哪一步被服务器拒绝 */
    public static String lastStep = "";

    private static final int CONNECT = 12000;
    private static final int READ = 30000;

    // ───────────────────────── URL 处理

    /** 补协议、去空格、编码路径 */
    static String normalize(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return s;
        if (!s.matches("(?i)^https?://.*")) s = "https://" + s;
        return encodeUrl(s);
    }

    static String encodeUrl(String url) {
        try {
            URL u = new URL(url);
            String path = u.getPath();
            if (path == null || path.isEmpty()) path = "/";
            String[] parts = path.split("/", -1);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) sb.append('/');
                if (i == 0) continue;
                sb.append(encodeSeg(parts[i]));
            }
            String p = sb.toString();
            if (p.isEmpty()) p = "/";
            if (!p.startsWith("/")) p = "/" + p;
            String q = u.getQuery();
            return u.getProtocol() + "://" + u.getAuthority() + p + (q == null ? "" : "?" + q);
        } catch (Exception e) {
            return url;
        }
    }

    /** 单个路径段编码；已经带 %XX 的不再二次编码 */
    static String encodeSeg(String seg) {
        if (seg == null || seg.isEmpty()) return "";
        if (seg.matches(".*%[0-9A-Fa-f]{2}.*")) return seg;
        try {
            return URLEncoder.encode(seg, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return seg;
        }
    }

    private static String join(String base, String name) {
        String b = base == null ? "" : base;
        if (!b.endsWith("/")) b = b + "/";
        return b + encodeSeg(name);
    }

    // ───────────────────────── 认证

    private static String basic(String user, String pass) {
        return "Basic " + Base64.encodeToString((user + ":" + pass).getBytes(), Base64.NO_WRAP);
    }

    private static String md5(String s) throws Exception {
        MessageDigest d = MessageDigest.getInstance("MD5");
        byte[] b = d.digest(s.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    /** 解析 Digest challenge 并给出 Authorization；算不出返回 null */
    private static String digest(String challenge, String method, String uri, String user, String pass) {
        try {
            Map<String, String> p = new LinkedHashMap<>();
            Matcher m = Pattern.compile("(\\w+)=\"([^\"]*)\"|(\\w+)=(\\w+)").matcher(challenge);
            while (m.find()) {
                if (m.group(1) != null) p.put(m.group(1).toLowerCase(Locale.US), m.group(2));
                else if (m.group(3) != null) p.put(m.group(3).toLowerCase(Locale.US), m.group(4));
            }
            String realm = p.get("realm"), nonce = p.get("nonce");
            if (realm == null || nonce == null) return null;
            String qop = p.get("qop"), opaque = p.get("opaque"), algo = p.get("algorithm");
            if (algo != null && !algo.toUpperCase(Locale.US).startsWith("MD5")) return null;
            String cnonce = "pmcnonce";
            String ha1 = md5(user + ":" + realm + ":" + pass);
            if (algo != null && algo.equalsIgnoreCase("MD5-sess")) ha1 = md5(ha1 + ":" + nonce + ":" + cnonce);
            String ha2 = md5(method + ":" + uri);
            StringBuilder sb = new StringBuilder();
            sb.append("Digest username=\"").append(user).append("\", realm=\"").append(realm)
                    .append("\", nonce=\"").append(nonce).append("\", uri=\"").append(uri).append("\", ");
            String resp;
            if (qop != null && qop.toLowerCase(Locale.US).contains("auth")) {
                resp = md5(ha1 + ":" + nonce + ":00000001:" + cnonce + ":auth:" + ha2);
                sb.append("qop=auth, nc=00000001, cnonce=\"").append(cnonce).append("\", ");
            } else {
                resp = md5(ha1 + ":" + nonce + ":" + ha2);
            }
            sb.append("response=\"").append(resp).append("\"");
            if (opaque != null) sb.append(", opaque=\"").append(opaque).append("\"");
            if (algo != null) sb.append(", algorithm=").append(algo);
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ───────────────────────── HTTP 基础

    private static class Resp {
        int code;
        String body = "";
        String location;
    }

    private static final String UA = "PhotoMark/1.1 (Android)";

    private static String snippet(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 90 ? t.substring(0, 90) + "…" : t;
    }

    private static String describe(Resp r, String url) {
        return "HTTP " + r.code + " @ " + url + (r.body.isEmpty() ? "" : " · " + snippet(r.body));
    }

    private static okhttp3.OkHttpClient http() {
        okhttp3.OkHttpClient.Builder b = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false);
        // 备份目标多为局域网 NAS，普遍使用自签名证书：仅对 WebDAV 这一独立客户端
        // 放宽服务端证书与主机名校验，不影响 App 其它网络请求。
        try {
            javax.net.ssl.X509TrustManager trustAll = new javax.net.ssl.X509TrustManager() {
                @Override
                public void checkClientTrusted(java.security.cert.X509Certificate[] chain, String authType) { }
                @Override
                public void checkServerTrusted(java.security.cert.X509Certificate[] chain, String authType) { }
                @Override
                public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                    return new java.security.cert.X509Certificate[0];
                }
            };
            javax.net.ssl.SSLContext sc = javax.net.ssl.SSLContext.getInstance("TLS");
            sc.init(null, new javax.net.ssl.TrustManager[]{trustAll}, new java.security.SecureRandom());
            b.sslSocketFactory(sc.getSocketFactory(), trustAll);
            b.hostnameVerifier((hostname, session) -> true);
        } catch (Exception ignored) {
            // 初始化失败时退回系统默认校验，不影响 HTTP 明文连接
        }
        return b.build();
    }

    private static okhttp3.Request req(String method, String url, String auth, byte[] body,
                                       String ctype, Map<String, String> extra) {
        okhttp3.Request.Builder b = new okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "*/*")
                .header("Cache-Control", "no-cache");
        if (auth != null && !auth.isEmpty()) b.header("Authorization", auth);
        if (ctype != null) b.header("Content-Type", ctype);
        if (extra != null) {
            for (Map.Entry<String, String> e : extra.entrySet()) b.header(e.getKey(), e.getValue());
        }
        if (body != null) {
            okhttp3.MediaType mt = okhttp3.MediaType.parse(ctype == null ? "application/octet-stream" : ctype);
            b.method(method, okhttp3.RequestBody.create(mt, body));
        } else {
            b.method(method, null);
        }
        return b.build();
    }

    private static String text(okhttp3.Response r) {
        try {
            okhttp3.ResponseBody rb = r.body();
            if (rb == null) return "";
            String s = rb.string();
            return s.length() > 262144 ? s.substring(0, 262144) : s;
        } catch (Exception e) {
            return "";
        }
    }

    /** 发一次请求：401 时按 Digest 重试一次，3xx 自动跟最多 3 跳 */
    private static Resp call(String method, String url, String user, String pass,
                             byte[] body, String ctype, Map<String, String> extra, int readTimeout) throws Exception {
        String cur = url;
        String auth = basic(user, pass);
        boolean digestTried = false;
        for (int hop = 0; hop <= 3; hop++) {
            okhttp3.Response r = http().newCall(req(method, cur, auth, body, ctype, extra)).execute();
            int code = r.code();
            if (code == 401 && !digestTried) {
                String wa = r.header("WWW-Authenticate");
                r.close();
                if (wa != null && wa.toLowerCase(Locale.US).contains("digest")) {
                    String h = digest(wa, method, new URL(cur).getPath(), user, pass);
                    if (h != null) { auth = h; digestTried = true; hop--; continue; }
                }
                Resp rr = new Resp();
                rr.code = code;
                return rr;
            }
            if (code == 301 || code == 302 || code == 307 || code == 308) {
                String loc = r.header("Location");
                r.close();
                if (loc != null) {
                    cur = new URL(new URL(cur), loc).toString();
                    continue;
                }
            }
            Resp resp = new Resp();
            resp.code = code;
            resp.location = r.header("Location");
            resp.body = text(r);
            r.close();
            return resp;
        }
        Resp r = new Resp();
        r.code = -1;
        r.body = "重定向次数过多";
        return r;
    }

    // ───────────────────────── 目录

    /** 列目录；返回 null 表示失败 */
    public static List<Item> list(String url, String user, String pass) {
        try {
            String base = normalize(url);
            if (!base.endsWith("/")) base += "/";
            byte[] body = ("<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:displayname/><d:getcontentlength/><d:getlastmodified/><d:resourcetype/>"
                    + "</d:prop></d:propfind>").getBytes("UTF-8");
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Depth", "1");
            Resp r = call("PROPFIND", base, user, pass, body, "application/xml; charset=utf-8", h, READ);
            if (r.code != 207 && r.code != 200) {
                lastError = describe(r, base);
                return null;
            }
            return parse(r.body);
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
            return null;
        }
    }

    private static List<Item> parse(String xml) {
        List<Item> out = new ArrayList<>();
        Pattern resp = Pattern.compile("<[^>]*:?response[^>]*>([\\s\\S]*?)</[^>]*:?response>",
                Pattern.CASE_INSENSITIVE);
        Matcher m = resp.matcher(xml);
        while (m.find()) {
            String blk = m.group(1);
            String href = first(blk, "href");
            if (href == null) continue;
            href = href.trim();
            if (href.endsWith("/")) continue;                       // 目录
            String name = href.substring(href.lastIndexOf('/') + 1);
            if (!name.toLowerCase(Locale.US).endsWith(".pmbak")) continue;
            Item it = new Item();
            try { it.name = URLDecoder.decode(name, "UTF-8"); } catch (Exception e) { it.name = name; }
            String len = first(blk, "getcontentlength");
            try { it.size = len == null ? 0 : Long.parseLong(len.trim()); } catch (Exception ignored) { }
            it.date = first(blk, "getlastmodified");
            out.add(it);
        }
        java.util.Collections.sort(out, (a, b) -> b.name.compareTo(a.name));
        return out;
    }

    private static String first(String s, String tag) {
        Matcher m = Pattern.compile("<[^>]*:?" + tag + "[^>]*>([\\s\\S]*?)</[^>]*:?" + tag + ">",
                Pattern.CASE_INSENSITIVE).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** 只看状态码（PROPFIND Depth:0）；-1 表示网络异常 */
    public static int probe(String url, String user, String pass) {
        try {
            String base = normalize(url);
            if (!base.endsWith("/")) base += "/";
            byte[] body = ("<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:resourcetype/></d:prop></d:propfind>").getBytes("UTF-8");
            Map<String, String> h = new LinkedHashMap<>();
            h.put("Depth", "0");
            Resp r = call("PROPFIND", base, user, pass, body, "application/xml; charset=utf-8", h, READ);
            if (r.code == -1) lastError = snippet(r.body);
            return r.code;
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
            return -1;
        }
    }

    /** 建目录；已存在（405/301 等）视为成功 */
    public static boolean mkdir(String url, String user, String pass) {
        try {
            String u = normalize(url);
            while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
            String[] cand = {u + "/", u};      // 规范是带斜杠，兼容只认不带斜杠的服务器
            for (String target : cand) {
                Resp r = call("MKCOL", target, user, pass, new byte[0], null, null, READ);
                if (r.code == 200 || r.code == 201 || r.code == 204
                        || r.code == 301 || r.code == 302 || r.code == 405) return true;
                if (r.code != 404 && r.code != 409) lastError = describe(r, target);
            }
            return false;
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
            return false;
        }
    }

    /** 逐级创建目录（父级缺失时也能建出来） */
    public static boolean mkdirs(String url, String user, String pass) {
        try {
            URL u = new URL(url);
            String path = u.getPath() == null ? "/" : u.getPath();
            String acc = "";
            boolean allOk = true;
            for (String seg : path.split("/")) {
                if (seg.isEmpty()) continue;
                acc += "/" + seg;
                String target = u.getProtocol() + "://" + u.getAuthority() + acc;
                int c = probe(target, user, pass);
                if (c == 404 || c == 409) {
                    if (!mkdir(target, user, pass)) allOk = false;
                }
            }
            return allOk;
        } catch (Exception e) {
            lastStep = "mkdirs " + e.getClass().getSimpleName();
            return false;
        }
    }

    // ───────────────────────── 上传 / 下载

    /** 上传文件；返回 null 成功，"OK_PARENT" 写到了上级，其它为错误 */
    public static String put(String url, String user, String pass, File file, String remoteName) {
        return put(url, user, pass, file, remoteName, null);
    }

    public static String put(String url, String user, String pass, File file, String remoteName,
                             Backup.ByteProgress pr) {
        return putTo(normalize(url), user, pass, file, remoteName, true, pr);
    }

    private static String putTo(String url, String user, String pass, File file, String remoteName,
                                boolean allowParent, Backup.ByteProgress pr) {
        try {
            String base = url;
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            int code = probe(base, user, pass);
            if (code == 404) mkdir(base, user, pass);
            String target = join(base, remoteName);
            Resp r = sendFile(target, user, pass, file, pr);
            if (r.code >= 200 && r.code < 300) return null;
            if (r.code == 409 || r.code == 403) {
                mkdirs(base, user, pass);
                Resp r3 = sendFile(target, user, pass, file, pr);
                if (r3.code >= 200 && r3.code < 300) return null;
                r = r3;
            }
            if (r.code == 405 && allowParent) {
                String parent = parentOf(base);
                if (parent != null) {
                    String r2 = putTo(parent, user, pass, file, remoteName, false, pr);
                    if (r2 == null) return "OK_PARENT";
                }
            }
            return describe(r, target);
        } catch (Exception e) {
            return "上传失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** 流式上传体：按 256KB 一批写出去，比 OkHttp 默认 8K 拷贝少很多次系统调用 */
    private static okhttp3.RequestBody fileBody(final File file) {
        return fileBody(file, null);
    }

    private static okhttp3.RequestBody fileBody(final File file, final Backup.ByteProgress pr) {
        return new okhttp3.RequestBody() {
            @Override public okhttp3.MediaType contentType() {
                return okhttp3.MediaType.parse("application/octet-stream");
            }
            @Override public long contentLength() { return file.length(); }
            @Override public void writeTo(okio.BufferedSink sink) throws java.io.IOException {
                byte[] buf = new byte[256 * 1024];
                long total = file.length(), done = 0;
                try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        sink.write(buf, 0, r);
                        done += r;
                        if (pr != null) pr.onProgress(done, total);
                    }
                }
            }
        };
    }

    /** PUT 文件（流式，不占内存），内部处理 Digest 与重定向 */
    private static Resp sendFile(String target, String user, String pass, File file,
                                 Backup.ByteProgress pr) throws Exception {
        String cur = target;
        String auth = basic(user, pass);
        boolean digestTried = false;
        for (int hop = 0; hop <= 3; hop++) {
            okhttp3.Request req = new okhttp3.Request.Builder()
                    .url(cur)
                    .header("User-Agent", UA)
                    .header("Authorization", auth)
                    .method("PUT", fileBody(file, pr))
                    .build();
            okhttp3.Response r = http().newCall(req).execute();
            int code = r.code();
            if (code == 401 && !digestTried) {
                String wa = r.header("WWW-Authenticate");
                r.close();
                if (wa != null && wa.toLowerCase(Locale.US).contains("digest")) {
                    String h = digest(wa, "PUT", new URL(cur).getPath(), user, pass);
                    if (h != null) { auth = h; digestTried = true; hop--; continue; }
                }
                Resp rr = new Resp();
                rr.code = code;
                return rr;
            }
            if (code == 301 || code == 302 || code == 307 || code == 308) {
                String loc = r.header("Location");
                r.close();
                if (loc != null) {
                    cur = new URL(new URL(cur), loc).toString();
                    continue;
                }
            }
            Resp resp = new Resp();
            resp.code = code;
            resp.body = text(r);
            r.close();
            return resp;
        }
        Resp r = new Resp();
        r.code = -1;
        r.body = "重定向次数过多";
        return r;
    }

    /** 下载到本地文件；返回 null 成功 */
    /** 删除服务器上的一个文件；返回 null 成功，否则错误描述 */
    public static String delete(String url, String user, String pass, String remoteName) {
        String target = join(normalize(url), remoteName);
        try {
            Resp r = call("DELETE", target, user, pass, null, null, null, READ);
            if (r.code >= 200 && r.code < 300) return null;
            return describe(r, target);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
        }
    }

    public static String get(String url, String user, String pass, String remoteName, File out) {
        try {
            String cur = join(normalize(url), remoteName);
            String auth = basic(user, pass);
            boolean digestTried = false;
            for (int hop = 0; hop <= 3; hop++) {
                okhttp3.Request req = new okhttp3.Request.Builder()
                        .url(cur)
                        .header("User-Agent", UA)
                        .header("Authorization", auth)
                        .build();
                okhttp3.Response r = http().newCall(req).execute();
                int code = r.code();
                if (code == 401 && !digestTried) {
                    String wa = r.header("WWW-Authenticate");
                    r.close();
                    if (wa != null && wa.toLowerCase(Locale.US).contains("digest")) {
                        String h = digest(wa, "GET", new URL(cur).getPath(), user, pass);
                        if (h != null) { auth = h; digestTried = true; hop--; continue; }
                    }
                    return "服务器返回 401";
                }
                if (code == 301 || code == 302 || code == 307 || code == 308) {
                    String loc = r.header("Location");
                    r.close();
                    if (loc != null) {
                        cur = new URL(new URL(cur), loc).toString();
                        continue;
                    }
                }
                if (code < 200 || code >= 300) {
                    r.close();
                    return "服务器返回 " + code;
                }
                try (InputStream in = r.body().byteStream(); OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                r.close();
                return null;
            }
            return "重定向次数过多";
        } catch (Exception e) {
            return "下载失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static String parentOf(String url) {
        try {
            URL u = new URL(url);
            String path = u.getPath();
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            int i = path.lastIndexOf('/');
            if (i <= 0) return null;
            return u.getProtocol() + "://" + u.getAuthority() + path.substring(0, i);
        } catch (Exception e) {
            return null;
        }
    }

    /** 上级目录地址（根目录返回 null） */
    public static String parentUrl(String url) {
        String base = normalize(url);
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return parentOf(base);
    }

    // ───────────────────────── 写探测

    /** 单次写探测；返回 null 成功，否则错误描述 */
    private static String tryPut(String url, String user, String pass) {
        String name = "pm-probe-" + System.currentTimeMillis() + ".txt";
        File tmp = null;
        try {
            tmp = File.createTempFile("pmprobe", ".txt");
            try (FileOutputStream fo = new FileOutputStream(tmp)) { fo.write("PhotoMark".getBytes()); }
            String target = join(url, name);
            Resp r = sendFile(target, user, pass, tmp, null);
            if (r.code >= 200 && r.code < 300) {
                call("DELETE", target, user, pass, null, null, null, READ);
                return null;
            }
            if (r.code == 409) return "DIR_MISSING";
            if (r.code == 301 || r.code == 302 || r.code == 307 || r.code == 308) {
                return "HTTP " + r.code + "（服务器要求重定向，地址应填最终 DAV 地址）";
            }
            return describe(r, target);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
        } finally {
            if (tmp != null) tmp.delete();
        }
    }

    /** 写探测：先试目标目录，不行再试上级；null=可写，ROOT_ONLY=只有上级可写 */
    public static String probeWrite(String url, String user, String pass) {
        String base = normalize(url);
        StringBuilder steps = new StringBuilder();
        int pc = probe(base, user, pass);
        steps.append("PROPFIND ").append(pc < 0 ? "失败" : pc);
        boolean mkOk = true;
        if (pc == 404 || pc == 409) {
            mkOk = mkdir(base, user, pass);
            steps.append(" / MKCOL ").append(mkOk ? "成功" : ("失败 " + snippet(lastError)));
        }
        String r = tryPut(base, user, pass);
        if ("DIR_MISSING".equals(r)) {
            boolean ok2 = mkdir(base, user, pass);
            mkOk = mkOk && ok2;
            steps.append(" / MKCOL(补) ").append(ok2 ? "成功" : ("失败 " + snippet(lastError)));
            r = tryPut(base, user, pass);
        }
        steps.append(" / PUT ").append(r == null ? "成功" : snippet(r));
        lastStep = steps.toString();
        if (r == null) return null;
        lastError = r;
        // 目录本来就没有、服务器又不让建：直接告诉用户去网页端建，别绕到“留空根目录”
        if (!mkOk && (r.contains("403") || r.contains("409") || r.contains("405") || r.contains("501"))) {
            return "MKCOL_DENIED";
        }
        String parent = parentOf(base);
        if (parent != null) {
            String r2 = tryPut(parent, user, pass);
            if (r2 == null) return "ROOT_ONLY";
            lastError = r + " ｜ 上级同样失败：" + r2;
        }
        return lastError;
    }

    /** 测速；返回毫秒或 -1 */
    public static long ping(String url, String user, String pass) {
        long t0 = System.currentTimeMillis();
        List<Item> l = list(url, user, pass);
        return l == null ? -1 : System.currentTimeMillis() - t0;
    }
}
