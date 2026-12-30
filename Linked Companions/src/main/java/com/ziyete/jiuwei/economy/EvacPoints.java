package com.ziyete.jiuwei.economy;

import com.ziyete.jiuwei.link.SquadTeams;
import com.ziyete.jiuwei.network.JiuweiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 地图上的撤离点（0.4.183 起，0.4.191 改规则）。
 *
 * 两种：
 *   GREEN  普通撤离点：地图上人人可见，走进去按 F 起 60 秒倒计时，到点圈内一起撤。
 *   YELLOW 紧急撤离点：只同步给自己和同队，别人地图上没有图标，只能靠情报猜位置；
 *                      点本身对所有人物理存在，走到跟前照样能按 F。
 *
 * 位置规则：
 *   · 每 800×800 格一块地，随机 1~3 个点；绿色 / 黄色同池，黄色占 45%；
 *   · 不写盘，每次开游戏重新随机（重开位置就变）；
 *   · 每个游戏日（24000 tick）清空重滚一次；
 *   · 主世界 / 末地按「地表」落点，下界 / 模组维度按「空气空间」落点（见 GroundRules）。
 *
 * 0.4.191 新增：
 *   · 黄色点只能用一次。用掉后进补点队列，60 秒到点时如果该维度里
 *     「触发者 300 格内已经没有他看得见的黄色点」，就在他身上 150~350 格随机位置补一个新的；
 *     如果附近还有黄点，这条补点直接作废（不重复堆点）。
 */
public final class EvacPoints {

    /** 辐射维度里免费绿点至少保底这么多个（不刷免费黄点，黄点另有 45% 补点规则） */
    private static final int GREEN_FLOOR = 4;

    public static final int TYPE_GREEN = 0;
    public static final int TYPE_YELLOW = 1;

    /** 一块地边长（格） */
    private static final int CELL = 800;
    /** 同时存在的点数上限，超出丢最早的 */
    private static final int MAX_POINTS = 48;
    /** 按 F 生效的距离 */
    public static final int GREEN_RANGE = 24;
    public static final int YELLOW_RANGE = 20;
    /** 倒计时秒数 */
    public static final int GREEN_SECONDS = 60;
    public static final int YELLOW_SECONDS = 30;
    /** 黄色点占比（%） */
    public static final int YELLOW_PERCENT = 45;
    /** 黄点被用掉后隔多久补点（60 秒） */
    private static final int REPLENISH_TICKS = 1200;
    /** 补点前查"附近还有没有黄点"的半径 */
    private static final double REPLENISH_NEAR = 300.0D;
    /** 补点落点离触发者的距离范围 */
    private static final double REPLENISH_MIN = 150.0D;
    private static final double REPLENISH_MAX = 350.0D;
    /** 补点队列上限，防止玩家反复用掉后无限堆 */
    private static final int MAX_PENDING = 32;

    private static final List<Point> POINTS = new ArrayList<>();
    private static final List<Pending> PENDING = new ArrayList<>();
    private static final Set<String> CELLS = new HashSet<>();
    private static int lastDay = Integer.MIN_VALUE;
    private static long lastSyncTick = -1000L;

    private EvacPoints() {}

    /** 一个撤离点 */
    public static final class Point {
        public final int type;
        public final String dim;
        public final int x;
        public final int y;
        public final int z;
        /** 黄色点归属：队伍名，或 "p:<uuid>"（没队伍时只有自己可见）；绿色点为空 */
        public final String team;

        Point(int type, String dim, int x, int y, int z, String team) {
            this.type = type;
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
            this.team = team;
        }

        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }

        public boolean visibleTo(ServerPlayer player) {
            if (type == TYPE_GREEN) {
                return true;
            }
            String my = teamKeyOf(player);
            return my != null && my.equals(team);
        }
    }

    /** 一条待补点记录（黄点被用掉后挂起 60 秒） */
    private static final class Pending {
        final String dim;
        final String team;
        final UUID owner;
        final long dueTick;

        Pending(String dim, String team, UUID owner, long dueTick) {
            this.dim = dim;
            this.team = team;
            this.owner = owner;
            this.dueTick = dueTick;
        }
    }

    private static String teamKeyOf(ServerPlayer player) {
        net.minecraft.world.scores.PlayerTeam team = SquadTeams.teamOf(player);
        if (team != null) {
            return "t:" + team.getName();
        }
        return "p:" + player.getUUID();
    }

    // ---------------- 每 tick ----------------

    public static void tick(MinecraftServer server) {
        ServerLevel over = server.overworld();
        int day = (int) (over.getDayTime() / 24000L);
        if (day != lastDay) {
            lastDay = day;
            reset();
            syncAll(server);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() instanceof ServerLevel level) {
                ensureCell(level, player.blockPosition(), player);
            }
        }
        replenish(server);
        // 辐射维度保底：这张图里看得见的绿点不足 4 个，就硬补一个免费绿点
        ServerLevel rad = server.getLevel(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        if (rad != null && !rad.players().isEmpty()) {
            ensureGreenFloor(rad, rad.players().iterator().next());
        }
        if (server.getTickCount() - lastSyncTick >= 200L) {
            lastSyncTick = server.getTickCount();
            syncAll(server);
        }
    }

    /** 换天 / 换存档：全部清掉重滚（内存态，不落盘） */
    public static void reset() {
        POINTS.clear();
        PENDING.clear();
        CELLS.clear();
    }

    /**
     * 只针对某张图重滚：把这张图的撤离点全部作废，并清掉它的"格子已摆过"标记，
     * 让玩家再走动时按新区块重新生成（辐射期结束开新一轮时用，位置自然就换了）。
     */
    public static void rerollDim(String dim) {
        POINTS.removeIf(p -> p.dim.equals(dim));
        CELLS.removeIf(key -> key.startsWith(dim + "|"));
        PENDING.removeIf(p -> p.dim.equals(dim));
    }

    private static void ensureCell(ServerLevel level, BlockPos near, ServerPlayer trigger) {
        int cx = Math.floorDiv(near.getX(), CELL);
        int cz = Math.floorDiv(near.getZ(), CELL);
        String key = level.dimension().location() + "|" + cx + "," + cz;
        if (!CELLS.add(key)) {
            return;
        }
        var random = level.getRandom();
        int count = 1 + random.nextInt(3);
        int made = 0;
        // 多试几次：只落在"已经加载的区块"上，绝不为摆点去强加载远处区块
        for (int attempt = 0; attempt < count * 8 && made < count; attempt++) {
            int x = cx * CELL + 120 + random.nextInt(CELL - 240);
            int z = cz * CELL + 120 + random.nextInt(CELL - 240);
            if (!level.hasChunkAt(new BlockPos(x, level.getSeaLevel(), z))) {
                continue;
            }
            // 按该维度的落点规则挑一个能站的格（主世界/末地看地表，其它维度看空气空间）
            int y = GroundRules.standingAt(level, x, z, near.getY());
            if (y < level.getMinBuildHeight()) {
                continue;
            }
            boolean urgent = random.nextInt(100) < YELLOW_PERCENT;
            String team = urgent ? teamKeyOf(trigger) : "";
            add(new Point(urgent ? TYPE_YELLOW : TYPE_GREEN,
                    level.dimension().location().toString(), x, y, z, team));
            made++;
        }
        // 一个都没落成（附近区块还没加载到）：把这个格子放回去，等玩家走近再摆
        if (made == 0) {
            CELLS.remove(key);
        }
    }

    /**
     * 辐射维度绿点保底：这张图里看得见的免费绿点不足 4 个时，在玩家 160~360 格外补一个，
     * 只落在已加载的区块上，不为摆点去强加载。找不到合适位置就下一 tick 再试。
     */
    private static void ensureGreenFloor(ServerLevel level, ServerPlayer anchor) {
        String dim = level.dimension().location().toString();
        int greens = 0;
        for (Point p : POINTS) {
            if (p.dim.equals(dim) && p.type == TYPE_GREEN) {
                greens++;
            }
        }
        if (greens >= GREEN_FLOOR) {
            return;
        }
        var random = level.getRandom();
        for (int attempt = 0; attempt < 40; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            int dist = 160 + random.nextInt(200);
            int x = (int) (anchor.getX() + Math.cos(angle) * dist);
            int z = (int) (anchor.getZ() + Math.sin(angle) * dist);
            if (!level.hasChunkAt(new BlockPos(x, level.getSeaLevel(), z))) {
                continue;
            }
            int y = GroundRules.standingAt(level, x, z, anchor.blockPosition().getY());
            if (y < level.getMinBuildHeight()) {
                continue;
            }
            add(new Point(TYPE_GREEN, dim, x, y, z, ""));
            return;
        }
    }

    private static void add(Point p) {
        POINTS.add(p);
        while (POINTS.size() > MAX_POINTS) {
            POINTS.remove(0);
        }
    }

    // ---------------- 黄点补货 ----------------

    /**
     * 处理补点队列：到 60 秒了就试一次。
     * 条件：触发者还在这个维度、他身上 300 格内已经没有他看得见的黄点。
     * 落点：触发者 150~350 格随机方向，按该维度的落点规则挑站得住的格。
     * 不满足条件（玩家走了 / 附近还有黄点）这条就作废，不重排——避免一边走一边堆点。
     */
    private static void replenish(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        long now = server.getTickCount();
        for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (now < p.dueTick) {
                continue;
            }
            it.remove();
            ServerLevel level = levelOf(server, p.dim);
            if (level == null) {
                continue;
            }
            ServerPlayer anchor = server.getPlayerList().getPlayer(p.owner);
            if (anchor == null || anchor.level() != level) {
                // 人不在这张图了：等他回来再补没有意义（点位是按人现算的），直接丢弃
                continue;
            }
            if (hasYellowNear(level, anchor, p.team, REPLENISH_NEAR)) {
                continue;
            }
            if (spawnYellowNear(level, anchor, p.team)) {
                syncAll(server);
            }
        }
    }

    private static ServerLevel levelOf(MinecraftServer server, String dim) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(dim)) {
                return level;
            }
        }
        return null;
    }

    /** 该玩家 300 格内还有没有"他看得见"的黄色点 */
    private static boolean hasYellowNear(ServerLevel level, ServerPlayer player, String team, double radius) {
        double r2 = radius * radius;
        for (Point p : POINTS) {
            if (p.type != TYPE_YELLOW || !p.dim.equals(level.dimension().location().toString())) {
                continue;
            }
            if (p.x == player.getBlockX() && p.z == player.getBlockZ()) {
                return true;
            }
            double dx = p.x - player.getX();
            double dz = p.z - player.getZ();
            if (dx * dx + dz * dz <= r2 && p.visibleTo(player)) {
                return true;
            }
        }
        return false;
    }

    /** 在触发者 150~350 格找一个能站的格，落一个新黄点（归属沿用消耗时的那一份） */
    private static boolean spawnYellowNear(ServerLevel level, ServerPlayer anchor, String team) {
        var random = level.getRandom();
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double dist = REPLENISH_MIN + random.nextDouble() * (REPLENISH_MAX - REPLENISH_MIN);
            int x = (int) Math.floor(anchor.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(anchor.getZ() + Math.sin(angle) * dist);
            if (!level.hasChunkAt(new BlockPos(x, anchor.getBlockY(), z))) {
                continue;
            }
            int y = GroundRules.standingAt(level, x, z, anchor.getBlockY());
            if (y < level.getMinBuildHeight()) {
                continue;
            }
            add(new Point(TYPE_YELLOW, level.dimension().location().toString(), x, y, z, team));
            return true;
        }
        return false;
    }

    // ---------------- 同步 ----------------

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            syncTo(player);
        }
    }

    public static void syncTo(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        String dim = level.dimension().location().toString();
        List<Point> list = new ArrayList<>();
        for (Point p : POINTS) {
            if (p.dim.equals(dim) && p.visibleTo(player)) {
                list.add(p);
            }
        }
        JiuweiNetwork.sendEvacPoints(player, dim, list);
    }

    // ---------------- 激活 ----------------

    /** 客户端按 F：校验最近的点、占用状态，然后交给 Evac 立倒计时 */
    public static void activate(ServerPlayer player, int type, int x, int z) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        String dim = level.dimension().location().toString();
        // 给客户端留一点余量：客户端 16 格内可点，服务端按 32 格收
        int range = 32;
        Point best = null;
        double bestSq = (double) range * range;
        for (Point p : POINTS) {
            if (!p.dim.equals(dim) || !p.visibleTo(player)) {
                continue;
            }
            // 只认离得最近的那个，避免两个点挨着时点错
            double d = player.distanceToSqr(p.x + 0.5D, p.y + 1.0D, p.z + 0.5D);
            if (d <= bestSq) {
                bestSq = d;
                best = p;
            }
        }
        if (best == null) {
            player.displayClientMessage(Component.literal("附近没有可用的撤离点")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        int seconds = best.type == TYPE_YELLOW ? YELLOW_SECONDS : GREEN_SECONDS;
        // 落在辐射圈里的撤离点算被污染，直接关掉；全图辐射阶段等于所有点都关
        if (com.ziyete.jiuwei.worldgen.RadiationZone.isInZone(best.x + 0.5D, best.z + 0.5D)) {
            player.displayClientMessage(Component.literal(
                    com.ziyete.jiuwei.worldgen.RadiationZone.phase()
                            == com.ziyete.jiuwei.worldgen.RadiationZone.PHASE_FULL
                            ? "§c全图辐射期间，撤离点全部关闭"
                            : "§c这个撤离点在辐射区内，已经关闭").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        String title = best.type == TYPE_YELLOW ? Evac.TYPE_URGENT_TITLE : "撤离点";
        if (!Evac.startPoint(player, best.pos(), seconds, best.type == TYPE_YELLOW, title)) {
            return;
        }
        POINTS.remove(best);
        if (best.type == TYPE_YELLOW) {
            // 黄点一次性：60 秒后如果身边没黄点了，在随机位置补一个
            if (PENDING.size() >= MAX_PENDING) {
                PENDING.remove(0);
            }
            PENDING.add(new Pending(dim, best.team,
                    player.getUUID(), level.getServer().getTickCount() + REPLENISH_TICKS));
        }
        syncAll(level.getServer());
    }

    /** 自测探针用 */
    public static int count() {
        return POINTS.size();
    }

    public static int pending() {
        return PENDING.size();
    }

    public static List<Point> all() {
        return new ArrayList<>(POINTS);
    }
}
