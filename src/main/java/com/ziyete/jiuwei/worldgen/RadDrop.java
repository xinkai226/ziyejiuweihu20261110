package com.ziyete.jiuwei.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 空投下落的<b>服务端权威推进</b>（0.6.9 重写）。
 *
 * <p>0.6.3~0.6.8 的老做法是"信客户端物理，只在发现 20 tick 没下降时侥幸拽一把"，
 * 实测（0.6.8 实机日志）彻底失败：玩家跨维度后被钉在 y=184.00 整整 64 秒，
 * 客户端自己还记着"伞开着"（本地 open=true），服务端一条兜底日志都没打出来 ——
 * 因为那个时刻服务端正忙着给这个新维度生成区块，tick 慢到 20 tick 都走不完。
 *
 * <p>所以现在不再猜：进图就把物理交给服务端 ——
 * <ul>
 *   <li>关掉创造飞行（否则双击空格会原地悬停），JiuweiCommands.enterRad 里也关一次；</li>
 *   <li>每 tick 用 position 包把玩家往下送：开伞 0.10 格/tick（≈2 格/秒），收伞 0.55 格/tick（≈11 格/秒）；</li>
 *   <li>送之前只看"脚下这一格是不是实心"（区块没就绪就跳过着色检查，别为了它同步生成）；</li>
 *   <li>踩到楼顶/地面就收工：解伞、恢复重力、把速度清零。</li>
 * </ul>
 */
public final class RadDrop {

    /** 收伞自由落体：1.4 格/tick ≈ 28 格/秒（120 格约 4.5 秒落地） */
    private static final double FREE_SPEED = 1.4D;
    /** 开伞缓降：0.45 格/tick ≈ 9 格/秒（120 格约 13 秒飘下来，收伞立刻加速） */
    private static final double CHUTE_SPEED = 0.45D;
    /** 落点平台地面（生成器 GROUND_Y = 64），停在这一格上方 */
    private static final double LAND_Y = 65.0D;
    /** 进图先原地悬停这么多 tick，等客户端把脚下街区收下来（否则开局一整屏都是空的天空） */
    private static final int WARMUP = 50;
    /** 悬停上限：5×5 街区还没就绪就一直等，最多等这么久（新轮次第一次进图会用到上限） */
    private static final int WARMUP_MAX = 240;

    private static final class Drop {
        int ticks;
        int lastLogY;
        int waited;
    }

    private static final Map<UUID, Drop> DROPS = new ConcurrentHashMap<>();
    /** 悬空自愈：UUID -> {上次 y, 连续未下降次数} */
    private static final Map<UUID, int[]> WATCH = new ConcurrentHashMap<>();

    private RadDrop() {}

    public static void start(ServerPlayer player) {
        Drop d = new Drop();
        d.ticks = 0;
        d.lastLogY = (int) Math.floor(player.getY());
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
        player.setNoGravity(true);
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.fallDistance = 0.0F;
        DROPS.put(player.getUUID(), d);
        log("{} 开始服务端推进空投：y={} 目标={}", player.getName().getString(),
                (int) player.getY(), (int) LAND_Y);
    }

    public static void stop(ServerPlayer player) {
        Drop d = DROPS.remove(player.getUUID());
        if (d != null) {
            release(player);
        }
    }

    public static boolean active(ServerPlayer player) {
        return DROPS.containsKey(player.getUUID());
    }

    private static void release(ServerPlayer player) {
        player.setNoGravity(false);
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.fallDistance = 0.0F;
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
    }

