package com.ziyete.jiuwei.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.HorrorMobs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.Locale;

/**
 * 进场地名卡（参考 COD 战区跳伞时的「马兹拉」大字）：
 * - 进世界后延迟两秒弹出，左侧竖线 + 大标题 + 群系名 + 第几天
 * - 装了恐怖类模组（HorrorMobs 清单里的命名空间）→ 标题「诡异横行」
 * - 没装 → 标题「生存时间」
 * - 停留 10 秒，最后 1.5 秒淡出；同一个世界只弹一次
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class JiuweiIntroCardHud {

    private static final int HOLD_TICKS = 200;
    private static final int FADE_TICKS = 30;
    private static final int DELAY_TICKS = 40;
    /** 群系数据最多再等这么久（10 秒）；等不到就按维度名兜底，绝不把空区块的默认平原当成真群系 */
    private static final int MAX_BIOME_WAIT = 200;

    /** 大字颜色（不带 alpha，渲染时再拼透明度） */
    private static final int HORROR_COLOR = 0xFF5A5A;
    private static final int OUTBREAK_COLOR = 0xE8A33D;
    private static final int SURVIVE_COLOR = 0x7CFFB2;
    private static final int SCARLET_COLOR = 0xC8213C;   // 恐怖 + 宝可梦
    private static final int CORPSE_COLOR = 0x8F9A6D;    // 感染 + 宝可梦
    private static final int POKEMON_COLOR = 0x6FD3E8;   // 只有宝可梦

    /** 恐怖类：沿用 HorrorMobs 的命名空间精确表，再加关键词兜底 */
    private static final List<String> HORROR_HINTS = List.of(
            "horror", "scary", "creepy", "dread", "terror", "nightmare", "phobia",
            "haunt", "ghost", "demon", "devil", "occult", "eldritch", "lovecraft",
            "sanity", "backroom", "dweller", "scp", "herobrine", "weeping",
            "apollyon", "anomaly", "possession", "knocker", "sirenhead", "grue",
            "midnight", "fogbound", "fear");

    /** 感染/疫病类（含僵尸、尸潮、寄生、真菌、血肉、病毒）的精确 modid */
    private static final List<String> OUTBREAK_IDS = List.of(
            "fungal_infection", "fungalinfection", "fungalinfectionspore",
            "fungal_infection_spore", "sporewithin", "spore_within",
            "scp610", "scp_610", "flesh_that_hates", "the_flesh_that_hates",
            "srparasites", "scapeandrunparasites", "scape_and_run_parasites",
            "necro_rooted", "necro_rooted_mod", "world_root", "the_world_root",
            "endermeninfection", "endermen_infection", "cordyceps");

    /** 感染/疫病类的 modid 关键词（网上公示的同类模组基本都落在这些词里） */
    private static final List<String> OUTBREAK_HINTS = List.of(
            "infection", "infect", "fungal", "fungus", "spore", "mold", "mycel",
            "parasite", "worm", "flesh", "meat", "biomass", "necro", "decay",
            "plague", "pandemic", "virus", "disease", "outbreak", "apocalypse",
            "zombie", "undead", "horde", "swarm", "hive", "infest", "mutant",
            "mutation", "evolve", "siege", "invasion", "grave", "tomb", "corpse", "gore");

    /** 宝可梦类模组 */
    private static final List<String> POKEMON_IDS = List.of(
            "cobblemon", "pixelmon", "pokecube", "pokecube_aio");
    private static final List<String> POKEMON_HINTS = List.of(
            "cobblemon", "pixelmon", "pokemon", "pokecube");

    /** config/jiuwei-title-extra.txt 里用户自加的条目：horror:modid / outbreak:modid / pokemon:modid */
    private static final java.util.Set<String> EXTRA_HORROR = new java.util.LinkedHashSet<>();
    private static final java.util.Set<String> EXTRA_OUTBREAK = new java.util.LinkedHashSet<>();
    private static final java.util.Set<String> EXTRA_POKEMON = new java.util.LinkedHashSet<>();
    private static boolean extraLoaded;

    private static int left;
    private static int pending;
    private static int biomeWait;
    private static Object lastLevel;
    private static String head = "";
    private static String biomeLine = "";
    private static String dayLine = "";
    private static int headColor = SURVIVE_COLOR;

    private JiuweiIntroCardHud() {}

    @SubscribeEvent
    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("jiuwei_intro_card", JiuweiIntroCardHud::render);
    }

    /** 客户端每 tick 调：只负责「刚进世界」检测和计时 */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            lastLevel = null;
            pending = 0;
            left = 0;
            return;
        }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            pending = DELAY_TICKS;
            biomeWait = 0;
            left = 0;
            return;
        }
        if (pending > 0) {
            pending--;
            if (pending == 0) {
                // 玩家脚下那块区块还没到（刚切维度时很常见）就先等，最长等 MAX_BIOME_WAIT 再兜底
                if (!biomeReady(mc) && biomeWait < MAX_BIOME_WAIT) {
                    biomeWait += 5;
                    pending = 5;
                    return;
                }
                build(mc);
            }
        }
        if (left > 0) {
            left--;
        }
    }

    private static void build(Minecraft mc) {
        ensureExtra();
        boolean horror = hasHorrorMod();
        boolean pokemon = anyLoaded(POKEMON_IDS, POKEMON_HINTS, EXTRA_POKEMON);
        boolean outbreak = anyLoaded(OUTBREAK_IDS, OUTBREAK_HINTS, EXTRA_OUTBREAK);
        // 顺序即优先级：恐怖+宝可梦 → 恐怖 → 感染+宝可梦 → 感染 → 宝可梦 → 纯生存
        // 综合档必须排在同类的单档前面，否则单档先命中，综合标题永远出不来
        if (horror && pokemon) {
            head = "猩红末兽";
            headColor = SCARLET_COLOR;
        } else if (horror) {
            head = "诡异横行";
            headColor = HORROR_COLOR;
        } else if (outbreak && pokemon) {
            head = "亡者之尸";
            headColor = CORPSE_COLOR;
        } else if (outbreak) {
            head = "亡者爆发";
            headColor = OUTBREAK_COLOR;
        } else if (pokemon) {
            head = "灵兽降世";
            headColor = POKEMON_COLOR;
        } else {
            head = "生存时间";
            headColor = SURVIVE_COLOR;
        }
        biomeLine = biomeName(mc);
        long day = mc.level == null ? 1L : (mc.level.getDayTime() / 24000L + 1L);
        dayLine = "事发第 " + day + " 天";
        left = HOLD_TICKS;
    }

    /** 精确 modid 命中，或任一已加载 modid 包含关键词 */
    private static boolean anyLoaded(List<String> ids, List<String> hints) {
        try {
            for (String id : ids) {
                if (ModList.get().isLoaded(id)) {
                    return true;
                }
            }
            for (var info : ModList.get().getMods()) {
                String id = info.getModId().toLowerCase(Locale.ROOT);
                for (String hint : hints) {
                    if (id.contains(hint)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 拿不到模组列表就当没装，别让进世界第一帧崩
        }
        return false;
    }

    private static boolean hasHorrorMod() {
        return anyLoaded(HorrorMobs.HORROR_NAMESPACES, HORROR_HINTS, EXTRA_HORROR);
    }

    /** 精确 modid 命中，或任一已加载 modid 包含关键词 */
    private static boolean anyLoaded(List<String> ids, List<String> hints, java.util.Set<String> extra) {
        try {
            for (String id : ids) {
                if (ModList.get().isLoaded(id)) {
                    return true;
                }
            }
            for (String id : extra) {
                if (ModList.get().isLoaded(id)) {
                    return true;
                }
            }
            for (var info : ModList.get().getMods()) {
                String id = info.getModId().toLowerCase(Locale.ROOT);
                if (extra.contains(id)) {
                    return true;
                }
                for (String hint : hints) {
                    if (id.contains(hint)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 拿不到模组列表就当没装，别让进世界第一帧崩
        }
        return false;
    }

    /** 读 config/jiuwei-title-extra.txt：用户自加的「类型:modid」，只读一次 */
    private static void ensureExtra() {
        if (extraLoaded) {
            return;
        }
        extraLoaded = true;
        try {
            java.nio.file.Path file = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get()
                    .resolve("jiuwei-title-extra.txt");
            if (!java.nio.file.Files.exists(file)) {
                java.nio.file.Files.writeString(file, """
                        # 九尾狐进场地名卡：自定义模组分类
                        # 每行一个，格式：类型:modid
                        # 类型可选 horror（诡异横行）/ outbreak（亡者爆发）/ pokemon（灵兽降世）
                        # 例：horror:my_horror_mod
                        #     outbreak:my_infection_mod
                        """);
                return;
            }
            for (String line : java.nio.file.Files.readAllLines(file)) {
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) {
                    continue;
                }
                int idx = s.indexOf(':');
                if (idx <= 0 || idx == s.length() - 1) {
                    continue;
                }
                String type = s.substring(0, idx).trim().toLowerCase(Locale.ROOT);
                String id = s.substring(idx + 1).trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) {
                    continue;
                }
                switch (type) {
                    case "horror" -> EXTRA_HORROR.add(id);
                    case "outbreak" -> EXTRA_OUTBREAK.add(id);
                    case "pokemon" -> EXTRA_POKEMON.add(id);
                    default -> { }
                }
            }
        } catch (Throwable ignored) {
            // 配置文件读不了就当没有，卡面照常出
        }
    }

    /** 玩家脚下的区块到了没有（客户端拿不到区块时 getBiome 会返回空区块的默认群系） */
    private static boolean biomeReady(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.level.hasChunkAt(mc.player.blockPosition());
    }

    private static String biomeName(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return "未知地带";
        }
        BlockPos pos = mc.player.blockPosition();
        ResourceKey<Level> dim = mc.level.dimension();
        String dimFallback = dimensionLabel(dim);
        if (!mc.level.hasChunkAt(pos)) {
            return dimFallback;
        }
        ResourceLocation id = mc.level.getBiome(pos).unwrapKey()
                .map(ResourceKey::location).orElse(null);
        if (id == null) {
            return dimFallback;
        }
        String ns = id.getNamespace();
        String path = id.getPath();
        // 空区块的默认群系是 minecraft:plains：在非主世界维度里它一定不是真的，
        // 这就是"进下界后卡面写着平原"的来源——宁可写维度名，也不要写错的群系
        if (!dim.equals(Level.OVERWORLD) && "minecraft".equals(ns) && "plains".equals(path)) {
            return dimFallback;
        }
        if (dim.equals(Level.NETHER) && !isNetherBiome(path)) {
            return "下界";
        }
        if (dim.equals(Level.END) && !path.contains("end")) {
            return "末地";
        }
        String translated = Component.translatable("biome." + ns + "." + path).getString();
        if (translated.startsWith("biome.")) {
            return prettify(path);
        }
        return translated;
    }

    private static boolean isNetherBiome(String path) {
        return path.contains("nether") || path.contains("soul") || path.contains("crimson")
                || path.contains("warped") || path.contains("basalt") || path.contains("delta");
    }

    /** 维度兜底名：主世界拿不到数据就说未知，别硬编一个群系 */
    private static String dimensionLabel(ResourceKey<Level> dim) {
        if (dim.equals(Level.NETHER)) {
            return "下界";
        }
        if (dim.equals(Level.END)) {
            return "末地";
        }
        if (dim.equals(Level.OVERWORLD)) {
            return "未知地带";
        }
        return prettify(dim.location().getPath());
    }

    /** nether_wastes → Nether Wastes：没有语言键的模组群系/维度至少不是一串下划线 */
    private static String prettify(String id) {
        StringBuilder sb = new StringBuilder(id.length());
        boolean upperNext = true;
        for (char c : id.toCharArray()) {
            if (c == '_' || c == '/' || c == '.') {
                sb.append(' ');
                upperNext = true;
                continue;
            }
            sb.append(upperNext ? Character.toUpperCase(c) : c);
            upperNext = false;
        }
        return sb.toString().trim();
    }

    private static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        if (left <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        Font font = mc.font;
        float alpha = left > FADE_TICKS ? 1.0F : (left / (float) FADE_TICKS);
        int a = ((int) (alpha * 255.0F)) << 24;

        int x = 34;
        int cy = height / 2 - 46;
        // 左侧竖线
        g.fill(x - 10, cy - 4, x - 7, cy + 50, a | 0x55C8FFC8);
        // 大标题（两倍字号）
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, cy, 0.0F);
        pose.scale(2.0F, 2.0F, 1.0F);
        g.drawString(font, head, 0, 0, a | headColor, true);
        pose.popPose();
        // 群系 / 天数
        g.drawString(font, biomeLine, x, cy + 28, a | 0xD6D6D6, true);
        g.drawString(font, dayLine, x, cy + 40, a | 0xF2E6A0, true);
    }
}
