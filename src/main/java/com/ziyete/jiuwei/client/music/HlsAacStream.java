package com.ziyete.jiuwei.client.music;

import org.jcodec.codecs.aac.ADTSParser;import org.jcodec.codecs.aac.AACDecoder;
import org.jcodec.common.model.AudioBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * HLS(m3u8) → 可播放的 PCM 流。
 *
 * 国内电台的官方直播源基本都是 m3u8，而 Java Sound 完全不认这套协议：
 * 里面是 MPEG-TS 分片、音频轨是 ADTS 封装的 AAC，Java 既没有 TS 解复用也没有 AAC 解码器。
 *
 * 这里自己把整条链路补上：
 *   拉 m3u8 清单 → 按序号下 TS 分片 → TS 解复用挑出音频 PID →
 *   切 ADTS 帧 → 用内嵌的纯 Java AAC 解码器（JAAD，随 jcodec 一起打包）解成 PCM →
 *   通过管道交给播放器，边下边放，相当于自己做了个最小 HLS 客户端。
 *
 * 播放器拿到的就是标准的 PCM 16bit 小端，跟普通 MP3 一样对待。
 */
public class HlsAacStream {

    /** 约 12 秒的音频缓冲，够抗住一次分片下载抖动 */
    private static final int PIPE_BYTES = 1 << 21;

    /** 这个地址是不是 HLS（后缀或正文 #EXTM3U） */
    public static boolean isHls(String url, int timeoutSec) {
        if (url == null) return false;
        String u = url.toLowerCase();
        if (u.contains(".m3u8") || u.contains("chunklist")) return true;
        try {
            byte[] head = getBytes(url, timeoutSec, 2048).data;
            String t = new String(head, StandardCharsets.ISO_8859_1);
            return t.contains("#EXTM3U") || t.contains("#EXT-X-");
        } catch (Exception e) {
            return false;
        }
    }

