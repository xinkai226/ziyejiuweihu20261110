package com.ziyete.jiuwei.economy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 点位落地的两套规则（0.4.191）：
 *
 * 主世界 / 末地 —— 走「地表」规则：getHeight + 脚下实心 + 本格和上一格空气。
 *   这两处的地表高度可靠，点就该摆在地面上，玩家从地图上看到坐标就能走到。
 *
 * 下界 / 其他模组维度 —— 走「空气空间」规则：不能信 getHeight（下界会返回基岩天花板 y=127），
 *   改成在玩家高度附近上下扫列，找「脚下实心 + 脚位和头顶可通行 + 水平四向至少两向开阔」的位置。
 *   这样点不会落进墙里、不会塞进一格宽的缝、也不会顶在基岩上。
 */
public final class GroundRules {

    private GroundRules() {}

    /** 主世界 / 末地用「地表」规则，其它维度用「空气空间」规则 */
    public static boolean surfaceRule(ServerLevel level) {
        var dim = level.dimension();
        return dim.equals(Level.OVERWORLD) || dim.equals(Level.END);
    }

    /** 统一入口：按维度自己挑规则 */
    public static int standingAt(ServerLevel level, int x, int z, int nearY) {
        return surfaceRule(level) ? groundAt(level, x, z) : spaceAt(level, x, z, nearY);
    }

    /** 地表可站立点：取地表高度，往下挪几格找「脚下实心 + 本格与上一格是空气」 */
    public static int groundAt(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        for (int i = 0; i < 8 && y > level.getMinBuildHeight(); i++) {
            BlockPos feet = new BlockPos(x, y, z);
            if (level.getBlockState(feet.below()).isSolid()
                    && level.getBlockState(feet).isAir()
                    && level.getBlockState(feet.above()).isAir()) {
                return y;
            }
            y--;
        }
        return Integer.MIN_VALUE;
    }

    /**
     * 空气空间落点：从 nearY 往上 +32、往下 -48 扫一列，找第一个「能站且四周通透」的格；
     * 都没有就整列兜底扫一遍。返回 Integer.MIN_VALUE 表示这一列没位置。
     */
    public static int spaceAt(ServerLevel level, int x, int z, int nearY) {
        int min = level.getMinBuildHeight() + 3;
        int max = level.getMaxBuildHeight() - 4;
        int from = Math.min(max, nearY + 32);
        int to = Math.max(min, nearY - 48);
        for (int y = from; y >= to; y--) {
            if (openFloor(level, x, y, z)) {
                return y;
            }
        }
        for (int y = max; y >= min; y--) {
            if (openFloor(level, x, y, z)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * 这一格能不能站人并且"找得到"：
     *   脚下实心、脚位与头顶两格可通行（不放水/岩浆/草丛卡脚）、
     *   水平四向至少两向是开阔的（防止落进 1 格宽的墙缝、树洞、矿洞死角）。
     */
    public static boolean openFloor(ServerLevel level, int x, int y, int z) {
        BlockPos feet = new BlockPos(x, y, z);
        if (!level.getBlockState(feet.below()).isSolid()) {
            return false;
        }
        if (!passable(level, feet) || !passable(level, feet.above())) {
            return false;
        }
        int open = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = feet.relative(d);
            if (passable(level, side) && passable(level, side.above())) {
                open++;
            }
        }
        return open >= 2;
    }

    /** 没有碰撞、也没有流体：人能站进去 */
    public static boolean passable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty();
    }
}
