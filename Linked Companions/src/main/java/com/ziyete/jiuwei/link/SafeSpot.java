package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.worldgen.RadZoneData;
import com.ziyete.jiuwei.worldgen.RadiationChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 掉虚空的自救落点（0.6.53）。
 *
 * <p>只给自制维度（{@code jiuwei:radiation_zone}）用：那里掉出世界不直接死，按倒地自救处理，
 * 但必须先把人抬回来，否则会在虚空里"倒地 → 复活 → 又掉下去"死循环。
 *
 * <p>落点口径（玩家定的）：取**最后一个落脚点**——玩家掉下去基本就是刚走的那条路，
 * 抬回原地比扔回出生点/最高地面更合理。没有记录才退回世界出生点。
 *
 * <p>其他维度（主世界 / 下界 / 末地 / 别的模组维度）：掉虚空照旧生命归零、不走倒地，
 * 走原版重生——所以这个方法只会在自制维度被调用。
 */
public final class SafeSpot {

    /** 最后一次站在实体方块上的位置 */
    private static final String TAG_DIM = "jiuwei:safe_dim";
    private static final String TAG_X = "jiuwei:safe_x";
    private static final String TAG_Y = "jiuwei:safe_y";
    private static final String TAG_Z = "jiuwei:safe_z";
    /** 记录节流：每 20 tick 看一次 */
    private static final int TRACK_GAP = 20;
    private static final String TAG_TRACKED_AT = "jiuwei:safe_tracked";
    /** 抬回来之后的保护时长（tick）：3 秒，免得刚落回地面又被怪/环境打死 */
    private static final int GUARD_TICKS = 60;

    /** 自制维度：只有这一个维度里的虚空算"可自救" */
    private static final String OWN_DIM = "radiation_zone";

    private SafeSpot() {
    }

    /** 是不是模组自制维度（目前只有 jiuwei:radiation_zone） */
    public static boolean isOwnDimension(ServerPlayer player) {
        return player != null && player.level() != null
                && player.level().dimension().location().getNamespace().equals("jiuwei")
                && player.level().dimension().location().getPath().equals(OWN_DIM);
    }

    /** 每 tick 调；内部自己节流，只在真正站在方块上时才记 */
    public static void track(ServerPlayer player) {
        long now = player.level().getGameTime();
        CompoundTag d = player.getPersistentData();
        long last = d.getLong(TAG_TRACKED_AT);
        if (now - last < TRACK_GAP) {
            return;
        }
        d.putLong(TAG_TRACKED_AT, now);
        if (!player.onGround() || player.isPassenger() || player.isInWater()
                || player.isSpectator() || Downed.isDowned(player)) {
            return;
        }
        // 别把"贴着世界底部"的位置记成安全点，那已经在虚空边上了
        if (player.getY() < player.level().getMinBuildHeight() + 16) {
            return;
        }
        BlockPos below = player.blockPosition().below();
        if (player.level().getBlockState(below).isAir()) {
            return;
        }
        d.putString(TAG_DIM, player.level().dimension().location().toString());
        d.putDouble(TAG_X, player.getX());
        d.putDouble(TAG_Y, player.getY());
        d.putDouble(TAG_Z, player.getZ());
    }