    /** 快速验证一条 m3u8 是否真能解出音频（拉清单 + 下一片 + 解复用 + 读帧头，不解整片） */
    public static boolean quickCheck(String url, int timeoutSec) {
        try {
            Playlist pl = loadPlaylist(url, timeoutSec);
            if (pl.segments.isEmpty()) return false;
            String seg = pl.segments.get(pl.segments.size() - 1);
            byte[] ts = getBytes(seg, timeoutSec, 0).data;
            byte[] es = demux(ts);
            if (es == null) return false;
            if (isMp3Payload(es)) {
                javazoom.jl.decoder.Bitstream bs =
                        new javazoom.jl.decoder.Bitstream(new java.io.ByteArrayInputStream(es));
                javazoom.jl.decoder.Header h = bs.readFrame();
                int rate = 0;
                if (h != null) {
                    try {
                        javazoom.jl.decoder.SampleBuffer sb =
                                (javazoom.jl.decoder.SampleBuffer) new javazoom.jl.decoder.Decoder()
                                        .decodeFrame(h, bs);
                        if (sb != null) rate = sb.getSampleFrequency();
                    } catch (Exception ignored) {
                    }
                }
                try { bs.close(); } catch (Exception ignored) { }
                return rate > 0;
            }
            List<byte[]> fr = splitAdts(es);
            if (fr.isEmpty()) return false;
            ByteBuffer bb = ByteBuffer.wrap(fr.get(0));
            ADTSParser.Header h = ADTSParser.read(bb);
            return h.getSampleRate() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** 打开一条 HLS 直播：返回已确认格式的 PCM 流 */
    public static AudioInputStream open(String m3u8, int timeoutSec) throws Exception {
        Playlist first = loadPlaylist(m3u8, timeoutSec);
        if (first.segments.isEmpty()) throw new StreamProbe.BadStream("m3u8 里没有分片");

        // 从倒数第二个分片开始（最后一片可能还没写完）
        int start = Math.max(0, first.segments.size() - 2);
        List<String> initial = new ArrayList<>(first.segments.subList(start, first.segments.size()));

        // 先解一片，拿到采样率/声道
        Format fmt = null;
        List<byte[]> firstPcm = new ArrayList<>();
        for (String seg : initial) {
            try {
                byte[] ts = getBytes(seg, timeoutSec).data;
                Chunk c = decodeChunk(ts, null, fmt);
                if (c != null && c.pcm.length > 0) {
                    firstPcm.add(c.pcm);
                    if (fmt == null) fmt = c.format;
                }
            } catch (Exception ignored) {
            }
        }
        if (fmt == null) throw new StreamProbe.BadStream("m3u8 里没解出可播放的音轨");

        PipedInputStream pipe = new PipedInputStream(PIPE_BYTES);
        OutputStream out = new PipedOutputStream(pipe);
        // 注意：初始那两片的 PCM 加起来常常超过管道缓冲（48k/立体声一片 10 秒就 1.9MB），
        // 在这里直接写会在没人读管道时死锁，所以必须放到喂流线程里先喂。
        // （原来这里就是实机"一直显示连接中"的根因）

        final AudioFormat af = new AudioFormat(fmt.rate, 16, fmt.channels, true, false);
        final Format f0 = fmt;
        final Set<String> done = new HashSet<>(first.segments);
        final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean(false);

        Thread t = new Thread(() -> {
            AACDecoder dec = null;
            try {
                feed(firstPcm, out);
            } catch (Exception ignored) {
                // 管道关了就结束
            }
            try {
                while (!closed.get()) {
                    Playlist pl;
                    try {
                        pl = loadPlaylist(m3u8, Math.max(8, timeoutSec));
                    } catch (Exception e) {
                        Thread.sleep(2500);
                        continue;
                    }
                    // 新出现的分片
                    List<String> fresh = new ArrayList<>();
                    for (String s : pl.segments) if (!done.contains(s)) fresh.add(s);
                    if (fresh.isEmpty()) {
                        Thread.sleep(1500);
                        continue;
                    }
                    for (String seg : fresh) {
                        byte[] ts;
                        try {
                            ts = getBytes(seg, Math.max(10, timeoutSec)).data;
                        } catch (Exception e) {
                            done.add(seg);
                            continue;
                        }
                        Chunk c = decodeChunk(ts, dec, f0);
                        done.add(seg);
                        if (c == null || c.pcm.length == 0) continue;
                        out.write(c.pcm);
                        out.flush();
                        if (dec == null && c.decoder != null) dec = c.decoder;
                        // 避免落后太多：done 太多时只保留最近 200 个
                        if (done.size() > 400) {
                            Set<String> keep = new HashSet<>(pl.segments);
                            done.retainAll(keep);
                        }
                    }
                }
            } catch (Exception e) {
                // 管道被关（停止播放）→ 正常退出
            } finally {
                try { out.close(); } catch (Exception ignored) { }
            }
        }, "jiuwei-hls");
        t.setDaemon(true);
        t.start();

        return new AudioInputStream(pipe, af, javax.sound.sampled.AudioSystem.NOT_SPECIFIED) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                try { super.close(); } catch (Exception ignored) { }
                try { out.close(); } catch (Exception ignored) { }
            }
        };
    }

    private static void feed(List<byte[]> chunks, OutputStream out) {
        try {
            for (byte[] p : chunks) { out.write(p); }
            out.flush();
        } catch (Exception ignored) { }
    }

    // -------------------------------------------------------------- 结构

    static class Format {
        int rate = 48000;
        int channels = 2;
        /** 载荷是 MP3（TS 里的 MP3 音轨，qtfm 的 ?format=mp3 就长这样） */
        boolean mp3;
    }

    static class Chunk {
        byte[] pcm;
        Format format;
        AACDecoder decoder;
    }

    static class Playlist {
        String base;
        List<String> segments = new ArrayList<>();
    }

