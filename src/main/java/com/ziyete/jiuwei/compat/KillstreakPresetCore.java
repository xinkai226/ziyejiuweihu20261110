package com.ziyete.jiuwei.compat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 连杀配置预设的纯逻辑实现（不依赖任何 Minecraft / Forge 类）。
 *
 * <p>拆出来是为了能被普通 Java 直接跑起来验证：给两个 toml 的路径、基线路径和倍数，
 * 它做三件事——首次记录原值、按"基线×倍数"写目标值、值已等于目标就一个字不改。
 * 不依赖 MC，出问题也不会被游戏逻辑牵连。
 */
public final class KillstreakPresetCore {

    private static final Map<String, String> CLIENT_FIXED = new LinkedHashMap<>();
    private static final Map<String, String> SERVER_ROOT_FIXED = new LinkedHashMap<>();
    private static final Map<String, String> SERVER_AIRSPACE_FIXED = new LinkedHashMap<>();
    private static final Map<String, String> SERVER_REWARDS_FIXED = new LinkedHashMap<>();

    static {
        // 顶层键：只统计敌对生物会让模组怪（没实现 Enemy / 分类不对的）杀了不计数，
        // 这正是"连杀不涨"的主因，所以固定改成 false（非友军生物也计数）。
        SERVER_ROOT_FIXED.put("hostileKillsOnly", "false");
        CLIENT_FIXED.put("effectSpriteLimit", "32");
        CLIENT_FIXED.put("gunshipViewDistance", "16");
        CLIENT_FIXED.put("rewardRailStyle", "1");
        CLIENT_FIXED.put("rewardRailAutoHide", "false");
        SERVER_AIRSPACE_FIXED.put("gunshipViewDistance", "16");
        // 核弹（MGB）默认是关的，关着就"既不能获取也不能使用"，按什么键都没反应。
        SERVER_REWARDS_FIXED.put("mgbEnabled", "true");
    }

    private KillstreakPresetCore() {}

    /** @return 一行摘要，便于日志/自检 */
    public static String apply(Path client, Path server, Path baselinePath, float dmgFactor) {
        int edits = 0;
        try {
            if (!Files.exists(client) && !Files.exists(server)) {
                return "没有找到连杀模组配置，跳过";
            }
            Map<String, String> baseline = loadBaseline(baselinePath);
            boolean baseChanged = false;

            if (Files.exists(client)) {
                List<String> lines = Files.readAllLines(client, StandardCharsets.UTF_8);
                boolean changed = false;
                for (Map.Entry<String, String> e : CLIENT_FIXED.entrySet()) {
                    String key = e.getKey();
                    if (!baseline.containsKey("client." + key)) {
                        String cur = currentValue(lines, null, key);
                        if (cur != null) {
                            baseline.put("client." + key, cur);
                            baseChanged = true;
                        }
                    }
                    if (setValue(lines, null, key, e.getValue())) {
                        changed = true;
                        edits++;
                    }
                }
                if (changed) {
                    backup(client);
                    Files.write(client, lines, StandardCharsets.UTF_8);
                }
            }

            if (Files.exists(server)) {
                List<String> lines = Files.readAllLines(server, StandardCharsets.UTF_8);
                boolean changed = false;
                for (Map.Entry<String, String> e : SERVER_ROOT_FIXED.entrySet()) {
                    String key = e.getKey();
                    if (!baseline.containsKey("root." + key)) {
                        String cur = currentValue(lines, null, key);
                        if (cur != null) {
                            baseline.put("root." + key, cur);
                            baseChanged = true;
                        }
                    }
                    if (setValue(lines, null, key, e.getValue())) {
                        changed = true;
                        edits++;
                    }
                }
                for (Map.Entry<String, String> e : SERVER_AIRSPACE_FIXED.entrySet()) {
                    String key = e.getKey();
                    if (!baseline.containsKey("airspace." + key)) {
                        String cur = currentValue(lines, "airspace", key);
                        if (cur != null) {
                            baseline.put("airspace." + key, cur);
                            baseChanged = true;
                        }
                    }
                    if (setValue(lines, "airspace", key, e.getValue())) {
                        changed = true;
                        edits++;
                    }
                }
                for (Map.Entry<String, String> e : SERVER_REWARDS_FIXED.entrySet()) {
                    String key = e.getKey();
                    if (!baseline.containsKey("rewards." + key)) {
                        String cur = currentValue(lines, "rewards", key);
                        if (cur != null) {
                            baseline.put("rewards." + key, cur);
                            baseChanged = true;
                        }
                    }
                    if (setValue(lines, "rewards", key, e.getValue())) {
                        changed = true;
                        edits++;
                    }
                }
                if (applyDamageScale(lines, baseline, dmgFactor)) {
                    changed = true;
                    edits++;
                    baseChanged = true;
                }
                if (changed) {
                    backup(server);
                    Files.write(server, lines, StandardCharsets.UTF_8);
                }
            }

            if (baseChanged) {
                saveBaseline(baselinePath, baseline);
            }
            return edits == 0 ? "配置已是目标值，未改动" : ("已写入 " + edits + " 项");
        } catch (Throwable t) {
            return "跳过（" + t.getClass().getSimpleName() + "）";
        }
    }

