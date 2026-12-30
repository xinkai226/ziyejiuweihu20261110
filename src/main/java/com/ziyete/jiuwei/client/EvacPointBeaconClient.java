package com.ziyete.jiuwei.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;

/**
 * 撤离点在"世界里的样子"。
 *
 * 地图上画了图标，但玩家真走到那片地上还得有个能看见的东西才知道"就是这儿"。
 * 所以这里用**纯客户端粒子**：只有自己客户端会生成，服务端完全不知道，
 * 别人看不到光柱也看不到圈——这正好对上黄色紧急撤离"只能靠情报猜位置"的设定。
 *
 * 绿色点：绿色小星地面圈 + 白色末影光柱（明显）
 * 黄色点：黄色小焰地面圈 + 更细的白色光柱（近一点才看得清）
 */
public final class EvacPointBeaconClient {

    private static final double SHOW_RANGE = 64.0D;
    private static final int PULSE_EVERY = 3;      // 每 3 tick 一遍，别把粒子刷太密

    private static int pulse;

    private EvacPointBeaconClient() {}

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        if (++pulse % PULSE_EVERY != 0) {
            return;
        }
        for (int[] p : EvacPointClient.points()) {
            double dx = mc.player.getX() - (p[1] + 0.5D);
            double dz = mc.player.getZ() - (p[3] + 0.5D);
            if (dx * dx + dz * dz > SHOW_RANGE * SHOW_RANGE) {
                continue;
            }
            boolean urgent = p[0] == 1;
            double cx = p[1] + 0.5D;
            double cy = p[2];
            double cz = p[3] + 0.5D;
            double phase = pulse * 0.04D;
            double radius = urgent ? 2.6D : 3.2D;
            // 地面圈：慢慢转，一眼能看出是"站这儿"
            for (int i = 0; i < 16; i++) {
                double a = Math.PI * 2.0D * i / 16.0D + phase;
                mc.level.addParticle(urgent ? ParticleTypes.SMALL_FLAME : ParticleTypes.HAPPY_VILLAGER,
                        cx + Math.cos(a) * radius, cy + 0.12D, cz + Math.sin(a) * radius,
                        0.0D, 0.015D, 0.0D);
            }
            // 光柱：往上叠末影光点
            int top = urgent ? 12 : 20;
            for (int dy = 0; dy <= top; dy += 3) {
                mc.level.addParticle(ParticleTypes.END_ROD, cx, cy + dy, cz, 0.0D, 0.02D, 0.0D);
            }
        }
    }
}
