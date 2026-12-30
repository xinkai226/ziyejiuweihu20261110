package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.FrostwolfEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 霜风狼跟着主人走（0.6.51 新增，照九尾 {@link FoxFollow} 那一套）。
 *
 * <p>以前狼只靠 {@code FollowOwnerGoal}：寻路成功才动，被墙隔开 / 卡水里 / 玩家飞起来就原地站着，
 * 距离越拉越远；玩家换维度它就留在旧维度 —— 玩家看到的就是"狼丢了，既没回来也没判死"。
 *
 * <p>这里按九尾口径补上：
 * <ol>
 *   <li>每 tick 轻判：换维度、或单 tick 位移 &gt;10 格（/tp、载具、空投）→ 当场搬过来；</li>
 *   <li>离群 &gt;110 格 → 搬；</li>
 *   <li>跨维度不用 changeDimension，走"存档 → 目标维度重建 → 强写 → 成功后再删旧体"；</li>
 *   <li>搬完 4 秒做到达校验，连续两次没到就按玩家存档快照重建一只；</li>
 *   <li>坐标锚点 + 整份实体 NBT 快照写进玩家存档：狼所在区块卸载了，按锚点把区块读回来再找；</li>
 *   <li>玩家跳伞落几百格时陪着一起飘（关重力贴身边），落地恢复。</li>
 * </ol>
 */
public final class WolfFollow {

    /** 单 tick 位移超过 10 格就当成传送（鞘翅最快约 2.5 格/tick，不会误判） */
    private static final double TELEPORT_JUMP_SQR = 100.0D;

    /** 附近直接搜的范围（不依赖实体表 UUID 索引） */
    private static final double NEAR_SEARCH = 512.0D;

    /** 真正离群（&gt;110 格）才搬：狼会自己冲出去打怪 / 放大招，阈值小了会被误搬 */
    private static final double FAR_AWAY_SQR = 110.0D * 110.0D;

    /** "陪飞"只在真的离地很高时启用（跳伞 / 空投），跑跳一律不算 */
    private static final double AIR_MIN_ABOVE_GROUND = 30.0D;

    private static final String TAG_LAST_DIM = "jiuwei:wolf_last_dim";
    private static final String TAG_LAST_X = "jiuwei:wolf_last_x";
    private static final String TAG_LAST_Y = "jiuwei:wolf_last_y";
    private static final String TAG_LAST_Z = "jiuwei:wolf_last_z";
    private static final String TAG_SNAP_HEALTH = "jiuwei:wolf_snap_health";
    private static final String TAG_SNAP_NAME = "jiuwei:wolf_snap_name";
    /** 整份实体 NBT：重建时用它，别的模组挂在狼身上的数据、项圈、状态都能带回来 */
    private static final String TAG_SNAP_NBT = "jiuwei:wolf_snap_nbt";
    /** 到达校验：什么时候查、连续失败几次 */
    private static final String TAG_CHECK_AT = "jiuwei:wolf_check_at";

    /** 每个玩家上一 tick 的位置，用来抓"传送"这一瞬间 */
    private static final Map<UUID, Track> TRACKS = new ConcurrentHashMap<>();

    /** 绑定 UUID → 最近一次摸到的那只狼（实体刚搬进新位置的下一 tick 前，按 UUID 查不到） */
    private static final Map<UUID, FrostwolfEntity> LIVE = new ConcurrentHashMap<>();

    /** 到达校验连续失败次数（只放内存，玩家下线即清） */
    private static final Map<UUID, Integer> ARRIVE_FAILS = new ConcurrentHashMap<>();

    /** 正被"陪飞"关着重力的狼：只清自己设的这一份 */
    private static final java.util.Set<UUID> AIR_TETHER = ConcurrentHashMap.newKeySet();

    /** 最近一次跨维度重建的时刻（毫秒）：重建瞬间实体表是空的，消失判定要避开这段时间 */
    private static volatile long LAST_TRANSFER_NOW = 0L;