    /** ES 里的载荷是 MP3 还是 ADTS-AAC：前 11 位帧同步一样，靠 layer 两位区分（ADTS 恒为 00） */
    static boolean isMp3Payload(byte[] es) {
        int lim = Math.min(es.length, 4096);
        for (int i = 0; i + 1 < lim; i++) {
            if ((es[i] & 0xFF) == 0xFF && (es[i + 1] & 0xE0) == 0xE0) {
                return (es[i + 1] & 0x06) != 0;
            }
        }
        return false;
    }

    /** MP3 载荷：用 jlayer 逐帧解（qtfm 的 ?format=mp3 分片就是 TS 里装 MP3） */
    static Chunk decodeMp3Chunk(byte[] es, Format fmt) {
        Format f = fmt == null ? new Format() : fmt;
        f.mp3 = true;
        ByteArrayOutputStream pcm = new ByteArrayOutputStream(Math.max(4096, es.length));
        javazoom.jl.decoder.Bitstream bs =
                new javazoom.jl.decoder.Bitstream(new java.io.ByteArrayInputStream(es));
        javazoom.jl.decoder.Decoder jd = new javazoom.jl.decoder.Decoder();
        try {
            javazoom.jl.decoder.Header h;
            while ((h = bs.readFrame()) != null) {
                javazoom.jl.decoder.SampleBuffer sb;
                try {
                    sb = (javazoom.jl.decoder.SampleBuffer) jd.decodeFrame(h, bs);
                } catch (Exception e) {
                    sb = null;
                }
                if (sb != null) {
                    if (fmt == null) {
                        f.rate = sb.getSampleFrequency() > 0 ? sb.getSampleFrequency() : f.rate;
                        f.channels = sb.getChannelCount() > 0 ? sb.getChannelCount() : f.channels;
                    }
                    pcm.write(Mp3StreamPlayer.toBytes(sb));
                }
                bs.closeFrame();
            }
        } catch (Exception ignored) {
        } finally {
            try { bs.close(); } catch (Exception ignored) { }
        }
        Chunk c = new Chunk();
        c.pcm = pcm.toByteArray();
        c.format = f;
        return c;
    }

    /** 解一片 TS：解复用 → 按载荷类型解（TS 里可能是 ADTS-AAC，也可能是 MP3） */
    static Chunk decodeChunk(byte[] ts, AACDecoder dec, Format fmt) {
        byte[] es = demux(ts);
        if (es == null) return null;
        if (isMp3Payload(es)) return decodeMp3Chunk(es, fmt);

        List<byte[]> frames = splitAdts(es);
        if (frames.isEmpty()) return null;

        Format f = fmt == null ? new Format() : fmt;
        if (dec == null) {
            try {
                ByteBuffer bb = ByteBuffer.wrap(frames.get(0));
                ADTSParser.Header h = ADTSParser.read(bb);
                f.rate = h.getSampleRate();
                f.channels = Math.max(1, h.getChanConfig());
                dec = new AACDecoder(ADTSParser.adtsToStreamInfo(h));
            } catch (Exception e) {
                return null;
            }
        }

        ByteArrayOutputStream pcm = new ByteArrayOutputStream(frames.size() * 4096);
        ByteBuffer scratch = ByteBuffer.allocateDirect(16384);
        for (byte[] fr : frames) {
            try {
                ByteBuffer fb = ByteBuffer.wrap(fr);
                AudioBuffer ab = dec.decodeFrame(fb, scratch);
                if (ab == null || ab.getData() == null) continue;
                ByteBuffer d = ab.getData().duplicate();
                d.rewind();
                if (d.remaining() <= 0) continue;
                byte[] p = new byte[d.remaining()];
                d.get(p);
                pcm.write(p);
            } catch (Exception ignored) {
                // 单帧坏掉不影响整片
            }
        }
        Chunk c = new Chunk();
        c.pcm = pcm.toByteArray();
        c.format = f;
        c.decoder = dec;
        return c;
    }

