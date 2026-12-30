package com.ziyete.jiuwei.dialogue;

import com.mojang.logging.LogUtils;
import com.ziyete.jiuwei.JiuweiMod;
import com.ziyete.jiuwei.block.C4Block;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「破坏目标」任务：电话里接到这单，紫夜让你把 A / B / C 三个点位上的 C4 全部点掉。
 *
 * 规则（按需求定）：
 * - 三个点位撒在话机周围 28~70 格外，方向各偏 120°，三个点之间至少隔 24 格；
 * - 每个点位上放一块 C4（原版 TNT 改的特殊 TNT，打火石点不着），
 *   必须贴着长按 F 两秒才能点燃（客户端读条 + C4IgnitePacket，服务端再验距离）；
 * - 一块 C4 点着 = 这个点完成，光柱当场撤掉；三块全部点着、炸完，任务完成；
 * - 每个点位附近持续刷怪（僵尸 / 骷髅，戴头盔不晒太阳），越拖越凶（通用拖堂强化）；
 * - 奖励 3500 经济 + 1~4 件随机补给；
 * - 总限时 10 分钟。
 */
@Mod.EventBusSubscriber(modid = JiuweiMod.MODID)
public final class SabotageQuest {

    /** 总限时（tick）：10 分钟 */
    public static final int TIME_LIMIT = 12000;

    private static final int KIND_FOX = 0;
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<Mission> MISSIONS = new ArrayList<>();

    /** 点位离话机的距离 */
    private static final double MIN_DIST = 28.0D;
    private static final double MAX_DIST = 70.0D;
    /** 三个点位之间最少隔多远 */
    private static final double MIN_GAP = 24.0D;
    /** 点燃交互的最大距离（格） */
    private static final double IGNITE_RANGE = 6.5D;
    /** 每 5 秒在点位附近补一波怪 */
    private static final int SPAWN_EVERY = 100;
    /** 单个点位附近最多几只 */
    private static final int POINT_MOB_CAP = 10;
    /** 第三块点着之后等多久结算（等三场爆炸炸完） */
    private static final int SETTLE_TICKS = 150;

    /** 最近一次任务的三个点位（自测用） */
    public static final List<BlockPos> LAST_POINTS = new ArrayList<>();

