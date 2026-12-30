package com.ziyete.jiuwei.client.music;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 流探测 + 可播化（裸 Socket 版）。
 *
 * 为什么要绕开普通 HTTP 客户端：
 *   大量电台用的是 ICY 协议（响应第一行是 "ICY 200 OK" 而不是 "HTTP/1.1 200 OK"），
 *   Java 的 HttpClient 和 Java Sound 都不认这行，于是一个能出声的台也会被判"播不了"。
 *   这里自己发请求、自己读状态行与响应头，把 status 行统一掉，只把 body 交给播放器。
 *
 * 顺带做的转换：
 *   · .m3u / .pls 播放列表 → 解析出里面的真直链，递归一次
 *   · .m3u8（HLS）→ Java 解不了，判坏
 *   · 网页 / 404 报错页 → 台已挂，判坏
 *   · AAC(ADTS/HE-AAC) → Java 没有解码器，判坏
 */
public class StreamProbe {

    /** 明确不可播的流。permanent=true 表示"这个台本身就不是能播的格式"（HLS/AAC/网页/404），
     *  永久拉黑；超时、连接被重置这类只是暂时抽风，不写黑名单，下次还能再试。 */
    public static class BadStream extends IOException {
        public final boolean permanent;
        public BadStream(String m) { this(m, false); }
        public BadStream(String m, boolean permanent) { super(m); this.permanent = permanent; }
    }

