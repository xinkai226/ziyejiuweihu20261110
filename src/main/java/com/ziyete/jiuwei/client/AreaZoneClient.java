package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;

/**
 * 区域技能（暴风雪·域 / 雷爆区）的客户端表现：
 * - 圈内按玩家周围撒雪粒子（原版粒子只在 32 格内可见，所以按玩家撒最省）
 * - 进圈压低天空：暴风雪抬雨量（配自撒的雪就是雪幕），雷爆区抬雷量（天空压暗 + 打雷）
 * - 出圈立刻恢复
 * - 同时缓存冷冻值，给血条上那条半透明冷冻条用
 *
 * 全部由服务端 AreaHudPacket 每秒写入；这里的 tick 只做表现。
 */
public final class AreaZoneClient {

    public static final int TYPE_NONE = -1;

    private static volatile int type = TYPE_NONE;
    private static volatile int seconds = 0;
    private static volatile int frost = 0;
    /** 我们有没有改过天空（改过才需要还原，别把服务端自己的天气抹了） */
    private static boolean skyApplied = false;
    /** 进圈前世界原本的雨量/雷量，出圈要还回去，不能直接抹成 0 */
    private static float savedRain = 0.0F;
    private static float savedThunder = 0.0F;

    private AreaZoneClient() {}

    public static void apply(int t, int sec, int f) {
        type = t;
        seconds = Math.max(0, sec);
        frost = Math.max(0, Math.min(100, f));
    }

    /** 当前冷冻值 0~100（0 = 血条上不画） */
    public static int frost() {
        return frost;
    }

    public static int type() {
        return type;
    }

    public static int seconds() {
        return seconds;
    }

    public static void clear() {
        type = TYPE_NONE;
        seconds = 0;
        frost = 0;
        restoreSky();
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (type == TYPE_NONE) {
            restoreSky();
            return;
        }
        // 天空：暴风雪 = 抬雨量；雷爆区 = 抬雷量（原版雷雨会把天空压暗）
        if (!skyApplied) {
            // 第一次进圈先把世界原本的天气存下来，出圈原样还回去
            savedRain = mc.level.getRainLevel(0.0F);
            savedThunder = mc.level.getThunderLevel(0.0F);
            skyApplied = true;
        }
        if (type == 0) {
            mc.level.setRainLevel(1.0F);
            mc.level.setThunderLevel(0.0F);
        } else {
            mc.level.setRainLevel(0.0F);
            mc.level.setThunderLevel(1.0F);
        }
        // 雪幕：每 2 tick 在玩家头顶撒一把，比每 tick 撒更省、也不至于糊成白墙
        if (type == 0 && mc.level.getGameTime() % 2L == 0L) {
            var rnd = mc.level.random;
            for (int i = 0; i < 5; i++) {
                mc.level.addParticle(ParticleTypes.SNOWFLAKE,
                        mc.player.getX() + (rnd.nextDouble() - 0.5D) * 18.0D,
                        mc.player.getY() + 6.0D + rnd.nextDouble() * 4.0D,
                        mc.player.getZ() + (rnd.nextDouble() - 0.5D) * 18.0D,
                        (rnd.nextDouble() - 0.5D) * 0.02D, -0.05D, (rnd.nextDouble() - 0.5D) * 0.02D);
            }
        }
    }

    private static void restoreSky() {
        if (!skyApplied) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        skyApplied = false;
        if (mc.level == null) {
            return;
        }
        // 还原成进圈前的值：本来在下雨就继续下，不要被技能"顺手停雨"
        mc.level.setRainLevel(savedRain);
        mc.level.setThunderLevel(savedThunder);
        savedRain = 0.0F;
        savedThunder = 0.0F;
    }
}
