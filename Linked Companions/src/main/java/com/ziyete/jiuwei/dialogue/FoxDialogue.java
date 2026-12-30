package com.ziyete.jiuwei.dialogue;

import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraftforge.fml.ModList;

import java.util.List;
import java.util.Map;

/**
 * 台词调度：判断"现在该说什么"，并做限频，避免刷屏。
 */
public final class FoxDialogue {

    private FoxDialogue() {}

    /** 恐怖类模组（含 dweller / 深潜者 / SCP 系） */
    private static final List<String> HORROR_MODS = List.of(
            "cave_dweller", "from_the_depths", "the_man_from_the_dark", "man_from_the_dark",
            "scp", "dweller", "horror", "nightmare", "the_grue", "grue", "midnight", "sons_of_sins");

    /** 宝可梦类 */
    private static final List<String> POKEMON_MODS = List.of("cobblemon", "pixelmon");

    /** 国产游戏题材类 */
    private static final List<String> CN_GAME_MODS = List.of(
            "touhou_little_maid", "touhou", "genshin", "honkai", "naraka", "wuthering_waves", "arknights");

    /** 枪械 / FPS 类 */
    private static final List<String> GUN_MODS = List.of(
            "tacz", "cgm", "pointblank", "modernwarfare", "vicsmodernwarfare", "gunmod", "flansmod", "immersive_aircraft");

