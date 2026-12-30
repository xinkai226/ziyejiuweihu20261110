package com.ziyete.jiuwei.client.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 网易云 Web 接口（匿名可用，不需要开放平台签名）。
 *
 * 限制：只能取到「免费/无版权保护」歌曲的直链；VIP 或版权受限的歌会 302 到 http://music.163.com/404。
 * 官方开放平台接口（签名 + accessToken）见 NeteaseOpenApi，默认关闭。
 */
public class NeteaseWeb {

    public static final String SCHEME = "netease:";

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static HttpClient client;

    private static synchronized HttpClient client() {
        if (client == null) {
            client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
        }
        return client;
    }

    /** 发 GET，https 握手失败时自动退回 http 再试一次 */
    private static HttpResponse<String> get(String url) throws Exception {
        return get(url, "");
    }

    private static HttpResponse<String> get(String url, String cookie) throws Exception {
        try {
            return getOnce(url, cookie);
        } catch (Exception e) {
            if (url.startsWith("https://")) {
                try {
                    return getOnce("http://" + url.substring(8), cookie);
                } catch (Exception ignored) {
                }
            }
            throw e;
        }
    }

    private static HttpResponse<String> getOnce(String url, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", UA)
                .header("Referer", "https://music.163.com/")
                .GET();
        if (cookie != null && !cookie.isEmpty()) b.header("Cookie", cookie);
        return client().send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static List<MusicTrack> search(String keyword, int limit) {
        List<MusicTrack> out = new ArrayList<>();
        if (keyword == null || keyword.trim().isEmpty()) return out;
        try {
            String url = "https://music.163.com/api/search/get/web?s="
                    + URLEncoder.encode(keyword.trim(), StandardCharsets.UTF_8)
                    + "&type=1&offset=0&total=true&limit=" + (limit > 0 ? limit : 20);
            HttpResponse<String> resp = get(url);
            if (resp.statusCode() / 100 != 2) return out;
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (!root.has("result") || root.get("result").isJsonNull()) return out;
            JsonObject result = root.getAsJsonObject("result");
            if (!result.has("songs")) return out;
            JsonArray songs = result.getAsJsonArray("songs");
            for (JsonElement el : songs) {
                if (!el.isJsonObject()) continue;
                JsonObject s = el.getAsJsonObject();
                long id = s.has("id") ? s.get("id").getAsLong() : -1L;
                if (id <= 0) continue;
                String name = s.has("name") ? s.get("name").getAsString() : "未知";
                String artist = "";
                if (s.has("artists") && s.get("artists").isJsonArray() && s.getAsJsonArray("artists").size() > 0) {
                    JsonObject a = s.getAsJsonArray("artists").get(0).getAsJsonObject();
                    artist = a.has("name") ? a.get("name").getAsString() : "";
                }
                long dur = s.has("duration") ? s.get("duration").getAsLong() : -1L;
                out.add(new MusicTrack(name, artist, SCHEME + id, MusicTrack.Kind.NETEASE, dur, false, ""));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 有效的 Cookie：太短的（比如误填一个 "1"）当没填，否则 enhance 接口只会拿到空 url */
    public static String validCookie() {
        try {
            String c = MusicConfig.get().netease.cookie;
            if (c == null) return "";
            c = c.trim();
            if (c.length() < 20) return "";
            return c;
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean loggedIn() {
        return !validCookie().isEmpty();
    }

    /**
     * 把 netease:<id> 解析成真实 mp3 地址；取不到返回 null。
     *
     * 两种拿法（配置里的 cookie 由玩家自己填，填了就能取 VIP / 版权歌）：
     *  1) /api/song/enhance/player/url + Cookie（可指定 br，VIP 可用）
     *  2) /song/media/outer/url（匿名，只能拿免费歌）
     */
    public static String resolveStream(long songId) {
        String cookie = validCookie();
        if (!cookie.isEmpty()) {
            String u = enhanceUrl(songId, cookie);
            if (u != null) return u;
        }
        try {
            String url = "https://music.163.com/song/media/outer/url?id=" + songId + ".mp3";
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", UA)
                    .header("Referer", "https://music.163.com/")
                    .GET();
            if (!cookie.isEmpty()) b.header("Cookie", cookie);
            HttpResponse<Void> resp = client().send(b.build(), HttpResponse.BodyHandlers.discarding());
            String loc = resp.headers().firstValue("location").orElse("");
            if (resp.statusCode() == 302 && !loc.isEmpty() && !loc.contains("/404")) {
                return loc;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 带 Cookie 调 enhance 接口，能拿到 VIP / 320k 直链 */
    private static String enhanceUrl(long songId, String cookie) {
        try {
            String url = "https://music.163.com/api/song/enhance/player/url?id=" + songId
                    + "&ids=%5B" + songId + "%5D&br=320000";
            HttpResponse<String> resp = get(url, cookie);
            if (resp.statusCode() / 100 != 2) return null;
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonArray()) return null;
            JsonArray arr = root.getAsJsonArray("data");
            if (arr.size() == 0 || !arr.get(0).isJsonObject()) return null;
            JsonObject item = arr.get(0).getAsJsonObject();
            if (item.has("url") && !item.get("url").isJsonNull()) {
                String u = item.get("url").getAsString();
                if (u != null && !u.isEmpty()) return u;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static long idOf(String uri) {
        if (uri == null || !uri.startsWith(SCHEME)) return -1L;
        try {
            return Long.parseLong(uri.substring(SCHEME.length()));
        } catch (Exception e) {
            return -1L;
        }
    }
}
