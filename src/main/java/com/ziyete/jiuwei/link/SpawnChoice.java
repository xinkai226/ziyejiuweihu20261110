package com.ziyete.jiuwei.link;

import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 开局出生方式：第一次进世界问一次
 *   · 随机出生到最近的村庄旁边（落点选村庄边缘的安全地面）
 *   · 默认出生方式（就用原版出生点，站哪儿算哪儿）
 * 选完就把世界出生点定在落脚处，之后死回来也是这里。
 */
public final class SpawnChoice {

    public static final String TAG = "jiuwei:spawn_choice";
    public static final int DEFAULT = 0;
    public static final int VILLAGE = 1;

    private SpawnChoice() {}

    /** 首次进世界才弹，选过就不再烦 */
    public static void ask(ServerPlayer player) {
        if (player.getPersistentData().getBoolean(TAG)) {
            return;
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendSpawnChoice(player);
    }

    public static void apply(ServerPlayer player, int choice, boolean force) {
        if (!force && player.getPersistentData().getBoolean(TAG)) {
            return;
        }
        player.getPersistentData().putBoolean(TAG, true);
        ServerLevel level = levelOf(player);
        if (level == null) {
            return;
        }
        if (choice == VILLAGE) {
            BlockPos village = findVillage(level, player.blockPosition());
            if (village != null) {
                BlockPos ground = safeGround(level, village);
                // 先把目标区块加载出来，再传送：不然落点在未生成区块里会被系统弹回原出生点
                level.getChunkAt(ground);
                level.getChunkAt(ground.above());
                player.teleportTo(level, ground.getX() + 0.5D, ground.getY() + 1.0D, ground.getZ() + 0.5D,
                        player.getYRot(), 0.0F);
                // 以"人真正站住的位置"定出生点，别用推算出来的空气格
                BlockPos landed = player.blockPosition();
                if (!level.isEmptyBlock(landed)) {
                    landed = ground;
                }
                setSpawn(level, player, landed);
                com.mojang.logging.LogUtils.getLogger().info(
                        "[出生] 村庄定位={} · 地面={} · 落点={} · 世界出生点={} · 个人重生点={}",
                        village, ground, landed, level.getSharedSpawnPos(), player.getRespawnPosition());
                player.displayClientMessage(Component.literal("已把你放在村庄边上："
                                + landed.getX() + " / " + landed.getZ() + "（世界出生点已记在这里）")
                        .withStyle(ChatFormatting.AQUA), false);
                return;
            }
            player.displayClientMessage(Component.literal("附近 6000 格没找到村庄，这次按默认出生方式安置")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        BlockPos here = player.blockPosition();
        BlockPos ground = safeGround(level, here);
        level.getChunkAt(ground);
        player.teleportTo(level, ground.getX() + 0.5D, ground.getY() + 1.0D, ground.getZ() + 0.5D,
                player.getYRot(), 0.0F);
        BlockPos landed = player.blockPosition();
        if (!level.isEmptyBlock(landed)) {
            landed = ground;
        }
        setSpawn(level, player, landed);
        com.mojang.logging.LogUtils.getLogger().info(
                "[出生] 默认 · 地面={} · 落点={} · 世界出生点={} · 个人重生点={}",
                ground, landed, level.getSharedSpawnPos(), player.getRespawnPosition());
        player.displayClientMessage(Component.literal("默认出生方式：出生点定在脚下（"
                        + landed.getX() + " / " + landed.getY() + " / " + landed.getZ() + "）")
                .withStyle(ChatFormatting.GRAY), false);
    }

    private static ServerLevel levelOf(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (level != null && level.dimension() == Level.OVERWORLD) {
            return level;
        }
        return player.getServer() == null ? null : player.getServer().overworld();
    }

    /** 给测试/命令用：最近村庄坐标（找不到返回 null） */
    public static BlockPos villageOf(ServerLevel level, BlockPos center) {
        return findVillage(level, center);
    }

    private static BlockPos findVillage(ServerLevel level, BlockPos center) {
        for (int radius : new int[]{2400, 6000}) {
            BlockPos found =
                    level.findNearestMapStructure(StructureTags.VILLAGE, center, radius, true);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 村庄坐标一般是结构原点，取地表安全点（先保证中心区块生成出来，只在 5×5 范围内挑） */
    private static BlockPos safeGround(ServerLevel level, BlockPos pos) {
        level.getChunkAt(pos);
        for (int r = 0; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos candidate = pos.offset(dx, 0, dz);
                    if (level.getChunkSource().getChunkNow(candidate.getX() >> 4, candidate.getZ() >> 4) == null) {
                        continue;
                    }
                    BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidate);
                    if (level.isEmptyBlock(surface) && level.isEmptyBlock(surface.above())) {
                        return surface;
                    }
                }
            }
        }
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos);
    }

    private static void setSpawn(ServerLevel level, ServerPlayer player, BlockPos pos) {
        float angle = Mth.wrapDegrees(player.getYRot());
        level.setDefaultSpawnPos(pos, angle);
        player.setRespawnPosition(level.dimension(), pos, angle, true, false);
    }
}