    /** 192 字节 TS 包 → 该音频 PID 的 ES 数据（自动挑 ADTS 帧最多的 PID） */
    static byte[] demux(byte[] ts) {
        if (ts == null || ts.length < 8) return null;
        // qtfm 这类分片本身就是裸 ADTS(.aac 文件)，没有 TS 封装：直接当 ES 交给切帧
        int hits = 0;
        int checks = 0;
        for (int i = 0; i + 188 <= Math.min(ts.length, 1880); i += 188) {
            checks++;
            if ((ts[i] & 0xFF) == 0x47) hits++;
        }
        if (checks == 0 || hits * 2 < checks) return ts;

        int n = ts.length / 188;
        if (n <= 0) return null;
        java.util.Map<Integer, ByteArrayOutputStream> byPid = new java.util.HashMap<>();
        for (int i = 0; i + 188 <= ts.length; i += 188) {
            if ((ts[i] & 0xFF) != 0x47) continue;
            int pid = ((ts[i + 1] & 0x1F) << 8) | (ts[i + 2] & 0xFF);
            boolean start = (ts[i + 1] & 0x40) != 0;
            int afc = (ts[i + 3] >> 4) & 0x3;
            int off = i + 4;
            int end = i + 188;
            if (afc == 0 || afc == 2) continue;
            if (afc == 3) {
                int alen = ts[off] & 0xFF;
                off += 1 + alen;
            }
            if (off >= end) continue;
            if (start) {
                if (off + 9 <= end && ts[off] == 0 && ts[off + 1] == 0 && ts[off + 2] == 1) {
                    int hdrLen = ts[off + 8] & 0xFF;
                    int es = off + 9 + hdrLen;
                    if (es < end) byPid.computeIfAbsent(pid, k -> new ByteArrayOutputStream()).write(ts, es, end - es);
                }
            } else {
                byPid.computeIfAbsent(pid, k -> new ByteArrayOutputStream()).write(ts, off, end - off);
            }
        }
        byte[] best = null;
        int bestN = -1;
        for (java.util.Map.Entry<Integer, ByteArrayOutputStream> e : byPid.entrySet()) {
            byte[] d = e.getValue().toByteArray();
            int cnt = 0;
            // ADTS 用严格掩码（layer 位必须为 00）数；MP3 载荷要求 layer 位非零、
            // 且排除 MPEG-2.5/保留版本组合，避免把普通字节流里的 0xFF 当帧头
            for (int i = 0; i + 2 < d.length && cnt < 4000; i++) {
                if ((d[i] & 0xFF) != 0xFF) continue;
                int b1 = d[i + 1] & 0xFF;
                if ((b1 & 0xF6) == 0xF0) { cnt++; continue; }
                if ((b1 & 0xF0) == 0xF0 && (b1 & 0x06) != 0 && (d[i + 2] & 0x0C) != 0x0C) cnt++;
            }
            if (cnt > bestN && cnt > 0) { bestN = cnt; best = d; }
        }
        return best;
    }

    /** 一段 ES 切成完整 ADTS 帧 */
    static List<byte[]> splitAdts(byte[] d) {
        List<byte[]> out = new ArrayList<>();
        int p = 0;
        while (p + 7 <= d.length) {
            if ((d[p] & 0xFF) != 0xFF || (d[p + 1] & 0xF6) != 0xF0) { p++; continue; }
            int len = ((d[p + 3] & 0x03) << 11) | ((d[p + 4] & 0xFF) << 3) | ((d[p + 5] >> 5) & 0x07);
            if (len < 7 || p + len > d.length) { p++; continue; }
            byte[] f = new byte[len];
            System.arraycopy(d, p, f, 0, len);
            out.add(f);
            p += len;
        }
        return out;
    }

    // -------------------------------------------------------------- 下载

    static class Bytes { byte[] data; }

    static Bytes getBytes(String url, int timeoutSec) throws IOException {
        return getBytes(url, timeoutSec, 0);
    }

