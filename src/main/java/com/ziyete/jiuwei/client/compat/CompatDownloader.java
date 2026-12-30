package com.ziyete.jiuwei.client.compat;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 兼容模组的实际下载器。
 *
 * <p>设计口径（已和玩家逐条定过，见方案里的"下载优化"三批计划）：
 * <ul>
 *   <li>只从官方源直链下载（Modrinth CDN / CurseForge CDN），不镜像别人的 jar</li>
 *   <li>清单给了 sha1 就校验 sha1；官方源不给的（部分 CurseForge 条目）退化为核对文件大小</li>
 *   <li>覆盖 mods 里同名旧文件前先备份到 {@code mods/.jiuwei_compat/backup/}，方便回滚</li>
 *   <li><b>第一批</b>：断点续传（{@code .part} 复用 + Range 请求 + 206/200 判定）、
 *       小于 4 MB 的文件不做续传（重下比续传便宜）、进度三件套（已下/总 + 速度 + 剩余时间）</li>
 *   <li><b>第二批</b>：失败按清单里的备用地址<b>换源</b>重试（不是同一个 URL 死磕）、
 *       自动识别 Windows 系统代理（只用于本下载器，不改游戏的全局网络设置）</li>
 *   <li><b>第三批（暂不做）</b>：分块并行、多文件并发 —— 会踩 CDN 防护，先不碰</li>
 * </ul>
 */
public final class CompatDownloader {

    private static final Logger LOG = LogUtils.getLogger();

    public static final CompatDownloader INSTANCE = new CompatDownloader();

    /** 小于等于这个就不做断点续传和 Range 探测：从零重下更便宜 */
    private static final long SMALL_FILE = 4L * 1024 * 1024;
    /** 速度采样窗口 */
    private static final long SAMPLE_MS = 500;
    /** 块大小 */
    private static final int BUF = 256 * 1024;

    public enum Phase {
        /** 没在下载 */
        IDLE,
        /** 正在下 */
        RUNNING,
        /** 全部下完 */
        FINISHED,
        /** 有项目失败（其余照下） */
        PARTIAL_FAILED,
        /** 玩家取消 */
        CANCELLED
    }

    private volatile Phase phase = Phase.IDLE;
    private volatile CompatEntry current;
    private volatile long got;
    private volatile long total;
    /** 最近一条状态文字（"正在下载 xxx"/"校验中"/"已取消"） */
    private volatile String message = "";
    private volatile boolean cancelled;
    private volatile HttpURLConnection activeConn;
    private Thread worker;
    private volatile int doneCount;
    private volatile int failCount;

    // ---- 第一批/第二批新增的可观察状态 ----
    /** 当前速度（字节/秒）；0 = 还没测出来 */
    private volatile long speed;
    /** 当前这个文件是不是接着上次的 .part 继续下的 */
    private volatile boolean resumed;
    /** 这次实际用的源（直链或备用地址），空 = 还没开始 */
    private volatile String usedSource = "";
    /** 速度滑动平均用的采样点 */
    private long sampleAt;
    private long sampleGot;

    private CompatDownloader() {}

    public Phase phase() {
        return phase;
    }

    public CompatEntry current() {
        return current;
    }

    public long got() {
        return got;
    }

    public long total() {
        return total;
    }

    public String message() {
        return message;
    }

    public int doneCount() {
        return doneCount;
    }

