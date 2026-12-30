package com.ziyete.jiuwei.client.music;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Radio Browser：免费、免 key 的社区电台目录。
 * 必须带 User-Agent，否则会被服务端拒绝。
 *
 * 0.4.173 起：
 *  · 只保留实测可用的镜像（de1 / de2）。nl1、at1 已经不在 DNS 里，留着只会白等超时。
 *  · 连接 5s / 请求 9s 收敛，四台串行等几十秒的卡顿没了。
 *  · 目录拉不到时把原因写到 lastError，界面能显示「连不上 / 超时」，不再静默空列表。
 *  · 成功一次就把原始 JSON 缓存到 config/jiuwei/radio-cache.json；
 *    下次网络抽风时直接读缓存，电台列表照样能用（lastFromCache 标记）。
 */
public class RadioBrowser {

    /** 按顺序尝试；只放实测能通的镜像 */
    private static final String[] MIRRORS = {
            "de2.api.radio-browser.info",
            "de1.api.radio-browser.info"
    };

    private static final String UA = "JiuweiMod/1.0 (Minecraft 1.20.1 Forge)";

    /** 上一次拉取失败的原因（空字符串表示没失败过） */
    public static String lastError = "";
    /** 本次结果来自本地缓存 */
    public static boolean lastFromCache = false;

    private static HttpClient client;
    private static String chosenMirror;

    private static synchronized HttpClient client() {
        if (client == null) {
            client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }
        return client;
    }

