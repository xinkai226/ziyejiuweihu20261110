package com.ziyete.jiuwei.client.compat;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 读玩家机器上的系统代理，<b>只给本下载器自己用</b>。
 *
 * <p>为什么只给自己用：改 {@code System.setProperty("http.proxyHost")} 是全局的，
 * 会连带影响游戏里别的网络请求（比如登录、遥测），出了问题很难查。所以这里只在
 * 建连接时传一个 {@link Proxy} 对象。
 *
 * <p>探测顺序：环境变量 {@code HTTPS_PROXY/http_proxy} → Windows 注册表
 * {@code HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings} 的
 * {@code ProxyEnable/ProxyServer}（Clash、v2rayN 这类客户端默认写的就是这里）。
 * 只能识别固定地址的代理；如果是 PAC 脚本（AutoConfigURL）则放弃，走直连。
 */
final class ProxySupport {

    private static final Logger LOG = LogUtils.getLogger();

    private static volatile Proxy proxy = Proxy.NO_PROXY;
    private static volatile String note = "";
    private static volatile boolean resolved;

    private ProxySupport() {}

    /** 本次下载实际走的代理描述（"127.0.0.1:7890"）；空串 = 直连 */
    static String note() {
        return note;
    }

    static boolean active() {
        return proxy != Proxy.NO_PROXY;
    }

    /**
     * 代理连不通时，本次会话内永久退回直连。
     * <p>玩家开了"系统代理"但客户端没启动时，注册表里照样写着 127.0.0.1:7897，
     * 照着走会把所有下载都堵死 —— 那时候直连反而是通的，所以必须能退。
     */
    static synchronized void disableForSession() {
        if (proxy != Proxy.NO_PROXY) {
            LOG.warn("[兼容下载] 代理 {} 连不上，本次会话改成直连", note);
        }
        proxy = Proxy.NO_PROXY;
        note = "";
        resolved = true;
    }

    /** 探一次，结果缓存；失败不抛，静默当直连 */
    static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            String env = firstNonBlank(
                    System.getenv("HTTPS_PROXY"), System.getenv("https_proxy"),
                    System.getenv("HTTP_PROXY"), System.getenv("http_proxy"));
            if (env != null) {
                apply(env, "环境变量");
                return;
            }
            if (!isWindows()) {
                return;
            }
            String enable = regQuery("ProxyEnable");
            if (enable == null || "0x0".equalsIgnoreCase(enable.trim()) || "0".equals(enable.trim())) {
                LOG.info("[兼容下载] 未检测到系统代理，直连下载");
                return;
            }
            String server = regQuery("ProxyServer");
            if (server == null || server.isBlank()) {
                // 可能是 PAC 脚本，解析不了，别乱猜
                LOG.info("[兼容下载] 系统代理没写固定地址（可能用 PAC），按直连处理");
                return;
            }
            apply(server, "系统");
        } catch (Throwable t) {
            LOG.info("[兼容下载] 代理探测失败（{}），按直连处理", t.toString());
        }
    }

    /** 建连接（未 connect），有代理就带上代理 */
    static URLConnection open(URL u) throws java.io.IOException {
        if (!resolved) {
            resolve();
        }
        Proxy p = proxy;
        return p == Proxy.NO_PROXY ? u.openConnection() : u.openConnection(p);
    }

    // ---------------------------------------------------------------- 内部

    private static void apply(String raw, String from) {
        String v = raw.trim();
        if (v.isEmpty()) {
            return;
        }
        String hostPort = v;
        Proxy.Type type = Proxy.Type.HTTP;
        if (v.indexOf('=') > 0) {
            // http=1.2.3.4:8080;https=1.2.3.4:8080;socks=1.2.3.4:1080
            String socks = pick(v, "socks");
            if (socks != null) {
                hostPort = socks;
                type = Proxy.Type.SOCKS;
            } else {
                String https = pick(v, "https");
                hostPort = https != null ? https : pick(v, "http");
                if (hostPort == null) {
                    return;
                }
            }
        }
        // 去掉可能带的 scheme
        int scheme = hostPort.indexOf("://");
        if (scheme > 0) {
            hostPort = hostPort.substring(scheme + 3);
        }
        hostPort = hostPort.trim();
        int colon = hostPort.lastIndexOf(':');
        if (colon <= 0) {
            return;
        }
        String host = hostPort.substring(0, colon).trim();
        int port;
        try {
            port = Integer.parseInt(hostPort.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
            return;
        }
        if (host.isEmpty() || port <= 0 || port > 65535) {
            return;
        }
        proxy = new Proxy(type, new InetSocketAddress(host, port));
        note = host + ":" + port;
        LOG.info("[兼容下载] 已识别{}代理 {}（{}），本次下载走代理", from, note, type);
    }

    private static String pick(String raw, String key) {
        for (String t : raw.split(";")) {
            int eq = t.indexOf('=');
            if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase(key)) {
                String val = t.substring(eq + 1).trim();
                if (!val.isEmpty()) {
                    return val;
                }
            }
        }
        return null;
    }

    /** 读注册表一个值（reg.exe 起一次子进程，输出很小） */
    private static String regQuery(String name) {
        Process p = null;
        try {
            p = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings", "/v", name)
                    .redirectErrorStream(true)
                    .start();
            if (!p.waitFor(6, TimeUnit.SECONDS)) {
                return null;
            }
            String out;
            try (InputStream in = p.getInputStream()) {
                out = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            }
            for (String line : out.split("\r?\n")) {
                String t = line.trim();
                if (t.startsWith(name) && t.contains("REG_")) {
                    String[] parts = t.split("\\s+");
                    return parts[parts.length - 1];
                }
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (p != null && p.isAlive()) {
                p.destroyForcibly();
            }
        }
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }
}
