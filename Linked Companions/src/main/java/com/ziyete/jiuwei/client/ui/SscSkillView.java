package com.ziyete.jiuwei.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * SSC（幻形者诅咒）技能区数据源 —— 0.6.77 改成**读它的真数据**，不再写"未识别（待接入）"。
 *
 * <p>解包 {@code shape_shifter_curse-1.10.4.0.jar} 得到的事实（2254 个条目）：
 * <ul>
 *   <li>形态定义在 {@code data/shape-shifter-curse/origins/form_xxx_N.json}，15 个形态 × 4 阶</li>
 *   <li>形态文件里的 {@code powers} 数组就是该形态挂的能力</li>
 *   <li>**主动技能 = {@code "type": "apoli:active_self"}**（596 个 power 里有 21 个）</li>
 *   <li>每个主动技能带 {@code cooldown}（tick）、{@code key.key}（键位名，如
 *       {@code key.shape-shifter-curse.active_skill_1}）、{@code condition}（可用条件）、
 *       {@code name / description}（语言键）</li>
 *   <li>语言里 {@code power.shape-shifter-curse.*.name} 有 97 条中文名（例：冷卷风1）</li>
 *   <li>六个键叫「主动能力 (1)…(6)」，官方界面在 form_attuner 里以"技能树 / 主动 Power"呈现</li>
 * </ul>
 *
 * <p>所以这里直接按"形态 → powers → active_self"读，名字走语言键，冷却/条件也是真的；
 * 装到 Q/E 时把 {@code active_skill_N} 这一条键名一起存下去，按键时按它精确代发。
 *
 * <p>返回结构沿用界面用的 {@code String[]{名称, 副行(冷却/条件), 状态标签, skillId, bindKey}}。
 */
public final class SscSkillView {

    private static final String[] IDS = {
            "shape-shifter-curse", "shapeshifter_curse", "shape_shifter_curse",
            "shape-shifter-curse-fabric"
    };

    private static final String DATA_NS = "shape-shifter-curse";

    /** 形态 → 中文名（读不到语言键时用这张表兜底） */
    private static final String[][] FORM_NAMES = {
            {"snow_fox", "雪狐"},
            {"familiar_fox", "家狐"},
            {"ocelot", "豹猫"},
            {"axolotl", "美西螈"},
            {"spider", "蜘蛛"},
            {"sika_deer", "梅花鹿"},
            {"bat", "蝙蝠"},
            {"anubis_wolf", "胡狼"},
            {"allay", "悦灵"},
            {"feral_cat", "野猫"},
            {"marbled_polecat", "花貂"},
    };

    private SscSkillView() {}

    private static Boolean installed;

    /** 缓存：形态变化或超过 2 秒重建一次，避免每帧读资源 */
    private static String cachedForm = "";
    private static long cachedAt;
    private static List<String[]> cached = new ArrayList<>();

    public static boolean installed() {
        // 0.6.78：服务端下发的清单优先（服务端读 data/ 稳，客户端只翻译和画）
        if (com.ziyete.jiuwei.client.TacticalClientState.sscReady()) {
            return com.ziyete.jiuwei.client.TacticalClientState.sscInstalled() || localInstalled();
        }
        return localInstalled();
    }

