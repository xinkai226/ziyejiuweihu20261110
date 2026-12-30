package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.economy.Wallet;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「运输补给」任务：电话里接到这单，紫夜让你把一批补给送到远处的一个点。
 *
 * 规则（按需求定）：
 * - 目的地离话机 200~330 格，必须真的跑过去；进光柱 6 格内算送到（总限时 12 分 30 秒）；
 * - 一路上怪在"接单人附近"刷（不是固定刷在目的地），越拖越多；
 * - 拖得越久，这些怪的防御（抗性提升）和伤害（攻击力）越强，但有上限（最多 5 级，
 *   攻击力封顶 10.5、抗性提升封顶抗性 II）；
 * - 送到：3500 经济 + 4~8 件随机物品；
 * - 目的地有一道绿色光柱，固定不动（送的是这块地，光柱不该乱跑）。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class DeliverQuest {

    /** 总限时（tick）：12 分 30 秒（要跑 200+ 格，给足时间） */
    public static final int TIME_LIMIT = 15000;
    /** 到达判定半径（格，水平） */
    private static final double ARRIVE_RADIUS = 6.0D;
    /** 目的地离话机的距离范围 */
    private static final double MIN_DIST = 200.0D;
    private static final double MAX_DIST = 330.0D;
    /** 多久在玩家附近刷一波 */
    private static final int SPAWN_EVERY = 100;
    /** 玩家附近最多同时有几只追兵 */
    private static final int MOB_CAP = 20;


    private static final int KIND_FOX = 0;
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<Mission> MISSIONS = new ArrayList<>();

    /** 最近一次任务的目的地（自测用） */
    public static BlockPos LAST_DEST;

    private DeliverQuest() {}

    public static boolean isBusy(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return true;
            }
        }
        return false;
    }

    public static boolean start(ServerLevel level, BlockPos phonePos, ServerPlayer player) {
        if (isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "你手上还压着一件事。先把那个了了，再打这个号。", KIND_FOX, 3200L);
            return false;
        }
        if (CaptureQuest.isBusy(player) || HuntQuest.isBusy(player)
                || SabotageQuest.isBusy(player) || RedDressQuest.isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "一次只接一单。你手上那件事了了再来。", KIND_FOX, 3200L);
            return false;
        }
        BlockPos dest = findDest(level, phonePos);
        if (dest == null) {
            LOG.warn("[quest] 运输任务找不到目的地，话机位置={}", phonePos);
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "那条路现在断了，没人接。换个地方再打。", KIND_FOX, 3200L);
            return false;
        }
        LAST_DEST = dest;
        LOG.info("[quest] 运输任务开始：{} 目的地 {} 距离={}", player.getScoreboardName(), dest,
                Mth.floor(Math.sqrt(dest.distSqr(phonePos))));
        // 新单开始，上一单的取消投票作废
        QuestCancelVote.reset(player);
        Mission mission = new Mission(level, player, dest);
        MISSIONS.add(mission);
        mission.begin();
        return true;
    }

    public static void onCancel(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return;
        }
        JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
        JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                "货你别管了，我另找人送。这趟算我没打这个电话。", KIND_FOX, 3200L);
        m.abort();
    }

    /** 打开背包时把手上这单的卡片重推一次，背包面板里才有内容和「取消任务」 */
    public static boolean resync(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return false;
        }
        m.card();
        return true;
    }

    private static Mission find(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return m;
            }
        }
        return null;
    }

    /** 队伍任务：这个人所在的进行中运输单的接单人（自己接的优先，其次队友接的；没有返回 null） */
    public static ServerPlayer squadOwner(ServerPlayer actor) {
        Mission own = find(actor);
        if (own != null) {
            return own.player;
        }
        for (Mission m : MISSIONS) {
            if (!m.done && m.level == actor.level() && QuestTeam.sameTeam(m.player, actor)) {
                return m.player;
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || MISSIONS.isEmpty()) {
            return;
        }
        Iterator<Mission> it = MISSIONS.iterator();
        while (it.hasNext()) {
            Mission m = it.next();
            if (!m.tick()) {
                it.remove();
            }
        }
    }

    /** 找一个 200~330 格外的落脚点；找不到就环形兜底，再不行从近往远放宽 */
    private static BlockPos findDest(ServerLevel level, BlockPos origin) {
        RandomSource rand = level.random;
        LOG.info("[quest] 运输取点开始 维度={} 话机={}", level.dimension().location(), origin);
        for (int i = 0; i < 120; i++) {
            double ang = rand.nextDouble() * Math.PI * 2.0D;
            int dist = (int) (MIN_DIST + rand.nextDouble() * (MAX_DIST - MIN_DIST));
            BlockPos p = probe(level, origin, ang, dist);
            if (p != null) {
                return p;
            }
        }
        for (int ring = (int) MIN_DIST; ring <= (int) MAX_DIST; ring += 12) {
            for (int k = 0; k < 16; k++) {
                BlockPos p = probe(level, origin, k * Math.PI / 8.0D, ring);
                if (p != null) {
                    LOG.info("[quest] 运输随机取点失败，环形兜底命中 距话机 {} 格", ring);
                    return p;
                }
            }
        }
        // 最后一档：海岛上实在找不到远的，就放宽到 90~200 格，别让玩家接不上单
        for (int i = 0; i < 96; i++) {
            BlockPos p = probe(level, origin, rand.nextDouble() * Math.PI * 2.0D, 90 + rand.nextInt(110));
            if (p != null) {
                LOG.info("[quest] 运输取点放宽到 90~200 格命中");
                return p;
            }
        }
        return null;
    }

    private static BlockPos probe(ServerLevel level, BlockPos origin, double ang, int dist) {
        int x = origin.getX() + Mth.floor(Math.cos(ang) * dist);
        int z = origin.getZ() + Mth.floor(Math.sin(ang) * dist);
        level.getChunk(x >> 4, z >> 4);
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                new BlockPos(x, level.getMinBuildHeight(), z));
        int topY = top.getY();
        if (topY <= level.getMinBuildHeight() + 3 || topY >= level.getMaxBuildHeight() - 6) {
            return null;
        }
        int hi = Math.min(topY + 2, level.getMaxBuildHeight() - 3);
        int lo = Math.max(level.getMinBuildHeight() + 4, topY - 12);
        for (int y = hi; y >= lo; y--) {
            BlockPos p = new BlockPos(x, y, z);
            if (!free(level, p) || !free(level, p.above())) {
                continue;
            }
            BlockPos below = p.below();
            if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                return p;
            }
        }
        return null;
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    /** 自测用：当前这单的目的地（没有单返回 null） */
    public static BlockPos selfTestDest(ServerPlayer player) {
        Mission m = find(player);
        return m == null ? null : m.dest;
    }

    /** 自测用：把玩家直接挪到目的地旁边（模拟"送到了"） */
    public static boolean selfTestArrive(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return false;
        }
        BlockPos d = m.dest;
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        player.teleportTo(level, d.getX() + 0.5D, d.getY() + 1.0D, d.getZ() + 0.5D, 0.0F, 0.0F);
        return true;
    }

    private static final class Mission {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final BlockPos dest;
        private final ServerBossEvent bar;
        private final List<Mob> escorts = new ArrayList<>();

        private int elapsed;
        private boolean done;
        private int spawnTimer;
        private int tier = -1;

        private Mission(ServerLevel level, ServerPlayer player, BlockPos dest) {
            this.level = level;
            this.player = player;
            this.dest = dest;
            this.bar = new ServerBossEvent(
                    Component.literal("运输补给"),
                    BossEvent.BossBarColor.YELLOW,
                    BossEvent.BossBarOverlay.PROGRESS);
            this.bar.setProgress(0.0F);
        }

        private void begin() {
            // 队伍任务：进度条挂到全队，队员也在自己屏幕上看到同一条进度
            QuestTeam.syncBar(bar, player);
            int dist = Mth.floor(Math.sqrt(dest.distSqr(player.blockPosition())));
            QuestTeam.say(player, "有批货，队里随便谁跑一趟都行。那边我插了根绿柱子，看到就是。", 3600L);
            QuestTeam.say(player, "路不近，" + dist + " 格上下。路上会有人来抢，拖得越久他们越狠。快点走。", 3800L);
            card();
            beamToAll(true);
            // 目的地光柱：隐形锚点 + 客户端渲染绿柱（不是信标、挖不走）
            QuestBeacon.place(level, dest);
            level.playSound(null, dest, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.7F, 1.2F);
            level.sendParticles(ParticleTypes.END_ROD, dest.getX() + 0.5D, dest.getY() + 1.0D,
                    dest.getZ() + 0.5D, 24, 0.5D, 0.8D, 0.5D, 0.02D);
        }

        private void card() {
            JiuweiNetwork.sendPhoneQuestCard(player, "运输补给",
                    "把补给送到绿光柱 · 剩 " + clock(),
                    "目的地 " + dest.getX() + " " + dest.getY() + " " + dest.getZ() + " · 沿途会来抢",
                    "奖励 3500 经济 + 4~8 件补给", true);
        }

        private String clock() {
            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            return (left / 60) + ":" + String.format("%02d", left % 60);
        }

        /** 光柱只推给队里同一个维度的人（别的维度推过去也看不见） */
        private void beamToAll(boolean on) {
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                JiuweiNetwork.sendBeam(p, dest, on);
            }
        }

        /**
         * 队里谁站在目的地：到达判定对全队开放 —— 接单人不用自己跑，
         * 队员把货送到也算完成。返回第一个到的人（给台词和日志用），没人到返回 null。
         */
        private ServerPlayer arrivedBy() {
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                double dx = p.getX() - (dest.getX() + 0.5D);
                double dz = p.getZ() - (dest.getZ() + 0.5D);
                double dy = p.getY() - dest.getY();
                if (dx * dx + dz * dz <= ARRIVE_RADIUS * ARRIVE_RADIUS && Math.abs(dy) <= 10.0D) {
                    return p;
                }
            }
            return null;
        }

        /** 队里离目的地最近的还有多远（进度条上写这个，别让队员看着接单人的距离发呆） */
        private int nearestDist() {
            int best = Integer.MAX_VALUE;
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                best = Math.min(best, Mth.floor(Math.sqrt(dest.distSqr(p.blockPosition()))));
            }
            return best == Integer.MAX_VALUE
                    ? Mth.floor(Math.sqrt(dest.distSqr(player.blockPosition())))
                    : best;
        }

        private boolean tick() {
            if (done) {
                return false;
            }
            if (player.level() != level || !player.isAlive()) {
                abort();
                return false;
            }
            elapsed++;
            // 中途入队 / 退队 / 掉线：每 20 tick 重新对齐一次进度条名单
            if (elapsed % 20 == 0) {
                QuestTeam.syncBar(bar, player);
            }

            ServerPlayer arrived = arrivedBy();
            if (arrived != null) {
                finish(arrived);
                return false;
            }
            if (elapsed >= TIME_LIMIT) {
                fail();
                return false;
            }

            // 压力：每 5 秒在玩家周围刷一波，越拖越凶
            if (++spawnTimer >= SPAWN_EVERY) {
                spawnTimer = 0;
                spawnWave();
                refreshTier();
            }
            // 每 2 秒刷新一次强化（药水效果会过期，靠这里续）
            if (elapsed % 40 == 0) {
                refreshTier();
            }

            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            float pct = Mth.clamp((float) elapsed / TIME_LIMIT, 0.0F, 1.0F);
            bar.setProgress(pct);
            int dist = nearestDist();
            bar.setName(Component.literal("运输补给 · 最近的人离目的地 " + dist + " 格   剩 "
                    + (left / 60) + ":" + String.format("%02d", left % 60)
                    + (tier > 0 ? "   追兵+" + tier : "")));
            if (elapsed % 20 == 0) {
                // 谁的屏幕上都显示"自己"离目的地还有多远，队员不用猜接单人在哪
                for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                    int d = Mth.floor(Math.sqrt(dest.distSqr(p.blockPosition())));
                    p.displayClientMessage(Component.literal(
                            "目的地 " + d + " 格 · " + bearing(p)), true);
                }
                beamToAll(true);
            }
            return true;
        }

        private String bearing(ServerPlayer from) {
            double dx = (dest.getX() + 0.5D) - from.getX();
            double dz = (dest.getZ() + 0.5D) - from.getZ();
            double deg = Mth.atan2(dz, dx) * 180.0D / Math.PI;
            double a = (deg + 360.0D) % 360.0D;
            if (a < 22.5D || a >= 337.5D) return "东";
            if (a < 67.5D) return "东南";
            if (a < 112.5D) return "南";
            if (a < 157.5D) return "西南";
            if (a < 202.5D) return "西";
            if (a < 247.5D) return "西北";
            if (a < 292.5D) return "北";
            return "东北";
        }

        private int wantedTier() {
            return QuestScaling.tier(elapsed);
        }

        /** 强化等级变了就把追兵整体调一次：伤害、抗性都往上抬，但有封顶 */
        private void refreshTier() {
            int want = wantedTier();
            if (want == tier && elapsed % 40 != 0) {
                return;
            }
            tier = want;
            for (Mob m : escorts) {
                if (m == null || !m.isAlive() || m.isRemoved()) {
                    continue;
                }
                applyTier(m, want);
            }
            if (want > 0 && elapsed % 40 == 0) {
                LOG.info("[quest] 运输追兵强化 {} 级（伤害 {} / 抗性 {}）", want,
                        3.0D + 1.5D * want, Math.min(2, want));
            }
        }

        private void applyTier(Mob m, int t) {
            QuestScaling.apply(m, t);
        }

        /**
         * 刷怪 / 仇恨的锚点：队里离目的地最近的那个活人。
         *
         * 以前固定用接单人，结果是"接单人留在原地、队员去送货"时追兵全刷在接单人身边，
         * 送货那个人一路无压力。改成跟着最靠前的队员走，谁在跑就拦谁。
         */
        private ServerPlayer anchor() {
            ServerPlayer best = player;
            double bestD = dest.distSqr(player.blockPosition());
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                double d = dest.distSqr(p.blockPosition());
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            return best;
        }

        /** 在队里最靠前的人周围 15~30 格刷一波追兵（任务怪不晒太阳、不消失；拖得越久上限越高） */
        private void spawnWave() {
            ServerPlayer lead = anchor();
            AABB box = lead.getBoundingBox().inflate(36.0D);
            int cap = QuestScaling.rampCap(elapsed, 7, MOB_CAP);
            if (QuestGear.count(level, box) >= cap) {
                return;
            }
            RandomSource rand = level.random;
            int count = QuestScaling.waveSize(elapsed, 2, 4);
            for (int i = 0; i < count; i++) {
                double ang = rand.nextDouble() * Math.PI * 2.0D;
                double r = 15.0D + rand.nextDouble() * 15.0D;
                int x = Mth.floor(lead.getX() + Math.cos(ang) * r);
                int z = Mth.floor(lead.getZ() + Math.sin(ang) * r);
                level.getChunk(x >> 4, z >> 4);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        new BlockPos(x, lead.blockPosition().getY() - 6, z));
                if (!free(level, top) || !free(level, top.above())) {
                    continue;
                }
                EntityType<?> type = rand.nextInt(100) < 20 ? EntityType.SKELETON : EntityType.ZOMBIE;
                Entity entity = type.create(level);
                if (!(entity instanceof Mob mob)) {
                    continue;
                }
                mob.moveTo(top.getX() + 0.5D, top.getY(), top.getZ() + 0.5D, rand.nextFloat() * 360.0F, 0.0F);
                mob.setPersistenceRequired();
                QuestGear.mark(mob);
                // 头盔必有（白天不晒火），其余按拖堂档位概率配装
                QuestGear.dress(mob, rand, Math.max(0, tier));
                if (mob.getAttribute(Attributes.FOLLOW_RANGE) != null) {
                    mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(48.0D);
                }
                applyTier(mob, Math.max(0, tier));
                if (mob instanceof Monster monster) {
                    monster.setTarget(lead);
                }
                level.addFreshEntity(mob);
                escorts.add(mob);
                level.sendParticles(ParticleTypes.SMOKE, mob.getX(), mob.getY() + 0.6D, mob.getZ(),
                        8, 0.25D, 0.35D, 0.25D, 0.01D);
            }
        }

        private void finish(ServerPlayer who) {
            done = true;
            bar.removeAllPlayers();
            RandomSource rand = player.getRandom();
            int n = 4 + rand.nextInt(5); // 4~8 件
            // 接单人 3500 + 4~8 件；队员协作奖 1200 + 2 件（谁送到都算，全队都拿）
            QuestTeam.reward(player, 3500, 1200, n, 2, rand);
            // 完成任务：九尾复活倒计时减 5 秒
            com.ziyete.jiuwei.link.FoxRevive.onQuestDone(player);
            com.ziyete.jiuwei.link.PlayerRevive.onQuestDone(player);
            String by = who == player ? "" : "（" + who.getScoreboardName() + " 送到的）";
            QuestTeam.say(player, "货到了" + by + "。接单的 3500 点，队里其他人都记上协作奖，东西都在背包里。", 4200L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            beamToAll(false);
            QuestBeacon.remove(level);
            cleanupEscorts();
            LOG.info("[quest] 运输完成：接单人={} 送达人={} 用时 {} 秒 队员 {} 人", player.getScoreboardName(),
                    who.getScoreboardName(), elapsed / 20, QuestTeam.members(player).size() - 1);
            double cx = dest.getX() + 0.5D;
            double cy = dest.getY() + 1.0D;
            double cz = dest.getZ() + 0.5D;
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy, cz, 40, 0.5D, 1.2D, 0.5D, 0.15D);
            level.sendParticles(ParticleTypes.FIREWORK, cx, cy + 2.0D, cz, 60, 1.2D, 1.8D, 1.2D, 0.12D);
            level.playSound(null, dest, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0F, 1.0F);
        }

        private void fail() {
            done = true;
            bar.removeAllPlayers();
            QuestTeam.say(player, "时间到了，货没送到。这趟赔在我账上，你们回去吧。", 3600L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            beamToAll(false);
            QuestBeacon.remove(level);
            cleanupEscorts();
        }

        private void abort() {
            done = true;
            bar.removeAllPlayers();
            beamToAll(false);
            QuestBeacon.remove(level);
            cleanupEscorts();
        }

        /** 任务收掉时把追兵一起清干净，别把怪留在玩家村里 */
        private void cleanupEscorts() {
            for (Mob m : escorts) {
                if (m != null && m.isAlive() && !m.isRemoved()) {
                    m.discard();
                }
            }
            escorts.clear();
        }
    }
}

