package com.thinker.photomark;

import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 极简 WebDAV 客户端：PROPFIND 列表 + PUT 上传，只用 HttpURLConnection */
public class WebDav {

    public static class Item {
        public String name;
        public long size;
        public String date;
    }

    private static String auth(String user, String pass) {
        return "Basic " + Base64.encodeToString((user + ":" + pass).getBytes(), Base64.NO_WRAP);
    }

    private static String join(String base, String name) {
        if (!base.endsWith("/")) base = base + "/";
        return base + name;
    }

    /** 列目录；返回 null 表示失败 */
    public static List<Item> list(String url, String user, String pass) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url.endsWith("/") ? url : url + "/").openConnection();
            c.setRequestMethod("PROPFIND");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setRequestProperty("Depth", "1");
            c.setRequestProperty("Content-Type", "application/xml; charset=utf-8");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            String body = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:displayname/><d:getcontentlength/><d:getlastmodified/>"
                    + "</d:prop></d:propfind>";
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
            }
            int code = c.getResponseCode();
            if (code != 207 && code != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[8192];
                int r;
                while ((r = in.read(b)) > 0) sb.append(new String(b, 0, r, "UTF-8"));
            }
            return parse(sb.toString());
        } catch (Exception e) {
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
            if (!name.toLowerCase().endsWith(".pmbak")) continue;
            Item it = new Item();
            it.name = java.net.URLDecoder.decode(name);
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

    /** 上传文件；返回 null 表示成功，"OK_PARENT" 表示写到了上级目录，其它为错误描述 */
    public static String put(String url, String user, String pass, File file, String remoteName) {
        return putTo(url, user, pass, file, remoteName, true);
    }

    private static String putTo(String url, String user, String pass, File file, String remoteName, boolean allowParent) {
        try {
            if (probe(url, user, pass) == 404) mkdir(url, user, pass);   // 有目录就直接传
            HttpURLConnection c = (HttpURLConnection) new URL(join(url, remoteName)).openConnection();
            c.setRequestMethod("PUT");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(file.length());
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setInstanceFollowRedirects(false);
            try (OutputStream os = c.getOutputStream();
                 FileInputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            int code = c.getResponseCode();
            if (code >= 200 && code < 300) return null;
            if (code == 405 && allowParent) {            // 目录不可写：退到上级再传一次
                String parent = parentOf(url);
                if (parent != null) {
                    String r2 = putTo(parent, user, pass, file, remoteName, false);
                    if (r2 == null) return "OK_PARENT";
                }
            }
            return "服务器返回 " + code;
        } catch (Exception e) {
            return "上传失败：" + e.getMessage();
        }
    }

    /** 下载备份到本地文件；返回 null 表示成功 */
    public static String get(String url, String user, String pass, String remoteName, File out) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(join(url, remoteName)).openConnection();
            c.setRequestMethod("GET");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return "服务器返回 " + code;
            try (InputStream in = c.getInputStream();
                 FileOutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            return null;
        } catch (Exception e) {
            return "下载失败：" + e.getMessage();
        }
    }

    /** 只看状态码探测（PROPFIND Depth:0）；-1 表示网络异常 */
    public static int probe(String url, String user, String pass) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url.endsWith("/") ? url : url + "/").openConnection();
            c.setRequestMethod("PROPFIND");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setRequestProperty("Depth", "0");
            c.setRequestProperty("Content-Type", "application/xml; charset=utf-8");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            String body = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:resourcetype/></d:prop></d:propfind>";
            try (OutputStream os = c.getOutputStream()) { os.write(body.getBytes("UTF-8")); }
            int code = c.getResponseCode();
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                if (in != null) { byte[] b = new byte[2048]; while (in.read(b) > 0) { } }
            }
            return code;
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
            return -1;
        }
    }

    public static String lastError = "";

    private static String parentOf(String url) {
        try {
            java.net.URL u = new java.net.URL(url);
            String path = u.getPath();
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            int i = path.lastIndexOf('/');
            if (i <= 0) return null;
            String parent = path.substring(0, i);
            return u.getProtocol() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "") + parent;
        } catch (Exception e) { return null; }
    }

    /** 单次写探测；返回 null 成功，否则带 URL 与服务器正文的错误描述 */
    private static String tryPut(String url, String user, String pass) {
        String name = "pm-probe-" + System.currentTimeMillis() + ".txt";
        byte[] body = "PhotoMark".getBytes();
        try {
            String target = join(url, name);
            HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
            c.setRequestMethod("PUT");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(false);
            try (OutputStream os = c.getOutputStream()) { os.write(body); }
            int code = c.getResponseCode();
            String text = "";
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                if (in != null) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] b = new byte[1024];
                    int r;
                    while ((r = in.read(b)) > 0 && bo.size() < 4096) bo.write(b, 0, r);
                    text = bo.toString("UTF-8").replaceAll("\\s+", " ").trim();
                }
            }
            if (code >= 200 && code < 300) {
                try {
                    HttpURLConnection del = (HttpURLConnection) new URL(target).openConnection();
                    del.setRequestMethod("DELETE");
                    del.setRequestProperty("Authorization", auth(user, pass));
                    del.setConnectTimeout(8000);
                    del.setReadTimeout(8000);
                    del.getResponseCode();
                } catch (Exception ignored) { }
                return null;
            }
            if (code == 409) { mkdir(url, user, pass); return "DIR_MISSING"; }
            if (code == 301 || code == 302 || code == 307 || code == 308) {
                return "HTTP " + code + "（服务器要求重定向，地址应填最终 DAV 地址）";
            }
            if (text.length() > 90) text = text.substring(0, 90) + "…";
            return "HTTP " + code + " @ " + target + (text.isEmpty() ? "" : " · " + text);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + "：" + (e.getMessage() == null ? "无详情" : e.getMessage());
        }
    }

    /** 写探测：先试目标目录，不行再试它的上级；返回 null=目录可写，"ROOT_ONLY"=只有上级可写 */
    public static String probeWrite(String url, String user, String pass) {
        if (probe(url, user, pass) == 404) mkdir(url, user, pass);
        String r = tryPut(url, user, pass);
        if ("DIR_MISSING".equals(r)) {
            mkdir(url, user, pass);
            r = tryPut(url, user, pass);
        }
        if (r == null) return null;
        lastError = r;
        String parent = parentOf(url);
        if (parent != null) {
            String r2 = tryPut(parent, user, pass);
            if (r2 == null) return "ROOT_ONLY";
            lastError = r + " ｜ 上级同样失败：" + r2;
        }
        return lastError;
    }

    /** 建目录；已存在（405/301 等）视为成功 */
    public static boolean mkdir(String url, String user, String pass) {
        try {
            String u = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestMethod("MKCOL");
            c.setRequestProperty("Authorization", auth(user, pass));
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.getOutputStream().close();
            int code = c.getResponseCode();
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                if (in != null) { byte[] b = new byte[1024]; while (in.read(b) > 0) { } }
            }
            return code == 201 || code == 405 || code == 301 || code == 302 || code == 200 || code == 204;
        } catch (Exception e) {
            return false;
        }
    }

    /** 测速；返回毫秒或 -1 */
    public static long ping(String url, String user, String pass) {
        long t0 = System.currentTimeMillis();
        List<Item> l = list(url, user, pass);
        return l == null ? -1 : System.currentTimeMillis() - t0;
    }
}
