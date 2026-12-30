package com.ziyete.jiuwei.worldgen;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 辐射图的地下部分：矿脉、洞穴、以及"能从地面走下去"的竖井。
 *
 * <p>全部是坐标哈希的纯函数（轮次也混进哈希），同一格两次生成必须得到同一结果，
 * 所以不能用 Random。
 *
 * <p>结构约定：
 * <ul>
 *   <li>竖井：街道带上 2×2 的竖井，一列挂梯子、一列当通路，从地面 Y{@value #SINK_TOP} 通到 Y{@value #SINK_BOTTOM}；</li>
 *   <li>井底大厅：竖井底下半径 4 的空腔，接到洞穴层，人下去就能走进洞里；</li>
 *   <li>洞穴：Y{@value #CAVE_LOW}~{@value #CAVE_HIGH} 的 3D 值噪声，阈值以上挖空；</li>
 *   <li>矿脉：3×3×3 一簇，按深度换矿种，簇内再随机留一半，看起来像矿脉而不是整块矿砖。</li>
 * </ul>
 */
public final class RadUnderground {

    /** 竖井顶（地表下面一格），地表那格单独开口 */
    public static final int SINK_TOP = 63;
    /** 竖井底 */
    public static final int SINK_BOTTOM = 26;
    /** 井底大厅的最高层 */
    public static final int LOBBY_TOP = 30;
    /** 洞穴层的上下界 */
    public static final int CAVE_LOW = 8;
    public static final int CAVE_HIGH = 44;

    /** 有竖井的街区比例（%） */
    private static final int SINK_PERCENT = 26;
    /** 有矿簇的比例（%） */
    private static final int ORE_PERCENT = 4;
    /** 洞穴噪声阈值，越高洞穴越少（值噪声多在 0.5 附近） */
    private static final double CAVE_THRESHOLD = 0.64D;

    private RadUnderground() {}

    // ---------------- 竖井 ----------------

    /**
     * 这个街区的竖井位置：{lx, lz} 是竖井左上角（梯子列），没竖井返回 null。
     * <b>返回的是整图局部坐标</b>（{@code cellX*cell + 偏移}），不是 cell 内偏移，
     * 这样调用方可以直接拿 {@code lx - c[0]} 判断，不用自己再算一次 floorMod。
     */
    public static int[] sinkCenter(int lx, int lz, int cell) {
        int cellX = Math.floorDiv(lx, cell);
        int cellZ = Math.floorDiv(lz, cell);
        long h = hash(cellX, cellZ, 0x51F7C0DEL);
        if ((int) Math.floorMod(h, 100) >= SINK_PERCENT) {
            return null;
        }
        // 4..7：都在街道带（cell 内 <8）里，又不跟物资箱的 2..6 完全重叠
        int sx = cellX * cell + 4 + (int) Math.floorMod(h >>> 11, 4);
        int sz = cellZ * cell + 4 + (int) Math.floorMod(h >>> 19, 4);
        return new int[]{sx, sz};
    }

    /**
     * 这一列在竖井里的角色：0 不是竖井，1 是通道（挖空），2 是梯子列。
     */
    public static int columnKind(int lx, int lz, int cell) {
        int[] c = sinkCenter(lx, lz, cell);
        if (c == null) {
            return 0;
        }
        int dx = lx - c[0];
        int dz = lz - c[1];
        if (dx == 0 && (dz == 0 || dz == 1)) {
            return 2;
        }
        if (dx == 1 && (dz == 0 || dz == 1)) {
            return 1;
        }
        return 0;
    }

    /** 井底大厅：竖井正下方半径 4 的空腔 */
    public static boolean inLobby(int lx, int y, int lz, int cell) {
        if (y < CAVE_LOW || y > LOBBY_TOP) {
            return false;
        }
        int[] c = sinkCenter(lx, lz, cell);
        if (c == null) {
            return false;
        }
        double dx = lx - (c[0] + 0.5D);
        double dz = lz - (c[1] + 0.5D);
        return dx * dx + dz * dz <= 16.0D;
    }

    /** 竖井通道里该放什么：梯子列放梯子，通道列放空气；不在竖井高度就返回 null */
    public static BlockState sinkBlock(int columnKind, int y) {
        if (columnKind == 0 || y < SINK_BOTTOM || y > SINK_TOP) {
            return null;
        }
        if (columnKind == 2) {
            // 梯子贴西侧实心矿壁（facing=EAST 就是贴在方块东面朝东）
            return Blocks.LADDER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        }
        return Blocks.AIR.defaultBlockState();
    }

    // ---------------- 洞穴 ----------------

    /** 这一格是不是洞穴空腔 */
    public static boolean caveAt(int lx, int y, int lz) {
        if (y < CAVE_LOW || y > CAVE_HIGH) {
            return false;
        }
        return noise3(lx, y, lz, 0.052D, 0x7A11C0DEL) > CAVE_THRESHOLD;
    }

    // ---------------- 矿脉 ----------------

    /** 这一格是不是矿；不是矿返回 null */
    public static BlockState oreAt(int lx, int y, int lz) {
        if (y < -60 || y > 44) {
            return null;
        }
        // 3×3×3 一簇
        int cx = Math.floorDiv(lx, 3);
        int cy = Math.floorDiv(y, 3);
        int cz = Math.floorDiv(lz, 3);
        long h = hash3(cx * 733 + cy, cy, cz * 157, 0x0FF1CEL);
        if ((int) Math.floorMod(h, 100) >= ORE_PERCENT) {
            return null;
        }
        // 簇内再筛一半，免得一簇 27 格全是矿
        if ((int) Math.floorMod(hash3(lx, y, lz, 0x0FF2CEL), 10) >= 5) {
            return null;
        }
        int k = (int) Math.floorMod(h >>> 9, 100);
        return pickOre(y, k);
    }

    private static BlockState pickOre(int y, int k) {
        if (y < -32) {
            // 深层：钻石最稀
            if (k < 18) {
                return Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState();
            }
            if (k < 43) {
                return Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState();
            }
            if (k < 63) {
                return Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState();
            }
            if (k < 78) {
                return Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState();
            }
            return Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
        }
        if (y < 0) {
            if (k < 30) {
                return Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
            }
            if (k < 55) {
                return Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState();
            }
            if (k < 70) {
                return Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState();
            }
            if (k < 90) {
                return Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState();
            }
            return Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState();
        }
        // 浅层：煤为主
        if (k < 40) {
            return Blocks.COAL_ORE.defaultBlockState();
        }
        if (k < 70) {
            return Blocks.IRON_ORE.defaultBlockState();
        }
        if (k < 90) {
            return Blocks.COPPER_ORE.defaultBlockState();
        }
        return Blocks.GOLD_ORE.defaultBlockState();
    }

    // ---------------- 噪声 ----------------

    /** 3D 值噪声（三线性插值 + smoothstep），跨区块一致 */
    private static double noise3(int x, int y, int z, double scale, long salt) {
        double fx = x * scale;
        double fy = y * scale;
        double fz = z * scale;
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        int iz = (int) Math.floor(fz);
        double tx = smooth(fx - ix);
        double ty = smooth(fy - iy);
        double tz = smooth(fz - iz);

        double v000 = unit(hash3(ix, iy, iz, salt));
        double v100 = unit(hash3(ix + 1, iy, iz, salt));
        double v010 = unit(hash3(ix, iy + 1, iz, salt));
        double v110 = unit(hash3(ix + 1, iy + 1, iz, salt));
        double v001 = unit(hash3(ix, iy, iz + 1, salt));
        double v101 = unit(hash3(ix + 1, iy, iz + 1, salt));
        double v011 = unit(hash3(ix, iy + 1, iz + 1, salt));
        double v111 = unit(hash3(ix + 1, iy + 1, iz + 1, salt));

        double v00 = v000 + (v100 - v000) * tx;
        double v10 = v010 + (v110 - v010) * tx;
        double v01 = v001 + (v101 - v001) * tx;
        double v11 = v011 + (v111 - v011) * tx;
        double v0 = v00 + (v10 - v00) * ty;
        double v1 = v01 + (v11 - v01) * ty;
        return v0 + (v1 - v0) * tz;
    }

    private static double smooth(double t) {
        return t * t * (3.0D - 2.0D * t);
    }

    /** 64 位哈希 → 0..1 */
    private static double unit(long h) {
        return (double) (h >>> 11) * 0x1.0p-53;
    }

    static long hash(int a, int b, long salt) {
        long v = a * 0x1F1F1F1FL + b * 0x9E3779B1L + salt
                + RadiationChunkGenerator.currentRound() * 0x9E3779B97F4A7C15L;
        v ^= v >>> 33;
        v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33;
        v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return v;
    }

    static long hash3(int x, int y, int z, long salt) {
        long v = x * 0x1F1F1F1FL + y * 0x85EBCA6BL + z * 0xC2B2AE3DL + salt
                + RadiationChunkGenerator.currentRound() * 0x27D4EB2F165667C5L;
        v ^= v >>> 33;
        v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33;
        v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return v;
    }
}
