package com.ziyete.jiuwei.link;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;

/**
 * 画面遮蔽效果屏蔽（0.4.132 从「黑暗屏蔽」扩成「效果屏蔽」）。
 *
 * 屏蔽内容：
 * - minecraft:darkness（黑暗）：监守者 32 格内一直刷，恐怖模组也爱用同一套机制
 * - minecraft:blindness（失明）：画面全黑几秒，挖矿 / 逃生时最要命
 * - config/jiuwei-effect-shield.txt 里列出的自定义效果 ID（一行一个，可热更）
 *
 * 只动这几类"把画面压黑"的效果，其它 buff / debuff（中毒、缓慢、paranoia 等）一条不碰。
 * 雾色那部分由客户端 {@code FogGuard} 负责，不在这里重复处理。
 *
 * 配置文件改动不需要重启：每 20 tick 检查一次文件修改时间，变了就重读。
 */
public final class WardenShield {

    /** 只在第一次屏蔽时提示一句，之后不再打扰 */
    private static final String TAG_HINTED = "jiuwei:effect_shield_hinted";
    private static final String FILE_NAME = "jiuwei-effect-shield.txt";

    /** 配置文件最后修改时间；-1 还没读过，-2 已生成模板 */
    private static long loadedStamp = -1L;
    private static java.util.List<MobEffect> extraEffects = java.util.List.of();
    private static java.util.List<String> extraIds = java.util.List.of();

    private WardenShield() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % 20 == 0) {
            reloadIfChanged();
        }
        boolean removed = false;
        if (player.hasEffect(MobEffects.DARKNESS)) {
            player.removeEffect(MobEffects.DARKNESS);
            removed = true;
        }
        if (player.hasEffect(MobEffects.BLINDNESS)) {
            player.removeEffect(MobEffects.BLINDNESS);
            removed = true;
        }
        for (MobEffect effect : extraEffects) {
            if (player.hasEffect(effect)) {
                player.removeEffect(effect);
                removed = true;
            }
        }
        if (removed && !player.getPersistentData().getBoolean(TAG_HINTED)) {
            player.getPersistentData().putBoolean(TAG_HINTED, true);
            player.displayClientMessage(
                    Component.literal("黑暗 / 失明效果已被屏蔽（监守者、恐怖怪都不会再压黑屏）"), true);
        }
    }

    /** 配置文件：一行一个效果 ID，# 开头忽略；文件不存在时自动生成带注释的模板 */
    private static void reloadIfChanged() {
        try {
            java.nio.file.Path path = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR
                    .get().resolve(FILE_NAME);
            if (!java.nio.file.Files.exists(path)) {
                if (loadedStamp != -2L) {
                    writeTemplate(path);
                    loadedStamp = -2L;
                    extraEffects = java.util.List.of();
                    extraIds = java.util.List.of();
                }
                return;
            }
            long stamp = java.nio.file.Files.getLastModifiedTime(path).toMillis();
            if (stamp == loadedStamp) {
                return;
            }
            loadedStamp = stamp;
            java.util.List<MobEffect> effects = new java.util.ArrayList<>();
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (String raw : java.nio.file.Files.readAllLines(path)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                ResourceLocation id = ResourceLocation.tryParse(line);
                if (id == null) {
                    continue;
                }
                MobEffect effect = net.minecraftforge.registries.ForgeRegistries.MOB_EFFECTS.getValue(id);
                if (effect != null && !effects.contains(effect)) {
                    effects.add(effect);
                    ids.add(id.toString());
                }
            }
            extraEffects = effects;
            extraIds = ids;
        } catch (Exception ignored) {
            // 读失败就维持上一次的名单，别让玩家因为一个坏配置文件丢功能
        }
    }

    private static void writeTemplate(java.nio.file.Path path) {
        try {
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.write(path, java.util.List.of(
                    "# 九尾狐：画面遮蔽效果屏蔽名单（一行一个效果 ID，# 开头是注释）",
                    "# 默认已屏蔽 darkness（黑暗）和 blindness（失明），不用写进来",
                    "# 别的模组把画面压黑时，把它的效果 ID 加一行即可，改完几秒内自动生效",
                    "# 例：minecraft:nausea",
                    "# 查看效果 ID：/effect give @s <效果> 后在模组配置或日志里对一下"));
        } catch (Exception ignored) {
        }
    }

    /** 当前生效的额外屏蔽名单（给指令 / 排查用） */
    public static java.util.List<String> extraIds() {
        return extraIds;
    }
}