    /**
     * 自愈：辐射维度里"悬在半空、40 tick 一格都不降"的人一律接管。
     *
     * <p>为什么需要它：进图指令只是入口之一，玩家重进存档、传送回来、信标触发都可能
     * 落在半空；0.6.8 就是这种情况下把人钉在 y=184 整整一分钟。这里每 20 tick 扫一遍，
     * 只对"高度 > 80、在天上、40 tick 内 y 变化不足 1 格"的人生效 ——
     * 正常跳伞（哪怕开伞 0.45/tick）40 tick 至少掉 18 格，绝不会被误接管；
     * 创造飞行的人位置在变，也不会被误伤。
     */
    public static void watchdog(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel rad = server.getLevel(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        if (rad == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level() != rad || p.isSpectator() || !p.isAlive()) {
                continue;
            }
            int y = (int) Math.floor(p.getY());
            int[] last = WATCH.get(p.getUUID());
            if (last == null) {
                WATCH.put(p.getUUID(), new int[]{y, 0});
                continue;
            }
            if (Math.abs(last[0] - y) >= 1) {
                last[0] = y;
                last[1] = 0;
            } else {
                last[1]++;
            }
            if (DROPS.containsKey(p.getUUID())) {
                continue;
            }
            if (p.onGround() || y <= 80) {
                WATCH.remove(p.getUUID());
                continue;
            }
            if (last[1] >= 2) {
                WATCH.remove(p.getUUID());
                log("{} 悬空自愈：y={} 连续 {} 次采样没下降，改由服务端送下去",
                        p.getName().getString(), y, last[1]);
                start(p);
            }
        }
    }
    public static void tick(MinecraftServer server) {
        if (DROPS.isEmpty()) {
            return;
        }
        ServerLevel rad = server.getLevel(com.ziyete.jiuwei.command.JiuweiCommands.RAD_DIM);
        if (rad == null) {
            DROPS.clear();
            return;
        }
        Iterator<Map.Entry<UUID, Drop>> it = DROPS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Drop> e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || player.level() != rad) {
                DROPS.remove(e.getKey());
                continue;
            }
            Drop d = e.getValue();
            if (!player.isAlive() || player.isSpectator()) {
                it.remove();
                release(player);
                continue;
            }
            // 创造模式双击空格会把"飞行"打开，导致人原地悬停 —— 每 tick 强制关掉
            if (player.getAbilities().flying) {
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
            player.setNoGravity(true);
            player.fallDistance = 0.0F;

            // 落地前先在最高点悬停：等脚下 5×5 街区真的就绪再开始掉，
            // 否则新轮次第一次进图会整屏都是天空（区块还在后台生成）
            if (d.waited < WARMUP_MAX && (d.waited < WARMUP || !nearbyReady(player, rad))) {
                d.waited++;
                player.setDeltaMovement(0.0D, 0.0D, 0.0D);
                if (d.waited % 20 == 0) {
                    log("{} 预载悬停中 y={} 已等 {} tick（5×5 就绪={}）",
                            player.getName().getString(), (int) player.getY(), d.waited,
                            nearbyReady(player, rad));
                }
                continue;
            }

            double y = player.getY();
            double speed = com.ziyete.jiuwei.link.Parachute.isOpen(player) ? CHUTE_SPEED : FREE_SPEED;
            double ny = Math.max(LAND_Y, y - speed);

            // 脚下格子：只做"已加载才检查"，区块没就绪就继续往下送（绝不同步生成）
            int cx = ((int) Math.floor(player.getX())) >> 4;
            int cz = ((int) Math.floor(player.getZ())) >> 4;
            if (rad.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) != null) {
                BlockPos foot = BlockPos.containing(player.getX(), ny - 0.1D, player.getZ());
                if (!rad.getBlockState(foot).getCollisionShape(rad, foot, CollisionContext.empty()).isEmpty()) {
                    it.remove();
                    land(player, d, ny);
                    continue;
                }
            }

            double dx = player.getX();
            double dz = player.getZ();
            player.connection.teleport(dx, ny, dz, player.getYRot(), player.getXRot());
            player.setDeltaMovement(0.0D, 0.0D, 0.0D);

            d.ticks++;
            if (ny <= LAND_Y + 0.01D) {
                it.remove();
                land(player, d, ny);
                continue;
            }
            if (d.ticks % 20 == 0) {
                log("{} 空投推进中 y={} 伞={}", player.getName().getString(),
                        (int) ny, com.ziyete.jiuwei.link.Parachute.isOpen(player));
                d.lastLogY = (int) ny;
            }
        }
    }

    /** 只查"已生成没有"，绝不触发同步生成（require=false 返回 null 就是没就绪） */
    private static boolean nearbyReady(ServerPlayer player, ServerLevel rad) {
        int cx = ((int) Math.floor(player.getX())) >> 4;
        int cz = ((int) Math.floor(player.getZ())) >> 4;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (rad.getChunkSource().getChunk(cx + dx, cz + dz, ChunkStatus.FULL, false) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 落地：解伞、恢复重力、给一句提示（别再让客户端自己解伞） */
    private static void land(ServerPlayer player, Drop d, double y) {
        com.ziyete.jiuwei.link.Parachute.close(player, "落地 · 收伞");
        release(player);
        player.connection.teleport(player.getX(), y, player.getZ(), player.getYRot(), player.getXRot());
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "§a✔ 落地"), true);
        log("{} 空投结束 y={} 用 {} tick", player.getName().getString(), (int) y, d.ticks);
    }

    private static void log(String fmt, Object... args) {
        com.mojang.logging.LogUtils.getLogger().info("[空投] " + fmt, args);
    }
}
