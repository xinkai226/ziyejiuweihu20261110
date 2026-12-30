package com.ziyete.jiuwei.link;

import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.entity.JiuweiFoxEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 九尾跟着主人走（换维度 + 玩家传送）。
 *
 * 两件事以前是分开的、都有坑：
 * 1) 老版只每 40 tick 查一次维度，主人 {@code /tp} 到同维度几百格外时九尾不动，
 *    等它自己的收绳 tick 跑起来又因为所在区块被卸载而根本不跑 —— 表面上就是"丢了"。
 * 2) 玩家传送是一瞬间完成的位置跳跃，按 tick 采样很容易错过；
 *    所以这里每 tick 记一次玩家位置，单 tick 位移超过 10 格就判定为传送，当场把九尾搬过来。
 *
 * 九尾所在区块已经被卸载时，{@code level.getEntity(uuid)} 查不到实体，
 * 于是额外把"九尾最后一次所在坐标"写进玩家 NBT，找实体失败时按这个坐标把区块读起来再查。
 */
public final class FoxFollow {

    /** 单 tick 位移超过 10 格就当成传送（鞘翅最快约 2.5 格/tick，不会误判） */
    private static final double TELEPORT_JUMP_SQR = 100.0D;

    /** 活动范围以九尾自己的 100 格收绳为准，这里只兜底真正离群的（>110 格）才搬 */
    private static final double NEAR_SEARCH = 512.0D;
    private static final double FAR_AWAY_SQR = 110.0D * 110.0D;

    /**
     * "陪飞"只在真的离地很高时启用：脚下地面到玩家超过这个高度才拴。
     *
     * <p>以前是"不在方块上 且 Y>68"就算空中 —— 地面 Y 普遍 70 上下，
     * 于是玩家每跑一步、每跳一下都会被判成空中，九尾被每 tick 拽到脸上并且关掉重力，
     * 既贴脸挡视线又不打怪。改成用地形高度算真实离地高度就正常了。
     */
    private static final double AIR_MIN_ABOVE_GROUND = 30.0D;

    private static final String TAG_LAST_DIM = "jiuwei:fox_last_dim";
    private static final String TAG_LAST_X = "jiuwei:fox_last_x";
    private static final String TAG_LAST_Y = "jiuwei:fox_last_y";
    private static final String TAG_LAST_Z = "jiuwei:fox_last_z";
    /** 玩家存档里的九尾快照：本体彻底找不到时按这个重建，不丢肤色 / 血量 / 名字 */
    private static final String TAG_SNAP_VARIANT = "jiuwei:fox_snap_variant";
    private static final String TAG_SNAP_HEALTH = "jiuwei:fox_snap_health";
    private static final String TAG_SNAP_NAME = "jiuwei:fox_snap_name";
    /** 整份实体 NBT：重建时用它，别的模组挂在狐狸身上的数据、乘客、状态都能带回来 */
    private static final String TAG_SNAP_NBT = "jiuwei:fox_snap_nbt";
    /** 到达校验：什么时候查、连续失败几次 */
    private static final String TAG_CHECK_AT = "jiuwei:fox_check_at";

    /** 每个玩家上一 tick 的位置，用来抓"传送"这一瞬间 */
    private static final Map<UUID, Track> TRACKS = new ConcurrentHashMap<>();

    /**
     * 绑定 UUID → 最近一次摸到的那只九尾。
     * 实体刚被搬进新位置/新维度时，实体表要等下一 tick 才更新，
     * 这期间按 UUID 怎么查都查不到，但对象本身是活的 —— 用这个缓存兜这一瞬间。
     */
    private static final Map<UUID, JiuweiFoxEntity> LIVE = new ConcurrentHashMap<>();

    /** 到达校验连续失败次数（只放内存，玩家下线即清） */
    private static final Map<UUID, Integer> ARRIVE_FAILS = new ConcurrentHashMap<>();