    /**
     * 把人从虚空里抬回最后一个落脚点。
     *
     * @return true = 已经抬回来了（调用方可以放心让他进倒地）
     */
    public static boolean rescue(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel)) {
            return false;
        }
        CompoundTag d = player.getPersistentData();
        double fromY = player.getY();
        String dim = d.getString(TAG_DIM);
        double x = d.getDouble(TAG_X);
        double z = d.getDouble(TAG_Z);
        ServerLevel here = (ServerLevel) player.level();
        ServerLevel target = null;
        if (!dim.isEmpty()) {
            try {
                ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION,
                        new ResourceLocation(dim));
                target = player.server.getLevel(key);
            } catch (Exception ignored) {
            }
        }
        if (target != here) {
            // 记录不在这张图（典型的：人刚从主世界进辐射区，还没在辐射区站过就掉下去了）：
            // 就地用他现在掉下去的 x/z，在"当前这张图"里找有方块的地方 —— 不跨维度把人扔回主世界。
            target = here;
            x = player.getX();
            z = player.getZ();
        }
        int gx = net.minecraft.util.Mth.floor(x);
        int gz = net.minecraft.util.Mth.floor(z);
        // 记录点离人太远（比如记录还留在上一轮的地图上）就改走他自己脚下这一列
        if (Math.abs(gx - net.minecraft.util.Mth.floor(player.getX())) > 256
                || Math.abs(gz - net.minecraft.util.Mth.floor(player.getZ())) > 256) {
            gx = net.minecraft.util.Mth.floor(player.getX());
            gz = net.minecraft.util.Mth.floor(player.getZ());
        }
        // 落点必须"脚下真有方块"：先把这一列所在区块加载好（没加载时 heightmap 是假的），
        // 再在这一列找站得住的 y；那列被拆空/本来就在平台外时，在附近找最近的一列
        ensureChunk(target, gx, gz);
        int gy = standY(target, gx, gz);
        if (gy == Integer.MIN_VALUE) {
            int[] near = nearestGround(target, gx, gz, 8);
            if (near != null) {
                gx = near[0];
                gz = near[1];
                gy = near[2];
            }
        }
        if (gy == Integer.MIN_VALUE) {
            // 附近也全是空的（典型：人是被扔到地图外才掉下去的）：自制维度就找一条街区街道落脚，
            // 街面固定 Y64，站 Y65 —— 比"随便扫一列方块"稳，也不会把人扔到地图外的散块上。
            // 其它维度退回世界出生点。
            int fx;
            int fz;
            int fy;
            if (isOwnDimension(player)) {
                int[] street = streetSpot(here);
                if (street != null) {
                    fx = street[0];
                    fz = street[1];
                    fy = street[2];
                } else {
                    fx = (int) Math.floor(com.ziyete.jiuwei.command.JiuweiCommands.radSpawnX());
                    fz = (int) Math.floor(com.ziyete.jiuwei.command.JiuweiCommands.radSpawnZ());
                    ensureChunk(here, fx, fz);
                    fy = standY(here, fx, fz);
                    if (fy == Integer.MIN_VALUE) {
                        fy = (int) com.ziyete.jiuwei.command.JiuweiCommands.RAD_SPAWN_Y;
                    }
                }
            } else {
                BlockPos sp = here.getSharedSpawnPos();
                fx = sp.getX();
                fz = sp.getZ();
                ensureChunk(here, fx, fz);
                fy = standY(here, fx, fz);
                if (fy == Integer.MIN_VALUE) {
                    fy = sp.getY() + 1;
                }
            }
            target = here;
            gx = fx;
            gz = fz;
            gy = fy;
        }
        player.teleportTo(target, gx + 0.5D, gy + 0.1D, gz + 0.5D, player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,
                GUARD_TICKS, 2, false, false));
        player.displayClientMessage(net.minecraft.network.chat.Component
                .literal("被拽回了最后一个落脚点 · 3 秒保护")
                .withStyle(net.minecraft.ChatFormatting.AQUA), true);
        com.mojang.logging.LogUtils.getLogger().info(
                "[虚空自救] 抬回落脚点 维度={} 坐标=({}, {}, {}) 触发前y={} 记录维度={}",
                target.dimension().location(), gx, gy, gz, String.format("%.1f", fromY),
                dim.isEmpty() ? "(无记录)" : dim);
        return true;
    }

    /** 确认这一列所在的区块已经加载（远处没加载时 heightmap 给的数是假的） */
    private static void ensureChunk(ServerLevel level, int x, int z) {
        if (!level.hasChunkAt(new BlockPos(x, level.getMinBuildHeight() + 1, z))) {
            level.getChunk(x >> 4, z >> 4);
        }
    }

    /** 这一列能不能站人：返回站立的 y，站不了返回 Integer.MIN_VALUE */
    private static int standY(ServerLevel level, int x, int z) {
        if (!level.hasChunkAt(new BlockPos(x, level.getMinBuildHeight() + 1, z))) {
            // 区块没加载就别信 heightmap（它会给一个乱七八糟的默认值，把人扔进虚空）
            return Integer.MIN_VALUE;
        }
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        // 从最高处往下扫第一处"脚下是实心、这一格不挡人"的位置。
        // 只用 isAir 判脚下会把草、火把、雪片、藤蔓这类"踩不住"的方块也算成地面，
        // 人一落地又继续掉下去 —— 所以这里要求脚下是真有碰撞的实心方块（Material.isSolid）。
        for (int y = maxY; y > minY; y--) {
            BlockPos standPos = new BlockPos(x, y, z);
            BlockPos footPos = new BlockPos(x, y - 1, z);
            BlockState stand = level.getBlockState(standPos);
            BlockState foot = level.getBlockState(footPos);
            if (!stand.isCollisionShapeFullBlock(level, standPos)
                    && foot.isCollisionShapeFullBlock(level, footPos)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * 在这张图里找一条"街道"，返回 {x, z, 站立的 y}。
     *
     * <p>辐射区是固定街区网格：每 32 格一个 cell，cell 内前 8 格是街道，街面方块固定在 Y64，
     * 所以站立的 y 就是 65。掉出地图外找不回来时用它兜底 —— 比"随便扫一列方块"稳得多。
     * 返回 null 表示这次没找到（理论上不会，除非街区整体没铺）。
     */
    private static int[] streetSpot(ServerLevel level) {
        int ox;
        int oz;
        try {
            RadZoneData data = RadZoneData.get(level);
            RadiationChunkGenerator.setRound(data.round);
            ox = RadiationChunkGenerator.originX();
            oz = RadiationChunkGenerator.originZ();
        } catch (Throwable t) {
            return null;
        }
        java.util.Random rnd = new java.util.Random(level.getGameTime() + level.random.nextLong());
        for (int i = 0; i < 48; i++) {
            int lx = -324 + rnd.nextInt(648);
            int lz = -324 + rnd.nextInt(648);
            // 必须落在街道上（cell 内前 8 格），否则可能落在楼里
            if (Math.floorMod(lx, 32) >= 8 && Math.floorMod(lz, 32) >= 8) {
                continue;
            }
            int x = ox + lx;
            int z = oz + lz;
            ensureChunk(level, x, z);
            BlockPos floorPos = new BlockPos(x, 64, z);
            if (level.getBlockState(floorPos).isCollisionShapeFullBlock(level, floorPos)) {
                return new int[]{x, z, 65};
            }
        }
        return null;
    }

    /** 在 (cx, cz) 周围半径 r 内找最近一列"能站人"的位置，返回 {x, z, y} */
    private static int[] nearestGround(ServerLevel level, int cx, int cz, int r) {
        for (int d = 1; d <= r; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != d) {
                        continue;
                    }
                    int x = cx + dx;
                    int z = cz + dz;
                    int y = standY(level, x, z);
                    if (y != Integer.MIN_VALUE) {
                        return new int[]{x, z, y};
                    }
                }
            }
        }
        return null;
    }

    /** 下线清掉记录，免得下次拿旧坐标（换世界时也会清） */
    public static void forget(ServerPlayer player) {
        CompoundTag d = player.getPersistentData();
        d.remove(TAG_DIM);
        d.remove(TAG_X);
        d.remove(TAG_Y);
        d.remove(TAG_Z);
        d.remove(TAG_TRACKED_AT);
    }
}
