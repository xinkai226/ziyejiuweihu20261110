package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * 紫色信标（辐射信标）在村里刷新：每个村子一只，摆在村子中心附近。
 *
 * <p>做法和九尾铁砧那套保持一致：玩家进村时（每 100 tick 查一次）判定 {@code isVillage}，
 * 128 格内已经有信标就跳过；没有就先找村里的钟（村庄的集合点，基本就是中心），
 * 在钟旁边找一块能站的空地立信标；找不到钟就退回到玩家附近 4~10 格的空地。
 *
 * <p>放过的位置记在这张地图存档的 SavedData 里，跨会话也记得，一个村子只会有一只。
 */
public final class RadiationBeaconVillageSpawner {

    /** 一个村子只放一只：128 格内已有就跳过 */
    private static final double ONE_PER_VILLAGE = 128.0D;
    /** 找钟的范围：先近后远 */
    private static final int BELL_RADIUS_NEAR = 24;
    private static final int BELL_RADIUS_FAR = 48;
    private static final int MAX_ATTEMPTS = 16;

    private RadiationBeaconVillageSpawner() {}

    public static void tick(ServerLevel level) {
        if (level.getGameTime() % 100L != 0L) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (!level.isVillage(player.blockPosition())) {
                continue;
            }
            Placed data = Placed.get(level);
            if (data.anyWithin(player.blockPosition(), ONE_PER_VILLAGE)) {
                continue;
            }
            BlockPos spot = placeInVillage(level, player);
            if (spot == null) {
                continue;
            }
            player.displayClientMessage(Component.literal("村子中心立起了紫色信标")
                    .withStyle(ChatFormatting.LIGHT_PURPLE), true);
            com.mojang.logging.LogUtils.getLogger().info("[辐射信标] 村庄刷新 ({}, {}, {}) 玩家={}",
                    spot.getX(), spot.getY(), spot.getZ(), player.getScoreboardName());
        }
    }

    /** 放一只信标并记进存档；先找钟，找不到再退回玩家身边（自检也走这里） */
    public static BlockPos placeInVillage(ServerLevel level, ServerPlayer player) {
        BlockPos bell = findBell(level, player.blockPosition(), BELL_RADIUS_NEAR);
        if (bell == null) {
            bell = findBell(level, player.blockPosition(), BELL_RADIUS_FAR);
        }
        BlockPos spot = null;
        if (bell != null) {
            spot = standSpot(level, bell);
        }
        if (spot == null) {
            spot = findSpot(level, player);
        }
        if (spot == null) {
            return null;
        }
        level.setBlockAndUpdate(spot, JiuweiMod.RADIATION_BEACON.get().defaultBlockState());
        Placed.get(level).add(spot);
        return spot;
    }

    /** 在给定范围内找最近的一口钟（村庄集合点，基本就是村子中心） */
    private static BlockPos findBell(ServerLevel level, BlockPos center, int radius) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -8; dy <= 12; dy++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (level.getBlockState(cursor).is(Blocks.BELL)) {
                        double d = center.distSqr(cursor);
                        if (d < bestSq) {
                            bestSq = d;
                            best = cursor.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    /** 在钟周围 1~4 格找一块有地面的空地（和钟的高差不超过 4 格） */
    private static BlockPos standSpot(ServerLevel level, BlockPos around) {
        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int x = around.getX() + dx;
                    int z = around.getZ() + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    if (Math.abs(y - around.getY()) > 4) {
                        continue;
                    }
                    BlockPos spot = new BlockPos(x, y, z);
                    if (level.isEmptyBlock(spot) && level.isEmptyBlock(spot.above())
                            && !level.isEmptyBlock(spot.below())) {
                        return spot;
                    }
                }
            }
        }
        return null;
    }

    /** 没找到钟时的兜底：玩家周围 4~10 格找一块有地面的空地 */
    private static BlockPos findSpot(ServerLevel level, ServerPlayer player) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double dist = 4.0D + level.random.nextDouble() * 6.0D;
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos spot = new BlockPos(x, y, z);
            if (level.isEmptyBlock(spot) && level.isEmptyBlock(spot.above())
                    && !level.isEmptyBlock(spot.below())) {
                return spot;
            }
        }
        return null;
    }

    /** 存档里记着已经放过的信标位置（每张地图一份） */
    public static final class Placed extends SavedData {

        private static final String NAME = "jiuwei_rad_beacon_spots";
        private final List<BlockPos> spots = new ArrayList<>();

        public static Placed get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Placed::load, Placed::new, NAME);
        }

        public static Placed load(CompoundTag tag) {
            Placed data = new Placed();
            ListTag list = tag.getList("spots", Tag.TAG_INT_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                int[] arr = ((IntArrayTag) list.get(i)).getAsIntArray();
                if (arr.length == 3) {
                    data.spots.add(new BlockPos(arr[0], arr[1], arr[2]));
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (BlockPos pos : spots) {
                list.add(new IntArrayTag(new int[]{pos.getX(), pos.getY(), pos.getZ()}));
            }
            tag.put("spots", list);
            return tag;
        }

        public void add(BlockPos pos) {
            spots.add(pos);
            setDirty();
        }

        public boolean anyWithin(BlockPos center, double radius) {
            double r2 = radius * radius;
            for (BlockPos pos : spots) {
                if (pos.distSqr(center) <= r2) {
                    return true;
                }
            }
            return false;
        }
    }
}
