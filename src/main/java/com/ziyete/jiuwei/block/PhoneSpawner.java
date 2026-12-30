package com.ziyete.jiuwei.block;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.economy.GroundRules;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * 话机的刷新规则（0.4.187 起按"300 格范围"算总账）：
 *
 * 1. 固定生成（出生/村庄）：新玩家第一次进图，在他附近 12~40 格铺 3 台；
 *    进村庄时（这片村还没做过保底）就地补 3 台。
 * 2. 随机补货：每 60 秒查一次，300 格内不足 8 台就补 1 台，补在 80~280 格环带；
 *    到 8 台就停，不再刷新。
 * 3. 上限：任意位置 **300 格内最多 8 台**（固定生成 + 随机补货一起算）。
 * 4. 接单用掉的话机会从记录里除名，所以 8-1=7 时，下一次 60 秒检查就会补一台回来。
 * 5. 旧存档是按老的"64 格 3 台"铺的，密度远高于新规则：tick 里会顺手把 300 格内超编的部分收掉
 *    （已加载区块直接变成空气，未加载的只从记录里除名，不碰方块）。
 * 只统计"模组自己刷出来的话机"，玩家自己摆的不算（也不影响上限）。
 */
public final class PhoneSpawner {

    private static final Logger LOG = LogUtils.getLogger();

    /** 密度统计半径：300 格内的总数算一台账 */
    private static final double NEAR = 300.0D;
    /** 300 格内最多几台（固定生成 + 随机补货合计） */
    private static final int MAX_NEAR = 8;
    /** 密度补货间隔：60 秒 */
    private static final int TOPUP_TICKS = 1200;
    /** 村庄保底检查间隔：5 秒 */
    private static final int VILLAGE_CHECK = 100;
    /** 新世界 / 新玩家第一次进来时先铺几台 */
    private static final int FIRST_BATCH = 3;
    private static final String TAG_FIRST = "jiuwei:phone_first";
    /** 首次铺机用的距离（近一点，出生就能看到） */
    private static final double FIRST_MIN = 12.0D;
    private static final double FIRST_MAX = 40.0D;
    /** 村庄保底一次补几台 */
    private static final int VILLAGE_BATCH = 3;
    /** 补货落点离玩家的距离范围 */
    private static final double BAND_MIN = 80.0D;
    private static final double BAND_MAX = 280.0D;

    private PhoneSpawner() {}