    /**
     * 这条 MP3 直播到底跑不跑得赢实时。
     * 打开流后测 windowMs 毫秒，看产出了多少秒音频：>=1.2 才可能连续播，
     * 低于 1 就是"点了没声、播一会儿断"的根因（国内不少 64k 台就是这样）。
     */
    public static double realtimeFactor(String url, int windowMs) {
        javax.sound.sampled.AudioInputStream in = null;
        try {
            in = Mp3StreamPlayer.open(url, 9);
            javax.sound.sampled.AudioFormat f = in.getFormat();
            int fs = f.getFrameSize() > 0 ? f.getFrameSize() : 4;
            double rate = f.getFrameRate() > 0 ? f.getFrameRate() : 44100;
            byte[] buf = new byte[4096];
            long t0 = System.currentTimeMillis();
            long total = 0;
            int n;
            while (System.currentTimeMillis() - t0 < windowMs) {
                n = in.read(buf);
                if (n <= 0) break;
                total += n;
            }
            double wall = (System.currentTimeMillis() - t0) / 1000.0;
            if (wall <= 0) return 0;
            return (total / (fs * rate)) / wall;
        } catch (Exception e) {
            return 0;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    public static InputStream openPlayable(String url, int timeoutSec) throws Exception {
        return open(url, timeoutSec, 3);

    }

    private static InputStream open(String url, int timeoutSec, int depthLeft) throws Exception {
        URI u;
        try {
            u = URI.create(url.trim());
        } catch (Exception e) {
            throw new BadStream("地址不合法");
        }
        String scheme = u.getScheme() == null ? "http" : u.getScheme().toLowerCase();
        String host = u.getHost();
        if (host == null || host.isEmpty()) throw new BadStream("地址里没有主机名");
        int port = u.getPort() > 0 ? u.getPort() : (scheme.equals("https") ? 443 : 80);

        String path = u.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (u.getRawQuery() != null) path = path + "?" + u.getRawQuery();

        Socket sock = new Socket();
        try {
            // qtfm / qingting 这类国内台 TCP 握手常常要 3~9 秒，6 秒会把能播的台误判成连不上
            sock.connect(new InetSocketAddress(host, port),
                    Math.min(15000, Math.max(6000, timeoutSec * 1000)));
            sock.setSoTimeout(Math.max(1, timeoutSec) * 1000);

            if (scheme.equals("https")) {
                javax.net.ssl.SSLSocketFactory f = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket) f.createSocket(sock, host, port, true);
                javax.net.ssl.SSLParameters p = ssl.getSSLParameters();
                p.setServerNames(java.util.List.of(new javax.net.ssl.SNIHostName(host)));
                ssl.setSSLParameters(p);
                ssl.startHandshake();
                sock = ssl;
                sock.setSoTimeout(Math.max(1, timeoutSec) * 1000);
            }

            OutputStream os = sock.getOutputStream();
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + host + "\r\n"
                    + "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36\r\n"
                    + "Accept: */*\r\n"
                    + "Icy-MetaData: 0\r\n"
                    + "Connection: close\r\n\r\n";
            os.write(req.getBytes(StandardCharsets.ISO_8859_1));
            os.flush();

            BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 1 << 16);

            String status = readLine(in);
            if (status == null) throw new BadStream("服务器没有响应");
            int code = 200;
            if (status.startsWith("HTTP/")) {
                String[] sp = status.split(" ");
                if (sp.length < 2) throw new BadStream("响应行异常");
                code = safeInt(sp[1], 200);
            } else if (status.toUpperCase().startsWith("ICY")) {
                String[] sp = status.split(" ");
                code = sp.length >= 2 ? safeInt(sp[1], 200) : 200;
            } else {
                throw new BadStream("不是 HTTP/ICY 响应：" + trim(status));
            }

            String ctype = "";
            String location = null;
            String line;
            int guard = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (++guard > 200) break;
                int c = line.indexOf(':');
                if (c <= 0) continue;
                String k = line.substring(0, c).trim().toLowerCase();
                String v = line.substring(c + 1).trim();
                if (k.equals("content-type")) ctype = v.toLowerCase();
                else if (k.equals("location")) location = v;
            }

            if (code / 100 == 3 && location != null && !location.isEmpty()) {
                if (depthLeft <= 0) throw new BadStream("跳转次数过多");
                sock.close();
                String abs = location.startsWith("http") ? location
                        : (location.startsWith("/") ? scheme + "://" + host + (port == 80 || port == 443 ? "" : ":" + port) + location
                        : scheme + "://" + host + "/" + location);
                return open(abs, timeoutSec, depthLeft - 1);
            }
            if (code / 100 != 2) throw new BadStream("HTTP " + code, code == 404 || code == 403 || code == 410);

            byte[] head = readHead(in, timeoutSec);
            String kind = classify(head, ctype);

            switch (kind) {
                case "mp3":
                case "ogg":
                    return new SequenceInputStream(new ByteArrayInputStream(head), in);

                case "m3u":
                case "pls": {
                    if (depthLeft <= 0) throw new BadStream("播放列表里没有可用的音频直链");
                    String child = pickUrl(new String(head, StandardCharsets.ISO_8859_1));
                    if (child == null || child.equals(url)) throw new BadStream("播放列表里没找到直链");
                    sock.close();
                    return open(child, timeoutSec, depthLeft - 1);
                }

                case "hls":
                    // m3u8 现在由 HlsAacStream 单独处理；这里只是兜底，不算永久坏台
                    throw new BadStream("m3u8(HLS) 流", false);

                case "aac":
                    throw new BadStream("AAC 流，Java 没有解码器", true);

                case "html":
                    throw new BadStream("返回的是网页，台已经挂了", true);

                default:
                    throw new BadStream("不是 MP3/OGG 流");
            }
        } catch (BadStream e) {
            closeQuiet(sock);
            throw e;
        } catch (IOException e) {
            closeQuiet(sock);
            throw new BadStream(e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (Exception e) {
            closeQuiet(sock);
            throw new BadStream(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** 读前若干字节用于判定；不硬等凑满，够判断就走 */
    private static byte[] readHead(InputStream in, int timeoutSec) throws IOException {
        byte[] buf = new byte[2048];
        int n = 0;
        long deadline = System.currentTimeMillis() + Math.max(2, timeoutSec) * 1000L;
        while (n < buf.length) {
            int r;
            try {
                r = in.read(buf, n, buf.length - n);
            } catch (java.net.SocketTimeoutException ste) {
                if (n >= 64) break;
                throw ste;
            }
            if (r < 0) break;
            n += r;
            if (n >= buf.length) break;
            if (n >= 64 && System.currentTimeMillis() > deadline) break;
            if (n >= 1024) break;
        }
        return Arrays.copyOf(buf, n);
    }

    /** 判类型：MP3 帧同步 / ID3 / OggS / #EXTM3U / [Playlist] / File1= / '<' / ADTS */
    public static String classify(byte[] head, String ctype) {
        if (head == null || head.length < 4) {
            if (ctype.contains("mpeg") || ctype.contains("mp3")) return "mp3";
            return "empty";
        }
        if (head[0] == 'I' && head[1] == 'D' && head[2] == '3') return "mp3";
        if (head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S') return "ogg";
        if ((head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0) {
            // 前 11 位是帧同步，MP3 和 ADTS(AAC) 都一样，靠 layer 位区分：
            //   ADTS 的 layer 两位固定 00；MP3 是 Layer I/II/III(11/10/01)，永远不为 0
            if ((head[1] & 0x06) == 0) return "aac";
            return "mp3";
        }

        String txt = new String(head, StandardCharsets.ISO_8859_1).trim();
        if (txt.startsWith("<") || txt.toLowerCase().startsWith("<!doctype")) return "html";
        String up = txt.toUpperCase();
        if (up.startsWith("#EXTM3U")) return up.contains("#EXT-X-") ? "hls" : "m3u";
        if (up.startsWith("[PLAYLIST]") || up.startsWith("FILE1=")) return "pls";
        int at = up.indexOf("#EXTM3U");
        if (at >= 0 && at <= 8) return up.contains("#EXT-X-") ? "hls" : "m3u";

        if (ctype.contains("mpeg") || ctype.contains("mp3") || ctype.contains("ogg") || ctype.contains("octet-stream"))
            return "mp3";
        if (ctype.contains("aac") || ctype.contains("mp4")) return "aac";
        if (ctype.contains("mpegurl")) return "hls";
        if (ctype.contains("html") || ctype.contains("text/plain")) return "html";
        return "unknown";
    }

    private static String pickUrl(String text) {
        for (String line : text.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.toUpperCase().startsWith("FILE")) {
                int eq = t.indexOf('=');
                if (eq > 0) t = t.substring(eq + 1).trim();
            }
            if (t.startsWith("http://") || t.startsWith("https://")) return t;
        }
        return null;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') sb.append((char) b);
            if (sb.length() > 4096) break;
        }
        if (sb.length() == 0 && b < 0) return null;
        return sb.toString();
    }

    private static int safeInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    private static String trim(String s) {
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private static void closeQuiet(Socket s) {
        try { s.close(); } catch (Exception ignored) { }
    }
}
