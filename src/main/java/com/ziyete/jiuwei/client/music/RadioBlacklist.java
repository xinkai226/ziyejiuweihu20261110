package com.ziyete.jiuwei.client.music;

import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 坏台黑名单：config/jiuwei/radio-bad.txt（一行一个 url）。
 *
 * 探测判定播不了（HTML 报错页 / HLS / AAC / 404）时写进来，
 * 下次拉列表直接把这些台过滤掉 —— 就是"把无效的删掉"。
 * 玩家想恢复：删掉这个文件，或者 /jiuwei music radio clearbad。
 */
public class RadioBlacklist {

    private static final Set<String> BAD = new LinkedHashSet<>();
    private static boolean loaded = false;

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve("jiuwei").resolve("radio-bad.txt");
    }

    private static synchronized void ensure() {
        if (loaded) return;
        loaded = true;
        try {
            Path p = path();
            if (Files.exists(p)) {
                for (String l : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    String t = l.trim();
                    if (!t.isEmpty() && !t.startsWith("#")) BAD.add(t);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized boolean isBad(String url) {
        ensure();
        if (url == null) return false;
        // 旧版本把 m3u8 台当"永久坏台"记进去了；现在 HLS 已经能播，历史误伤一律忽略
        String lu = url.toLowerCase();
        if (lu.contains(".m3u8") || lu.contains("chunklist")) return false;
        return BAD.contains(url);
    }

    public static synchronized int size() {
        ensure();
        return BAD.size();
    }

    public static synchronized void markBad(String url) {
        ensure();
        if (url == null || url.isEmpty()) return;
        if (BAD.size() >= 2000) return;
        if (!BAD.add(url)) return;
        try {
            Path p = path();
            Files.createDirectories(p.getParent());
            Files.writeString(p, url + System.lineSeparator(), StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception ignored) {
        }
    }

    public static synchronized int clear() {
        ensure();
        int n = BAD.size();
        BAD.clear();
        try { Files.deleteIfExists(path()); } catch (Exception ignored) { }
        return n;
    }
}
