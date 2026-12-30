package com.ziyete.jiuwei.worldgen;

import com.ziyete.jiuwei.command.JiuweiCommands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * 辐射圈状态机（平台无关：只算状态和几何，不发包、不画界面）。
 *
 * 一轮四段，时间单位全部是秒、换算成 20 tick：
 *   静默   0~30 分钟随机（一进图开始算，随机在 startRound 里定一次）
 *   扩散   15 分钟，半径从 50 线性涨到 560（560 已经盖住 768 整张图的对角）
 *   全图   10 分钟，圈内判定恒真
 *   消退   10 分钟空窗，此时不刷辐射；结束后立刻开新一轮：新中心、新的随机静默期
 *
 * 状态不落盘：服务器重启后从新一轮开始（要落盘得加 SavedData，本轮没做）。
 * 由 RadiationSafeguard 每 20 tick 调一次 tick(level)，发包与聊天广播也在那儿做。
 */
public final class RadiationZone {

    public static final int PHASE_IDLE = 0;
    public static final int PHASE_SPREAD = 1;
    public static final int PHASE_FULL = 2;
    public static final int PHASE_CLEAR = 3;

    /** 初始辐射源半径 R50 → 直径 100 格 */
    public static final int SOURCE_R = 50;
    /** 全图半径：768 图的对角线一半约 543，取 560 打满 */
    public static final float FULL_R = 560.0F;

    private static final int IDLE_MAX_SEC = 1800;
    public static final int SPREAD_SEC = 900;
    private static final int FULL_SEC = 600;
    private static final int CLEAR_SEC = 600;

    /** 中心离边界的留白，免得刷在墙根上 */
    private static final double CENTER_SPAN = 768 / 2.0 - 80.0;

    private static ServerLevel owner;
    private static int phase = PHASE_IDLE;
    private static long phaseStart;
    private static long phaseEnd;
    private static float radius = SOURCE_R;
    private static double centerX;
    private static double centerZ;
    private static long lastTick;

    private RadiationZone() {}

    /** 每 20 tick 调一次；非辐射维度直接返回。 */
    public static void tick(ServerLevel level) {
        if (!level.dimension().equals(JiuweiCommands.RAD_DIM)) {
            return;
        }
        long now = level.getGameTime();
        if (owner != level) {
            owner = level;
            lastTick = 0L;
            // 先看存档里有没有上一轮的状态：有就接着跑，没有才开新一轮
            if (!restore(level)) {
                startRound(level, now);
            }
            return;
        }
        if (now - lastTick < 20L) {
            return;
        }
        lastTick = now;

        if (phase == PHASE_SPREAD) {
            long span = Math.max(1L, phaseEnd - phaseStart);
            float t = (float) (now - phaseStart) / (float) span;
            radius = SOURCE_R + (FULL_R - SOURCE_R) * Math.max(0.0F, Math.min(1.0F, t));
        }
        if (now >= phaseEnd) {
            advance(level, now);
        }
    }

    private static void startRound(ServerLevel level, long now) {
        owner = level;
        lastTick = 0L;
        phase = PHASE_IDLE;
        phaseStart = now;
        phaseEnd = now + level.getRandom().nextInt(IDLE_MAX_SEC + 1) * 20L;
        radius = SOURCE_R;
        centerX = pick(level);
        centerZ = pick(level);
        save(level);
    }

    /** 辐射期里玩家全走光、这张图作废：状态回到新一轮的静默期（不广播） */
    public static void stopForDeadMap(ServerLevel level) {
        startRound(level, level.getGameTime());
    }

    /** 重建地图后重新开一轮：换中心、回静默期，并告诉在场的人 */
    public static void startFreshRound(ServerLevel level) {
        startRound(level, level.getGameTime());
        broadcastRad(level);
    }

    /** 从存档恢复上一轮的进度；没有有效数据就返回 false */
    private static boolean restore(ServerLevel level) {
        RadZoneData data = RadZoneData.get(level);
        // 生成器是单例，先把它这一轮号对齐，免得服务器刚起来、还没跑到 tick 就有人进图，
        // 那批区块用旧轮次的哈希生成，跟后面的不是同一套布局
        RadiationChunkGenerator.setRound(data.round);
        if (data.phaseEnd <= 0L) {
            return false;
        }
        phase = data.phase;
        phaseStart = data.phaseStart;
        phaseEnd = data.phaseEnd;
        radius = data.radius;
        centerX = data.centerX;
        centerZ = data.centerZ;
        return true;
    }