    static Bytes getBytes(String url, int timeoutSec, int limit) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(Math.max(1, timeoutSec) * 1000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
        c.setRequestProperty("Accept", "*/*");
        c.setInstanceFollowRedirects(true);
        int code = c.getResponseCode();
        if (code / 100 != 2 && code != 206) throw new IOException("HTTP " + code);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) {
                bos.write(b, 0, n);
                if (limit > 0 && bos.size() >= limit) break;
            }
        }
        Bytes out = new Bytes();
        out.data = bos.toByteArray();
        return out;
    }

    static Playlist loadPlaylist(String m3u8, int timeoutSec) throws Exception {
        Playlist pl = new Playlist();
        String text = new String(getBytes(m3u8, timeoutSec, 0).data, StandardCharsets.UTF_8);
        String cur = m3u8;

        // master playlist → 挑一个子清单（优先 audio-only 变体）
        if (text.contains("#EXT-X-STREAM-INF")) {
            String base = baseOf(cur);
            String pick = null;
            List<String> lines = lines(text);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (!line.startsWith("#EXT-X-STREAM-INF")) continue;
                if (i + 1 < lines.size()) {
                    String cand = lines.get(i + 1);
                    String abs = cand.startsWith("http") ? cand : base + cand;
                    if (pick == null) pick = abs;
                }
            }
            if (pick == null) throw new StreamProbe.BadStream("m3u8 主清单里没有可用码率");
            cur = pick;
            text = new String(getBytes(cur, timeoutSec, 0).data, StandardCharsets.UTF_8);
        }

        pl.base = baseOf(cur);
        String scheme = cur.startsWith("https") ? "https:" : "http:";
        for (String line : lines(text)) {
            if (line.startsWith("#")) continue;
            if (line.startsWith("http")) pl.segments.add(line);
            else if (line.startsWith("//")) pl.segments.add(scheme + line);   // 协议相对，qtfm 就长这样
            else pl.segments.add(pl.base + line);
        }
        return pl;
    }

    /**
     * qtfm / qingting 的 mp3 直链（lhttp.qtfm.cn/live/276/64k.mp3）都有同 ID 的 AAC HLS 形态，
     * 走的是另一个 CDN：实测一片 56KB 只用 0.1 秒，而原来的 mp3 直连只有 0.35~0.78 倍实时。
     * 能转就转，转不了（不是 qtfm 地址 / 没 ID）返回 null。
     */
    /**
     * qtfm / qingting 的 mp3 直连换成它们的 HW 加速域名。
     * 实测同一个台上限差别很大：普通 lhttp 域只有 0.35~0.78 倍实时（必然断续），
     * HW 域能跑到 1.4~2.8 倍，所以只要看到这两家的地址，一律走 HW 域。
     * 不是这两家的地址返回 null。
     */
    public static String qtfmHw(String url) {
        if (url == null) return null;
        String u = url.toLowerCase();
        if (!u.contains("qtfm.cn") && !u.contains("qingting.fm")) return null;
        int i = u.indexOf("/live/");
        if (i < 0) return null;
        int start = i + 6;
        int end = start;
        while (end < u.length() && Character.isDigit(u.charAt(end))) end++;
        if (end == start) return null;
        String id = url.substring(start, end);
        String host = u.contains("qingting.fm") ? "lhttp-hw.qingting.fm" : "lhttp-hw.qtfm.cn";
        // 64k mp3 是这两家最小的通用码率，HW 域实测够实时
        return "https://" + host + "/live/" + id + "/64k.mp3";
    }

    /** 兼容旧调用：现在等价于 qtfmHw（不再往 HE-AAC 的 HLS 上转） */
    public static String qtfmAlias(String url) {
        return qtfmHw(url);
    }

    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\\r?\\n")) {
            String t = l.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    static String baseOf(String url) {
        try {
            URI u = URI.create(url);
            String path = u.getRawPath() == null ? "/" : u.getRawPath();
            int slash = path.lastIndexOf('/');
            String basePath = slash >= 0 ? path.substring(0, slash + 1) : "/";
            return u.getScheme() + "://" + u.getAuthority() + basePath;
        } catch (Exception e) {
            int i = url.lastIndexOf('/');
            return i > 0 ? url.substring(0, i + 1) : url;
        }
    }
}