    public int failCount() {
        return failCount;
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public long speed() {
        return speed;
    }

    public boolean resumed() {
        return resumed;
    }

    public String usedSource() {
        return usedSource;
    }

    /** 剩余秒数；-1 = 算不出来 */
    public long etaSeconds() {
        long t = total;
        long g = got;
        long s = speed;
        if (s <= 0 || t <= 0) {
            return -1;
        }
        return Math.max(0, (t - g) / s);
    }

    /** 这次下载是否走了系统代理（空串 = 直连） */
    public String proxyNote() {
        return ProxySupport.note();
    }

    /** mods 目录 */
    public static Path modsDir() {
        return FMLPaths.GAMEDIR.get().resolve("mods");
    }

    /** 临时目录（下载中的 .part 与旧文件备份都放这） */
    private static Path workDir() {
        return modsDir().resolve(".jiuwei_compat");
    }

    /** 开始下载一批（会忽略已是最新的项） */
    public void start(List<CompatEntry> items) {
        if (isRunning() || items == null || items.isEmpty()) {
            return;
        }
        List<CompatEntry> queue = new ArrayList<>(items);
        queue.sort(Comparator.comparingInt(e -> e.section().ordinal()));

        // 代理只在这里探一次（读环境变量 / 注册表），失败就当直连
        ProxySupport.resolve();

        cancelled = false;
        doneCount = 0;
        failCount = 0;
        got = 0;
        total = 0;
        speed = 0;
        resumed = false;
        usedSource = "";
        current = null;
        message = "准备中…";
        for (CompatEntry e : queue) {
            e.error = null;
            e.progress = 0f;
        }
        phase = Phase.RUNNING;

        worker = new Thread(() -> run(queue), "jiuwei-compat-downloader");
        worker.setDaemon(true);
        worker.start();
    }

    /** 取消（正在连的会立刻断开） */
    public void cancel() {
        if (!isRunning()) {
            return;
        }
        cancelled = true;
        message = "正在取消…";
        HttpURLConnection c = activeConn;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    private void run(List<CompatEntry> queue) {
        try {
            Files.createDirectories(workDir().resolve("backup"));
            for (CompatEntry e : queue) {
                if (cancelled) {
                    break;
                }
                current = e;
                if (!e.downloadable()) {
                    continue;
                }
                try {
                    downloadOne(e);
                    e.progress = 1f;
                    doneCount++;
                } catch (Throwable t) {
                    if (cancelled) {
                        break;
                    }
                    failCount++;
                    e.error = shortReason(t);
                    e.progress = -1f;
                    LOG.warn("[兼容下载] {} 失败: {}", e.id, t.toString());
                }
            }
        } catch (Throwable t) {
            LOG.warn("[兼容下载] 目录准备失败: {}", t.toString());
            message = "无法创建下载目录";
            phase = Phase.PARTIAL_FAILED;
            return;
        } finally {
            current = null;
            activeConn = null;
            speed = 0;
        }
        if (cancelled) {
            phase = Phase.CANCELLED;
            message = "已取消，已下完的文件保留在 mods 里";
        } else if (failCount > 0) {
            phase = Phase.PARTIAL_FAILED;
            message = "有 " + failCount + " 项没下成功，可重试或点官网手动下";
        } else {
            phase = Phase.FINISHED;
            message = "全部下载完成，重启游戏生效";
        }
    }

    /**
     * 下单个：先按清单直链试，失败就换备用地址；全都失败再把主地址从零重试一次。
     * （"换源"比"同地址重试"有用得多，这是从 PCL 的多源切换学来的）
     */
    private void downloadOne(CompatEntry e) throws Exception {
        List<String> urls = e.urls();
        if (urls.isEmpty()) {
            throw new IOException("清单里没有可下载地址");
        }
        Exception last = null;
        for (String u : urls) {
            if (cancelled) {
                throw new IOException("已取消");
            }
            try {
                fetch(e, u);
                return;
            } catch (Throwable t) {
                if (cancelled) {
                    throw new IOException("已取消");
                }
                // 代理端口连不上（客户端没开）：立刻退直连，别让整批下载被堵死
                if (ProxySupport.active() && connectFailure(t)) {
                    ProxySupport.disableForSession();
                    message = "代理连不上，改成直连重试";
                    try {
                        fetch(e, u);
                        return;
                    } catch (Throwable t2) {
                        if (cancelled) {
                            throw new IOException("已取消");
                        }
                        last = t2 instanceof Exception ex ? ex : new IOException(t2.toString());
                    }
                    continue;
                }
                last = t instanceof Exception ex ? ex : new IOException(t.toString());
                LOG.warn("[兼容下载] {} 这个源失败（{}）: {}", e.id, host(u), t.toString());
                message = "换源重试 " + e.displayName();
                sleepQuiet(600);
            }
        }
        // 主地址再来一次（此时 .part 已被校验失败逻辑清掉，等于从零下）
        if (cancelled) {
            throw new IOException("已取消");
        }
        try {
            fetch(e, urls.get(0));
            return;
        } catch (Throwable t) {
            if (cancelled) {
                throw new IOException("已取消");
            }
            last = t instanceof Exception ex ? ex : new IOException(t.toString());
        }
        throw last == null ? new IOException("未知错误") : last;
    }

    private void fetch(CompatEntry e, String url) throws Exception {
        Path part = workDir().resolve(e.fileName + ".part");
        Path meta = workDir().resolve(e.fileName + ".part.meta");
        Path target = modsDir().resolve(e.fileName);

        long want = Math.max(0, e.size);
        usedSource = url;
        message = "正在下载 " + e.displayName();

        // ---- 决定要不要续传 ----
        long existing = Files.exists(part) ? Files.size(part) : 0;
        long from = 0;
        boolean allowResume = want > SMALL_FILE;   // 小文件不续传；大小未知也不续传（没法判完整性）
        if (existing > 0) {
            if (allowResume && existing < want) {
                from = existing;
            } else {
                Files.deleteIfExists(part);  // 大小已经不对了，或本来就不该复用
            }
        }

        got = from;
        total = want;
        resumed = from > 0;
        e.progress = total > 0 ? Math.min(0.999f, (float) got / (float) total) : 0f;
        if (resumed) {
            message = "续传 " + e.displayName() + "（已下 " + mb(got) + "）";
        }
        speed = 0;
        sampleAt = System.currentTimeMillis();
        sampleGot = got;

        Hit hit = open(url, from);
        activeConn = hit.conn;
        long streamFrom = from;
        try (InputStream in = hit.conn.getInputStream()) {
            if (hit.code == 206) {
                // 服务器真支持 Range：确认起点对得上再接着写
                long start = parseContentRange(hit.conn, true);
                long tot = parseContentRange(hit.conn, false);
                if (tot > 0) {
                    total = tot;
                }
                if (start != from || from <= 0) {
                    // 起点对不上（或本来就没要 Range 却回 206）：老实从零写
                    streamFrom = 0;
                    resumed = false;
                    got = 0;
                }
            } else {
                // 200：服务器不吃 Range（或不支持），只能从零来
                long len = hit.conn.getContentLengthLong();
                if (len > 0) {
                    total = len;
                }
                streamFrom = 0;
                resumed = false;
                got = 0;
            }

            got = streamFrom;
            OutputStream out = streamFrom > 0
                    ? Files.newOutputStream(part, StandardOpenOption.APPEND)
                    : Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);

            try (out) {
                byte[] buf = new byte[BUF];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled) {
                        throw new IOException("已取消");
                    }
                    out.write(buf, 0, n);
                    got += n;

                    long now = System.currentTimeMillis();
                    if (now - sampleAt >= SAMPLE_MS) {
                        long dt = now - sampleAt;
                        long db = got - sampleGot;
                        if (dt > 0 && db > 0) {
                            long inst = (long) (db / (dt / 1000.0));
                            speed = speed <= 0 ? inst : (long) (speed * 0.7 + inst * 0.3);
                        } else if (db <= 0 && dt > 3000) {
                            speed = 0;  // 卡住了，别把旧速度一直挂着骗人
                        }
                        sampleAt = now;
                        sampleGot = got;
                    }
                    if (total > 0) {
                        e.progress = Math.min(0.999f, (float) got / (float) total);
                    }
                }
            }

            long partLen = Files.size(part);
            if (total > 0 && partLen != total) {
                if (partLen < total) {
                    // 连接提前断了：留着 .part，下次能续上
                    writeMeta(meta, total);
                    throw new IOException("连接中断（已下 " + mb(partLen) + " / " + mb(total) + "）");
                }
                Files.deleteIfExists(part);
                throw new IOException("文件比预期大");
            }

            message = "校验 " + e.displayName();
            String actualSha1 = sha1Of(part);
            long actualSize = partLen;
            try {
                checkIntegrity(e, actualSha1, actualSize);
            } catch (IOException bad) {
                // 校验不过：可能是拼了不同源的半截文件，清掉 .part 重新再来
                Files.deleteIfExists(part);
                Files.deleteIfExists(meta);
                throw bad;
            }

            // 覆盖前先备份旧文件
            if (Files.exists(target)) {
                Path bak = workDir().resolve("backup").resolve(Files.getLastModifiedTime(target).toMillis()
                        + "_" + target.getFileName());
                Files.move(target, bak, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.createDirectories(modsDir());
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(meta);

            e.installedVersion = e.latestVersion;
            e.status = CompatEntry.Status.UP_TO_DATE;
            e.progress = 1f;
            LOG.info("[兼容下载] {} 完成: {} ({} B, sha1={}, 源={}{})", e.id, target, actualSize, actualSha1,
                    usedSource, resumed ? ", 续传" : "");
        } finally {
            activeConn = null;
            if (hit != null && hit.conn != null) {
                hit.conn.disconnect();
            }
        }
    }

    /** sha1 有值就严格校验；没有就核对大小 */
    private void checkIntegrity(CompatEntry e, String actualSha1, long actualSize) throws IOException {
        String want = e.sha1;
        if (want != null && !want.isBlank()) {
            if (!want.equalsIgnoreCase(actualSha1)) {
                throw new IOException("sha1 不符（期望 " + want + "，实际 " + actualSha1 + "）");
            }
            return;
        }
        if (e.size > 0 && actualSize != e.size) {
            throw new IOException("文件大小不符（期望 " + e.size + " B，实际 " + actualSize + " B）");
        }
    }

    // ---------------------------------------------------------------- 网络小工具

    /** 一次成功的连接（码只可能是 200 或 206） */
    private record Hit(HttpURLConnection conn, int code) {}

    /**
     * 打开连接，手动跟重定向（最多 6 跳）。
     * {@code from > 0} 时带 {@code Range: bytes=from-}，让服务器回 206 就能接着写。
     * 走系统代理（如果探到了），否则直连。
     */
    private static Hit open(String rawUrl, long from) throws IOException {
        URL u = new URL(rawUrl);
        for (int hop = 0; hop < 6; hop++) {
            URLConnection raw = ProxySupport.open(u);
            HttpURLConnection c = (HttpURLConnection) raw;
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "jiuwei-compat/1.1 (Minecraft mod)");
            // 直连拿原始字节，别让 CDN 压成 gzip 把长度和 Range 算乱
            c.setRequestProperty("Accept-Encoding", "identity");
            if (from > 0) {
                c.setRequestProperty("Range", "bytes=" + from + "-");
            }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && code != 304) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) {
                    throw new IOException("重定向但没给 Location");
                }
                u = new URL(u, loc);
                continue;
            }
            if (code == 200 || code == 206) {
                return new Hit(c, code);
            }
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        throw new IOException("重定向次数过多");
    }

    /** 从 {@code Content-Range: bytes 123-456/789} 里取起点或总长；取不到返回 -1 */
    private static long parseContentRange(HttpURLConnection c, boolean wantStart) {
        String v = c.getHeaderField("Content-Range");
        if (v == null) {
            return -1;
        }
        try {
            int slash = v.lastIndexOf('/');
            if (wantStart) {
                int sp = v.indexOf(' ');
                int dash = v.indexOf('-');
                if (sp < 0 || dash < 0) {
                    return -1;
                }
                return Long.parseLong(v.substring(sp + 1, dash));
            }
            if (slash < 0) {
                return -1;
            }
            return Long.parseLong(v.substring(slash + 1).trim());
        } catch (Exception ignored) {
            return -1;
        }
    }

    private static void writeMeta(Path meta, long total) {
        try {
            Files.writeString(meta, "total=" + total + "\n");
        } catch (Throwable ignored) {
        }
    }

    /** 对整文件算 sha1（续传拼起来的也算得对） */
    private static String sha1Of(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[BUF];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return toHex(md.digest());
    }

    /**
     * 是不是"根本没连上"这类错误（拒绝连接 / 域名解析不了）。
     * <p>用在代理降级判断上：这种情况八成是代理客户端没开，直连往往反而是通的。
     */
    private static boolean connectFailure(Throwable t) {
        Throwable c = t;
        for (int i = 0; i < 6 && c != null; i++) {
            if (c instanceof java.net.ConnectException
                    || c instanceof java.net.NoRouteToHostException
                    || c instanceof java.net.UnknownHostException) {
                return true;
            }
            c = c.getCause();
        }
        return false;
    }

    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    /** 人看的体积 */
    public static String mb(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format("%.0f KB", kb);
        }
        double m = kb / 1024.0;
        if (m < 1024) {
            return String.format("%.1f MB", m);
        }
        return String.format("%.2f GB", m / 1024.0);
    }

    /** 人看的速度 */
    public static String speedText(long bps) {
        if (bps <= 0) {
            return "";
        }
        return mb(bps) + "/s";
    }

    /** 人看的剩余时间 */
    public static String etaText(long seconds) {
        if (seconds < 0) {
            return "剩余时间算不出";
        }
        if (seconds < 60) {
            return "剩余 " + seconds + " 秒";
        }
        long m = seconds / 60;
        long s = seconds % 60;
        if (m < 60) {
            return "剩余 " + m + " 分" + (s > 0 ? " " + s + " 秒" : "");
        }
        return "剩余 " + (m / 60) + " 小时 " + (m % 60) + " 分";
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String shortReason(Throwable t) {
        String s = t.getMessage();
        if (s == null || s.isBlank()) {
            s = t.getClass().getSimpleName();
        }
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
