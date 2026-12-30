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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * 九尾铁砧在村里刷新：
 * 玩家进村后（每 200 tick 检查一次），96 格内还没有九尾铁砧，就在身边找块空地立一只。
 * 已放过的位置记在存档的 SavedData 里，跨会话也记得，一个村子只立一只。
 */
public final class JiuweiAnvilSpawner {

    private static final double ONE_PER_VILLAGE = 96.0D;
    private static final int MAX_ATTEMPTS = 16;

    private JiuweiAnvilSpawner() {}

    public static void tick(ServerLevel level) {
        if (level.getGameTime() % 100L != 0L) {
            return;
        }
        if (level.dimension() != Level.OVERWORLD) {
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
            BlockPos spot = placeNear(level, player);
            if (spot == null) {
                continue;
            }
            player.displayClientMessage(Component.literal(
                            "村子里立起了一只九尾铁砧（发光描边，右键开锻造台，谁也挖不走）")
                    .withStyle(ChatFormatting.LIGHT_PURPLE), false);
            com.mojang.logging.LogUtils.getLogger().info("[九尾铁砧] 村庄刷新 ({}, {}, {})",
                    spot.getX(), spot.getY(), spot.getZ());
        }
    }

    /** 直接在玩家身边立一只铁砧，并把位置记进存档（自检也走这里） */
    public static BlockPos placeNear(ServerLevel level, ServerPlayer player) {
        BlockPos spot = findSpot(level, player);
        if (spot == null) {
            return null;
        }
        level.setBlockAndUpdate(spot, JiuweiMod.JIUWEI_ANVIL.get().defaultBlockState());
        Placed.get(level).add(spot);
        return spot;
    }

    /** 在玩家周围 4~10 格找一块有地面的空地 */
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

    /** 存档里记着已经放过铁砧的位置 */
    public static final class Placed extends SavedData {

        private static final String NAME = "jiuwei_anvil_spots";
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

        public int size() {
            return spots.size();
        }
    }
}