    /** 由九尾主动说一句（带场景判断），返回是否说了 */
    public static boolean trySpeak(JiuweiFoxEntity fox, Player owner) {
        if (fox.level().isClientSide() || owner == null) {
            return false;
        }
        // 只有"玩家自己绑定的那只 + 已经链接变身"才说话，避免世界里几只狐狸一起刷台词
        if (!(owner instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return false;
        }
        if (!com.ziyete.jiuwei.link.LinkState.isLinked(serverPlayer)) {
            return false;
        }
        JiuweiFoxEntity bound = com.ziyete.jiuwei.link.FoxBinding.getBound(serverPlayer);
        if (bound != null && bound != fox) {
            return false;
        }
        if (fox.getTalkCooldown() > 0) {
            return false;
        }
        if (!TalkRate.speakIdle()) {
            return false;
        }

        String line = pickLine(fox);
        if (line == null) {
            return false;
        }
        // 间隔由 /jiuwei chat 档位决定（默认话痨 10~30 秒一句）
        fox.setTalkCooldown(TalkRate.nextCooldown(fox.getRandom()));

        if (AiConfig.isEnabled()) {
            // AI 在线就用它生成一句；请求失败这一轮就不说话，下一轮再试（不退化成模板刷屏）
            final net.minecraft.server.level.ServerPlayer sp = serverPlayer;
            final String scene = sceneName(fox);
            final String samples = samplePool(fox);
            final String name = fox.getDisplayName().getString();
            AiDialogue.ask(scene, samples, generated -> {
                if (generated == null || sp.server == null) {
                    return;
                }
                sp.server.execute(() -> {
                    if (sp.isAlive() && fox.isAlive()) {
                        com.ziyete.jiuwei.network.JiuweiNetwork.sendDialogue(sp, name, generated, foxKind(fox));
                    }
                });
            });
            return true;
        }

        say(fox, owner, line);
        return true;
    }

    /** 强制说一句（驯服、击杀、挡死、赠礼等确定事件） */
    public static void forceSay(JiuweiFoxEntity fox, Player owner, String[] pool) {
        if (fox.level().isClientSide() || owner == null || pool.length == 0) {
            return;
        }
        say(fox, owner, pool[fox.getRandom().nextInt(pool.length)]);
    }

    /** 直接说指定的一句（连杀播报这类固定台词用） */
    public static void sayLine(JiuweiFoxEntity fox, Player owner, String line) {
        if (fox == null || line == null || line.isEmpty()) {
            return;
        }
        say(fox, owner, line);
    }

    private static void say(JiuweiFoxEntity fox, Player owner, String line) {
        // 字幕形式：屏幕下方「<名字>台词」，不再往聊天框刷
        if (!(owner instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return;
        }
        String name = fox.getDisplayName().getString();
        // 附近 32 格的玩家也听得见（没绑九尾的人照样能看到九尾字幕）
        com.ziyete.jiuwei.network.JiuweiNetwork.sendDialogueNear(
                serverPlayer, name, line, foxKind(fox), 32.0D);
    }

    /** 字幕配色：紫夜=紫(0)，冰九尾=深蓝(1) */
    private static int foxKind(JiuweiFoxEntity fox) {
        return fox.getVariant() == 1 ? 0 : 1;
    }

    /** 优先挑"有信息量"的场景，兜底才是闲聊 */
    private static String pickLine(JiuweiFoxEntity fox) {
        if (hasHostileNearby(fox)) {
            return pick(fox, JiuweiLines.HOSTILE);
        }
        // 群系 / 地形优先：走到哪片地说哪片地的话
        if (fox.level() instanceof ServerLevel serverLevel) {
            String[] biomePool = BiomeFlavor.linesFor(serverLevel, fox.blockPosition());
            if (biomePool != null) {
                return pick(fox, biomePool);
            }
        }
        if (hasMod(HORROR_MODS)) {
            return pick(fox, JiuweiLines.HORROR);
        }
        if (hasStructureNearby(fox)) {
            return pick(fox, JiuweiLines.STRUCTURE);
        }
        if (hasMod(POKEMON_MODS)) {
            return pick(fox, JiuweiLines.POKEMON);
        }
        if (hasMod(GUN_MODS)) {
            return pick(fox, JiuweiLines.GUN);
        }
        if (hasMod(CN_GAME_MODS)) {
            return pick(fox, JiuweiLines.CN_GAME);
        }
        if (fox.level().isRaining() || fox.level().isThundering()) {
            return pick(fox, JiuweiLines.WEATHER);
        }
        if (!fox.level().isDay()) {
            return pick(fox, JiuweiLines.NIGHT);
        }
        // 剩下是闲聊，节奏由 20~60 秒的冷却控制
        return pick(fox, JiuweiLines.IDLE);
    }

    /** 给 AI 的场景描述：同 pickLine 的判断顺序，但输出成人能读懂的一句话 */
    private static String sceneName(JiuweiFoxEntity fox) {
        if (hasHostileNearby(fox)) {
            return "玩家附近 20 格内有敌对生物，正在靠近或对峙";
        }
        if (fox.level() instanceof ServerLevel serverLevel) {
            String[] biomePool = BiomeFlavor.linesFor(serverLevel, fox.blockPosition());
            if (biomePool != null) {
                return BiomeFlavor.sceneFor(serverLevel, fox.blockPosition());
            }
        }
        if (hasMod(HORROR_MODS)) {
            return "世界里装了恐怖类模组，玩家在压抑的环境里探索";
        }
        if (hasStructureNearby(fox)) {
            return "玩家站在人工结构里（村庄/要塞/遗迹一类），周围有旧建筑";
        }
        if (hasMod(POKEMON_MODS)) {
            return "世界里装了宝可梦类模组，玩家身边有生物伙伴";
        }
        if (hasMod(GUN_MODS)) {
            return "世界里装了枪械/FPS 类模组，玩家在用现代武器作战";
        }
        if (hasMod(CN_GAME_MODS)) {
            return "世界里装了国产二次元游戏类模组";
        }
        if (fox.level().isRaining() || fox.level().isThundering()) {
            return fox.level().isThundering() ? "正在打雷下雨" : "正在下雨";
        }
        if (!fox.level().isDay()) {
            return "夜里，玩家在野外或洞里活动";
        }
        return "白天，一路平安，没什么事发生";
    }

    /** 给 AI 的两条本地台词做语气参考 */
    private static String samplePool(JiuweiFoxEntity fox) {
        String a = pickLine(fox);
        String b = pickLine(fox);
        if (a == null) {
            return b == null ? "" : b;
        }
        return b == null || a.equals(b) ? a : a + " / " + b;
    }
    private static String pick(JiuweiFoxEntity fox, String[] pool) {
        return pool[fox.getRandom().nextInt(pool.length)];
    }

    private static boolean hasMod(List<String> ids) {
        ModList mods = ModList.get();
        if (mods == null) {
            return false;
        }
        for (String id : ids) {
            if (mods.isLoaded(id)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasHostileNearby(JiuweiFoxEntity fox) {
        return !fox.level().getEntitiesOfClass(Monster.class, fox.getBoundingBox().inflate(20.0D),
                LivingEntity::isAlive).isEmpty();
    }

    /** 站在人工结构里（村庄/要塞/遗迹等）时给一句 */
    private static boolean hasStructureNearby(JiuweiFoxEntity fox) {
        if (!(fox.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        Map<Structure, ?> structures = serverLevel.structureManager().getAllStructuresAt(fox.blockPosition());
        return structures != null && !structures.isEmpty();
    }
}
