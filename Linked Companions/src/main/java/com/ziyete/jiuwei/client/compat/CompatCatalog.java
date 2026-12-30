package com.ziyete.jiuwei.client.compat;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 内置清单（{@code assets/jiuwei/compat/catalog.json}）的读取 + 已装版本探测。
 * <p>
 * 不联网：清单跟 jar 一起发出去，玩家点"开始安装"才去官方源下文件。
 */
public final class CompatCatalog {

    private static final Gson GSON = new Gson();
    private static final Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static List<CompatEntry> entries;

    private CompatCatalog() {}

    /** 清单条目（首次调用时读一次并缓存） */
    public static synchronized List<CompatEntry> entries() {
        if (entries == null) {
            entries = load();
        }
        return entries;
    }

    /** 重新探测一遍已装版本与状态（每次打开界面都调一次，玩家可能中途装了东西） */
    public static void refresh() {
        for (CompatEntry e : entries()) {
            e.installedVersion = installedVersion(e.modId);
            e.status = statusOf(e);
            if (e.status == CompatEntry.Status.UP_TO_DATE) {
                e.checked = false;
            }
        }
    }

    private static List<CompatEntry> load() {
        List<CompatEntry> out = new ArrayList<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            Optional<Resource> res = mc.getResourceManager()
                    .getResource(new ResourceLocation(JiuweiMod.MODID, "compat/catalog.json"));
            if (res.isEmpty()) {
                LOG.warn("[兼容清单] jar 里找不到 compat/catalog.json");
                return out;
            }
            try (InputStreamReader reader = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
                JsonObject root = GSON.fromJson(reader, JsonObject.class);
                if (root != null && root.has("entries")) {
                    for (var el : root.getAsJsonArray("entries")) {
                        CompatEntry e = GSON.fromJson(el, CompatEntry.class);
                        if (e != null && e.id != null) {
                            out.add(e);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LOG.warn("[兼容清单] 解析失败: {}", t.toString());
        }
        // 顺序固定：必要 → 主要 → 推荐，分区内部保持清单顺序
        out.sort((a, b) -> Integer.compare(a.section().ordinal(), b.section().ordinal()));
        return Collections.unmodifiableList(out);
    }

    /** 某个 modId 当前装着的版本；null = 没装 */
    public static String installedVersion(String modId) {
        if (modId == null || modId.isBlank()) {
            return null;
        }
        try {
            var info = ModList.get().getModFileById(modId);
            return info == null ? null : info.versionString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static CompatEntry.Status statusOf(CompatEntry e) {
        String installed = e.installedVersion;
        if (installed == null || installed.isBlank()) {
            return e.downloadable() ? CompatEntry.Status.NOT_INSTALLED : CompatEntry.Status.LATEST_UNKNOWN;
        }
        if (e.latestVersion == null || e.latestVersion.isBlank()) {
            return CompatEntry.Status.LATEST_UNKNOWN;
        }
        // 重写换项目的项（版本号不连续）：只问"一样不一样"，不按数字比大小
        if (e.replaced) {
            return e.latestVersion.equals(installed)
                    ? CompatEntry.Status.UP_TO_DATE
                    : CompatEntry.Status.OUTDATED;
        }
        return compareVersion(installed, e.latestVersion) >= 0
                ? CompatEntry.Status.UP_TO_DATE
                : CompatEntry.Status.OUTDATED;
    }

    /**
     * 粗糙但够用的版本比较：只比数字段，缺的段补 0。
     * 例：{@code 1.2.0-hotfix} &lt; {@code 1.2.0-hotfix2}，{@code 6.0.8} &lt; {@code 6.0.9}，
     * {@code 2.6.2-forge+mc1.20.1} &lt; {@code 2.6.5-forge+mc1.20.1}。
     */
    public static int compareVersion(String a, String b) {
        int[] x = numbers(a);
        int[] y = numbers(b);
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? x[i] : 0;
            int yi = i < y.length ? y[i] : 0;
            if (xi != yi) {
                return Integer.compare(xi, yi);
            }
        }
        return 0;
    }

    private static int[] numbers(String s) {
        if (s == null) {
            return new int[0];
        }
        List<Integer> tmp = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) {
                cur.append(c);
            } else if (cur.length() > 0) {
                tmp.add(parse(cur.toString()));
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) {
            tmp.add(parse(cur.toString()));
        }
        int[] arr = new int[tmp.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = tmp.get(i);
        }
        return arr;
    }

    private static int parse(String digits) {
        try {
            // 版本段可能很长（fileId 之类），截断防溢出
            return digits.length() > 9 ? Integer.parseInt(digits.substring(0, 9)) : Integer.parseInt(digits);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