    /** 正被"陪飞"关着重力的九尾：只清自己设的这一份，不碰别的系统设的无重力 */
    private static final java.util.Set<UUID> AIR_TETHER = ConcurrentHashMap.newKeySet();

    /** 最近一次跨维度重建的时刻（毫秒）。重建瞬间实体表是空的，复活兜底要避开这段时间 */
    private static volatile long LAST_TRANSFER_NOW = 0L;

    /** 跨维度搬运刚发生过（10 秒内）：此时"绑定的九尾不在世界里"只是搬家途中的假象 */
    public static boolean justTransferred() {
        return System.currentTimeMillis() - LAST_TRANSFER_NOW < 10000L;
    }

    private FoxFollow() {}

    private static final class Track {
        private ResourceKey<Level> dim;
        private double x;
        private double y;
        private double z;
    }

    /** 每 tick 调一次（很轻：一次表查 + 距离比较） */
    public static void onPlayerTick(ServerPlayer player) {
        // 现在上场的是霜风狼：九尾按快照收着，别再补召/搬运
        if (Companions.isWolf(player)) {
            return;
        }
        UUID uuid = player.getUUID();
        if (FoxBinding.getBoundUUID(player) == null) {
            TRACKS.remove(uuid);
            return;
        }
        ResourceKey<Level> dim = player.level().dimension();
        Track track = TRACKS.get(uuid);
        if (track == null) {
            track = new Track();
            track.dim = dim;
            track.x = player.getX();
            track.y = player.getY();
            track.z = player.getZ();
            TRACKS.put(uuid, track);
            // 刚恢复绑定（重登、换维度后第一次 tick）时，九尾可能还留在别的维度，直接搬过来
            JiuweiFoxEntity seedFox = findFox(player, FoxBinding.getBoundUUID(player));
            if (seedFox != null && seedFox.isAlive()) {
                if (seedFox.level() != player.level()) {
                    pull(player, true);
                }
            } else {
                // 刚上线就摸不到本体（区块没读回来 / 实体真丢了）：交给到达校验，
                // 连续两次都找不到就按玩家存档快照重建一只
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
        // 玩家在高空（跳伞 / 空投下落）时把九尾拴在身边一起飘
        tetherAirborne(player);
    }

    /**
     * 空中跟随：玩家跳伞时九尾"陪着一起落"。
     *
     * <p>九尾是普通实体、没有伞。以前跨维度把玩家扔到离地几百格的高空时，
     * 九尾被放到玩家旁边就自己自由落体，十几秒落到地面，离玩家几百格远 ——
     * 玩家看到的就是"九尾又没了"（其实在正下方的地面上）。
     *
     * <p>所以玩家在空中时：九尾关重力、每 tick 贴到玩家身边；玩家一落地就恢复重力并落到身边。
     */
    private static void tetherAirborne(ServerPlayer player) {
        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound == null) {
            return;
        }
        JiuweiFoxEntity fox = findFox(player, bound);
        if (fox == null || !fox.isAlive() || fox.level() != player.level()) {
            AIR_TETHER.remove(bound);
            return;
        }
        if (!skyborne(player)) {
            // 只清自己设的那份无重力；落地、游泳、上下坡、跳一下都不再动它
            if (AIR_TETHER.remove(bound)) {
                fox.setNoGravity(false);
            }
            return;
        }
        AIR_TETHER.add(bound);
        if (!fox.isNoGravity()) {
            fox.setNoGravity(true);
        }
        // 3 格以内不用每 tick 拽：跟飞时它自己会飘，别一直贴脸
        if (fox.distanceToSqr(player) > 9.0D) {
            // teleportTo 而不是 setPos：服务端光改坐标不会立刻给客户端发位置包，
            // 客户端那边九尾还在几百格外的旧位置插值（录像里就是"人下来了，九尾只剩远处一个小点"）。
            fox.teleportTo(player.getX() + 1.2D, player.getY() + 0.2D, player.getZ() + 1.2D);
            fox.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            LIVE.put(bound, fox);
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

    /**
     * 只查不搬：绑定的九尾到底还在不在。
     *
     * <p>和 findFox 走同一套"按最后已知坐标把区块读回来再找"的路子，
     * 所以区块卸载造成的"查不到"不会被误判成死亡。
     */
    public static JiuweiFoxEntity locate(ServerPlayer player) {
        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound == null) {
            return null;
        }
        JiuweiFoxEntity fox = findFox(player, bound);
        return fox != null && fox.isAlive() ? fox : null;
    }

    /** 每 40 tick 调一次：兜底（换维度、以及"已经离得很远"的漏网情况） */
    public static void tick(ServerPlayer player) {        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound == null) {
            return;
        }
        if (Companions.isWolf(player)) {
            return;
        }

        // 先做"到达校验"：上一次搬运之后有没有真的站到玩家这个维度，没到就再搬 / 重建
        if (verifyArrival(player, bound)) {
            return;
        }

        JiuweiFoxEntity fox = findFox(player, bound);
        if (fox == null || !fox.isAlive()) {
            return;
        }
        if (fox.level() != player.level()) {
            pull(player, true);
            return;
        }
        // 同维度但离得离谱（区块卸载 / 传送只搬了玩家）：不跟 50 格收绳抢，直接搬
        if (fox.distanceToSqr(player) > FAR_AWAY_SQR) {
            pull(player, false);
            return;
        }
        remember(player, fox);
    }

    // ------------------------------------------------------------ 换伙伴（收起 / 放回）

    /** 存档里有没有这只九尾的底子（拿它判断能不能从霜风狼换回来） */
    public static boolean hasRecord(ServerPlayer player) {
        var data = player.getPersistentData();
        if (FoxBinding.getBoundUUID(player) != null) {
            return true;
        }
        if (!data.getCompound(TAG_SNAP_NBT).isEmpty()) {
            return true;
        }
        return data.contains(TAG_SNAP_VARIANT) || data.contains(FoxRevive.TAG_VARIANT);
    }

    /** 存档快照里的肤色（收起之后客户端同步/面板显示用） */
    public static int savedVariant(ServerPlayer player) {
        var data = player.getPersistentData();
        if (data.contains(TAG_SNAP_VARIANT)) {
            return data.getInt(TAG_SNAP_VARIANT);
        }
        return data.getInt(FoxRevive.TAG_VARIANT);
    }

    /**
     * 收起九尾（换霜风狼上场）：先记快照，再把世界里那只删掉并解绑。
     * 不收进玩家身上——霜风狼上场时身上不该还挂着一只九尾，
     * 合体态由调用方先退回本体。
     */
    public static void store(ServerPlayer player) {
        JiuweiFoxEntity fox = locate(player);
        if (fox != null) {
            remember(player, fox);
            LIVE.remove(fox.getUUID());
            if (fox.getPassengers().isEmpty()) {
                fox.discard();
            }
        }
        FoxBinding.clear(player);
        TRACKS.remove(player.getUUID());
        ARRIVE_FAILS.remove(player.getUUID());
    }

    /** 放回九尾（换九尾上场）：按快照重建并重新绑定 */
    public static boolean restore(ServerPlayer player) {
        JiuweiFoxEntity fox = locate(player);
        if (fox != null) {
            return true;
        }
        JiuweiFoxEntity fresh = spawnFromSnapshot(player);
        if (fresh == null) {
            return false;
        }
        remember(player, fresh);
        return true;
    }

    /**
     * 把绑定的九尾搬到主人身边。
     *
     * @param announce 是否给一句动作栏提示（同一次传送里只提示一次，别刷屏）
     * @return 是否真的搬成功了
     */
    public static boolean pull(ServerPlayer player, boolean announce) {
        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound == null) {
            return false;
        }
        if (Companions.isWolf(player)) {
            return false;   // 九尾收着的时候不搬
        }

        JiuweiFoxEntity fox = findFox(player, bound);
        if (fox == null || !fox.isAlive()) {
            // 找不到实体 = 区块被卸载且没有历史坐标，属于真丢；留一条日志方便排查
            com.mojang.logging.LogUtils.getLogger().info("[九尾跟随] 找不到绑定的九尾（UUID {}），跳过本次搬运", bound);
            return false;
        }
        com.mojang.logging.LogUtils.getLogger().info("[九尾跟随] pull 分支判定：fox维度={} · 玩家维度={} · 同维度={}", fox.level().dimension().location(), player.level().dimension().location(), fox.level() == player.level());
        if (fox.level() == player.level()) {
            if (fox.isPassenger()) {
                fox.stopRiding();
            }
            if (fox.isVehicle() && fox.getFirstPassenger() != null) {
                fox.getFirstPassenger().stopRiding();
            }
            fox.setTarget(null);
            fox.getNavigation().stop();
            fox.setNoGravity(false);
            fox.teleportNear(player, 2.0D);
            fox.setDeltaMovement(0.0D, 0.0D, 0.0D);
        } else if (player.level() instanceof ServerLevel target) {
            // 落点所在区块先读起来：区块没加载时 getBlockState 会一路返回空气，
            // findStandPos 就可能把九尾放到半空 / 楼板里，客户端看上去就是"模型不对"
            ensureLoaded(target, player.getX(), player.getZ());
            // 落点放在玩家正前方 2 格，而不是玩家脚下：以前落在脚边/脚下时客户端看过去
            // 九尾被自己挡住，长按 F 的准星判定和提示都撞不上
            net.minecraft.world.phys.Vec3 ahead = player.getLookAngle();
            double tx = player.getX() + ahead.x * 2.0D;
            double tz = player.getZ() + ahead.z * 2.0D;
            JiuweiFoxEntity fresh = moveTo(player, fox, target, tx, player.getY(), tz,
                    player.getYRot());
            if (fresh == null) {
                // 重建拿不到实体：再按玩家存档快照补一只（同样走强写）
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[九尾跟随] 跨维度重建未拿到实体，改为按玩家存档快照重建：fox={} 目标={}",
                        fox.level().dimension().location(), target.dimension().location());
                fresh = spawnFromSnapshot(player);
            }
            if (fresh == null) {
                // 真塞不进去：旧的留着，下一轮再试。绝不出现"人过去了、兽没了"
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[九尾跟随] 目标维度拒绝九尾进入（{}），旧体保留在 {}，下一轮再试",
                        target.dimension().location(), fox.level().dimension().location());
                return false;
            }
            // 新体已经在目标维度里了，这时候才作废旧体
            if (fox.isAlive() && fox.getPassengers().isEmpty()) {
                fox.discard();
            }
            // 重建出来的新体换了 UUID：绑定必须立刻改到它身上，否则下一轮兜底会把它当成
            // "绑定的那只丢了"，再补一只，玩家就看到两只九尾（0.3.74 实测的叠狐狸）
            FoxBinding.bind(player, fresh);
            LAST_TRANSFER_NOW = System.currentTimeMillis();
            bound = fresh.getUUID();
            fresh.setOrderedToSit(false);
            fresh.setTarget(null);
            // 落地后再按"玩家身边能站的位置"纠正一次：自定义维度里 findStandPos
            // 很容易给到墙里 / 虚空上方，客户端看上去就是"没跟过来"
            fresh.teleportNear(player, 2.5D);
            fresh.setNoGravity(false);
            fresh.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾跟随] 跨维度落点：九尾=({}, {}, {}) 玩家=({}, {}, {}) uuid={}",
                    (int) fresh.getX(), (int) fresh.getY(), (int) fresh.getZ(),
                    (int) player.getX(), (int) player.getY(), (int) player.getZ(),
                    fresh.getUUID());
            fox = fresh;
        } else {
            return false;
        }
        LIVE.put(bound, fox);
        remember(player, fox);
        markCheck(player);
        // 搬完立刻把隐身/noai 和合体状态对一次账：传送瞬间这三样最容易脱钩，
        // 客户端看到的就是"狐狸模型凭空没了"
        LinkState.reassertVisibility(player);
        if (announce) {
            // 同一次传送里 pull 会被调用两三遍（维度事件 + 玩家 tick 维度比对 + 40 tick 巡检），
            // 原来每遍都喊一句，聊天框里就出现"你的九尾跟着过来了"连刷两三行。这里 6 秒内只喊一次。
            long nowMs = System.currentTimeMillis();
            Long last = ANNOUNCE.get(player.getUUID());
            if (last == null || nowMs - last > 6000L) {
                ANNOUNCE.put(player.getUUID(), nowMs);
                player.displayClientMessage(net.minecraft.network.chat.Component
                        .literal("你的九尾跟着过来了")
                        .withStyle(net.minecraft.ChatFormatting.AQUA), true);
            }
        }
        return true;
    }

    /** 搬运提示去重（同一个玩家 6 秒内只提示一次） */
    private static final Map<UUID, Long> ANNOUNCE = new ConcurrentHashMap<>();

    /** 取当前缓存的绑定九尾（给自检 / 面板这类"立即要个准信"的地方用；不做磁盘查找） */
    public static JiuweiFoxEntity peek(ServerPlayer player) {
        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound == null) {
            return null;
        }
        JiuweiFoxEntity fox = LIVE.get(bound);
        return fox != null && fox.isAlive() ? fox : null;
    }

    /** 找绑定的九尾；实体所在区块已经卸载时，按上次记录的坐标把区块读起来再找 */
    private static JiuweiFoxEntity findFox(ServerPlayer player, UUID uuid) {
        JiuweiFoxEntity cached = LIVE.get(uuid);
        if (cached != null) {
            if (cached.isAlive()) {
                return cached;
            }
            LIVE.remove(uuid);
        }
        // 第一种：玩家附近直接搜（最快，也不依赖 entityStorage 的 UUID 索引）
        if (player.level() instanceof ServerLevel near) {
            List<JiuweiFoxEntity> list = near.getEntitiesOfClass(JiuweiFoxEntity.class,
                    player.getBoundingBox().inflate(NEAR_SEARCH), f -> uuid.equals(f.getUUID()) && f.isAlive());
            if (!list.isEmpty()) {
                return list.get(0);
            }
        }
        JiuweiFoxEntity fox = FoxBinding.findAnywhere(player);
        if (fox != null && fox.isAlive()) {
            return fox;
        }
        var data = player.getPersistentData();
        String dim = data.getString(TAG_LAST_DIM);
        int lastX = (int) Math.floor(data.getDouble(TAG_LAST_X));
        int lastZ = (int) Math.floor(data.getDouble(TAG_LAST_Z));
        for (ServerLevel level : player.server.getAllLevels()) {
            if (!dim.isEmpty() && level.dimension().location().toString().equals(dim)) {
                // 九尾上次就在这个维度：先把那块区块读起来，实体才会重新回到实体表
                level.getChunk(lastX >> 4, lastZ >> 4);
            }
            // getEntity(uuid) 在区块刚被读回来的时候不一定立刻能查到，直接遍历实体表最稳
            for (Entity e : level.getAllEntities()) {
                if (e instanceof JiuweiFoxEntity f && f.isAlive() && uuid.equals(f.getUUID())) {
                    return f;
                }
            }
        }
        // 最后一步：绑定的 UUID 已经对不上任何实体（换维度重建、老存档残留等），
        // 就在玩家身边重新认一只"主人是本人"的九尾，顺手把绑定修回它的 UUID
        if (player.level() instanceof ServerLevel near2) {
            List<JiuweiFoxEntity> mine = near2.getEntitiesOfClass(JiuweiFoxEntity.class,
                    player.getBoundingBox().inflate(NEAR_SEARCH),
                    f -> f.isAlive() && f.isTame() && player.getUUID().equals(f.getOwnerUUID()));
            if (!mine.isEmpty()) {
                JiuweiFoxEntity adopted = mine.get(0);
                FoxBinding.bind(player, adopted);
                LIVE.put(adopted.getUUID(), adopted);
                return adopted;
            }
        }
        return null;
    }

    /** 把九尾当前坐标记进玩家 NBT（区块卸载后还能找回来），顺手存一份"重建用快照" */
    private static void remember(ServerPlayer player, JiuweiFoxEntity fox) {        var data = player.getPersistentData();
        data.putString(TAG_LAST_DIM, fox.level().dimension().location().toString());
        data.putDouble(TAG_LAST_X, fox.getX());
        data.putDouble(TAG_LAST_Y, fox.getY());
        data.putDouble(TAG_LAST_Z, fox.getZ());
        // 快照：给"实体彻底找不到 / 搬不进来"时的重建兜底
        data.putInt(TAG_SNAP_VARIANT, fox.getVariant());
        data.putInt(TAG_SNAP_HEALTH, (int) Math.ceil(fox.getHealth()));
        data.putString(TAG_SNAP_NAME, fox.hasCustomName() ? fox.getCustomName().getString() : "");
        // 整份实体 NBT 也存一份：重建走它，才谈得上"比起丢，什么都少不了"
        // 位置三个键去掉，落地位置由重建时按玩家身边重新算
        CompoundTag snap = new CompoundTag();
        fox.saveWithoutId(snap);
        snap.remove("Pos");
        snap.remove("Motion");
        snap.remove("Rotation");
        data.put(TAG_SNAP_NBT, snap);
    }

    /** 搬完之后 4 秒做一次到达校验 */
    private static void markCheck(ServerPlayer player) {
        var data = player.getPersistentData();
        data.putLong(TAG_CHECK_AT, player.level().getGameTime() + 80L);
        ARRIVE_FAILS.remove(player.getUUID());
    }

    /**
     * 到达校验：搬完之后连续两次（8 秒）都没能在玩家所在维度摸到活的本体，就：
     * - 同维度只是太远 → 再搬一次
     * - 找不到 / 卡在别的维度 → 老实体作废，按玩家存档快照重建一只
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
        JiuweiFoxEntity fox = findFox(player, bound);
        boolean sameLevel = fox != null && fox.isAlive() && fox.level() == player.level();
        boolean ok = sameLevel && fox.distanceTo(player) <= 64.0D;
        if (ok) {
            data.remove(TAG_CHECK_AT);
            ARRIVE_FAILS.remove(player.getUUID());
            return false;
        }
        if (sameLevel) {
            // 同一个维度只是落得远：照常搬，不算失败
            pull(player, false);
            return true;
        }
        int fails = ARRIVE_FAILS.merge(player.getUUID(), 1, Integer::sum);
        data.putLong(TAG_CHECK_AT, now + 80L);
        if (fails < 2) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾跟随] 到达校验第一次没通过（找到={} 同维度={}），再搬一次",
                    fox != null, sameLevel);
            if (fox != null && fox.isAlive()) {
                pull(player, false);
            }
            return true;
        }
        com.mojang.logging.LogUtils.getLogger().warn(
                "[九尾跟随] 到达校验连续两次没通过（找到={} 同维度={}），按玩家存档重建一只",
                fox != null, sameLevel);
        // 先重建、成功了再删旧体：目标维度要是拦着不让进，宁可保留旧的那只等下一轮，也不让它凭空消失
        JiuweiFoxEntity fresh = spawnFromSnapshot(player);
        if (fresh == null) {
            data.putLong(TAG_CHECK_AT, now + 200L);
            return true;
        }
        if (fox != null && fox.isAlive() && fox.getPassengers().isEmpty()) {
            fox.discard();
        }
        ARRIVE_FAILS.remove(player.getUUID());
        remember(player, fresh);
        return true;
    }

    /**
     * 按玩家 NBT 里的快照重建一只九尾：肤色、血量、自定义名都沿用，
     * 直接 setTame + setOwnerUUID（不走 tame()，避免"你已经有一只了"把重建挡掉），
     * 然后重新绑定到这只新实体。
     */
    private static JiuweiFoxEntity spawnFromSnapshot(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return null;
        }
        var data = player.getPersistentData();
        JiuweiFoxEntity fox = null;
        // 优先按整份实体 NBT 还原：别的模组挂在狐狸身上的数据、乘客、状态都在里面，
        // 只还原肤色/血量/名字那种"半份快照"在重装模组后会把附加数据全丢
        CompoundTag snap = data.getCompound(TAG_SNAP_NBT).copy();
        if (!snap.isEmpty()) {
            snap.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getKey(JiuweiMod.JIUWEI_FOX.get()).toString());
            snap.remove("UUID");
            snap.remove("Pos");
            snap.remove("Motion");
            try {
                Entity loaded = net.minecraft.world.entity.EntityType
                        .loadEntityRecursive(snap, level, e -> e);
                if (loaded instanceof JiuweiFoxEntity f) {
                    fox = f;
                }
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[九尾跟随] 按实体 NBT 还原失败，退回只还原基础属性：{}", t.toString());
            }
        }
        if (fox == null) {
            fox = JiuweiMod.JIUWEI_FOX.get().create(level);
        }
        if (fox == null) {
            return null;
        }
        // 新 UUID：旧体可能还在别的维度（身上有人时我们不会删它），沿用旧 UUID 会让绑定查到错的那只
        fox.setUUID(UUID.randomUUID());
        fox.setVariant(data.getInt(TAG_SNAP_VARIANT));
        fox.setTame(true);
        fox.setOwnerUUID(player.getUUID());
        fox.setOrderedToSit(false);
        float health = data.contains(TAG_SNAP_HEALTH)
                ? Math.max(1.0F, Math.min((float) data.getInt(TAG_SNAP_HEALTH), fox.getMaxHealth()))
                : fox.getMaxHealth();
        fox.setHealth(health);
        String name = data.getString(TAG_SNAP_NAME);
        if (!name.isEmpty()) {
            fox.setCustomName(net.minecraft.network.chat.Component.literal(name));
        }
        ensureLoaded(level, player.getX(), player.getZ());
        BlockPos pos = findStandPos(level, player.getX(), player.getY(), player.getZ());
        fox.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, player.getYRot(), 0.0F);
        fox.setYHeadRot(player.getYRot());
        if (!addAnyWay(level, fox)) {
            // 事件拦 + 强写也没成：这一轮放弃，旧体保持不动，下一轮再试
            return null;
        }
        FoxBinding.bind(player, fox);
        LIVE.put(fox.getUUID(), fox);
        LAST_TRANSFER_NOW = System.currentTimeMillis();
        com.mojang.logging.LogUtils.getLogger().info(
                "[九尾跟随] 已按玩家存档重建九尾：位置=({}, {}, {}) 肤色={} 血量={}",
                pos.getX(), pos.getY(), pos.getZ(), fox.getVariant(), (int) health);
        return fox;
    }

    /**
     * 跨维度搬运：不用 changeDimension，改成"存档 → 目标维度重建 → 强制写入 → 成功后再删旧体"。
     *
     * 为什么不再用 changeDimension：Forge 的 changeDimension 会先把原实体从旧维度摘掉，
     * 再走 addDuringTeleport → addNewEntity → EntityJoinLevelEvent。只要目标维度里有模组
     * 取消这个事件，实体就从旧维度消失了、新维度也没进去 = 凭空没了（0.3.70 实测：
     * log 里 changeDimension 后 moved 有值，3 秒后到达校验却说"找不到"，
     * 紧接着重建又被同一个事件拦住）。
     */
    private static JiuweiFoxEntity moveTo(ServerPlayer player, JiuweiFoxEntity fox, ServerLevel target,
                                          double x, double y, double z, float yRot) {
        try {
            CompoundTag tag = new CompoundTag();
            fox.saveWithoutId(tag);
            tag.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                    .getKey(fox.getType()).toString());
            tag.remove("UUID");
            tag.remove("Pos");
            tag.remove("Motion");
            tag.remove("Rotation");
            Entity loaded = net.minecraft.world.entity.EntityType.loadEntityRecursive(tag, target, e -> e);
            if (!(loaded instanceof JiuweiFoxEntity fresh)) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "[九尾跟随] 跨维度重建没有拿到九尾实体：{}",
                        loaded == null ? "null" : loaded.getClass().getName());
                return null;
            }
            fresh.setUUID(UUID.randomUUID());
            fresh.setTame(true);
            fresh.setOwnerUUID(player.getUUID());
            BlockPos pos = findStandPos(target, x, y, z);
            fresh.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, yRot, 0.0F);
            fresh.fallDistance = 0.0F;
            fresh.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            if (!addAnyWay(target, fresh)) {
                return null;
            }
            LIVE.put(fresh.getUUID(), fresh);
            com.mojang.logging.LogUtils.getLogger().info(
                    "[九尾跟随] 跨维度重建成功：{} -> {} 落点=({}, {}, {})",
                    fox.level().dimension().location(), target.dimension().location(),
                    pos.getX(), pos.getY(), pos.getZ());
            return fresh;
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger()
                    .warn("[九尾跟随] 跨维度重建失败：{}", t.toString());
            return null;
        }
    }

    /**
     * 把实体塞进目标维度：先走正常 addFreshEntity（会经过 EntityJoinLevelEvent），
     * 被拦就直接调 PersistentEntitySectionManager#addNewEntityWithoutEvent 强写。
     * 这条路是 Forge 给"传送落点"留的绕过口（addDuringTeleport 用的就是它），客户端照样收到生成包。
     */
    private static boolean addAnyWay(ServerLevel level, JiuweiFoxEntity fox) {
        if (level.addFreshEntity(fox)) {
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
                    if (manager.addNewEntityWithoutEvent(fox)) {
                        fox.onAddedToWorld();
                        com.mojang.logging.LogUtils.getLogger().warn(
                                "[九尾跟随] {} 拦了实体加入，已走无事件强写",
                                level.dimension().location());
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("[九尾跟随] 强写实体失败：{}", t.toString());
        }
        com.mojang.logging.LogUtils.getLogger().warn(
                "[九尾跟随] 目标维度仍然拒绝了九尾（{}）", level.dimension().location());
        return false;
    }

    /**
     * 给其它路径（复活补生成等）复用的公开入口：正常加入，被拦就无事件强写。
     * 复活之所以要它，就是因为九尾死在 Desiderio 那种"只准自己怪存在"的维度里时，
     * 普通 addFreshEntity 会被拦掉，玩家看到的就是"死了不回来"。
     */
    public static boolean forceAdd(ServerLevel level, JiuweiFoxEntity fox) {
        return addAnyWay(level, fox);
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

    /** 玩家下线/清档时清掉轨迹缓存 */
    public static void forget(ServerPlayer player) {
        TRACKS.remove(player.getUUID());
        ARRIVE_FAILS.remove(player.getUUID());
        UUID bound = FoxBinding.getBoundUUID(player);
        if (bound != null) {
            LIVE.remove(bound);
        }
    }

    /**
     * 蛋被丢出去时的"守着"判定辅助：这只蛋是不是某个玩家的绑定蛋。
     * 用在蛋一天不捡的事件里，避免把别人的蛋也搬过来。
     */
    public static boolean isBoundEgg(ServerPlayer player, UUID eggOwner) {
        UUID bound = FoxBinding.getBoundUUID(player);
        return bound != null && bound.equals(eggOwner);
    }
}