    /** 跨维度搬运刚发生过（10 秒内）：此时"绑定的狼不在世界里"只是搬家途中的假象 */
    public static boolean justTransferred() {
        return System.currentTimeMillis() - LAST_TRANSFER_NOW < 10000L;
    }

    private WolfFollow() {}

    private static final class Track {
        private ResourceKey<Level> dim;
        private double x;
        private double y;
        private double z;
    }

    /** 每 tick 调一次（很轻：一次表查 + 距离比较） */
    public static void onPlayerTick(ServerPlayer player) {
        // 现在上场的不是霜风狼：不搬、不拴
        if (!Companions.isWolf(player) || !FrostwolfLink.hasBound(player)) {
            if (DBG && player.tickCount % 200 == 0) {
                dbg("每 tick 探针早退 isWolf={} hasBound={}", Companions.isWolf(player),
                        FrostwolfLink.hasBound(player));
            }
            TRACKS.remove(player.getUUID());
            return;
        }
        UUID bound = boundUUID(player);
        if (bound == null) {
            TRACKS.remove(player.getUUID());
            return;
        }
        ResourceKey<Level> dim = player.level().dimension();
        Track track = TRACKS.get(player.getUUID());
        if (track == null) {
            track = new Track();
            track.dim = dim;
            track.x = player.getX();
            track.y = player.getY();
            track.z = player.getZ();
            TRACKS.put(player.getUUID(), track);
            // 刚恢复绑定（重登、换维度后第一次 tick）时，狼可能还留在别的维度，直接搬过来
            FrostwolfEntity seed = findWolf(player, bound);
            if (seed != null && seed.isAlive()) {
                if (seed.level() != player.level()) {
                    pull(player, true);
                }
            } else {
                markCheck(player);
            }
            return;
        }
        double dx = player.getX() - track.x;
        double dy = player.getY() - track.y;
        double dz = player.getZ() - track.z;
        boolean crossedDimension = !dim.equals(track.dim);
        boolean jumped = dx * dx + dy * dy + dz * dz > TELEPORT_JUMP_SQR;

        track.dim = dim;
        track.x = player.getX();
        track.y = player.getY();
        track.z = player.getZ();

        if (crossedDimension || jumped) {
            pull(player, true);
        }
        tetherAirborne(player);
    }

    /** 空中跟随：玩家跳伞 / 空投下落时狼"陪着一起落"（关重力贴身边，落地恢复） */
    private static void tetherAirborne(ServerPlayer player) {
        UUID bound = boundUUID(player);
        if (bound == null) {
            return;
        }
        FrostwolfEntity wolf = findWolf(player, bound);
        if (wolf == null || !wolf.isAlive() || wolf.level() != player.level()) {
            AIR_TETHER.remove(bound);
            return;
        }
        if (!skyborne(player)) {
            if (AIR_TETHER.remove(bound)) {
                wolf.setNoGravity(false);
            }
            return;
        }
        AIR_TETHER.add(bound);
        if (!wolf.isNoGravity()) {
            wolf.setNoGravity(true);
        }
        if (wolf.distanceToSqr(player) > 9.0D) {
            wolf.teleportTo(player.getX() + 1.2D, player.getY() + 0.2D, player.getZ() + 1.2D);
            wolf.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            LIVE.put(bound, wolf);
        }
    }

