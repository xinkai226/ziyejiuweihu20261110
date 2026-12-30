package com.ziyete.jiuwei.entity;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * 特殊流浪商人「九尾行商」：
 * - 每个村子刷一只（玩家在村庄里且 96 格内没有行商 → 在旁边生成一只）
 * - 发光描边（glowing）+ 无敌 + 不消失
 * - 右键直接弹九尾商店界面（没有左侧菜单栏），不弹原版交易界面
 * - 九尾蛋丢了可以在这里买回来（商店第 5 行）
 */
public final class SpecialTrader {

    private static final String TAG = "jiuwei:special_trader";
    /** 一个村子里的行商半径：96 格内有就不再刷 */
    private static final double ONE_PER_VILLAGE = 96.0D;

    private SpecialTrader() {}

    public static void mark(WanderingTrader trader) {
        trader.getPersistentData().putBoolean(TAG, true);
        trader.setCustomName(Component.literal("九尾行商").withStyle(ChatFormatting.LIGHT_PURPLE));
        trader.setCustomNameVisible(true);
        trader.setGlowingTag(true);
        trader.setInvulnerable(true);
        trader.setPersistenceRequired();
        trader.setDespawnDelay(Integer.MAX_VALUE);
    }

    public static boolean isSpecial(Entity entity) {
        return entity instanceof WanderingTrader
                && entity.getPersistentData().getBoolean(TAG);
    }

    /** 服务端 tick：玩家在村子里就保底刷一只；辐射图按 250 格范围保底 */
    public static void tick(ServerLevel level) {
        boolean radDim = level.dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        for (ServerPlayer player : level.players()) {
            if (level.getGameTime() % 200L != 0L) {
                continue;
            }
            if (radDim) {
                AABB box = player.getBoundingBox().inflate(250.0D);
                if (level.getEntitiesOfClass(WanderingTrader.class, box,
                        SpecialTrader::isSpecial).isEmpty()) {
                    spawnNear(level, player, 20.0D, 40.0D);
                }
                continue;
            }
            BlockPos pos = player.blockPosition();
            if (!level.isVillage(pos)) {
                continue;
            }
            AABB box = player.getBoundingBox().inflate(ONE_PER_VILLAGE);
            boolean exists = !level.getEntitiesOfClass(WanderingTrader.class, box,
                    SpecialTrader::isSpecial).isEmpty();
            if (exists) {
                continue;
            }
            spawnNear(level, player);
        }
    }

    /** 在玩家周围找个能站人的地方放行商 */
    public static WanderingTrader spawnNear(ServerLevel level, ServerPlayer player) {
        return spawnNear(level, player, 5.0D, 10.0D);
    }

    /** 指定距离区间（辐射图要求离人远一点） */
    public static WanderingTrader spawnNear(ServerLevel level, ServerPlayer player,
                                            double minDist, double maxDist) {
        for (int attempt = 0; attempt < 16; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double dist = minDist + level.random.nextDouble() * (maxDist - minDist);
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos spot = new BlockPos(x, y, z);
            if (!level.isEmptyBlock(spot) || !level.isEmptyBlock(spot.above())) {
                continue;
            }
            WanderingTrader trader = net.minecraft.world.entity.EntityType.WANDERING_TRADER
                    .create(level);
            if (trader == null) {
                return null;
            }
            trader.moveTo(x + 0.5D, y, z + 0.5D, level.random.nextFloat() * 360.0F, 0.0F);
            mark(trader);
            level.addFreshEntity(trader);
            player.displayClientMessage(Component.literal("九尾行商 出现了（发光的那只，右键打开商店）")
                    .withStyle(ChatFormatting.LIGHT_PURPLE), false);
            com.mojang.logging.LogUtils.getLogger().info("[行商] 在 ({}, {}, {}) 生成九尾行商",
                    x, y, z);
            return trader;
        }
        return null;
    }
}
