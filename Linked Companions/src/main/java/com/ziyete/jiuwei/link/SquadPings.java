package com.ziyete.jiuwei.link;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 队伍标注（ALT 单击 / 轮盘里"标注敌人"）。
 *
 * 服务端只存"谁标的、在哪、标的什么、什么时候过期"，
 * 只发给同一个队伍的人；单人玩家只有自己看得见。
 * 过期时间：地点 15 秒，敌人 20 秒（跟着实体走，位置每帧刷）。
 */
public final class SquadPings {

    public static final int TYPE_POINT = 0;
    public static final int TYPE_ENEMY = 1;

    private static final long POINT_TTL = 15L * 20L;
    /** 敌人标注只亮 3 秒（以前 20 秒，屏幕上一直挂着反而挡视线） */
    private static final long ENEMY_TTL = 3L * 20L;
    /** 敌人标注全队同时最多 2 个：标第三个时最早那个自动消失 */
    private static final int MAX_ENEMY = 2;
    /** 每人每种类型最多留一个，重复标就覆盖 */
    private static final List<Ping> PINGS = new ArrayList<>();

    private SquadPings() {}

    /** 一条标注（entityNetId 是给客户端找实体用的网络 id，0 = 纯地点标注） */
    public record Ping(String owner, String squadKey, double x, double y, double z,
                       int type, UUID entity, int entityNetId, long expireAt) {}

    public static void add(MinecraftServer server, ServerPlayer player, double x, double y, double z,
                           int type, Entity target) {
        if (server == null || player == null) {
            return;
        }
        // 标敌人必须"真的看得见"：隔着墙/石头标不上，避免队友收到一个穿透视野的鬼标
        if (type == TYPE_ENEMY) {
            if (target == null || !target.isAlive() || !player.hasLineOfSight(target)) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.literal("标注失败：目标不在视线内（被挡住了）")
                                .withStyle(net.minecraft.ChatFormatting.GRAY), true);
                return;
            }
        }
        long now = gameTime(server);
        String key = squadKey(player);
        String owner = player.getName().getString();
        PINGS.removeIf(p -> p.squadKey().equals(key)
                && p.owner().equalsIgnoreCase(owner) && p.type() == type);
        if (type == TYPE_ENEMY) {
            // 全队只留最近 2 个敌人标注（按过期时间排，最早进的最先挤掉）
            int enemyCount = 0;
            Ping oldest = null;
            for (Ping p : PINGS) {
                if (p.squadKey().equals(key) && p.type() == TYPE_ENEMY) {
                    enemyCount++;
                    if (oldest == null || p.expireAt() < oldest.expireAt()) {
                        oldest = p;
                    }
                }
            }
            if (enemyCount >= MAX_ENEMY && oldest != null) {
                PINGS.remove(oldest);
            }
        }
        PINGS.add(new Ping(owner, key, x, y, z, type,
                target == null ? null : target.getUUID(),
                entityId(player, target),
                now + (type == TYPE_ENEMY ? ENEMY_TTL : POINT_TTL)));
        syncAll(server);
    }

    public static void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        long now = gameTime(server);
        boolean changed = PINGS.removeIf(p -> p.expireAt() <= now);
        if (changed || now % 40L == 0L) {
            syncAll(server);
        }
    }

    public static List<Ping> forPlayer(ServerPlayer player) {
        List<Ping> out = new ArrayList<>(4);
        if (player == null) {
            return out;
        }
        String key = squadKey(player);
        for (Ping p : PINGS) {
            if (p.squadKey().equals(key)) {
                out.add(p);
            }
        }
        return out;
    }

    public static void syncAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            com.ziyete.jiuwei.network.JiuweiNetwork.sendPings(p, forPlayer(p));
        }
    }

    /** 队伍钥匙：同一个计分板队伍的人共享一套标注，单人的只发给自己 */
    public static String squadKey(ServerPlayer player) {
        PlayerTeam team = SquadTeams.teamOf(player);
        if (team != null) {
            return "team:" + team.getName();
        }
        return "solo:" + player.getName().getString().toLowerCase(Locale.ROOT);
    }

    /** 实体在当前维度里的网络 id（找不到退回 0） */
    public static int entityId(ServerPlayer player, Entity target) {
        if (target == null || player == null) {
            return 0;
        }
        try {
            if (player.level() instanceof ServerLevel level) {
                Entity e = level.getEntity(target.getUUID());
                return e == null ? 0 : e.getId();
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static long gameTime(MinecraftServer server) {
        try {
            return server.overworld().getGameTime();
        } catch (Throwable t) {
            return System.currentTimeMillis() / 50L;
        }
    }

    /** 调试用：清掉所有标注 */
    public static void clear() {
        PINGS.clear();
    }
}