    private static Path cachePath() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei").resolve("radio-cache.json");
    }

    /** 本地内置的「不依赖目录、直接能播」的固定台（2026-12-19 逐条实测：带宽 / 实时因子都够） */
    public static List<MusicTrack> builtin() {
        List<MusicTrack> out = new ArrayList<>();
        // 国内央广：官方 m3u8（AAC-LC 48k），走自家 CDN，分片下载百 KB/s，实测解帧 100%
        out.add(MusicTrack.radio("CNR-1 中国之声", "https://ngcdn001.cnr.cn/live/zgzs/index.m3u8", "直播", "HLS/AAC"));
        out.add(MusicTrack.radio("CNR-2 经济之声", "https://ngcdn001.cnr.cn/live/jjzs/index.m3u8", "直播", "HLS/AAC"));
        out.add(MusicTrack.radio("CNR-3 音乐之声", "https://ngcdn001.cnr.cn/live/yyzs/index.m3u8", "直播", "HLS/AAC"));
        out.add(MusicTrack.radio("CNR-10 文艺之声", "https://ngcdn001.cnr.cn/live/wyzs/index.m3u8", "直播", "HLS/AAC"));
        out.add(MusicTrack.radio("CNR 华夏之声", "https://ngcdn001.cnr.cn/live/hxzs/index.m3u8", "直播", "HLS/AAC"));
        // 说明：qtfm / qingting 的地方台（听梦想 FM、南方生活、广东城市之声…）实测在
        // HW 域上会 1.4~2.8 倍，但同一台再测就掉到 0.0~0.9 倍（CDN 限流抖动很大），
        // 放进固定列表只会出现"点了没声"，所以固定列表里不放，只在动态列表里按严格门槛筛。
        // 中文/华语音乐台（实测 3 倍以上实时，128k 码率也富余）
        out.add(MusicTrack.radio("德云社相声合集", "https://proxy.breezeradio.com.cn/proxy/audio?url=https%3A%2F%2Fstream.zeno.fm%2Fyqawwmweq8mtv", "128kbps", "MP3"));
        out.add(MusicTrack.radio("上海丽都 1940s 老歌", "https://radio.nitro-server.uk/listen/1940sshanghaioldtimesmusicradio/radio.mp3", "128kbps", "MP3"));
        // 音乐台（实测带宽最高的一批）
        out.add(MusicTrack.radio("HardBestFM 硬核", "https://fm.hardbest.cn/listen/hardcore/radio.mp3", "128kbps", "MP3"));
        out.add(MusicTrack.radio("HardBestFM 硬派", "https://fm.hardbest.cn/listen/hardstyle/radio.mp3", "128kbps", "MP3"));
        out.add(MusicTrack.radio("Yes 爵士电台", "https://ec3.yesstreaming.net:3455/stream", "128kbps", "MP3"));
        // 海外：jar 里自带 jlayer，实测 1.4 倍以上实时
        out.add(MusicTrack.radio("Radio Paradise 128k", "http://stream.radioparadise.com/mp3-128", "128kbps", "MP3"));
        out.add(MusicTrack.radio("Radio Paradise 192k", "http://stream.radioparadise.com/mp3-192", "192kbps", "MP3"));
        out.add(MusicTrack.radio("BBC World Service", "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service", "", "MP3"));
        return out;
    }

    /** 搜索电台；keyword 为空时按国家热门排行。 */
    public static List<MusicTrack> search(String keyword, int limit) {
        MusicConfig cfg = MusicConfig.get();
        int lim = limit > 0 ? limit : cfg.radio.limit;
        String country = cfg.radio.country == null || cfg.radio.country.isEmpty() ? "CN" : cfg.radio.country;

        boolean hot = (keyword == null || keyword.trim().isEmpty());
        String q;
        // 只取 MP3 编码：Java Sound 没有 AAC 解码器，AAC 台点了必然播不出
        if (hot) {
            q = "countrycode=" + URLEncoder.encode(country, StandardCharsets.UTF_8)
                    + "&codec=MP3&hidebroken=true&order=clickcount&reverse=true&limit=" + lim;
        } else {
            q = "name=" + URLEncoder.encode(keyword.trim(), StandardCharsets.UTF_8)
                    + "&codec=MP3&hidebroken=true&order=clickcount&reverse=true&limit=" + lim;
        }

        List<String> hosts = new ArrayList<>();
        if (cfg.radio.server != null && !cfg.radio.server.trim().isEmpty()) {
            hosts.add(cfg.radio.server.trim());
        }
        for (String m : MIRRORS) if (!hosts.contains(m)) hosts.add(m);

        // 先用上次成功的镜像，失败再依次试其它镜像
        if (chosenMirror != null) {
            List<String> ordered = new ArrayList<>();
            ordered.add(chosenMirror);
            for (String h : hosts) if (!h.equals(chosenMirror)) ordered.add(h);
            hosts = ordered;
        }

        lastError = "";
        lastFromCache = false;
        String lastFail = "";

        for (String host : hosts) {
            try {
                String body = get("https://" + host + "/json/stations/search?" + q);
                if (body == null) { lastFail = host + " 返回非 2xx"; continue; }
                List<MusicTrack> got = parse(body);
                if (got.isEmpty()) { lastFail = host + " 返回 0 台"; continue; }
                chosenMirror = host;
                if (hot) saveCache(country, body);
                return filterPlayable(got);
            } catch (Exception e) {
                lastFail = host + "：" + shortMsg(e);
            }
        }

        chosenMirror = null;
        lastError = lastFail.isEmpty() ? "电台目录没有可用镜像" : ("连不上电台目录（" + lastFail + "）");

        // 网络抽风时退回上次成功的列表
        if (hot) {
            List<MusicTrack> cached = loadCache(country);
            if (!cached.isEmpty()) {
                lastFromCache = true;
                return cached;
            }
        }
        return new ArrayList<>();
    }

    /** 上一次拉取被剔掉的"播不了的台"数量 */
    public static int lastFiltered = 0;

    /**
     * 逐个探测，只留下真能出声的台；播不了的（HTML 报错页 / HLS / AAC / 404）直接拉黑。
     * 8 路并发，25 个台大约 4~6 秒。
     */
    private static List<MusicTrack> filterPlayable(List<MusicTrack> in) {
        lastFiltered = 0;
        if (in.isEmpty()) return in;

        // 第一道：按地址直接判死的（不必连网，省时间）
        List<MusicTrack> cand = new ArrayList<>();
        for (MusicTrack t : in) {
            String lu = t.uri.toLowerCase();
            if (lu.endsWith(".aac") || lu.endsWith(".m4a")) {
                RadioBlacklist.markBad(t.uri);
                lastFiltered++;
            } else {
                cand.add(t);
            }
        }
        if (cand.isEmpty()) return cand;

        // 第二道：真连一次，只留能出声的（m3u8 走 HLS 快速验证，MP3 走"跑不跑得赢实时"）
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(Math.min(10, cand.size()));
        List<java.util.concurrent.Future<MusicTrack>> fs = new ArrayList<>();
        for (MusicTrack t : cand) {
            fs.add(pool.submit(() -> {
                String lu = t.uri.toLowerCase();
                // qtfm / qingting：先换成 HW 加速域再测，达标就用改写后的地址
                String hw = HlsAacStream.qtfmHw(t.uri);
                if (hw != null) {
                    // qtfm 抖动大，门槛提到 1.6 倍，留余量才不会播几下就断
                    if (StreamProbe.realtimeFactor(hw, 2600) >= 1.6) {
                        return new MusicTrack(t.title, t.artist, hw, t.kind, t.durationMs, t.live, t.quality);
                    }
                    return null;
                }
                boolean hls = lu.contains(".m3u8") || lu.contains("chunklist");
                if (hls) {
                    // m3u8 只有能解出音轨（CNR 那种 AAC-LC）才留下，HE-AAC 解不了
                    return HlsAacStream.quickCheck(t.uri, 8) ? t : null;
                }
                // mp3 直连：必须跑得赢实时。国内一堆 64k 台实际只有 0.4~0.8 倍，
                // 留着只会让用户点了"没声、一会儿又断"，直接不算数
                if (StreamProbe.realtimeFactor(t.uri, 2600) >= 1.2) return t;
                try (java.io.InputStream s = StreamProbe.openPlayable(t.uri, 5)) {
                    // 能打开但喂不动，一样不上榜
                } catch (Exception e) {
                    // 只有"格式本身不可播"才拉黑；超时/慢流下次还要再试
                    if (e instanceof StreamProbe.BadStream && ((StreamProbe.BadStream) e).permanent)
                        RadioBlacklist.markBad(t.uri);
                }
                return null;
            }));
        }
        List<MusicTrack> out = new ArrayList<>();
        for (int i = 0; i < cand.size(); i++) {
            MusicTrack keep;
            try {
                keep = fs.get(i).get(14, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                keep = null;
            }
            if (keep != null) out.add(keep);
            else lastFiltered++;
        }
        pool.shutdownNow();
        return out;
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        if (m.length() > 42) m = m.substring(0, 42);
        return m;
    }

    private static String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(9))
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> resp = client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 != 2) return null;
        return resp.body();
    }

    /** 存原始 JSON：解析逻辑改了也不用迁移缓存 */
    private static void saveCache(String country, String body) {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("at", System.currentTimeMillis());
            o.addProperty("country", country);
            o.addProperty("body", body);
            Path p = cachePath();
            Files.createDirectories(p.getParent());
            Files.writeString(p, new Gson().toJson(o), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private static List<MusicTrack> loadCache(String country) {
        try {
            Path p = cachePath();
            if (!Files.exists(p)) return new ArrayList<>();
            String txt = Files.readString(p, StandardCharsets.UTF_8);
            JsonObject o = JsonParser.parseString(txt).getAsJsonObject();
            String c = o.has("country") ? o.get("country").getAsString() : "";
            if (!c.equalsIgnoreCase(country)) return new ArrayList<>();
            String body = o.has("body") ? o.get("body").getAsString() : "";
            if (body.isEmpty()) return new ArrayList<>();
            return parse(body);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static List<MusicTrack> parse(String body) {
        List<MusicTrack> out = new ArrayList<>();
        JsonArray arr = JsonParser.parseString(body).getAsJsonArray();
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            String url = str(o, "url_resolved");
            if (url.isEmpty()) url = str(o, "url");
            if (url.isEmpty()) continue;
            if (RadioBlacklist.isBad(url)) continue;
            if (o.has("lastcheckok") && o.get("lastcheckok").isJsonPrimitive() && o.get("lastcheckok").getAsInt() == 0) continue;
            String name = str(o, "name");
            if (name.isEmpty()) continue;
            String bitrate = o.has("bitrate") && o.get("bitrate").isJsonPrimitive() ? o.get("bitrate").getAsString() : "";
            String codec = str(o, "codec");
            // 双保险：只留能被 Java Sound 解码的格式（MP3 / OGG），AAC 之类直接跳过
            String up = codec.toUpperCase();
            if (!up.isEmpty() && !up.contains("MP3") && !up.contains("OGG") && !up.contains("MPEG")) continue;
            out.add(MusicTrack.radio(name, url, bitrate.isEmpty() || bitrate.equals("0") ? "" : bitrate + "kbps", codec));
        }
        return out;
    }

    private static String str(JsonObject o, String key) {
        if (!o.has(key) || o.get(key).isJsonNull()) return "";
        try { return o.get(key).getAsString(); } catch (Exception e) { return ""; }
    }
}