    /** 真的离地很高（跳伞 / 空投 / 被扔到高空）才算"陪飞"，跑跳一律不算 */
    private static boolean skyborne(ServerPlayer player) {
        if (player.onGround() || player.isInWater() || player.isPassenger() || player.onClimbable()) {
            return false;
        }
        int groundY = player.level().getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                player.getBlockX(), player.getBlockZ());
        return player.getY() - (double) groundY >= AIR_MIN_ABOVE_GROUND;
    }

    /** 诊断开关：排查"丢了没回来"时临时打开（每 40 tick 一条），稳定后关掉 */
    private static final boolean DBG = false;

    private static void dbg(String msg, Object... args) {
        if (DBG) {
            com.mojang.logging.LogUtils.getLogger().info("[霜风狼跟随] " + msg, args);
        }
    }

    /** 每 40 tick 调一次：到达校验 + 兜底（换维度、以及"已经离得很远"的漏网） */
    public static void tick(ServerPlayer player) {
        if (!Companions.isWolf(player) || !FrostwolfLink.hasBound(player)) {
            return;
        }
        UUID bound = boundUUID(player);
        if (bound == null) {
            return;
        }
        if (verifyArrival(player, bound)) {
            return;
        }
        FrostwolfEntity wolf = findWolf(player, bound);
        if (wolf == null || !wolf.isAlive()) {
            dbg("40t 摸不到狼 uuid={} 维度={}", bound, player.level().dimension().location());
            return;
        }
        dbg("40t 摸底 距离={} 格 同维度={} 停放={}", (int) Math.sqrt(wolf.distanceToSqr(player)),
                wolf.level() == player.level(), wolf.isParked());
        if (wolf.level() != player.level()) {
            pull(player, true);
            return;
        }
        if (wolf.distanceToSqr(player) > FAR_AWAY_SQR && !wolf.isParked()) {
            pull(player, false);
            return;
        }
        remember(player, wolf);
    }

    /**
     * 把绑定的霜风狼搬到主人身边。
     *
     * @param announce 是否动作栏提示一句（同一次搬运 6 秒内只提示一次）
     */
    public static boolean pull(ServerPlayer player, boolean announce) {
        UUID bound = boundUUID(player);
        if (bound == null) {
            return false;
        }
        FrostwolfEntity wolf = findWolf(player, bound);
        if (wolf == null || !wolf.isAlive()) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[霜风狼跟随] 找不到绑定的狼（UUID {}），跳过本次搬运", bound);
            return false;
        }
        if (wolf.level() == player.level()) {
            if (wolf.isPassenger()) {
                wolf.stopRiding();
            }
            if (wolf.isVehicle() && wolf.getFirstPassenger() != null) {
                wolf.getFirstPassenger().stopRiding();
            }
            wolf.setTarget(null);
            wolf.getNavigation().stop();
            wolf.setNoGravity(false);
            wolf.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            FrostwolfLink.placeNearOwner(wolf, player);
        } else if (player.level() instanceof ServerLevel target) {
            ensureLoaded(target, player.getX(), player.getZ());
            net.minecraft.world.phys.Vec3 ahead = player.getLookAngle();
            double tx = player.getX() + ahead.x * 2.0D;
            double tz = player.getZ() + ahead.z * 2.0D;
            FrostwolfEntity fresh = moveTo(player, wolf, target, tx, player.getY(), tz, player.getYRot());
            if (fresh == null) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[霜风狼跟随] 跨维度重建未拿到实体，改为按玩家存档快照重建：wolf={} 目标={}",
                        wolf.level().dimension().location(), target.dimension().location());
                fresh = spawnFromSnapshot(player);
            }
            if (fresh == null) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[霜风狼跟随] 目标维度拒绝霜风狼进入（{}），旧体保留在 {}，下一轮再试",
                        target.dimension().location(), wolf.level().dimension().location());
                return false;
            }
            if (wolf.isAlive() && wolf.getPassengers().isEmpty()) {
                wolf.discard();
            }
            // 重建换了 UUID：绑定必须立刻改到新体，否则下一轮兜底会把它当"丢了"再补一只
            FrostwolfLink.bind(player, fresh);
            LAST_TRANSFER_NOW = System.currentTimeMillis();
            bound = fresh.getUUID();
            FrostwolfLink.placeNearOwner(fresh, player);
            fresh.setNoGravity(false);
            fresh.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[霜风狼跟随] 跨维度重建成功：落点=({}, {}, {}) uuid={}",
                    (int) fresh.getX(), (int) fresh.getY(), (int) fresh.getZ(), fresh.getUUID());
            wolf = fresh;
        } else {
            return false;
        }
        LIVE.put(bound, wolf);
        remember(player, wolf);
        markCheck(player);
        if (announce) {
            long nowMs = System.currentTimeMillis();
            Long last = ANNOUNCE.get(player.getUUID());
            if (last == null || nowMs - last > 6000L) {
                ANNOUNCE.put(player.getUUID(), nowMs);
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("霜风狼跟着过来了")
                        .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            }
        }
        return true;
    }

    /** 搬运提示去重（同一个玩家 6 秒内只提示一次） */
    private static final Map<UUID, Long> ANNOUNCE = new ConcurrentHashMap<>();

    /** 取当前缓存的绑定狼（立即要个准信的地方用；不做磁盘查找） */
    public static FrostwolfEntity peek(ServerPlayer player) {
        UUID bound = boundUUID(player);
        if (bound == null) {
            return null;
        }
        FrostwolfEntity wolf = LIVE.get(bound);
        return wolf != null && wolf.isAlive() ? wolf : null;
    }

    /** 兜底区块找回不能每 tick 跑：同一玩家 1 秒内只真的找一次 */
    private static final Map<UUID, Long> LOCATE_THROTTLE = new ConcurrentHashMap<>();
    private static final long LOCATE_INTERVAL_MS = 1000L;

    /**
     * 带节流的 {@link #locate}（给 findBound 这类高频调用方兜底用）。
     * <p>
     * 0.6.66：绑定的 UUID 在已加载实体表里查不到时，以前直接被当成"狼没了"另召一只，
     * 而狼其实躺在未加载区块的存档里 —— 每重进一次多一只（用户报"出现 4 只霜风狼"）。
     * 这里允许走"按锚点读区块找回"，但限制到每秒一次，免得每 tick 都去 getChunk。
     */
    public static FrostwolfEntity locateThrottled(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        UUID id = player.getUUID();
        long now = System.currentTimeMillis();
        long last = LOCATE_THROTTLE.getOrDefault(id, 0L);
        if (now - last < LOCATE_INTERVAL_MS) {
            return null;
        }
        LOCATE_THROTTLE.put(id, now);
        return locate(player);
    }

    /** 只查不搬（含按锚点读区块找回）：绑定的狼到底还在不在 */
    public static FrostwolfEntity locate(ServerPlayer player) {
        UUID bound = boundUUID(player);
        if (bound == null) {
            return null;
        }
        FrostwolfEntity wolf = findWolf(player, bound);
        return wolf != null && wolf.isAlive() ? wolf : null;
    }

    /** 绑定 UUID（空串按没有处理） */
    private static UUID boundUUID(ServerPlayer player) {
        String id = player.getPersistentData().getString(FrostwolfLink.TAG_UUID);
        if (id.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 找绑定的狼；实体所在区块已经卸载时，按上次记录的坐标把区块读起来再找 */
    private static FrostwolfEntity findWolf(ServerPlayer player, UUID uuid) {
        FrostwolfEntity cached = LIVE.get(uuid);
        if (cached != null) {
            if (cached.isAlive()) {
                return cached;
            }
            LIVE.remove(uuid);
        }
        // 第一种：玩家附近直接搜
        if (player.level() instanceof ServerLevel near) {
            List<FrostwolfEntity> list = near.getEntitiesOfClass(FrostwolfEntity.class,
                    player.getBoundingBox().inflate(NEAR_SEARCH),
                    f -> uuid.equals(f.getUUID()) && f.isAlive() && !f.isUltWolf());
            if (!list.isEmpty()) {
                return list.get(0);
            }
        }
        // 第二种：当前维度按 UUID 查
        Entity here = player.serverLevel().getEntity(uuid);
        if (here instanceof FrostwolfEntity wolf && wolf.isAlive() && !wolf.isUltWolf()) {
            return wolf;
        }
        // 第三种：全维度遍历（先按锚点把狼上次所在的区块读回来）
        var data = player.getPersistentData();
        String dim = data.getString(TAG_LAST_DIM);
        int lastX = (int) Math.floor(data.getDouble(TAG_LAST_X));
        int lastZ = (int) Math.floor(data.getDouble(TAG_LAST_Z));
        for (ServerLevel level : player.server.getAllLevels()) {
            if (!dim.isEmpty() && level.dimension().location().toString().equals(dim)) {
                level.getChunk(lastX >> 4, lastZ >> 4);
            }
            for (Entity e : level.getAllEntities()) {
                if (e instanceof FrostwolfEntity f && f.isAlive() && !f.isUltWolf()
                        && uuid.equals(f.getUUID())) {
                    return f;
                }
            }
        }
        // 最后一步：绑定 UUID 对不上任何实体（换维度重建、老存档残留）→ 在玩家身边认一只主人是本人的
        if (player.level() instanceof ServerLevel near2) {
            List<FrostwolfEntity> mine = near2.getEntitiesOfClass(FrostwolfEntity.class,
                    player.getBoundingBox().inflate(NEAR_SEARCH),
                    f -> f.isAlive() && !f.isUltWolf() && f.isTame()
                            && player.getUUID().equals(f.getOwnerUUID()));
            if (!mine.isEmpty()) {
                FrostwolfEntity adopted = mine.get(0);
                FrostwolfLink.bind(player, adopted);
                LIVE.put(adopted.getUUID(), adopted);
                return adopted;
            }
        }
        return null;
    }

    /** 把狼当前坐标 + 整份 NBT 快照记进玩家存档（区块卸载 / 实体真丢了都靠它） */
    public static void remember(ServerPlayer player, FrostwolfEntity wolf) {
        if (wolf == null || wolf.isUltWolf()) {
            return;
        }
        var data = player.getPersistentData();
        data.putString(TAG_LAST_DIM, wolf.level().dimension().location().toString());
        data.putDouble(TAG_LAST_X, wolf.getX());
        data.putDouble(TAG_LAST_Y, wolf.getY());
        data.putDouble(TAG_LAST_Z, wolf.getZ());
        data.putInt(TAG_SNAP_HEALTH, (int) Math.ceil(wolf.getHealth()));
        data.putString(TAG_SNAP_NAME, wolf.hasCustomName() ? wolf.getCustomName().getString() : "");
        CompoundTag snap = new CompoundTag();
        wolf.saveWithoutId(snap);
        snap.remove("Pos");
        snap.remove("Motion");
        snap.remove("Rotation");
        data.put(TAG_SNAP_NBT, snap);
    }

    /** 存档里有没有这只狼的底子（能不能重建） */
    public static boolean hasRecord(ServerPlayer player) {
        return !player.getPersistentData().getCompound(TAG_SNAP_NBT).isEmpty();
    }

    /** 搬完之后 4 秒做一次到达校验 */
    private static void markCheck(ServerPlayer player) {
        player.getPersistentData().putLong(TAG_CHECK_AT, player.level().getGameTime() + 80L);
        ARRIVE_FAILS.remove(player.getUUID());
    }

    /**
     * 到达校验：搬完之后连续两次（8 秒）都没能在玩家所在维度摸到活的狼，就：
     * 同维度只是太远 → 再搬一次；找不到 / 卡在别的维度 → 按玩家存档快照重建。
     *
     * @return true = 本次已经处理过（调用方可以提前返回）
     */
    private static boolean verifyArrival(ServerPlayer player, UUID bound) {
        var data = player.getPersistentData();
        long checkAt = data.getLong(TAG_CHECK_AT);
        if (checkAt <= 0L) {
            return false;
        }
        long now = player.level().getGameTime();
        if (now < checkAt) {
            return false;
        }
        FrostwolfEntity wolf = findWolf(player, bound);
        boolean sameLevel = wolf != null && wolf.isAlive() && wolf.level() == player.level();
        boolean ok = sameLevel && wolf.distanceTo(player) <= 64.0D;
        if (ok) {
            data.remove(TAG_CHECK_AT);
            ARRIVE_FAILS.remove(player.getUUID());
            return false;
        }
        if (sameLevel) {
            pull(player, false);
            return true;
        }
        int fails = ARRIVE_FAILS.merge(player.getUUID(), 1, Integer::sum);
        data.putLong(TAG_CHECK_AT, now + 80L);
        if (fails < 2) {
            if (wolf != null && wolf.isAlive()) {
                pull(player, false);
            }
            return true;
        }
        com.mojang.logging.LogUtils.getLogger().warn(
                "[霜风狼跟随] 到达校验连续两次没通过（找到={} 同维度={}），按玩家存档重建一只",
                wolf != null, sameLevel);
        FrostwolfEntity fresh = spawnFromSnapshot(player);
        if (fresh == null) {
            data.putLong(TAG_CHECK_AT, now + 200L);
            return true;
        }
        if (wolf != null && wolf.isAlive() && wolf.getPassengers().isEmpty()) {
            wolf.discard();
        }
        ARRIVE_FAILS.remove(player.getUUID());
        LIVE.put(fresh.getUUID(), fresh);
        remember(player, fresh);
        return true;
    }

    /**
     * 按玩家存档快照重建一只霜风狼（异常丢失的直接补回，不走复活读秒）。
     * 血量 / 名字沿用；直接 setTame + setOwnerUUID，不走 tame()，免得被"你已经有一只了"挡掉。
     */
    public static FrostwolfEntity spawnFromSnapshot(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        var data = player.getPersistentData();
        FrostwolfEntity wolf = null;
        CompoundTag snap = data.getCompound(TAG_SNAP_NBT).copy();
        if (!snap.isEmpty()) {
            snap.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getKey(JiuweiMod.FROSTWOLF.get()).toString());
            snap.remove("UUID");
            snap.remove("Pos");
            snap.remove("Motion");
            try {
                Entity loaded = net.minecraft.world.entity.EntityType
                        .loadEntityRecursive(snap, level, e -> e);
                if (loaded instanceof FrostwolfEntity f) {
                    wolf = f;
                }
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[霜风狼跟随] 按实体 NBT 还原失败，退回只还原基础属性：{}", t.toString());
            }
        }
        if (wolf == null) {
            wolf = JiuweiMod.FROSTWOLF.get().create(level);
        }
        if (wolf == null) {
            return null;
        }
        wolf.setUUID(UUID.randomUUID());
        wolf.setTame(true);
        wolf.setOwnerUUID(player.getUUID());
        wolf.setOrderedToSit(false);
        wolf.setParked(false);
        wolf.setInvisible(false);
        wolf.setNoAi(false);
        float health = data.contains(TAG_SNAP_HEALTH)
                ? Math.max(1.0F, Math.min((float) data.getInt(TAG_SNAP_HEALTH), wolf.getMaxHealth()))
                : wolf.getMaxHealth();
        wolf.setHealth(health);
        String name = data.getString(TAG_SNAP_NAME);
        if (!name.isEmpty()) {
            wolf.setCustomName(net.minecraft.network.chat.Component.literal(name));
        }
        // 0.6.66：先绑定再入世界 —— 去重钩子按"绑定 UUID"判断谁该留，
        // 绑定还指着旧 UUID 时新狼会被当成多余的那只拦掉。
        FrostwolfLink.bind(player, wolf);
        if (!addAnyWay(level, wolf)) {
            return null;
        }
        FrostwolfLink.placeNearOwner(wolf, player);
        LAST_TRANSFER_NOW = System.currentTimeMillis();
        com.mojang.logging.LogUtils.getLogger().info(
                "[霜风狼跟随] 已按玩家存档重建霜风狼：血量={} 位置=({}, {}, {})",
                (int) health, (int) wolf.getX(), (int) wolf.getY(), (int) wolf.getZ());
        return wolf;
    }

    /**
     * 跨维度搬运：存档 → 目标维度重建 → 强制写入 → 成功后再删旧体。
     * 不用 changeDimension（目标维度里若有模组拦 EntityJoinLevelEvent，旧维度已摘掉、新维度没进去 = 凭空没了）。
     */
    private static FrostwolfEntity moveTo(ServerPlayer player, FrostwolfEntity wolf, ServerLevel target,
                                          double x, double y, double z, float yRot) {
        try {
            CompoundTag tag = new CompoundTag();
            wolf.saveWithoutId(tag);
            tag.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getKey(wolf.getType()).toString());
            tag.remove("UUID");
            tag.remove("Pos");
            tag.remove("Motion");
            tag.remove("Rotation");
            Entity loaded = net.minecraft.world.entity.EntityType.loadEntityRecursive(tag, target, e -> e);
            if (!(loaded instanceof FrostwolfEntity fresh)) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[霜风狼跟随] 跨维度重建没有拿到霜风狼实体：{}",
                        loaded == null ? "null" : loaded.getClass().getName());
                return null;
            }
            fresh.setUUID(UUID.randomUUID());
            fresh.setTame(true);
            fresh.setOwnerUUID(player.getUUID());
            fresh.setParked(false);
            fresh.setInvisible(false);
            fresh.setNoAi(false);
            BlockPos pos = findStandPos(target, x, y, z);
            fresh.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, yRot, 0.0F);
            fresh.fallDistance = 0.0F;
            fresh.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            // 0.6.66：跨维度重建同样是"新 UUID"，先绑定再入世界（同一套去重口径）
            FrostwolfLink.bind(player, fresh);
            if (!addAnyWay(target, fresh)) {
                return null;
            }
            LIVE.put(fresh.getUUID(), fresh);
            return fresh;
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger()
                    .warn("[霜风狼跟随] 跨维度重建失败：{}", t.toString());
            return null;
        }
    }

    /**
     * 塞进目标维度：先走正常 addFreshEntity（经过 EntityJoinLevelEvent），
     * 被拦就直接调 PersistentEntitySectionManager#addNewEntityWithoutEvent 强写。
     */
    private static boolean addAnyWay(ServerLevel level, FrostwolfEntity wolf) {
        if (level.addFreshEntity(wolf)) {
            return true;
        }
        try {
            java.lang.reflect.Field field = entityManagerField();
            if (field != null) {
                field.setAccessible(true);
                Object raw = field.get(level);
                if (raw instanceof net.minecraft.world.level.entity.PersistentEntitySectionManager<?> rawManager) {
                    @SuppressWarnings("unchecked")
                    net.minecraft.world.level.entity.PersistentEntitySectionManager<Entity> manager =
                            (net.minecraft.world.level.entity.PersistentEntitySectionManager<Entity>) rawManager;
                    if (manager.addNewEntityWithoutEvent(wolf)) {
                        wolf.onAddedToWorld();
                        com.mojang.logging.LogUtils.getLogger().warn(
                                "[霜风狼跟随] {} 拦了实体加入，已走无事件强写",
                                level.dimension().location());
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[霜风狼跟随] 强写实体失败：{}", t.toString());
        }
        com.mojang.logging.LogUtils.getLogger().warn(
                "[霜风狼跟随] 目标维度仍然拒绝了霜风狼（{}）", level.dimension().location());
        return false;
    }

    /** 给其它路径（复活补生成、异常补回）复用的公开入口 */
    public static boolean forceAdd(ServerLevel level, FrostwolfEntity wolf) {
        return addAnyWay(level, wolf);
    }

    /** ServerLevel 里那个 PersistentEntitySectionManager 字段是私有的，按类型找，不写死 SRG 名 */
    private static java.lang.reflect.Field entityManagerField() {
        for (java.lang.reflect.Field f : ServerLevel.class.getDeclaredFields()) {
            if (net.minecraft.world.level.entity.PersistentEntitySectionManager.class.isAssignableFrom(f.getType())) {
                return f;
            }
        }
        return null;
    }

    /** 把 (x,z) 所在区块读起来；失败就算了，别让搬运本身因为读区块抛异常挂掉 */
    private static void ensureLoaded(ServerLevel level, double x, double z) {
        try {
            level.getChunk(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4);
        } catch (Throwable ignored) {
        }
    }

    /** 在 (x,y,z) 附近 3 格内找一块能站的地面；找不到就原地 */
    private static BlockPos findStandPos(ServerLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int baseY = (int) Math.floor(y + 1.0D);
        for (int dy = 0; dy <= 6; dy++) {
            for (int ox = -2; ox <= 2; ox++) {
                for (int oz = -2; oz <= 2; oz++) {
                    cursor.set((int) Math.floor(x) + ox, baseY - dy, (int) Math.floor(z) + oz);
                    BlockPos below = cursor.below();
                    if (level.isEmptyBlock(cursor) && level.isEmptyBlock(cursor.above())
                            && level.getBlockState(below).isFaceSturdy(level, below,
                            net.minecraft.core.Direction.UP)) {
                        return cursor.immutable();
                    }
                }
            }
        }
        return new BlockPos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    /**
     * 去重：同一个主人名下多出来的霜风狼只留绑定的那只（重建换 UUID 时最容易叠成两只）。
     */
    public static int pruneDuplicates(ServerPlayer player) {
        if (player.server == null) {
            return 0;
        }
        UUID keep = boundUUID(player);
        if (keep == null) {
            return 0;
        }
        java.util.List<FrostwolfEntity> owned = new java.util.ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof FrostwolfEntity wolf && !wolf.isUltWolf() && wolf.isTame()
                        && player.getUUID().equals(wolf.getOwnerUUID())) {
                    owned.add(wolf);
                }
            }
        }
        if (owned.size() <= 1) {
            return 0;
        }
        FrostwolfEntity keeper = null;
        for (FrostwolfEntity wolf : owned) {
            if (keep.equals(wolf.getUUID())) {
                keeper = wolf;
                break;
            }
        }
        if (keeper == null) {
            keeper = owned.get(0);
            double best = Double.MAX_VALUE;
            for (FrostwolfEntity wolf : owned) {
                if (!wolf.isAlive()) {
                    continue;
                }
                double d = wolf.distanceToSqr(player);
                if (d < best) {
                    best = d;
                    keeper = wolf;
                }
            }
            FrostwolfLink.bind(player, keeper);
        }
        int removed = 0;
        for (FrostwolfEntity wolf : owned) {
            if (wolf != keeper) {
                wolf.setRemoved(Entity.RemovalReason.DISCARDED);
                wolf.discard();
                removed++;
            }
        }
        if (removed > 0) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[霜风狼去重] {} 名下多余的霜风狼已清理 {} 只，保留 uuid={}",
                    player.getName().getString(), removed, keeper.getUUID());
        }
        return removed;
    }

    /** 玩家下线/清档时清掉轨迹缓存 */
    public static void forget(ServerPlayer player) {
        TRACKS.remove(player.getUUID());
        ARRIVE_FAILS.remove(player.getUUID());
        LOCATE_THROTTLE.remove(player.getUUID());
        UUID bound = boundUUID(player);
        if (bound != null) {
            LIVE.remove(bound);
            AIR_TETHER.remove(bound);
        }
    }
}