    public static void tick(ServerLevel level) {
        long time = level.getGameTime();
        if (time % VILLAGE_CHECK != 0L) {
            return;
        }
        Placed data = Placed.get(level);

        // 〇、新世界 / 第一次进这张图的玩家：先在他周围铺 3 台，别让人干等两分钟
        for (ServerPlayer player : level.players()) {
            if (player.getPersistentData().getBoolean(TAG_FIRST)) {
                continue;
            }
            player.getPersistentData().putBoolean(TAG_FIRST, true);
            int made = 0;
            for (int i = 0; i < FIRST_BATCH; i++) {
                if (data.countWithin(player.blockPosition(), NEAR) >= MAX_NEAR) {
                    break;
                }
                if (placeNear(level, player, FIRST_MIN, FIRST_MAX, data) != null) {
                    made++;
                }
            }
            if (made > 0) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "附近铺了 " + made + " 台话机（右键接单）"), false);
                LOG.info("[phone] 首次铺机 {} 台 玩家={} 位置={}", made, player.getScoreboardName(),
                        player.blockPosition());
            }
        }

        // 一、结构保底：进村就地补 2 台
        for (ServerPlayer player : level.players()) {
            BlockPos at = player.blockPosition();
            if (!level.isVillage(at) || data.villageDone(at)) {
                continue;
            }
            data.markVillage(at);
            int made = 0;
            for (int i = 0; i < VILLAGE_BATCH; i++) {
                if (data.countWithin(at, NEAR) >= MAX_NEAR) {
                    break;
                }
                if (placeNear(level, player, BAND_MIN, BAND_MAX, data) != null) {
                    made++;
                }
            }
            if (made > 0) {
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "村子里多了 " + made + " 台话机（右键接单）"), false);
                LOG.info("[phone] 村庄保底补货 {} 台 玩家={} 位置={}", made, player.getScoreboardName(), at);
            }
        }

        // 二、旧存档稀疏化 + 密度补货：每 60 秒一次
        if (time % TOPUP_TICKS != 0L) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            trim(level, player, data);
        }
        for (ServerPlayer player : level.players()) {
            BlockPos at = player.blockPosition();
            int have = data.countWithin(at, NEAR);
            if (have >= MAX_NEAR) {
                continue;
            }
            BlockPos spot = placeNear(level, player, BAND_MIN, BAND_MAX, data);
            if (spot != null) {
                LOG.info("[phone] 密度补货 -> BlockPos{},{},{} 附近 {} 台", spot.getX(), spot.getY(), spot.getZ(), have);
            }
        }
    }

    /** 在玩家周围环带找一块空地放一台话机，并把坐标记进存档 */
    public static BlockPos placeNear(ServerLevel level, ServerPlayer player, double min, double max, Placed data) {
        BlockPos spot = findSpot(level, player, min, max);
        if (spot == null) {
            return null;
        }
        Direction facing = Direction.fromYRot(player.getYRot()).getOpposite();
        BlockState state = JiuweiMod.PHONE.get().defaultBlockState()
                .setValue(PhoneBlock.FACING, facing)
                .setValue(PhoneBlock.WALL, false);
        level.setBlockAndUpdate(spot, state);
        data.add(spot);
        syncAll(level);
        level.playSound(null, spot, net.minecraft.sounds.SoundEvents.WOOD_PLACE,
                net.minecraft.sounds.SoundSource.BLOCKS, 0.8F, 1.1F);
        return spot;
    }

    private static BlockPos findSpot(ServerLevel level, ServerPlayer player, double min, double max) {
        BlockPos spot = scanBand(level, player, min, max, 24);
        if (spot != null) {
            return spot;
        }
        // 兜底：环带里全是树冠/水面时，退到玩家近处 6~16 格再扫一遍
        return scanBand(level, player, 40.0D, 90.0D, 24);
    }

    /**
     * 环带里找一个能摆话机的格。
     *
     * 主世界 / 末地：getHeight 取地表，再看「本格没碰撞没水、脚下有碰撞、脚下不是水」（老规则）。
     * 下界 / 模组维度：getHeight 会返回基岩天花板，改成 GroundRules.spaceAt 在玩家高度附近
     * 上下扫列，要求脚下实心、脚位头顶可通行、水平四向至少两向开阔——点不会被墙包死。
     */
    private static BlockPos scanBand(ServerLevel level, ServerPlayer player, double min, double max, int attempts) {
        boolean surface = GroundRules.surfaceRule(level);
        for (int attempt = 0; attempt < attempts; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double dist = min + level.random.nextDouble() * (max - min);
            int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            level.getChunk(x >> 4, z >> 4);
            if (!surface) {
                int sy = GroundRules.spaceAt(level, x, z, player.getBlockY());
                if (sy >= level.getMinBuildHeight()) {
                    // 空气空间规则已经查过"站得住 + 四周通透"，直接收
                    return new BlockPos(x, sy, z);
                }
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos spot = new BlockPos(x, y, z);
            BlockState here = level.getBlockState(spot);
            BlockState below = level.getBlockState(spot.below());
            if (here.getCollisionShape(level, spot).isEmpty()
                    && here.getFluidState().isEmpty()
                    && !below.getCollisionShape(level, spot.below()).isEmpty()
                    && below.getFluidState().isEmpty()) {
                return spot;
            }
        }
        return null;
    }

    /**
     * 300 格内超过 MAX_NEAR 的旧话机收掉。
     * 已加载区块直接把方块换成空气；没加载的只从记录里除名（不为了收一台机器去强加载区块）。
     * 只动模组自己刷出来的（玩家手动摆的不在记录里，收不到）。
     */
    private static void trim(ServerLevel level, ServerPlayer player, Placed data) {
        BlockPos at = player.blockPosition();
        int have = data.countWithin(at, NEAR);
        if (have <= MAX_NEAR) {
            return;
        }
        java.util.List<BlockPos> near = new java.util.ArrayList<>();
        for (BlockPos pos : data.all()) {
            if (pos.distSqr(at) <= NEAR * NEAR) {
                near.add(pos);
            }
        }
        near.sort((a, b) -> Double.compare(b.distSqr(at), a.distSqr(at)));   // 远的先收，近处留够 8 台
        int before = have;
        for (BlockPos pos : near) {
            if (have <= MAX_NEAR) {
                break;
            }
            if (level.isLoaded(pos) && level.getBlockState(pos).is(JiuweiMod.PHONE.get())) {
                level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            data.remove(pos);
            have--;
        }
        if (have < before) {
            syncAll(level);
            LOG.info("[phone] 稀疏化：{} 附近收到 {} 台（现有 {} 台）", at, before - have, have);
        }
    }

    /** 话机被接单用掉之后，从记录里除名（这样密度会掉下来，过一会儿补新的） */
    public static void forget(ServerLevel level, BlockPos pos) {
        Placed.get(level).remove(pos);
        syncAll(level);
    }

    /** 把一个维度的全部话机坐标推给该维度里的每位玩家（旅行地图用） */
    public static void syncTo(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        com.ziyete.jiuwei.network.JiuweiNetwork.sendPhoneWaypoints(player,
                level.dimension().location().toString(), Placed.get(level).all());
    }

    private static void syncAll(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            syncTo(player);
        }
    }

    /** 自测/调试用：拿记录里第一台话机的坐标 */
    public static BlockPos firstSpot(ServerLevel level) {
        return Placed.get(level).first();
    }

    /** 存档：模组刷过的话机坐标 + 做过村庄保底的坐标 */
    public static final class Placed extends SavedData {

        private static final String NAME = "jiuwei_phone_spots";
        private final List<BlockPos> spots = new ArrayList<>();
        private final List<BlockPos> villages = new ArrayList<>();

        public static Placed get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Placed::load, Placed::new, NAME);
        }

        public static Placed load(CompoundTag tag) {
            Placed data = new Placed();
            readInto(tag, "spots", data.spots);
            readInto(tag, "villages", data.villages);
            return data;
        }

        private static void readInto(CompoundTag tag, String key, List<BlockPos> out) {
            ListTag list = tag.getList(key, Tag.TAG_INT_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                int[] arr = ((IntArrayTag) list.get(i)).getAsIntArray();
                if (arr.length == 3) {
                    out.add(new BlockPos(arr[0], arr[1], arr[2]));
                }
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.put("spots", writeList(spots));
            tag.put("villages", writeList(villages));
            return tag;
        }

        private static ListTag writeList(List<BlockPos> list) {
            ListTag out = new ListTag();
            for (BlockPos pos : list) {
                out.add(new IntArrayTag(new int[]{pos.getX(), pos.getY(), pos.getZ()}));
            }
            return out;
        }

        public void add(BlockPos pos) {
            spots.add(pos);
            setDirty();
        }

        public void remove(BlockPos pos) {
            if (spots.remove(pos)) {
                setDirty();
            }
        }

        public java.util.List<BlockPos> all() {
            return new java.util.ArrayList<>(spots);
        }

        public BlockPos first() {
            return spots.isEmpty() ? null : spots.get(0);
        }

        public int countWithin(BlockPos center, double radius) {            double r2 = radius * radius;
            int n = 0;
            for (BlockPos pos : spots) {
                if (pos.distSqr(center) <= r2) {
                    n++;
                }
            }
            return n;
        }

        public boolean villageDone(BlockPos at) {
            for (BlockPos pos : villages) {
                if (pos.distSqr(at) <= 64.0D * 64.0D) {
                    return true;
                }
            }
            return false;
        }

        public void markVillage(BlockPos at) {
            villages.add(at);
            setDirty();
        }
    }
}