    private SabotageQuest() {}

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
                || DeliverQuest.isBusy(player) || RedDressQuest.isBusy(player)) {
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "一次只接一单。你手上那件事了了再来。", KIND_FOX, 3200L);
            return false;
        }
        List<BlockPos> points = findPoints(level, phonePos);
        if (points.size() < 3) {
            LOG.warn("[quest] 破坏任务只找到 {} 个点位，话机位置={}", points.size(), phonePos);
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "这片地方塞不下三个点。换个地方再打。", KIND_FOX, 3200L);
            return false;
        }
        LAST_POINTS.clear();
        LAST_POINTS.addAll(points);
        LOG.info("[quest] 破坏任务开始：{} 点位 A={} B={} C={}", player.getScoreboardName(),
                points.get(0), points.get(1), points.get(2));
        // 新单开始，上一单的取消投票作废
        QuestCancelVote.reset(player);
        Mission mission = new Mission(level, player, points);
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
                "行了，炸药我让人去拆。这单算我没打这个电话。", KIND_FOX, 3400L);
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

    /** 队伍任务：这个人所在的进行中破坏单的接单人（自己接的优先，其次队友接的；没有返回 null） */
    public static ServerPlayer squadOwner(ServerPlayer actor) {
        Mission m = findTeam(actor);
        return m == null ? null : m.player;
    }

    /** 客户端长按 F 满两秒 -> 服务端点火。距离、归属、是否已点着都在这里验 */
    public static boolean ignite(ServerPlayer player, BlockPos pos) {
        // 队伍任务：队员对着同一批 C4 长按 F 也算这条任务的进度
        Mission m = findTeam(player);
        if (m == null || pos == null) {
            return false;
        }
        Point p = m.pointAt(pos);
        if (p == null || p.ignited) {
            return false;
        }
        if (player.level() != m.level || player.isDeadOrDying() || player.isSpectator()) {
            return false;
        }
        double dx = player.getX() - (pos.getX() + 0.5D);
        double dy = player.getY() - pos.getY();
        double dz = player.getZ() - (pos.getZ() + 0.5D);
        if (dx * dx + dy * dy + dz * dz > IGNITE_RANGE * IGNITE_RANGE) {
            return false;
        }
        if (!C4Block.isC4(m.level.getBlockState(pos))) {
            return false;
        }
        if (!C4Block.ignite(m.level, pos)) {
            return false;
        }
        p.ignited = true;
        QuestBeacon.removeAt(m.level, p.beam);
        p.beam = null;

        int left = m.remaining();
        LOG.info("[quest] 破坏任务 {} 点已点燃（点火人 {}），剩 {} 个", p.name,
                player.getScoreboardName(), left);
        String by = player == m.player ? "" : "（" + player.getScoreboardName() + " 点的）";
        if (left > 0) {
            QuestTeam.say(m.player, p.name + " 点炸了" + by + "。还差 " + left + " 个。", 3200L);
            QuestTeam.toastIn(m.level, m.player, p.name + " 点已点燃 · 还剩 " + left + " 个点位");
        } else {
            m.settle = SETTLE_TICKS;
            QuestTeam.say(m.player, "三个点全点了" + by + "。站远点，等它们一起炸——钱我这就给你们记上。", 3600L);
            QuestTeam.toastIn(m.level, m.player, "三点全部点燃，等爆炸结算");
        }
        return true;
    }

    /** 自测用：不看距离，把剩下没点的 C4 全部立刻点着（验奖励/光柱回收/爆炸） */
    public static int selfTestIgniteAll(ServerPlayer player) {
        Mission m = find(player);
        if (m == null) {
            return 0;
        }
        int n = 0;
        for (Point p : m.points) {
            if (p.ignited || !C4Block.isC4(m.level.getBlockState(p.pos))) {
                continue;
            }
            if (C4Block.ignite(m.level, p.pos)) {
                p.ignited = true;
                QuestBeacon.removeAt(m.level, p.beam);
                p.beam = null;
                n++;
                LOG.info("[quest] 破坏自测：{} 点已点燃", p.name);
            }
        }
        if (n > 0 && m.remaining() == 0) {
            m.settle = SETTLE_TICKS;
            JiuweiNetwork.sendDialogueTimed(player, "紫夜",
                    "三个点全点了。站远点，等它们一起炸。", KIND_FOX, 3200L);
        }
        return n;
    }

    private static Mission find(ServerPlayer player) {
        for (Mission m : MISSIONS) {
            if (!m.done && m.player == player) {
                return m;
            }
        }
        return null;
    }

    /**
     * 队伍任务：这条任务算谁的人 —— 自己的，或者队友接的（同一个维度才认，
     * 免得在别的维度点火却把另一边的任务推进了）。<br>
     * 找到的 Mission 归"接单人"所有，进度、光柱、结算都记在那一单上。
     */
    private static Mission findTeam(ServerPlayer actor) {
        Mission own = find(actor);
        if (own != null) {
            return own;
        }
        for (Mission m : MISSIONS) {
            if (m.done || m.level != actor.level()) {
                continue;
            }
            if (QuestTeam.sameTeam(m.player, actor)) {
                return m;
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

    /** 任务进行中，C4 挖不掉（不然玩家直接拆掉就跳过玩法了） */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        for (Mission m : MISSIONS) {
            if (m.done || m.level != level) {
                continue;
            }
            Point p = m.pointAt(event.getPos());
            if (p != null && !p.ignited) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(
                        Component.literal("紫夜：那是我的炸药，点着它，别拆它。"), true);
                return;
            }
        }
    }

    /** 找三个点位：从话机出发，三个方向各偏 120°，每个点都要站得住脚、彼此隔开 */
    private static List<BlockPos> findPoints(ServerLevel level, BlockPos origin) {
        RandomSource rand = level.random;
        List<BlockPos> out = new ArrayList<>();
        double baseAng = rand.nextDouble() * Math.PI * 2.0D;
        for (int i = 0; i < 3; i++) {
            double ang = baseAng + i * (Math.PI * 2.0D / 3.0D) + (rand.nextDouble() - 0.5D) * 0.5D;
            BlockPos picked = null;
            for (int attempt = 0; attempt < 40 && picked == null; attempt++) {
                double a2 = ang + (attempt > 20 ? (rand.nextDouble() - 0.5D) * 1.2D : 0.0D);
                int dist = (int) (MIN_DIST + rand.nextDouble() * (MAX_DIST - MIN_DIST));
                BlockPos p = probe(level, origin, a2, dist);
                if (p == null) {
                    continue;
                }
                boolean tooClose = false;
                for (BlockPos q : out) {
                    if (q.distSqr(p) < MIN_GAP * MIN_GAP) {
                        tooClose = true;
                        break;
                    }
                }
                if (!tooClose) {
                    picked = p;
                }
            }
            if (picked == null) {
                // 环形兜底：从近到远扫一遍这个方向
                for (int ring = (int) MIN_DIST; ring <= (int) MAX_DIST && picked == null; ring += 6) {
                    BlockPos p = probe(level, origin, ang, ring);
                    if (p == null) {
                        continue;
                    }
                    boolean tooClose = false;
                    for (BlockPos q : out) {
                        if (q.distSqr(p) < MIN_GAP * MIN_GAP) {
                            tooClose = true;
                            break;
                        }
                    }
                    if (!tooClose) {
                        picked = p;
                    }
                }
            }
            if (picked == null) {
                break;
            }
            out.add(picked);
        }
        // 兜底：指定方向实在找不到（村庄/水面/陡坡），就在近处到远处整圈扫，补够 3 个
        if (out.size() < 3) {
            int got = out.size();
            for (int ring = 12; ring <= 110 && out.size() < 3; ring += 4) {
                for (int k = 0; k < 24 && out.size() < 3; k++) {
                    BlockPos p = probe(level, origin, baseAng + k * (Math.PI / 12.0D), ring);
                    if (p == null) {
                        continue;
                    }
                    boolean tooClose = false;
                    for (BlockPos q : out) {
                        if (q.distSqr(p) < MIN_GAP * MIN_GAP) {
                            tooClose = true;
                            break;
                        }
                    }
                    if (!tooClose) {
                        out.add(p);
                    }
                }
            }
            LOG.info("[quest] 破坏取点主路径只找到 {} 个，环形兜底后共 {} 个", got, out.size());
        }
        return out;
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

    /** 一个点位 */
    private static final class Point {
        private final String name;
        private final BlockPos pos;
        /** 摆 C4 之前那格原来是什么，撤任务时还原 */
        private final BlockState before;
        private boolean ignited;
        private BlockPos beam;

        private Point(String name, BlockPos pos, BlockState before) {
            this.name = name;
            this.pos = pos;
            this.before = before;
        }
    }

    private static final class Mission {
        private final ServerLevel level;
        private final ServerPlayer player;
        private final ServerBossEvent bar;
        private final List<Point> points = new ArrayList<>();
        private final List<Mob> guards = new ArrayList<>();

        private int elapsed;
        private boolean done;
        private int spawnTimer;
        private int tier = -1;
        private int settle = -1;

        private Mission(ServerLevel level, ServerPlayer player, List<BlockPos> spots) {
            this.level = level;
            this.player = player;
            this.bar = new ServerBossEvent(
                    Component.literal("破坏目标"),
                    BossEvent.BossBarColor.RED,
                    BossEvent.BossBarOverlay.PROGRESS);
            this.bar.setProgress(0.0F);
            String[] names = {"A", "B", "C"};
            for (int i = 0; i < Math.min(3, spots.size()); i++) {
                BlockPos pos = spots.get(i);
                points.add(new Point(names[i], pos, level.getBlockState(pos)));
            }
        }

        private void begin() {
            // 队伍任务：进度条挂到全队
            QuestTeam.syncBar(bar, player);
            // 摆炸药 + 立光柱（A/B/C 各一根，炸一个撤一根）
            for (Point p : points) {
                level.setBlockAndUpdate(p.pos, JiuweiMod.C4.get().defaultBlockState());
                p.beam = p.pos.above();
                QuestBeacon.add(level, p.beam);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        p.pos.getX() + 0.5D, p.pos.getY() + 1.0D, p.pos.getZ() + 0.5D,
                        16, 0.35D, 0.5D, 0.35D, 0.02D);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE,
                    SoundSource.PLAYERS, 0.8F, 0.9F);
            QuestTeam.say(player, "三个点，A、B、C，各埋了一块 C4。看到哪根绿柱子，下面就是。", 3600L);
            QuestTeam.say(player, "贴着炸药长按 F 两秒才点得着，打火石不管用。队里谁去点都算。", 3800L);
            QuestTeam.say(player, "每个点旁边都有人守着。速度点，十分钟。", 3200L);
            card();
            LOG.info("[quest] 破坏任务点位 A={} B={} C={}",
                    points.get(0).pos, points.get(1).pos, points.get(2).pos);
        }

        private int remaining() {
            int n = 0;
            for (Point p : points) {
                if (!p.ignited) {
                    n++;
                }
            }
            return n;
        }

        private String marks() {
            StringBuilder sb = new StringBuilder();
            for (Point p : points) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(p.name).append(p.ignited ? '✓' : '○');
            }
            return sb.toString();
        }

        private String clock() {
            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            return (left / 60) + ":" + String.format("%02d", left % 60);
        }

        private void card() {
            JiuweiNetwork.sendPhoneQuestCard(player, "破坏目标",
                    marks() + " · 剩 " + clock(),
                    "三个点位长按 F 点 C4 · " + remaining() + " 个未爆",
                    "奖励 3500 经济（队员协作 1200）", true);
        }

        /** 光柱（三根）推给队里同维度的人 */
        private void beamToAll() {
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                for (Point pt : points) {
                    if (pt.ignited) {
                        JiuweiNetwork.sendBeam(p, pt.pos, false);
                    } else {
                        JiuweiNetwork.sendBeam(p, pt.pos.above(), true);
                    }
                }
            }
        }

        /** 队里离点位最近的活人（补怪仇恨跟着他走） */
        private ServerPlayer lead() {
            ServerPlayer best = player;
            double bestD = Double.MAX_VALUE;
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                for (Point pt : points) {
                    if (pt.ignited) {
                        continue;
                    }
                    double d = pt.pos.distSqr(p.blockPosition());
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
            }
            return best;
        }

        private Point pointAt(BlockPos pos) {
            for (Point p : points) {
                if (p.pos.equals(pos)) {
                    return p;
                }
            }
            return null;
        }

        private boolean tick() {
            if (done) {
                return false;
            }
            // 队伍任务：接单人可以不在场，只要他还活着这单就继续
            if (!player.isAlive()) {
                abort();
                return false;
            }
            elapsed++;
            if (elapsed % 20 == 0) {
                QuestTeam.syncBar(bar, player);
            }

            // 三点全点着了：等三场爆炸炸完再结算
            if (settle >= 0) {
                if (--settle <= 0) {
                    finish();
                    return false;
                }
            }

            if (elapsed >= TIME_LIMIT) {
                fail();
                return false;
            }

            int left = Math.max(0, (TIME_LIMIT - elapsed) / 20);
            bar.setProgress(settle >= 0 ? 1.0F : (float) (points.size() - remaining()) / Math.max(1, points.size()));
            bar.setName(Component.literal("破坏目标 · " + marks() + " · 剩 "
                    + (left / 60) + ":" + String.format("%02d", left % 60)
                    + QuestScaling.tag(tier)));

            // 拖得越久，点位上的守兵越凶（通用强化）
            if (elapsed % 40 == 0) {
                refreshTier();
            }
            // 每个没炸的点位附近持续补怪
            if (++spawnTimer >= SPAWN_EVERY) {
                spawnTimer = 0;
                for (Point p : points) {
                    if (!p.ignited) {
                        reinforce(p);
                    }
                }
            }
            if (elapsed % 20 == 0) {
                // 每个队员各自算"自己"离最近点位多远
                for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                    Point near = nearestOpenTo(p);
                    if (near == null) {
                        continue;
                    }
                    int dist = Mth.floor(Math.sqrt(near.pos.distSqr(p.blockPosition())));
                    p.displayClientMessage(Component.literal(
                            marks() + " · 最近 " + near.name + " 点 " + dist + " 格 · " + bearing(p, near.pos)), true);
                }
                beamToAll();
            }
            if (elapsed % 60 == 0) {
                card();
            }
            return true;
        }

        private Point nearestOpenTo(ServerPlayer from) {
            Point best = null;
            double bestD = Double.MAX_VALUE;
            for (Point p : points) {
                if (p.ignited) {
                    continue;
                }
                double d = p.pos.distSqr(from.blockPosition());
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            return best;
        }

        private Point nearestOpen() {
            Point best = null;
            double bestD = Double.MAX_VALUE;
            for (Point p : points) {
                if (p.ignited) {
                    continue;
                }
                double d = p.pos.distSqr(player.blockPosition());
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            return best;
        }

        private String bearing(ServerPlayer from, BlockPos target) {
            double dx = (target.getX() + 0.5D) - from.getX();
            double dz = (target.getZ() + 0.5D) - from.getZ();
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

        private void refreshTier() {
            int want = QuestScaling.tier(elapsed);
            if (want <= 0) {
                return;
            }
            tier = want;
            for (Mob m : guards) {
                if (m != null && m.isAlive() && !m.isRemoved()) {
                    QuestScaling.apply(m, want);
                }
            }
        }

        /** 在某个点位周围 15~30 格补一波怪（带头盔不晒太阳，死了不消失） */
        private void reinforce(Point p) {
            AABB box = new AABB(p.pos).inflate(32.0D);
            // 拖得越久上限越高（每档 +1，最多 +5）
            // 破坏是三个点各算一份：每点 6 起，涨到 10（合计 18 → 30，摊在三个点上）
            int cap = QuestScaling.rampCap(elapsed, 6, POINT_MOB_CAP);
            if (QuestGear.count(level, box) >= cap) {
                return;
            }
            RandomSource rand = level.random;
            int wave = QuestScaling.waveSize(elapsed, 2, 4);
            for (int i = 0; i < wave; i++) {
                double ang = rand.nextDouble() * Math.PI * 2.0D;
                double r = 15.0D + rand.nextDouble() * 15.0D;
                int x = Mth.floor(p.pos.getX() + 0.5D + Math.cos(ang) * r);
                int z = Mth.floor(p.pos.getZ() + 0.5D + Math.sin(ang) * r);
                level.getChunk(x >> 4, z >> 4);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        new BlockPos(x, p.pos.getY() - 4, z));
                if (!free(level, top) || !free(level, top.above())) {
                    continue;
                }
                EntityType<?> type = rand.nextInt(100) < 25 ? EntityType.SKELETON : EntityType.ZOMBIE;
                Entity entity = type.create(level);
                if (!(entity instanceof Mob mob)) {
                    continue;
                }
                mob.moveTo(top.getX() + 0.5D, top.getY(), top.getZ() + 0.5D, rand.nextFloat() * 360.0F, 0.0F);
                mob.setPersistenceRequired();
                QuestGear.mark(mob);
                QuestGear.dress(mob, rand, Math.max(0, tier));
                if (mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE) != null) {
                    mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE)
                            .setBaseValue(40.0D);
                }
                QuestScaling.apply(mob, Math.max(0, tier));
                // 队里有人在这个点 40 格内才让它们扑上来，否则先在原地晃
                ServerPlayer near = nearestTo(p.pos);
                if (near != null) {
                    mob.setTarget(near);
                }
                level.addFreshEntity(mob);
                guards.add(mob);
                level.sendParticles(ParticleTypes.SMOKE,
                        mob.getX(), mob.getY() + 0.6D, mob.getZ(), 8, 0.25D, 0.35D, 0.25D, 0.01D);
            }
        }

        /** 队里离某个点位 40 格内最近的活人；没人在附近返回 null（怪先在原地晃） */
        private ServerPlayer nearestTo(BlockPos pos) {
            ServerPlayer best = null;
            double bestD = 1600.0D;
            for (ServerPlayer p : QuestTeam.membersIn(level, player)) {
                double d = p.distanceToSqr(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
                if (d <= bestD) {
                    bestD = d;
                    best = p;
                }
            }
            return best;
        }

        private void finish() {
            done = true;
            bar.removeAllPlayers();
            RandomSource rand = player.getRandom();
            int n = 1 + rand.nextInt(4); // 1~4 件
            // 接单人 3500 + 1~4 件；队员协作 1200 + 2 件（谁点的 C4 都算）
            QuestTeam.reward(player, 3500, 1200, n, 2, rand);
            QuestTeam.say(player, "三个点都炸干净了。接单的 3500 点，队里的都记协作奖，东西在背包里。", 4200L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            clearBeams();
            cleanupGuards();
            for (Point p : points) {
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                        p.pos.getX() + 0.5D, p.pos.getY() + 1.0D, p.pos.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                    SoundSource.PLAYERS, 1.0F, 1.0F);
            LOG.info("[quest] 破坏完成：{} 用时 {} 秒 奖励 3500 + {} 件", player.getScoreboardName(),
                    elapsed / 20, n);
        }

        private void fail() {
            done = true;
            bar.removeAllPlayers();
            QuestTeam.say(player, "十分钟到了，点没点完。剩下的我让人拆了，你们回去吧。", 3600L);
            JiuweiNetwork.sendQuestSync(player, false, 0, 0, 0, BlockPos.ZERO, false, "");
            cleanup(true);
        }

        private void abort() {
            done = true;
            bar.removeAllPlayers();
            cleanup(true);
        }

        /** 撤光柱 + 把没炸的 C4 还原成原来的方块 + 清守兵 */
        private void cleanup(boolean restoreBlocks) {
            clearBeams();
            if (restoreBlocks) {
                for (Point p : points) {
                    if (p.ignited) {
                        continue;
                    }
                    BlockState now = level.getBlockState(p.pos);
                    if (C4Block.isC4(now)) {
                        level.setBlockAndUpdate(p.pos, p.before);
                    }
                }
            }
            cleanupGuards();
        }

        private void clearBeams() {
            for (Point p : points) {
                if (p.beam != null) {
                    QuestBeacon.removeAt(level, p.beam);
                    p.beam = null;
                }
            }
            // 兜底：手上的光柱标记全撤掉（防止失败/取消时留下残余）
            QuestBeacon.remove(level);
        }

        private void cleanupGuards() {
            for (Mob m : guards) {
                if (m != null && m.isAlive() && !m.isRemoved()) {
                    m.discard();
                }
            }
            guards.clear();
        }
    }
}