    private static boolean localInstalled() {
        if (installed != null) {
            return installed;
        }
        boolean found = false;
        try {
            for (String id : IDS) {
                if (net.minecraftforge.fml.ModList.get().isLoaded(id)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                for (Object mod : net.minecraftforge.fml.ModList.get().getMods()) {
                    String name = String.valueOf(mod.getClass().getMethod("getModId").invoke(mod))
                            .toLowerCase();
                    if (name.contains("shape") && name.contains("shift")) {
                        found = true;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
            found = false;
        }
        installed = found;
        return found;
    }

    /** 当前形态 id（没有玩家 / 没装 返回空串） */
    private static String formId() {
        if (!installed()) {
            return "";
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return "";
        }
        String id = com.ziyete.jiuwei.compat.SscFormState.formId(mc.player);
        return id == null ? "" : id;
    }

    /** 形态短名：form_snow_fox_0 → snow_fox */
    private static String formShort(String form) {
        if (form == null || form.isEmpty()) {
            return "";
        }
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

    private static String formNameCn(String form) {
        String shortName = formShort(form);
        if (shortName.isEmpty()) {
            return "";
        }
        // 先问语言文件
        String key = "origin." + DATA_NS + ".form_" + shortName + "_0.name";
        try {
            String t = Component.translatable(key).getString();
            if (t != null && !t.equals(key) && !t.isEmpty()) {
                return t.replaceAll("§.", "").trim();
            }
        } catch (Throwable ignored) {
        }
        for (String[] row : FORM_NAMES) {
            if (shortName.startsWith(row[0])) {
                return row[1];
            }
        }
        return shortName;
    }

    /** 顶部形态行：人形 / 真实形态名 + 主动能力数量 */
    public static String formLine() {
        if (!installed()) {
            return "未安装幻形者诅咒";
        }
        String form = formId();
        if (form.isEmpty()) {
            return "当前形态 · 读取中（或尚未同步）";
        }
        if (form.endsWith("original_before_enable")) {
            return "当前形态 · 人形（诅咒未启用）";
        }
        if (form.endsWith("original_shifter")) {
            return "当前形态 · 人形（已链接诅咒）";
        }
        List<String[]> rows = list();
        return "当前形态 · " + formNameCn(form) + " · 主动能力 " + rows.size() + " 个";
    }

    public static String emptyHint() {
        if (!installed()) {
            return "装上幻形者诅咒后，这里会列出当前形态的主动技能";
        }
        String form = formId();
        if (form.isEmpty()) {
            return "还没读到形态数据（进世界后再打开这个界面）";
        }
        if (form.endsWith("original_before_enable") || form.endsWith("original_shifter")) {
            return "人形状态没有主动能力，变身后这里会列出该形态的技能";
        }
        return "本形态没有主动能力（该形态的技能全是被动）";
    }

    /** 技能行：{名称, 冷却与条件, 状态标签, skillId, bindKey} */
    public static List<String[]> list() {
        // 0.6.78：服务端已经把当前形态的清单算好发过来了，直接用它（这是"技能 0 条"的修法）
        if (com.ziyete.jiuwei.client.TacticalClientState.sscReady()) {
            return com.ziyete.jiuwei.client.TacticalClientState.sscSkills();
        }
        if (!installed()) {
            return new ArrayList<>();
        }
        String form = formId();
        long now = System.currentTimeMillis();
        if (form.equals(cachedForm) && now - cachedAt < 2000L) {
            return cached;
        }
        cachedForm = form;
        cachedAt = now;
        cached = build(form);
        return cached;
    }

    private static List<String[]> build(String form) {
        List<String[]> out = new ArrayList<>();
        String shortName = formShort(form);
        if (shortName.isEmpty()) {
            return out;
        }
        // 0.6.77 校对后的事实：0 阶 origin 里通常只有 sound_key，真正的主动技能挂在 1~3 阶，
        // 玩家靠技能树解锁的那些又在 powers/perks/* 里。所以三处都收，再按"带主动键"筛。
        List<String> powerIds = new ArrayList<>();
        JsonObject single = read(DATA_NS, "origins/form_" + shortName + ".json");
        collectPowers(single, powerIds);
        for (int stage = 0; stage <= 3; stage++) {
            collectPowers(read(DATA_NS, "origins/form_" + shortName + "_" + stage + ".json"), powerIds);
        }
        // perks 目录：文件名以形态名开头的那批就是这个形态的可解锁主动技
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getResourceManager() != null) {
                java.util.Map<ResourceLocation, ?> res = mc.getResourceManager()
                        .listResources("powers/perks", loc -> loc.getPath().endsWith(".json"));
                for (ResourceLocation loc : res.keySet()) {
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
            }
        } catch (Throwable ignored) {
        }

        for (String full : powerIds) {
            String ns = full.contains(":") ? full.substring(0, full.indexOf(':')) : DATA_NS;
            String path = full.contains(":") ? full.substring(full.indexOf(':') + 1) : full;
            JsonObject power = read(ns, "powers/" + path + ".json");
            if (power == null) {
                continue;
            }
            String type = power.has("type") ? power.get("type").getAsString() : "";
            String bindKey = "";
            if (power.has("key") && power.get("key").isJsonObject()) {
                JsonObject keyObj = power.getAsJsonObject("key");
                if (keyObj.has("key")) {
                    bindKey = keyObj.get("key").getAsString();
                }
            }
            boolean abilityKey = bindKey.startsWith("key." + DATA_NS + ".active_skill_");
            // 只保留真能按 Q/E 顶上去的：apoli 主动能力，或至少绑了 SSC 的 6 个主动键位
            if (!"apoli:active_self".equals(type) && !abilityKey) {
                continue;
            }
            int cooldown = power.has("cooldown") ? power.getAsInt() : 0;
            boolean hidden = power.has("hidden") && power.get("hidden").getAsBoolean();

            String name = displayName(power, path);
            String sub = cooldown > 0
                    ? String.format("冷却 %.1fs", cooldown / 20.0D)
                    : "无冷却";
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
            out.add(new String[]{name, sub, tag, full, bindKey});
        }
        // 绑 SSC 能力键的排前面，按序号从小到大
        out.sort(Comparator.comparingInt((String[] a) -> {
            String k = a[4];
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

    /** 把一个 origin 文件的 powers 数组收进列表（去重） */
    private static void collectPowers(JsonObject origin, List<String> into) {
        if (origin == null) {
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

    private static String displayName(JsonObject power, String path) {
        String fallback = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (power.has("name")) {
            String k = power.get("name").getAsString();
            try {
                String t = Component.translatable(k).getString();
                if (t != null && !t.isEmpty() && !t.equals(k)) {
                    return t.replaceAll("§.", "").trim();
                }
            } catch (Throwable ignored) {
            }
        }
        // 没有语言键的那几条（sound_key / web_projectile 之类）给个读得懂的名字，别把资源名甩上去
        String low = fallback.toLowerCase();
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
        return fallback;
    }

    /** 技能图标文件名（对应 assets/jiuwei/textures/gui/ssc_skill/<key>.png） */
    public static String iconKey(String skillId) {
        String s = skillId == null ? "" : skillId.toLowerCase();
        if (s.contains("web") || s.contains("silk") || s.contains("spinner") || s.contains("bridge")) {
            return "ssc_web";
        }
        if (s.contains("water_spurt")) {
            return "ssc_water_spurt";
        }
        if (s.contains("water_explode")) {
            return "ssc_water_explode";
        }
        if (s.contains("cold_whirlwind")) {
            return "ssc_cold_whirlwind";
        }
        if (s.contains("fire_ring") || s.contains("fire_ball") || s.contains("fire_arrow")) {
            return "ssc_fire_ring";
        }
        if (s.contains("air_blast")) {
            return "ssc_air_blast";
        }
        if (s.contains("wingbeat")) {
            return "ssc_wingbeat";
        }
        if (s.contains("soul_excitation")) {
            return "ssc_soul_excitation";
        }
        if (s.contains("soul_recall")) {
            return "ssc_soul_recall";
        }
        if (s.contains("reservoir")) {
            return "ssc_reservoir";
        }
        if (s.contains("leaping_dash") || s.contains("dash")) {
            return "ssc_leaping_dash";
        }
        if (s.contains("metabolic")) {
            return "ssc_metabolic";
        }
        if (s.contains("jump_out_water")) {
            return "ssc_jump_out_water";
        }
        if (s.contains("sound")) {
            return "ssc_sound";
        }
        if (s.contains("jump") || s.contains("leap")) {
            return "ssc_leap_jump";
        }
        return "ssc_generic";
    }

    private static JsonObject read(String ns, String path) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getResourceManager() == null) {
                return null;
            }
            var opt = mc.getResourceManager().getResource(new ResourceLocation(ns, path));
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
