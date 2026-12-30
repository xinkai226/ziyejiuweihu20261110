package com.ziyete.jiuwei.client.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 网易云扫码登录（不用手抄 Cookie）。
 *
 *   1) /api/login/qrcode/unikey?type=1         → unikey
 *   2) 二维码内容：https://music.163.com/login?codekey=<unikey>
 *   3) 轮询 /api/login/qrcode/client/login?key=<unikey>&type=1
 *        800 过期 · 801 待扫 · 802 已扫待确认 · 803 成功（返回 cookie）
 *        8821 网易云风控拦截：短时间反复扫码/反复取码会触发，只能改用 Cookie
 *
 * 相对上一版的改动：
 *  - 轮询不再每帧新开线程，改成一条常驻守护线程，3 秒一次，避免并发请求被判爬虫
 *  - 全程同一个 HttpClient + CookieStore，会话连续（风控更容易放行）
 *  - 每次请求带 timestamp，绕开 CDN 缓存（否则可能一直返回旧的 801）
 *  - 8821 单独提示，并锁住「重扫码」，防止越扫越封
 */
public final class NeteaseQr {

    public enum State { IDLE, LOADING, WAITING, SCANNED, CONFIRM, OK, EXPIRED, BLOCKED, ERROR }

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final long POLL_MS = 3000L;
    /** 同一个二维码在这段时间内不允许重复取码（重扫码有冷却，避免加重风控） */
    private static final long REGEN_CD_MS = 8000L;
    /** 触发风控后，冷却期内不给重扫 */
    private static final long BLOCK_CD_MS = 60000L;

    private static HttpClient client;
    private static CookieManager cookieJar;

    private static volatile State state = State.IDLE;
    private static volatile String unikey = "";
    private static volatile String message = "";
    private static volatile long generatedAt;
    private static volatile long lastPoll;
    private static volatile long blockedAt;

    static {
        Thread poller = new Thread(NeteaseQr::loop, "jiuwei-qr-poll");
        poller.setDaemon(true);
        poller.start();
    }

    private NeteaseQr() {}

    public static State state() { return state; }

    public static String message() { return message; }

    public static String loginUrl() {
        return unikey == null || unikey.isEmpty() ? "" : ("https://music.163.com/login?codekey=" + unikey);
    }

    /** 现在能不能点「重扫码」/「扫码」 */
    public static boolean canStart() {
        long now = System.currentTimeMillis();
        if (blockedAt > 0 && now - blockedAt < BLOCK_CD_MS) return false;
        if (!unikey.isEmpty() && now - generatedAt < REGEN_CD_MS
                && (state == State.WAITING || state == State.SCANNED || state == State.CONFIRM)) {
            return false;
        }
        return true;
    }

    /** 取一个二维码。force=false 时受冷却限制 */
    public static synchronized void start(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !canStart()) {
            if (blockedAt > 0 && now - blockedAt < BLOCK_CD_MS) {
                state = State.BLOCKED;
                message = "扫码被网易云风控拦了，请用「粘Cookie」登录，或等 1 分钟";
            }
            return;
        }
        if (blockedAt > 0 && now - blockedAt < BLOCK_CD_MS && !force) {
            state = State.BLOCKED;
            message = "扫码被网易云风控拦了，请用「粘Cookie」登录，或等 1 分钟";
            return;
        }
        state = State.LOADING;
        message = "正在获取二维码…";
        unikey = "";
        lastPoll = 0;
        new Thread(() -> {
            try {
                String body = get("https://music.163.com/api/login/qrcode/unikey?type=1&noCheckToken=true");
                JsonObject o = JsonParser.parseString(body).getAsJsonObject();
                String key = o.has("unikey") && !o.get("unikey").isJsonNull() ? o.get("unikey").getAsString() : "";
                if (key.isEmpty()) {
                    state = State.ERROR;
                    String m = o.has("message") ? o.get("message").getAsString() : body;
                    message = "获取二维码失败：" + m;
                    return;
                }
                unikey = key;
                generatedAt = System.currentTimeMillis();
                state = State.WAITING;
                message = "用网易云 App 扫码";
            } catch (Exception e) {
                state = State.ERROR;
                message = "获取二维码失败：" + e.getClass().getSimpleName();
            }
        }, "jiuwei-qr-start").start();
    }

    public static void start() { start(false); }

    /** 界面每帧调用，现在只负责把长时间没变化的二维码判过期 */
    public static void tick() {
        if (state != State.WAITING && state != State.SCANNED && state != State.CONFIRM) return;
        if (generatedAt <= 0) return;
        if (System.currentTimeMillis() - generatedAt > 150_000L) {
            state = State.EXPIRED;
            message = "二维码超时，点「重扫码」";
        }
    }

    private static void loop() {
        while (true) {
            try {
                Thread.sleep(700L);
            } catch (InterruptedException e) {
                return;
            }
            try {
                State s = state;
                if (s != State.WAITING && s != State.SCANNED && s != State.CONFIRM) continue;
                long now = System.currentTimeMillis();
                if (now - lastPoll < POLL_MS) continue;
                lastPoll = now;
                String key = unikey;
                if (key == null || key.isEmpty()) continue;
                poll(key);
            } catch (Exception ignored) {
                // 网络抖动不打断流程，下一次继续
            }
        }
    }

    private static void poll(String key) {
        String body;
        try {
            body = get("https://music.163.com/api/login/qrcode/client/login?key="
                    + URLEncoder.encode(key, StandardCharsets.UTF_8)
                    + "&type=1&timestamp=" + System.currentTimeMillis());
        } catch (Exception e) {
            message = "网络不通，稍后自动重试";
            return;
        }
        JsonObject o;
        try {
            o = JsonParser.parseString(body).getAsJsonObject();
        } catch (Exception e) {
            message = "返回内容异常，稍后重试";
            return;
        }
        int code = o.has("code") ? o.get("code").getAsInt() : -1;
        switch (code) {
            case 800 -> { state = State.EXPIRED; message = "二维码已过期，点「重扫码」"; }
            case 801 -> { state = State.WAITING; message = "等待扫码…"; }
            case 802 -> { state = State.CONFIRM; message = "已扫码，请在手机上点确认"; }
            case 803 -> {
                String ck = o.has("cookie") && !o.get("cookie").isJsonNull() ? o.get("cookie").getAsString() : "";
                if (ck.isEmpty()) {
                    state = State.ERROR;
                    message = "登录成功但没拿到 Cookie";
                } else {
                    MusicConfig.Netease n = MusicConfig.get().netease;
                    n.cookie = ck.replace("\r", "").replace("\n", "");
                    MusicConfig.get().save();
                    state = State.OK;
                    message = "登录成功，Cookie 已写入配置";
                    unikey = "";
                }
            }
            case 8821 -> {
                blockedAt = System.currentTimeMillis();
                state = State.BLOCKED;
                message = "网易云风控拦截（8821），扫码暂时不可用，请点「粘Cookie」";
                unikey = "";
            }
            default -> {
                state = State.ERROR;
                message = "轮询失败 code=" + code + (o.has("message") ? " " + o.get("message").getAsString() : "");
            }
        }
    }

    public static void reset() {
        state = State.IDLE;
        unikey = "";
        message = "";
    }

    private static synchronized String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", UA)
                .header("Referer", "https://music.163.com/")
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .GET().build();
        HttpResponse<String> resp = client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return resp.body();
    }

    private static synchronized HttpClient client() {
        if (client == null) {
            cookieJar = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .cookieHandler(cookieJar)
                    .build();
        }
        return client;
    }
}