    private static boolean applyDamageScale(List<String> lines, Map<String, String> baseline, float dmg) {
        boolean changed = false;
        String section = "";
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String t = raw.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                section = t.substring(1, t.length() - 1).trim();
                continue;
            }
            if (!"damage".equals(section) || t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = t.substring(0, eq).trim();
            String val = t.substring(eq + 1).trim();
            String orig = baseline.get("damage." + key);
            if (orig == null) {
                try {
                    Float.parseFloat(val);
                } catch (NumberFormatException notNumber) {
                    continue;
                }
                orig = val;
                baseline.put("damage." + key, orig);
            }
            float base;
            try {
                base = Float.parseFloat(orig);
            } catch (NumberFormatException nan) {
                continue;
            }
            float target = base * dmg;
            if (target < 0.0F) {
                target = 0.0F;
            }
            String formatted = String.format(java.util.Locale.ROOT, "%.1f", target);
            if (!val.equals(formatted)) {
                int keyStart = raw.indexOf(key);
                lines.set(i, raw.substring(0, keyStart) + key + " = " + formatted);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean setValue(List<String> lines, String section, String key, String target) {
        String cur = "";
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String t = raw.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                cur = t.substring(1, t.length() - 1).trim();
                continue;
            }
            if (section != null && !section.equals(cur)) {
                continue;
            }
            if (t.startsWith("#")) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq < 0) {
                continue;
            }
            if (!t.substring(0, eq).trim().equals(key)) {
                continue;
            }
            String val = t.substring(eq + 1).trim();
            if (val.equals(target)) {
                return false;
            }
            int keyStart = raw.indexOf(key);
            lines.set(i, raw.substring(0, keyStart) + key + " = " + target);
            return true;
        }
        return false;
    }

    private static String currentValue(List<String> lines, String section, String key) {
        String cur = "";
        for (String raw : lines) {
            String t = raw.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                cur = t.substring(1, t.length() - 1).trim();
                continue;
            }
            if (section != null && !section.equals(cur)) {
                continue;
            }
            if (t.startsWith("#")) {
                continue;
            }
            int eq = t.indexOf('=');
            if (eq < 0) {
                continue;
            }
            if (t.substring(0, eq).trim().equals(key)) {
                return t.substring(eq + 1).trim();
            }
        }
        return null;
    }

    private static Map<String, String> loadBaseline(Path p) {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            if (!Files.exists(p)) {
                return m;
            }
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                int eq = s.indexOf('=');
                if (eq > 0) {
                    m.put(s.substring(0, eq).trim(), s.substring(eq + 1).trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return m;
    }

    private static void saveBaseline(Path p, Map<String, String> m) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("# 九尾狐：连杀配置基线（第一次见到的原值）。\n");
            sb.append("# 删掉这个文件，下次启动会按当前文件值重新记一遍基线。\n");
            for (Map.Entry<String, String> e : m.entrySet()) {
                sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            }
            Files.write(p, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    private static void backup(Path f) {
        try {
            Path bak = f.resolveSibling(f.getFileName() + ".jiuwei.bak");
            if (!Files.exists(bak)) {
                Files.copy(f, bak);
            }
        } catch (Throwable ignored) {
        }
    }
}
