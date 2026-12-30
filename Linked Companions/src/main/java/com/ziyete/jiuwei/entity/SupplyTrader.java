package com.ziyete.jiuwei.entity;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * 特殊流浪商人「九尾补给兵」：
 * - 每个村子刷一只（玩家在村庄里且 96 格内没有 → 在旁边生成一只，和"九尾行商"分开算）
 * - 青色发光 + 无敌 + 不消失
 * - 右键（按 F）不弹任何界面，直接补一次：弹药 / 护甲板 / 投掷物（和九尾补给同内容）
 */
public final class SupplyTrader {

    private static final String TAG = "jiuwei:supply_trader";
    private static final double ONE_PER_VILLAGE = 96.0D;

    private SupplyTrader() {}

    public static void mark(WanderingTrader trader) {
        trader.getPersistentData().putBoolean(TAG, true);
        trader.setCustomName(Component.literal("九尾补给兵").withStyle(ChatFormatting.AQUA));
        trader.setCustomNameVisible(true);
        trader.setGlowingTag(true);
        trader.setInvulnerable(true);
        trader.setPersistenceRequired();
        trader.setDespawnDelay(Integer.MAX_VALUE);
    }

    public static boolean isSupply(Entity entity) {
        return entity instanceof WanderingTrader
                && entity.getPersistentData().getBoolean(TAG);
    }

    /** 服务端 tick：玩家在村子里就保底刷一只补给兵（每 200 tick 检查）；辐射图按 250 格范围保底 */
    public static void tick(ServerLevel level) {
        if (level.getGameTime() % 200L != 0L) {
            return;
        }
        boolean radDim = level.dimension().equals(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        for (ServerPlayer player : level.players()) {
            if (radDim) {
                // 辐射图没有村庄结构，按"250 格以内有没有补给兵"来保底，刷在 20~40 格外
                AABB box = player.getBoundingBox().inflate(250.0D);
                if (level.getEntitiesOfClass(WanderingTrader.class, box, SupplyTrader::isSupply).isEmpty()) {
                    spawnNear(level, player, 20.0D, 40.0D);
                }
                continue;
            }
            if (!level.isVillage(player.blockPosition())) {
                continue;
            }
            AABB box = player.getBoundingBox().inflate(ONE_PER_VILLAGE);
            if (!level.getEntitiesOfClass(WanderingTrader.class, box, SupplyTrader::isSupply).isEmpty()) {
                continue;
            }
            spawnNear(level, player);
        }
    }

    /** 在玩家周围找个能站人的地方放补给兵 */
    public static WanderingTrader spawnNear(ServerLevel level, ServerPlayer player) {
        return spawnNear(level, player, 5.0D, 10.0D);
    }

    /** 指定距离区间（辐射图要求离人远一点，别贴脸刷） */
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
            WanderingTrader trader = EntityType.WANDERING_TRADER.create(level);
            if (trader == null) {
                return null;
            }
            trader.moveTo(x + 0.5D, y, z + 0.5D, level.random.nextFloat() * 360.0F, 0.0F);
            mark(trader);
            level.addFreshEntity(trader);
            player.displayClientMessage(Component.literal("九尾补给兵 出现了（青色那只，按 F 直接补给）")
                    .withStyle(ChatFormatting.AQUA), false);
            com.mojang.logging.LogUtils.getLogger().info("[补给兵] 在 ({}, {}, {}) 生成", x, y, z);
            return trader;
        }
        return null;
    }
}
