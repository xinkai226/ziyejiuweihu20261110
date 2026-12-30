package com.ziyete.jiuwei.link;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziyete.jiuwei.compat.SscFormState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.6.78 服务端读 SSC 数据 + 下发。
 *
 * <p>为什么改成服务端读：0.6.77 把读取放在客户端 {@code Minecraft#getResourceManager()} 上，
 * 实机结果是"形态名对（走 {@code assets/.../lang/zh_cn.json}）、技能 0 条（走 {@code data/} 全部落空）"。
 * {@code data/} 是数据包的领域，客户端资源栈对它的取法不稳；而服务端的
 * {@code MinecraftServer#getResourceManager()} 就是原版 {@code RecipeManager} 读 {@code data/} 用的那一套，
 * 路径语义固定。所以这里在服务端按"形态 → origin 的 powers 数组 + powers/perks 目录"算出技能清单，
 * 挂到 {@link com.ziyete.jiuwei.network.TacticalSyncPacket} 一起下发，客户端只负责翻译和画。
 *
 * <p>两条纪律：
 * <ul>
 *   <li>不把结果写进任何存档/磁盘，只在内存里按"形态 + SSC 版本"缓存 —— 换端、重装、删档都不会留脏状态；</li>
 *   <li>名称只下发"语言键 + 兜底名"，真正翻译在客户端做 —— 服务端语言多半是英文，
 *       服务端直接译会把中文客户端的名字变成英文。</li>
 * </ul>
 *
 * <p>返回结构 {@code String[]{nameKey, fallbackName, sub, tag, skillId, bindKey}}。
 */
public final class SscSkillIndex {

    public static final String DATA_NS = "shape-shifter-curse";

    private static final Map<String, List<String[]>> CACHE = new HashMap<>();
    private static String cacheVersion;

    private SscSkillIndex() {}

    /** 当前形态的可装技能；读不到就返回空表（界面会显示"本形态没有主动能力"） */
    public static List<String[]> forForm(MinecraftServer server, String formId) {
        if (server == null || formId == null || formId.isEmpty()) {
            return new ArrayList<>();
        }
        String version = sscVersion();
        if (!version.equals(cacheVersion)) {
            CACHE.clear();
            cacheVersion = version;
        }
        List<String[]> rows = CACHE.get(formId);
        if (rows == null) {
            try {
                rows = build(server.getResourceManager(), formId);
            } catch (Throwable t) {
                // 一条坏数据不该让整张技能表归零：兜成空表并留堆栈
                System.out.println("[SSCIDX] build failed for " + formId + ": " + t);
                t.printStackTrace();
                rows = new ArrayList<>();
            }
            CACHE.put(formId, rows);
        }
        return rows;
    }

    /** SSC 是否装了（服务端视角） */
    public static boolean installed() {
        return SscFormState.installed();
    }

    private static String sscVersion() {
        try {
            var container = net.minecraftforge.fml.ModList.get()
                    .getModContainerById(SscFormState.MODID);
            if (container.isPresent()) {
                return container.get().getModInfo().getVersion().toString();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    // ------------------------------------------------------------------ 构建

    private static List<String[]> build(ResourceManager rm, String form) {
        List<String[]> out = new ArrayList<>();
        String shortName = formShort(form);
        if (shortName.isEmpty() || rm == null) {
            return out;
        }

        // 1) 各阶 origin 里的 powers 数组（0 阶常常只有 sound_key，真主动技挂在 1~3 阶）
        List<String> powerIds = new ArrayList<>();
        collectPowers(read(rm, DATA_NS, "origins/form_" + shortName + ".json"), powerIds);
        for (int stage = 0; stage <= 3; stage++) {
            collectPowers(read(rm, DATA_NS, "origins/form_" + shortName + "_" + stage + ".json"), powerIds);
        }

        // 2) powers/perks 下文件名以形态名开头的那批（技能树解锁的主动技）
        try {
            Map<ResourceLocation, ?> perks = rm.listResources("powers/perks",
                    loc -> loc.getPath().endsWith(".json"));
            for (ResourceLocation loc : perks.keySet()) {
                if (!DATA_NS.equals(loc.getNamespace())) {
                    continue;
                }
                String p = loc.getPath();
                String file = p.substring(p.lastIndexOf('/') + 1);
                if (!file.startsWith(shortName + "_") && !file.equals(shortName)) {
                    continue;
                }
                String id = DATA_NS + ":perks/" + file.substring(0, file.length() - 5);
                if (!powerIds.contains(id)) {
                    powerIds.add(id);
                }
            }
        } catch (Throwable ignored) {
        }

        // 3) 逐个读 power 定义，只留能真按 Q/E 顶上去的
        for (String full : powerIds) {
            String ns = full.contains(":") ? full.substring(0, full.indexOf(':')) : DATA_NS;
            String path = full.contains(":") ? full.substring(full.indexOf(':') + 1) : full;
            JsonObject power = read(rm, ns, "powers/" + path + ".json");
            if (power == null) {
                continue;
            }
            String type = jstr(power, "type");
            String bindKey = "";
            if (power.has("key") && power.get("key").isJsonObject()) {
                bindKey = jstr(power.getAsJsonObject("key"), "key");
            }
            boolean abilityKey = bindKey.startsWith("key." + DATA_NS + ".active_skill_");
            if (!"apoli:active_self".equals(type) && !abilityKey) {
                continue;
            }

            int cooldown = jint(power, "cooldown");
            boolean hidden = jbool(power, "hidden");

            String nameKey = jstr(power, "name");
            String fallback = fallbackName(path);

            String sub = cooldown > 0 ? String.format("冷却 %.1fs", cooldown / 20.0D) : "无冷却";
            if (power.has("condition")) {
                sub += " · 需条件";
            }
            String tag;
            if (abilityKey) {
                tag = "能力 " + bindKey.substring(bindKey.lastIndexOf('_') + 1);
            } else if (bindKey.isEmpty()) {
                tag = "无绑定键";
            } else {
                tag = "原版键";
            }
            if (hidden) {
                tag = tag + " · perk";
            }
            out.add(new String[]{nameKey, fallback, sub, tag, full, bindKey});
        }

        out.sort(Comparator.comparingInt((String[] a) -> {
            String k = a[5];
            if (k != null && k.startsWith("key." + DATA_NS + ".active_skill_")) {
                try {
                    return Integer.parseInt(k.substring(k.lastIndexOf('_') + 1));
                } catch (NumberFormatException ignored) {
                    return 50;
                }
            }
            return 90;
        }));
        return out;
    }

    /** 取字符串字段；字段是对象（{text:...}/{translate:...}）时也能取到，绝不抛异常 */
    private static String jstr(JsonObject o, String key) {
        if (o == null || !o.has(key)) {
            return "";
        }
        try {
            JsonElement e = o.get(key);
            if (e == null || e.isJsonNull()) {
                return "";
            }
            if (e.isJsonPrimitive()) {
                return e.getAsString();
            }
            if (e.isJsonObject()) {
                JsonObject ob = e.getAsJsonObject();
                for (String k : new String[]{"text", "translate", "value"}) {
                    if (ob.has(k)) {
                        JsonElement v = ob.get(k);
                        if (v != null && v.isJsonPrimitive()) {
                            return v.getAsString();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 取整数字段；cooldown 写成 {value:n} 的对象形式也能读，绝不抛异常 */
    private static int jint(JsonObject o, String key) {
        if (o == null || !o.has(key)) {
            return 0;
        }
        try {
            JsonElement e = o.get(key);
            if (e == null || e.isJsonNull()) {
                return 0;
            }
            if (e.isJsonPrimitive()) {
                return e.getAsInt();
            }
            if (e.isJsonObject()) {
                JsonObject ob = e.getAsJsonObject();
                if (ob.has("value") && ob.get("value").isJsonPrimitive()) {
                    return ob.get("value").getAsInt();
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static boolean jbool(JsonObject o, String key) {
        if (o == null || !o.has(key)) {
            return false;
        }
        try {
            JsonElement e = o.get(key);
            return e != null && e.isJsonPrimitive() && e.getAsBoolean();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void collectPowers(JsonObject origin, List<String> into) {        if (origin == null) {
            return;
        }
        JsonElement pe = origin.get("powers");
        if (pe == null || !pe.isJsonArray()) {
            return;
        }
        for (JsonElement el : pe.getAsJsonArray()) {
            if (!el.isJsonPrimitive()) {
                continue;
            }
            String id = el.getAsString();
            if (!into.contains(id)) {
                into.add(id);
            }
        }
    }

    /** 没有语言键的那几条（sound_key / web_projectile 之类）给个读得懂的名字 */
    private static String fallbackName(String path) {
        String low = path.toLowerCase();
        String file = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (low.contains("sound_key")) {
            return "发出叫声";
        }
        if (low.contains("web_projectile")) {
            return "蛛丝弹射";
        }
        if (low.contains("web_bridge")) {
            return "蛛丝架桥";
        }
        if (low.contains("jump_out_water")) {
            return "破水跃出";
        }
        if (low.contains("jump_far")) {
            return "远跳";
        }
        if (low.contains("water_spurt")) {
            return "水柱喷射";
        }
        if (low.contains("water_explode")) {
            return "水爆";
        }
        if (low.contains("fire_ring")) {
            return "火焰环";
        }
        return file;
    }

    /** form_snow_fox_0 → snow_fox */
    private static String formShort(String form) {
        String p = form.contains(":") ? form.substring(form.indexOf(':') + 1) : form;
        if (p.startsWith("form_")) {
            p = p.substring(5);
        }
        int i = p.lastIndexOf('_');
        if (i > 0 && p.substring(i + 1).matches("\\d+")) {
            p = p.substring(0, i);
        }
        return p;
    }

    private static JsonObject read(ResourceManager rm, String ns, String path) {
        try {
            var opt = rm.getResource(new ResourceLocation(ns, path));
            if (opt.isEmpty()) {
                return null;
            }
            try (InputStream in = opt.get().open()) {
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                JsonElement root = JsonParser.parseString(text);
                return root.isJsonObject() ? root.getAsJsonObject() : null;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }
}