    /** 每次阶段变化后落盘 */
    private static void save(ServerLevel level) {
        RadZoneData data = RadZoneData.get(level);
        data.phase = phase;
        data.phaseStart = phaseStart;
        data.phaseEnd = phaseEnd;
        data.radius = radius;
        data.centerX = centerX;
        data.centerZ = centerZ;
        data.setDirty(true);
    }

    private static double pick(ServerLevel level) {
        return level.getRandom().nextDouble() * 2.0 * CENTER_SPAN - CENTER_SPAN;
    }

    private static void advance(ServerLevel level, long now) {
        switch (phase) {
            case PHASE_IDLE -> {
                phase = PHASE_SPREAD;
                phaseStart = now;
                phaseEnd = now + SPREAD_SEC * 20L;
                radius = SOURCE_R;
                broadcast(level, "§5☢ 辐射源开始扩散，§e" + (SPREAD_SEC / 60)
                        + " 分钟后覆盖全图§5，进图的人自己算好撤离时间");
            }
            case PHASE_SPREAD -> {
                phase = PHASE_FULL;
                phaseStart = now;
                phaseEnd = now + FULL_SEC * 20L;
                radius = FULL_R;
                broadcast(level, "§5☢ 辐射已覆盖全图，§e" + (FULL_SEC / 60) + " 分钟后消退§5，撤离点暂时关闭");
            }
            case PHASE_FULL -> {
                phase = PHASE_CLEAR;
                phaseStart = now;
                phaseEnd = now + CLEAR_SEC * 20L;
                radius = 0.0F;
                // 全图辐射结束：这张图的撤离点全部作废，按新区块重新摆（位置就换了一批）
                com.ziyete.jiuwei.economy.EvacPoints.rerollDim(JiuweiCommands.RAD_DIM.location().toString());
                broadcast(level, "§a☢ 辐射消退，撤离点重新开启§7（" + (CLEAR_SEC / 60) + " 分钟后刷新下一处辐射源）");
            }
            default -> {
                startRound(level, now);
                broadcastRad(level);
            }
        }
        save(level);
    }

    /** 广播本轮辐射源：按每个玩家算方向与距离，落地就知道泄漏点在哪边 */
    private static void broadcastRad(ServerLevel level) {
        String[] dirs = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            double dx = p.getX() - centerX;
            double dz = p.getZ() - centerZ;
            int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
            double ang = Math.toDegrees(Math.atan2(dx, -dz));
            if (ang < 0.0D) {
                ang += 360.0D;
            }
            String dir = dirs[(int) Math.round(ang / 45.0D) % 8];
            p.displayClientMessage(Component.literal("§5☢ 新的辐射源已出现§7：在你 §e" + dir + "§7 约 §e" + dist
                    + "§7 格，地图上紫色圈就是泄漏点"), false);
        }
    }
    private static void broadcast(ServerLevel level, String text) {
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            player.displayClientMessage(Component.literal(text), false);
        }
    }

    public static int phase() {
        return phase;
    }

    public static String phaseName() {
        return switch (phase) {
            case PHASE_SPREAD -> "辐射扩散";
            case PHASE_FULL -> "全图辐射";
            case PHASE_CLEAR -> "辐射消退";
            default -> "静默期";
        };
    }

    /** 当前阶段还剩多少秒 */
    public static int remainSeconds(ServerLevel level) {
        long left = phaseEnd - level.getGameTime();
        return (int) Math.max(0L, (left + 19L) / 20L);
    }

    public static float radius() {
        return radius;
    }

    /** 中心的**世界坐标**（存档里存的是相对本图原点的坐标，这里加上当前轮原点） */
    public static double centerX() {
        return centerX + RadiationChunkGenerator.originX();
    }

    public static double centerZ() {
        return centerZ + RadiationChunkGenerator.originZ();
    }

    /** 这个坐标算不算在辐射区里（全图阶段恒真，消退阶段恒假） */
    public static boolean isInZone(double x, double z) {
        if (phase == PHASE_FULL) {
            return true;
        }
        if (phase == PHASE_CLEAR) {
            return false;
        }
        double dx = x - centerX();
        double dz = z - centerZ();
        return dx * dx + dz * dz <= (double) radius * (double) radius;
    }

    /** 到边界还有多少格：正数代表在圈里，负数代表在圈外 */
    public static float distToEdge(double x, double z) {
        if (phase == PHASE_FULL) {
            return FULL_R;
        }
        if (phase == PHASE_CLEAR) {
            return -1.0F;
        }
        double dx = x - centerX();
        double dz = z - centerZ();
        return (float) (radius - Math.sqrt(dx * dx + dz * dz));
    }
}
